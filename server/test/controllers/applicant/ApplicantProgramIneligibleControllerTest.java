package controllers.applicant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static play.mvc.Http.Status.FORBIDDEN;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.ProfileUtils;
import auth.ProgramAccessChecks;
import controllers.WithMockedProfiles;
import java.util.Optional;
import junitparams.JUnitParamsRunner;
import models.ApplicantModel;
import models.DisplayMode;
import models.ProgramModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import play.i18n.MessagesApi;
import play.mvc.Http.Request;
import play.mvc.Result;
import repository.VersionRepository;
import services.LocalizedStrings;
import services.applicant.ApplicantService;
import services.monitoring.MonitoringMetricCounters;
import services.settings.SettingsManifest;
import support.ProgramBuilder;
import views.applicant.ineligible.ApplicantIneligibleView;

@RunWith(JUnitParamsRunner.class)
public final class ApplicantProgramIneligibleControllerTest extends WithMockedProfiles {

  private ApplicantProgramIneligibleController subject;
  private ProgramModel program;
  private ApplicantModel applicant;
  private SettingsManifest settingsManifest;

  @Before
  public void setUpWithFreshApplicant() {
    resetDatabase();

    program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .build();
    applicant = createApplicantWithMockedProfile();

    settingsManifest = mock(SettingsManifest.class);
    subject =
        new ApplicantProgramIneligibleController(
            instanceOf(ApplicantService.class),
            instanceOf(MessagesApi.class),
            instanceOf(ApplicantIneligibleView.class),
            instanceOf(ProfileUtils.class),
            settingsManifest,
            instanceOf(VersionRepository.class),
            instanceOf(ProgramSlugHandler.class),
            instanceOf(MonitoringMetricCounters.class),
            instanceOf(ProgramAccessChecks.class));
  }

  @Test
  public void ineligible_whenFeatureEnabledAndIsProgramIdFromUrl_redirectsToHome() {
    ProgramModel program = ProgramBuilder.newActiveProgram().build();
    String programId = String.valueOf(program.id);

    Request request = fakeRequestBuilder().build();
    when(settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject.ineligible(request, programId, Optional.empty()).toCompletableFuture().join();

    // Redirects to home since program IDs are not supported when feature is enabled and program
    // param expects a program slug
    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void ineligible_whenProgramSlugUrlsFeatureDisabledAndIsProgramSlugFromUrl_error() {
    String programSlug = program.getSlug();
    assertThatThrownBy(
            () -> subject.ineligible(fakeRequest(), programSlug, /* blockId= */ Optional.empty()))
        .isInstanceOf(RuntimeException.class)
        .hasMessage("Could not parse value from '' to a numeric value");
  }

  @Test
  public void ineligible_whenProgramSlugUrlsFeatureEnabledAndIsProgramSlugFromUrl_isOk() {
    String programSlug = program.getSlug();
    Request request = fakeRequestBuilder().build();
    when(this.settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .ineligible(request, programSlug, /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void ineligible_whenProgramSlugUrlsFeatureDisabledAndIsProgramIdFromUrl_isOk() {
    Result result =
        subject
            .ineligible(fakeRequest(), String.valueOf(program.id), /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void ineligible_escapesHtmlInShortDescription() {
    // newActiveProgram already sets a default-locale short description, so replace it here.
    ProgramModel programWithMarkup =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .buildDefinition()
            .toBuilder()
            .setLocalizedShortDescription(LocalizedStrings.withDefaultValue("<b>Food</b>"))
            .build()
            .toProgram();
    programWithMarkup.update();

    Result result =
        subject
            .ineligible(
                fakeRequest(),
                String.valueOf(programWithMarkup.id),
                /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).doesNotContain("<b>Food</b>");
    assertThat(contentAsString(result)).contains("&lt;b&gt;Food&lt;/b&gt;");
  }

  @Test
  public void ineligible_withBlockId_isOk() {
    Result result =
        subject
            .ineligible(fakeRequest(), String.valueOf(program.id), /* blockId= */ Optional.of("1"))
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void ineligible_noApplicantIdFound_redirectsToHome() {
    Request request = fakeRequestBuilder().header(skipUserProfile, "true").build();
    Result result =
        subject
            .ineligible(request, String.valueOf(program.id), /* blockId= */ Optional.of("1"))
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void
      ineligibleWithApplicantId_whenProgramSlugUrlsFeatureEnabledAndIsProgramIdFromUrl_redirectsToHome() {
    Request request = fakeRequestBuilder().build();
    when(this.settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);
    String programId = Long.toString(program.id);

    Result result =
        subject
            .ineligibleWithApplicantId(
                request, applicant.id, programId, /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();

    // Redirects to home since program IDs are not supported when feature is enabled and program
    // param expects a program slug
    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation()).hasValue("/");
  }

  @Test
  public void
      ineligibleWithApplicantId_whenProgramSlugUrlsFeatureDisabledAndIsProgramSlugFromUrl_error() {
    String programSlug = program.getSlug();
    assertThatThrownBy(
            () ->
                subject.ineligibleWithApplicantId(
                    fakeRequest(), applicant.id, programSlug, /* blockId= */ Optional.empty()))
        .isInstanceOf(RuntimeException.class)
        .hasMessage("Could not parse value from '' to a numeric value");
  }

  @Test
  public void
      ineligibleWithApplicantId_whenProgramSlugUrlsFeatureEnabledAndIsProgramSlugFromUrl_isOk() {
    String programSlug = program.getSlug();
    Request request = fakeRequestBuilder().build();
    when(this.settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .ineligibleWithApplicantId(
                request, applicant.id, programSlug, /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void
      ineligibleWithApplicantId_whenProgramSlugUrlsFeatureDisabledAndIsProgramIdFromUrl_isOk() {
    Result result =
        subject
            .ineligibleWithApplicantId(
                fakeRequest(),
                applicant.id,
                String.valueOf(program.id),
                /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void ineligibleWithApplicantId_returnsForbiddenForApplicantNotOwned() {
    createTIWithMockedProfile(applicant);
    ApplicantModel otherApplicant = createApplicant();

    Result result =
        subject
            .ineligibleWithApplicantId(
                fakeRequest(),
                otherApplicant.id,
                String.valueOf(program.id),
                /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(FORBIDDEN);
  }

  @Test
  public void ineligible_tiOnlyProgram_applicantWhoIsNotTi_isRejected() {
    ProgramModel tiOnlyProgram =
        ProgramBuilder.newActiveProgram("ti-only-program", DisplayMode.TI_ONLY)
            .withBlock()
            .withRequiredQuestion(testQuestionBank().nameApplicantName())
            .build();

    Result result =
        subject
            .ineligible(
                fakeRequest(), String.valueOf(tiOnlyProgram.id), /* blockId= */ Optional.empty())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(FORBIDDEN);
  }
}
