package controllers.applicant;

import static com.google.common.base.Preconditions.checkNotNull;
import static controllers.CallbackController.REDIRECT_TO_SESSION_KEY;
import static java.util.concurrent.CompletableFuture.supplyAsync;

import actions.ProgramDisabledAction;
import auth.Authorizers;
import auth.CiviFormProfile;
import auth.ProfileUtils;
import auth.ProgramAccessChecks;
import com.google.common.collect.ImmutableList;
import controllers.CiviFormController;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import org.apache.commons.lang3.StringUtils;
import org.pac4j.core.authorization.authorizer.DefaultAuthorizers;
import org.pac4j.play.java.Secure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.i18n.MessagesApi;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.mvc.Results;
import play.mvc.With;
import repository.VersionRepository;
import services.applicant.ApplicantPersonalInfo;
import services.applicant.ApplicantService;
import services.applicant.ApplicantService.ApplicationPrograms;
import services.applicant.Block;
import services.monitoring.MonitoringMetricCounters;
import services.program.ProgramNotFoundException;
import services.settings.SettingsManifest;
import views.applicant.disabled.ApplicantDisabledProgramView;
import views.applicant.programindex.FilteredProgramsViewPartial;
import views.applicant.programindex.ProgramIndexView;

/**
 * Controller for handling methods for an applicant applying to programs. CAUTION: you must
 * explicitly check the current profile so that an unauthorized user cannot access another
 * applicant's data!
 */
public final class ApplicantProgramsController extends CiviFormController {

  private static final Logger logger = LoggerFactory.getLogger(ApplicantProgramsController.class);
  private final ClassLoaderExecutionContext classLoaderExecutionContext;
  private final ApplicantService applicantService;
  private final MessagesApi messagesApi;
  private final ApplicantDisabledProgramView disabledProgramInfoView;
  private final ProgramSlugHandler programSlugHandler;
  private final ApplicantRoutes applicantRoutes;
  private final SettingsManifest settingsManifest;
  private final ProgramIndexView programIndexView;
  private final FilteredProgramsViewPartial filteredProgramsViewPartial;
  private final MonitoringMetricCounters metricCounters;

  private final ProgramAccessChecks programAccessChecks;

  @Inject
  public ApplicantProgramsController(
      ClassLoaderExecutionContext classLoaderExecutionContext,
      ApplicantService applicantService,
      MessagesApi messagesApi,
      ApplicantDisabledProgramView disabledProgramInfoView,
      ProfileUtils profileUtils,
      VersionRepository versionRepository,
      ProgramSlugHandler programSlugHandler,
      ApplicantRoutes applicantRoutes,
      SettingsManifest settingsManifest,
      ProgramIndexView programIndexView,
      FilteredProgramsViewPartial filteredProgramsViewPartial,
      MonitoringMetricCounters metricCounters,
      ProgramAccessChecks programAccessChecks) {
    this.programAccessChecks = checkNotNull(programAccessChecks);
    super(profileUtils, versionRepository);
    this.classLoaderExecutionContext = checkNotNull(classLoaderExecutionContext);
    this.applicantService = checkNotNull(applicantService);
    this.messagesApi = checkNotNull(messagesApi);
    this.disabledProgramInfoView = checkNotNull(disabledProgramInfoView);
    this.programSlugHandler = checkNotNull(programSlugHandler);
    this.applicantRoutes = checkNotNull(applicantRoutes);
    this.settingsManifest = checkNotNull(settingsManifest);
    this.programIndexView = checkNotNull(programIndexView);
    this.filteredProgramsViewPartial = checkNotNull(filteredProgramsViewPartial);
    this.metricCounters = checkNotNull(metricCounters);
  }

  /** Renders the index page for TIs applying on behalf of clients. */
  @Secure(authorizers = Authorizers.Labels.TI)
  public CompletionStage<Result> indexWithApplicantId(
      Request request,
      long applicantId,
      List<String> categories /* The selected program categories */) {
    CiviFormProfile requesterProfile = profileUtils.currentUserProfile(request);

    CompletionStage<ApplicantPersonalInfo> applicantStage =
        applicantService.getPersonalInfo(applicantId);

    return applicantStage
        .thenComposeAsync(v -> checkApplicantAuthorization(request, applicantId))
        .thenComposeAsync(
            v ->
                applicantService.relevantProgramsForApplicant(
                    applicantId, requesterProfile, request),
            classLoaderExecutionContext.current())
        .thenApplyAsync(
            applicationPrograms -> {
              Result result =
                  ok(programIndexView.render(
                          messagesApi.preferred(request),
                          request,
                          Optional.of(applicantId),
                          applicantStage.toCompletableFuture().join(),
                          applicationPrograms,
                          Optional.of(requesterProfile)))
                      .as(Http.MimeTypes.HTML);
              // If the user has been to the index page, any existing redirects should be
              // cleared to avoid an experience where they're unexpectedly redirected after
              // logging in.
              return result.removingFromSession(request, REDIRECT_TO_SESSION_KEY);
            },
            classLoaderExecutionContext.current())
        .exceptionally(
            ex -> {
              if (ex instanceof CompletionException) {
                if (ex.getCause() instanceof SecurityException) {
                  // If the applicant id in the URL does not correspond to the current user, start
                  // from scratch. This could happen if a user bookmarks a URL.
                  return redirectToHome();
                }
              }
              throw new RuntimeException(ex);
            });
  }

  /**
   * When the user is not logged in or tied to a guest account, show them the list of publicly
   * viewable programs.
   */
  @Secure(authorizers = Authorizers.Labels.APPLICANT)
  public CompletionStage<Result> indexWithoutApplicantId(Request request, List<String> categories) {
    CompletableFuture<ApplicationPrograms> programsFuture =
        applicantService.relevantProgramsWithoutApplicant(request).toCompletableFuture();

    return programsFuture.thenApplyAsync(
        programs ->
            ok(programIndexView.render(
                    messagesApi.preferred(request),
                    request,
                    Optional.empty(),
                    ApplicantPersonalInfo.ofGuestUser(),
                    programsFuture.join(),
                    Optional.empty()))
                .as(Http.MimeTypes.HTML));
  }

  public CompletionStage<Result> index(Request request, List<String> categories) {
    var optionalProfile = profileUtils.optionalCurrentUserProfile(request);
    if (optionalProfile.isEmpty()) {
      return indexWithoutApplicantId(request, categories);
    }
    // Only allow standard applicants (non Admin/TIs) to access the program
    // list.  They should not be able to apply on their own behalf which this
    // method allows for. Valid uses of index for TIs is done through
    // indexWithApplicantId().
    //
    // Note: The cleaner way to do this would be to set authorizers =
    // APPLICANT on the  method/route.  This however creates a loop between
    // /programs and / when users log out, and why is unclear.
    var profile = optionalProfile.get();
    if (profile.isTrustedIntermediary() || profile.isProgramAdmin() || profile.isCiviFormAdmin()) {
      return CompletableFuture.completedFuture(redirectToHome());
    }

    Optional<Long> applicantId = getApplicantId(request);
    if (applicantId.isEmpty()) {
      // This route should not have been computed for the user in this case, but they may have
      // gotten the URL from another source.
      return indexWithoutApplicantId(request, categories);
    }
    return indexWithApplicantId(request, applicantId.get(), categories);
  }

  // This controller method disambiguates between two routes:
  //
  // - /programs/<program-id>
  // - /programs/<program-slug>
  //
  // The program id route is deprecated, so it always redirects to home.
  @Secure(authorizers = Authorizers.Labels.APPLICANT)
  public CompletionStage<Result> show(Request request, String programParam) {
    if (StringUtils.isNumeric(programParam)) {
      // We no longer support (or provide) links to numeric program ID (See issue #8599), redirect
      // to home.
      return CompletableFuture.completedFuture(redirectToHome());
    } else {
      return programSlugHandler.showProgram(this, request, programParam);
    }
  }

  /**
   * Renders a program page for TIs applying on behalf of clients and CiviForm admins previewing
   * programs.
   */
  @Secure(authorizers = Authorizers.Labels.TI_OR_CIVIFORM_ADMIN)
  public CompletionStage<Result> showWithApplicantId(
      Request request, long applicantId, String programName) {
    if (StringUtils.isNumeric(programName)) {
      // We no longer support (or provide) links to numeric program ID (See issue #8599), redirect
      // to home.
      return CompletableFuture.completedFuture(redirectToHome());
    } else {
      CiviFormProfile profile = profileUtils.currentUserProfile(request);
      return checkApplicantAuthorization(request, applicantId)
          .thenComposeAsync(
              v ->
                  programSlugHandler.showProgramWithApplicantId(
                      this, request, programName, applicantId, profile),
              classLoaderExecutionContext.current())
          .exceptionally(
              ex -> {
                if (ex instanceof CompletionException) {
                  if (ex.getCause() instanceof SecurityException) {
                    return redirectToHome();
                  }
                }
                throw new RuntimeException(ex);
              });
    }
  }

  /**
   * Renders the initial application edit screen for TIs applying on behalf of clients and CiviForm
   * admins previewing programs.
   */
  @Secure(authorizers = Authorizers.Labels.TI_OR_CIVIFORM_ADMIN)
  @With(ProgramDisabledAction.class)
  public CompletionStage<Result> editWithApplicantId(
      Request request, long applicantId, String programParam) {
    // Redirect home when the program param is the program id (numeric) but it should be the program
    // slug because the program slug URL is enabled
    boolean programSlugUrlsEnabled = settingsManifest.getProgramSlugUrlsEnabled(request);
    if (programSlugUrlsEnabled && StringUtils.isNumeric(programParam)) {
      metricCounters
          .getUrlWithProgramIdCall()
          .labels("/applicants/:applicantId/programs/:programParam/edit", programParam)
          .inc();
      return CompletableFuture.completedFuture(redirectToHome());
    }
    return editInternal(request, applicantId, programParam);
  }

  private CompletionStage<Result> editInternal(
      Request request, long applicantId, String programParam) {
    boolean programSlugUrlsEnabled = settingsManifest.getProgramSlugUrlsEnabled(request);
    return programSlugHandler
        .resolveProgramParam(programParam, applicantId, programSlugUrlsEnabled)
        .thenCompose(
            programId -> {
              CiviFormProfile profile = profileUtils.currentUserProfile(request);

              // Determine first incomplete block, then redirect to other edit.
              return checkApplicantAuthorization(request, applicantId)
                  .thenComposeAsync(
                      v ->
                          programAccessChecks.checkProgramAuthorization(
                              request, applicantId, programId))
                  .thenComposeAsync(
                      v ->
                          applicantService.getReadOnlyApplicantProgramService(
                              applicantId,
                              programId,
                              settingsManifest.getEnumeratorImprovementsEnabled(request)))
                  .thenApplyAsync(
                      roApplicantService -> {
                        Optional<Block> blockMaybe =
                            roApplicantService.getFirstBlockRequiringAction(
                                /* includeStatic= */ true);
                        if (programSlugUrlsEnabled) {
                          return blockMaybe.flatMap(
                              block ->
                                  Optional.of(
                                      found(
                                          applicantRoutes.blockEdit(
                                              profile,
                                              applicantId,
                                              programSlugHandler.getProgramSlug(programParam),
                                              block.getId(),
                                              /* questionName= */ Optional.empty()))));
                        }
                        return blockMaybe.flatMap(
                            block ->
                                Optional.of(
                                    found(
                                        applicantRoutes.blockEdit(
                                            profile,
                                            applicantId,
                                            programId,
                                            block.getId(),
                                            /* questionName= */ Optional.empty()))));
                      },
                      classLoaderExecutionContext.current())
                  .thenComposeAsync(
                      resultMaybe -> {
                        if (resultMaybe.isEmpty()) {
                          return supplyAsync(
                              () -> {
                                if (settingsManifest.getProgramSlugUrlsEnabled(request)) {
                                  String programSlug =
                                      programSlugHandler.getProgramSlug(programParam);
                                  return redirect(
                                      applicantRoutes.review(profile, applicantId, programSlug));
                                }
                                return redirect(
                                    applicantRoutes.review(profile, applicantId, programId));
                              });
                        }
                        return supplyAsync(resultMaybe::get);
                      },
                      classLoaderExecutionContext.current())
                  .exceptionally(
                      ex -> {
                        if (ex instanceof CompletionException) {
                          Throwable cause = ex.getCause();
                          if (cause instanceof SecurityException) {
                            // If the applicant id in the URL does not correspond to the current
                            // user, start
                            // from scratch. This could happen if a user bookmarks a URL.
                            return redirectToHome();
                          }
                          if (cause instanceof ProgramNotFoundException) {
                            return badRequest(cause.toString());
                          }
                          throw new RuntimeException(cause);
                        }
                        throw new RuntimeException(ex);
                      });
            });
  }

  @Secure(authorizers = Authorizers.Labels.APPLICANT)
  @With(ProgramDisabledAction.class)
  public CompletionStage<Result> edit(Request request, String programParam) {
    // Redirect home when the program param is the program id (numeric) but it should be the program
    // slug because the program slug URL is enabled
    boolean programSlugUrlsEnabled = settingsManifest.getProgramSlugUrlsEnabled(request);
    if (programSlugUrlsEnabled && StringUtils.isNumeric(programParam)) {
      metricCounters
          .getUrlWithProgramIdCall()
          .labels("/programs/:programParam/edit", programParam)
          .inc();
      return CompletableFuture.completedFuture(redirectToHome());
    }

    Optional<Long> applicantId = getApplicantId(request);
    if (applicantId.isEmpty()) {
      // This route should not have been computed for the user in this case, but they may have
      // gotten the URL from another source.
      return CompletableFuture.completedFuture(redirectToHome());
    }

    return editInternal(request, applicantId.get(), programParam);
  }

  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  public CompletionStage<Result> showInfoDisabledProgram(Request request, String programSlug) {
    Optional<Long> applicantId = getApplicantId(request);
    CompletionStage<ApplicantPersonalInfo> applicantStage =
        applicantService.getPersonalInfo(applicantId.get());
    return CompletableFuture.completedFuture(
        Results.notFound(
                disabledProgramInfoView.render(
                    messagesApi.preferred(request),
                    request,
                    applicantId.orElseThrow(),
                    applicantStage.toCompletableFuture().join()))
            .as(Http.MimeTypes.HTML));
  }

  /**
   * Serves an HTMX partial view when the user selects program category filters. The partial view
   * displays recommended and other programs based on the selected categories.
   */
  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  public CompletionStage<Result> hxFilter(
      Request request, List<String> categories, String applicantId) {
    Optional<Long> maybeApplicantId = parseApplicantId(request, applicantId);
    CompletableFuture<ApplicationPrograms> programsFuture;
    CiviFormProfile requesterProfile = profileUtils.currentUserProfile(request);
    if (maybeApplicantId.isEmpty()) {
      programsFuture =
          applicantService.relevantProgramsWithoutApplicant(request).toCompletableFuture();
    } else {
      programsFuture =
          checkApplicantAuthorization(request, maybeApplicantId.get())
              .thenComposeAsync(
                  _ ->
                      applicantService.relevantProgramsForApplicant(
                          maybeApplicantId.get(), requesterProfile, request),
                  classLoaderExecutionContext.current())
              .toCompletableFuture();
    }

    return CompletableFuture.supplyAsync(
            () ->
                Results.ok(
                        filteredProgramsViewPartial.render(
                            messagesApi.preferred(request),
                            request,
                            maybeApplicantId,
                            ApplicantPersonalInfo.ofGuestUser(),
                            programsFuture.join(),
                            Optional.of(requesterProfile),
                            ImmutableList.copyOf(categories)))
                    .as("text/html"))
        .exceptionally(
            ex -> {
              if (ex instanceof CompletionException && ex.getCause() instanceof SecurityException) {
                return Results.forbidden();
              }
              logger.error(
                  "There was an error in rendering the filtered programs"
                      + " partial view with these categories: "
                      + String.join(",", categories),
                  ex);
              return Results.internalServerError("There was an error in filtering the programs.");
            });
  }

  /**
   * Parses the applicant ID from the request or the provided string.
   *
   * <p>If the provided `applicantId` string is null or blank, or if it cannot be parsed as a Long,
   * this method attempts to retrieve the applicant ID from the request using {@link
   * #getApplicantId(Request)}. If successful, the parsed or retrieved applicant ID is returned as
   * an `Optional<Long>`.
   *
   * @param request Http request
   * @param applicantId Id of the applicant
   * @return parsed applicant id
   */
  private Optional<Long> parseApplicantId(Request request, String applicantId) {
    if (applicantId == null || applicantId.isBlank()) {
      return getApplicantId(request); // Handle null or blank input
    }
    try {
      return Optional.of(Long.parseLong(applicantId));
    } catch (NumberFormatException e) {
      logger.warn("Invalid applicantId format: " + applicantId + ": " + e.getMessage());
      return getApplicantId(request);
    }
  }
}
