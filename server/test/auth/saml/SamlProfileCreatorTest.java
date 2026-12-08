package auth.saml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import auth.ProfileFactory;
import java.util.Optional;
import models.ApplicantModel;
import org.junit.Before;
import org.junit.Test;
import org.pac4j.saml.profile.SAML2Profile;
import repository.AccountRepository;
import repository.ResetPostgres;
import repository.StoredFileRepository;

public final class SamlProfileCreatorTest extends ResetPostgres {

  private SamlProfileCreator samlProfileCreator;

  @Before
  public void setUp() {
    samlProfileCreator =
        new SamlProfileCreator(
            /* configuration= */ null,
            /* client= */ null,
            instanceOf(ProfileFactory.class),
            () -> instanceOf(AccountRepository.class),
            () -> instanceOf(StoredFileRepository.class));
  }

  @Test
  public void getExistingApplicant_findsApplicantByAuthorityId() {
    resourceCreator.insertApplicantWithAccount(Optional.of("other@example.com"));
    ApplicantModel applicant =
        resourceCreator.insertApplicantWithAccount(Optional.of("foo@example.com"));
    applicant.getAccount().setAuthorityId("Issuer: issuer NameID: subject").save();

    Optional<ApplicantModel> found =
        samlProfileCreator.getExistingApplicant(createSamlProfile("issuer", "subject"));

    assertThat(found).hasValue(applicant);
  }

  @Test
  public void getExistingApplicant_noMatchingAccount_returnsEmpty() {
    resourceCreator.insertApplicantWithAccount(Optional.of("foo@example.com"));

    Optional<ApplicantModel> found =
        samlProfileCreator.getExistingApplicant(createSamlProfile("issuer", "subject"));

    assertThat(found).isEmpty();
  }

  @Test
  public void getExistingApplicant_noAuthorityId_fails() {
    assertThatThrownBy(() -> samlProfileCreator.getExistingApplicant(new SAML2Profile()))
        .isInstanceOf(InvalidSamlProfileException.class);
  }

  private static SAML2Profile createSamlProfile(String issuer, String subject) {
    SAML2Profile profile = new SAML2Profile();
    profile.setId(subject);
    profile.addAuthenticationAttribute("issuerId", issuer);
    return profile;
  }
}
