package services.applicant;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.CiviFormProfile;
import com.google.auto.value.AutoValue;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.typesafe.config.Config;
import io.ebean.DB;
import io.ebean.Database;
import io.ebean.Transaction;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationEventModel;
import models.ApplicationModel;
import models.DisplayMode;
import models.EligibilityDetermination;
import models.LifecycleStage;
import models.ProgramModel;
import models.ProgramNotificationPreference;
import models.StoredFileModel;
import models.VersionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.i18n.Lang;
import play.i18n.Messages;
import play.i18n.MessagesApi;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http.Request;
import repository.AccountRepository;
import repository.ApplicationEventRepository;
import repository.ApplicationRepository;
import repository.ApplicationStatusesRepository;
import repository.ProgramRepository;
import repository.StoredFileRepository;
import repository.TimeFilter;
import repository.VersionRepository;
import services.Address;
import services.DeploymentType;
import services.LocalizedStrings;
import services.MessageKey;
import services.Path;
import services.PhoneValidationResult;
import services.PhoneValidationUtils;
import services.apibridge.ApiBridgeProcessor;
import services.applicant.ApplicantPersonalInfo.Representation;
import services.applicant.exception.ApplicantNotFoundException;
import services.applicant.exception.ApplicationNotEligibleException;
import services.applicant.exception.ApplicationOutOfDateException;
import services.applicant.exception.ApplicationSubmissionException;
import services.applicant.exception.ProgramBlockNotFoundException;
import services.applicant.predicate.JsonPathPredicateGeneratorFactory;
import services.applicant.question.AddressQuestion;
import services.applicant.question.ApplicantQuestion;
import services.applicant.question.DateQuestion;
import services.applicant.question.PhoneQuestion;
import services.applicant.question.Scalar;
import services.application.ApplicationEventDetails;
import services.cloud.ApplicantFileNameFormatter;
import services.email.EmailSendClient;
import services.geo.AddressLocation;
import services.geo.AddressSuggestion;
import services.geo.AddressSuggestionGroup;
import services.geo.CorrectedAddressState;
import services.geo.esri.EsriClient;
import services.program.BlockDefinition;
import services.program.EligibilityDefinition;
import services.program.PathNotInBlockException;
import services.program.ProgramDefinition;
import services.program.ProgramNotFoundException;
import services.program.ProgramQuestionDefinition;
import services.program.ProgramQuestionDefinitionNotFoundException;
import services.program.ProgramService;
import services.program.ProgramType;
import services.question.PrimaryApplicantInfoTag;
import services.question.exceptions.InvalidQuestionTypeException;
import services.question.exceptions.UnsupportedQuestionTypeException;
import services.question.exceptions.UnsupportedScalarTypeException;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionType;
import services.question.types.ScalarType;
import services.settings.SettingsManifest;
import services.statuses.StatusDefinitions;
import views.applicant.addresscorrection.AddressCorrectionBlockView;

/**
 * The service responsible for accessing the Applicant resource. Applicants can view program
 * applications defined by the {@link services.program.ProgramService} as a series of {@link
 * Block}s, one per-page. When an applicant submits the form for a Block the ApplicantService is
 * responsible for validating and persisting their answers and then providing the next Block for
 * them to view, if any.
 */
public final class ApplicantService {
  private static final Logger logger = LoggerFactory.getLogger(ApplicantService.class);

  private final ApplicationEventRepository applicationEventRepository;
  private final ApplicationRepository applicationRepository;
  private final AccountRepository accountRepository;
  private final StoredFileRepository storedFileRepository;
  private final JsonPathPredicateGeneratorFactory jsonPathPredicateGeneratorFactory;
  private final VersionRepository versionRepository;
  private final ProgramRepository programRepository;
  private final ApplicationStatusesRepository applicationStatusesRepository;
  private final ProgramService programService;
  private final ApplicationScoreCalculator applicationScoreCalculator;
  private final EmailSendClient emailSendClient;
  private final Clock clock;
  private final String baseUrl;
  private final boolean isStaging;
  private final ClassLoaderExecutionContext classLoaderExecutionContext;
  private final String stagingProgramAdminNotificationMailingList;
  private final String stagingTiNotificationMailingList;
  private final String stagingApplicantNotificationMailingList;
  private final ServiceAreaUpdateResolver serviceAreaUpdateResolver;
  private final EsriClient esriClient;
  private final MessagesApi messagesApi;
  private final Database database;
  private final ApiBridgeProcessor apiBridgeProcessor;
  private final SettingsManifest settingsManifest;

  @Inject
  public ApplicantService(
      ApplicationEventRepository applicationEventRepository,
      ApplicationRepository applicationRepository,
      AccountRepository accountRepository,
      VersionRepository versionRepository,
      ProgramRepository programRepository,
      StoredFileRepository storedFileRepository,
      JsonPathPredicateGeneratorFactory jsonPathPredicateGeneratorFactory,
      ApplicationStatusesRepository applicationStatusesRepository,
      ProgramService programService,
      ApplicationScoreCalculator applicationScoreCalculator,
      EmailSendClient emailSendClient,
      Clock clock,
      Config configuration,
      ClassLoaderExecutionContext classLoaderExecutionContext,
      DeploymentType deploymentType,
      ServiceAreaUpdateResolver serviceAreaUpdateResolver,
      EsriClient esriClient,
      MessagesApi messagesApi,
      ApiBridgeProcessor apiBridgeProcessor,
      SettingsManifest settingsManifest) {
    this.applicationEventRepository = checkNotNull(applicationEventRepository);
    this.applicationRepository = checkNotNull(applicationRepository);
    this.accountRepository = checkNotNull(accountRepository);
    this.versionRepository = checkNotNull(versionRepository);
    this.programRepository = checkNotNull(programRepository);
    this.storedFileRepository = checkNotNull(storedFileRepository);
    this.jsonPathPredicateGeneratorFactory = checkNotNull(jsonPathPredicateGeneratorFactory);
    this.applicationStatusesRepository = checkNotNull(applicationStatusesRepository);
    this.programService = checkNotNull(programService);
    this.applicationScoreCalculator = checkNotNull(applicationScoreCalculator);
    this.emailSendClient = checkNotNull(emailSendClient);
    this.clock = checkNotNull(clock);
    this.classLoaderExecutionContext = checkNotNull(classLoaderExecutionContext);
    this.serviceAreaUpdateResolver = checkNotNull(serviceAreaUpdateResolver);
    this.messagesApi = checkNotNull(messagesApi);

    this.baseUrl = checkNotNull(configuration).getString("base_url");
    this.isStaging = checkNotNull(deploymentType).isStaging();
    this.stagingProgramAdminNotificationMailingList =
        checkNotNull(configuration).getString("staging_program_admin_notification_mailing_list");
    this.stagingTiNotificationMailingList =
        checkNotNull(configuration).getString("staging_ti_notification_mailing_list");
    this.stagingApplicantNotificationMailingList =
        checkNotNull(configuration).getString("staging_applicant_notification_mailing_list");
    this.esriClient = checkNotNull(esriClient);
    this.database = DB.getDefault();
    this.apiBridgeProcessor = checkNotNull(apiBridgeProcessor);
    this.settingsManifest = checkNotNull(settingsManifest);
  }

  /** Create a new {@link ApplicantModel}. */
  public CompletionStage<ApplicantModel> createApplicant() {

    ApplicantModel applicant = new ApplicantModel();
    return accountRepository.insertApplicant(applicant).thenApply(_ -> applicant);
  }

  /**
   * Get a {@link ReadOnlyApplicantProgramService} which implements synchronous, in-memory read
   * behavior relevant to an applicant for a specific program.
   *
   * <p>A ProgramNotFoundException may be thrown when the future completes if the programId does not
   * correspond to a real Program.
   *
   * @param enumeratorImprovementsEnabled whether the enumerator improvements flag is on for the
   *     current request. With it on, an enumerator's initial question must be answered for every
   *     entity before its block counts as complete.
   */
  public CompletionStage<ReadOnlyApplicantProgramService> getReadOnlyApplicantProgramService(
      long applicantId, long programId, boolean enumeratorImprovementsEnabled) {
    CompletableFuture<Optional<ApplicantModel>> applicantCompletableFuture =
        accountRepository.lookupApplicant(applicantId).toCompletableFuture();
    CompletableFuture<ProgramDefinition> programDefinitionCompletableFuture =
        programService.getFullProgramDefinitionAsync(programId).toCompletableFuture();

    return CompletableFuture.allOf(applicantCompletableFuture, programDefinitionCompletableFuture)
        .thenApplyAsync(
            (v) -> {
              ApplicantModel applicant = applicantCompletableFuture.join().get();
              ProgramDefinition programDefinition = programDefinitionCompletableFuture.join();

              return new ReadOnlyApplicantProgramService(
                  jsonPathPredicateGeneratorFactory,
                  applicant,
                  applicant.getApplicantData(),
                  programDefinition,
                  /* failedUpdates= */ ImmutableMap.of(),
                  enumeratorImprovementsEnabled);
            },
            classLoaderExecutionContext.current());
  }

  /**
   * Get a {@link ReadOnlyApplicantProgramService} from an application.
   *
   * @param enumeratorImprovementsEnabled whether the enumerator improvements flag is on. With it
   *     on, an enumerator's initial question must be answered for every entity before its block
   *     counts as complete.
   */
  public CompletionStage<ReadOnlyApplicantProgramService> getReadOnlyApplicantProgramService(
      ApplicationModel application, boolean enumeratorImprovementsEnabled) {
    try {
      return CompletableFuture.completedFuture(
          new ReadOnlyApplicantProgramService(
              jsonPathPredicateGeneratorFactory,
              application.getApplicant(),
              application.getApplicantData(),
              programService.getFullProgramDefinition(application.getProgram().id),
              /* failedUpdates= */ ImmutableMap.of(),
              enumeratorImprovementsEnabled));
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException("Cannot find a program that has applications for it.", e);
    }
  }

  /**
   * Get a {@link ReadOnlyApplicantProgramService} from an application and program definition.
   *
   * @param enumeratorImprovementsEnabled whether the enumerator improvements flag is on. With it
   *     on, an enumerator's initial question must be answered for every entity before its block
   *     counts as complete.
   */
  public ReadOnlyApplicantProgramService getReadOnlyApplicantProgramService(
      ApplicationModel application,
      ProgramDefinition programDefinition,
      boolean enumeratorImprovementsEnabled) {
    return new ReadOnlyApplicantProgramService(
        jsonPathPredicateGeneratorFactory,
        application.getApplicant(),
        application.getApplicantData(),
        programDefinition,
        /* failedUpdates= */ ImmutableMap.of(),
        enumeratorImprovementsEnabled);
  }

  /**
   * Get a {@link ReadOnlyApplicantProgramService} from applicant data and a program definition.
   *
   * @param enumeratorImprovementsEnabled whether the enumerator improvements flag is on. With it
   *     on, an enumerator's initial question must be answered for every entity before its block
   *     counts as complete.
   */
  public ReadOnlyApplicantProgramService getReadOnlyApplicantProgramService(
      ApplicantData applicantData,
      ProgramDefinition programDefinition,
      boolean enumeratorImprovementsEnabled) {
    ApplicantModel applicant = new ApplicantModel();
    applicant.setApplicantData(applicantData);
    return new ReadOnlyApplicantProgramService(
        jsonPathPredicateGeneratorFactory,
        applicant,
        applicantData,
        programDefinition,
        /* failedUpdates= */ ImmutableMap.of(),
        enumeratorImprovementsEnabled);
  }

  /**
   * Attempt to perform a set of updates to the applicant's {@link ApplicantData}. If updates are
   * valid, they are saved to storage. If not, a set of errors are returned along with the modified
   * {@link ApplicantData}, but none of the updates are persisted to storage.
   *
   * <p>Updates are atomic i.e. if any of them fail validation, none of them will be written. If
   * {@code forceUpdate} is {@code true} then updates will be written even if they fail validation.
   *
   * @return a {@link ReadOnlyApplicantProgramService} that reflects the updates. If the service
   *     cannot perform the update due to exceptions, they are wrapped in `CompletionException`s.
   *     <p>Below list all possible exceptions:
   *     <p>
   *     <ul>
   *       <li>`ApplicantNotFoundException` - Invalid applicantId is given.
   *       <li>`IllegalArgumentException` - Invalid paths that collide with reserved keys.
   *       <li>`PathNotInBlockException` - Specified paths do not point to any scalars defined in
   *           the block.
   *       <li>`ProgramBlockNotFoundException` - Invalid combination of programId and blockId is
   *           given.
   *       <li>`ProgramNotFoundException` - Specified programId does not correspond to a real
   *           Program.
   *       <li>`UnsupportedScalarTypeException` - Specified paths point to an unsupported type of
   *           scalar.
   *     </ul>
   */
  public CompletionStage<ReadOnlyApplicantProgramService> stageAndUpdateIfValid(
      long applicantId,
      long programId,
      String blockId,
      ImmutableMap<String, String> updateMap,
      boolean addressServiceAreaValidationEnabled,
      boolean forceUpdate,
      boolean apiBridgeEnabled,
      boolean enumeratorImprovementsEnabled) {
    return stageAndUpdateIfValid(
        applicantId,
        programId,
        blockId,
        updateMap,
        addressServiceAreaValidationEnabled,
        forceUpdate,
        apiBridgeEnabled,
        enumeratorImprovementsEnabled,
        /* allowAddressDerivedScalars= */ false);
  }

  /**
   * Same as {@link #stageAndUpdateIfValid(long, long, String, ImmutableMap, boolean, boolean,
   * boolean, boolean)}, but accepts the address scalars the geocoding service derives (corrected,
   * latitude, longitude and well known ID). Only call this with values built from a suggestion the
   * server itself fetched from the geocoding service, never from request data.
   */
  public CompletionStage<ReadOnlyApplicantProgramService> stageAndUpdateIfValidForAddressCorrection(
      long applicantId,
      long programId,
      String blockId,
      ImmutableMap<String, String> updateMap,
      boolean addressServiceAreaValidationEnabled,
      boolean forceUpdate,
      boolean apiBridgeEnabled,
      boolean enumeratorImprovementsEnabled) {
    return stageAndUpdateIfValid(
        applicantId,
        programId,
        blockId,
        updateMap,
        addressServiceAreaValidationEnabled,
        forceUpdate,
        apiBridgeEnabled,
        enumeratorImprovementsEnabled,
        /* allowAddressDerivedScalars= */ true);
  }

  private CompletionStage<ReadOnlyApplicantProgramService> stageAndUpdateIfValid(
      long applicantId,
      long programId,
      String blockId,
      ImmutableMap<String, String> updateMap,
      boolean addressServiceAreaValidationEnabled,
      boolean forceUpdate,
      boolean apiBridgeEnabled,
      boolean enumeratorImprovementsEnabled,
      boolean allowAddressDerivedScalars) {
    ImmutableSet<Update> updates =
        updateMap.entrySet().stream()
            .map(entry -> Update.create(Path.create(entry.getKey()), entry.getValue()))
            .collect(ImmutableSet.toImmutableSet());

    // Ensures updates do not collide with metadata scalars. "keyName[]" collides with "keyName".
    boolean updatePathsContainReservedKeys =
        updates.stream()
            .map(Update::path)
            .map(path -> path.isArrayElement() ? path.withoutArrayReference() : path)
            .anyMatch(path -> Scalar.getMetadataScalarKeys().contains(path.keyName()));
    if (updatePathsContainReservedKeys) {
      return CompletableFuture.failedFuture(
          new IllegalArgumentException("Path contained reserved scalar key"));
    }

    // Score keys are written only at submit time and are never applicant-updatable, so reject
    // updates that target one. Enumerator entity paths such as applicant.score[0] are exempt.
    boolean updatePathsContainScoreKeys =
        updates.stream().map(Update::path).anyMatch(ApplicantService::isReservedScoreUpdatePath);

    if (updatePathsContainScoreKeys) {
      return CompletableFuture.failedFuture(
          new IllegalArgumentException("Path contained reserved score key"));
    }

    // Address scalars derived from the geocoding service decide service area eligibility, so only
    // the address correction flow may set them. Empty values are fine: they clear the stored
    // scalar when the street address changes.
    if (!allowAddressDerivedScalars
        && updates.stream()
            .anyMatch(update -> isReservedAddressDerivedUpdate(update.path(), update.value()))) {
      return CompletableFuture.failedFuture(
          new IllegalArgumentException("Path contained reserved address scalar key"));
    }

    return stageAndUpdateIfValid(
        applicantId,
        programId,
        blockId,
        updateMap,
        updates,
        addressServiceAreaValidationEnabled,
        forceUpdate,
        apiBridgeEnabled,
        enumeratorImprovementsEnabled,
        allowAddressDerivedScalars);
  }

  /**
   * Returns true if setting the given path to the given value writes a non-empty address scalar the
   * server must derive. Enumerator entity paths such as {@code applicant.latitude[0]} are exempt.
   */
  @VisibleForTesting
  static boolean isReservedAddressDerivedUpdate(Path path, String value) {
    Path keyPath = path.isArrayElement() ? path.withoutArrayReference() : path;
    return Scalar.getAddressDerivedScalarKeys().contains(keyPath.keyName())
        && !isEnumeratorEntityPath(path)
        && !value.isEmpty();
  }

  /**
   * Returns true if an applicant update to the given path would write one of the reserved score
   * keys ({@link Scalar#getScoreScalarKeys()}).
   *
   * <p>The check looks at the path's final key with any array index stripped. Enumerator entity
   * updates are the one exception: they address the question's array element directly, e.g. {@code
   * applicant.score[0]} for an enumerator admin-named "score", and every segment below the root is
   * an array element. A score array always hangs off a plain question segment ({@code
   * applicant.toppings.scores[0]}), so entity paths are never a score key write.
   */
  @VisibleForTesting
  static boolean isReservedScoreUpdatePath(Path path) {
    Path keyPath = path.isArrayElement() ? path.withoutArrayReference() : path;
    if (!Scalar.getScoreScalarKeys().contains(keyPath.keyName())) {
      return false;
    }

    return !isEnumeratorEntityPath(path);
  }

  /** Returns true if the path addresses an enumerator entity rather than a scalar. */
  private static boolean isEnumeratorEntityPath(Path path) {
    ImmutableList<String> segments = path.segments();
    if (segments.size() < 2) {
      return false;
    }

    for (int i = 1; i < segments.size(); i++) {
      if (!Path.create(segments.get(i)).isArrayElement()) {
        return false;
      }
    }
    return true;
  }

  private CompletionStage<ReadOnlyApplicantProgramService> stageAndUpdateIfValid(
      long applicantId,
      long programId,
      String blockId,
      ImmutableMap<String, String> updateMap,
      ImmutableSet<Update> updates,
      boolean addressServiceAreaValidationEnabled,
      boolean forceUpdate,
      boolean apiBridgeEnabled,
      boolean enumeratorImprovementsEnabled,
      boolean allowAddressDerivedScalars) {
    CompletableFuture<Optional<ApplicantModel>> applicantCompletableFuture =
        accountRepository.lookupApplicant(applicantId).toCompletableFuture();

    CompletableFuture<ProgramDefinition> programDefinitionCompletableFuture =
        programService.getFullProgramDefinitionAsync(programId).toCompletableFuture();

    return CompletableFuture.allOf(applicantCompletableFuture, programDefinitionCompletableFuture)
        .thenComposeAsync(
            (v) -> {
              Optional<ApplicantModel> applicantMaybe = applicantCompletableFuture.join();
              if (applicantMaybe.isEmpty()) {
                return CompletableFuture.failedFuture(new ApplicantNotFoundException(applicantId));
              }
              ApplicantModel applicant = applicantMaybe.get();

              // Create a ReadOnlyApplicantProgramService and get the current block.
              ProgramDefinition programDefinition = programDefinitionCompletableFuture.join();
              ApplicantData applicantData = applicant.getApplicantData();
              ReadOnlyApplicantProgramService readOnlyApplicantProgramServiceBeforeUpdate =
                  new ReadOnlyApplicantProgramService(
                      jsonPathPredicateGeneratorFactory,
                      applicant,
                      applicantData,
                      programDefinition,
                      /* failedUpdates= */ ImmutableMap.of(),
                      enumeratorImprovementsEnabled);
              Optional<Block> maybeBlockBeforeUpdate =
                  readOnlyApplicantProgramServiceBeforeUpdate.getActiveBlock(blockId);
              if (maybeBlockBeforeUpdate.isEmpty()) {
                return CompletableFuture.failedFuture(
                    new ProgramBlockNotFoundException(programId, blockId));
              }
              Block blockBeforeUpdate = maybeBlockBeforeUpdate.get();

              boolean shouldCheckServiceAreaValidation =
                  addressServiceAreaValidationEnabled
                      && blockBeforeUpdate.getLeafAddressNodeServiceAreaIds().isPresent();

              Optional<ApplicantQuestion> maybeAddressQuestion =
                  blockBeforeUpdate.getAddressQuestionWithCorrectionEnabled();
              if (maybeAddressQuestion.isPresent()) {
                AddressQuestion addressQuestion =
                    maybeAddressQuestion.get().createAddressQuestion();
                // Only check service area validation if
                //  1. The address has changed from the previously corrected one
                //  2. This is the applicant's first time filling out the question and it has not
                // yet gone through correction
                // In case 2 we still need to pass the question through the
                // serviceAreaUpdateResolver so that it can return an empty serviceAreaUpdate which
                // is expected in the rest of the logic
                shouldCheckServiceAreaValidation =
                    shouldCheckServiceAreaValidation
                        && (addressQuestion.hasChanges(updateMap)
                            || addressQuestion.needsAddressCorrection());
              }

              if (!allowAddressDerivedScalars) {
                clearStaleAddressDerivedData(applicantData, blockBeforeUpdate, updateMap);
              }

              if (shouldCheckServiceAreaValidation) {
                return serviceAreaUpdateResolver
                    .getServiceAreaUpdate(blockBeforeUpdate, updateMap)
                    .thenComposeAsync(
                        (serviceAreaUpdate) -> {
                          return stageAndUpdateIfValid(
                              applicant,
                              blockBeforeUpdate,
                              programDefinition,
                              updates,
                              serviceAreaUpdate,
                              forceUpdate,
                              apiBridgeEnabled,
                              enumeratorImprovementsEnabled);
                        },
                        classLoaderExecutionContext.current());
              }

              return stageAndUpdateIfValid(
                  applicant,
                  blockBeforeUpdate,
                  programDefinition,
                  updates,
                  Optional.empty(),
                  forceUpdate,
                  apiBridgeEnabled,
                  enumeratorImprovementsEnabled);
            },
            classLoaderExecutionContext.current())
        .thenCompose(
            (v) ->
                applicationRepository
                    .createOrUpdateDraft(applicantId, programId)
                    .thenApplyAsync(appDraft -> v));
  }

  /**
   * Removes the corrected address, coordinates and service area results for each address question
   * whose address the update changes. They describe the old address, and the address correction
   * flow and service area check write new ones. Only applies to updates from outside the address
   * correction flow, and only saves if the update does.
   */
  private static void clearStaleAddressDerivedData(
      ApplicantData applicantData, Block block, ImmutableMap<String, String> updateMap) {
    block.getVisibleQuestions().stream()
        .filter(question -> question.getType() == QuestionType.ADDRESS)
        .map(ApplicantQuestion::createAddressQuestion)
        .filter(addressQuestion -> addressQuestion.hasChanges(updateMap))
        .flatMap(
            addressQuestion ->
                Stream.of(
                    addressQuestion.getCorrectedPath(),
                    addressQuestion.getLatitudePath(),
                    addressQuestion.getLongitudePath(),
                    addressQuestion.getWellKnownIdPath(),
                    addressQuestion.getServiceAreasPath()))
        .forEach(applicantData::maybeDelete);
  }

  private CompletionStage<ReadOnlyApplicantProgramService> stageAndUpdateIfValid(
      ApplicantModel applicant,
      Block blockBeforeUpdate,
      ProgramDefinition programDefinition,
      ImmutableSet<Update> updates,
      Optional<ServiceAreaUpdate> serviceAreaUpdate,
      boolean forceUpdate,
      boolean apiBridgeEnabled,
      boolean enumeratorImprovementsEnabled) {
    UpdateMetadata updateMetadata = UpdateMetadata.create(programDefinition.id(), clock.millis());
    ImmutableMap<Path, String> failedUpdates;
    try {
      failedUpdates =
          stageUpdates(
              applicant.getApplicantData(),
              blockBeforeUpdate,
              updateMetadata,
              updates,
              serviceAreaUpdate);
    } catch (UnsupportedScalarTypeException | PathNotInBlockException e) {
      return CompletableFuture.failedFuture(e);
    }

    ReadOnlyApplicantProgramService roApplicantProgramService =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicant.getApplicantData(),
            programDefinition,
            failedUpdates,
            enumeratorImprovementsEnabled);

    Optional<Block> blockMaybe =
        roApplicantProgramService.getActiveBlock(blockBeforeUpdate.getId());
    if (forceUpdate || (blockMaybe.isPresent() && !blockMaybe.get().hasErrors())) {

      if (apiBridgeEnabled) {
        return apiBridgeProcessor
            .callApiBridgeEndpoints(
                applicant.getApplicantData(), programDefinition.bridgeDefinitions())
            .thenComposeAsync(
                updatedApplicantData -> {
                  applicant.setApplicantData(updatedApplicantData);

                  return accountRepository
                      .updateApplicant(applicant)
                      .thenApplyAsync(
                          (finishedSaving) -> roApplicantProgramService,
                          classLoaderExecutionContext.current());
                },
                classLoaderExecutionContext.current());
      }

      return accountRepository
          .updateApplicant(applicant)
          .thenApplyAsync(
              (finishedSaving) -> roApplicantProgramService, classLoaderExecutionContext.current());
    }

    return CompletableFuture.completedFuture(roApplicantProgramService);
  }

  /**
   * Create a new active {@link ApplicationModel} for the applicant applying to the program.
   *
   * <p>An application is a snapshot of all the answers the applicant has filled in so far, along
   * with association with the applicant and a program that the applicant is applying to.
   *
   * @param submitterProfile the user that submitted the application, if it is a TI the application
   *     is associated with this profile too.
   * @param answerOptionScoringEnabled whether the answer-option scoring flag is on for this
   *     request. When true and the program version has {@code usesScoring}, scores are computed
   *     here and written to the application's snapshot.
   * @return the saved {@link ApplicationModel}. If the submission failed, a {@link
   *     ApplicationSubmissionException} is thrown and wrapped in a `CompletionException`.
   */
  public CompletionStage<ApplicationModel> submitApplication(
      long applicantId,
      long programId,
      CiviFormProfile submitterProfile,
      Request request,
      boolean answerOptionScoringEnabled) {
    boolean enumeratorImprovementsEnabled =
        settingsManifest.getEnumeratorImprovementsEnabled(request);
    if (submitterProfile.isTrustedIntermediary()) {
      return getReadOnlyApplicantProgramService(
              applicantId, programId, enumeratorImprovementsEnabled)
          .thenCompose(
              ro ->
                  validateApplicationForSubmission(ro)
                      .thenComposeAsync(
                          v -> submitterProfile.getAccount(), classLoaderExecutionContext.current())
                      .thenComposeAsync(
                          tiAccount -> {
                            ProgramDefinition pd = ro.getProgramDefinition();
                            EligibilityDetermination eligibilityDetermination =
                                calculateEligibilityDetermination(pd, ro);
                            Optional<ApplicationScores> scores =
                                calculateScores(pd, ro, answerOptionScoringEnabled);
                            return submitApplication(
                                applicantId,
                                programId,
                                /* tiSubmitterEmail= */
                                // If the TI is submitting for themselves, don't set the
                                // tiSubmitterEmail. See #5325 for more.
                                tiAccount.ownedApplicantIds().contains(applicantId)
                                    ? Optional.empty()
                                    : Optional.of(tiAccount.getEmailAddress()),
                                eligibilityDetermination,
                                scores);
                          },
                          classLoaderExecutionContext.current()));
    }

    return getReadOnlyApplicantProgramService(applicantId, programId, enumeratorImprovementsEnabled)
        .thenCompose(
            ro ->
                validateApplicationForSubmission(ro)
                    .thenCompose(
                        v -> {
                          ProgramDefinition pd = ro.getProgramDefinition();
                          EligibilityDetermination eligibilityDetermination =
                              calculateEligibilityDetermination(pd, ro);
                          Optional<ApplicationScores> scores =
                              calculateScores(pd, ro, answerOptionScoringEnabled);
                          return submitApplication(
                              applicantId,
                              programId,
                              /* tiSubmitterEmail= */ Optional.empty(),
                              eligibilityDetermination,
                              scores);
                        }));
  }

  public EligibilityDetermination calculateEligibilityDetermination(
      ProgramDefinition programDefinition,
      ReadOnlyApplicantProgramService readOnlyApplicantProgramService) {
    if (programDefinition.hasEligibilityEnabled()) {
      if (readOnlyApplicantProgramService.isApplicationNotEligible()) {
        return EligibilityDetermination.INELIGIBLE;
      } else {
        return EligibilityDetermination.ELIGIBLE;
      }
    } else {
      return EligibilityDetermination.NO_ELIGIBILITY_CRITERIA;
    }
  }

  /**
   * Set the status for the newly submitted application to the given status.
   *
   * <p>Because this is done programmatically, we insert an event without an account attached to it.
   * This should only be used when setting the application status to the default status for the
   * program.
   *
   * @param application the application on which to set the status
   * @param status the status to set the application to
   */
  private CompletionStage<ApplicationEventModel> setApplicationStatus(
      ApplicationModel application, StatusDefinitions.Status status) {
    // Set the status for the application automatically to the default status
    ApplicationEventDetails.StatusEvent statusEvent =
        ApplicationEventDetails.StatusEvent.builder()
            .setStatusText(status.statusText())
            .setEmailSent(true)
            .build();
    // Because we are doing this automatically, set the Account to empty.
    return applicationEventRepository.insertStatusEvent(
        application, /* optionalAdmin= */ Optional.empty(), statusEvent);
  }

  /**
   * Saves the answers to the applicantion's Primary Applicant Info questions into the Primary
   * Applicant Info columns in the applicants table. If the application is empty, nothing is saved.
   *
   * @param optionalApplication The application being submitted
   * @return A CompletionStage returning the application with the Primary Applicant Info columns
   *     updated on the applicant model.
   */
  CompletionStage<Optional<ApplicationModel>> savePrimaryApplicantInfoAnswers(
      Optional<ApplicationModel> optionalApplication) {
    if (optionalApplication.isEmpty()) {
      return CompletableFuture.completedFuture(optionalApplication);
    }
    ApplicationModel application = optionalApplication.get();
    ProgramModel applicationProgram = application.getProgram();
    ApplicantModel applicant = application.getApplicant();
    ApplicantData applicantData = application.getApplicantData();
    return programService
        .getFullProgramDefinition(applicationProgram)
        .thenComposeAsync(
            programDefinition -> {
              Transaction transaction = database.beginTransaction();
              programDefinition
                  .getQuestionsWithPrimaryApplicantInfoTags()
                  .forEach(
                      question -> {
                        Path path = Path.create("applicant").join(question.getQuestionNameKey());
                        question
                            .getPrimaryApplicantInfoTags()
                            .forEach(
                                tag -> {
                                  switch (tag) {
                                    case APPLICANT_NAME -> {
                                      applicant.setFirstName(
                                          applicantData
                                              .readString(path.join(Scalar.FIRST_NAME))
                                              .orElse(""));
                                      // Middle name is optional
                                      applicant.setMiddleName(
                                          applicantData
                                              .readString(path.join(Scalar.MIDDLE_NAME))
                                              .orElse(""));
                                      applicant.setLastName(
                                          applicantData
                                              .readString(path.join(Scalar.LAST_NAME))
                                              .orElse(""));
                                      // Name suffix is optional
                                      applicant.setSuffix(
                                          applicantData
                                              .readString(path.join(Scalar.NAME_SUFFIX))
                                              .orElse(""));
                                    }
                                    case APPLICANT_EMAIL ->
                                        applicant.setEmailAddress(
                                            applicantData
                                                .readString(path.join(Scalar.EMAIL))
                                                .orElse(""));
                                    case APPLICANT_PHONE ->
                                        // Country code is set automatically by setPhoneNumber
                                        applicant.setPhoneNumber(
                                            applicantData
                                                .readString(path.join(Scalar.PHONE_NUMBER))
                                                .orElse(""));
                                    case APPLICANT_DOB ->
                                        applicant.setDateOfBirth(
                                            applicantData
                                                .readDate(path.join(Scalar.DATE))
                                                .orElse(null));
                                  }
                                });
                      });
              applicant.save();
              transaction.commit();
              return CompletableFuture.completedFuture(optionalApplication);
            });
  }

  /**
   * Computes the answer-option scores for a submission, or empty when scoring does not apply.
   *
   * <p>Scores apply only when the scoring flag is on and the submitted program version has {@code
   * usesScoring}. The read-only service must be built against {@code programDefinition}, so the
   * scores resolve from the same version the application records.
   */
  private Optional<ApplicationScores> calculateScores(
      ProgramDefinition programDefinition,
      ReadOnlyApplicantProgramService roService,
      boolean answerOptionScoringEnabled) {
    if (!answerOptionScoringEnabled || !programDefinition.usesScoring()) {
      return Optional.empty();
    }

    return Optional.of(applicationScoreCalculator.calculate(roService));
  }

  @VisibleForTesting
  CompletionStage<ApplicationModel> submitApplication(
      long applicantId,
      long programId,
      Optional<String> tiSubmitterEmail,
      EligibilityDetermination eligibilityDetermination,
      Optional<ApplicationScores> scores) {
    CompletableFuture<Optional<ApplicationModel>> applicationFuture =
        applicationRepository
            .submitApplication(
                applicantId, programId, tiSubmitterEmail, eligibilityDetermination, scores)
            .thenComposeAsync(
                application -> savePrimaryApplicantInfoAnswers(application),
                classLoaderExecutionContext.current())
            .toCompletableFuture();

    return applicationFuture.thenComposeAsync(
        (v) -> {
          Optional<ApplicationModel> applicationMaybe = applicationFuture.join();
          if (applicationMaybe.isEmpty()) {
            return CompletableFuture.failedFuture(
                new ApplicationSubmissionException(applicantId, programId));
          }

          ApplicationModel application = applicationMaybe.get();
          ProgramModel applicationProgram = application.getProgram();
          ProgramDefinition programDefinition =
              programRepository.getShallowProgramDefinition(applicationProgram);
          String programName = programDefinition.adminName();
          StatusDefinitions activeStatusDefinitions =
              applicationStatusesRepository.lookupActiveStatusDefinitions(programName);
          Optional<StatusDefinitions.Status> maybeDefaultStatus =
              activeStatusDefinitions.getDefaultStatus();
          CompletableFuture<ApplicationEventModel> updateStatusFuture =
              maybeDefaultStatus
                  .map(status -> setApplicationStatus(application, status).toCompletableFuture())
                  .orElse(CompletableFuture.completedFuture(null));

          CompletableFuture<Void> notifyProgramAdminsFuture =
              CompletableFuture.runAsync(
                  () -> {
                    if (programDefinition
                        .notificationPreferences()
                        .contains(
                            ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS)) {
                      notifyProgramAdmins(applicantId, programId, application.id, programName);
                    }
                  },
                  classLoaderExecutionContext.current());

          CompletableFuture<Void> notifyTiSubmitterFuture =
              tiSubmitterEmail
                  .map(
                      email ->
                          notifyTiSubmitter(
                                  email,
                                  applicantId,
                                  application.id,
                                  programName,
                                  maybeDefaultStatus)
                              .toCompletableFuture())
                  .orElse(CompletableFuture.completedFuture(null));

          return getPersonalInfo(applicantId)
              .thenComposeAsync(
                  applicantPersonalInfo -> {
                    Optional<ImmutableSet<String>> applicantEmails =
                        getApplicantEmails(applicantPersonalInfo);

                    CompletableFuture<Void> notifyApplicantFuture;
                    if (applicantEmails.isEmpty() || applicantEmails.get().isEmpty()) {
                      notifyApplicantFuture = CompletableFuture.completedFuture(null);
                    } else {
                      ImmutableList<CompletableFuture<Void>> futures =
                          applicantEmails.get().stream()
                              .map(
                                  email -> {
                                    return notifyApplicant(
                                            applicantId,
                                            application.id,
                                            email,
                                            programDefinition,
                                            maybeDefaultStatus)
                                        .toCompletableFuture();
                                  })
                              .collect(ImmutableList.toImmutableList());
                      notifyApplicantFuture =
                          CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
                    }
                    return CompletableFuture.allOf(
                            updateStatusFuture,
                            notifyProgramAdminsFuture,
                            notifyApplicantFuture,
                            notifyTiSubmitterFuture,
                            updateStoredFileAclsForSubmit(applicantId, programId)
                                .toCompletableFuture())
                        .thenApplyAsync(
                            (ignoreVoid) -> application, classLoaderExecutionContext.current());
                  },
                  classLoaderExecutionContext.current());
        },
        classLoaderExecutionContext.current());
  }

  public Optional<ImmutableSet<String>> getApplicantEmails(
      ApplicantPersonalInfo applicantPersonalInfo) {
    return switch (applicantPersonalInfo.getType()) {
      case LOGGED_IN -> applicantPersonalInfo.loggedIn().email();
      case TI_PARTIALLY_CREATED -> applicantPersonalInfo.tiPartiallyCreated().email();
      case GUEST -> applicantPersonalInfo.guest().email();
      default -> Optional.empty();
    };
  }

  /**
   * Validates that the application is complete and correct to submit.
   *
   * <p>An application may be submitted but incomplete if the application view with submit button
   * contains stale data that has changed visibility conditions.
   *
   * @return a {@link ApplicationOutOfDateException} or {@link ApplicationNotEligibleException}
   *     wrapped in a failed future with a user visible message for the issue.
   */
  private CompletableFuture<Void> validateApplicationForSubmission(
      ReadOnlyApplicantProgramService roApplicantProgramService) {
    // Check that all blocks have been answered.
    if (!roApplicantProgramService
        .getFirstBlockRequiringAction(/* includeStatic= */ false)
        .isEmpty()) {
      throw new ApplicationOutOfDateException();
    }

    if (!roApplicantProgramService.getProgramDefinition().eligibilityIsGating()) {
      return CompletableFuture.completedFuture(null);
    }

    if (!roApplicantProgramService.isApplicationEligible()) {
      throw new ApplicationNotEligibleException();
    }

    return CompletableFuture.completedFuture(null);
  }

  /**
   * When an application is submitted, we store the name of its program in the ACLs for each file in
   * the application.
   */
  private CompletionStage<Void> updateStoredFileAclsForSubmit(long applicantId, long programId) {
    Executor executor = classLoaderExecutionContext.current();
    // The enumerator improvements flag only changes block completion and validation checks.
    // The stored file keys come from the answers to file upload questions, so the value
    // doesn't matter.
    return getReadOnlyApplicantProgramService(
            applicantId, programId, /* enumeratorImprovementsEnabled= */ false)
        .thenComposeAsync(
            roApplicantProgramService ->
                storedFileRepository
                    .lookupFiles(roApplicantProgramService.getStoredFileKeys())
                    .thenComposeAsync(
                        storedFiles -> {
                          ProgramDefinition programDefinition =
                              roApplicantProgramService.getProgramDefinition();
                          CompletableFuture<Void> future = CompletableFuture.completedFuture(null);

                          for (StoredFileModel file : storedFiles) {
                            // Only grant the program read access to files this applicant may read;
                            // a referenced key the applicant neither owns nor was granted must not
                            // delegate the file to the program's admins.
                            boolean applicantCanReadFile =
                                ApplicantFileNameFormatter.isApplicantOwnedFileKey(
                                        file.getName(), applicantId)
                                    || file.getAcls().hasApplicantReadPermission(applicantId);
                            if (!applicantCanReadFile) {
                              logger.warn(
                                  "Applicant {} referenced a stored file it is not authorized to"
                                      + " read while submitting program {}; skipping program ACL"
                                      + " grant.",
                                  applicantId,
                                  programId);
                              continue;
                            }
                            file.getAcls().addProgramToReaders(programDefinition);
                            future =
                                CompletableFuture.allOf(
                                    future,
                                    storedFileRepository.update(file).toCompletableFuture());
                          }

                          return future;
                        },
                        executor),
            executor);
  }

  /**
   * Email the program admins to inform them an application has been submitted.
   *
   * @param applicantId the ID of the applicant
   * @param programId the ID of the program
   * @param applicationId the ID of the application
   * @param programName the name of the program that was applied to
   */
  private void notifyProgramAdmins(
      long applicantId, long programId, long applicationId, String programName) {
    String viewLink =
        baseUrl
            + controllers.admin.routes.AdminApplicationController.show(
                    programId,
                    applicationId,
                    /* search= */ Optional.empty(),
                    /* fromDate= */ Optional.empty(),
                    /* toDate= */ Optional.empty(),
                    /* page= */ Optional.empty(),
                    /* selectedApplicationStatus= */ Optional.empty())
                .url();

    String subject = String.format("New application %d submitted", applicationId);
    String message =
        String.format(
            "Applicant %d submitted a new application %d to program %s.\n"
                + "View the application at %s.",
            applicantId, applicationId, programName, viewLink);
    if (isStaging) {
      emailSendClient.send(stagingProgramAdminNotificationMailingList, subject, message);
    } else {
      emailSendClient.send(
          programService.getNotificationEmailAddresses(programName), subject, message);
    }
  }

  /**
   * Email the Trusted Intermediary with either the default application email or the status' defined
   * email. Will send the default application email if the status does not have an email body
   * defined.
   *
   * @param tiEmail the email address of the Trusted Intermediary
   * @param applicantId the ID of the applicant
   * @param applicationId the ID of the application
   * @param programName the name of the program that was applied to
   * @param status the status from which to get the email body to send. Empty if no default status
   *     is set for the program.
   */
  private CompletionStage<Void> notifyTiSubmitter(
      String tiEmail,
      long applicantId,
      long applicationId,
      String programName,
      Optional<StatusDefinitions.Status> status) {
    String tiDashLink =
        baseUrl
            + controllers.ti.routes.TrustedIntermediaryController.dashboard(
                    /* nameQuery= */ Optional.empty(),
                    /* dayQuery= */ Optional.empty(),
                    /* monthQuery= */ Optional.empty(),
                    /* yearQuery= */ Optional.empty(),
                    /* page= */ Optional.of(1))
                .url();
    CompletableFuture<Optional<Locale>> localeFuture =
        getPreferredTiLocale(tiEmail).toCompletableFuture();
    return localeFuture
        .thenAcceptAsync(
            (localeMaybe) -> {
              // Not blocking since it already completed
              Locale locale = localeMaybe.orElse(LocalizedStrings.DEFAULT_LOCALE);
              Messages messages =
                  messagesApi.preferred(ImmutableSet.of(Lang.forCode(locale.toLanguageTag())));
              String subject =
                  messages.at(
                      MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_SUBJECT.getKeyName(),
                      programName,
                      applicantId);
              boolean useStatusMessage =
                  status.map(s -> s.localizedEmailBodyText().isPresent()).orElse(false);
              String message =
                  String.format(
                      "%s\n%s",
                      useStatusMessage
                          ? status.get().localizedEmailBodyText().get().getOrDefault(locale)
                          : messages.at(
                              MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_BODY.getKeyName(),
                              programName,
                              applicantId,
                              applicationId),
                      messages.at(
                          MessageKey.EMAIL_TI_MANAGE_YOUR_CLIENTS.getKeyName(), tiDashLink));
              if (isStaging) {
                emailSendClient.send(stagingTiNotificationMailingList, subject, message);
              } else {
                emailSendClient.send(tiEmail, subject, message);
              }
            },
            classLoaderExecutionContext.current())
        .toCompletableFuture();
  }

  /**
   * Email the applicant with either the default application email or the status' defined email.
   * Will send the default application email if the status does not have an email body defined.
   *
   * @param applicantId the ID of the applicant
   * @param applicationId the ID of the application
   * @param applicantEmail the applicant's email address
   * @param programDef the ProgramDefinition that the applicant applied for
   * @param status the status from which to get the email body to send. Empty if no default status
   *     is set for the program.
   */
  private CompletionStage<Void> notifyApplicant(
      long applicantId,
      long applicationId,
      String applicantEmail,
      ProgramDefinition programDef,
      Optional<StatusDefinitions.Status> status) {
    CompletableFuture<Optional<Locale>> localeFuture =
        getPreferredLocale(applicantId).toCompletableFuture();
    return localeFuture.thenAcceptAsync(
        (localeMaybe) -> {
          Locale locale = localeMaybe.orElse(LocalizedStrings.DEFAULT_LOCALE);
          boolean useStatusMessage =
              status.map(s -> s.localizedEmailBodyText().isPresent()).orElse(false);
          Messages messages =
              messagesApi.preferred(ImmutableSet.of(Lang.forCode(locale.toLanguageTag())));
          String programName = programDef.localizedName().getOrDefault(locale);
          String subject =
              messages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName);
          String message =
              String.format(
                  "%s\n%s",
                  useStatusMessage
                      ? status.get().localizedEmailBodyText().get().getOrDefault(locale)
                      : messages.at(
                          MessageKey.EMAIL_APPLICATION_RECEIVED_BODY.getKeyName(),
                          programName,
                          applicantId,
                          applicationId),
                  messages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl));
          if (isStaging) {
            emailSendClient.send(stagingApplicantNotificationMailingList, subject, message);
          } else {
            emailSendClient.send(applicantEmail, subject, message);
          }
        },
        classLoaderExecutionContext.current());
  }

  /**
   * Returns an ApplicantPersonalInfo, which represents some contact/display info for an applicant.
   */
  public CompletionStage<ApplicantPersonalInfo> getPersonalInfo(long applicantId) {
    return accountRepository
        .lookupApplicant(applicantId)
        .thenApplyAsync(
            applicant -> {
              Representation.Builder builder = Representation.builder();

              boolean hasAuthorityId =
                  applicant.isPresent()
                      && !Strings.isNullOrEmpty(applicant.get().getAccount().getAuthorityId());
              boolean isManagedByTi =
                  applicant.isPresent()
                      && applicant.get().getAccount().getManagedByGroup().isPresent();

              if (applicant.isPresent()) {
                Optional<String> name = applicant.get().getApplicantName();
                if (name.isPresent() && !Strings.isNullOrEmpty(name.get())) {
                  builder.setName(name.get());
                }

                String accountEmailAddress = applicant.get().getAccount().getEmailAddress();
                ImmutableSet.Builder<String> emailAddressesBuilder = ImmutableSet.builder();
                if (!Strings.isNullOrEmpty(accountEmailAddress)) {
                  emailAddressesBuilder.add(accountEmailAddress);
                }

                Optional<String> applicantInfoEmailAddress = applicant.get().getEmailAddress();
                applicantInfoEmailAddress.ifPresent(e -> emailAddressesBuilder.add(e));

                ImmutableSet<String> emailAddresses = emailAddressesBuilder.build();
                if (!emailAddresses.isEmpty()) {
                  builder.setEmail(emailAddresses);
                }
              }

              if (!hasAuthorityId && !isManagedByTi) {
                // The authority ID is the source of truth for whether a user is logged in. However,
                // if they were created by a TI, we skip this return and return later on with a more
                // specific oneof value.
                return ApplicantPersonalInfo.ofGuestUser(builder.build());
              }

              if (hasAuthorityId) {
                return ApplicantPersonalInfo.ofLoggedInUser(builder.build());
              } else {
                return ApplicantPersonalInfo.ofTiPartiallyCreated(builder.build());
              }
            },
            classLoaderExecutionContext.current());
  }

  /** Return the preferred locale of the given applicant id. */
  public CompletionStage<Optional<Locale>> getPreferredLocale(long applicantId) {
    return accountRepository
        .lookupApplicant(applicantId)
        .thenApplyAsync(
            applicant ->
                applicant.map(ApplicantModel::getApplicantData).map(ApplicantData::preferredLocale),
            classLoaderExecutionContext.current());
  }

  /** Return the preferred locale of the given TI email. */
  public CompletionStage<Optional<Locale>> getPreferredTiLocale(String tiEmail) {
    return accountRepository
        .lookupAccountByEmailAsync(tiEmail)
        .thenApplyAsync(
            account ->
                account
                    .flatMap(AccountModel::representativeApplicant)
                    .map(ApplicantModel::getApplicantData)
                    .map(ApplicantData::preferredLocale),
            classLoaderExecutionContext.current());
  }

  /**
   * Return a filtered set of applications, including applications from previous versions, with
   * program, applicant, and account associations eager loaded. Results are ordered by application
   * ID in ascending order.
   */
  public ImmutableList<ApplicationModel> getApplications(TimeFilter submitTimeFilter) {
    return applicationRepository.getApplications(submitTimeFilter);
  }

  /**
   * Return all programs that are appropriate to serve to an applicant. Appropriate programs are
   * those where the applicant:
   *
   * <ul>
   *   <li>Has a draft application
   *   <li>Has previously applied
   *   <li>Any other programs that are public
   * </ul>
   */
  public CompletionStage<ApplicationPrograms> relevantProgramsForApplicant(
      long applicantId, CiviFormProfile requesterProfile, Request request) {
    // Note: The Program model associated with the application is eagerly loaded.
    CompletableFuture<ImmutableSet<ApplicationModel>> applicationsFuture =
        applicationRepository
            .getApplicationsForApplicant(
                applicantId, ImmutableSet.of(LifecycleStage.DRAFT, LifecycleStage.ACTIVE))
            .toCompletableFuture();
    ImmutableList<ProgramDefinition> activeProgramDefinitions =
        versionRepository.getProgramsForVersion(versionRepository.getActiveVersion()).stream()
            .map(p -> programRepository.getShallowProgramDefinition(p))
            .filter(
                pdef ->
                    pdef.displayMode().equals(DisplayMode.PUBLIC)
                        || (requesterProfile.isTrustedIntermediary()
                            && pdef.displayMode().equals(DisplayMode.TI_ONLY))
                        || (pdef.displayMode().equals(DisplayMode.SELECT_TI)
                            && pdef.acls().hasProgramViewPermission(requesterProfile)))
            .collect(ImmutableList.toImmutableList());

    return applicationsFuture.thenComposeAsync(
        v -> {
          ImmutableSet<ApplicationModel> applications = applicationsFuture.join();
          // Look up the applicant only when there are no applications. Draft and submitted
          // applications already carry the applicant, and an extra lookup would add queries
          // to the program index.
          Optional<ApplicantModel> applicantForPrimaryApplicantInfo =
              applications.isEmpty()
                  ? accountRepository.lookupApplicantSync(applicantId)
                  : Optional.empty();
          CompletionStage<ImmutableList<ProgramDefinition>> programsFuture;
          if (applications.isEmpty()
              && !shouldSyncQuestionsForPrimaryApplicantInfo(
                  applicantForPrimaryApplicantInfo, activeProgramDefinitions)) {
            programsFuture = CompletableFuture.completedFuture(activeProgramDefinitions);
          } else {
            List<ProgramDefinition> programDefinitionsList =
                applications.stream()
                    .map(
                        application ->
                            programRepository.getShallowProgramDefinition(application.getProgram()))
                    .collect(Collectors.toList());
            programDefinitionsList.addAll(activeProgramDefinitions);
            programsFuture =
                programService.syncQuestionsToProgramDefinitions(
                    programDefinitionsList.stream().collect(ImmutableList.toImmutableList()));
          }
          return programsFuture.thenApplyAsync(
              allPrograms -> {
                logDuplicateDrafts(applications);
                return relevantProgramsForApplicantInternal(
                    activeProgramDefinitions,
                    applications,
                    allPrograms,
                    applicantForPrimaryApplicantInfo);
              },
              classLoaderExecutionContext.current());
        });
  }

  /**
   * Get all active programs that are publicly visible, as if it was a brand new guest account, but
   * without requiring the account to be created yet.
   *
   * @return - CompletionStage of the relevant programs
   */
  public CompletionStage<ApplicationPrograms> relevantProgramsWithoutApplicant(Request request) {
    CompletionStage<VersionModel> versionFuture = versionRepository.getActiveVersionAsync();
    return versionFuture.thenApplyAsync(
        version -> {
          ImmutableList<ProgramDefinition> activeProgramDefinitions =
              versionRepository.getProgramsForVersion(version).stream()
                  .map(p -> programRepository.getShallowProgramDefinition(p))
                  .filter(pdef -> pdef.displayMode().equals(DisplayMode.PUBLIC))
                  .collect(ImmutableList.toImmutableList());
          return relevantProgramsForApplicantInternal(
              activeProgramDefinitions,
              ImmutableSet.of(),
              activeProgramDefinitions,
              Optional.empty());
        },
        classLoaderExecutionContext.current());
  }

  /**
   * Find programs the applicant may be eligible for, if they've started an application.
   *
   * <p>If no application has been started, programs whose eligibility questions are unanswered are
   * returned because their eligibility status is not set by relevantProgramsForApplicant(). Primary
   * applicant info can answer those questions and set eligibility without an application.
   *
   * @return All unsubmitted programs that are appropriate to serve to an applicant and that they
   *     may be eligible for. Includes programs with matching eligibility criteria or no eligibility
   *     criteria.
   *     <p>Does not include the Pre-Screener Form.
   *     <p>"Appropriate programs" those returned by {@link #relevantProgramsForApplicant(long,
   *     CiviFormProfile, Request)}.
   */
  public CompletionStage<ImmutableList<ApplicantProgramData>> maybeEligibleProgramsForApplicant(
      long applicantId, CiviFormProfile requesterProfile, Request request) {
    return relevantProgramsForApplicant(applicantId, requesterProfile, request)
        .thenApplyAsync(
            relevantPrograms ->
                Stream.of(
                        relevantPrograms.inProgress(),
                        relevantPrograms.unapplied(),
                        relevantPrograms.submitted())
                    .flatMap(ImmutableList::stream)
                    // Return all programs the user is eligible for, or that have no
                    // eligibility conditions.
                    .filter(programData -> programData.isProgramMaybeEligible().orElse(true))
                    .filter(programData -> !programData.program().isPreScreenerForm())
                    .collect(ImmutableList.toImmutableList()),
            classLoaderExecutionContext.current());
  }

  /**
   * Returns whether an applicant is maybe eligible for a program based on their latest answers, and
   * empty if there are no eligibility conditions for the program.
   */
  public Optional<Boolean> getApplicantMayBeEligibleStatus(
      ApplicantModel applicant, ProgramDefinition programDefinition) {
    // The enumerator improvements flag only changes block completion and validation checks. The
    // eligibility check only looks at eligibility conditions and whether their questions are
    // answered, so the value doesn't matter.
    ApplicantData eligibilityApplicantData =
        applicantDataWithPrimaryApplicantInfo(applicant, programDefinition);
    ReadOnlyApplicantProgramService roAppProgramService =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            eligibilityApplicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    return programDefinition.hasEligibilityEnabled()
        ? Optional.of(!roAppProgramService.isApplicationNotEligible())
        : Optional.empty();
  }

  /**
   * Returns a copy of the applicant's answers with unanswered primary applicant info questions
   * filled from {@link ApplicantModel} columns. Existing {@link ApplicantData} answers are kept.
   */
  private ApplicantData applicantDataWithPrimaryApplicantInfo(
      ApplicantModel applicant, ProgramDefinition programDefinition) {
    ApplicantData applicantData = applicant.getApplicantData().copy();
    if (!programHasSyncedQuestions(programDefinition)) {
      return applicantData;
    }

    for (QuestionDefinition question :
        programDefinition.getQuestionsWithPrimaryApplicantInfoTags()) {
      Path questionPath = ApplicantData.APPLICANT_PATH.join(question.getQuestionPathSegment());
      for (PrimaryApplicantInfoTag tag : question.getPrimaryApplicantInfoTags()) {
        switch (tag) {
          case APPLICANT_NAME -> overlayName(applicantData, questionPath, applicant);
          case APPLICANT_DOB ->
              overlayDateOfBirth(applicantData, questionPath.join(Scalar.DATE), applicant);
          case APPLICANT_EMAIL ->
              overlayString(
                  applicantData, questionPath.join(Scalar.EMAIL), applicant.getEmailAddress());
          case APPLICANT_PHONE -> overlayPhone(applicantData, questionPath, applicant);
        }
      }
    }
    return applicantData;
  }

  private void overlayName(
      ApplicantData applicantData, Path questionPath, ApplicantModel applicant) {
    overlayString(applicantData, questionPath.join(Scalar.FIRST_NAME), applicant.getFirstName());
    overlayString(applicantData, questionPath.join(Scalar.MIDDLE_NAME), applicant.getMiddleName());
    overlayString(applicantData, questionPath.join(Scalar.LAST_NAME), applicant.getLastName());
    overlayString(applicantData, questionPath.join(Scalar.NAME_SUFFIX), applicant.getSuffix());
  }

  private void overlayDateOfBirth(
      ApplicantData applicantData, Path datePath, ApplicantModel applicant) {
    if (applicantData.hasPath(datePath) || applicant.getDateOfBirth().isEmpty()) {
      return;
    }
    applicantData.putDate(datePath, applicant.getDateOfBirth().get().toString());
  }

  private void overlayPhone(
      ApplicantData applicantData, Path questionPath, ApplicantModel applicant) {
    Path phonePath = questionPath.join(Scalar.PHONE_NUMBER);
    if (!applicantData.hasPath(phonePath) && applicant.getPhoneNumber().isPresent()) {
      try {
        applicantData.putPhoneNumber(phonePath, applicant.getPhoneNumber().get());
      } catch (IllegalArgumentException e) {
        applicantData.putString(phonePath, applicant.getPhoneNumber().get());
      }
    }
    overlayString(
        applicantData, questionPath.join(Scalar.COUNTRY_CODE), applicant.getCountryCode());
  }

  private void overlayString(ApplicantData applicantData, Path path, Optional<String> value) {
    if (!applicantData.hasPath(path) && value.isPresent()) {
      applicantData.putString(path, value.get());
    }
  }

  private boolean shouldSyncQuestionsForPrimaryApplicantInfo(
      Optional<ApplicantModel> applicant, ImmutableList<ProgramDefinition> programs) {
    return applicant.map(this::applicantHasPrimaryApplicantInfo).orElse(false)
        && programs.stream().anyMatch(ProgramDefinition::hasEligibilityEnabled);
  }

  private boolean applicantHasPrimaryApplicantInfo(ApplicantModel applicant) {
    return applicant.getFirstName().isPresent()
        || applicant.getLastName().isPresent()
        || applicant.getDateOfBirth().isPresent()
        || applicant.getEmailAddress().isPresent()
        || applicant.getPhoneNumber().isPresent();
  }

  /**
   * True when primary applicant info, after overlaying onto applicant data, answers at least one
   * eligibility question for the program.
   */
  private boolean primaryApplicantInfoAnswersEligibilityQuestion(
      ApplicantModel applicant, ProgramDefinition programDefinition) {
    if (!programDefinition.hasEligibilityEnabled()
        || !programHasSyncedQuestions(programDefinition)) {
      return false;
    }

    ApplicantData eligibilityApplicantData =
        applicantDataWithPrimaryApplicantInfo(applicant, programDefinition);
    return programDefinition.blockDefinitions().stream()
        .map(BlockDefinition::eligibilityDefinition)
        .flatMap(Optional::stream)
        .map(EligibilityDefinition::predicate)
        .flatMap(predicate -> predicate.getQuestions().stream())
        .anyMatch(
            questionId ->
                eligibilityQuestionIsAnswered(
                    programDefinition, eligibilityApplicantData, questionId));
  }

  private boolean eligibilityQuestionIsAnswered(
      ProgramDefinition programDefinition, ApplicantData applicantData, long questionId) {
    ProgramQuestionDefinition programQuestion;
    try {
      programQuestion = programDefinition.getProgramQuestionDefinition(questionId);
    } catch (ProgramQuestionDefinitionNotFoundException e) {
      return false;
    }
    if (!programQuestion.hasQuestionDefinition()) {
      return false;
    }

    QuestionDefinition question = programQuestion.getQuestionDefinition();
    Path questionPath = ApplicantData.APPLICANT_PATH.join(question.getQuestionPathSegment());
    try {
      return Scalar.getScalars(question.getQuestionType()).stream()
          .map(questionPath::join)
          .anyMatch(applicantData::hasPath);
    } catch (InvalidQuestionTypeException | UnsupportedQuestionTypeException e) {
      return false;
    }
  }

  private boolean programHasSyncedQuestions(ProgramDefinition programDefinition) {
    return programDefinition.blockDefinitions().stream()
        .map(BlockDefinition::programQuestionDefinitions)
        .flatMap(ImmutableList::stream)
        .allMatch(ProgramQuestionDefinition::hasQuestionDefinition);
  }

  /**
   * Returns whether or not an application is eligible for a program. This uses the answers at the
   * time of the application rather than the applicant's latest answer to a question. Returns empty
   * if there are no eligibility conditions for the program.
   */
  public Optional<Boolean> getApplicationEligibilityStatus(
      ApplicationModel application, ProgramDefinition programDefinition) {
    // The enumerator improvements flag only changes block completion and validation checks. The
    // eligibility check only looks at eligibility conditions and whether their questions are
    // answered, so the value doesn't matter.
    ReadOnlyApplicantProgramService roAppProgramService =
        getReadOnlyApplicantProgramService(
            application, programDefinition, /* enumeratorImprovementsEnabled= */ false);
    return programDefinition.hasEligibilityEnabled()
        ? Optional.of(!roAppProgramService.isApplicationNotEligible())
        : Optional.empty();
  }

  /**
   * Returns the program ID from the applicant's latest active or draft application for the
   * specified program slug if one exists, or empty otherwise.
   */
  public CompletionStage<Optional<Long>> getLatestProgramId(String programSlug, long applicantId) {
    return applicationRepository.getLatestProgramId(
        applicantId, programSlug, ImmutableSet.of(LifecycleStage.ACTIVE, LifecycleStage.DRAFT));
  }

  private ApplicationPrograms relevantProgramsForApplicantInternal(
      ImmutableList<ProgramDefinition> activePrograms,
      ImmutableSet<ApplicationModel> applications,
      ImmutableList<ProgramDefinition> allPrograms,
      Optional<ApplicantModel> maybeApplicant) {
    // Use ImmutableMap.copyOf rather than the collector to guard against cases where the
    // provided active programs contains duplicate entries with the same adminName. In this
    // case, the ImmutableMap collector would throw since ImmutableMap builders don't allow
    // construction where the same key is provided twice. Using Collectors.toMap would just
    // use the last provided key.
    ImmutableMap<String, ProgramDefinition> activeProgramNames =
        ImmutableMap.copyOf(
            activePrograms.stream()
                .collect(Collectors.toMap(ProgramDefinition::adminName, pdef -> pdef)));

    // When new revisions of Programs are created, they have distinct IDs but retain the
    // same adminName. In order to find the most recent draft / active application,
    // we first group by the unique program name rather than the ID.
    Map<String, Map<LifecycleStage, Optional<ApplicationModel>>> mostRecentApplicationsByProgram =
        applications.stream()
            .collect(
                Collectors.groupingBy(
                    a -> {
                      return programRepository
                          .getShallowProgramDefinition(a.getProgram())
                          .adminName();
                    },
                    Collectors.groupingBy(
                        ApplicationModel::getLifecycleStage,
                        // In practice, we don't expect an applicant to have multiple
                        // DRAFT or ACTIVE applications for a given program. Grabbing the latest
                        // application here guards against that case, should it occur.
                        Collectors.maxBy(
                            Comparator.<ApplicationModel, Instant>comparing(
                                    a -> {
                                      return a.getSubmitTime() != null
                                          ? a.getSubmitTime()
                                          : Instant.ofEpochMilli(0);
                                    })
                                .thenComparing(ApplicationModel::getCreateTime)))));

    ImmutableList.Builder<ApplicantProgramData> inProgressPrograms = ImmutableList.builder();
    ImmutableList.Builder<ApplicantProgramData> submittedPrograms = ImmutableList.builder();
    ImmutableList.Builder<ApplicantProgramData> unappliedPrograms = ImmutableList.builder();
    ApplicationPrograms.Builder relevantPrograms = ApplicationPrograms.builder();

    Set<String> programNamesWithApplications = Sets.newHashSet();
    mostRecentApplicationsByProgram.forEach(
        (programName, appByStage) -> {
          Optional<ApplicationModel> maybeDraftApp =
              appByStage.getOrDefault(LifecycleStage.DRAFT, /* defaultValue= */ Optional.empty());
          Optional<ApplicationModel> maybeSubmittedApp =
              appByStage.getOrDefault(LifecycleStage.ACTIVE, /* defaultValue= */ Optional.empty());
          Optional<Instant> latestSubmittedApplicationTime =
              maybeSubmittedApp.map(ApplicationModel::getSubmitTime);
          if (maybeDraftApp.isPresent()) {
            ApplicationModel draftApp = maybeDraftApp.get();
            ProgramDefinition programDefinition =
                getProgramDefinitionForDraftApplication(allPrograms, draftApp.getProgram().id);

            ApplicantProgramData.Builder applicantProgramDataBuilder =
                ApplicantProgramData.builder(programDefinition)
                    .setCurrentApplicationProgramId(draftApp.getProgram().id)
                    .setLatestSubmittedApplicationTime(latestSubmittedApplicationTime)
                    .setLatestApplicationLifecycleStage(Optional.of(LifecycleStage.DRAFT));

            applicantProgramDataBuilder.setIsProgramMaybeEligible(
                getApplicantMayBeEligibleStatus(draftApp.getApplicant(), programDefinition));

            if (programDefinition.isPreScreenerForm()) {
              relevantPrograms.setPreScreenerForm(applicantProgramDataBuilder.build());
            } else {
              inProgressPrograms.add(applicantProgramDataBuilder.build());
            }
            programNamesWithApplications.add(programName);
          } else if (maybeSubmittedApp.isPresent() && activeProgramNames.containsKey(programName)) {
            ProgramDefinition applicationProgramVersion =
                programRepository.getShallowProgramDefinition(maybeSubmittedApp.get().getProgram());

            // Set the current application status by looking at the active statusDefinitions of the
            // program
            StatusDefinitions activeStatusDefinitions =
                applicationStatusesRepository.lookupActiveStatusDefinitions(
                    applicationProgramVersion.adminName());
            Optional<String> maybeLatestStatus = maybeSubmittedApp.get().getLatestStatus();
            Optional<StatusDefinitions.Status> maybeCurrentStatus =
                maybeLatestStatus.isPresent()
                    ? activeStatusDefinitions.getStatuses().stream()
                        .filter(
                            programStatus ->
                                programStatus.statusText().equals(maybeLatestStatus.get()))
                        .findFirst()
                    : Optional.empty();

            Optional<Instant> mostRecentStatusAppliedTime =
                maybeCurrentStatus.flatMap(
                    currentStatus ->
                        maybeSubmittedApp.get().getApplicationEvents().stream()
                            .filter(
                                e ->
                                    e.getEventType()
                                        .equals(ApplicationEventDetails.Type.STATUS_CHANGE))
                            .filter(
                                e ->
                                    e.getDetails()
                                        .statusEvent()
                                        .get()
                                        .statusText()
                                        .equals(currentStatus.statusText()))
                            .map(e -> e.getCreateTime())
                            .max(Comparator.naturalOrder()));

            // Get the program definition from the all programs list, since that has the
            // associated question data.
            ProgramDefinition programDefinition =
                findProgramWithId(allPrograms, activeProgramNames.get(programName).id());

            ApplicantProgramData.Builder applicantProgramDataBuilder =
                ApplicantProgramData.builder(programDefinition)
                    .setLatestSubmittedApplicationTime(latestSubmittedApplicationTime)
                    .setLatestSubmittedApplicationStatus(maybeCurrentStatus)
                    .setLatestSubmittedApplicationStatusTime(mostRecentStatusAppliedTime)
                    .setLatestApplicationLifecycleStage(Optional.of(LifecycleStage.ACTIVE));

            applicantProgramDataBuilder.setIsProgramMaybeEligible(
                getApplicationEligibilityStatus(maybeSubmittedApp.get(), programDefinition));
            submittedPrograms.add(applicantProgramDataBuilder.build());
            programNamesWithApplications.add(programName);
          }
        });

    Set<String> unappliedActivePrograms =
        Sets.difference(activeProgramNames.keySet(), programNamesWithApplications);

    unappliedActivePrograms.forEach(
        programName -> {
          ApplicantProgramData.Builder applicantProgramDataBuilder =
              ApplicantProgramData.builder(activeProgramNames.get(programName));

          ProgramDefinition program =
              findProgramWithId(allPrograms, activeProgramNames.get(programName).id());

          Optional<ApplicantModel> applicantForEligibility =
              maybeApplicant.isPresent()
                  ? maybeApplicant
                  : applications.stream().findFirst().map(ApplicationModel::getApplicant);
          if (applicantForEligibility.isPresent()
              && (!mostRecentApplicationsByProgram.isEmpty()
                  || primaryApplicantInfoAnswersEligibilityQuestion(
                      applicantForEligibility.get(), program))) {
            applicantProgramDataBuilder.setIsProgramMaybeEligible(
                getApplicantMayBeEligibleStatus(applicantForEligibility.get(), program));
          }

          ProgramType programType = program.programType();
          if (programType.equals(ProgramType.PRE_SCREENER_FORM)) {
            relevantPrograms.setPreScreenerForm(applicantProgramDataBuilder.build());
          } else if (programType.equals(ProgramType.DEFAULT)
              || programType.equals(ProgramType.EXTERNAL)) {
            unappliedPrograms.add(applicantProgramDataBuilder.build());
          }
        });

    return relevantPrograms
        .setInProgress(sortByProgramId(inProgressPrograms.build()))
        .setSubmitted(sortByProgramId(submittedPrograms.build()))
        .setUnapplied(sortByProgramId(unappliedPrograms.build()))
        .build();
  }

  /**
   * Returns the {@link ProgramDefinition} Most current active version of a program for the given
   * programId.
   */
  private ProgramDefinition getProgramDefinitionForDraftApplication(
      ImmutableList<ProgramDefinition> programList, long programId) {

    // Check if the draft application is using the latest version of the program. If it
    // is not, load the latest version of the program instead since we want to base this
    // list off of current programs.
    Optional<Long> latestProgramId = programRepository.getMostRecentActiveProgramId(programId);

    if (latestProgramId.isPresent() && latestProgramId.get() != programId) {
      Optional<ProgramDefinition> programDefinitionOptional =
          programList.stream().filter(p -> p.id() == latestProgramId.get()).findFirst();

      if (programDefinitionOptional.isPresent()) {
        return programDefinitionOptional.get();
      }

      try {
        // Didn't find it in the list we already had, so go fetch it
        return programService.getFullProgramDefinition(latestProgramId.get());
      } catch (ProgramNotFoundException e) {
        throw new RuntimeException(
            String.format("Can't find program id: %s", latestProgramId.get()), e);
      }
    }

    // Get the program definition from the all programs list, since that has the
    // associated question data.
    return findProgramWithId(programList, programId);
  }

  private ProgramDefinition findProgramWithId(
      ImmutableList<ProgramDefinition> programList, long id) {
    return programList.stream()
        .filter(p -> p.id() == id)
        .findFirst()
        .orElseThrow(
            () ->
                new NoSuchElementException(
                    String.format(
                        "Expected to find program id %s in this list, but it was not found.", id)));
  }

  private ImmutableList<ApplicantProgramData> sortByProgramId(
      ImmutableList<ApplicantProgramData> programs) {
    return programs.stream()
        .sorted(Comparator.comparingLong(p -> p.program().id()))
        .collect(ImmutableList.toImmutableList());
  }

  /**
   * The logging is to better understand a bug where some applicants were seeing duplicates of
   * programs for which they had draft applications. We can remove this logging once we determine
   * and resolve the root cause of the duplicate draft applications.
   */
  private void logDuplicateDrafts(ImmutableSet<ApplicationModel> applications) {
    Collection<Map<LifecycleStage, List<ApplicationModel>>> groupedByStatus =
        applications.stream()
            .collect(
                Collectors.groupingBy(
                    a -> {
                      return programRepository
                          .getShallowProgramDefinition(a.getProgram())
                          .adminName();
                    },
                    Collectors.groupingBy(ApplicationModel::getLifecycleStage)))
            .values();
    for (Map<LifecycleStage, List<ApplicationModel>> programAppsMap : groupedByStatus) {
      List<ApplicationModel> draftApplications =
          programAppsMap.getOrDefault(LifecycleStage.DRAFT, Lists.newArrayList());
      if (draftApplications.size() > 1) {
        String joinedProgramIds =
            String.join(
                ", ",
                draftApplications.stream()
                    .map(
                        a ->
                            String.format(
                                "%d",
                                programRepository.getShallowProgramDefinition(a.getProgram()).id()))
                    .collect(ImmutableList.toImmutableList()));
        logger.debug(
            String.format(
                "DEBUG LOG ID: 98afa07855eb8e69338b5af13236a6b7. Program"
                    + " Admin Name: %1$s, Duplicate Program Definition"
                    + " ids: %2$s.",
                programRepository
                    .getShallowProgramDefinition(draftApplications.get(0).getProgram())
                    .adminName(),
                joinedProgramIds));
      }
    }
  }

  /**
   * Relevant program data to be shown to the applicant, including the time at which the applicant
   * most recently submitted an application for some version of the program.
   */
  @AutoValue
  public abstract static class ApplicantProgramData {

    public long programId() {
      return program().id();
    }

    public abstract long currentApplicationProgramId();

    public abstract ProgramDefinition program();

    /**
     * Returns whether an applicant is potentially eligible for a program based only on the
     * questions they've answered, and empty if there are no eligibility conditions for the program.
     *
     * <p>If an applicant has not finished an application, only the questions they've answered are
     * used to determine if they might be eligible.
     */
    public abstract Optional<Boolean> isProgramMaybeEligible();

    public abstract Optional<Instant> latestSubmittedApplicationTime();

    public abstract Optional<StatusDefinitions.Status> latestSubmittedApplicationStatus();

    public abstract Optional<Instant> latestSubmittedApplicationStatusTime();

    /**
     * LifecycleStage of the latest application to this program by this applicant, if an application
     * exists. ACTIVE if submitted, DRAFT if in progress.
     */
    public abstract Optional<LifecycleStage> latestApplicationLifecycleStage();

    public static Builder builder(ProgramDefinition programDefinition) {
      return new AutoValue_ApplicantService_ApplicantProgramData.Builder()
          .setProgram(programDefinition)
          .setCurrentApplicationProgramId(programDefinition.id());
    }

    @AutoValue.Builder
    public abstract static class Builder {
      protected abstract Builder setProgram(ProgramDefinition v);

      public abstract Builder setCurrentApplicationProgramId(long programId);

      abstract Builder setIsProgramMaybeEligible(Optional<Boolean> v);

      abstract Builder setLatestSubmittedApplicationTime(Optional<Instant> v);

      abstract Builder setLatestSubmittedApplicationStatus(Optional<StatusDefinitions.Status> v);

      abstract Builder setLatestSubmittedApplicationStatusTime(Optional<Instant> v);

      abstract Builder setLatestApplicationLifecycleStage(Optional<LifecycleStage> v);

      public abstract ApplicantProgramData build();
    }
  }

  /**
   * In-place update of {@link ApplicantData}. Adds program id and timestamp metadata with updates.
   *
   * @throws PathNotInBlockException if there are updates for questions that aren't in the block.
   * @throws UnsupportedScalarTypeException if there are updates for unsupported scalar types.
   * @return any failures to update the applicant data, containing the desired {@link Path} as well
   *     as the raw string value that failed update.
   */
  private ImmutableMap<Path, String> stageUpdates(
      ApplicantData applicantData,
      Block block,
      UpdateMetadata updateMetadata,
      ImmutableSet<Update> updates,
      Optional<ServiceAreaUpdate> serviceAreaUpdate)
      throws UnsupportedScalarTypeException, PathNotInBlockException {
    if (block.isEnumerator()) {
      return stageEnumeratorUpdates(applicantData, block, updateMetadata, updates);
    } else {
      return stageNormalUpdates(applicantData, block, updateMetadata, updates, serviceAreaUpdate);
    }
  }

  /**
   * Stage updates for an enumerator.
   *
   * @return any failures to update the applicant data, containing the desired {@link Path} as well
   *     as the raw string value that failed update.
   * @throws PathNotInBlockException for updates that aren't {@link Scalar#ENTITY_NAME}, or {@link
   *     Scalar#DELETE_ENTITY}.
   */
  private ImmutableMap<Path, String> stageEnumeratorUpdates(
      ApplicantData applicantData,
      Block block,
      UpdateMetadata updateMetadata,
      ImmutableSet<Update> updates)
      throws PathNotInBlockException, UnsupportedScalarTypeException {
    Path enumeratorPath = block.getEnumeratorQuestion().getContextualizedPath();
    ImmutableMap.Builder<Path, String> failedUpdatesBuilder = ImmutableMap.builder();

    ImmutableSet<Update> addsAndChanges = validateEnumeratorAddsAndChanges(block, updates);
    ImmutableSet<Update> deletes =
        updates.stream()
            .filter(
                update ->
                    update
                        .path()
                        .safeWithoutArrayReference()
                        .equals(Path.empty().join(Scalar.DELETE_ENTITY)))
            .collect(ImmutableSet.toImmutableSet());

    // When the enumerator has an initial question, the form submits the initial question's field
    // values (nested paths under each entity slot, e.g.
    // household_members[0].member_name.first_name) rather than the legacy entity-name text input.
    // These are only present when the enumerator improvements flow is active, so a legacy
    // enumerator yields an empty set and the legacy entity-name handling below runs unchanged.
    ImmutableSet<Update> initialQuestionUpdates = ImmutableSet.of();
    if (block.getInitialQuestion().isPresent()) {
      initialQuestionUpdates =
          updates.stream()
              .filter(update -> isInitialQuestionUpdate(update.path(), enumeratorPath))
              .collect(ImmutableSet.toImmutableSet());
    }

    // If there are updates that aren't adds/changes, deletes, or initial question updates, throw.
    Set<Update> knownUpdates =
        Sets.union(Sets.union(addsAndChanges, deletes), initialQuestionUpdates);
    Set<Update> unknownUpdates = Sets.difference(updates, knownUpdates);
    if (!unknownUpdates.isEmpty()) {
      throw new PathNotInBlockException(block.getId(), unknownUpdates.iterator().next().path());
    }

    // Before adding anything, if only metadata is being stored then delete it. We cannot put an
    // array of entities at the question path if a JSON object with metadata is already at that
    // path.
    if (applicantData.readRepeatedEntities(enumeratorPath).isEmpty()) {
      applicantData.maybeDelete(enumeratorPath.withoutArrayReference());
    }

    // Add and change entities BEFORE deleting, because if deletes happened first, then changed
    // entity names may not match the intended entities. When the enumerator has an initial
    // question, the entity names are derived from the initial question answers rather than a
    // free-text entity-name input.
    if (!initialQuestionUpdates.isEmpty()) {
      stageInitialQuestionUpdates(
          applicantData,
          block,
          updateMetadata,
          initialQuestionUpdates,
          enumeratorPath,
          failedUpdatesBuilder);
    } else {
      for (Update update : addsAndChanges) {
        applicantData.putString(update.path().join(Scalar.ENTITY_NAME), update.value());
        writeMetadataForPath(update.path(), applicantData, updateMetadata);
      }
    }

    ImmutableList<Integer> deleteIndices =
        deletes.stream()
            .map(Update::value)
            .map(Integer::valueOf)
            .collect(ImmutableList.toImmutableList());
    applicantData.deleteRepeatedEntities(enumeratorPath, deleteIndices);

    // If there are no repeated entities at this point, we still need to save metadata for this
    // question.
    if (applicantData.maybeClearRepeatedEntities(enumeratorPath)) {
      writeMetadataForPath(enumeratorPath.withoutArrayReference(), applicantData, updateMetadata);
    }
    return failedUpdatesBuilder.build();
  }

  /**
   * Returns true if the update path is an initial question field nested under an entity slot of the
   * enumerator — i.e., it starts with the enumerator path but has additional path segments beyond
   * the entity index (e.g. {@code household_members[0].member_name.first_name}).
   */
  private boolean isInitialQuestionUpdate(Path updatePath, Path enumeratorPath) {
    return updatePath.startsWith(enumeratorPath)
        && updatePath.segments().size() > enumeratorPath.segments().size();
  }

  /**
   * Writes the initial question's field values to {@link ApplicantData} per entity using each
   * scalar's typed setter (so dates, currency, phone and numbers round-trip through the typed
   * readers), then derives each entity's {@link Scalar#ENTITY_NAME} from the initial question's
   * answer string. So a name initial question answered "Sarah" "Brown" names the listed entity
   * "Sarah Brown", and a date initial question names it by the formatted date. Values that fail to
   * parse for their scalar type are recorded in {@code failedUpdatesBuilder}.
   */
  private void stageInitialQuestionUpdates(
      ApplicantData applicantData,
      Block block,
      UpdateMetadata updateMetadata,
      ImmutableSet<Update> initialQuestionUpdates,
      Path enumeratorPath,
      ImmutableMap.Builder<Path, String> failedUpdatesBuilder)
      throws UnsupportedScalarTypeException {
    QuestionDefinition initialQuestionDef =
        block.getInitialQuestion().get().getQuestionDefinition();

    // A field's scalar type is the same for every entity, so resolve the field-name -> type map
    // once. The initial question is excluded from Block#getScalarType, so build it from the
    // question definition's scalars (keyed by each scalar's path segment).
    ImmutableMap<String, ScalarType> scalarTypesByFieldName;
    try {
      scalarTypesByFieldName =
          Scalar.getScalars(initialQuestionDef.getQuestionType()).stream()
              .collect(
                  ImmutableMap.toImmutableMap(
                      scalar -> scalar.name().toLowerCase(Locale.ROOT), Scalar::toScalarType));
    } catch (InvalidQuestionTypeException | UnsupportedQuestionTypeException e) {
      throw new RuntimeException(
          "Unsupported initial question type: " + initialQuestionDef.getQuestionType(), e);
    }

    // Write each field value using the setter for its scalar type.
    for (Update update : initialQuestionUpdates) {
      if (isEntityRowMarker(update.path(), enumeratorPath)) {
        // The row's marker only says the entity exists, so it's counted in entityIndices below
        // but not stored. The entity name is derived from the answer.
        continue;
      }
      ScalarType type = scalarTypesByFieldName.get(update.path().keyName());
      if (type == null) {
        // The update was classified as an initial-question field, so its final segment should match
        // one of the question's scalars; record anything unexpected as a failed update.
        failedUpdatesBuilder.put(update.path(), update.value());
        continue;
      }
      writeTypedScalarUpdate(
          applicantData, type, update.path(), update.value(), failedUpdatesBuilder);
    }

    // Derive entity_name for each entity that had updates. getAnswerString reads the just-written
    // typed values and formats them for every question type (a name as "Sarah Brown", a date as
    // "01/15/2020"), keeping the listed entity name consistent with how the answer renders
    // elsewhere.
    ImmutableSet<Integer> entityIndices =
        initialQuestionUpdates.stream()
            .map(update -> getEntityIndexFromPath(update.path(), enumeratorPath.segments().size()))
            .collect(ImmutableSet.toImmutableSet());
    for (int entityIndex : entityIndices) {
      Path entitySlot = enumeratorPath.atIndex(entityIndex);
      // Read back from the live applicantData we just wrote to; the block's own data is a locked
      // snapshot from before staging and would not reflect these writes.
      String entityName =
          block
              .createContextualizedInitialQuestion(entityIndex, applicantData)
              .filter(ApplicantQuestion::isAnswered)
              .map(question -> question.getQuestion().getAnswerString())
              .orElse("");
      applicantData.putString(entitySlot.join(Scalar.ENTITY_NAME), entityName);
      writeMetadataForPath(entitySlot, applicantData, updateMetadata);
      writeMetadataForPath(
          entitySlot.join(initialQuestionDef.getQuestionPathSegment()),
          applicantData,
          updateMetadata);
    }
  }

  /**
   * Returns true if the update path is the blank row marker that each initial question row submits
   * (e.g. {@code household_members[0].entity_row}). It makes the server create the entity even when
   * the row's answer submits no value, such as an unselected radio button or an empty date. See
   * {@link RepeatedEntity#ENTITY_ROW_MARKER}.
   */
  private boolean isEntityRowMarker(Path updatePath, Path enumeratorPath) {
    int enumeratorDepth = enumeratorPath.segments().size();
    return updatePath.segments().size() == enumeratorDepth + 1
        && updatePath.equals(
            enumeratorPath
                .atIndex(getEntityIndexFromPath(updatePath, enumeratorDepth))
                .join(RepeatedEntity.ENTITY_ROW_MARKER));
  }

  /**
   * Extracts the entity index from an initial question update path (e.g. {@code
   * applicant.household_members[0].member_name.first_name}) by walking up to the depth of the
   * enumerator path and reading the array index at that level.
   */
  private int getEntityIndexFromPath(Path updatePath, int enumeratorDepth) {
    Path current = updatePath;
    while (current.segments().size() > enumeratorDepth) {
      current = current.parentPath();
    }
    return current.arrayIndex();
  }

  /**
   * Validate that the updates to add or change enumerated entity names have the correct paths with
   * the right indices.
   */
  private ImmutableSet<Update> validateEnumeratorAddsAndChanges(
      Block block, ImmutableSet<Update> updates) {
    ImmutableSet<Update> entityUpdates =
        updates.stream()
            .filter(
                update ->
                    update
                        .path()
                        .safeWithoutArrayReference()
                        .equals(
                            block
                                .getEnumeratorQuestion()
                                .getContextualizedPath()
                                .safeWithoutArrayReference()))
            .collect(ImmutableSet.toImmutableSet());

    // Early return if it is empty.
    if (entityUpdates.isEmpty()) {
      return entityUpdates;
    }

    // Check that the entity updates have unique and consecutive indices. The indices should be
    // 0,...N-1 where N is entityUpdates.size() because all entity names are submitted in the form,
    // whether or not they actually changed.
    ImmutableSet<Integer> indices =
        entityUpdates.stream()
            .map(update -> update.path().arrayIndex())
            .collect(ImmutableSet.toImmutableSet());
    assert indices.size() == entityUpdates.size();
    assert indices.stream().min(Comparator.naturalOrder()).get() == 0;
    assert indices.stream().max(Comparator.naturalOrder()).get() == entityUpdates.size() - 1;

    return entityUpdates;
  }

  /**
   * In-place update of {@link ApplicantData}. Adds program id and timestamp metadata with updates.
   *
   * @return any failures to update the applicant data, containing the desired {@link Path} as well
   *     as the raw string value that failed update.
   * @throws PathNotInBlockException if there are updates for questions that aren't in the block.
   * @throws UnsupportedScalarTypeException if there are updates for unsupported scalar types.
   */
  private ImmutableMap<Path, String> stageNormalUpdates(
      ApplicantData applicantData,
      Block block,
      UpdateMetadata updateMetadata,
      ImmutableSet<Update> updates,
      Optional<ServiceAreaUpdate> serviceAreaUpdate)
      throws UnsupportedScalarTypeException, PathNotInBlockException {
    ArrayList<Path> visitedPaths = new ArrayList<>();
    ImmutableMap.Builder<Path, String> failedUpdatesBuilder = ImmutableMap.builder();
    for (Update update : updates) {
      Path currentPath = update.path();

      // If we're updating an array we need to clear it the first time it is visited
      if (currentPath.isArrayElement()
          && !visitedPaths.contains(currentPath.withoutArrayReference())) {
        visitedPaths.add(currentPath.withoutArrayReference());
        applicantData.maybeClearArray(currentPath);
      }

      // Service area gets updated below, but we need to skip the property and any
      // children that is under that path as they need to be treated as a group.
      if (currentPath.parentPath().isArrayElement()
          && currentPath
              .parentPath()
              .withoutArrayReference()
              .keyName()
              .equals(Scalar.SERVICE_AREAS.name().toLowerCase(Locale.ROOT))) {
        continue;
      }

      ScalarType type =
          block
              .getScalarType(currentPath)
              .orElseThrow(() -> new PathNotInBlockException(block.getId(), currentPath));
      writeTypedScalarUpdate(
          applicantData, type, currentPath, update.value(), failedUpdatesBuilder);
    }

    serviceAreaUpdate.ifPresent(
        areaUpdate ->
            applicantData.putServiceAreaInclusionEntities(
                areaUpdate.path().parentPath().join(Scalar.SERVICE_AREAS.name()).asArrayElement(),
                areaUpdate.value()));

    // Write metadata for all questions in the block, regardless of whether they were blank or not.
    block.getVisibleQuestions().stream()
        .map(ApplicantQuestion::getContextualizedPath)
        .forEach(path -> writeMetadataForPath(path, applicantData, updateMetadata));
    return failedUpdatesBuilder.build();
  }

  /**
   * Writes a single scalar value to {@link ApplicantData} using the setter for its {@link
   * ScalarType} (phone stripped to digits, currency dollars converted to cents, date to epoch
   * millis, numbers to long/double), falling back to a plain string write for string scalars. A
   * blank non-array value deletes the path rather than writing it. A value that cannot be parsed
   * for its type is recorded in {@code failedUpdatesBuilder} and not written.
   */
  private void writeTypedScalarUpdate(
      ApplicantData applicantData,
      ScalarType type,
      Path path,
      String value,
      ImmutableMap.Builder<Path, String> failedUpdatesBuilder)
      throws UnsupportedScalarTypeException {
    // An empty update means the applicant doesn't want to store anything. Any multi-select array is
    // cleared by the caller before this, so a blank value deletes the path rather than writing it.
    if (!path.isArrayElement() && value.isBlank()) {
      applicantData.maybeDelete(path);
      return;
    }
    switch (type) {
      case PHONE_NUMBER -> {
        try {
          applicantData.putPhoneNumber(path, value);
        } catch (IllegalArgumentException e) {
          failedUpdatesBuilder.put(path, value);
        }
      }
      case CURRENCY_CENTS -> {
        try {
          applicantData.putCurrencyDollars(path, value);
        } catch (IllegalArgumentException e) {
          failedUpdatesBuilder.put(path, value);
        }
      }
      case DATE -> {
        try {
          applicantData.putDate(path, value);
        } catch (DateTimeException e) {
          failedUpdatesBuilder.put(path, value);
        }
      }
      case LIST_OF_STRINGS, STRING -> applicantData.putString(path, value);
      case LONG -> {
        try {
          applicantData.putLong(path, value);
        } catch (NumberFormatException e) {
          failedUpdatesBuilder.put(path, value);
        }
      }
      case DOUBLE -> {
        try {
          applicantData.putDouble(path, value);
        } catch (NumberFormatException e) {
          failedUpdatesBuilder.put(path, value);
        }
      }
      case SERVICE_AREA -> {
        // Service areas are written separately by the caller, not via a typed scalar write.
      }
      default -> throw new UnsupportedScalarTypeException(type);
    }
  }

  private void writeMetadataForPath(Path path, ApplicantData data, UpdateMetadata updateMetadata) {
    data.putLong(path.join(Scalar.PROGRAM_UPDATED_IN), updateMetadata.programId());
    data.putLong(path.join(Scalar.UPDATED_AT), updateMetadata.updatedAt());
  }

  @AutoValue
  abstract static class UpdateMetadata {

    static UpdateMetadata create(long programId, long updatedAt) {
      return new AutoValue_ApplicantService_UpdateMetadata(programId, updatedAt);
    }

    abstract long programId();

    abstract long updatedAt();
  }

  /**
   * A categorized list of relevant {@link ApplicantProgramData}s to be displayed to the applicant.
   */
  @AutoValue
  public abstract static class ApplicationPrograms {
    /**
     * Pre-Screener Form, if it exists and hasn't been submitted, is populated here and not in
     * inProgress or unapplied, regardless of its application status.
     */
    public abstract Optional<ApplicantProgramData> preScreenerForm();

    public abstract ImmutableList<ApplicantProgramData> inProgress();

    public abstract ImmutableList<ApplicantProgramData> submitted();

    public abstract ImmutableList<ApplicantProgramData> unapplied();

    /**
     * Programs the applicant has not applied to and has no questions the applicant has answered
     * with eligibility criteria that the applicant does not meet.
     */
    public ImmutableList<ApplicantProgramData> unappliedAndPotentiallyEligible() {
      return unapplied().stream()
          .filter(
              (ApplicantService.ApplicantProgramData applicantProgramData) ->
                  applicantProgramData.isProgramMaybeEligible().orElse(true))
          .collect(ImmutableList.toImmutableList());
    }

    static Builder builder() {
      return new AutoValue_ApplicantService_ApplicationPrograms.Builder();
    }

    @AutoValue.Builder
    abstract static class Builder {
      abstract Builder setPreScreenerForm(ApplicantProgramData value);

      abstract Builder setInProgress(ImmutableList<ApplicantProgramData> value);

      abstract Builder setSubmitted(ImmutableList<ApplicantProgramData> value);

      abstract Builder setUnapplied(ImmutableList<ApplicantProgramData> value);

      abstract ApplicationPrograms build();
    }

    /** Returns all relevant programs for the applicant. */
    public ImmutableList<ApplicantProgramData> allPrograms() {
      ImmutableList.Builder<ApplicantProgramData> allPrograms =
          new ImmutableList.Builder<ApplicantProgramData>();

      if (preScreenerForm().isPresent()) {
        allPrograms.add(preScreenerForm().get());
      }
      allPrograms.addAll(inProgress());
      allPrograms.addAll(submitted());
      allPrograms.addAll(unapplied());
      return allPrograms.build();
    }

    /**
     * Returns all programs that are in progress, including the Pre-Screener Form, which usually is
     * not included in the inProgress list.
     */
    public ImmutableList<ApplicantProgramData> inProgressIncludingPreScreener() {
      ImmutableList.Builder<ApplicantProgramData> inProgress =
          new ImmutableList.Builder<ApplicantProgramData>();

      preScreenerForm()
          .flatMap(ApplicantProgramData::latestApplicationLifecycleStage)
          .filter(stage -> stage.equals(LifecycleStage.DRAFT))
          .ifPresent(programData -> inProgress.add(preScreenerForm().get()));

      inProgress.addAll(inProgress());
      return inProgress.build();
    }
  }

  /**
   * Get corrected address from Esri and formats it as a map compatible with form data. It matches
   * the user selected address and looks that up in the list of suggestions retrieved earlier from
   * the Esri service. If ServiceArea validation is not enabled on this block the user is able to
   * elect to keep the address as they entered it.
   *
   * <p>Returns a map containing the corrected address along with the corrected state in a format
   * ready to be saved as form data.
   */
  public CompletionStage<ImmutableMap<String, String>> getCorrectedAddress(
      long applicantId,
      long programId,
      String blockId,
      Optional<String> selectedAddress,
      ImmutableList<AddressSuggestion> addressSuggestions) {
    // The enumerator improvements flag only changes block completion and validation checks. This
    // only looks up the block's address question, so the value doesn't matter.
    return getReadOnlyApplicantProgramService(
            applicantId, programId, /* enumeratorImprovementsEnabled= */ false)
        .thenComposeAsync(
            roApplicantProgramService -> {
              Optional<Block> blockMaybe = roApplicantProgramService.getActiveBlock(blockId);

              if (blockMaybe.isEmpty()) {
                return CompletableFuture.failedFuture(
                    new ProgramBlockNotFoundException(programId, blockId));
              }

              ApplicantQuestion applicantQuestion =
                  getFirstAddressCorrectionEnabledApplicantQuestion(blockMaybe.get());
              AddressQuestion addressQuestion = applicantQuestion.createAddressQuestion();

              Optional<AddressSuggestion> suggestionMaybe =
                  addressSuggestions.stream()
                      .filter(
                          addressSuggestion ->
                              addressSuggestion
                                  .getSingleLineAddress()
                                  .equals(selectedAddress.orElse("")))
                      .findFirst();

              ImmutableMap<String, String> questionPathToValueMap =
                  buildCorrectedAddressAsFormData(
                      applicantId,
                      programId,
                      blockId,
                      addressQuestion,
                      suggestionMaybe,
                      selectedAddress);

              return CompletableFuture.completedFuture(questionPathToValueMap);
            });
  }

  /** Maps address suggestion and corrected state into a form data compatible map */
  private ImmutableMap<String, String> buildCorrectedAddressAsFormData(
      long applicantId,
      long programId,
      String blockId,
      AddressQuestion addressQuestion,
      Optional<AddressSuggestion> suggestionMaybe,
      Optional<String> selectedAddress) {

    ImmutableMap.Builder<String, String> questionPathToValueMap = ImmutableMap.builder();

    if (suggestionMaybe.isPresent()) {
      AddressSuggestion suggestion = suggestionMaybe.get();
      Address address = suggestion.getAddress();
      AddressLocation location = suggestion.getLocation();

      questionPathToValueMap.put(addressQuestion.getStreetPath().toString(), address.getStreet());
      questionPathToValueMap.put(addressQuestion.getLine2Path().toString(), address.getLine2());
      questionPathToValueMap.put(addressQuestion.getCityPath().toString(), address.getCity());
      questionPathToValueMap.put(addressQuestion.getStatePath().toString(), address.getState());
      questionPathToValueMap.put(addressQuestion.getZipPath().toString(), address.getZip());
      questionPathToValueMap.put(
          addressQuestion.getLatitudePath().toString(), Double.toString(location.getLatitude()));
      questionPathToValueMap.put(
          addressQuestion.getLongitudePath().toString(), Double.toString(location.getLongitude()));
      questionPathToValueMap.put(
          addressQuestion.getWellKnownIdPath().toString(),
          Integer.toString(location.getWellKnownId()));
      questionPathToValueMap.put(
          addressQuestion.getCorrectedPath().toString(),
          CorrectedAddressState.CORRECTED.getSerializationFormat());
    } else if (selectedAddress.isPresent()
        && selectedAddress.get().equals(AddressCorrectionBlockView.USER_KEEPING_ADDRESS_VALUE)) {
      questionPathToValueMap.put(
          addressQuestion.getCorrectedPath().toString(),
          CorrectedAddressState.AS_ENTERED_BY_USER.getSerializationFormat());
    } else {
      questionPathToValueMap.put(
          addressQuestion.getCorrectedPath().toString(),
          CorrectedAddressState.FAILED.getSerializationFormat());
      logger.error(
          "Address correction failed for applicantId: {} programId: {} blockId: {}",
          applicantId,
          programId,
          blockId);
    }

    return questionPathToValueMap.build();
  }

  /**
   * Finds the first {@link ApplicantQuestion} that is an address question type and has address
   * correction enabled. When address correction is enabled we will make calls to the Esri service
   * to check the user supplied address. The passed in {@link Block} contains the metadata used to
   * determine if address correction is enabled for a question.
   */
  public ApplicantQuestion getFirstAddressCorrectionEnabledApplicantQuestion(Block block) {
    Optional<ApplicantQuestion> applicantQuestionMaybe =
        block.getAddressQuestionWithCorrectionEnabled();

    if (applicantQuestionMaybe.isEmpty()) {
      throw new RuntimeException(
          String.format(
              "Expected to find an address with address correction enabled in block %s, but did"
                  + " not.",
              block.getId()));
    }

    return applicantQuestionMaybe.get();
  }

  /** Gets address suggestions */
  public CompletionStage<AddressSuggestionGroup> getAddressSuggestionGroup(Block block) {
    ApplicantQuestion applicantQuestion = getFirstAddressCorrectionEnabledApplicantQuestion(block);
    AddressQuestion addressQuestion = applicantQuestion.createAddressQuestion();
    return esriClient.getAddressSuggestions(addressQuestion.getAddress());
  }

  /**
   * Checks for an {@link AddressQuestion} that has address correction enabled. If found and the
   * data in the database differs from the submitted form data. Set the corrected, latitude, and
   * longitude, and wellKnownId values to empty. This is done to allow triggering the address
   * correction process again, but only when there have been changes.
   *
   * <p>Otherwise if no {@link AddressQuestion} or no changes to the address we return the untouched
   * formdata
   */
  public CompletionStage<ImmutableMap<String, String>> resetAddressCorrectionWhenAddressChanged(
      long programId,
      Optional<Block> blockMaybe,
      String blockId,
      ImmutableMap<String, String> formData) {

    if (blockMaybe.isEmpty()) {
      return CompletableFuture.failedFuture(new ProgramBlockNotFoundException(programId, blockId));
    }

    Optional<ApplicantQuestion> addressQuestionMaybe =
        blockMaybe.get().getAddressQuestionWithCorrectionEnabled();

    if (addressQuestionMaybe.isEmpty()) {
      return CompletableFuture.completedFuture(formData);
    }

    AddressQuestion addressQuestion = addressQuestionMaybe.get().createAddressQuestion();

    if (addressQuestion.hasChanges(formData)) {
      return CompletableFuture.completedFuture(
          new ImmutableMap.Builder<String, String>()
              .putAll(formData)
              .put(addressQuestion.getCorrectedPath().toString(), "")
              .put(addressQuestion.getLatitudePath().toString(), "")
              .put(addressQuestion.getLongitudePath().toString(), "")
              .put(addressQuestion.getWellKnownIdPath().toString(), "")
              .build());
    }

    return CompletableFuture.completedFuture(formData);
  }

  /**
   * Checks the block for any {@link PhoneQuestion}. If any are found grab the phone number from the
   * formData and call the {@link PhoneValidationUtils#validatePhoneNumber(Optional, Optional)} to
   * calculate the country code.
   */
  public CompletionStage<ImmutableMap<String, String>> setPhoneCountryCode(
      long programId,
      Optional<Block> blockMaybe,
      String blockId,
      ImmutableMap<String, String> formData) {

    if (blockMaybe.isEmpty()) {
      return CompletableFuture.failedFuture(new ProgramBlockNotFoundException(programId, blockId));
    }

    // Get a writeable map so the existing paths can be replaced
    Map<String, String> newFormData = new java.util.HashMap<>(formData);

    for (ApplicantQuestion applicantQuestion :
        questionsToCleanForType(blockMaybe.get(), formData, QuestionType.PHONE)) {
      PhoneQuestion phoneQuestion = applicantQuestion.createPhoneQuestion();

      Optional<String> phoneNumber =
          Optional.of(newFormData.get(phoneQuestion.getPhoneNumberPath().toString()));

      PhoneValidationResult result = PhoneValidationUtils.determineCountryCode(phoneNumber);

      if (result.isValid()) {
        newFormData.put(
            phoneQuestion.getCountryCodePath().toString(), result.getCountryCode().orElse(""));
      }
    }

    return CompletableFuture.completedFuture(ImmutableMap.copyOf(newFormData));
  }

  /**
   * Checks the block for any {@link DateQuestion}. Since there are two different UI components that
   * can display date questions, consolidate any Date questions into the central date path so UI
   * differences are not reflected in the database.
   */
  public CompletionStage<ImmutableMap<String, String>> cleanDateQuestions(
      long programId,
      Optional<Block> blockMaybe,
      String blockId,
      ImmutableMap<String, String> formData) {

    if (blockMaybe.isEmpty()) {
      return CompletableFuture.failedFuture(new ProgramBlockNotFoundException(programId, blockId));
    }

    // Get a writeable map so the existing paths can be replaced
    Map<String, String> newFormData = new java.util.HashMap<>(formData);

    for (ApplicantQuestion applicantQuestion :
        questionsToCleanForType(blockMaybe.get(), formData, QuestionType.DATE)) {
      DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

      String singleDateValue = formData.get(dateQuestion.getDatePath().toString());
      String yearValue = formData.get(dateQuestion.getYearPath().toString());
      String monthValue = formData.get(dateQuestion.getMonthPath().toString());
      String dayValue = formData.get(dateQuestion.getDayPath().toString());
      // Whether at least one of the three values is present and non-empty.
      boolean hasMemorableDateValue =
          !(yearValue == null || yearValue.isEmpty())
              || !(monthValue == null || monthValue.isEmpty())
              || !(dayValue == null || dayValue.isEmpty());

      // If the value in the single input is not present or empty, and there is at least
      // one memorable date value, convert to a date.
      if ((singleDateValue == null || singleDateValue.isEmpty()) && hasMemorableDateValue) {
        // Note: If a memorable date input value is not present, replace it with a
        // placeholder. This will fail to parse as a date without throwing a
        // NullPointerException when building the date string.
        String dateString =
            String.format(
                "%s-%s-%s",
                yearValue,
                monthValue == null ? "" : Strings.padStart(monthValue, 2, '0'),
                dayValue == null ? "" : Strings.padStart(dayValue, 2, '0'));
        newFormData.put(dateQuestion.getDatePath().toString(), dateString);
      }
      // Remove the 3 individual paths, so they won't be stored.
      newFormData.remove(dateQuestion.getYearPath().toString());
      newFormData.remove(dateQuestion.getMonthPath().toString());
      newFormData.remove(dateQuestion.getDayPath().toString());
    }

    return CompletableFuture.completedFuture(ImmutableMap.copyOf(newFormData));
  }

  /**
   * Returns the questions in the block whose raw form data should be cleaned up before staging: the
   * visible questions of the given type, plus — when the block is an enumerator whose initial
   * question is of that type — the initial question contextualized to each entity present in the
   * form data. The initial question is excluded from {@link Block#getVisibleQuestions()}, so it
   * must be added here, or memorable-date and phone form data would never be consolidated for it.
   */
  private ImmutableList<ApplicantQuestion> questionsToCleanForType(
      Block block, ImmutableMap<String, String> formData, QuestionType type) {
    ImmutableList.Builder<ApplicantQuestion> builder = ImmutableList.builder();
    block.getVisibleQuestions().stream()
        .filter(question -> question.getType() == type)
        .forEach(builder::add);
    if (block.getInitialQuestion().map(question -> question.getType() == type).orElse(false)) {
      builder.addAll(initialQuestionsInFormData(block, formData));
    }
    return builder.build();
  }

  /**
   * Returns the enumerator's initial question contextualized to each entity index present in the
   * submitted form data. New entities aren't saved yet, so the indices are read from the form keys
   * rather than {@link Block#getContextualizedInitialQuestions()} (which reflects saved entities).
   */
  private ImmutableList<ApplicantQuestion> initialQuestionsInFormData(
      Block block, ImmutableMap<String, String> formData) {
    if (block.getInitialQuestion().isEmpty() || !block.isEnumerator()) {
      return ImmutableList.of();
    }
    Path enumeratorPath = block.getEnumeratorQuestion().getContextualizedPath();
    return formData.keySet().stream()
        .map(Path::create)
        .filter(path -> isInitialQuestionUpdate(path, enumeratorPath))
        .map(path -> getEntityIndexFromPath(path, enumeratorPath.segments().size()))
        .distinct()
        .map(block::createContextualizedInitialQuestion)
        .flatMap(Optional::stream)
        .collect(ImmutableList.toImmutableList());
  }

  /**
   * Update the applicant's application to use the latest active version of a program if there is a
   * newer one
   *
   * @return The new programId or empty if no change
   */
  public Optional<Long> updateApplicationToLatestProgramVersion(long applicantId, long programId) {
    Optional<Long> latestProgramId = programRepository.getMostRecentActiveProgramId(programId);

    if (latestProgramId.isPresent() && latestProgramId.get() > programId) {
      applicationRepository.updateDraftApplicationProgram(applicantId, latestProgramId.get());
      return latestProgramId;
    }

    return Optional.empty();
  }
}
