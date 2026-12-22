package controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static play.inject.Bindings.bind;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.mvc.Http.Status.UNAUTHORIZED;
import static support.FakeRequestBuilder.fakeRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import models.ApplicantModel;
import models.ProgramModel;
import models.StoredFileModel;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.Mockito;
import play.mvc.Http.Request;
import play.mvc.Result;
import services.settings.SettingsManifest;
import support.ProgramBuilder;

public final class FileControllerTest extends WithMockedProfiles {

  private static final SettingsManifest mockSettingsManifest = Mockito.mock(SettingsManifest.class);

  private FileController controller;
  private final Request request = fakeRequest();

  @BeforeClass
  public static void setupClass() {
    when(mockSettingsManifest.getClientIpType()).thenReturn(Optional.of("FORWARDED"));
    setupInjectorWithExtraBinding(bind(SettingsManifest.class).toInstance(mockSettingsManifest));
  }

  @Before
  public void setUp() {
    resetDatabase();
    Mockito.reset(mockSettingsManifest);
    when(mockSettingsManifest.getClientIpType()).thenReturn(Optional.of("FORWARDED"));
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(false);
    controller = instanceOf(FileController.class);
  }

  @Test
  public void show_fileKey_differentApplicant_unauthorized() {
    // Applicant that is authorized per create helper.
    ApplicantModel applicant = createApplicantWithMockedProfile();
    String fileKey = createFakeFileKey(applicant.id, /* programId= */ 1L);
    Result result =
        controller.show(request, applicant.id + 1, fileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void show_fileKey_forDifferentApplicant_notFound() {
    // Applicant that is authorized per create helper.
    ApplicantModel applicant = createApplicantWithMockedProfile();
    String anothersFileKey = createFakeFileKey(applicant.id + 1, /* programId= */ 1L);
    Result result =
        controller.show(request, applicant.id, anothersFileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void show_fileKey_matchesApplicant_success() {
    // Applicant that is authorized per create helper.
    ApplicantModel applicant = createApplicantWithMockedProfile();
    String fileKey = createFakeFileKey(applicant.id, /* programId= */ 1L);
    Result result = controller.show(request, applicant.id, fileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  @Test
  public void show_fileKey_TIManagedApplicant_success() {
    ApplicantModel managedApplicant = createApplicant();
    createTIWithMockedProfile(managedApplicant);
    String fileKey = createFakeFileKey(managedApplicant.id, 1L);
    Result result =
        controller.show(request, managedApplicant.id, fileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  // Applicant ACL is additive to the file key "acl", so we can only test for the additive cases and
  // not the ones that would not allow access. Those tests are done at the StoredFileAcls test
  // level.
  @Test
  public void show_applicantAcl_differentApplicantAcled_success() {
    // Applicant that is authorized per create helper.
    ApplicantModel applicant = createApplicantWithMockedProfile();
    String anothersFileKey = createFakeFileKey(applicant.id + 1, /* programId= */ 1L);
    Result result =
        controller.show(request, applicant.id, anothersFileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(NOT_FOUND);

    // Add the Applicant Id Acl.
    createStoredFileWithApplicantAccess(anothersFileKey, applicant.id);
    result = controller.show(request, applicant.id, anothersFileKey).toCompletableFuture().join();
    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  @Test
  public void adminShow_programAdmin_invalidProgram_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    String fileKey = createFakeFileKey(1L, program.id);
    Result result = controller.adminShow(request, program.id + 1, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void adminShow_globalAdmin_invalidProgram_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    Result result = controller.adminShow(request, program.id + 1, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void adminShow_programAdmin_differentProgram_unauthorized() {
    ProgramModel programOne = ProgramBuilder.newDraftProgram("one").build();
    ProgramModel programTwo = ProgramBuilder.newDraftProgram("two").build();
    createProgramAdminWithMockedProfile(programOne);
    String fileKey = createFakeFileKey(1L, programTwo.id);
    createStoredFileWithProgramAccess(fileKey, programTwo);

    Result result = controller.adminShow(request, programTwo.id, fileKey);
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void adminShow_programAdmin_differentFileKey_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    String fileKey = createFakeFileKey(1L, program.id + 1);
    createStoredFileWithProgramAccess(createFakeFileKey(1L, program.id), program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void adminShow_globalAdminWithPrivileges_differentFileKey_notFound() {
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(true);
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id + 1);
    createStoredFileWithProgramAccess(createFakeFileKey(1L, program.id), program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void adminShow_globalAdmin_unauthorized() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void adminShow_globalAdminWhenNoProgramAdmin_unauthorized() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void adminShow_programAdmin_success() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  @Test
  public void adminShow_globalAdminWithPrivileges_success() {
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(true);
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);

    Result result = controller.adminShow(request, program.id, fileKey);
    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  @Test
  public void acledAdminShow_programAdmin_differentProgram_unauthorized() {
    ProgramModel programOne = ProgramBuilder.newDraftProgram("one").build();
    ProgramModel programTwo = ProgramBuilder.newDraftProgram("two").build();
    createProgramAdminWithMockedProfile(programOne);
    String programTwoFileKey = createFakeFileKey(1L, programTwo.id);
    createStoredFileWithProgramAccess(createFakeFileKey(1L, programOne.id), programOne);
    createStoredFileWithProgramAccess(programTwoFileKey, programTwo);

    Result result = controller.acledAdminShow(request, programTwoFileKey);
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void acledAdminShow_programAdmin_differentFileKey_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    createStoredFileWithProgramAccess(createFakeFileKey(1L, program.id), program);

    String fileKey = createFakeFileKey(1L, program.id + 1);
    Result result = controller.acledAdminShow(request, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void acledAdminShow_globalAdminWithPrivileges_differentFileKey_notFound() {
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(true);
    createGlobalAdminWithMockedProfile();
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createStoredFileWithProgramAccess(createFakeFileKey(1L, program.id), program);

    String fileKey = createFakeFileKey(1L, program.id + 1);
    Result result = controller.acledAdminShow(request, fileKey);
    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void acledAdminShow_globalAdminWithoutPrivileges_unauthorized() {
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(false);
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);

    Result result = controller.acledAdminShow(request, fileKey);
    assertThat(result.status()).isEqualTo(UNAUTHORIZED);
  }

  @Test
  public void acledAdminShow_globalAdminWithPrivileges_success() {
    when(mockSettingsManifest.getAllowCiviformAdminAccessPrograms(request)).thenReturn(true);
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createGlobalAdminWithMockedProfile();
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);
    String encodedFileKey = encodeFakeFileKey(fileKey);

    Result result = controller.acledAdminShow(request, encodedFileKey);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  @Test
  public void acledAdminShow_programAdmin_success() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    createProgramAdminWithMockedProfile(program);
    String fileKey = createFakeFileKey(1L, program.id);
    createStoredFileWithProgramAccess(fileKey, program);
    String encodedFileKey = encodeFakeFileKey(fileKey);

    Result result = controller.acledAdminShow(request, encodedFileKey);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
  }

  private String createFakeFileKey(long applicantId, long programId) {
    return String.format("applicant-%d/program-%d/block-0", applicantId, programId);
  }

  private String encodeFakeFileKey(String fileKey) {
    return URLEncoder.encode(fileKey, StandardCharsets.UTF_8);
  }

  private void createStoredFileWithProgramAccess(String fileKey, ProgramModel program) {
    var file = new StoredFileModel().setName(fileKey);
    file.getAcls().addProgramToReaders(program.getProgramDefinition());
    file.save();
  }

  private void createStoredFileWithApplicantAccess(String fileKey, long applicantId) {
    var file = new StoredFileModel().setName(fileKey);
    file.getAcls().addApplicantToReaders(applicantId);
    file.save();
  }
}
