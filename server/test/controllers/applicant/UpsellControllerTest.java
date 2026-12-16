package controllers.applicant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.mvc.Http.Status.UNAUTHORIZED;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.ProfileFactory;
import auth.ProfileUtils;
import controllers.WithMockedProfiles;
import java.time.Instant;
import java.util.Optional;
import models.ApplicantModel;
import models.ApplicationModel;
import models.ProgramModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import play.i18n.MessagesApi;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http.Request;
import play.mvc.Result;
import repository.VersionRepository;
import services.applicant.ApplicantService;
import services.applications.ApplicationService;
import services.applications.PdfExporterService;
import services.monitoring.MonitoringMetricCounters;
import services.program.ProgramDefinition;
import services.program.ProgramNotFoundException;
import services.settings.SettingsManifest;
import support.ProgramBuilder;
import views.applicant.upsell.ApplicantPreScreenerUpsellView;
import views.applicant.upsell.ApplicantUpsellView;

public final class UpsellControllerTest extends WithMockedProfiles {

  public static final Instant FAKE_SUBMIT_TIME = Instant.parse("2024-01-01T01:00:00.00Z");

  private UpsellController subject;
  private SettingsManifest settingsManifest;
  private PdfExporterService pdfExporterService;

  @Before
  public void setUp() {
    resetDatabase();
    settingsManifest = mock(SettingsManifest.class);
    pdfExporterService = spy(instanceOf(PdfExporterService.class));
    subject =
        new UpsellController(
            instanceOf(ClassLoaderExecutionContext.class),
            instanceOf(ApplicantService.class),
            instanceOf(ApplicationService.class),
            instanceOf(ProfileUtils.class),
            instanceOf(ApplicantUpsellView.class),
            instanceOf(ApplicantPreScreenerUpsellView.class),
            instanceOf(MessagesApi.class),
            pdfExporterService,
            instanceOf(VersionRepository.class),
            instanceOf(ProgramSlugHandler.class),
            settingsManifest,
            instanceOf(MonitoringMetricCounters.class));
  }

  @Test
  public void considerRegister_redirectsToUpsellViewForDefaultProgramType() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);
    String redirectLocation = "someUrl";

    Request request = fakeRequestBuilder().build();
    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id),
                String.valueOf(programDefinition.id()),
                application.id,
                redirectLocation,
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Application confirmation");
    assertThat(contentAsString(result)).contains("Create an account");
  }

  @Test
  public void considerRegister_whenProgramSlugUrlsEnabled_withProgramId_redirectsHome() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);
    String redirectLocation = "someUrl";

    Request request = fakeRequestBuilder().build();
    when(settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id),
                String.valueOf(programDefinition.id()),
                application.id,
                redirectLocation,
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation().get()).isEqualTo("/");
  }

  @Test
  public void
      considerRegister_whenProgramSlugUrlsEnabled_redirectsToUpsellViewForDefaultProgramType() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);
    String redirectLocation = "someUrl";

    Request request = fakeRequestBuilder().build();
    when(settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id),
                programDefinition.slug(),
                application.id,
                redirectLocation,
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Application confirmation");
    assertThat(contentAsString(result)).contains("Create an account");
  }

  @Test
  public void
      considerRegister_whenProgramSlugUrlsEnabled_redirectsToUpsellViewForPrescreenerProgramType() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActivePreScreenerForm("test-program").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);
    String redirectLocation = "someUrl";

    Request request = fakeRequestBuilder().build();
    when(settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id),
                programDefinition.slug(),
                application.id,
                redirectLocation,
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Application confirmation");
    assertThat(contentAsString(result)).contains("Create an account");
  }

  @Test
  public void considerRegister_preScreenerMoreResourcesLinkWithMarkup_isEscaped() {
    String body =
        renderPreScreenerUpsell(
            "https://x\"><base href=\"https://evil.example/\"><a x=\"",
            "<img src=x onerror=alert(1)>");

    assertThat(body).doesNotContain("<base ");
    assertThat(body).doesNotContain("<img src=x");
    assertThat(body).contains(">&lt;img src=x onerror=alert(1)&gt;</a");
  }

  @Test
  public void considerRegister_preScreenerMoreResourcesLinkPlain_linksToUrl() {
    String body = renderPreScreenerUpsell("https://example.com/help?a=1&b=2", "More help");

    assertThat(body).contains("href=\"https://example.com/help?a=1&amp;b=2\"");
    assertThat(body).contains(">More help</a");
  }

  private String renderPreScreenerUpsell(String linkHref, String linkText) {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActivePreScreenerForm("test-program").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);
    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("COMMON_INTAKE_MORE_RESOURCES_LINK_HREF", linkHref)
            .addCiviFormSetting("COMMON_INTAKE_MORE_RESOURCES_LINK_TEXT", linkText)
            .build();
    when(settingsManifest.getProgramSlugUrlsEnabled(request)).thenReturn(true);

    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id),
                programDefinition.slug(),
                application.id,
                "someUrl",
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(OK);
    return contentAsString(result);
  }

  @Test
  // Test deprecation of Applicant ID
  public void considerRegister_ignoresProvidedApplicantId_usesApplicationApplicant() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);

    // Pass a bogus applicantId — the controller should ignore it and use the application's
    // applicant instead.
    Request request = fakeRequestBuilder().build();
    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(applicant.id + 9999),
                String.valueOf(programDefinition.id()),
                application.id,
                "someUrl",
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void considerRegister_otherUsersApplication_returnsUnauthorized() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    createApplicantWithMockedProfile();
    ApplicantModel otherApplicant = createApplicant();
    ApplicationModel otherApplication =
        resourceCreator.insertActiveApplication(otherApplicant, programDefinition.toProgram());
    otherApplication.setSubmitTimeForTest(FAKE_SUBMIT_TIME);

    Request request = fakeRequestBuilder().build();
    Result result =
        subject
            .considerRegister(
                request,
                Optional.of(otherApplicant.id),
                String.valueOf(programDefinition.id()),
                otherApplication.id,
                "someUrl",
                otherApplication.getSubmitTime().toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void considerRegister_programParamForAnotherProgram_returnsUnauthorized() {
    ProgramDefinition appliedProgram =
        ProgramBuilder.newActiveProgram("applied program", "desc").buildDefinition();
    ProgramDefinition otherProgram =
        ProgramBuilder.newDraftProgram("other program", "secret description").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, appliedProgram.toProgram());
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);

    Result result =
        subject
            .considerRegister(
                fakeRequestBuilder().build(),
                Optional.of(applicant.id),
                String.valueOf(otherProgram.id()),
                application.id,
                "someUrl",
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
    assertThat(contentAsString(result)).doesNotContain("secret description");
  }

  @Test
  public void considerRegister_draftVersionOfTheApplicationsProgram_returnsUnauthorized() {
    ProgramModel activeVersion = ProgramBuilder.newActiveProgram("drafted program").build();
    ProgramModel draftVersion =
        ProgramBuilder.newDraftProgram("drafted program", "unpublished description").build();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, activeVersion);
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);

    Result result =
        subject
            .considerRegister(
                fakeRequestBuilder().build(),
                Optional.of(applicant.id),
                String.valueOf(draftVersion.id),
                application.id,
                "someUrl",
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
    assertThat(contentAsString(result)).doesNotContain("unpublished description");
  }

  @Test
  public void considerRegister_newerVersionOfTheApplicationsProgram_isOk() {
    ProgramModel olderVersion = ProgramBuilder.newObsoleteProgram("versioned program").build();
    ProgramModel activeVersion = ProgramBuilder.newActiveProgram("versioned program").build();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application = resourceCreator.insertActiveApplication(applicant, olderVersion);
    application.setSubmitTimeForTest(FAKE_SUBMIT_TIME);

    Result result =
        subject
            .considerRegister(
                fakeRequestBuilder().build(),
                Optional.of(applicant.id),
                String.valueOf(activeVersion.id),
                application.id,
                "someUrl",
                application.getSubmitTime().toString())
            .toCompletableFuture()
            .join();

    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void considerRegister_invalidApplicationId_returnsNotFound() {

    Request request = fakeRequestBuilder().build();
    Result result =
        subject
            .considerRegister(
                request,
                Optional.empty(),
                "some-program",
                /* applicationId= */ 0,
                "someUrl",
                FAKE_SUBMIT_TIME.toString())
            .toCompletableFuture()
            .join();
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void download_authenticatedApplicant() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());

    Result result;
    try {
      result =
          subject
              .download(fakeRequest(), application.id, applicant.id)
              .toCompletableFuture()
              .join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void download_authenticatedApplicant_differentUsersApplication_unauthorized() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicantModel otherApplicant = createApplicant();
    ApplicationModel otherApplication =
        resourceCreator.insertActiveApplication(otherApplicant, programDefinition.toProgram());

    Result result;
    try {
      result =
          subject
              .download(fakeRequest(), otherApplication.id, applicant.id)
              .toCompletableFuture()
              .join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void download_authenticatedTI() {
    ProfileFactory profileFactory = instanceOf(ProfileFactory.class);
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel managedApplicant = createApplicant();
    createTIWithMockedProfile(managedApplicant);
    profileFactory.createFakeTrustedIntermediary();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(managedApplicant, programDefinition.toProgram());

    Result result;
    try {
      result =
          subject
              .download(fakeRequest(), application.id, managedApplicant.id)
              .toCompletableFuture()
              .join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void download_authenticatedTI_unmanagedUsersApplication_unauthorized() {
    ProfileFactory profileFactory = instanceOf(ProfileFactory.class);
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel managedApplicant = createApplicant();
    ApplicantModel unmanagedApplicant = createApplicant();
    ApplicationModel unmanagedApplication =
        resourceCreator.insertActiveApplication(unmanagedApplicant, programDefinition.toProgram());
    createTIWithMockedProfile(managedApplicant);
    profileFactory.createFakeTrustedIntermediary();

    Result result;
    try {
      result =
          subject
              .download(fakeRequest(), unmanagedApplication.id, managedApplicant.id)
              .toCompletableFuture()
              .join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void download_unauthorizedTI() {
    ProfileFactory profileFactory = instanceOf(ProfileFactory.class);
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel unmanagedApplicant = createApplicant();
    ApplicantModel managedApplicant = createApplicant();
    createTIWithMockedProfile(managedApplicant);
    profileFactory.createFakeTrustedIntermediary();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(managedApplicant, programDefinition.toProgram());

    Result result;
    try {
      result =
          subject
              .download(fakeRequest(), application.id, unmanagedApplicant.id)
              .toCompletableFuture()
              .join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void download_invalidApplicantID() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());

    Result result;
    try {
      result = subject.download(fakeRequest(), application.id, 0).toCompletableFuture().join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void download_invalidApplicationID() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());

    Result result;
    try {
      result = subject.download(fakeRequest(), 0, applicant.id).toCompletableFuture().join();
    } catch (ProgramNotFoundException e) {
      throw new RuntimeException(e);
    }
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void download_authenticatedApplicant_flagOn_doesNotIncludeScores() throws Exception {
    when(settingsManifest.getAnswerOptionScoringEnabled(any())).thenReturn(true);
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel applicant = createApplicantWithMockedProfile();
    ApplicationModel application =
        resourceCreator.insertActiveApplication(applicant, programDefinition.toProgram());

    subject.download(fakeRequest(), application.id, applicant.id).toCompletableFuture().join();

    // The last param passed in to generateApplicationPdf is includeScores. We expect it to be false
    // here because an applicant is downloading the application.
    verify(pdfExporterService)
        .generateApplicationPdf(any(ApplicationModel.class), eq(false), eq(false));
  }

  @Test
  public void download_tiUser_flagOn_includesScores() throws Exception {
    when(settingsManifest.getAnswerOptionScoringEnabled(any())).thenReturn(true);
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel managedApplicant = createApplicant();
    createTIWithMockedProfile(managedApplicant);
    ApplicationModel application =
        resourceCreator.insertActiveApplication(managedApplicant, programDefinition.toProgram());
    application.setSubmitterEmail("ti@example.com");
    application.save();

    subject
        .download(fakeRequest(), application.id, managedApplicant.id)
        .toCompletableFuture()
        .join();

    // The last param passed in to generateApplicationPdf is includeScores. We expect it to be true
    // here because the flag is on and a TI is downloading the application.
    verify(pdfExporterService)
        .generateApplicationPdf(any(ApplicationModel.class), eq(false), eq(true));
  }

  @Test
  public void download_tiSubmitter_applicantUser_doesNotIncludeScores() throws Exception {
    when(settingsManifest.getAnswerOptionScoringEnabled(any())).thenReturn(true);

    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();

    // Mock an applicant profile managed by a TI Group
    TrustedIntermediaryGroupModel tiGroup = resourceCreator.insertTrustedIntermediaryGroup();
    ApplicantModel managedApplicant = createManagedApplicantWithMockedProfile(tiGroup);

    ApplicationModel application =
        resourceCreator.insertActiveApplication(managedApplicant, programDefinition.toProgram());
    application.setSubmitterEmail("ti@example.com");
    application.save();

    subject
        .download(fakeRequest(), application.id, managedApplicant.id)
        .toCompletableFuture()
        .join();

    // The last param passed in to generateApplicationPdf is includeScores. We expect it to be false
    // here because an applicant is downloading the application.
    verify(pdfExporterService)
        .generateApplicationPdf(any(ApplicationModel.class), eq(false), eq(false));
  }

  @Test
  public void download_tiSubmittedApplication_flagOff_doesNotIncludeScores() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc").buildDefinition();
    ApplicantModel managedApplicant = createApplicant();
    createTIWithMockedProfile(managedApplicant);
    ApplicationModel application =
        resourceCreator.insertActiveApplication(managedApplicant, programDefinition.toProgram());
    application.setSubmitterEmail("ti@example.com");
    application.save();

    subject
        .download(fakeRequest(), application.id, managedApplicant.id)
        .toCompletableFuture()
        .join();

    // The last param passed in to generateApplicationPdf is includeScores. We expect it to be false
    // here because the flag is off.
    verify(pdfExporterService)
        .generateApplicationPdf(any(ApplicationModel.class), eq(false), eq(false));
  }
}
