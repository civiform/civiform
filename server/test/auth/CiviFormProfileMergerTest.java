package auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertThrows;

import io.ebean.DB;
import io.ebean.SerializableConflictException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.pac4j.core.profile.CommonProfile;
import org.pac4j.core.profile.UserProfile;
import repository.AccountRepository;
import repository.ResetPostgres;
import repository.StoredFileRepository;
import services.Path;
import services.program.ProgramDefinition;
import support.ProgramBuilder;

@RunWith(JUnitParamsRunner.class)
public final class CiviFormProfileMergerTest extends ResetPostgres {

  private static final String EMAIL_ATTR = "user_emailid";
  private static final String EMAIL = "bar@foo.com";

  private ProfileFactory profileFactory;
  private CiviFormProfileMerger civiFormProfileMerger;
  private UserProfile userProfile;

  @Before
  public void setup() {
    var repository = instanceOf(AccountRepository.class);
    var storedFileRepository = instanceOf(StoredFileRepository.class);
    profileFactory = instanceOf(ProfileFactory.class);
    civiFormProfileMerger =
        new CiviFormProfileMerger(profileFactory, () -> repository, () -> storedFileRepository);
    userProfile = new CommonProfile();
  }

  /** Helper method to create an applicant with an associated account. */
  private ApplicantModel createApplicant() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    return applicant;
  }

  // Launch stages that should not change the behavior
  @SuppressWarnings("unused")
  private Object[] launchStagesWithExistingBehavior() {
    return new Object[] {NewGuestMergeLaunchStage.OFF, NewGuestMergeLaunchStage.DRY_RUN};
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_noExistingApplicantAndNoExistingProfile_succeeds(
      NewGuestMergeLaunchStage launchStage) {
    var merged =
        civiFormProfileMerger.mergeProfiles(
            /* optionalApplicantInDatabase= */ Optional.empty(),
            /* optionalGuestProfile= */ Optional.empty(),
            /* mergeFunction= */ (civiFormProfile) -> {
              assertThat(civiFormProfile).isEmpty();
              return userProfile;
            },
            launchStage);

    assertThat(merged).hasValue(userProfile);
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_noExistingProfile_succeeds(NewGuestMergeLaunchStage launchStage) {
    ApplicantModel applicant = createApplicant();
    Long expectedAccountId = applicant.getAccount().id;

    var merged =
        civiFormProfileMerger.mergeProfiles(
            Optional.of(applicant),
            /* optionalGuestProfile= */ Optional.empty(),
            /* mergeFunction= */ (civiFormProfile) -> {
              var profileData = civiFormProfile.orElseThrow().getProfileData();
              assertThat(profileData.getId()).isEqualTo(expectedAccountId.toString());
              return userProfile;
            },
            launchStage);

    assertThat(merged).hasValue(userProfile);
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_guestProfileWithNoApplications_succeeds(
      NewGuestMergeLaunchStage launchStage) {
    ApplicantModel applicant = createApplicant();
    Long expectedAccountId = applicant.getAccount().id;
    CiviFormProfile civiFormProfile = profileFactory.wrap(applicant);

    var merged =
        civiFormProfileMerger.mergeProfiles(
            Optional.of(applicant),
            Optional.of(civiFormProfile),
            /* mergeFunction= */ (innerCiviformProfile) -> {
              assertThat(innerCiviformProfile.orElseThrow().getProfileData().getId())
                  .isEqualTo(expectedAccountId.toString());
              return userProfile;
            },
            launchStage);

    assertThat(merged).hasValue(userProfile);
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_noExistingApplicant_succeeds(NewGuestMergeLaunchStage launchStage) {
    ApplicantModel guestApplicant = createApplicant();
    CiviFormProfileData profileData = new CiviFormProfileData();
    profileData.setId(guestApplicant.getAccount().id.toString());
    profileData.addAttribute(EMAIL_ATTR, EMAIL);
    CiviFormProfile civiFormProfile = profileFactory.wrapProfileData(profileData);

    var merged =
        civiFormProfileMerger.mergeProfiles(
            /* optionalApplicantInDatabase= */ Optional.empty(),
            Optional.of(civiFormProfile),
            /* mergeFunction= */ (innerCiviformProfile) -> {
              assertThat(
                      innerCiviformProfile.orElseThrow().getProfileData().getAttribute(EMAIL_ATTR))
                  .isEqualTo(EMAIL);
              return userProfile;
            },
            launchStage);

    assertThat(merged).hasValue(userProfile);
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_afterTwoWayMerge_succeeds(NewGuestMergeLaunchStage launchStage) {
    // Create the logged-in user's applicant
    ApplicantModel loggedInApplicant = createApplicant();

    // Create a guest applicant with an application
    ApplicantModel guestApplicant = createApplicant();

    // Create a program and application for the guest
    ProgramDefinition program = ProgramBuilder.newActiveProgram("test-program").buildDefinition();
    ApplicationModel guestApplication =
        new ApplicationModel(guestApplicant, program.toProgram(), /* lifecycleStage= */ null);
    guestApplication.save();
    guestApplicant.refresh();

    // Create profile data for the guest
    CiviFormProfileData guestProfileData = new CiviFormProfileData();
    guestProfileData.setId(guestApplicant.getAccount().id.toString());
    CiviFormProfile guestProfile = profileFactory.wrapProfileData(guestProfileData);

    // Count applications before merge
    int initialGuestApplicationCount = guestApplicant.getApplications().size();
    assertThat(initialGuestApplicationCount).isEqualTo(1);

    Long expectedAccountId = loggedInApplicant.getAccount().id;
    var merged =
        civiFormProfileMerger.mergeProfiles(
            Optional.of(loggedInApplicant),
            Optional.of(guestProfile),
            /* mergeFunction= */ (innerCiviFormProfile) -> {
              assertThat(innerCiviFormProfile.orElseThrow().getProfileData().getId())
                  .isEqualTo(expectedAccountId.toString());
              return userProfile;
            },
            launchStage);

    assertThat(merged).hasValue(userProfile);

    loggedInApplicant.refresh();
    guestApplicant.refresh();

    // Both applicants should now belong to the same account
    assertThat(loggedInApplicant.getAccount().id).isEqualTo(expectedAccountId);
    assertThat(guestApplicant.getAccount().id).isEqualTo(expectedAccountId);

    assertThat(loggedInApplicant.getApplications()).hasSize(0);
    assertThat(guestApplicant.getApplications()).hasSize(1);
  }

  @Test
  @Parameters(method = "launchStagesWithExistingBehavior")
  public void mergeProfiles_mergeFunctionThrows_applicantsNotMerged(
      NewGuestMergeLaunchStage launchStage) {
    // Create the logged-in user's applicant
    ApplicantModel loggedInApplicant = createApplicant();

    // Create a guest applicant with an application
    ApplicantModel guestApplicant = createApplicant();

    // Create a program and application for the guest
    ProgramDefinition program = ProgramBuilder.newActiveProgram("test-program").buildDefinition();
    ApplicationModel guestApplication =
        new ApplicationModel(guestApplicant, program.toProgram(), /* lifecycleStage= */ null);
    guestApplication.save();
    guestApplicant.refresh();

    // Create profile data for the guest
    CiviFormProfileData guestProfileData = new CiviFormProfileData();
    guestProfileData.setId(guestApplicant.getAccount().id.toString());
    CiviFormProfile guestProfile = profileFactory.wrapProfileData(guestProfileData);
    // Count applications before merge
    int initialGuestApplicationCount = guestApplicant.getApplications().size();
    assertThat(initialGuestApplicationCount).isEqualTo(1);

    long loggedInApplicantId = loggedInApplicant.getAccount().id;
    long guestApplicantId = guestApplicant.getAccount().id;
    assertThrows(
        RuntimeException.class,
        () ->
            civiFormProfileMerger.mergeProfiles(
                Optional.of(loggedInApplicant),
                Optional.of(guestProfile),
                /* mergeFunction= */ _ -> {
                  throw new RuntimeException();
                },
                launchStage));

    loggedInApplicant.refresh();
    guestApplicant.refresh();

    // The merge was not done due to the exception.
    // Both applicants have their original IDs.
    assertThat(loggedInApplicant.getAccount().id).isEqualTo(loggedInApplicantId);
    assertThat(guestApplicant.getAccount().id).isEqualTo(guestApplicantId);
  }

  @Test
  public void mergeProfiles_mergeFunctionThrows_newAccountNotSaved() {
    int accountCount = DB.find(AccountModel.class).findCount();
    int applicantCount = DB.find(ApplicantModel.class).findCount();

    assertThrows(
        IllegalStateException.class,
        () ->
            civiFormProfileMerger.mergeProfiles(
                /* optionalApplicantInDatabase= */ Optional.empty(),
                /* optionalGuestProfile= */ Optional.empty(),
                /* mergeFunction= */ _ -> {
                  profileFactory.createNewApplicant();
                  throw new IllegalStateException();
                },
                NewGuestMergeLaunchStage.OFF));

    assertThat(DB.find(AccountModel.class).findCount()).isEqualTo(accountCount);
    assertThat(DB.find(ApplicantModel.class).findCount()).isEqualTo(applicantCount);
  }

  @Test
  public void mergeProfiles_concurrentTransactionConflict_retriesWholeMerge() {
    // The guest is older, so its answers are merged into the logged-in applicant.
    ApplicantModel guestApplicant = createApplicant();
    guestApplicant.getApplicantData().putString(Path.create("applicant.color"), "blue");
    guestApplicant.save();
    ApplicantModel loggedInApplicant = createApplicant();
    Long expectedAccountId = loggedInApplicant.getAccount().id;
    resourceCreator.insertActiveApplication(
        guestApplicant, resourceCreator.insertActiveProgram("test-program"));
    CiviFormProfileData guestProfileData = new CiviFormProfileData();
    guestProfileData.setId(guestApplicant.getAccount().id.toString());
    AtomicInteger attempts = new AtomicInteger();

    var merged =
        civiFormProfileMerger.mergeProfiles(
            Optional.of(loggedInApplicant),
            Optional.of(profileFactory.wrapProfileData(guestProfileData)),
            /* mergeFunction= */ _ -> {
              if (attempts.incrementAndGet() == 1) {
                throw new SerializableConflictException("Simulated conflict", new Exception());
              }
              return userProfile;
            },
            NewGuestMergeLaunchStage.OFF);

    assertThat(merged).hasValue(userProfile);
    assertThat(attempts.get()).isEqualTo(2);
    ApplicantModel savedGuest = DB.find(ApplicantModel.class, guestApplicant.id);
    ApplicantModel savedLoggedIn = DB.find(ApplicantModel.class, loggedInApplicant.id);
    assertThat(savedGuest.getAccount().id).isEqualTo(expectedAccountId);
    assertThat(savedLoggedIn.getAccount().id).isEqualTo(expectedAccountId);
    assertThat(savedLoggedIn.getApplicantData().readString(Path.create("applicant.color")))
        .hasValue("blue");
  }
}
