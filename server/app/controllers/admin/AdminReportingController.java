package controllers.admin;

import auth.Authorizers;
import auth.CiviFormProfile;
import auth.ProfileUtils;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableSet;
import com.typesafe.config.Config;
import controllers.BadRequestException;
import controllers.CiviFormController;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import org.pac4j.play.java.Secure;
import play.mvc.Http;
import play.mvc.Result;
import repository.VersionRepository;
import services.program.ProgramService;
import services.reporting.ReportingService;
import services.reporting.ReportingService.MonthlyStats;
import views.admin.reporting.AdminReportingPageView;
import views.admin.reporting.AdminReportingPageViewModel;
import views.admin.reporting.AdminReportingProgramPageView;
import views.admin.reporting.AdminReportingProgramPageViewModel;

/** Controller for displaying reporting data to the admin roles. */
public final class AdminReportingController extends CiviFormController {

  private final AdminReportingPageView adminReportingPageView;
  private final AdminReportingProgramPageView adminReportingProgramPageView;
  private final ProgramService programService;
  private final ReportingService reportingService;
  private final boolean useDeterministicStats;

  @Inject
  public AdminReportingController(
      AdminReportingPageView adminReportingPageView,
      AdminReportingProgramPageView adminReportingProgramPageView,
      ProfileUtils profileUtils,
      ProgramService programService,
      VersionRepository versionRepository,
      ReportingService reportingService,
      Config config) {
    super(profileUtils, versionRepository);
    this.adminReportingPageView = Preconditions.checkNotNull(adminReportingPageView);
    this.adminReportingProgramPageView = Preconditions.checkNotNull(adminReportingProgramPageView);
    this.programService = Preconditions.checkNotNull(programService);
    this.reportingService = Preconditions.checkNotNull(reportingService);
    this.useDeterministicStats =
        Preconditions.checkNotNull(config).getBoolean("reporting_use_deterministic_stats");
  }

  @Secure(authorizers = Authorizers.Labels.ANY_ADMIN)
  public Result index(Http.Request request) {
    AdminReportingPageViewModel model =
        AdminReportingPageViewModel.builder()
            .monthlyStats(monthlyStatsForCurrentUser(request))
            .useDeterministicStats(useDeterministicStats)
            .build();

    return ok(adminReportingPageView.render(request, model)).as(Http.MimeTypes.HTML);
  }

  @Secure(authorizers = Authorizers.Labels.ANY_ADMIN)
  public CompletionStage<Result> show(Http.Request request, String programSlug) {
    Optional<ImmutableSet<String>> visiblePrograms = programsVisibleToCurrentUser(request);
    return programService
        .getActiveFullProgramDefinitionAsync(programSlug)
        .thenApply(
            programDefinition -> {
              if (!canView(visiblePrograms, programDefinition.adminName())) {
                return unauthorized();
              }
              AdminReportingProgramPageViewModel model =
                  AdminReportingProgramPageViewModel.builder()
                      .monthlySubmissionsForProgram(
                          reportingService
                              .getMonthlyStats()
                              .monthlySubmissionsForProgram(programDefinition.adminName()))
                      .programSlug(programSlug)
                      .programName(programDefinition.adminName())
                      .enUSLocalizedProgramName(programDefinition.localizedName().getDefault())
                      .useDeterministicStats(useDeterministicStats)
                      .build();

              return ok(adminReportingProgramPageView.render(request, model))
                  .as(Http.MimeTypes.HTML);
            });
  }

  @Secure(authorizers = Authorizers.Labels.ANY_ADMIN)
  public Result downloadProgramCsv(Http.Request request, String programSlug) {
    Optional<ImmutableSet<String>> visiblePrograms = programsVisibleToCurrentUser(request);
    String programName =
        programService
            .getActiveFullProgramDefinitionAsync(programSlug)
            .toCompletableFuture()
            .join()
            .adminName();
    if (!canView(visiblePrograms, programName)) {
      return unauthorized();
    }

    String csv = reportingService.applicationsToProgramByMonthCsv(programName);

    return ok(csv)
        .as(Http.MimeTypes.BINARY)
        .withHeader(
            "Content-Disposition",
            String.format(
                "attachment; filename=\"%s\"", String.format("CiviForm_%s.csv", programSlug)));
  }

  /** Identifiers for the different data sets available for download. */
  public enum DataSetName {
    APPLICATION_COUNTS_BY_PROGRAM,
    APPLICATION_COUNTS_BY_MONTH
  }

  @Secure(authorizers = Authorizers.Labels.ANY_ADMIN)
  public Result downloadCsv(Http.Request request, String dataSetName) {
    MonthlyStats stats = monthlyStatsForCurrentUser(request);
    String csv;

    try {
      csv =
          switch (DataSetName.valueOf(dataSetName)) {
            case APPLICATION_COUNTS_BY_MONTH -> reportingService.applicationCountsByMonthCsv(stats);
            case APPLICATION_COUNTS_BY_PROGRAM ->
                reportingService.applicationCountsByProgramCsv(stats);
            default -> throw new BadRequestException("Unrecognized DataSetName: " + dataSetName);
          };
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new BadRequestException(e.getMessage());
    }

    return ok(csv)
        .as(Http.MimeTypes.BINARY)
        .withHeader(
            "Content-Disposition",
            String.format(
                "attachment; filename=\"%s\"",
                String.format("CiviForm_%s.csv", dataSetName.toLowerCase(Locale.ROOT))));
  }

  /**
   * Returns the admin names of the programs whose reporting the current user may see, or empty if
   * they may see every program. CiviForm admins see every program; program admins only see the
   * programs they administer, including in the all-program totals.
   */
  private Optional<ImmutableSet<String>> programsVisibleToCurrentUser(Http.Request request) {
    CiviFormProfile profile = profileUtils.currentUserProfile(request);
    if (profile.isCiviFormAdmin()) {
      return Optional.empty();
    }
    return Optional.of(
        ImmutableSet.copyOf(profile.getAccount().join().getAdministeredProgramNames()));
  }

  private MonthlyStats monthlyStatsForCurrentUser(Http.Request request) {
    return programsVisibleToCurrentUser(request)
        .map(reportingService::getMonthlyStatsForPrograms)
        .orElseGet(reportingService::getMonthlyStats);
  }

  private static boolean canView(
      Optional<ImmutableSet<String>> visiblePrograms, String programName) {
    return visiblePrograms.map(programs -> programs.contains(programName)).orElse(true);
  }
}
