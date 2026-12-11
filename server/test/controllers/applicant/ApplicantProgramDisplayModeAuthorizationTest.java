package controllers.applicant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.mvc.Http.Status.UNAUTHORIZED;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.ProfileUtils;
import auth.ProgramAccessChecks;
import auth.ProgramAcls;
import com.typesafe.config.Config;
import controllers.WithMockedProfiles;
import controllers.geo.AddressSuggestionJsonSerializer;
import java.util.Optional;
import java.util.Set;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.AccountModel;
import models.ApplicantModel;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import play.data.FormFactory;
import play.i18n.MessagesApi;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Result;
import repository.StoredFileRepository;
import repository.VersionRepository;
import services.applicant.ApplicantService;
import services.cloud.ApplicantStorageClient;
import services.monitoring.MonitoringMetricCounters;
import services.program.ProgramService;
import services.settings.SettingsManifest;
import support.ProgramBuilder;
import views.applicant.blocks.ApplicantProgramBlockEditView;
import views.applicant.review.ApplicantProgramSummaryView;

/**
 * Tests that the applicant program pages enforce who a program is for, not just which programs the
 * homepage lists.
 */
@RunWith(JUnitParamsRunner.class)
public final class ApplicantProgramDisplayModeAuthorizationTest extends WithMockedProfiles {
  private static final String EDIT_BUTTON_CLASS = "summary-edit-button";
  private static final String NO_LONGER_ACCEPTING_TEXT =
      "This program is no longer accepting applications";

  private ApplicantProgramBlocksController subject;
  private ApplicantModel applicant;

  @Before
  public void setUp() {
    resetDatabase();
    applicant = createApplicantWithMockedProfile();
    subject =
        new ApplicantProgramBlocksController(
            instanceOf(ApplicantService.class),
            instanceOf(MessagesApi.class),
            instanceOf(ClassLoaderExecutionContext.class),
            instanceOf(ApplicantProgramBlockEditView.class),
            instanceOf(FormFactory.class),
            instanceOf(ApplicantStorageClient.class),
            instanceOf(StoredFileRepository.class),
            instanceOf(ProfileUtils.class),
            instanceOf(Config.class),
            mock(SettingsManifest.class),
            instanceOf(AddressSuggestionJsonSerializer.class),
            instanceOf(VersionRepository.class),
            instanceOf(ProgramSlugHandler.class),
            instanceOf(ApplicantRoutes.class),
            instanceOf(EligibilityAlertSettingsCalculator.class),
            instanceOf(MonitoringMetricCounters.class),
            instanceOf(ProgramAccessChecks.class));
  }

  private ProgramModel programWithDisplayMode(DisplayMode displayMode) {
    return ProgramBuilder.newActiveProgram("program-" + displayMode, displayMode)
        .withBlock()
        .withRequiredQuestion(testQuestionBank().nameApplicantName())
        .build();
  }

  private Result edit(ProgramModel program) {
    return subject
        .edit(fakeRequest(), String.valueOf(program.id), "1", Optional.empty())
        .toCompletableFuture()
        .join();
  }

  @Test
  @Parameters({"PUBLIC", "HIDDEN_IN_INDEX"})
  public void edit_programOpenToApplicants_applicant_isServed(String displayMode) {
    assertThat(edit(programWithDisplayMode(DisplayMode.valueOf(displayMode))).status())
        .isEqualTo(OK);
  }

  @Test
  @Parameters({"TI_ONLY", "SELECT_TI", "DISABLED"})
  public void edit_programNotOpenToApplicants_applicant_isRejected(String displayMode) {
    assertThat(edit(programWithDisplayMode(DisplayMode.valueOf(displayMode))).status())
        .isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void editWithApplicantId_tiOnlyProgram_tiActingForClient_isServed() {
    ProgramModel program = programWithDisplayMode(DisplayMode.TI_ONLY);
    createTIWithMockedProfile(applicant);

    Result result =
        subject
            .editWithApplicantId(
                fakeRequest(),
                applicant.id,
                String.valueOf(program.id),
                "1",
                /* questionName= */ Optional.empty())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void edit_tiOnlyProgram_applicantWithDraftApplication_isRejected() {
    ProgramModel program = programWithDisplayMode(DisplayMode.TI_ONLY);
    resourceCreator().insertApplication(applicant, program, LifecycleStage.DRAFT);

    assertThat(edit(program).status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void edit_tiOnlyProgram_applicantWithSubmittedApplication_isRejected() {
    ProgramModel program = programWithDisplayMode(DisplayMode.TI_ONLY);
    resourceCreator().insertApplication(applicant, program, LifecycleStage.ACTIVE);

    assertThat(edit(program).status()).isEqualTo(UNAUTHORIZED);
  }

  private ApplicantProgramReviewController reviewController() {
    return new ApplicantProgramReviewController(
        instanceOf(ApplicantService.class),
        instanceOf(ClassLoaderExecutionContext.class),
        instanceOf(MessagesApi.class),
        instanceOf(ApplicantProgramSummaryView.class),
        instanceOf(ProfileUtils.class),
        mock(SettingsManifest.class),
        instanceOf(ProgramService.class),
        instanceOf(VersionRepository.class),
        instanceOf(ProgramSlugHandler.class),
        instanceOf(ApplicantRoutes.class),
        instanceOf(EligibilityAlertSettingsCalculator.class),
        instanceOf(MonitoringMetricCounters.class),
        instanceOf(ProgramAccessChecks.class));
  }

  private static String submitUrl(ProgramModel program) {
    return "/programs/" + program.id + "/submit";
  }

  private Result review(ProgramModel program) {
    return reviewController()
        .review(fakeRequest(), String.valueOf(program.id))
        .toCompletableFuture()
        .join();
  }

  @Test
  public void review_publicProgram_showsEditAndSubmitButtons() {
    ProgramModel program = programWithDisplayMode(DisplayMode.PUBLIC);
    resourceCreator().insertApplication(applicant, program, LifecycleStage.ACTIVE);

    Result result = review(program);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains(EDIT_BUTTON_CLASS)
        .contains(submitUrl(program))
        .doesNotContain(NO_LONGER_ACCEPTING_TEXT);
  }

  @Test
  public void review_tiOnlyProgram_applicantWithApplicationToOlderPublicVersion_isViewOnly() {
    ProgramModel olderVersion =
        ProgramBuilder.newObsoleteProgram("versioned-program")
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .build();
    resourceCreator().insertApplication(applicant, olderVersion, LifecycleStage.ACTIVE);
    ProgramModel program =
        ProgramBuilder.newActiveProgram("versioned-program", DisplayMode.TI_ONLY)
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .build();

    Result result = review(program);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains(NO_LONGER_ACCEPTING_TEXT)
        .doesNotContain(EDIT_BUTTON_CLASS)
        .doesNotContain(submitUrl(program));
  }

  @Test
  public void review_tiOnlyProgram_applicantWithDraftApplication_isViewOnly() {
    ProgramModel program = programWithDisplayMode(DisplayMode.TI_ONLY);
    resourceCreator().insertApplication(applicant, program, LifecycleStage.DRAFT);

    Result result = review(program);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains(NO_LONGER_ACCEPTING_TEXT)
        .doesNotContain(EDIT_BUTTON_CLASS)
        .doesNotContain(submitUrl(program));
  }

  @Test
  public void review_tiOnlyProgram_applicantWithoutApplication_redirectsHome() {
    Result result = review(programWithDisplayMode(DisplayMode.TI_ONLY));

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void submit_tiOnlyProgram_applicantWithDraftApplication_redirectsHome() {
    ProgramModel program = programWithDisplayMode(DisplayMode.TI_ONLY);
    resourceCreator().insertApplication(applicant, program, LifecycleStage.DRAFT);

    Result result =
        reviewController().submit(fakeRequest(), program.id).toCompletableFuture().join();

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void editWithApplicantId_selectTiProgram_tiOnTheListIsServed() {
    AccountModel ti = createTIWithMockedProfile(applicant);
    long tiGroupId = ti.getMemberOfGroup().orElseThrow().id;
    ProgramModel program = selectTiProgram(Set.of(tiGroupId));

    assertThat(editAsTi(program).status()).isEqualTo(OK);
  }

  @Test
  public void editWithApplicantId_selectTiProgram_tiNotOnTheListIsRejected() {
    AccountModel ti = createTIWithMockedProfile(applicant);
    long tiGroupId = ti.getMemberOfGroup().orElseThrow().id;
    ProgramModel program = selectTiProgram(Set.of(tiGroupId + 1000));

    assertThat(editAsTi(program).status()).isEqualTo(UNAUTHORIZED);
  }

  private ProgramModel selectTiProgram(Set<Long> tiGroupIds) {
    return ProgramBuilder.newActiveProgram("select-ti-program", DisplayMode.SELECT_TI)
        .withAcls(new ProgramAcls(tiGroupIds))
        .withBlock()
        .withRequiredQuestion(testQuestionBank().nameApplicantName())
        .build();
  }

  private Result editAsTi(ProgramModel program) {
    return subject
        .editWithApplicantId(
            fakeRequest(),
            applicant.id,
            String.valueOf(program.id),
            "1",
            /* questionName= */ Optional.empty())
        .toCompletableFuture()
        .join();
  }

  @Test
  public void edit_olderVersionOfTiOnlyProgram_applicantWhoIsNotTi_isRejected() {
    ProgramModel olderVersion =
        ProgramBuilder.newObsoleteProgram("versioned-program")
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .build();
    ProgramBuilder.newActiveProgram("versioned-program", DisplayMode.TI_ONLY)
        .withBlock()
        .withRequiredQuestion(testQuestionBank().nameApplicantName())
        .build();

    assertThat(edit(olderVersion).status()).isEqualTo(UNAUTHORIZED);
  }

  private ProgramModel loginOnlyProgram() {
    return ProgramBuilder.newActiveProgram("login-only-program", DisplayMode.PUBLIC)
        .withLoginOnly(true)
        .withBlock()
        .withRequiredQuestion(testQuestionBank().nameApplicantName())
        .build();
  }

  @Test
  public void edit_loginOnlyProgram_guest_isServedTheSignInPrompt() {
    ProgramModel program = loginOnlyProgram();

    Result result = edit(program);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("You must log in to apply for this program");
  }

  @Test
  public void submit_loginOnlyProgram_guestWithDraftApplication_redirectsHome() {
    ProgramModel program = loginOnlyProgram();
    resourceCreator().insertApplication(applicant, program, LifecycleStage.DRAFT);

    Result result =
        reviewController()
            .submit(fakeRequestBuilder().method("POST").build(), program.id)
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void edit_loginOnlyProgram_applicantWithAnAccount_isServed() {
    ProgramModel program = loginOnlyProgram();
    applicant.getAccount().setAuthorityId("authority-id").save();

    assertThat(edit(program).status()).isEqualTo(OK);
  }
}
