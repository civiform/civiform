package controllers.applicant;

import static com.google.common.base.Preconditions.checkNotNull;
import static java.util.concurrent.CompletableFuture.completedFuture;
import static java.util.concurrent.CompletableFuture.failedFuture;

import actions.ApplicantAccessAction;
import actions.FileUploadImprovementsEnabledAction;
import actions.ProgramAccessAction;
import auth.Authorizers;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import controllers.CiviFormController;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import models.StoredFileModel;
import org.pac4j.core.authorization.authorizer.DefaultAuthorizers;
import org.pac4j.play.java.Secure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import parsers.applicant.ApplicantStreamingMultipartBodyParser;
import play.data.FormFactory;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.BodyParser;
import play.mvc.Http;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.mvc.With;
import repository.StoredFileRepository;
import repository.VersionRepository;
import services.applicant.ApplicantService;
import services.applicant.Block;
import services.applicant.ReadOnlyApplicantProgramService;
import services.applicant.exception.ApplicantNotFoundException;
import services.applicant.exception.ProgramBlockNotFoundException;
import services.applicant.question.FileUploadQuestion;
import services.cloud.ApplicantFileNameFormatter;
import services.program.PathNotInBlockException;
import services.program.ProgramNotFoundException;
import services.question.exceptions.UnsupportedScalarTypeException;
import services.question.types.QuestionType;
import services.settings.SettingsManifest;
import views.PartialView;
import views.questiontypes.FileUploadQuestionPartialViewModel;

/**
 * HTMX file upload endpoints for applicant program blocks ({@link #hxSelectFileForUpload}, {@link
 * #hxRemoveFile}). Legacy direct-to-storage uploads remain on {@link
 * controllers.applicant.ApplicantProgramBlocksController}.
 */
public final class FileUploadController extends CiviFormController {

  private final ApplicantService applicantService;
  private final ClassLoaderExecutionContext classLoaderExecutionContext;
  private final FormFactory formFactory;
  private final StoredFileRepository storedFileRepository;
  private final SettingsManifest settingsManifest;
  private final PartialView<FileUploadQuestionPartialViewModel> fileUploadQuestionPartialView;

  private final Logger logger = LoggerFactory.getLogger(this.getClass());

  @Inject
  public FileUploadController(
      ApplicantService applicantService,
      ClassLoaderExecutionContext classLoaderExecutionContext,
      FormFactory formFactory,
      StoredFileRepository storedFileRepository,
      ProfileUtils profileUtils,
      VersionRepository versionRepository,
      SettingsManifest settingsManifest,
      PartialView<FileUploadQuestionPartialViewModel> fileUploadQuestionPartialView) {
    super(profileUtils, versionRepository);
    this.applicantService = checkNotNull(applicantService);
    this.classLoaderExecutionContext = checkNotNull(classLoaderExecutionContext);
    this.formFactory = checkNotNull(formFactory);
    this.storedFileRepository = checkNotNull(storedFileRepository);
    this.settingsManifest = checkNotNull(settingsManifest);
    this.fileUploadQuestionPartialView = checkNotNull(fileUploadQuestionPartialView);
  }

  // The route defers body parsing (see conf/routes), so these checks run before the body parser
  // writes the file to cloud storage. @Secure must stay first: the actions after it need the
  // signed in user.
  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  @With({FileUploadImprovementsEnabledAction.class, ProgramAccessAction.class})
  @BodyParser.Of(ApplicantStreamingMultipartBodyParser.class)
  public CompletionStage<Result> hxSelectFileForUpload(
      Request request, long programId, String blockId) {
    Optional<Long> optionalApplicantId = getApplicantId(request);
    if (optionalApplicantId.isEmpty()) {
      return CompletableFuture.completedFuture(badRequest());
    }

    return hxSelectFileForUploadInternal(request, optionalApplicantId.get(), programId, blockId);
  }

  @Secure(authorizers = Authorizers.Labels.TI_OR_CIVIFORM_ADMIN)
  @With({
    FileUploadImprovementsEnabledAction.class,
    ApplicantAccessAction.class,
    ProgramAccessAction.class
  })
  @BodyParser.Of(ApplicantStreamingMultipartBodyParser.class)
  public CompletionStage<Result> hxSelectFileForUploadWithApplicantId(
      Request request, long applicantId, long programId, String blockId) {
    return hxSelectFileForUploadInternal(request, applicantId, programId, blockId);
  }

  private CompletionStage<Result> hxSelectFileForUploadInternal(
      Request request, long applicantId, long programId, String blockId) {

    // The body has already been streamed to cloud storage by
    // ApplicantStreamingMultipartBodyParser. Each FilePart's ref carries the generated fileKey.
    Http.MultipartFormData<String> body = request.body().asMultipartFormData();
    if (body == null) {
      return CompletableFuture.completedFuture(badRequest());
    }

    Http.MultipartFormData.FilePart<String> filePart = body.getFile("file");
    if (filePart == null) {
      return CompletableFuture.completedFuture(badRequest());
    }

    String questionId = formFactory.form().bindFromRequest(request).get("questionId");
    if (questionId == null) {
      return CompletableFuture.completedFuture(badRequest());
    }
    long parsedQuestionId;
    try {
      parsedQuestionId = Long.parseLong(questionId);
    } catch (NumberFormatException e) {
      return CompletableFuture.completedFuture(badRequest());
    }

    String originalFileName = filePart.getFilename();
    String fileKey = filePart.getRef();

    return applicantService
        .getReadOnlyApplicantProgramService(
            applicantId, programId, settingsManifest.getEnumeratorImprovementsEnabled(request))
        .thenComposeAsync(
            roApplicantProgramService -> {
              Optional<Block> block = roApplicantProgramService.getActiveBlock(blockId);

              if (block.isEmpty() || !block.get().isFileUpload()) {
                return failedFuture(new ProgramBlockNotFoundException(programId, blockId));
              }

              FileUploadQuestion fileUploadQuestion =
                  findFileUploadQuestion(block.get(), parsedQuestionId);

              if (!fileUploadQuestion.canUploadFile()) {
                return failedFuture(
                    new IllegalArgumentException(
                        String.format(
                            "Cannot upload additional files for question"
                                + " %s, in program %s, block %s, for"
                                + " applicant %s.",
                            fileUploadQuestion
                                .getApplicantQuestion()
                                .getQuestionDefinition()
                                .getId(),
                            programId,
                            blockId,
                            applicantId)));
              }

              ImmutableList<String> existingFileNames =
                  fileUploadQuestion.getOriginalFileNameListValue().orElse(ImmutableList.of());
              String deduplicatedFileName =
                  FileUploadQuestion.getUniqueName(originalFileName, existingFileNames);

              ImmutableMap<String, String> formData =
                  fileUploadQuestion.buildFormDataForAdd(fileKey, deduplicatedFileName);

              return getOrMakeFileRecord(fileKey, Optional.of(deduplicatedFileName), applicantId)
                  .thenComposeAsync(
                      storedFile ->
                          applicantService.stageAndUpdateIfValid(
                              applicantId,
                              programId,
                              blockId,
                              formData,
                              settingsManifest.getEsriAddressServiceAreaValidationEnabled(request),
                              /* forceUpdate= */ true,
                              settingsManifest.getApiBridgeEnabled(request),
                              settingsManifest.getEnumeratorImprovementsEnabled(request)));
            },
            classLoaderExecutionContext.current())
        .thenComposeAsync(
            roApplicantProgramService ->
                renderFileUploadPartial(
                    request,
                    applicantId,
                    programId,
                    blockId,
                    parsedQuestionId,
                    roApplicantProgramService),
            classLoaderExecutionContext.current())
        .exceptionally(this::handleUpdateExceptions);
  }

  /**
   * HTMX endpoint that removes a previously-uploaded file from the applicant's answer for the file
   * upload question in {@code blockId}. Returns an HTML partial with OOB swaps to refresh the file
   * list and related UI (validation errors, number of allowed uploads left).
   */
  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  @With(ProgramAccessAction.class)
  public CompletionStage<Result> hxRemoveFile(Request request, long programId, String blockId) {
    if (!settingsManifest.getFileUploadQuestionImprovementsEnabled(request)) {
      return CompletableFuture.completedFuture(notFound());
    }

    Optional<Long> optionalApplicantId = getApplicantId(request);
    if (optionalApplicantId.isEmpty()) {
      return CompletableFuture.completedFuture(badRequest());
    }

    return hxRemoveFileInternal(request, optionalApplicantId.get(), programId, blockId);
  }

  @Secure(authorizers = Authorizers.Labels.TI_OR_CIVIFORM_ADMIN)
  @With(ProgramAccessAction.class)
  public CompletionStage<Result> hxRemoveFileWithApplicantId(
      Request request, long applicantId, long programId, String blockId) {
    if (!settingsManifest.getFileUploadQuestionImprovementsEnabled(request)) {
      return CompletableFuture.completedFuture(notFound());
    }

    return hxRemoveFileInternal(request, applicantId, programId, blockId);
  }

  private CompletionStage<Result> hxRemoveFileInternal(
      Request request, long applicantId, long programId, String blockId) {

    String questionId = formFactory.form().bindFromRequest(request).get("questionId");
    if (questionId == null) {
      return CompletableFuture.completedFuture(badRequest());
    }
    long parsedQuestionId;
    try {
      parsedQuestionId = Long.parseLong(questionId);
    } catch (NumberFormatException e) {
      return CompletableFuture.completedFuture(badRequest());
    }

    String fileKey = formFactory.form().bindFromRequest(request).get("fileKey");
    if (fileKey == null || fileKey.isBlank()) {
      return CompletableFuture.completedFuture(badRequest());
    }

    return checkApplicantAuthorization(request, applicantId)
        .thenComposeAsync(
            v ->
                applicantService.getReadOnlyApplicantProgramService(
                    applicantId,
                    programId,
                    settingsManifest.getEnumeratorImprovementsEnabled(request)),
            classLoaderExecutionContext.current())
        .thenComposeAsync(
            roApplicantProgramService -> {
              Optional<Block> block = roApplicantProgramService.getActiveBlock(blockId);

              if (block.isEmpty() || !block.get().isFileUpload()) {
                return failedFuture(new ProgramBlockNotFoundException(programId, blockId));
              }

              FileUploadQuestion fileUploadQuestion =
                  findFileUploadQuestion(block.get(), parsedQuestionId);

              ImmutableMap<String, String> formData =
                  fileUploadQuestion.buildFormDataForRemove(fileKey);

              return applicantService.stageAndUpdateIfValid(
                  applicantId,
                  programId,
                  blockId,
                  formData,
                  settingsManifest.getEsriAddressServiceAreaValidationEnabled(request),
                  /* forceUpdate= */ true,
                  settingsManifest.getApiBridgeEnabled(request),
                  settingsManifest.getEnumeratorImprovementsEnabled(request));
            },
            classLoaderExecutionContext.current())
        .thenComposeAsync(
            roApplicantProgramService ->
                renderFileUploadPartial(
                    request,
                    applicantId,
                    programId,
                    blockId,
                    parsedQuestionId,
                    roApplicantProgramService),
            classLoaderExecutionContext.current())
        .exceptionally(this::handleUpdateExceptions);
  }

  /**
   * Renders the OOB partial for the file upload question identified by {@code questionId}, reading
   * from the supplied (post-stage) {@link ReadOnlyApplicantProgramService}. Shared by {@link
   * #hxSelectFileForUpload} and {@link #hxRemoveFile}.
   */
  private CompletionStage<Result> renderFileUploadPartial(
      Request request,
      long applicantId,
      long programId,
      String blockId,
      long questionId,
      ReadOnlyApplicantProgramService roApplicantProgramService) {
    return CompletableFuture.supplyAsync(
            () -> {
              FileUploadQuestion stagedQuestion =
                  findFileUploadQuestion(
                      roApplicantProgramService.getActiveBlock(blockId).orElseThrow(), questionId);

              String hxRemoveFileUrl =
                  new ApplicantRoutes()
                      .hxRemoveFile(
                          profileUtils.currentUserProfile(request), applicantId, programId, blockId)
                      .url();

              return ok(fileUploadQuestionPartialView.render(
                      request,
                      FileUploadQuestionPartialViewModel.builder()
                          .fileUploadQuestion(stagedQuestion)
                          .hxRemoveFileUrl(hxRemoveFileUrl)
                          .build()))
                  .as(Http.MimeTypes.HTML);
            },
            classLoaderExecutionContext.current())
        .exceptionallyAsync(ex -> internalServerError(), classLoaderExecutionContext.current());
  }

  private static FileUploadQuestion findFileUploadQuestion(Block block, long questionId) {
    return block.getVisibleQuestions().stream()
        .filter(
            question ->
                question.getType() == QuestionType.FILEUPLOAD
                    && question.getQuestionDefinition().getId() == questionId)
        .findFirst()
        .orElseThrow()
        .createFileUploadQuestion();
  }

  private CompletionStage<StoredFileModel> getOrMakeFileRecord(
      String key, Optional<String> originalFileName, long applicantId) {
    return storedFileRepository
        .lookupFile(key)
        .thenComposeAsync(
            (Optional<StoredFileModel> maybeStoredFile) -> {
              // If there is already a stored file with this key in the database, then
              // the applicant has uploaded a file with the same name for the same
              // block and question, overwriting the original in file storage.
              if (maybeStoredFile.isPresent()) {
                StoredFileModel existingFile = maybeStoredFile.get();
                // An existing file may only be referenced by an applicant who owns it or
                // has been granted read access; possession of the key is not authorization.
                boolean applicantCanReadFile =
                    ApplicantFileNameFormatter.isApplicantOwnedFileKey(key, applicantId)
                        || existingFile.getAcls().hasApplicantReadPermission(applicantId);
                if (!applicantCanReadFile) {
                  return failedFuture(
                      new SecurityException(
                          String.format(
                              "Applicant %d is not authorized to reference the file key in this"
                                  + " request.",
                              applicantId)));
                }
                return completedFuture(existingFile);
              }

              var storedFile = new StoredFileModel();
              storedFile.setName(key);
              storedFile.getAcls().addApplicantToReaders(applicantId);
              originalFileName.ifPresent(storedFile::setOriginalFileName);

              return storedFileRepository.insert(storedFile);
            },
            classLoaderExecutionContext.current());
  }

  private Result handleUpdateExceptions(Throwable throwable) {
    if (throwable instanceof CompletionException) {
      Throwable cause = throwable.getCause();
      if (cause instanceof SecurityException) {
        return unauthorized();
      } else if (cause instanceof ProgramNotFoundException) {
        logger.error("Program not found", cause);
        return badRequest("Program not found");
      } else if (cause instanceof ApplicantNotFoundException
          || cause instanceof IllegalArgumentException
          || cause instanceof PathNotInBlockException
          || cause instanceof ProgramBlockNotFoundException
          || cause instanceof ProgramNotFoundException
          || cause instanceof UnsupportedScalarTypeException) {
        logger.error("Exception while updating applicant data", cause);
        return badRequest("Unable to process this request");
      }
      throw new RuntimeException(cause);
    }
    throw new RuntimeException(throwable);
  }
}
