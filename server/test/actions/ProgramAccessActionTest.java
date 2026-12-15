package actions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.UNAUTHORIZED;
import static support.FakeRequestBuilder.createHandlerDef;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.CiviFormProfile;
import auth.ProfileUtils;
import auth.ProgramAccessChecks;
import auth.ProgramAcls;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import models.AccountModel;
import models.ApplicantModel;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramModel;
import models.TrustedIntermediaryGroupModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Action;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.mvc.Results;
import play.routing.Router;
import repository.AccountRepository;
import repository.ApplicationRepository;
import repository.ProgramRepository;
import repository.ResetPostgres;
import repository.VersionRepository;
import support.ProgramBuilder;

public final class ProgramAccessActionTest extends ResetPostgres {

  private static final String PROGRAM_NAME = "the-program";
  private static final String APPLICANT_ROUTE_PATTERN =
      "/programs/$programId<[^/]+>/blocks/$blockId<[^/]+>/hx/selectFileForUpload";
  private static final String TI_ROUTE_PATTERN =
      "/applicants/$applicantId<[^/]+>/programs/$programId<[^/]+>/blocks/$blockId<[^/]+>/hx/selectFileForUpload";

  private ProfileUtils profileUtils;
  private CiviFormProfile profile;
  private Action.Simple delegate;
  private ProgramAccessAction action;
  private ApplicantModel signedInApplicant;

  @Before
  public void setUp() {
    profileUtils = mock(ProfileUtils.class);
    profile = mock(CiviFormProfile.class);
    delegate = mock(Action.Simple.class);
    action =
        new ProgramAccessAction(
            new ProgramAccessChecks(
                profileUtils,
                instanceOf(ProgramRepository.class),
                instanceOf(VersionRepository.class),
                instanceOf(ApplicationRepository.class),
                instanceOf(AccountRepository.class)));
    action.delegate = delegate;

    signedInApplicant = insertApplicant();
    when(profileUtils.currentUserProfile(any(Request.class))).thenReturn(profile);
    when(profileUtils.getApplicantId(any(Request.class)))
        .thenReturn(Optional.of(signedInApplicant.id));
    when(delegate.call(any())).thenReturn(CompletableFuture.completedFuture(Results.ok()));
  }

  private ApplicantModel insertApplicant() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    return applicant;
  }

  private ProgramModel activeProgram(DisplayMode displayMode, ProgramAcls acls) {
    return ProgramBuilder.newActiveProgram(PROGRAM_NAME, displayMode).withAcls(acls).build();
  }

  private ProgramModel activeProgram(DisplayMode displayMode) {
    return activeProgram(displayMode, new ProgramAcls());
  }

  private Request applicantRequest(long programId) {
    return fakeRequestBuilder()
        .location("POST", "/programs/" + programId + "/blocks/1/hx/selectFileForUpload")
        .build()
        .addAttr(
            Router.Attrs.HANDLER_DEF,
            createHandlerDef(getClass().getClassLoader(), APPLICANT_ROUTE_PATTERN));
  }

  private Request tiRequest(long applicantId, long programId) {
    return fakeRequestBuilder()
        .location(
            "POST",
            "/applicants/"
                + applicantId
                + "/programs/"
                + programId
                + "/blocks/1/hx/selectFileForUpload")
        .build()
        .addAttr(
            Router.Attrs.HANDLER_DEF,
            createHandlerDef(getClass().getClassLoader(), TI_ROUTE_PATTERN));
  }

  private Result call(Request request) {
    return action.call(request).toCompletableFuture().join();
  }

  private void assertServed(Request request) {
    assertThat(call(request).status()).isEqualTo(OK);
  }

  private void assertRejected(Request request) {
    assertThat(call(request).status()).isEqualTo(UNAUTHORIZED);
    verifyNoInteractions(delegate);
  }

  private static AccountModel accountInGroup(long groupId) {
    TrustedIntermediaryGroupModel group = new TrustedIntermediaryGroupModel("group", "description");
    group.id = groupId;
    AccountModel account = new AccountModel();
    account.setMemberOfGroup(group);
    return account;
  }

  @Test
  public void call_publicProgram_authorized() {
    assertServed(applicantRequest(activeProgram(DisplayMode.PUBLIC).id));
  }

  @Test
  public void call_hiddenInIndexProgram_authorized() {
    assertServed(applicantRequest(activeProgram(DisplayMode.HIDDEN_IN_INDEX).id));
  }

  @Test
  public void call_programIsNotFound_leavesItToTheController() {
    assertServed(applicantRequest(987654L));
  }

  @Test
  public void call_draftProgram_notAdmin_unauthorized() {
    ProgramModel draft = ProgramBuilder.newDraftProgram(PROGRAM_NAME).build();

    assertRejected(applicantRequest(draft.id));
  }

  @Test
  public void call_tiOnlyProgram_notTi_unauthorized() {
    assertRejected(applicantRequest(activeProgram(DisplayMode.TI_ONLY).id));
  }

  @Test
  public void call_tiOnlyProgram_ti_authorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    when(profile.isTrustedIntermediary()).thenReturn(true);

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_tiOnlyProgram_civiFormAdmin_authorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    when(profile.isCiviFormAdmin()).thenReturn(true);

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_tiOnlyProgram_applicantWithDraftApplication_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    resourceCreator.insertApplication(signedInApplicant, program, LifecycleStage.DRAFT);

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_tiOnlyProgram_applicantWithSubmittedApplication_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    resourceCreator.insertApplication(signedInApplicant, program, LifecycleStage.ACTIVE);

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_tiOnlyProgram_programAdminOfTheProgram_authorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    Request request = applicantRequest(program.id);
    when(profile.isProgramAdmin()).thenReturn(true);
    when(profile.checkProgramAuthorization(PROGRAM_NAME, request))
        .thenReturn(CompletableFuture.completedFuture(null));

    assertServed(request);
  }

  @Test
  public void call_tiOnlyProgram_programAdminOfAnotherProgram_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.TI_ONLY);
    when(profile.isProgramAdmin()).thenReturn(true);
    when(profile.checkProgramAuthorization(any(), any()))
        .thenReturn(
            CompletableFuture.failedFuture(new CompletionException(new SecurityException())));

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_selectTiProgram_tiOnTheList_authorized() {
    ProgramModel program = activeProgram(DisplayMode.SELECT_TI, new ProgramAcls(Set.of(3L)));
    when(profile.isTrustedIntermediary()).thenReturn(true);
    when(profile.getAccountSync()).thenReturn(accountInGroup(3L));

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_selectTiProgram_tiNotOnTheList_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.SELECT_TI, new ProgramAcls(Set.of(3L)));
    when(profile.isTrustedIntermediary()).thenReturn(true);
    when(profile.getAccountSync()).thenReturn(accountInGroup(4L));

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_selectTiProgram_notTi_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.SELECT_TI, new ProgramAcls(Set.of(3L)));

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_selectTiProgram_tiNotOnTheListActingForClientWithApplication_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.SELECT_TI, new ProgramAcls(Set.of(3L)));
    ApplicantModel client = insertApplicant();
    resourceCreator.insertApplication(client, program, LifecycleStage.ACTIVE);
    when(profile.isTrustedIntermediary()).thenReturn(true);
    when(profile.getAccountSync()).thenReturn(accountInGroup(4L));

    assertRejected(tiRequest(client.id, program.id));
  }

  @Test
  public void call_disabledProgram_applicant_unauthorized() {
    assertRejected(applicantRequest(activeProgram(DisplayMode.DISABLED).id));
  }

  @Test
  public void call_disabledProgram_ti_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.DISABLED);
    when(profile.isTrustedIntermediary()).thenReturn(true);

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_disabledProgram_programAdminOfTheProgram_authorized() {
    ProgramModel program = activeProgram(DisplayMode.DISABLED);
    Request request = applicantRequest(program.id);
    when(profile.isProgramAdmin()).thenReturn(true);
    when(profile.checkProgramAuthorization(PROGRAM_NAME, request))
        .thenReturn(CompletableFuture.completedFuture(null));

    assertServed(request);
  }

  @Test
  public void call_disabledProgram_programAdminOfAnotherProgram_unauthorized() {
    ProgramModel program = activeProgram(DisplayMode.DISABLED);
    when(profile.isProgramAdmin()).thenReturn(true);
    when(profile.checkProgramAuthorization(any(), any()))
        .thenReturn(
            CompletableFuture.failedFuture(new CompletionException(new SecurityException())));

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_disabledProgram_civiFormAdmin_authorized() {
    ProgramModel program = activeProgram(DisplayMode.DISABLED);
    when(profile.isCiviFormAdmin()).thenReturn(true);

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_olderPublicVersionOfTiOnlyProgram_notTi_unauthorized() {
    ProgramModel olderVersion = ProgramBuilder.newObsoleteProgram(PROGRAM_NAME).build();
    activeProgram(DisplayMode.TI_ONLY);

    assertRejected(applicantRequest(olderVersion.id));
  }

  private ProgramModel loginOnlyProgram() {
    return ProgramBuilder.newActiveProgram(PROGRAM_NAME, DisplayMode.PUBLIC)
        .withLoginOnly(true)
        .build();
  }

  @Test
  public void call_loginOnlyProgram_guest_unauthorized() {
    assertRejected(applicantRequest(loginOnlyProgram().id));
  }

  @Test
  public void call_loginOnlyProgram_guestWithAnApplicationStartedEarlier_unauthorized() {
    ProgramModel program = loginOnlyProgram();
    resourceCreator.insertApplication(signedInApplicant, program, LifecycleStage.DRAFT);

    assertRejected(applicantRequest(program.id));
  }

  @Test
  public void call_loginOnlyProgram_applicantWithAnAccount_authorized() {
    ProgramModel program = loginOnlyProgram();
    signedInApplicant.getAccount().setAuthorityId("authority-id").save();

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_loginOnlyProgram_clientCreatedByATi_authorized() {
    ProgramModel program = loginOnlyProgram();
    signedInApplicant
        .getAccount()
        .setManagedByGroup(resourceCreator.insertTiGroup("ti-group"))
        .save();

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_loginOnlyProgram_tiActingForAGuestClient_authorized() {
    ProgramModel program = loginOnlyProgram();
    ApplicantModel client = insertApplicant();
    when(profile.isTrustedIntermediary()).thenReturn(true);

    assertServed(tiRequest(client.id, program.id));
  }

  @Test
  public void call_loginOnlyProgram_civiFormAdmin_authorized() {
    ProgramModel program = loginOnlyProgram();
    when(profile.isCiviFormAdmin()).thenReturn(true);

    assertServed(applicantRequest(program.id));
  }

  @Test
  public void call_loginOnlyProgram_noApplicant_unauthorized() {
    ProgramModel program = loginOnlyProgram();
    when(profileUtils.getApplicantId(any(Request.class))).thenReturn(Optional.empty());

    assertRejected(applicantRequest(program.id));
  }
}
