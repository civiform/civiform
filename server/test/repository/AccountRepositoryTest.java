package repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import io.ebean.DB;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import models.AccountModel;
import models.ApplicantModel;
import models.LifecycleStage;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import services.CiviFormError;
import services.program.ProgramDefinition;
import services.settings.SettingsManifest;
import services.ti.EmailAddressExistsException;
import support.ProgramBuilder;

public final class AccountRepositoryTest extends ResetPostgres {
  public static final String EMAIL = "email@email.com";
  public static final String EMAIL_WITH_CAPS = "Email@email.com";
  public static final String PROGRAM_NAME = "program";
  public static final String AUTHORITY_ID = "I'm an authority ID";

  // Clock that is within the default session duration (less than 10 hours)
  @SuppressWarnings("TimeInStaticInitializer")
  public static final Clock VALID_SESSION_CLOCK =
      Clock.fixed(Instant.now().minusSeconds(10), ZoneId.systemDefault());

  // Clock is outside of the default session duration (greater than 10 hours)
  @SuppressWarnings("TimeInStaticInitializer")
  public static final Clock INVALID_SESSION_CLOCK =
      Clock.fixed(Instant.now().minus(11, ChronoUnit.HOURS), ZoneId.systemDefault());

  private AccountRepository repo;
  private SettingsManifest mockSettingsManifest;

  @Before
  public void setupApplicantRepository() {
    mockSettingsManifest = mock(SettingsManifest.class);
    repo =
        new AccountRepository(
            instanceOf(DatabaseExecutionContext.class),
            instanceOf(Clock.class),
            mockSettingsManifest);
  }

  @Test
  public void listApplicants_empty() {
    Set<ApplicantModel> allApplicants = repo.listApplicants().toCompletableFuture().join();

    assertThat(allApplicants).isEmpty();
  }

  @Test
  public void updateClientEmail_ThrowsEmailExistsException() {
    ApplicantModel applicantModel = setupApplicantForUpdateTest();
    setupAccountForUpdateTest();
    AccountModel account = new AccountModel();
    account.setEmailAddress("test1@test.com");
    account.save();
    assertThatThrownBy(
            () ->
                repo.updateTiClient(
                    account,
                    applicantModel,
                    "first",
                    /* middleName= */ "",
                    /* lastName= */ "",
                    /* nameSuffix= */ "",
                    /* phoneNumber= */ "",
                    /* tiNote= */ "",
                    "test@test.com",
                    "2020-10-10"))
        .isInstanceOf(EmailAddressExistsException.class);
  }

  @Test
  public void updateClientNameTest_AllNonEmpty() {
    ApplicantModel applicantUpdateTest = setupApplicantForUpdateTest();
    AccountModel account = setupAccountForUpdateTest();
    repo.updateTiClient(
        account,
        applicantUpdateTest,
        "Dow",
        "James",
        "John",
        "Jr.",
        /* phoneNumber= */ "",
        /* tiNote= */ "",
        /* email= */ "",
        "2020-10-10");
    assertThat(applicantUpdateTest.getFirstName().get()).isEqualTo("Dow");
    assertThat(applicantUpdateTest.getMiddleName().get()).isEqualTo("James");
    assertThat(applicantUpdateTest.getLastName().get()).isEqualTo("John");
    assertThat(applicantUpdateTest.getSuffix().get()).isEqualTo("Jr.");
  }

  @Test
  public void updateClientNameTest_EmptyMiddleLastNameAndSuffix() {
    ApplicantModel applicantUpdateTest = setupApplicantForUpdateTest();
    AccountModel account = setupAccountForUpdateTest();
    repo.updateTiClient(
        account,
        applicantUpdateTest,
        "John",
        /* middleName= */ "",
        /* lastName= */ "",
        /* nameSuffix= */ "",
        /* phoneNumber= */ "",
        /* tiNote= */ "",
        /* email= */ "",
        "2020-10-10");
    assertThat(applicantUpdateTest.getFirstName().get()).isEqualTo("John");
    assertThat(applicantUpdateTest.getMiddleName()).isEmpty();
    assertThat(applicantUpdateTest.getLastName()).isEmpty();
    assertThat(applicantUpdateTest.getSuffix()).isEmpty();
  }

  @Test
  public void updateDobTest() {
    ApplicantModel applicantUpdateTest = setupApplicantForUpdateTest();
    AccountModel account = setupAccountForUpdateTest();
    repo.updateTiClient(
        account,
        applicantUpdateTest,
        "Dow",
        "James",
        "John",
        "Jr.",
        /* phoneNumber= */ "",
        /* tiNote= */ "",
        /* email= */ "",
        "2023-12-12");
    assertThat(applicantUpdateTest.getDateOfBirth().get()).isEqualTo("2023-12-12");
  }

  @Test
  public void updatePhoneNumberTest() {
    ApplicantModel applicantUpdateTest = setupApplicantForUpdateTest();
    AccountModel account = setupAccountForUpdateTest();
    repo.updateTiClient(
        account,
        applicantUpdateTest,
        "Dow",
        "James",
        "John",
        "Jr.",
        "4259746144",
        /* tiNote= */ "",
        /* email= */ "",
        "2023-12-12");
    assertThat(applicantUpdateTest.getPhoneNumber().get()).isEqualTo("4259746144");
  }

  @Test
  public void updateTiNoteTest() {
    ApplicantModel applicantUpdateTest = setupApplicantForUpdateTest();
    AccountModel account = setupAccountForUpdateTest();
    repo.updateTiClient(
        account,
        applicantUpdateTest,
        "Dow",
        "James",
        "John",
        "Jr.",
        "",
        "this is notes",
        "",
        "2023-12-12");
    assertThat(account.getTiNote()).isEqualTo("this is notes");
  }

  @Test
  public void listApplicants() {
    ApplicantModel one = saveApplicant("one");
    ApplicantModel two = saveApplicant("two");

    Set<ApplicantModel> allApplicants = repo.listApplicants().toCompletableFuture().join();

    assertThat(allApplicants).containsExactly(one, two);
  }

  @Test
  public void lookupApplicant_returnsEmptyOptionalWhenApplicantNotFound() {
    Optional<ApplicantModel> found = repo.lookupApplicant(1L).toCompletableFuture().join();

    assertThat(found).isEmpty();
  }

  @Test
  public void lookupApplicant_findsCorrectApplicant() {
    saveApplicant("Alice");
    ApplicantModel two = saveApplicant("Bob");

    Optional<ApplicantModel> found = repo.lookupApplicant(two.id).toCompletableFuture().join();

    assertThat(found).hasValue(two);
  }

  @Test
  public void lookupByAuthorityId() {

    new AccountModel().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();

    assertThat(repo.lookupAccountByAuthorityId(AUTHORITY_ID).get().getEmailAddress())
        .isEqualTo(EMAIL);
  }

  @Test
  public void lookupByEmailAddress() {
    new AccountModel().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();

    assertThat(repo.lookupAccountByEmail(EMAIL).get().getAuthorityId()).isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void lookupByEmailAddressCaseInsensitive_sameCasing() {
    new AccountModel().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();

    assertThat(repo.lookupAccountByEmailCaseInsensitive(EMAIL).get(0).getAuthorityId())
        .isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void lookupByEmailAddressCaseInsensitive_differentCasing() {
    new AccountModel().setEmailAddress(EMAIL_WITH_CAPS).setAuthorityId(AUTHORITY_ID).save();

    assertThat(repo.lookupAccountByEmailCaseInsensitive(EMAIL).get(0).getAuthorityId())
        .isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void lookupByEmailAddressAsync() {
    new AccountModel().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();

    assertThat(
            repo.lookupAccountByEmailAsync(EMAIL)
                .toCompletableFuture()
                .join()
                .get()
                .getAuthorityId())
        .isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void insertApplicant() {
    ApplicantModel applicant = new ApplicantModel();
    applicant.setDateOfBirth("2021-01-01");

    repo.insertApplicant(applicant).toCompletableFuture().join();

    long id = applicant.id;
    ApplicantModel a = repo.lookupApplicant(id).toCompletableFuture().join().get();
    assertThat(a.id).isEqualTo(id);
    assertThat(a.getDateOfBirth().get().toString()).isEqualTo("2021-01-01");
  }

  @Test
  public void updateApplicant() {
    ApplicantModel applicant = new ApplicantModel();
    repo.insertApplicant(applicant).toCompletableFuture().join();
    applicant.setDateOfBirth("2021-01-01");

    repo.updateApplicant(applicant).toCompletableFuture().join();

    long id = applicant.id;
    ApplicantModel a = repo.lookupApplicant(id).toCompletableFuture().join().get();
    assertThat(a.id).isEqualTo(id);
    assertThat(a.getDateOfBirth().get().toString()).isEqualTo("2021-01-01");
  }

  @Test
  public void updateApplicantSync() {
    ApplicantModel applicant = new ApplicantModel();
    applicant.save();
    applicant.setDateOfBirth("2021-01-01");

    repo.updateApplicantSync(applicant);

    ApplicantModel found = repo.lookupApplicantSync(applicant.id).get();
    assertThat(found.id).isEqualTo(applicant.id);
    assertThat(found.getDateOfBirth().get().toString()).isEqualTo("2021-01-01");
  }

  @Test
  public void lookupApplicantByAuthorityId_returnsEmptyOptionalWhenAccountNotFound() {
    assertThat(repo.lookupApplicantByAuthorityId(AUTHORITY_ID)).isEmpty();
  }

  @Test
  public void lookupApplicantByAuthorityId_findsCorrectApplicant() {
    saveApplicant("Alice");
    ApplicantModel two = saveApplicant("Bob");
    two.getAccount().setAuthorityId(AUTHORITY_ID).save();

    assertThat(repo.lookupApplicantByAuthorityId(AUTHORITY_ID)).hasValue(two);
  }

  @Test
  public void lookupApplicantByAuthorityId_createsApplicantWhenAccountHasNone() {
    AccountModel account = new AccountModel().setAuthorityId(AUTHORITY_ID);
    account.save();

    ApplicantModel created = repo.lookupApplicantByAuthorityId(AUTHORITY_ID).get();

    assertThat(created.getAccount().id).isEqualTo(account.id);
    assertThat(repo.lookupApplicantSync(created.id)).hasValue(created);
  }

  @Test
  public void lookupApplicantByEmail_returnsEmptyOptionalWhenAccountNotFound() {
    assertThat(repo.lookupApplicantByEmail(EMAIL)).isEmpty();
  }

  @Test
  public void lookupApplicantByEmail_findsCorrectApplicant() {
    saveApplicant("Alice");
    ApplicantModel two = saveApplicant("Bob");

    assertThat(repo.lookupApplicantByEmail("Bob@email.com")).hasValue(two);
  }

  @Test
  public void lookupApplicantByEmail_createsApplicantWhenAccountHasNone() {
    AccountModel account = new AccountModel().setEmailAddress(EMAIL);
    account.save();

    ApplicantModel created = repo.lookupApplicantByEmail(EMAIL).get();

    assertThat(created.getAccount().id).isEqualTo(account.id);
    assertThat(repo.lookupApplicantSync(created.id)).hasValue(created);
  }

  @Test
  public void lookupApplicantSync_returnsEmptyOptionalWhenApplicantNotFound() {
    Optional<ApplicantModel> found = repo.lookupApplicantSync(1L);

    assertThat(found).isEmpty();
  }

  @Test
  public void lookupApplicantSync_findsCorrectApplicant() {
    saveApplicant("Alice");
    ApplicantModel two = saveApplicantWithDob("Bob", "2022-07-07");

    Optional<ApplicantModel> found = repo.lookupApplicantSync(two.id);

    assertThat(found).hasValue(two);
    assertThat(found.get().getDateOfBirth().get().toString()).isEqualTo("2022-07-07");
  }

  @Test
  public void addAdministeredProgram_existingAccount_succeeds() {
    AccountModel account = new AccountModel();
    account.setEmailAddress(EMAIL);
    account.save();

    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    Optional<CiviFormError> result = repo.addAdministeredProgram(EMAIL, program);

    assertThat(repo.lookupAccountByEmail(EMAIL).get().getAdministeredProgramNames())
        .containsOnly(PROGRAM_NAME);
    assertThat(result).isEqualTo(Optional.empty());
  }

  @Test
  public void addAdministeredProgram_existingAccountWithDifferentCasing_succeeds() {
    AccountModel account = new AccountModel();
    account.setEmailAddress(EMAIL_WITH_CAPS);
    account.save();

    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    Optional<CiviFormError> result = repo.addAdministeredProgram(EMAIL, program);

    assertThat(repo.lookupAccountByEmail(EMAIL_WITH_CAPS).get().getAdministeredProgramNames())
        .containsOnly(PROGRAM_NAME);
    assertThat(result).isEqualTo(Optional.empty());
  }

  @Test
  public void addAdministeredProgram_twoExistingAccountsWithDifferentCasing_returnsError() {
    String otherEmailCasing = "email@Email.com";

    AccountModel account = new AccountModel();
    account.setEmailAddress(EMAIL);
    account.save();

    AccountModel accountWithCaps = new AccountModel();
    accountWithCaps.setEmailAddress(EMAIL_WITH_CAPS);
    accountWithCaps.save();

    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    Optional<CiviFormError> result = repo.addAdministeredProgram(otherEmailCasing, program);

    assertThat(result)
        .isEqualTo(
            Optional.of(
                CiviFormError.of(
                    String.format(
                        "Cannot add %s as a Program Admin because they haven't previously logged"
                            + " into CiviForm. Have the user log in, then add them as a Program"
                            + " Admin. After they've been added, they will need refresh their"
                            + " browser see the programs they've been assigned to.",
                        otherEmailCasing))));
  }

  @Test
  public void addAdministeredProgram_missingAccount_returnsError() {
    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    Optional<CiviFormError> result = repo.addAdministeredProgram(EMAIL, program);

    assertThat(repo.lookupAccountByEmail(EMAIL)).isEqualTo(Optional.empty());
    assertThat(result)
        .isEqualTo(
            Optional.of(
                CiviFormError.of(
                    String.format(
                        "Cannot add %s as a Program Admin because they haven't previously logged"
                            + " into CiviForm. Have the user log in, then add them as a Program"
                            + " Admin. After they've been added, they will need refresh their"
                            + " browser see the programs they've been assigned to.",
                        EMAIL))));
  }

  @Test
  public void addAdministeredProgram_blankEmail_doesNotCreateAccount() {
    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();
    String blankEmail = "    ";

    repo.addAdministeredProgram(blankEmail, program);

    assertThat(repo.lookupAccountByEmail(blankEmail)).isEmpty();
  }

  @Test
  public void removeAdministeredProgram_succeeds() {
    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    AccountModel account = new AccountModel();
    account.setEmailAddress(EMAIL);
    account.addAdministeredProgram(program);
    account.save();
    assertThat(account.getAdministeredProgramNames()).contains(PROGRAM_NAME);

    repo.removeAdministeredProgram(EMAIL, program);

    assertThat(repo.lookupAccountByEmail(EMAIL).get().getAdministeredProgramNames())
        .doesNotContain(PROGRAM_NAME);
  }

  @Test
  public void removeAdministeredProgram_accountNotAdminForProgram_doesNothing() {
    ProgramDefinition program = ProgramBuilder.newDraftProgram(PROGRAM_NAME).buildDefinition();

    AccountModel account = new AccountModel();
    account.setEmailAddress(EMAIL);
    account.save();
    assertThat(account.getAdministeredProgramNames()).doesNotContain(PROGRAM_NAME);

    repo.removeAdministeredProgram(EMAIL, program);

    assertThat(repo.lookupAccountByEmail(EMAIL).get().getAdministeredProgramNames())
        .doesNotContain(PROGRAM_NAME);
  }

  @Test
  public void deleteUnusedGuestAccounts() {
    var testProgram = resourceCreator.insertActiveProgram("test-program");
    LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
    Instant timeInPast = now.minus(10, ChronoUnit.DAYS).toInstant(ZoneOffset.UTC);

    ApplicantModel newUnusedGuest = resourceCreator.insertApplicantWithAccount();
    ApplicantModel oldUnusedGuest = resourceCreator.insertApplicantWithAccount();
    ApplicantModel oldUsedGuest = resourceCreator.insertApplicantWithAccount();
    resourceCreator.insertApplication(oldUsedGuest, testProgram, LifecycleStage.DRAFT);
    ApplicantModel oldUnusedAuthenticated =
        resourceCreator.insertApplicantWithAccount(Optional.of("registered-user@example.com"));

    oldUnusedGuest.setWhenCreated(timeInPast).save();
    oldUsedGuest.setWhenCreated(timeInPast).save();
    oldUnusedAuthenticated.setWhenCreated(timeInPast).save();

    var numberDeleted = repo.deleteUnusedGuestAccounts(5);
    var remainingApplicants = repo.listApplicants().toCompletableFuture().join();
    var remainingAccounts = repo.listAccounts();

    assertThat(remainingApplicants).contains(newUnusedGuest);
    assertThat(remainingAccounts).contains(newUnusedGuest.getAccount());

    assertThat(remainingApplicants).contains(oldUsedGuest);
    assertThat(remainingAccounts).contains(oldUsedGuest.getAccount());

    assertThat(remainingApplicants).contains(oldUnusedAuthenticated);
    assertThat(remainingAccounts).contains(oldUnusedAuthenticated.getAccount());

    assertThat(remainingApplicants).doesNotContain(oldUnusedGuest);
    assertThat(remainingAccounts).doesNotContain(oldUnusedGuest.getAccount());

    assertThat(numberDeleted).isEqualTo(1);
    assertThat(remainingApplicants).hasSize(3);
  }

  @Test
  public void deleteUnusedGuestAccounts_multipleApplicants_onlyOneUnused_onlyDeletesUnusedOne() {
    // When an account has two applicants and only one qualifies for cleanup,
    // the unused applicant should be deleted but the account should be kept
    // because the other applicant still references it.
    var testProgram = resourceCreator.insertActiveProgram("test-program");
    LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
    Instant timeInPast = now.minus(10, ChronoUnit.DAYS).toInstant(ZoneOffset.UTC);

    // Create a guest account with two applicants
    AccountModel sharedAccount = resourceCreator.insertAccount();
    sharedAccount.save();

    ApplicantModel unusedApplicant = resourceCreator.insertApplicant();
    unusedApplicant.setAccount(sharedAccount);
    unusedApplicant.setWhenCreated(timeInPast);
    unusedApplicant.save();

    ApplicantModel usedApplicant = resourceCreator.insertApplicant();
    usedApplicant.setAccount(sharedAccount);
    usedApplicant.setWhenCreated(timeInPast);
    usedApplicant.save();

    sharedAccount.setApplicants(ImmutableList.of(unusedApplicant, usedApplicant));
    sharedAccount.save();

    // Give the used applicant an application so it won't be cleaned up
    resourceCreator.insertApplication(usedApplicant, testProgram, LifecycleStage.DRAFT);

    var numberDeleted = repo.deleteUnusedGuestAccounts(/* minAgeInDays= */ 5);
    var remainingApplicants = repo.listApplicants().toCompletableFuture().join();
    var remainingAccounts = repo.listAccounts();

    // The unused applicant should be deleted
    assertThat(remainingApplicants).doesNotContain(unusedApplicant);
    // The used applicant should remain
    assertThat(remainingApplicants).contains(usedApplicant);
    // The account should NOT be deleted because the used applicant still references it
    assertThat(remainingAccounts).contains(sharedAccount);
    // No accounts deleted (only applicants were cleaned up)
    assertThat(numberDeleted).isEqualTo(0);
  }

  @Test
  public void deleteUnusedGuestAccounts_multipleApplicants_allUnused_allDeleted() {
    // When an account has two applicants and both qualify for cleanup,
    // both applicants and the account should be deleted.
    LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
    Instant timeInPast = now.minus(10, ChronoUnit.DAYS).toInstant(ZoneOffset.UTC);

    // Create a guest account with two applicants, both unused
    AccountModel sharedAccount = resourceCreator.insertAccount();
    sharedAccount.save();

    ApplicantModel unusedApplicant1 = resourceCreator.insertApplicant();
    unusedApplicant1.setAccount(sharedAccount);
    unusedApplicant1.setWhenCreated(timeInPast);
    unusedApplicant1.save();

    ApplicantModel unusedApplicant2 = resourceCreator.insertApplicant();
    unusedApplicant2.setAccount(sharedAccount);
    unusedApplicant2.setWhenCreated(timeInPast);
    unusedApplicant2.save();

    sharedAccount.setApplicants(ImmutableList.of(unusedApplicant1, unusedApplicant2));
    sharedAccount.save();

    var numberDeleted = repo.deleteUnusedGuestAccounts(/* minAgeInDays= */ 5);
    var remainingApplicants = repo.listApplicants().toCompletableFuture().join();
    var remainingAccounts = repo.listAccounts();

    // Both applicants should be deleted
    assertThat(remainingApplicants).doesNotContain(unusedApplicant1);
    assertThat(remainingApplicants).doesNotContain(unusedApplicant2);
    // The account should also be deleted since all applicants are gone
    assertThat(remainingAccounts).doesNotContain(sharedAccount);
    assertThat(numberDeleted).isEqualTo(1);
  }

  @Test
  public void addIdTokenAndPrune() {
    AccountModel account = new AccountModel();
    String fakeEmail = "fake email";
    account.setEmailAddress(fakeEmail);
    account.addActiveSession("sessionId1", VALID_SESSION_CLOCK);
    account.storeIdTokenInActiveSession("sessionId1", "idToken1");
    account.addActiveSession("sessionId2", VALID_SESSION_CLOCK);
    account.storeIdTokenInActiveSession("sessionId2", "idToken2");
    account.save();
    long accountId = account.id;

    // Create a JWT that just expired.
    LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
    Instant timeInPast = now.minus(1, ChronoUnit.SECONDS).toInstant(ZoneOffset.UTC);
    JWT expiredJwt = getJwtWithExpirationTime(timeInPast);

    repo.addIdTokenAndPrune(account, "sessionId1", expiredJwt.serialize());

    // Create a JWT that won't expire for an hour.
    Instant timeInFuture = now.plus(1, ChronoUnit.HOURS).toInstant(ZoneOffset.UTC);
    JWT validJwt = getJwtWithExpirationTime(timeInFuture);

    repo.addIdTokenAndPrune(account, "sessionId2", validJwt.serialize());

    Optional<AccountModel> retrievedAccount = repo.lookupAccount(accountId);
    assertThat(retrievedAccount).isNotEmpty();
    // Expired token
    assertThat(retrievedAccount.get().getIdTokens().getIdToken("sessionId1")).isEmpty();
    // Valid token
    assertThat(retrievedAccount.get().getIdTokens().getIdToken("sessionId2"))
        .hasValue(validJwt.serialize());
  }

  @Test
  public void addIdTokenAndPrune_logsWithoutActiveSession() {
    Logger logger = (Logger) LoggerFactory.getLogger(AccountRepository.class);
    ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
    listAppender.start();
    logger.addAppender(listAppender);

    AccountModel account = new AccountModel();
    String fakeEmail = "fake email";
    account.setEmailAddress(fakeEmail);
    account.addActiveSession("sessionId", INVALID_SESSION_CLOCK);
    account.storeIdTokenInActiveSession("sessionId", "idToken");
    account.save();

    LocalDateTime now = LocalDateTime.now(Clock.systemUTC());

    // Create a JWT that won't expire for an hour.
    Instant timeInFuture = now.plus(1, ChronoUnit.HOURS).toInstant(ZoneOffset.UTC);
    JWT validJwt = getJwtWithExpirationTime(timeInFuture);

    repo.addIdTokenAndPrune(account, "sessionId", validJwt.serialize());

    ImmutableList<ILoggingEvent> logsList = ImmutableList.copyOf(listAppender.list);
    assertThat(logsList.get(0).getFormattedMessage())
        .isEqualTo(
            "Session ID not found in account when adding ID token. Adding new session for account"
                + " with ID: "
                + account.id);
  }

  @Test
  public void deleteUnusedGuestAccounts_oldSignedInTiWithoutAuthorityId_isNotDeleted() {
    TrustedIntermediaryGroupModel group = repo.createNewTrustedIntermediaryGroup("group", "desc");
    repo.addTrustedIntermediaryToGroup(group.id, "ti@example.com");
    AccountModel tiAccount = repo.lookupAccountByEmail("ti@example.com").orElseThrow();
    // A TI who has signed in has an applicant.
    ApplicantModel tiApplicant = new ApplicantModel().setAccount(tiAccount);
    tiApplicant.save();
    tiApplicant.setWhenCreated(daysAgo(10)).save();

    repo.deleteUnusedGuestAccounts(/* minAgeInDays= */ 5);

    assertThat(repo.listAccounts()).contains(tiAccount);
    assertThat(repo.lookupAccount(tiAccount.id).orElseThrow().getMemberOfGroup()).isPresent();
  }

  @Test
  public void deleteUnusedGuestAccounts_oldTiClientWithoutApplications_isNotDeleted() {
    TrustedIntermediaryGroupModel group = repo.createNewTrustedIntermediaryGroup("group", "desc");
    AccountModel clientAccount = new AccountModel();
    clientAccount.setEmailAddress("client@example.com");
    clientAccount.setManagedByGroup(group).save();
    ApplicantModel client = new ApplicantModel().setAccount(clientAccount);
    client.save();
    client.setWhenCreated(daysAgo(10)).save();

    repo.deleteUnusedGuestAccounts(/* minAgeInDays= */ 5);

    assertThat(repo.listAccounts()).contains(clientAccount);
    assertThat(repo.listApplicants().toCompletableFuture().join()).contains(client);
  }

  private static Instant daysAgo(int days) {
    return LocalDateTime.now(Clock.systemUTC())
        .minus(days, ChronoUnit.DAYS)
        .toInstant(ZoneOffset.UTC);
  }

  @Test
  public void listTrustedIntermediaryGroups_test() {
    String dummyDesc = "something";
    repo.createNewTrustedIntermediaryGroup("bbc", dummyDesc);
    repo.createNewTrustedIntermediaryGroup("abc", dummyDesc);
    repo.createNewTrustedIntermediaryGroup("zbc", dummyDesc);
    repo.createNewTrustedIntermediaryGroup("cbc", dummyDesc);

    List<TrustedIntermediaryGroupModel> tiGroups = repo.listTrustedIntermediaryGroups();

    assertThat(tiGroups).hasSize(4);
    assertThat(tiGroups.get(0).getName()).isEqualTo("abc");
    assertThat(tiGroups.get(1).getName()).isEqualTo("bbc");
    assertThat(tiGroups.get(2).getName()).isEqualTo("cbc");
    assertThat(tiGroups.get(3).getName()).isEqualTo("zbc");
  }

  private JWT getJwtWithExpirationTime(Instant expirationTime) {
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder().expirationTime(Date.from(expirationTime)).build();
    return new PlainJWT(claims);
  }

  private ApplicantModel saveApplicantWithDob(String name, String dob) {
    ApplicantModel applicant = new ApplicantModel();
    AccountModel account = new AccountModel().setEmailAddress(String.format("%s@email.com", name));
    account.save();
    applicant.setAccount(account);
    applicant.setUserName(
        name,
        /* middleName= */ Optional.empty(),
        /* lastName= */ Optional.empty(),
        /* nameSuffix= */ Optional.empty());
    applicant.setDateOfBirth(dob);
    applicant.save();
    return applicant;
  }

  private ApplicantModel saveApplicant(String name) {
    ApplicantModel applicant = new ApplicantModel();
    AccountModel account = new AccountModel().setEmailAddress(String.format("%s@email.com", name));
    account.save();
    applicant.setAccount(account);
    applicant.setUserName(
        name,
        /* middleName= */ Optional.empty(),
        /* lastName= */ Optional.empty(),
        /* nameSuffix= */ Optional.empty());
    applicant.save();
    return applicant;
  }

  private ApplicantModel setupApplicantForUpdateTest() {
    ApplicantModel applicantUpdateTest = new ApplicantModel();
    applicantUpdateTest.setUserName(
        "Jane",
        /* middleName= */ Optional.empty(),
        Optional.of("Doe"),
        /* nameSuffix= */ Optional.empty());
    applicantUpdateTest.setDateOfBirth("2022-10-10");
    applicantUpdateTest.save();
    return applicantUpdateTest;
  }

  private AccountModel setupAccountForUpdateTest() {
    AccountModel accountUpdateTest = new AccountModel();
    accountUpdateTest.setEmailAddress("test@test.com");
    accountUpdateTest.save();
    return accountUpdateTest;
  }

  @Test
  public void getOrCreateApplicant_readsApplicantsCommittedAfterAccountWasLoaded() {
    AccountModel account = new AccountModel().setAuthorityId(AUTHORITY_ID);
    account.insert();

    // Load the account's applicants while it has none, as a rolled back attempt would have.
    AccountModel staleAccount = repo.lookupAccount(account.id).orElseThrow();
    assertThat(staleAccount.getApplicants()).isEmpty();

    ApplicantModel existingApplicant = new ApplicantModel().setAccount(account);
    existingApplicant.save();

    ApplicantModel applicant = repo.getOrCreateApplicant(staleAccount);

    assertThat(applicant.id).isEqualTo(existingApplicant.id);
    assertThat(DB.find(ApplicantModel.class).where().eq("account.id", account.id).findCount())
        .isEqualTo(1);
  }
}
