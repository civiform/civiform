package auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.controllers.MissingOptionalException;
import com.google.common.collect.ImmutableList;
import models.AccountModel;
import models.ApplicantModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http.Request;
import repository.ResetPostgres;
import repository.TransactionManager;
import services.program.ProgramDefinition;
import support.ProgramBuilder;

public final class CiviFormProfileTest extends ResetPostgres {

  private ProfileFactory profileFactory;
  private ProfileTestFactory profileTestFactory;

  @Before
  public void setupProfileData() {
    profileFactory = instanceOf(ProfileFactory.class);
    profileTestFactory = instanceOf(ProfileTestFactory.class);
  }

  @Test
  public void checkAuthorization_admin_failsForApplicantId() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkAuthorization(1234L).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkAuthorization_applicant_passesForOwnId() throws Exception {
    CiviFormProfileData data = profileFactory.createNewApplicant();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    profile.checkAuthorization(profile.getApplicant().get().id).join();
  }

  @Test
  public void checkAuthorization_passesForOneOfSeveralIdsInAccount() {
    // We need to save these first so that the IDs are populated.
    ApplicantModel one = resourceCreator.insertApplicant();
    ApplicantModel two = resourceCreator.insertApplicant();
    ApplicantModel three = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccount();

    // Set the accounts on applicants and the applicants on the account. Saving required!
    one.setAccount(account);
    one.save();
    two.setAccount(account);
    two.save();
    three.setAccount(account);
    three.save();
    account.setApplicants(ImmutableList.of(one, two, three));
    account.save();

    CiviFormProfile profile = profileTestFactory.wrap(account);

    profile.checkAuthorization(two.id).join();
  }

  @Test
  public void checkAuthorization_fails() {
    CiviFormProfileData data = profileFactory.createNewApplicant();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkAuthorization(1234L).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkAuthorization_ti_passesForManagedClientId() {
    ApplicantModel client = resourceCreator.insertApplicant();
    AccountModel clientAccount = resourceCreator.insertAccount();
    client.setAccount(clientAccount);
    client.save();

    TrustedIntermediaryGroupModel group = resourceCreator.insertTrustedIntermediaryGroup();
    clientAccount.setManagedByGroup(group);
    clientAccount.save();

    AccountModel tiAccount = resourceCreator.insertAccount();
    tiAccount.setMemberOfGroup(group);
    tiAccount.save();

    CiviFormProfile tiProfile = profileTestFactory.wrapTi(tiAccount);

    tiProfile.checkAuthorization(client.id).join(); // should not throw
  }

  @Test
  public void checkAuthorization_ti_failsForUnmanagedClientId() {
    ApplicantModel client = resourceCreator.insertApplicant();
    AccountModel clientAccount = resourceCreator.insertAccount();
    client.setAccount(clientAccount);
    client.save();

    TrustedIntermediaryGroupModel tiGroupWithClientAccess =
        resourceCreator.insertTrustedIntermediaryGroup();
    AccountModel tiAccountWithClientAccess = resourceCreator.insertAccount();
    tiAccountWithClientAccess.setMemberOfGroup(tiGroupWithClientAccess);
    tiAccountWithClientAccess.save();
    clientAccount.setManagedByGroup(tiGroupWithClientAccess);
    clientAccount.save();

    TrustedIntermediaryGroupModel tiGroupWithoutClientAccess =
        resourceCreator.insertTrustedIntermediaryGroup();
    AccountModel tiAccountWithoutClientAccess = resourceCreator.insertAccount();
    tiAccountWithoutClientAccess.setMemberOfGroup(tiGroupWithoutClientAccess);
    tiAccountWithoutClientAccess.save();

    CiviFormProfile tiProfile = profileTestFactory.wrapTi(tiAccountWithoutClientAccess);
    assertThatThrownBy(() -> tiProfile.checkAuthorization(client.id).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorization_noPrograms_fails() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkProgramAuthorization("program1", fakeRequest()).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorization_differentPrograms_fails() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    ProgramDefinition programOne = ProgramBuilder.newActiveProgram("program1").buildDefinition();
    profile.getAccount().join().addAdministeredProgram(programOne);

    assertThatThrownBy(() -> profile.checkProgramAuthorization("program2", fakeRequest()).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorization_success() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    ProgramDefinition programOne = ProgramBuilder.newActiveProgram("program1").buildDefinition();
    profile
        .getAccount()
        .thenAccept(
            account -> {
              account.addAdministeredProgram(programOne);
              account.save();
            })
        .join();

    profile.getAccount().join().addAdministeredProgram(programOne);
    assertThat(profile.checkProgramAuthorization("program1", fakeRequest()).join()).isEqualTo(null);
  }

  @Test
  public void checkProgramAuthorization_CiviformAdmin_fail() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    assertThatThrownBy(() -> profile.checkProgramAuthorization("program1", fakeRequest()).join())
        .hasCauseInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorization_CiviformAdminAllowed_success() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    Request civiformAdminAllowedRequest =
        fakeRequestBuilder()
            .addCiviFormSetting("ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS", "true")
            .build();

    assertThat(profile.checkProgramAuthorization("program1", civiformAdminAllowedRequest).join())
        .isEqualTo(null);
  }

  @Test
  public void checkAuthorizationSync_admin_failsForApplicantId() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkAuthorizationSync(1234L))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkAuthorizationSync_applicant_passesForOwnId() {
    CiviFormProfileData data = profileFactory.createNewApplicant();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatCode(() -> profile.checkAuthorizationSync(profile.getApplicantSync().id))
        .doesNotThrowAnyException();
  }

  @Test
  public void checkAuthorizationSync_passesForOneOfSeveralIdsInAccount() {
    // We need to save these first so that the IDs are populated.
    ApplicantModel one = resourceCreator.insertApplicant();
    ApplicantModel two = resourceCreator.insertApplicant();
    ApplicantModel three = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccount();

    // Set the accounts on applicants and the applicants on the account. Saving required!
    one.setAccount(account);
    one.save();
    two.setAccount(account);
    two.save();
    three.setAccount(account);
    three.save();
    account.setApplicants(ImmutableList.of(one, two, three));
    account.save();

    CiviFormProfile profile = profileTestFactory.wrap(account);

    assertThatCode(() -> profile.checkAuthorizationSync(two.id)).doesNotThrowAnyException();
  }

  @Test
  public void checkAuthorizationSync_fails() {
    CiviFormProfileData data = profileFactory.createNewApplicant();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkAuthorizationSync(1234L))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkAuthorizationSync_ti_passesForManagedClientId() {
    ApplicantModel client = resourceCreator.insertApplicant();
    AccountModel clientAccount = resourceCreator.insertAccount();
    client.setAccount(clientAccount);
    client.save();

    TrustedIntermediaryGroupModel group = resourceCreator.insertTrustedIntermediaryGroup();
    clientAccount.setManagedByGroup(group);
    clientAccount.save();

    AccountModel tiAccount = resourceCreator.insertAccount();
    tiAccount.setMemberOfGroup(group);
    tiAccount.save();

    CiviFormProfile tiProfile = profileTestFactory.wrapTi(tiAccount);

    assertThatCode(() -> tiProfile.checkAuthorizationSync(client.id)).doesNotThrowAnyException();
  }

  @Test
  public void checkAuthorizationSync_ti_failsForUnmanagedClientId() {
    ApplicantModel client = resourceCreator.insertApplicant();
    AccountModel clientAccount = resourceCreator.insertAccount();
    client.setAccount(clientAccount);
    client.save();

    TrustedIntermediaryGroupModel tiGroupWithClientAccess =
        resourceCreator.insertTrustedIntermediaryGroup();
    AccountModel tiAccountWithClientAccess = resourceCreator.insertAccount();
    tiAccountWithClientAccess.setMemberOfGroup(tiGroupWithClientAccess);
    tiAccountWithClientAccess.save();
    clientAccount.setManagedByGroup(tiGroupWithClientAccess);
    clientAccount.save();

    TrustedIntermediaryGroupModel tiGroupWithoutClientAccess =
        resourceCreator.insertTrustedIntermediaryGroup();
    AccountModel tiAccountWithoutClientAccess = resourceCreator.insertAccount();
    tiAccountWithoutClientAccess.setMemberOfGroup(tiGroupWithoutClientAccess);
    tiAccountWithoutClientAccess.save();

    CiviFormProfile tiProfile = profileTestFactory.wrapTi(tiAccountWithoutClientAccess);
    assertThatThrownBy(() -> tiProfile.checkAuthorizationSync(client.id))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorizationSync_noPrograms_fails() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    assertThatThrownBy(() -> profile.checkProgramAuthorizationSync("program1", fakeRequest()))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorizationSync_differentPrograms_fails() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    ProgramDefinition programOne = ProgramBuilder.newActiveProgram("program1").buildDefinition();
    profile.getAccountSync().addAdministeredProgram(programOne);

    assertThatThrownBy(() -> profile.checkProgramAuthorizationSync("program2", fakeRequest()))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorizationSync_success() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    ProgramDefinition programOne = ProgramBuilder.newActiveProgram("program1").buildDefinition();
    AccountModel account = profile.getAccountSync();
    account.addAdministeredProgram(programOne);
    account.save();

    assertThatCode(() -> profile.checkProgramAuthorizationSync("program1", fakeRequest()))
        .doesNotThrowAnyException();
  }

  @Test
  public void checkProgramAuthorizationSync_CiviformAdmin_fail() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    assertThatThrownBy(() -> profile.checkProgramAuthorizationSync("program1", fakeRequest()))
        .isInstanceOf(SecurityException.class);
  }

  @Test
  public void checkProgramAuthorizationSync_CiviformAdminAllowed_success() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);
    Request civiformAdminAllowedRequest =
        fakeRequestBuilder()
            .addCiviFormSetting("ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS", "true")
            .build();

    assertThatCode(
            () -> profile.checkProgramAuthorizationSync("program1", civiformAdminAllowedRequest))
        .doesNotThrowAnyException();
  }

  @Test
  public void getAccountSync_returnsAccount() {
    AccountModel account = resourceCreator.insertAccount();

    assertThat(profileTestFactory.wrap(account).getAccountSync().id).isEqualTo(account.id);
  }

  @Test
  public void getAccountSync_missingAccount_fails() {
    AccountModel account = resourceCreator.insertAccount();
    CiviFormProfile profile = profileTestFactory.wrap(account);
    account.delete();

    assertThatThrownBy(() -> profile.getAccountSync())
        .isInstanceOf(AccountNonexistentException.class);
  }

  @Test
  public void getApplicantSync_usesApplicantIdStoredInProfile() {
    AccountModel account = resourceCreator.insertAccount();
    insertApplicantForAccount(account);
    ApplicantModel newer = insertApplicantForAccount(account);
    CiviFormProfile profile = profileTestFactory.wrap(account);
    profile.storeApplicantIdInProfile(newer.id);

    assertThat(profile.getApplicantSync().id).isEqualTo(newer.id);
  }

  @Test
  public void getApplicantSync_noStoredApplicantId_returnsOldestApplicant() {
    AccountModel account = resourceCreator.insertAccount();
    ApplicantModel older = insertApplicantForAccount(account);
    insertApplicantForAccount(account);

    assertThat(profileTestFactory.wrap(account).getApplicantSync().id).isEqualTo(older.id);
  }

  @Test
  public void getApplicantSync_noApplicants_fails() {
    CiviFormProfile profile = profileTestFactory.wrap(resourceCreator.insertAccount());

    assertThatThrownBy(() -> profile.getApplicantSync())
        .isInstanceOf(MissingOptionalException.class);
  }

  @Test
  public void setAuthorityIdSync_savesAuthorityId() {
    CiviFormProfile profile = createApplicantProfile();
    assertThat(profile.getAuthorityIdSync()).isNull();

    profile.setAuthorityIdSync("authority-id");

    assertThat(profile.getAuthorityIdSync()).isEqualTo("authority-id");
  }

  @Test
  public void setAuthorityIdSync_sameAuthorityId_succeeds() {
    CiviFormProfile profile = createApplicantProfile();
    profile.setAuthorityIdSync("authority-id");

    profile.setAuthorityIdSync("authority-id");

    assertThat(profile.getAuthorityIdSync()).isEqualTo("authority-id");
  }

  @Test
  public void setAuthorityIdSync_differentAuthorityId_fails() {
    CiviFormProfile profile = createApplicantProfile();
    profile.setAuthorityIdSync("authority-id");

    assertThatThrownBy(() -> profile.setAuthorityIdSync("other-authority-id"))
        .isInstanceOf(ProfileMergeConflictException.class);
    assertThat(profile.getAuthorityIdSync()).isEqualTo("authority-id");
  }

  @Test
  public void setEmailAddressSync_savesEmailToAccountAndProfileData() {
    CiviFormProfile profile = createApplicantProfile();

    profile.setEmailAddressSync("foo@example.com");

    assertThat(profile.getAccountSync().getEmailAddress()).isEqualTo("foo@example.com");
    assertThat(profile.getProfileData().getEmail()).isEqualTo("foo@example.com");
  }

  @Test
  public void setEmailAddressSync_sameEmail_succeeds() {
    CiviFormProfile profile = createApplicantProfile();
    profile.setEmailAddressSync("foo@example.com");

    profile.setEmailAddressSync("foo@example.com");

    assertThat(profile.getAccountSync().getEmailAddress()).isEqualTo("foo@example.com");
  }

  @Test
  public void setEmailAddressSync_differentEmail_fails() {
    CiviFormProfile profile = createApplicantProfile();
    profile.setEmailAddressSync("foo@example.com");

    assertThatThrownBy(() -> profile.setEmailAddressSync("bar@example.com"))
        .isInstanceOf(ProfileMergeConflictException.class);
    assertThat(profile.getAccountSync().getEmailAddress()).isEqualTo("foo@example.com");
    assertThat(profile.getProfileData().getEmail()).isEqualTo("foo@example.com");
  }

  @Test
  public void syncSetters_rollBackWithSurroundingTransaction() {
    CiviFormProfile profile = createApplicantProfile();
    Runnable failingWork =
        () -> {
          profile.setAuthorityIdSync("authority-id");
          profile.setEmailAddressSync("foo@example.com");
          throw new IllegalStateException("force rollback");
        };

    assertThatThrownBy(() -> new TransactionManager().execute(failingWork))
        .isInstanceOf(IllegalStateException.class);

    AccountModel account = profile.getAccountSync();
    assertThat(account.getAuthorityId()).isNull();
    assertThat(account.getEmailAddress()).isNull();
  }

  @Test
  public void getEmailAddressSync_prefersEmailInProfileData() {
    AccountModel account = resourceCreator.insertAccount();
    account.setEmailAddress("database@example.com").save();
    CiviFormProfile profile = profileTestFactory.wrap(account);
    profile.getProfileData().setEmail("session@example.com");

    assertThat(profile.getEmailAddressSync()).isEqualTo("session@example.com");
  }

  @Test
  public void getEmailAddressSync_noEmailInProfileData_usesAccount() {
    AccountModel account = resourceCreator.insertAccount();
    account.setEmailAddress("database@example.com").save();

    assertThat(profileTestFactory.wrap(account).getEmailAddressSync())
        .isEqualTo("database@example.com");
  }

  @Test
  public void getEmailAddressSync_noEmail_returnsNull() {
    assertThat(createApplicantProfile().getEmailAddressSync()).isNull();
  }

  private CiviFormProfile createApplicantProfile() {
    return profileFactory.wrapProfileData(profileFactory.createNewApplicant());
  }

  private ApplicantModel insertApplicantForAccount(AccountModel account) {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(account);
    applicant.save();
    return applicant;
  }
}
