package auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static support.FakeRequestBuilder.fakeRequest;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;
import models.AccountModel;
import models.ApplicantModel;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http.Request;
import repository.AccountRepository;
import repository.ApplicationRepository;
import repository.ProgramRepository;
import repository.ResetPostgres;
import repository.VersionRepository;
import support.ProgramBuilder;

/** Tests the view-only access that {@link ProgramAccessChecks} gives to existing applications. */
public final class ProgramAccessChecksTest extends ResetPostgres {

  private static final String PROGRAM_NAME = "the-program";

  private CiviFormProfile profile;
  private ProgramAccessChecks checks;
  private ApplicantModel applicant;

  @Before
  public void setUp() {
    ProfileUtils profileUtils = mock(ProfileUtils.class);
    profile = mock(CiviFormProfile.class);
    applicant = insertApplicant();
    when(profileUtils.currentUserProfile(any(Request.class))).thenReturn(profile);
    when(profileUtils.getApplicantId(any(Request.class))).thenReturn(Optional.of(applicant.id));
    checks =
        new ProgramAccessChecks(
            profileUtils,
            instanceOf(ProgramRepository.class),
            instanceOf(VersionRepository.class),
            instanceOf(ApplicationRepository.class),
            instanceOf(AccountRepository.class));
  }

  private ApplicantModel insertApplicant() {
    ApplicantModel newApplicant = resourceCreator.insertApplicant();
    newApplicant.setAccount(resourceCreator.insertAccount());
    newApplicant.save();
    return newApplicant;
  }

  private ProgramModel activeProgram(DisplayMode displayMode) {
    return ProgramBuilder.newActiveProgram(PROGRAM_NAME, displayMode).build();
  }

  private ProgramAccessChecks.Access viewAccess(long applicantId, long programId) {
    return checks
        .checkProgramViewAuthorization(fakeRequest(), applicantId, programId)
        .toCompletableFuture()
        .join();
  }

  private void assertViewRejected(long applicantId, long programId) {
    assertThatThrownBy(() -> viewAccess(applicantId, programId))
        .isInstanceOf(CompletionException.class)
        .hasCauseInstanceOf(SecurityException.class);
  }

  private static AccountModel accountInGroup(long groupId) {
    TrustedIntermediaryGroupModel group = new TrustedIntermediaryGroupModel("group", "description");
    group.id = groupId;
    AccountModel account = new AccountModel();
    account.setMemberOfGroup(group);
    return account;
  }

  @Test
  public void checkProgramViewAuthorization_publicProgram_applicant_isFull() {
    ProgramModel program = activeProgram(DisplayMode.PUBLIC);

    assertThat(viewAccess(applicant.id, program.id)).isEqualTo(ProgramAccessChecks.Access.FULL);
  }

  @Test
  public void
      checkProgramViewAuthorization_tiOnlyProgram_applicantWithSubmittedApplication_isViewOnly() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    resourceCreator.insertApplication(applicant, program, LifecycleStage.ACTIVE);

    assertThat(viewAccess(applicant.id, program.id))
        .isEqualTo(ProgramAccessChecks.Access.VIEW_ONLY);
  }

  @Test
  public void
      checkProgramViewAuthorization_tiOnlyProgram_applicantWithDraftApplication_isViewOnly() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    resourceCreator.insertApplication(applicant, program, LifecycleStage.DRAFT);

    assertThat(viewAccess(applicant.id, program.id))
        .isEqualTo(ProgramAccessChecks.Access.VIEW_ONLY);
  }

  @Test
  public void checkProgramViewAuthorization_tiOnlyProgram_applicantWithoutApplication_isRejected() {
    assertViewRejected(applicant.id, activeProgram(DisplayMode.TI_ONLY).id);
  }

  @Test
  public void checkProgramViewAuthorization_disabledProgram_applicantWithApplication_isRejected() {
    ProgramModel program = activeProgram(DisplayMode.DISABLED);
    resourceCreator.insertApplication(applicant, program, LifecycleStage.DRAFT);

    assertViewRejected(applicant.id, program.id);
  }

  @Test
  public void
      checkProgramViewAuthorization_selectTiProgram_tiNotOnTheListActingForClientWithApplication_isViewOnly() {
    ProgramModel program =
        ProgramBuilder.newActiveProgram(PROGRAM_NAME, DisplayMode.SELECT_TI)
            .withAcls(new ProgramAcls(Set.of(3L)))
            .build();
    ApplicantModel client = insertApplicant();
    resourceCreator.insertApplication(client, program, LifecycleStage.ACTIVE);
    when(profile.isTrustedIntermediary()).thenReturn(true);
    when(profile.getAccountSync()).thenReturn(accountInGroup(4L));

    assertThat(viewAccess(client.id, program.id)).isEqualTo(ProgramAccessChecks.Access.VIEW_ONLY);
  }

  @Test
  public void
      checkProgramViewAuthorization_selectTiProgram_tiHasApplicationButClientDoesNot_isRejected() {
    ProgramModel program =
        ProgramBuilder.newActiveProgram(PROGRAM_NAME, DisplayMode.SELECT_TI)
            .withAcls(new ProgramAcls(Set.of(3L)))
            .build();
    ApplicantModel client = insertApplicant();
    resourceCreator.insertApplication(applicant, program, LifecycleStage.ACTIVE);
    when(profile.isTrustedIntermediary()).thenReturn(true);
    when(profile.getAccountSync()).thenReturn(accountInGroup(4L));

    assertViewRejected(client.id, program.id);
  }

  @Test
  public void
      checkProgramAuthorization_tiOnlyProgram_applicantWithSubmittedApplication_isRejected() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    resourceCreator.insertApplication(applicant, program, LifecycleStage.ACTIVE);

    assertThatThrownBy(
            () ->
                checks
                    .checkProgramAuthorization(fakeRequest(), applicant.id, program.id)
                    .toCompletableFuture()
                    .join())
        .isInstanceOf(CompletionException.class)
        .hasCauseInstanceOf(SecurityException.class);
  }
}
