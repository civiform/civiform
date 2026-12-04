package controllers.ti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static play.mvc.Http.Status.FORBIDDEN;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.OK;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.ProfileFactory;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableMap;
import controllers.WithMockedProfiles;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationModel;
import models.LifecycleStage;
import models.ProgramModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http;
import play.mvc.Http.Request;
import play.mvc.Result;
import repository.AccountRepository;
import services.applicant.exception.ApplicantNotFoundException;
import support.ProgramBuilder;
import support.SqlStatementCounter;
import support.SqlStatementCounter.SqlCounts;

public final class TrustedIntermediaryControllerTest extends WithMockedProfiles {
  private final SqlStatementCounter sqlStatementCounter = new SqlStatementCounter();

  private AccountRepository repo;
  private TrustedIntermediaryController tiController;
  private ProfileFactory profileFactory;
  private ProfileUtils profileUtils;

  private SqlCounts sqlStatementsSinceLastCount() {
    sqlStatementCounter.start();
    return sqlStatementCounter.collect();
  }

  @After
  public void stopCountingStatements() {
    sqlStatementCounter.stop();
  }

  @Before
  public void setup() {
    profileFactory = instanceOf(ProfileFactory.class);
    tiController = instanceOf(TrustedIntermediaryController.class);
    ApplicantModel managedApplicant = createApplicantWithMockedProfile();
    createTIWithMockedProfile(managedApplicant);
    repo = instanceOf(AccountRepository.class);
    profileFactory.createFakeTrustedIntermediary();
    profileUtils = instanceOf(ProfileUtils.class);
  }

  @Test
  public void testUpdateClientInfo_ThrowsApplicantNotFoundException()
      throws ApplicantNotFoundException {
    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "middle",
                    "lastName",
                    "ClientLast",
                    "dob",
                    "2022-07-18",
                    "emailAddress",
                    "sample3@fake.com",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"))
            .build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();
    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    assertThat(result.status()).isEqualTo(OK);
    Optional<ApplicantModel> testApplicant =
        repo.lookupApplicantByEmail("sample3@fake.com").toCompletableFuture().join();
    AccountModel account = testApplicant.get().getAccount();
    TrustedIntermediaryGroupModel tiGroup2 =
        repo.createNewTrustedIntermediaryGroup("testGroup", "Unit Testing Group");
    account.setManagedByGroup(tiGroup2);
    account.save();

    assertThat(testApplicant.get().getDateOfBirth().get().toString()).isEqualTo("2022-07-18");
    Http.RequestBuilder requestBuilder2 =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "dob",
                    "2022-07-07",
                    "emailAddress",
                    "emailControllerSam",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"));
    Http.Request request2 = requestBuilder2.build();
    assertThatThrownBy(() -> tiController.editClient(account.id, request2))
        .isInstanceOf(ApplicantNotFoundException.class)
        .hasMessage("Applicant not found for ID " + account.id);
  }

  @Test
  public void testShowEditClientForm_ReturnsNotFound() throws ApplicantNotFoundException {
    resetDatabase();
    AccountModel account = createApplicantWithMockedProfile().getAccount();
    account.setEmailAddress("test@ReturnsNotfound");
    account.save();
    Http.RequestBuilder requestBuilder =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "first",
                    "middleName",
                    "middle",
                    "lastName",
                    "last",
                    "emailAddress",
                    "sample1@fake.com",
                    "dob",
                    ""));
    Http.Request request = requestBuilder.build();
    Result result = tiController.showEditClientForm(account.id, request);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void testShowEditClientForm_returnsForbiddenForClientNotInGroup() {
    AccountModel account = setupForEditClient("notmanaged@fake.com");
    TrustedIntermediaryGroupModel otherGroup =
        repo.createNewTrustedIntermediaryGroup("otherGroup", "Unit Testing Other Group");
    account.setManagedByGroup(otherGroup);
    account.save();

    Result result = tiController.showEditClientForm(account.id, fakeRequest());

    assertThat(result.status()).isEqualTo(FORBIDDEN);
  }

  @Test
  public void testEditClient_AllFieldsUpdated() throws ApplicantNotFoundException {
    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "nameSuffix",
                    "Jr.",
                    "dob",
                    "2022-07-18",
                    "emailAddress",
                    "testUpdate@fake.com",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"))
            .build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();
    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    assertThat(result.status()).isEqualTo(OK);
    Optional<ApplicantModel> testApplicant =
        repo.lookupApplicantByEmail("testUpdate@fake.com").toCompletableFuture().join();
    AccountModel account = testApplicant.get().getAccount();
    account.setManagedByGroup(trustedIntermediaryGroup);
    account.save();
    assertThat(testApplicant.get().getDateOfBirth().get().toString()).isEqualTo("2022-07-18");
    Http.RequestBuilder requestBuilder2 =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "nameSuffix",
                    "Jr.",
                    "dob",
                    "2022-07-07",
                    "emailAddress",
                    "emailControllerSam",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"));
    Http.Request request2 = requestBuilder2.build();
    Result result2 = tiController.editClient(account.id, request2);

    assertThat(result2.status()).isEqualTo(OK);

    assertThat(repo.lookupAccountByEmail("testUpdate@fake.com")).isEmpty();
    // assert email address
    assertThat(repo.lookupAccountByEmail("emailControllerSam")).isNotEmpty();
    AccountModel accountFinal = repo.lookupAccountByEmail("emailControllerSam").get();
    // assert ti notes
    assertThat(accountFinal.getTiNote()).isEqualTo("unitTest");

    ApplicantModel applicantModel = accountFinal.representativeApplicant().get();
    // assert dob,name,phone
    assertThat(applicantModel.getDateOfBirth().get().toString()).isEqualTo("2022-07-07");
    assertThat(applicantModel.getFirstName().get()).isEqualTo("clientFirst");
    assertThat(applicantModel.getMiddleName().get()).isEqualTo("clientMiddle");
    assertThat(applicantModel.getLastName().get()).isEqualTo("clientLast");
    assertThat(applicantModel.getPhoneNumber().get()).isEqualTo("4259879090");
  }

  @Test
  public void testShowEditClientFormCall() {
    AccountModel account = setupForEditClient("test33@test.com");
    Result result = tiController.showEditClientForm(account.id, fakeRequest());
    assertThat(result.status()).isEqualTo(OK);
  }

  @Test
  public void addClient_WithMissingDob() {
    ApplicantModel managedApplicant = createApplicantWithMockedProfile();
    createTIWithMockedProfile(managedApplicant);
    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "nameSuffix",
                    "Jr.",
                    "dob",
                    "",
                    "emailAddress",
                    "sam2@fake.com",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"))
            .build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();
    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Date of birth required");
  }

  @Test
  public void addClient_WithMissingDob_rendersUswdsFieldErrors() {
    Request request = fakeRequestBuilder().bodyForm(ImmutableMap.of("dob", "")).build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();

    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    String content = contentAsString(result);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(content)
        .contains(
            "usa-form-group spacing-05 usa-form-group--error",
            "class=\"usa-error-message\"",
            "usa-input usa-input--error");
    assertThat(content).doesNotContain("ti-header-band", "text-red-600");
  }

  @Test
  public void dashboard_rendersUswdsPage() {
    Request request = fakeRequest();

    Result result =
        tiController.dashboard(
            request,
            /* nameQuery= */ Optional.empty(),
            /* dayQuery= */ Optional.empty(),
            /* monthQuery= */ Optional.empty(),
            /* yearQuery= */ Optional.empty(),
            /* page= */ Optional.of(1));
    String content = contentAsString(result);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(content)
        .contains(
            "id=\"ti-search-form\"",
            "usa-memorable-date",
            "usa-card__body grid-row grid-gap-4",
            "data-testid=\"ti-nav\"");
    assertThat(content).doesNotContain("ti-header-band", "px-20", "w-2/5", "text-blue-600");
    assertThat(content).contains("usa-header usa-header--basic", "id=\"logout-button\"");
    assertThat(content).doesNotContain("tailwind.css");
    assertUswdsModalsAreLabelled(content);
  }

  /**
   * USWDS throws while setting up a usa-modal without aria-labelledby or aria-describedby, which
   * stops it from initializing every component after the modal on the page.
   */
  private static void assertUswdsModalsAreLabelled(String content) {
    Matcher modalTags = Pattern.compile("<div[^>]*class=\"usa-modal[ \"][^>]*>").matcher(content);

    while (modalTags.find()) {
      assertThat(modalTags.group()).contains("aria-labelledby=", "aria-describedby=");
    }
  }

  @Test
  public void accountSettings_rendersUswdsPage() {
    Result result = tiController.accountSettings(fakeRequest());
    String content = contentAsString(result);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(content)
        .contains("data-testid=\"org-members-table\"", "usa-table usa-table--striped width-full");
    assertThat(content).doesNotContain("ti-header-band", "px-20", "w-5/6");
  }

  @Test
  public void addClient_WithAllInformation() {
    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "dob",
                    "2022-07-18",
                    "emailAddress",
                    "sample2@fake.com",
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"))
            .build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();
    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    assertThat(result.status()).isEqualTo(OK);
    Optional<ApplicantModel> testApplicant =
        repo.lookupApplicantByEmail("sample2@fake.com").toCompletableFuture().join();
    assertThat(testApplicant.get().getDateOfBirth().get().toString()).isEqualTo("2022-07-18");
  }

  @Test
  public void dashboard_queryCountDoesNotScaleWithClientsOrApplications() {
    Request request = fakeRequestBuilder().addCSRFToken().build();
    TrustedIntermediaryGroupModel tiGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();

    ProgramModel programOne = ProgramBuilder.newActiveProgram("Food Assistance", "desc").build();
    ProgramModel programTwo = ProgramBuilder.newActiveProgram("Housing Help", "desc").build();

    // Seed 1 client with 1 active application to establish baseline SQL count.
    ApplicantModel firstClient = createManagedClient(tiGroup, "client0@example.com", "Client0");
    ApplicationModel.create(firstClient, programOne, LifecycleStage.ACTIVE);

    // Warm one-time caches (e.g. settings).
    Result warmupResult =
        tiController.dashboard(
            request,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.of(1));
    assertThat(warmupResult.status()).isEqualTo(OK);

    sqlStatementsSinceLastCount();
    Result oneClientResult =
        tiController.dashboard(
            request,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.of(1));
    SqlCounts oneClientCounts = sqlStatementsSinceLastCount();
    assertThat(oneClientResult.status()).isEqualTo(OK);
    assertThat(oneClientCounts.writes()).isZero();

    // Add 9 more clients (10 total on page 1), each with 2 active, 1 draft, and 1 obsolete
    // application.
    for (int i = 1; i < 10; i++) {
      ApplicantModel client =
          createManagedClient(tiGroup, "client" + i + "@example.com", "Client" + i);
      ApplicationModel.create(client, programOne, LifecycleStage.ACTIVE);
      ApplicationModel.create(client, programTwo, LifecycleStage.ACTIVE);
      ApplicationModel.create(client, programOne, LifecycleStage.DRAFT);
      ApplicationModel.create(client, programTwo, LifecycleStage.OBSOLETE);
    }

    sqlStatementsSinceLastCount();
    Result tenClientsResult =
        tiController.dashboard(
            request,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.of(1));
    SqlCounts tenClientsCounts = sqlStatementsSinceLastCount();

    assertThat(tenClientsResult.status()).isEqualTo(OK);
    assertThat(contentAsString(tenClientsResult)).contains("Food Assistance, Housing Help");
    // Query count should remain constant (O(1)) regardless of client or application count.
    assertThat(tenClientsCounts).isEqualTo(oneClientCounts);
  }

  private ApplicantModel createManagedClient(
      TrustedIntermediaryGroupModel tiGroup, String email, String firstName) {
    AccountModel account = new AccountModel();
    account.setEmailAddress(email);
    account.setManagedByGroup(tiGroup);
    account.save();

    ApplicantModel applicant = new ApplicantModel();
    applicant.setAccount(account);
    applicant.setUserName(
        firstName,
        /* middleName= */ Optional.empty(),
        Optional.of("Last"),
        /* nameSuffix= */ Optional.empty());
    applicant.setDateOfBirth("1990-01-01");
    applicant.save();
    return applicant;
  }

  private AccountModel setupForEditClient(String email) {
    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "firstName",
                    "clientFirst",
                    "middleName",
                    "clientMiddle",
                    "lastName",
                    "clientLast",
                    "dob",
                    "2022-07-18",
                    "emailAddress",
                    email,
                    "tiNote",
                    "unitTest",
                    "phoneNumber",
                    "4259879090"))
            .build();
    TrustedIntermediaryGroupModel trustedIntermediaryGroup =
        repo.getTrustedIntermediaryGroup(profileUtils.currentUserProfile(request)).get();
    Result result = tiController.addClient(trustedIntermediaryGroup.id, request);
    assertThat(result.status()).isEqualTo(OK);
    Optional<ApplicantModel> testApplicant =
        repo.lookupApplicantByEmail(email).toCompletableFuture().join();
    assertThat(testApplicant.get().getDateOfBirth().get().toString()).isEqualTo("2022-07-18");
    AccountModel account = repo.lookupAccountByEmail(email).get();
    return account;
  }
}
