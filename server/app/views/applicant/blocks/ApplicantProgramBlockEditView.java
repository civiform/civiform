package views.applicant.blocks;

import static com.google.common.base.Preconditions.checkNotNull;
import static services.applicant.ApplicantPersonalInfo.ApplicantType.GUEST;

import com.google.common.annotations.VisibleForTesting;
import com.google.inject.Inject;
import controllers.LanguageUtils;
import controllers.applicant.ApplicantRequestedAction;
import controllers.applicant.ApplicantRoutes;
import forms.questions.EnumeratorQuestionForm;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import models.ApplicantModel.Suffix;
import models.GeoJsonDataModel;
import modules.ThymeleafModule;
import org.thymeleaf.TemplateEngine;
import parsers.FileTypeSpecifier;
import play.mvc.Http.Request;
import repository.GeoJsonDataRepository;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.MessageKey;
import services.applicant.question.AddressQuestion;
import services.applicant.question.ApplicantQuestion;
import services.applicant.question.MapQuestion;
import services.cloud.ApplicantFileNameFormatter;
import services.cloud.PublicFileNameFormatter;
import services.cloud.PublicStorageClient;
import services.cloud.StorageUploadRequest;
import services.geojson.Feature;
import services.geojson.FeatureCollection;
import services.question.types.MapQuestionDefinition.MapValidationPredicates;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionType;
import services.settings.SettingsManifest;
import views.applicant.ApplicantBaseView;
import views.fileupload.FileUploadViewStrategy;
import views.html.helper.CSRF;
import views.questiontypes.ApplicantQuestionRendererParams;
import views.trustedintermediary.ApplicationBaseViewParams;

/** Renders a page for answering questions in a program screen (block). */
public final class ApplicantProgramBlockEditView extends ApplicantBaseView {
  /**
   * This fallback should not ever be reached, but it is here in the event that the {@link
   * SettingsManifest} can't find it in the config to allow for basic functionality to continue.
   * This should be kept in sync with the config value `file_upload_allowed_file_type_specifiers` in
   * the application.conf file.
   */
  private static final String ALLOWED_FILE_TYPE_SPECIFIERS_FALLBACK = "image/*,.pdf";

  private final FileUploadViewStrategy fileUploadViewStrategy;
  private final GeoJsonDataRepository mapDataRepository;
  private final PublicStorageClient publicStorageClient;

  @Inject
  ApplicantProgramBlockEditView(
      TemplateEngine templateEngine,
      ThymeleafModule.PlayThymeleafContextFactory playThymeleafContextFactory,
      BundledAssetsFinder bundledAssetsFinder,
      ApplicantRoutes applicantRoutes,
      FileUploadViewStrategy fileUploadViewStrategy,
      SettingsManifest settingsManifest,
      LanguageUtils languageUtils,
      DeploymentType deploymentType,
      Clock clock,
      GeoJsonDataRepository mapDataRepository,
      PublicStorageClient publicStorageClient) {
    super(
        templateEngine,
        playThymeleafContextFactory,
        bundledAssetsFinder,
        applicantRoutes,
        settingsManifest,
        languageUtils,
        deploymentType,
        clock);
    this.fileUploadViewStrategy = fileUploadViewStrategy;
    this.mapDataRepository = mapDataRepository;
    this.publicStorageClient = checkNotNull(publicStorageClient);
  }

  public String render(Request request, ApplicationBaseViewParams applicationParams) {
    boolean programSlugUrlsEnabled = settingsManifest.getProgramSlugUrlsEnabled(request);

    ThymeleafModule.PlayThymeleafContext context =
        createThymeleafContext(
            request,
            Optional.of(applicationParams.applicantId()),
            Optional.of(applicationParams.profile()),
            applicationParams.applicantPersonalInfo(),
            applicationParams.messages());
    context.setVariable("csrfToken", CSRF.getToken(request.asScala()).value());
    context.setVariable("applicationParams", applicationParams);

    String pageTitle =
        pageTitleWithBlockProgress(
            applicationParams.programTitle(),
            applicationParams.blockIndex(),
            applicationParams.blockList().size(),
            applicationParams.messages());
    context.setVariable("pageTitle", pageTitle);
    context.setVariable("homeUrl", index(applicationParams));
    context.setVariable("programOverviewUrl", programOverview(applicationParams));
    context.setVariable("goBackToAdminUrl", getGoBackToAdminUrl(applicationParams));
    context.setVariable("loginOnly", applicationParams.loginOnly());
    boolean isTi = applicationParams.profile().isTrustedIntermediary();
    boolean isGuest = applicationParams.applicantPersonalInfo().getType() == GUEST && !isTi;
    context.setVariable("isGuest", isGuest);

    // Progress bar
    ProgressBar progressBar =
        new ProgressBar(
            applicationParams.blockList(),
            applicationParams.blockIndex(),
            applicationParams.messages());
    context.setVariable("progressBar", progressBar);

    // Eligibility Alerts
    context.setVariable("eligibilityAlertSettings", applicationParams.eligibilityAlertSettings());

    Map<Long, ApplicantQuestionRendererParams> questionParams =
        getApplicantQuestionRendererParams(applicationParams);
    context.setVariable("questionRendererParams", questionParams);
    context.setVariable(
        "submitFormAction",
        getFormAction(
            applicationParams, ApplicantRequestedAction.NEXT_BLOCK, programSlugUrlsEnabled));

    /*
     * Expected flow:
     * 1. On block edit page, user has invalid form
     * 2. User clicks "Back"
     * 3. Block edit page reloads via routes (see getFormAction(...))
     * 4. Block edit page needs to show a modal
     */
    boolean showErrorModal =
        questionParams.values().stream().anyMatch(param -> param.shouldShowErrorsWithModal());
    context.setVariable("showErrorModal", showErrorModal);

    // Include file upload specific parameters.
    if (applicationParams.block().isFileUpload()
        && !settingsManifest.getFileUploadQuestionImprovementsEnabled(request)) {
      this.addFileUploadParameters(request, applicationParams, context);

      return templateEngine.process(
          "applicant/blocks/ApplicantProgramFileUploadBlockEditTemplate", context);
    } else {
      context.setVariable(
          "maxFileSizeMb", applicationParams.applicantStorageClient().getFileLimitMb());
      context.setVariable(
          "fileUploadAllowedFileTypeSpecifiers",
          settingsManifest
              .getFileUploadAllowedFileTypeSpecifiers()
              .orElse(ALLOWED_FILE_TYPE_SPECIFIERS_FALLBACK));
      context.setVariable(
          "fileUploadAcceptedTypeNames",
          FileTypeSpecifier.displayNames(
              settingsManifest
                  .getFileUploadAllowedFileTypeSpecifiers()
                  .orElse(ALLOWED_FILE_TYPE_SPECIFIERS_FALLBACK),
              applicationParams.messages().lang().toLocale()));
      context.setVariable(
          "hxSelectFileForUploadUrl",
          applicantRoutes
              .hxSelectFileForUpload(
                  applicationParams.profile(),
                  applicationParams.applicantId(),
                  applicationParams.programId(),
                  applicationParams.block().getId())
              .url());
      context.setVariable(
          "hxRemoveFileUrl",
          applicantRoutes
              .hxRemoveFile(
                  applicationParams.profile(),
                  applicationParams.applicantId(),
                  applicationParams.programId(),
                  applicationParams.block().getId())
              .url());

      context.setVariable(
          "previousFormAction",
          getFormAction(
              applicationParams, ApplicantRequestedAction.PREVIOUS_BLOCK, programSlugUrlsEnabled));
      context.setVariable(
          "previousWithoutSaving",
          previousWithoutSaving(applicationParams, programSlugUrlsEnabled));
      context.setVariable(
          "reviewFormAction",
          getFormAction(
              applicationParams, ApplicantRequestedAction.REVIEW_PAGE, programSlugUrlsEnabled));

      if (applicationParams.errorDisplayMode()
          == ApplicantQuestionRendererParams.ErrorDisplayMode.DISPLAY_ERRORS_WITH_MODAL_REVIEW) {
        setErrorContextForReview(context, applicationParams, programSlugUrlsEnabled);
      } else {
        setErrorContextForPrevious(context, applicationParams, programSlugUrlsEnabled);
      }

      // TODO(#6910): Why am I unable to access static vars directly from Thymeleaf
      context.setVariable("stateAbbreviations", AddressQuestion.STATE_ABBREVIATIONS);
      context.setVariable("nameSuffixOptions", Suffix.values());
      context.setVariable("enumMaxEntityCount", EnumeratorQuestionForm.MAX_ENUM_ENTITIES_ALLOWED);
      context.setVariable(
          "isNameSuffixEnabled", settingsManifest.getNameSuffixDropdownEnabled(request));

      // Whether the enumerator block uses the initial-question flow (the enumerator improvements
      // flag is on and the enumerator has an initial question). Used to suppress blank/duplicate-
      // blank entry error validation when the initial-question fields report those errors
      // themselves, and to word the duplicate-entry error for the initial question's type.
      // TODO(#11943): Part of the initialQuestionFlowIsActive signal; remove with the blank-name
      // check in EnumeratorQuestion.
      boolean initialQuestionFlowIsActive = applicationParams.block().initialQuestionFlowIsActive();
      context.setVariable(
          "initialQuestionTypeIfFlowIsActive",
          applicationParams.block().initialQuestionTypeIfFlowIsActive());

      // Initial-question context for enumerator blocks using the initial-question flow. When
      // absent, the enumerator fragment falls back to the legacy text input.
      if (initialQuestionFlowIsActive) {
        setInitialQuestionContext(context, applicationParams);
      }
      context.setVariable(
          "imagesInQuestionFeatureEnabled",
          settingsManifest.getImagesInQuestionFeatureEnabled(request));

      return templateEngine.process("applicant/blocks/ApplicantProgramBlockEditTemplate", context);
    }
  }

  // Helper function to set the modal context
  private void setErrorContextForFormModal(
      ThymeleafModule.PlayThymeleafContext context,
      String formAction,
      String content,
      String buttonText,
      String redirectTo) {
    context.setVariable("errorModalFormAction", formAction);
    context.setVariable("errorModalContent", content);
    context.setVariable("errorModalButtonText", buttonText);
    context.setVariable("errorModalDataRedirectTo", redirectTo);
  }

  // Function to set context for the previous action
  private void setErrorContextForPrevious(
      ThymeleafModule.PlayThymeleafContext context,
      ApplicationBaseViewParams applicationParams,
      boolean programSlugUrlsEnabled) {
    setErrorContextForFormModal(
        context,
        getFormAction(
            applicationParams, ApplicantRequestedAction.PREVIOUS_BLOCK, programSlugUrlsEnabled),
        MessageKey.MODAL_ERROR_SAVING_CONTENT_PREVIOUS.getKeyName(),
        MessageKey.MODAL_ERROR_SAVING_CONTINUE_BUTTON_PREVIOUS.getKeyName(),
        previousWithoutSaving(applicationParams, programSlugUrlsEnabled));
  }

  // Function to set context for the review action
  private void setErrorContextForReview(
      ThymeleafModule.PlayThymeleafContext context,
      ApplicationBaseViewParams applicationParams,
      boolean programSlugUrlsEnabled) {
    setErrorContextForFormModal(
        context,
        getFormAction(
            applicationParams, ApplicantRequestedAction.REVIEW_PAGE, programSlugUrlsEnabled),
        MessageKey.MODAL_ERROR_SAVING_CONTENT_REVIEW.getKeyName(),
        MessageKey.MODAL_ERROR_SAVING_CONTINUE_BUTTON_REVIEW.getKeyName(),
        reviewWithoutSaving(applicationParams, programSlugUrlsEnabled));
  }

  private String getFormAction(
      ApplicationBaseViewParams params,
      ApplicantRequestedAction nextAction,
      boolean programSlugUrlsEnabled) {
    if (programSlugUrlsEnabled) {
      return applicantRoutes
          .updateBlock(
              params.profile(),
              params.applicantId(),
              params.programSlug(),
              params.block().getId(),
              params.inReview(),
              nextAction)
          .url();
    }
    return applicantRoutes
        .updateBlock(
            params.profile(),
            params.applicantId(),
            params.programId(),
            params.block().getId(),
            params.inReview(),
            nextAction)
        .url();
  }

  private String redirectWithFile(ApplicationBaseViewParams params) {
    return params.baseUrl()
        + applicantRoutes
            .addFile(
                params.profile(),
                params.applicantId(),
                params.programId(),
                params.block().getId(),
                params.inReview())
            .url();
  }

  private String previousWithoutSaving(
      ApplicationBaseViewParams params, boolean programSlugUrlsEnabled) {
    if (programSlugUrlsEnabled) {
      return params
          .applicantRoutes()
          .blockPreviousOrReview(
              params.profile(),
              params.applicantId(),
              params.programSlug(),
              params.blockIndex(),
              params.inReview())
          .url();
    }
    return params
        .applicantRoutes()
        .blockPreviousOrReview(
            params.profile(),
            params.applicantId(),
            params.programId(),
            params.blockIndex(),
            params.inReview())
        .url();
  }

  private String reviewWithoutSaving(
      ApplicationBaseViewParams params, boolean programSlugUrlsEnabled) {
    if (programSlugUrlsEnabled) {
      return params
          .applicantRoutes()
          .review(params.profile(), params.applicantId(), params.programSlug())
          .url();
    }
    return params
        .applicantRoutes()
        .review(params.profile(), params.applicantId(), params.programId())
        .url();
  }

  private String index(ApplicationBaseViewParams params) {
    // index() does the TI evaluation.
    return params.applicantRoutes().index(params.profile(), params.applicantId()).url();
  }

  private String programOverview(ApplicationBaseViewParams params) {
    if (params.profile().isTrustedIntermediary()) {
      return params
          .applicantRoutes()
          .show(params.profile(), params.applicantId(), params.programSlug())
          .url();
    }
    return params.applicantRoutes().show(params.programSlug()).url();
  }

  private String getFileUploadSignedRequestKey(ApplicationBaseViewParams params) {
    return ApplicantFileNameFormatter.formatFileUploadQuestionFilename(
        params.applicantId(), params.programId(), params.block().getId());
  }

  // Returns a mapping from Question ID to Renderer params for that question.
  private Map<Long, ApplicantQuestionRendererParams> getApplicantQuestionRendererParams(
      ApplicationBaseViewParams params) {
    AtomicInteger errorCount = new AtomicInteger(0);

    return params.block().getVisibleQuestions().stream()
        .collect(
            Collectors.toMap(
                question -> question.getQuestionDefinition().getId(),
                question -> {
                  if (question.hasErrors()) {
                    errorCount.incrementAndGet();
                  }
                  ApplicantQuestionRendererParams.Builder paramsBuilder =
                      ApplicantQuestionRendererParams.builder()
                          .setMessages(params.messages())
                          .setErrorDisplayMode(params.errorDisplayMode())
                          .setAutofocus(
                              calculateAutoFocusTarget(
                                  params.errorDisplayMode(),
                                  params.block().hasErrors(),
                                  errorCount.get()));
                  if (question.getType().equals(QuestionType.MAP)) {
                    paramsBuilder.setGeoJson(getQuestionGeoJsonData(question));
                  }

                  if (params.block().isFileUpload()) {
                    StorageUploadRequest signedRequest =
                        params
                            .applicantStorageClient()
                            .getSignedUploadRequest(
                                getFileUploadSignedRequestKey(params), redirectWithFile(params));
                    paramsBuilder.setSignedFileUploadRequest(signedRequest);
                  }

                  QuestionDefinition qd = question.getQuestionDefinition();
                  if (qd.getImageFileKey().isPresent() && !qd.getImageFileKey().get().isBlank()) {
                    String fileKey = qd.getImageFileKey().get();
                    if (PublicFileNameFormatter.isFileKeyForPublicQuestionImage(fileKey)) {
                      paramsBuilder.setQuestionImageUrl(
                          publicStorageClient.getPublicDisplayUrl(fileKey));
                      qd.getLocalizedImageDescription()
                          .map(desc -> desc.getOrDefault(params.messages().lang().toLocale()))
                          .ifPresent(paramsBuilder::setQuestionImageAltText);
                    }
                  }

                  return paramsBuilder.build();
                }));
  }

  private FeatureCollection getQuestionGeoJsonData(ApplicantQuestion question) {
    String geoJsonEndpoint =
        ((MapValidationPredicates) question.getQuestionDefinition().getValidationPredicates())
            .geoJsonEndpoint();

    Optional<GeoJsonDataModel> maybeExistingGeoJsonDataRow =
        mapDataRepository
            .getMostRecentGeoJsonDataRowForEndpoint(geoJsonEndpoint)
            .toCompletableFuture()
            .join();

    if (maybeExistingGeoJsonDataRow.isEmpty()) {
      // TODO(#11078): Failure state for missing GeoJSON data
      throw new IllegalStateException(
          String.format(
              "No GeoJSON data found for %s question.",
              question.getQuestionDefinition().getName()));
    }

    FeatureCollection geoJson = maybeExistingGeoJsonDataRow.get().getGeoJson();

    // Preserve original IDs and selected state in properties because MapLibre
    // only preserves properties when processing click events
    MapQuestion mapQuestion = question.createMapQuestion();
    List<Feature> geoJsonWithUpdatedProperties =
        geoJson.features().stream()
            .map(
                feature -> {
                  HashMap<String, String> updatedProperties = new HashMap<>(feature.properties());
                  updatedProperties.put("originalId", feature.id());
                  updatedProperties.put(
                      "selected", String.valueOf(mapQuestion.locationIsSelected(feature.id())));
                  return new Feature(
                      feature.type(), feature.geometry(), updatedProperties, feature.id());
                })
            .collect(Collectors.toList());

    return new FeatureCollection(geoJson.type(), geoJsonWithUpdatedProperties);
  }

  private String getGoBackToAdminUrl(ApplicationBaseViewParams params) {
    return controllers.admin.routes.AdminProgramPreviewController.back(params.programId()).url();
  }

  // One field at most should be autofocused on the page. If there are errors, it
  // should be the first field with an error of the first question with errors.
  // Prior to the North Star work, if there were no errors, we would focus on the
  // first field of the question selected in the review page. However, the North
  // Star review page has the user choose a block to answer instead of an
  // individual question, so we leave no focus target to avoid skipping content.
  @VisibleForTesting
  static ApplicantQuestionRendererParams.AutoFocusTarget calculateAutoFocusTarget(
      ApplicantQuestionRendererParams.ErrorDisplayMode errorDisplayMode,
      boolean formHasErrors,
      int errorCount) {
    if (formHasErrors
        && ApplicantQuestionRendererParams.ErrorDisplayMode.shouldShowErrors(errorDisplayMode)
        && errorCount == 1) {
      return ApplicantQuestionRendererParams.AutoFocusTarget.FIRST_ERROR;
    }
    return ApplicantQuestionRendererParams.AutoFocusTarget.NONE;
  }

  /**
   * Adds the initial-question context variables consumed by the enumerator fragment: the initial
   * question's {@link QuestionType} (used to branch to the correct per-type fragment) and one
   * contextualized {@link ApplicantQuestion} per existing entity so its inputs resolve to the right
   * per-entity paths.
   */
  private void setInitialQuestionContext(
      ThymeleafModule.PlayThymeleafContext context, ApplicationBaseViewParams params) {
    List<ApplicantQuestion> contextualizedInitialQuestions =
        params.block().getContextualizedInitialQuestions();
    context.setVariable("initialQuestionType", params.block().getInitialQuestion().get().getType());
    context.setVariable("contextualizedInitialQuestions", contextualizedInitialQuestions);
    context.setVariable(
        "enumeratorQuestion", params.block().getEnumeratorQuestion().createEnumeratorQuestion());
    context.setVariable(
        "hxAddEnumeratorEntityUrl",
        applicantRoutes
            .hxAddEnumeratorEntity(
                params.profile(), params.applicantId(), params.programId(), params.block().getId())
            .url());
    // Build separate renderer params per entity so autofocus is calculated within a single
    // entity answer. As with the standalone questions in getApplicantQuestionRendererParams,
    // a running error count lets calculateAutoFocusTarget focus only the first entity row that has
    // an error.
    AtomicInteger errorCount = new AtomicInteger(0);
    List<ApplicantQuestionRendererParams.AutoFocusTarget> autofocusTargets =
        contextualizedInitialQuestions.stream()
            .map(
                initialQuestion -> {
                  if (initialQuestion.hasErrors()) {
                    errorCount.incrementAndGet();
                  }
                  return calculateAutoFocusTarget(
                      params.errorDisplayMode(), params.block().hasErrors(), errorCount.get());
                })
            .collect(Collectors.toCollection(ArrayList::new));
    // A list-level error (required, too few or too many items, duplicate names) has no field of its
    // own. When no row has its own error to focus, focus the first row's first field, whose
    // description starts with the list-level error, so the error is read. With no rows, the
    // fragment autofocuses the Add button instead.
    if (!autofocusTargets.isEmpty()
        && autofocusTargets.stream()
            .noneMatch(ApplicantQuestionRendererParams.AutoFocusTarget.FIRST_ERROR::equals)
        && showsListLevelErrors(params)) {
      autofocusTargets.set(0, ApplicantQuestionRendererParams.AutoFocusTarget.FIRST_FIELD);
    }
    List<ApplicantQuestionRendererParams> initialQuestionRendererParamsList =
        autofocusTargets.stream()
            .map(
                autofocusTarget ->
                    ApplicantQuestionRendererParams.builder()
                        .setMessages(params.messages())
                        .setErrorDisplayMode(params.errorDisplayMode())
                        .setAutofocus(autofocusTarget)
                        .build())
            .collect(Collectors.toList());
    context.setVariable("initialQuestionRendererParamsList", initialQuestionRendererParamsList);
  }

  /**
   * Returns true if the enumerator on this block has list-level errors to show, using the same
   * initial-question-flow signal as the enumerator fragment so a blank entity name in the new flow
   * isn't counted.
   */
  private static boolean showsListLevelErrors(ApplicationBaseViewParams params) {
    if (!ApplicantQuestionRendererParams.ErrorDisplayMode.shouldShowErrors(
        params.errorDisplayMode())) {
      return false;
    }
    ApplicantQuestion enumerator = params.block().getEnumeratorQuestion();
    // TODO(#11943): Part of the initialQuestionFlowIsActive signal; call createEnumeratorQuestion()
    // with no args when removing the blank-name check in EnumeratorQuestion.
    var listErrors =
        enumerator
            .createEnumeratorQuestion(params.block().initialQuestionTypeIfFlowIsActive())
            .getValidationErrors()
            .get(enumerator.getContextualizedPath());
    return listErrors != null && !listErrors.isEmpty();
  }

  /**
   * Renders a single new enumerator repeated entity row for the HTMX add-entity flow. When the row
   * is the first entity, its aria references the enumerator title/help, whose element ids are
   * derived from {@code enumeratorQuestionId}. For subsequent rows the enumerator id is unused.
   */
  public String hxRenderNewEnumeratorEntityRow(
      Request request,
      ApplicantQuestion contextualizedInitialQuestion,
      ApplicantQuestion enumeratorApplicantQuestion,
      int entityIndex,
      String enumeratorQuestionId,
      play.i18n.Messages messages) {
    ThymeleafModule.PlayThymeleafContext context = playThymeleafContextFactory.create(request);
    context.setVariable("contextualizedInitialQuestion", contextualizedInitialQuestion);
    context.setVariable("initialQuestionType", contextualizedInitialQuestion.getType());
    context.setVariable(
        "enumeratorQuestion", enumeratorApplicantQuestion.createEnumeratorQuestion());
    context.setVariable("entityIndex", entityIndex);
    context.setVariable("questionId", enumeratorQuestionId);
    context.setVariable("stateAbbreviations", AddressQuestion.STATE_ABBREVIATIONS);
    context.setVariable("nameSuffixOptions", Suffix.values());
    context.setVariable(
        "isNameSuffixEnabled", settingsManifest.getNameSuffixDropdownEnabled(request));
    // A brand new entity row has no answers yet, so never shows errors.
    context.setVariable(
        "initialQuestionRendererParams",
        ApplicantQuestionRendererParams.builder()
            .setMessages(messages)
            .setErrorDisplayMode(ApplicantQuestionRendererParams.ErrorDisplayMode.HIDE_ERRORS)
            .setAutofocus(ApplicantQuestionRendererParams.AutoFocusTarget.NONE)
            .build());

    return templateEngine.process("questiontypes/EnumeratorNewEntityRowPartial", context);
  }

  private void addFileUploadParameters(
      Request request,
      ApplicationBaseViewParams params,
      ThymeleafModule.PlayThymeleafContext context) {
    context.setVariable("fileUploadViewStrategy", fileUploadViewStrategy);
    context.setVariable("fileUploadFooterTags", fileUploadViewStrategy.footerTags(request));
    context.setVariable("maxFileSizeMb", params.applicantStorageClient().getFileLimitMb());
    context.setVariable(
        "fileUploadAllowedFileTypeSpecifiers",
        settingsManifest
            .getFileUploadAllowedFileTypeSpecifiers()
            .orElse(ALLOWED_FILE_TYPE_SPECIFIERS_FALLBACK));
    context.setVariable(
        "fileUploadAcceptedTypeNames",
        FileTypeSpecifier.displayNames(
            settingsManifest
                .getFileUploadAllowedFileTypeSpecifiers()
                .orElse(ALLOWED_FILE_TYPE_SPECIFIERS_FALLBACK),
            params.messages().lang().toLocale()));

    final String previousBlockRoute;
    final String reviewRoute;
    if (settingsManifest.getProgramSlugUrlsEnabled(request)) {
      previousBlockRoute =
          applicantRoutes
              .blockPreviousOrReview(
                  params.profile(),
                  params.applicantId(),
                  params.programSlug(),
                  params.blockIndex(),
                  params.inReview())
              .url();

      reviewRoute =
          applicantRoutes
              .review(params.profile(), params.applicantId(), params.programSlug())
              .url();
    } else {
      previousBlockRoute =
          applicantRoutes
              .blockPreviousOrReview(
                  params.profile(),
                  params.applicantId(),
                  params.programId(),
                  params.blockIndex(),
                  params.inReview())
              .url();
      reviewRoute =
          applicantRoutes.review(params.profile(), params.applicantId(), params.programId()).url();
    }

    context.setVariable("previousBlockWithoutFile", params.baseUrl() + previousBlockRoute);
    context.setVariable("reviewPageWithoutFile", params.baseUrl() + reviewRoute);
  }
}
