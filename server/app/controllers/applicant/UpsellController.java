package controllers.applicant;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.CiviFormProfile;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableList;
import controllers.CiviFormController;
import java.text.DateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import models.ApplicationModel;
import org.apache.commons.lang3.StringUtils;
import org.pac4j.core.authorization.authorizer.DefaultAuthorizers;
import org.pac4j.play.java.Secure;
import play.i18n.MessagesApi;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http;
import play.mvc.Result;
import repository.VersionRepository;
import services.applicant.ApplicantPersonalInfo;
import services.applicant.ApplicantService;
import services.applicant.ApplicantService.ApplicantProgramData;
import services.applicant.ReadOnlyApplicantProgramService;
import services.applications.ApplicationService;
import services.applications.PdfExporterService;
import services.export.PdfExporter;
import services.monitoring.MonitoringMetricCounters;
import services.program.ProgramNotFoundException;
import services.settings.SettingsManifest;
import views.applicant.upsell.ApplicantPreScreenerUpsellView;
import views.applicant.upsell.ApplicantUpsellView;
import views.applicant.upsell.UpsellParams;

/** Controller for handling methods for upselling applicants. */
public final class UpsellController extends CiviFormController {
  private final ClassLoaderExecutionContext classLoaderExecutionContext;
  private final ApplicantService applicantService;
  private final ApplicationService applicationService;
  private final ApplicantUpsellView upsellView;
  private final ApplicantPreScreenerUpsellView preScreenerUpsellView;
  private final MessagesApi messagesApi;
  private final PdfExporterService pdfExporterService;
  private final ProgramSlugHandler programSlugHandler;
  private final SettingsManifest settingsManifest;
  private final MonitoringMetricCounters metricCounters;

  @Inject
  public UpsellController(
      ClassLoaderExecutionContext classLoaderExecutionContext,
      ApplicantService applicantService,
      ApplicationService applicationService,
      ProfileUtils profileUtils,
      ApplicantUpsellView applicantUpsellView,
      ApplicantPreScreenerUpsellView applicantPreScreenerUpsellView,
      MessagesApi messagesApi,
      PdfExporterService pdfExporterService,
      VersionRepository versionRepository,
      ProgramSlugHandler programSlugHandler,
      SettingsManifest settingsManifest,
      MonitoringMetricCounters metricCounters) {
    super(profileUtils, versionRepository);
    this.classLoaderExecutionContext = checkNotNull(classLoaderExecutionContext);
    this.applicantService = checkNotNull(applicantService);
    this.applicationService = checkNotNull(applicationService);
    this.upsellView = checkNotNull(applicantUpsellView);
    this.preScreenerUpsellView = checkNotNull(applicantPreScreenerUpsellView);
    this.messagesApi = checkNotNull(messagesApi);
    this.pdfExporterService = checkNotNull(pdfExporterService);
    this.programSlugHandler = checkNotNull(programSlugHandler);
    this.settingsManifest = checkNotNull(settingsManifest);
    this.metricCounters = checkNotNull(metricCounters);
  }

  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  public CompletionStage<Result> considerRegister(
      Http.Request request,
      // TODO(#13249): Remove after the change to Optional is released.
      Optional<Long> applicantId,
      String programParam,
      long applicationId,
      String redirectTo,
      String submitTime) {
    CiviFormProfile profile = profileUtils.currentUserProfile(request);

    // Redirect home when the program param is the program id (numeric) but it should be the program
    // slug because the program slug URL is enabled
    boolean programSlugUrlsEnabled = settingsManifest.getProgramSlugUrlsEnabled(request);
    if (programSlugUrlsEnabled && StringUtils.isNumeric(programParam)) {
      metricCounters.getUrlWithProgramIdCall().labels("/considerSignIn", programParam).inc();
      return CompletableFuture.completedFuture(redirectToHome());
    }

    // Derive the applicant ID from the application.
    Optional<ApplicationModel> maybeApplication =
        applicationService.getApplicationAsync(applicationId).toCompletableFuture().join();
    if (maybeApplication.isEmpty()) {
      return CompletableFuture.completedFuture(notFound());
    }
    long appApplicantId = maybeApplication.get().getApplicant().id;
    String applicationProgramSlug = maybeApplication.get().getProgram().getSlug();

    return checkApplicantAuthorization(request, appApplicantId)
        .thenComposeAsync(
            _ -> {
              long programId =
                  programSlugHandler
                      .resolveProgramParam(programParam, appApplicantId, programSlugUrlsEnabled)
                      .toCompletableFuture()
                      .join();

              CompletableFuture<ApplicantPersonalInfo> applicantPersonalInfo =
                  applicantService.getPersonalInfo(appApplicantId).toCompletableFuture();

              CompletableFuture<ReadOnlyApplicantProgramService> roApplicantProgramService =
                  applicantService
                      .getReadOnlyApplicantProgramService(
                          appApplicantId,
                          programId,
                          settingsManifest.getEnumeratorImprovementsEnabled(request))
                      .toCompletableFuture();

              CompletableFuture<ApplicantService.ApplicationPrograms> relevantProgramsFuture =
                  applicantService
                      .relevantProgramsForApplicant(appApplicantId, profile, request)
                      .toCompletableFuture();

              return CompletableFuture.allOf(
                      applicantPersonalInfo, roApplicantProgramService, relevantProgramsFuture)
                  .thenComposeAsync(
                      _ -> {
                        // The page is only for the program the application is to, in any of its
                        // published versions.
                        if (!roApplicantProgramService
                                .join()
                                .getProgramSlug()
                                .equals(applicationProgramSlug)
                            || (versionRepository.isDraftProgram(programId)
                                && !versionRepository.isActiveProgram(programId))) {
                          throw new SecurityException();
                        }
                        if (!roApplicantProgramService
                            .join()
                            .getProgramDefinition()
                            .isPreScreenerForm()) {
                          // Only the pre-screener form needs to get the applicant's eligible
                          // programs this way.
                          return CompletableFuture.completedFuture(
                              Optional.<ImmutableList<ApplicantProgramData>>empty());
                        }
                        return applicantService
                            .maybeEligibleProgramsForApplicant(appApplicantId, profile, request)
                            .thenApplyAsync(Optional::of);
                      },
                      classLoaderExecutionContext.current())
                  .thenApplyAsync(
                      maybeEligiblePrograms -> {
                        ReadOnlyApplicantProgramService roService =
                            roApplicantProgramService.join();

                        Instant instant = Instant.parse(submitTime);
                        Date submitDate = Date.from(instant);
                        DateFormat dateFormat =
                            DateFormat.getDateInstance(
                                DateFormat.LONG, roService.getApplicantData().preferredLocale());
                        String formattedDate = dateFormat.format(submitDate);

                        UpsellParams.Builder paramsBuilder =
                            UpsellParams.builder()
                                .setRequest(request)
                                .setProgramTitle(roService.getProgramTitle())
                                .setProgramShortDescription(roService.getProgramShortDescription())
                                .setProfile(profile)
                                .setApplicantPersonalInfo(applicantPersonalInfo.join())
                                .setApplicationId(applicationId)
                                .setMessages(messagesApi.preferred(request))
                                .setCompletedProgramId(programId)
                                .setCompletedProgramSlug(roService.getProgramSlug())
                                .setCustomConfirmationMessage(
                                    roService.getCustomConfirmationMessage())
                                .setApplicantId(appApplicantId)
                                .setDateSubmitted(formattedDate);

                        if (roService.getProgramDefinition().isPreScreenerForm()) {
                          return ok(preScreenerUpsellView.render(
                                  paramsBuilder
                                      .setEligiblePrograms(
                                          maybeEligiblePrograms.orElseGet(ImmutableList::of))
                                      .build()))
                              .as(Http.MimeTypes.HTML);
                        } else {
                          return ok(upsellView.render(
                                  paramsBuilder
                                      .setEligiblePrograms(
                                          relevantProgramsFuture
                                              .join()
                                              .unappliedAndPotentiallyEligible())
                                      .build()))
                              .as(Http.MimeTypes.HTML);
                        }
                      },
                      classLoaderExecutionContext.current());
            },
            classLoaderExecutionContext.current())
        .exceptionally(
            ex -> {
              if (ex instanceof CompletionException) {
                Throwable cause = ex.getCause();
                if (cause instanceof SecurityException) {
                  return unauthorized();
                }
                if (cause instanceof ProgramNotFoundException) {
                  return notFound();
                }
              }
              throw new RuntimeException(ex);
            });
  }

  /** Download a PDF file of the application to the program. */
  @Secure(authorizers = DefaultAuthorizers.IS_AUTHENTICATED)
  public CompletionStage<Result> download(
      Http.Request request, long applicationId, long applicantId) throws ProgramNotFoundException {
    CompletableFuture<Void> authorization = checkApplicantAuthorization(request, applicantId);
    CompletableFuture<Optional<ApplicationModel>> applicationMaybe =
        applicationService.getApplicationAsync(applicationId).toCompletableFuture();

    return CompletableFuture.allOf(applicationMaybe, authorization)
        .thenApplyAsync(
            check -> {
              ApplicationModel application = applicationMaybe.join().get();
              // Ensure the provided applicant has access to the application.
              Long appApplicantId = application.getApplicant().id;
              if (appApplicantId != applicantId) {
                throw new SecurityException(
                    String.format(
                        "Applicant %d is not authorized to access application %d",
                        applicantId, applicationId));
              }

              // Only TIs should see scores in the pdf download
              boolean isTi = profileUtils.currentUserProfile(request).isTrustedIntermediary();

              boolean includeScores =
                  isTi && settingsManifest.getAnswerOptionScoringEnabled(request);
              PdfExporter.InMemoryPdf pdf =
                  pdfExporterService.generateApplicationPdf(
                      application, /* isAdmin= */ false, /* includeScores= */ includeScores);

              return ok(pdf.getByteArray())
                  .as("application/pdf")
                  .withHeader(
                      "Content-Disposition",
                      String.format("attachment; filename=\"%s\"", pdf.getFileName()));
            })
        .exceptionally(
            ex -> {
              if (ex instanceof CompletionException) {
                Throwable cause = ex.getCause();
                if (cause instanceof SecurityException) {
                  return unauthorized(cause.toString());
                }
                if (cause instanceof ProgramNotFoundException) {
                  return notFound();
                }
                if (cause instanceof NoSuchElementException) {
                  return notFound();
                }
              }
              throw new RuntimeException(ex);
            });
  }
}
