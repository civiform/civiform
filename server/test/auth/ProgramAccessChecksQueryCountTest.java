package auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static support.FakeRequestBuilder.fakeRequest;

import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import models.ApplicantModel;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http.Request;
import repository.AccountRepository;
import repository.ApplicationRepository;
import repository.ProgramRepository;
import repository.ResetPostgres;
import repository.VersionRepository;
import services.program.ProgramDefinition;
import support.ProgramBuilder;
import support.SqlStatementCounter.SqlCounts;

/** Guards how many queries the program access check adds to every applicant request. */
public final class ProgramAccessChecksQueryCountTest extends ResetPostgres {

  private ProgramAccessChecks checks;

  @Before
  public void setUp() {
    ProfileUtils profileUtils = mock(ProfileUtils.class);
    CiviFormProfile profile = mock(CiviFormProfile.class);
    when(profileUtils.currentUserProfile(any(Request.class))).thenReturn(profile);
    checks =
        new ProgramAccessChecks(
            profileUtils,
            instanceOf(ProgramRepository.class),
            instanceOf(VersionRepository.class),
            instanceOf(ApplicationRepository.class),
            instanceOf(AccountRepository.class));
  }

  private ApplicantModel insertApplicant() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    return applicant;
  }

  private SqlCounts readsForWarmCheck(Supplier<CompletionStage<?>> check) {
    // The first call fills the program and version caches. Production serves later requests from
    // them, so the second call is the one that is counted.
    check.get().toCompletableFuture().join();
    sqlStatementsSinceLastCount();
    check.get().toCompletableFuture().join();
    return sqlStatementsSinceLastCount();
  }

  @Test
  public void checkProgramAuthorization_publicProgram_readsThreeTimes() {
    ProgramModel program = ProgramBuilder.newActiveProgram("public-p", DisplayMode.PUBLIC).build();
    long applicantId = insertApplicant().id;

    assertThat(
            readsForWarmCheck(
                () -> checks.checkProgramAuthorization(fakeRequest(), applicantId, program.id)))
        .isEqualTo(SqlCounts.withOnlyReads(3));
  }

  @Test
  public void checkProgramViewAuthorization_restrictedProgramWithApplication_readsFourTimes() {
    ProgramModel program = ProgramBuilder.newActiveProgram("ti-p", DisplayMode.TI_ONLY).build();
    ApplicantModel applicant = insertApplicant();
    resourceCreator.insertApplication(applicant, program, LifecycleStage.DRAFT);

    assertThat(
            readsForWarmCheck(
                () ->
                    checks.checkProgramViewAuthorization(fakeRequest(), applicant.id, program.id)))
        .isEqualTo(SqlCounts.withOnlyReads(4));
  }

  @Test
  public void checkProgramAuthorization_programAlreadyLoadedByAnAction_readsOnce() {
    ProgramModel program = ProgramBuilder.newActiveProgram("public-p", DisplayMode.PUBLIC).build();
    long applicantId = insertApplicant().id;
    ProgramDefinition activeDefinition =
        instanceOf(ProgramRepository.class).getShallowProgramDefinition(program);
    Request request =
        fakeRequest().addAttr(ProgramAccessChecks.ACTIVE_PROGRAM_DEFINITION, activeDefinition);

    // Only the draft version lookup remains: the action already loaded the program.
    assertThat(
            readsForWarmCheck(
                () -> checks.checkProgramAuthorization(request, applicantId, program.id)))
        .isEqualTo(SqlCounts.withOnlyReads(1));
  }
}
