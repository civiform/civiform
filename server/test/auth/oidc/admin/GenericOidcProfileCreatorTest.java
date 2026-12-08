package auth.oidc.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import auth.CiviFormProfile;
import auth.CiviFormProfileData;
import auth.IdentityProviderType;
import auth.ProfileFactory;
import auth.ProfileMergeConflictException;
import auth.Role;
import auth.oidc.OidcClientProviderParams;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import java.util.Optional;
import models.AccountModel;
import models.ApplicantModel;
import org.junit.Before;
import org.junit.Test;
import org.pac4j.oidc.client.OidcClient;
import org.pac4j.oidc.config.OidcConfiguration;
import org.pac4j.oidc.profile.OidcProfile;
import repository.AccountRepository;
import repository.ResetPostgres;
import repository.StoredFileRepository;
import support.CfTestHelpers;

public final class GenericOidcProfileCreatorTest extends ResetPostgres {
  private GenericOidcProfileCreator genericOidcProfileCreator;
  private ProfileFactory profileFactory;

  @Before
  public void setup() {
    AccountRepository accountRepository = instanceOf(AccountRepository.class);
    profileFactory = instanceOf(ProfileFactory.class);
    var storedFileRepository = instanceOf(StoredFileRepository.class);
    OidcClient client = CfTestHelpers.getOidcClient("dev-oidc", 3390);
    OidcConfiguration client_config = CfTestHelpers.getOidcConfiguration("dev-oidc", 3390);
    Config serverConfig =
        ConfigFactory.parseMap(
            ImmutableMap.<String, String>builder()
                .put("admin_generic_oidc_id_groups_attribute_name", "groups")
                .put("admin_generic_oidc_admin_group_name", "CIVIFORM_GLOBAL_ADMIN")
                .build());
    genericOidcProfileCreator =
        new GenericOidcProfileCreator(
            client_config,
            client,
            OidcClientProviderParams.create(
                serverConfig, profileFactory, () -> accountRepository, () -> storedFileRepository));
  }

  @Test
  public void getExistingApplicant_missingEmailVerifiedClaim_fallsBackToEmail() {
    // The applicant setting that rejects a missing claim doesn't apply to admin logins.
    var account = resourceCreator.insertAccount().setEmailAddress("email@example.com");
    account.save();
    OidcProfile profile = new OidcProfile();
    profile.addAttribute("email", "email@example.com");
    profile.addAttribute("iss", "issuer");
    profile.setId("other-subject");

    assertThat(genericOidcProfileCreator.getExistingApplicant(profile)).isPresent();
  }

  @Test
  public void mergeCiviFormProfile_adminSucceeds() {
    OidcProfile profile = new OidcProfile();
    profile.addAttribute("email", "email@example.com");
    profile.addAttribute("groups", ImmutableList.of("CIVIFORM_GLOBAL_ADMIN"));
    // Required for OIDC profiles.
    profile.addAttribute("iss", "issuer");
    profile.setId("subject");

    CiviFormProfileData profileData =
        genericOidcProfileCreator.mergeCiviFormProfile(
            /* maybeCiviFormProfile= */ Optional.empty(), profile);

    assertThat(profileData.getRoles()).contains("ROLE_CIVIFORM_ADMIN");
  }

  @Test
  public void mergeCiviFormProfile_nonAdminSucceeds() {
    OidcProfile profile = new OidcProfile();
    profile.addAttribute("email", "email@example.com");
    profile.addAttribute("groups", ImmutableList.of("NON_ADMIN_GROUP"));
    // Required for OIDC profiles.
    profile.addAttribute("iss", "issuer");
    profile.setId("subject");

    CiviFormProfileData profileData =
        genericOidcProfileCreator.mergeCiviFormProfile(
            /* maybeCiviFormProfile= */ Optional.empty(), profile);

    assertThat(profileData.getRoles()).doesNotContain("ROLE_CIVIFORM_ADMIN");
  }

  @Test
  public void mergeCiviFormProfile_noGroupsInProfileDoesNotThrow() {
    OidcProfile profile = new OidcProfile();
    profile.addAttribute("email", "email@example.com");
    profile.removeAttribute("groups");
    // Required for OIDC profiles.
    profile.addAttribute("iss", "issuer");
    profile.setId("subject");

    CiviFormProfileData profileData =
        genericOidcProfileCreator.mergeCiviFormProfile(
            /* maybeCiviFormProfile= */ Optional.empty(), profile);

    assertThat(profileData.getRoles()).doesNotContain("ROLE_CIVIFORM_ADMIN");
  }

  @Test
  public void mergeCiviFormProfile_otherIdentityWithSameEmail_leavesGlobalAdminUnchanged() {
    AccountModel account = resourceCreator.insertAccount();
    account
        .setEmailAddress("email@example.com")
        .setAuthorityId("iss: issuer sub: subject")
        .setGlobalAdmin(true)
        .save();
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(account);
    applicant.save();
    OidcProfile otherIdentity = new OidcProfile();
    otherIdentity.addAttribute("email", "email@example.com");
    otherIdentity.addAttribute("groups", ImmutableList.of("NON_ADMIN_GROUP"));
    otherIdentity.addAttribute("iss", "issuer");
    otherIdentity.setId("other-subject");

    assertThatThrownBy(
            () ->
                genericOidcProfileCreator.mergeCiviFormProfile(
                    Optional.of(profileFactory.wrap(applicant)), otherIdentity))
        .hasRootCauseInstanceOf(ProfileMergeConflictException.class);
    account.refresh();
    assertThat(account.getGlobalAdmin()).isTrue();
  }

  @Test
  public void genericOidcProfileCreator_identityProviderTypeIsCorrect() {
    assertThat(genericOidcProfileCreator.identityProviderType())
        .isEqualTo(IdentityProviderType.ADMIN_IDENTITY_PROVIDER);
  }

  @Test
  public void adaptForRole_promotionPersistsGlobalAdmin() {
    CiviFormProfileData data = profileFactory.createNewProgramAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    genericOidcProfileCreator.adaptForRole(profile, ImmutableSet.of(Role.ROLE_CIVIFORM_ADMIN));

    AccountModel account = profile.getAccount().join();
    account.refresh();
    assertThat(account.getGlobalAdmin()).isTrue();
  }

  @Test
  public void adaptForRole_demotionClearsGlobalAdmin() {
    CiviFormProfileData data = profileFactory.createNewAdmin();
    CiviFormProfile profile = profileFactory.wrapProfileData(data);

    genericOidcProfileCreator.adaptForRole(profile, ImmutableSet.of(Role.ROLE_PROGRAM_ADMIN));

    AccountModel account = profile.getAccount().join();
    account.refresh();
    assertThat(account.getGlobalAdmin()).isFalse();
  }
}
