package controllers.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.UNAUTHORIZED;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;

import controllers.WithMockedProfiles;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import models.ApplicantModel;
import models.ApplicationModel;
import models.LifecycleStage;
import models.ProgramModel;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.Before;
import org.junit.Test;
import play.cache.NamedCacheImpl;
import play.cache.SyncCacheApi;
import play.inject.BindingKey;
import play.mvc.Result;
import repository.ReportingRepository;
import support.ProgramBuilder;

public final class AdminReportingControllerTest extends WithMockedProfiles {

  private static final String PROGRAM_A = "reporting-program-a";
  private static final String PROGRAM_B = "reporting-program-b";

  private AdminReportingController controller;
  private ProgramModel programA;
  private ProgramModel programB;

  @Before
  public void setUp() {
    resetDatabase();
    // Reporting data is cached across requests, so clear anything left by an earlier test.
    BindingKey<SyncCacheApi> reportingCacheKey =
        new BindingKey<>(SyncCacheApi.class)
            .qualifiedWith(new NamedCacheImpl("monthly-reporting-data"));
    app.injector().instanceOf(reportingCacheKey.asScala()).remove("monthly-reporting-data");
    controller = instanceOf(AdminReportingController.class);

    programA = ProgramBuilder.newActiveProgram(PROGRAM_A).build();
    programB = ProgramBuilder.newActiveProgram(PROGRAM_B).build();
    ApplicantModel applicant = createApplicant();
    submitApplication(applicant, programA);
    submitApplication(applicant, programB);
    submitApplication(applicant, programB);
    // The view of past months survives table truncation, so refresh it to drop other tests' data.
    instanceOf(ReportingRepository.class).refreshMonthlyReportingView();
  }

  @Test
  public void index_programAdmin_onlyListsAdministeredPrograms() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.index(fakeRequest());

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains(PROGRAM_A).doesNotContain(PROGRAM_B);
  }

  @Test
  public void index_civiFormAdmin_listsAllPrograms() {
    createGlobalAdminWithMockedProfile();

    Result result = controller.index(fakeRequest());

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains(PROGRAM_A).contains(PROGRAM_B);
  }

  @Test
  public void show_programAdmin_administeredProgram_ok() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.show(fakeRequest(), PROGRAM_A).toCompletableFuture().join();

    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void show_programAdmin_otherProgram_unauthorized() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.show(fakeRequest(), PROGRAM_B).toCompletableFuture().join();

    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void show_civiFormAdmin_anyProgram_ok() {
    createGlobalAdminWithMockedProfile();

    Result result = controller.show(fakeRequest(), PROGRAM_B).toCompletableFuture().join();

    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void downloadProgramCsv_programAdmin_administeredProgram_ok() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.downloadProgramCsv(fakeRequest(), PROGRAM_A);

    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void downloadProgramCsv_programAdmin_otherProgram_unauthorized() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.downloadProgramCsv(fakeRequest(), PROGRAM_B);

    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void downloadCsv_programAdmin_countsByProgram_onlyAdministeredPrograms() {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.downloadCsv(fakeRequest(), "APPLICATION_COUNTS_BY_PROGRAM");

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains(PROGRAM_A).doesNotContain(PROGRAM_B);
  }

  @Test
  public void downloadCsv_programAdmin_countsByMonth_onlyAdministeredPrograms() throws IOException {
    createProgramAdminWithMockedProfile(programA);

    Result result = controller.downloadCsv(fakeRequest(), "APPLICATION_COUNTS_BY_MONTH");

    assertThat(result.status()).isEqualTo(OK);
    // Program A has 1 submission this month and program B has 2.
    assertThat(monthlySubmissionCount(contentAsString(result))).isEqualTo("1");
  }

  @Test
  public void downloadCsv_civiFormAdmin_countsByMonth_allPrograms() throws IOException {
    createGlobalAdminWithMockedProfile();

    Result result = controller.downloadCsv(fakeRequest(), "APPLICATION_COUNTS_BY_MONTH");

    assertThat(result.status()).isEqualTo(OK);
    assertThat(monthlySubmissionCount(contentAsString(result))).isEqualTo("3");
  }

  /** Returns the "Submissions" column of the single data row in a by-month CSV. */
  private static String monthlySubmissionCount(String csv) throws IOException {
    List<CSVRecord> records =
        CSVParser.parse(csv, CSVFormat.DEFAULT.builder().setHeader().get()).getRecords();
    assertThat(records).hasSize(1);
    return records.get(0).get("Submissions");
  }

  private void submitApplication(ApplicantModel applicant, ProgramModel program) {
    Instant now = instanceOf(Clock.class).instant();
    ApplicationModel application = new ApplicationModel(applicant, program, LifecycleStage.ACTIVE);
    application.setApplicantData(applicant.getApplicantData());
    application.save();
    application.setCreateTimeForTest(now.minusSeconds(60));
    application.setSubmitTimeForTest(now);
    application.save();
  }
}
