package auth;

import static org.assertj.core.api.Assertions.assertThat;

import models.ApplicantModel;
import org.junit.Before;
import org.junit.Test;
import repository.ResetPostgres;

public final class ProfileFactoryTest extends ResetPostgres {

  private ProfileFactory profileFactory;

  @Before
  public void setUp() {
    profileFactory = instanceOf(ProfileFactory.class);
  }

  @Test
  public void createFakeTrustedIntermediary_savesApplicantName() {
    CiviFormProfile profile =
        profileFactory.wrapProfileData(profileFactory.createFakeTrustedIntermediary());

    ApplicantModel applicant = profile.getApplicantSync();

    assertThat(applicant.getFirstName()).hasValue("Fake_TI");
  }
}
