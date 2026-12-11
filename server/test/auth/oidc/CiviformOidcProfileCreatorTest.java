package auth.oidc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import auth.CiviFormProfile;
import auth.CiviFormProfileData;
import auth.ProfileFactory;
import auth.ProfileMergeConflictException;
import auth.oidc.applicant.IdcsApplicantProfileCreator;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import io.ebean.DB;
import java.util.Locale;
import java.util.Optional;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.AccountModel;
import models.ApplicantModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.pac4j.core.profile.BasicUserProfile;
import org.pac4j.core.profile.UserProfile;
import org.pac4j.oidc.client.OidcClient;
import org.pac4j.oidc.config.OidcConfiguration;
import org.pac4j.oidc.profile.OidcProfile;
import repository.AccountRepository;
import repository.ResetPostgres;
import repository.StoredFileRepository;
import services.Path;
import support.CfTestHelpers;

@RunWith(JUnitParamsRunner.class)
public final class CiviformOidcProfileCreatorTest extends ResetPostgres {
  private static final String EMAIL = "foo@bar.com";
  private static final String NAME = "Philip J. Fry";
  private static final String ISSUER = "issuer";
  private static final String SUBJECT = "subject";
  private static final String AUTHORITY_ID = "iss: issuer sub: subject";
  private static final String ID_TOKEN_STRING = "id token string";
  private static final String PHONE_NUMBER = "2535554321";
  private static final String PHONE_NUMBER_ATTRIBUTE_NAME = "phone_number";

  private OidcProfile oidcProfile;
  private ProfileFactory profileFactory;
  private AccountRepository accountRepository;
  private TrustedIntermediaryGroupModel tiGroup;

  @Before
  public void setup() {
    accountRepository = instanceOf(AccountRepository.class);
    profileFactory = instanceOf(ProfileFactory.class);

    oidcProfile = new OidcProfile();
    oidcProfile.addAttribute("user_emailid", EMAIL);
    oidcProfile.addAttribute("user_displayname", NAME);
    oidcProfile.addAttribute("user_locale", "fr");
    oidcProfile.addAttribute("iss", ISSUER);
    oidcProfile.setId(SUBJECT);
    oidcProfile.setIdTokenString(ID_TOKEN_STRING);

    tiGroup = new TrustedIntermediaryGroupModel("TI Group", "test");
    tiGroup.save();
  }

  private CiviformOidcProfileCreator getOidcProfileCreator(
      boolean enhancedLogoutEnabled, boolean includePhoneScope) {
    return getOidcProfileCreator(
        enhancedLogoutEnabled, includePhoneScope, /* allowMissingEmailVerified= */ false);
  }

  private CiviformOidcProfileCreator getOidcProfileCreator(
      boolean enhancedLogoutEnabled, boolean includePhoneScope, boolean allowMissingEmailVerified) {
    ImmutableMap.Builder<String, Object> configMapBuilder =
        ImmutableMap.<String, Object>builder()
            .put("applicant_oidc_enhanced_logout_enabled", String.valueOf(enhancedLogoutEnabled))
            .put(
                "applicant_oidc_allow_missing_email_verified",
                String.valueOf(allowMissingEmailVerified));

    Optional<String> phoneNumberAttribute = Optional.empty();

    if (includePhoneScope) {
      configMapBuilder
          .put("applicant_generic_oidc.additional_scopes", "phone")
          .put("idcs.phone_number_attribute", PHONE_NUMBER_ATTRIBUTE_NAME);

      phoneNumberAttribute = Optional.of(PHONE_NUMBER_ATTRIBUTE_NAME);
    }

    Config civiformConfig = ConfigFactory.parseMap(configMapBuilder.build());
    OidcClient client = CfTestHelpers.getOidcClient("dev-oidc", 3390);
    OidcConfiguration oidcConfig = CfTestHelpers.getOidcConfiguration("dev-oidc", 3390);

    StandardClaimsAttributeNames standardClaimsAttributeNames =
        StandardClaimsAttributeNames.builder()
            .setEmail("user_emailid")
            .setLocale(Optional.of("user_locale"))
            .setNames(ImmutableList.of("user_displayname"))
            .setPhoneNumber(phoneNumberAttribute)
            .build();

    var storedFileRepository = instanceOf(StoredFileRepository.class);
    return new IdcsApplicantProfileCreator(
        oidcConfig,
        client,
        OidcClientProviderParams.create(
            civiformConfig, profileFactory, () -> accountRepository, () -> storedFileRepository),
        standardClaimsAttributeNames);
  }

  private CiviformOidcProfileCreator getOidcProfileCreator() {
    return getOidcProfileCreator(false, false);
  }

  private CiviformOidcProfileCreator getOidcProfileCreatorAllowingMissingEmailVerified() {
    return getOidcProfileCreator(false, false, /* allowMissingEmailVerified= */ true);
  }

  private CiviformOidcProfileCreator getOidcProfileCreatorWithEnhancedLogoutEnabled() {
    return getOidcProfileCreator(true, false);
  }

  private CiviformOidcProfileCreator getOidcProfileCreatorWithPhoneScope() {
    return getOidcProfileCreator(false, true);
  }

  private OidcProfile profileWithDifferentSubject(Object emailVerified) {
    OidcProfile other = new OidcProfile();
    other.addAttribute("user_emailid", EMAIL);
    if (emailVerified != null) {
      other.addAttribute("email_verified", emailVerified);
    }
    other.addAttribute("iss", ISSUER);
    other.setId("other-subject");
    other.setIdTokenString(ID_TOKEN_STRING);
    return other;
  }

  @Test
  public void getExistingApplicant_unverifiedEmail_doesNotFallBackToEmail() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreator().getExistingApplicant(profileWithDifferentSubject(false));

    assertThat(applicant).isEmpty();
  }

  @Test
  public void getExistingApplicant_unverifiedEmailAsString_doesNotFallBackToEmail() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreator().getExistingApplicant(profileWithDifferentSubject("false"));

    assertThat(applicant).isEmpty();
  }

  @Test
  public void getExistingApplicant_missingEmailVerifiedClaim_doesNotFallBackToEmail() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreator().getExistingApplicant(profileWithDifferentSubject(null));

    assertThat(applicant).isEmpty();
  }

  @Test
  public void getExistingApplicant_missingEmailVerifiedClaim_settingOn_fallsBackToEmail() {
    // A deployment whose identity provider doesn't send the claim can turn the setting on, which
    // is how a trusted intermediary added by email gets their account at first login.
    var emailAccount = resourceCreator.insertAccount().setEmailAddress(EMAIL);
    emailAccount.save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreatorAllowingMissingEmailVerified()
            .getExistingApplicant(profileWithDifferentSubject(null));

    assertThat(applicant).isPresent();
    assertThat(applicant.get().getAccount().id).isEqualTo(emailAccount.id);
  }

  @Test
  public void getExistingApplicant_unverifiedEmail_settingOn_doesNotFallBackToEmail() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreatorAllowingMissingEmailVerified()
            .getExistingApplicant(profileWithDifferentSubject(false));

    assertThat(applicant).isEmpty();
  }

  @Test
  public void getExistingApplicant_verifiedEmailAsString_fallsBackToEmail() {
    var emailAccount = resourceCreator.insertAccount().setEmailAddress(EMAIL);
    emailAccount.save();

    Optional<ApplicantModel> applicant =
        getOidcProfileCreator().getExistingApplicant(profileWithDifferentSubject("true"));

    assertThat(applicant).isPresent();
    assertThat(applicant.get().getAccount().id).isEqualTo(emailAccount.id);
  }

  @Test
  public void
      innerCreate_unverifiedEmailMatchingExistingAccount_failsLoginAndLeavesAccountUnbound() {
    var victim = resourceCreator.insertAccount().setEmailAddress(EMAIL);
    victim.save();

    Optional<UserProfile> result =
        getOidcProfileCreator()
            .innerCreate(
                Optional.of(profileWithDifferentSubject(false)),
                /* guestProfile= */ Optional.empty());

    assertThat(result).isEmpty();
    victim.refresh();
    assertThat(victim.getAuthorityId()).isNull();
  }

  @Test
  public void innerCreate_rejectedLogin_noGuestProfile_leavesNoNewAccount() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();
    int accountCount = DB.find(AccountModel.class).findCount();
    int applicantCount = DB.find(ApplicantModel.class).findCount();

    Optional<UserProfile> result =
        getOidcProfileCreator()
            .innerCreate(
                Optional.of(profileWithDifferentSubject(false)),
                /* guestProfile= */ Optional.empty());

    assertThat(result).isEmpty();
    assertThat(DB.find(AccountModel.class).findCount()).isEqualTo(accountCount);
    assertThat(DB.find(ApplicantModel.class).findCount()).isEqualTo(applicantCount);
  }

  @Test
  public void innerCreate_rejectedLogin_withGuestProfile_leavesGuestUnchanged() {
    resourceCreator.insertAccount().setEmailAddress(EMAIL).save();
    CiviFormProfile guestProfile =
        profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    OidcProfile rejectedProfile = profileWithDifferentSubject(false);
    rejectedProfile.addAttribute("user_displayname", NAME);

    Optional<UserProfile> result =
        getOidcProfileCreator()
            .innerCreate(Optional.of(rejectedProfile), Optional.of(guestProfile));

    assertThat(result).isEmpty();
    assertThat(guestProfile.getAccountSync().getEmailAddress()).isNull();
    assertThat(guestProfile.getAccountSync().getAuthorityId()).isNull();
    assertThat(guestProfile.getApplicantSync().getFirstName()).isEmpty();
  }

  @Test
  @Parameters({"true", "false"})
  public void innerCreate_existingUser_withGuestApplications_mergesGuestAndOidcData(
      boolean guestIsOlder) {
    // The merge and the OIDC update both save applicants, so check that neither is lost.
    CiviFormProfile guestProfile;
    ApplicantModel existingApplicant;
    if (guestIsOlder) {
      guestProfile = profileFactory.wrapProfileData(profileFactory.createNewApplicant());
      existingApplicant = resourceCreator.insertApplicantWithAccount(Optional.of(EMAIL));
    } else {
      existingApplicant = resourceCreator.insertApplicantWithAccount(Optional.of(EMAIL));
      guestProfile = profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    }
    AccountModel existingAccount = existingApplicant.getAccount();
    existingAccount.setAuthorityId(AUTHORITY_ID).save();
    existingApplicant.getApplicantData().putString(Path.create("applicant.existing"), "one");
    existingApplicant.save();
    ApplicantModel guestApplicant = guestProfile.getApplicantSync();
    guestApplicant.getApplicantData().putString(Path.create("applicant.guest"), "two");
    guestApplicant.save();
    resourceCreator.insertActiveApplication(
        guestApplicant, resourceCreator.insertActiveProgram("test-program"));

    Optional<UserProfile> result =
        getOidcProfileCreatorWithEnhancedLogoutEnabled()
            .innerCreate(Optional.of(oidcProfile), Optional.of(guestProfile));

    assertThat(result).isPresent();
    assertThat(Long.parseLong(result.get().getId())).isEqualTo(existingAccount.id);
    ApplicantModel older =
        DB.find(ApplicantModel.class, guestIsOlder ? guestApplicant.id : existingApplicant.id);
    ApplicantModel newer =
        DB.find(ApplicantModel.class, guestIsOlder ? existingApplicant.id : guestApplicant.id);
    assertThat(older.getAccount().id).isEqualTo(existingAccount.id);
    assertThat(newer.getAccount().id).isEqualTo(existingAccount.id);
    // The newer applicant gets the merged answers.
    assertThat(newer.getApplicantData().readString(Path.create("applicant.existing")))
        .hasValue("one");
    assertThat(newer.getApplicantData().readString(Path.create("applicant.guest"))).hasValue("two");
    // The profile uses the oldest applicant, so that one gets the OIDC data.
    assertThat(older.getFirstName()).hasValue("Philip");
    assertThat(older.getApplicantData().preferredLocale()).isEqualTo(Locale.FRENCH);
  }

  @Test
  public void innerCreate_trustedIntermediaryAddedByEmail_missingClaim_failsLogin() {
    accountRepository.addTrustedIntermediaryToGroup(tiGroup.id, EMAIL);
    AccountModel tiAccount = accountRepository.lookupAccountByEmail(EMAIL).orElseThrow();

    Optional<UserProfile> result =
        getOidcProfileCreator()
            .innerCreate(
                Optional.of(profileWithDifferentSubject(null)),
                /* guestProfile= */ Optional.empty());

    assertThat(result).isEmpty();
    tiAccount.refresh();
    assertThat(tiAccount.getAuthorityId()).isNull();
  }

  @Test
  public void innerCreate_trustedIntermediaryAddedByEmail_missingClaim_settingOn_logsIn() {
    accountRepository.addTrustedIntermediaryToGroup(tiGroup.id, EMAIL);
    AccountModel tiAccount = accountRepository.lookupAccountByEmail(EMAIL).orElseThrow();

    Optional<UserProfile> result =
        getOidcProfileCreatorAllowingMissingEmailVerified()
            .innerCreate(
                Optional.of(profileWithDifferentSubject(null)),
                /* guestProfile= */ Optional.empty());

    assertThat(result).isPresent();
    assertThat(((CiviFormProfileData) result.get()).getEmail()).isEqualTo(EMAIL);
    tiAccount.refresh();
    assertThat(tiAccount.getMemberOfGroup()).isPresent();
    assertThat(accountRepository.lookupAccountByEmail(EMAIL).orElseThrow().id)
        .isEqualTo(tiAccount.id);
  }

  @Test
  public void innerCreate_trustedIntermediaryAddedByEmail_savesAuthorityId() {
    accountRepository.addTrustedIntermediaryToGroup(tiGroup.id, EMAIL);
    AccountModel tiAccount = accountRepository.lookupAccountByEmail(EMAIL).orElseThrow();

    Optional<UserProfile> result =
        getOidcProfileCreator()
            .innerCreate(
                Optional.of(profileWithDifferentSubject(true)),
                /* guestProfile= */ Optional.empty());

    assertThat(result).isPresent();
    tiAccount.refresh();
    assertThat(tiAccount.getAuthorityId()).isEqualTo("iss: issuer sub: other-subject");
  }

  @Test
  public void innerCreate_trustedIntermediary_otherIdentityWithSameEmail_isRejected() {
    accountRepository.addTrustedIntermediaryToGroup(tiGroup.id, EMAIL);
    accountRepository.lookupAccountByEmail(EMAIL).orElseThrow().setAuthorityId(AUTHORITY_ID).save();

    assertThatThrownBy(
            () ->
                getOidcProfileCreator()
                    .innerCreate(
                        Optional.of(profileWithDifferentSubject(true)),
                        /* guestProfile= */ Optional.empty()))
        .isInstanceOf(ProfileMergeConflictException.class);
  }

  @Test
  public void innerCreate_otherIdentityWithSameEmail_leavesApplicantUnchanged() {
    AccountModel account = resourceCreator.insertAccount();
    account.setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(account);
    applicant.getApplicantData().setPreferredLocale(Locale.ENGLISH);
    applicant.save();
    OidcProfile otherIdentity = profileWithDifferentSubject(true);
    otherIdentity.addAttribute("user_locale", "es-US");

    assertThatThrownBy(
            () ->
                getOidcProfileCreator()
                    .innerCreate(Optional.of(otherIdentity), /* guestProfile= */ Optional.empty()))
        .isInstanceOf(ProfileMergeConflictException.class);
    applicant.refresh();
    assertThat(applicant.getApplicantData().preferredLocale()).isEqualTo(Locale.ENGLISH);
  }

  @Test
  public void getExistingApplicant_succeeds_noAuthorityFallsBackToEmail() {
    // When an existing account doesn't have an authority_id we still find it by
    // email.

    // Setup.
    // Existing account doesn't have an authority.
    var emailAccount = resourceCreator.insertAccount().setEmailAddress(EMAIL);
    emailAccount.save();
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();
    oidcProfile.addAttribute("email_verified", true);

    // Execute.
    Optional<ApplicantModel> applicant = oidcProfileCreator.getExistingApplicant(oidcProfile);

    // Verify.
    assertThat(applicant).isPresent();
    AccountModel account = applicant.get().getAccount();

    assertThat(account.id).isEqualTo(emailAccount.id);
    assertThat(account.getEmailAddress()).isEqualTo(EMAIL);
    // The existing account doesn't have an authority as it didn't before.
    assertThat(account.getAuthorityId()).isNull();
  }

  @Test
  public void getExistingApplicant_succeeds_sameAuthorityDifferentEmail() {
    // Authority ID is the main key and returns the local account even with
    // different other old keys like email.

    // Setup.
    final String otherEmail = "OTHER@EMAIL.com";
    // Existing account has authority but some other email.
    var existingAccount =
        resourceCreator.insertAccount().setEmailAddress(otherEmail).setAuthorityId(AUTHORITY_ID);
    existingAccount.save();
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();

    // Execute.
    Optional<ApplicantModel> applicant = oidcProfileCreator.getExistingApplicant(oidcProfile);

    // Verify.
    assertThat(applicant).isPresent();
    AccountModel account = applicant.get().getAccount();

    assertThat(account.id).isEqualTo(existingAccount.id);
    // The email of the existing account is the pre-existing one, not a new profile
    // one.
    assertThat(account.getEmailAddress()).isEqualTo(otherEmail);
    assertThat(account.getAuthorityId()).isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void getExistingApplicant_multipleApplicants_returnsOldest() {
    // Setup.
    // Existing account with multiple Applicants.
    var oldestApplicant = resourceCreator.insertApplicant();
    var newestApplicant = resourceCreator.insertApplicant();
    var account =
        resourceCreator
            .insertAccount()
            .setEmailAddress(EMAIL)
            .setAuthorityId(AUTHORITY_ID)
            // Put in the opposite creation-time order to help ensure it's not
            // just selecting the first.
            .setApplicants(ImmutableList.of(newestApplicant, oldestApplicant));
    account.save();
    oldestApplicant.setAccount(account);
    newestApplicant.setAccount(account);
    oldestApplicant.save();
    newestApplicant.save();
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();

    // Execute.
    Optional<ApplicantModel> applicant = oidcProfileCreator.getExistingApplicant(oidcProfile);

    // Verify.
    assertThat(applicant).isPresent();
    assertThat(applicant.get().id).isEqualTo(oldestApplicant.id);
  }

  @Test
  public void mergeCiviFormProfile_succeeds_new_user() {
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();
    // Execute.
    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(
            /* maybeCiviFormProfile= */ Optional.empty(), oidcProfile);

    // Verify.
    assertThat(profileData).isNotNull();

    assertThat(profileData.getEmail()).isEqualTo(EMAIL);

    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();

    // The session ID is a random value, so just ensure it's set and not an empty string.
    assertThat(profileData.getSessionId()).isNotEmpty();

    ApplicantModel applicant = maybeApplicant.get();

    assertThat(applicant.getApplicantName().orElse("<empty optional>")).isEqualTo("Fry, Philip");
    Locale l = applicant.getApplicantData().preferredLocale();
    assertThat(l).isEqualTo(Locale.FRENCH);
  }

  @Test
  public void mergeCiviFormProfile_existingUser_maintainsExistingData() {
    // This tests that when merging an OIDC profile into an existing CiviForm profile
    // (created via profileFactory), the session ID and account ID are preserved.
    CiviformOidcProfileCreator profileCreator = getOidcProfileCreator();
    OidcProfile oidcProfile = makeOidcProfile();
    CiviFormProfileData existingProfileData = profileFactory.createNewApplicant();
    CiviFormProfile existingProfile = profileFactory.wrapProfileData(existingProfileData);

    CiviFormProfileData mergedProfileData =
        profileCreator.mergeCiviFormProfile(Optional.of(existingProfile), oidcProfile);

    // The session ID and account ID should be unchanged after merging.
    assertThat(existingProfileData.getSessionId()).isEqualTo(mergedProfileData.getSessionId());
    assertThat(existingProfileData.getId()).isEqualTo(mergedProfileData.getId());
  }

  @Test
  public void mergeCiviFormProfile_succeeds_new_user_with_enhanced_logout() {
    CiviformOidcProfileCreator oidcProfileCreator =
        getOidcProfileCreatorWithEnhancedLogoutEnabled();

    // Execute.
    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.empty(), oidcProfile);

    // Verify.
    assertThat(profileData).isNotNull();

    assertThat(profileData.getEmail()).isEqualTo(EMAIL);

    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();

    ApplicantModel applicant = maybeApplicant.get();

    assertThat(applicant.getApplicantName().orElse("<empty optional>")).isEqualTo("Fry, Philip");
    Locale l = applicant.getApplicantData().preferredLocale();
    assertThat(l).isEqualTo(Locale.FRENCH);

    // Additional validations for enhanced logout behavior.
    AccountModel account = maybeApplicant.get().getAccount();
    IdTokens idTokens = account.getIdTokens();
    assertThat(idTokens.getIdToken(profileData.getSessionId())).hasValue(ID_TOKEN_STRING);
  }

  @Test
  public void mergeCiviFormProfile_trustedIntermediary_savesEmailAndAuthorityId() {
    ApplicantModel tiApplicant = makeTrustedIntermediary();

    CiviFormProfile trustedIntermediary = profileFactory.wrap(tiApplicant);
    String originalProfileId = trustedIntermediary.getProfileData().getId();

    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();

    // Execute.
    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.of(trustedIntermediary), oidcProfile);

    // Verify.
    // The TI keeps their own account.
    assertThat(profileData.getId()).isEqualTo(originalProfileId);
    assertThat(profileData.getEmail()).isEqualTo(EMAIL);
    assertThat(profileData.getDisplayName()).isNull();

    // The account is now tied to the identity they signed in with.
    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant.map(applicant -> applicant.getAccount().id))
        .hasValue(tiApplicant.getAccount().id);
  }

  @Test
  public void mergeCiviFormProfile_trustedIntermediaryWithEnhancedLogout_savesIdToken() {
    ApplicantModel tiApplicant = makeTrustedIntermediary();
    AccountModel tiAccount = tiApplicant.getAccount();

    CiviFormProfile trustedIntermediary = profileFactory.wrap(tiApplicant);
    String originalProfileId = trustedIntermediary.getProfileData().getId();

    CiviformOidcProfileCreator oidcProfileCreator =
        getOidcProfileCreatorWithEnhancedLogoutEnabled();

    // Execute.
    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.of(trustedIntermediary), oidcProfile);

    // Verify.
    // The TI keeps their own account.
    assertThat(profileData.getId()).isEqualTo(originalProfileId);
    assertThat(profileData.getEmail()).isEqualTo(EMAIL);
    assertThat(profileData.getDisplayName()).isNull();

    // The account is now tied to the identity they signed in with.
    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant.map(applicant -> applicant.getAccount().id))
        .hasValue(tiApplicant.getAccount().id);

    // Additional validations for enhanced logout behavior.
    // Refresh the account to get the latest id_tokens
    tiAccount.refresh();
    IdTokens idTokens = tiAccount.getIdTokens();
    assertThat(idTokens.getIdToken(profileData.getSessionId())).hasValue(ID_TOKEN_STRING);
  }

  private Object[] allowedPhoneNumbers() {
    return new Object[] {
      // Various US phone number formats
      new Object[] {"+12535551122", "2535551122"},
      new Object[] {"253-555-1122", "2535551122"},
      new Object[] {"(253) 555-1122", "2535551122"},
    };
  }

  @Test
  @Parameters(method = "allowedPhoneNumbers")
  public void mergeCiviFormProfile_withPhoneScope_importAllowedPhoneNumber(
      String phoneNumber, String cleanedPhoneNumber) {
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreatorWithPhoneScope();
    // Execute.

    oidcProfile.addAttribute(PHONE_NUMBER_ATTRIBUTE_NAME, phoneNumber);

    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.empty(), oidcProfile);

    // Verify.
    assertThat(profileData).isNotNull();

    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();
    assertThat(maybeApplicant.get().getPhoneNumber()).isEqualTo(Optional.of(cleanedPhoneNumber));
  }

  private Object[] disallowedPhoneNumbers() {
    return new Object[] {
      // E164 format phone number for GB
      new Object[] {"+447911123456"},
      new Object[] {"asdfklajsdfasdf"},
      new Object[] {""},
      new Object[] {null},
    };
  }

  @Test
  @Parameters(method = "disallowedPhoneNumbers")
  public void mergeCiviFormProfile_withPhoneScope_doesNotImportInvalidPhoneNumber(
      String phoneNumber) {
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreatorWithPhoneScope();
    // Execute.
    oidcProfile.addAttribute(PHONE_NUMBER_ATTRIBUTE_NAME, phoneNumber);

    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.empty(), oidcProfile);

    // Verify.
    assertThat(profileData).isNotNull();

    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();
    assertThat(maybeApplicant.get().getPhoneNumber()).isEqualTo(Optional.empty());
  }

  @Test
  public void mergeCiviFormProfile_withoutPhoneScope_doesNotImportPhoneNumber() {
    // This does NOT have the phone scope requested
    CiviformOidcProfileCreator oidcProfileCreator = getOidcProfileCreator();

    // Execute.
    oidcProfile.addAttribute(PHONE_NUMBER_ATTRIBUTE_NAME, PHONE_NUMBER);

    CiviFormProfileData profileData =
        oidcProfileCreator.mergeCiviFormProfile(Optional.empty(), oidcProfile);

    // Verify.
    assertThat(profileData).isNotNull();

    Optional<ApplicantModel> maybeApplicant = oidcProfileCreator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();
    assertThat(maybeApplicant.get().getPhoneNumber()).isEqualTo(Optional.empty());
  }

  @Test
  public void innerCreate_emptyOidcProfile_returnsEmpty() {
    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    Optional<UserProfile> result =
        creator.innerCreate(/* profile= */ Optional.empty(), /* guestProfile= */ Optional.empty());

    assertThat(result).isEmpty();
  }

  @Test
  public void innerCreate_nonOidcProfile_returnsEmpty() {
    CiviformOidcProfileCreator creator = getOidcProfileCreator();
    BasicUserProfile basicProfile = new BasicUserProfile();
    basicProfile.setId("some-id");

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(basicProfile), /* guestProfile= */ Optional.empty());

    assertThat(result).isEmpty();
  }

  @Test
  public void innerCreate_newUser_noGuestProfile_createsNewProfile() {
    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(oidcProfile), /* guestProfile= */ Optional.empty());

    assertThat(result).isPresent();
    CiviFormProfileData profileData = (CiviFormProfileData) result.get();
    assertThat(profileData.getEmail()).isEqualTo(EMAIL);

    // Verify the applicant was persisted to the database.
    Optional<ApplicantModel> maybeApplicant = creator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();
    assertThat(maybeApplicant.get().getAccount().getAuthorityId()).isEqualTo(AUTHORITY_ID);
  }

  @Test
  public void innerCreate_newUser_withGuestProfile_usesGuestProfile() {
    // Guest is logging in with no user in the database.  Guest data is retained supplemented by
    // OIDC data.
    CiviformOidcProfileCreator creator = getOidcProfileCreator();
    CiviFormProfileData guestProfileData = profileFactory.createNewApplicant();
    CiviFormProfile guestProfile = profileFactory.wrapProfileData(guestProfileData);

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(oidcProfile), Optional.of(guestProfile));

    assertThat(result).isPresent();
    CiviFormProfileData profileData = (CiviFormProfileData) result.get();
    assertThat(profileData.getEmail()).isEqualTo(EMAIL);
    Optional<ApplicantModel> maybeApplicant = creator.getExistingApplicant(oidcProfile);
    assertThat(maybeApplicant).isPresent();
    assertThat(maybeApplicant.get().getAccount().getAuthorityId()).isEqualTo(AUTHORITY_ID);
    // The guest profile's account should be reused since it's the first login.
    assertThat(profileData.getId()).isEqualTo(guestProfileData.getId());
  }

  @Test
  public void innerCreate_existingUser_noGuestProfile_returnsExistingAccount() {
    // Setup: create an existing account with the same authority ID.
    var existingAccount =
        resourceCreator.insertAccount().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID);
    existingAccount.save();

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(oidcProfile), /* guestProfile= */ Optional.empty());

    assertThat(result).isPresent();
    CiviFormProfileData profileData = (CiviFormProfileData) result.get();
    assertThat(profileData.getEmail()).isEqualTo(EMAIL);

    // Should use the existing account, not create a new one.
    assertThat(Long.parseLong(profileData.getId())).isEqualTo(existingAccount.id);
  }

  @Test
  public void innerCreate_existingUser_withGuestProfileNoApps_usesExistingAccount() {
    // Setup: existing account in DB.
    var existingAccount =
        resourceCreator.insertAccount().setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID);
    existingAccount.save();

    // Guest profile with no applications - should be discarded in favor of existing account.
    CiviFormProfileData guestProfileData = profileFactory.createNewApplicant();
    CiviFormProfile guestProfile = profileFactory.wrapProfileData(guestProfileData);

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(oidcProfile), Optional.of(guestProfile));

    assertThat(result).isPresent();
    CiviFormProfileData profileData = (CiviFormProfileData) result.get();
    // Should use the existing account, not the guest.
    assertThat(Long.parseLong(profileData.getId())).isEqualTo(existingAccount.id);
  }

  @Test
  @Parameters({"true", "false"})
  public void innerCreate_existingTiUser_withGuestProfile_discardsGuestProfile(
      boolean guestHasApplications) {
    ApplicantModel tiApplicant = makeTrustedIntermediary();
    AccountModel tiAccount = tiApplicant.getAccount();
    // Connect the TI with the oidc profile.
    tiAccount.setEmailAddress(EMAIL).setAuthorityId(AUTHORITY_ID).save();

    // Create a guest profile (simulating a user who started as guest before TI login).
    CiviFormProfileData guestProfileData = profileFactory.createNewApplicant();
    CiviFormProfile guestProfile = profileFactory.wrapProfileData(guestProfileData);

    ApplicantModel guestApplicant = guestProfile.getApplicant().join();
    if (guestHasApplications) {
      resourceCreator.insertActiveApplication(
          guestApplicant, resourceCreator.insertActiveProgram("test-program"));
    }

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    Optional<UserProfile> result =
        creator.innerCreate(Optional.of(oidcProfile), Optional.of(guestProfile));

    assertThat(result).isPresent();
    CiviFormProfileData profileData = (CiviFormProfileData) result.get();
    // Should use the TI's existing account, not the guest.
    assertThat(Long.parseLong(profileData.getId())).isEqualTo(tiAccount.id);
    // The TI should not have the guest applicant merged into it.
    tiAccount.refresh();
    var tiApplicants = tiAccount.getApplicants();
    assertThat(tiApplicants).hasSize(1);
    assertThat(tiApplicants.get(0).getApplications()).hasSize(0);
    // Guest profile's account should remain separate (not merged).
    assertThat(guestProfileData.getId()).isNotEqualTo(profileData.getId());
    guestApplicant.refresh();
    assertThat(guestApplicant.getApplications()).hasSize(guestHasApplications ? 1 : 0);
  }

  @Test
  public void shouldDropGuestProfile_ti_returnsTrue() {
    ApplicantModel tiApplicant = makeTrustedIntermediary();
    AccountModel tiAccount = tiApplicant.getAccount();
    CiviFormProfile guestProfile =
        profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    resourceCreator.insertActiveApplication(
        guestProfile.getApplicant().join(), resourceCreator.insertActiveProgram("test-program"));

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    assertThat(creator.shouldDropGuestProfile(tiAccount, guestProfile)).isTrue();
  }

  @Test
  public void shouldDropGuestProfile_programAdmin_returnsTrue() {
    AccountModel adminAccount = resourceCreator.insertAccount();
    adminAccount.addAdministeredProgram(
        resourceCreator.insertActiveProgram("administered-program").getProgramDefinition());
    adminAccount.save();
    CiviFormProfile guestProfile =
        profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    resourceCreator.insertActiveApplication(
        guestProfile.getApplicant().join(), resourceCreator.insertActiveProgram("test-program"));

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    assertThat(creator.shouldDropGuestProfile(adminAccount, guestProfile)).isTrue();
  }

  @Test
  public void shouldDropGuestProfile_civiFormAdmin_returnsTrue() {
    AccountModel adminAccount = resourceCreator.insertAccount();
    adminAccount.setGlobalAdmin(true);
    adminAccount.save();
    CiviFormProfile guestProfile =
        profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    resourceCreator.insertActiveApplication(
        guestProfile.getApplicant().join(), resourceCreator.insertActiveProgram("test-program"));

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    assertThat(creator.shouldDropGuestProfile(adminAccount, guestProfile)).isTrue();
  }

  @Test
  public void shouldDropGuestProfile_regularApplicant_returnsFalse() {
    AccountModel regularAccount = resourceCreator.insertAccount();
    CiviFormProfile guestProfile =
        profileFactory.wrapProfileData(profileFactory.createNewApplicant());
    resourceCreator.insertActiveApplication(
        guestProfile.getApplicant().join(), resourceCreator.insertActiveProgram("test-program"));

    CiviformOidcProfileCreator creator = getOidcProfileCreator();

    assertThat(creator.shouldDropGuestProfile(regularAccount, guestProfile)).isFalse();
  }

  /**
   * Returns an OidcProfile with required fields set. Uses the same constants as the main profile
   * created in setup() to ensure consistent authority IDs across tests.
   */
  private OidcProfile makeOidcProfile() {
    OidcProfile oidcProfile = new OidcProfile();
    oidcProfile.setId(SUBJECT);
    oidcProfile.addAttribute("iss", ISSUER);
    oidcProfile.addAttribute("user_emailid", EMAIL);
    return oidcProfile;
  }

  private ApplicantModel makeTrustedIntermediary() {
    AccountModel tiAccount = resourceCreator.insertAccount();
    tiAccount.setMemberOfGroup(tiGroup);
    ApplicantModel tiApplicant = resourceCreator.insertApplicant();
    tiApplicant.setAccount(tiAccount);
    tiApplicant.save();
    tiAccount.setApplicants(ImmutableList.of(tiApplicant));
    tiAccount.save();
    return tiApplicant;
  }
}
