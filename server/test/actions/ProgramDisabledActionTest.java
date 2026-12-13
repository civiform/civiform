package actions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static support.FakeRequestBuilder.createHandlerDef;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.ProgramAccessChecks;
import auth.ProgramAcls;
import com.google.common.collect.ImmutableList;
import controllers.FlashKey;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import models.ApplicationStep;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramModel;
import models.VersionModel;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import play.mvc.Action;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.routing.Router;
import repository.ResetPostgres;
import repository.VersionRepository;
import services.LocalizedStrings;
import services.program.BlockDefinition;
import services.program.ProgramType;

public final class ProgramDisabledActionTest extends ResetPostgres {
  private ProgramModel createProgram(DisplayMode displayMode, LifecycleStage lifecycleStage) {
    BlockDefinition emptyFirstBlock =
        BlockDefinition.builder()
            .setId(1)
            .setName("Screen 1")
            .setDescription("Screen 1 description")
            .setLocalizedName(LocalizedStrings.withDefaultValue("Screen 1"))
            .setLocalizedDescription(LocalizedStrings.withDefaultValue("Screen 1 description"))
            .build();

    VersionRepository versionRepository = instanceOf(VersionRepository.class);
    VersionModel version =
        lifecycleStage == LifecycleStage.DRAFT
            ? versionRepository.getDraftVersionOrCreate()
            : versionRepository.getActiveVersion();

    ProgramModel program =
        new ProgramModel(
            /* adminName */ String.format("%s-program1", displayMode),
            /* adminDescription */ "admin-description",
            /* defaultDisplayName */ "admin-name",
            /* defaultDisplayDescription */ "description",
            /* defaultShortDescription */ "short description",
            /* defaultConfirmationMessage */ "",
            /* externalLink */ "",
            /* displayMode */ displayMode.getValue(),
            /* notificationPreferences */ ImmutableList.of(),
            /* blockDefinitions */ ImmutableList.of(emptyFirstBlock),
            /* associatedVersion */ version,
            /* programType */ ProgramType.DEFAULT,
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            /* ProgramAcls */ new ProgramAcls(),
            /* categories */ ImmutableList.of(),
            /* applicationSteps */ ImmutableList.of(new ApplicationStep("title", "description")));
    program.save();

    return program;
  }

  @Test
  public void testProgramSlugIsNotAvailable() {
    Request request = fakeRequestBuilder().build();

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    // Set up a mock for the delegate action
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class))).thenReturn(CompletableFuture.completedFuture(null));
    action.delegate = delegateMock;
    Result result = action.call(request).toCompletableFuture().join();

    // Verify that the delegate action was called
    assertNull(result);
  }

  @Test
  public void testProgramOnlyHasDraftVersion() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.DRAFT);

    Request request =
        fakeRequestBuilder()
            .flash(Map.of(FlashKey.REDIRECTED_FROM_PROGRAM_SLUG, program.getSlug()))
            .build();

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    // Set up a mock for the delegate action
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class))).thenReturn(CompletableFuture.completedFuture(null));
    action.delegate = delegateMock;
    Result result = action.call(request).toCompletableFuture().join();

    // Verify that the delegate action was called
    assertNull(result);
  }

  @Test
  public void testDisabledProgramFromFlashKey() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.ACTIVE);

    Request request =
        fakeRequestBuilder()
            .flash(Map.of(FlashKey.REDIRECTED_FROM_PROGRAM_SLUG, program.getSlug()))
            .build();

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    Result result = action.call(request).toCompletableFuture().join();
    assertEquals(
        result.redirectLocation().get(),
        controllers.applicant.routes.ApplicantProgramsController.showInfoDisabledProgram(
                program.getSlug())
            .url());
  }

  @Test
  public void testDisabledProgramFromUriPathProgramId() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.ACTIVE);

    var routePattern =
        "/programs/$programId<[^/]+>/applicant/$applicantId<[^/]+>/blocks/$blockId<[^/]+>/edit";
    var path = String.format("/programs/%d/applicant/a/blocks/2/edit", program.id);

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    Result result = action.call(request).toCompletableFuture().join();
    assertEquals(
        result.redirectLocation().get(),
        controllers.applicant.routes.ApplicantProgramsController.showInfoDisabledProgram(
                program.getSlug())
            .url());
  }

  @Test
  public void testDisabledProgramFromUriPathProgramParamWithProgramId() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.ACTIVE);

    var routePattern = "/programs/$programParam<[^/]+>/edit";
    var path = String.format("/programs/%d/edit", program.id);

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    Result result = action.call(request).toCompletableFuture().join();
    assertEquals(
        result.redirectLocation().get(),
        controllers.applicant.routes.ApplicantProgramsController.showInfoDisabledProgram(
                program.getSlug())
            .url());
  }

  @Test
  public void testDisabledProgramFromUriPathProgramParamWithProgramSlug() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.ACTIVE);

    var routePattern = "/programs/$programParam<[^/]+>/edit";
    var path = String.format("/programs/%s/edit", program.getSlug());

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    Result result = action.call(request).toCompletableFuture().join();
    assertEquals(
        result.redirectLocation().get(),
        controllers.applicant.routes.ApplicantProgramsController.showInfoDisabledProgram(
                program.getSlug())
            .url());
  }

  @Test
  public void testNonDisabledProgramFromFlashKey() {
    ProgramModel program = createProgram(DisplayMode.PUBLIC, LifecycleStage.ACTIVE);

    Request request =
        fakeRequestBuilder()
            .flash(Map.of(FlashKey.REDIRECTED_FROM_PROGRAM_SLUG, program.getSlug()))
            .build();

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);

    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class))).thenReturn(CompletableFuture.completedFuture(null));
    action.delegate = delegateMock;

    Result result = action.call(request).toCompletableFuture().join();

    assertNull(result);
  }

  @Test
  public void testDraftOnlyProgramFromUriPathProgramParam_delegatesOffDatabaseDispatcher() {
    ProgramModel program = createProgram(DisplayMode.DISABLED, LifecycleStage.DRAFT);

    var routePattern = "/programs/$programParam<[^/]+>/edit";
    var path = String.format("/programs/%s/edit", program.getSlug());

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);
    AtomicReference<String> delegateThreadName = new AtomicReference<>();
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class)))
        .thenAnswer(
            invocation -> {
              delegateThreadName.set(Thread.currentThread().getName());
              return CompletableFuture.completedFuture(null);
            });
    action.delegate = delegateMock;

    Result result = action.call(request).toCompletableFuture().join();

    assertNull(result);
    assertThat(delegateThreadName.get()).isNotNull().doesNotContain("database.dispatcher");
  }

  @Test
  public void testMissingProgramIdFromUriPath_delegatesOffDatabaseDispatcher() {
    var routePattern =
        "/programs/$programId<[^/]+>/applicant/$applicantId<[^/]+>/blocks/$blockId<[^/]+>/edit";
    var path = "/programs/999999/applicant/a/blocks/2/edit";

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);
    AtomicReference<String> delegateThreadName = new AtomicReference<>();
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class)))
        .thenAnswer(
            invocation -> {
              delegateThreadName.set(Thread.currentThread().getName());
              return CompletableFuture.completedFuture(null);
            });
    action.delegate = delegateMock;

    Result result = action.call(request).toCompletableFuture().join();

    assertNull(result);
    assertThat(delegateThreadName.get()).isNotNull().doesNotContain("database.dispatcher");
  }

  @Test
  public void testNonDisabledProgramFromUriPathProgramId_delegatesOffDatabaseDispatcher() {
    ProgramModel program = createProgram(DisplayMode.PUBLIC, LifecycleStage.ACTIVE);

    var routePattern =
        "/programs/$programId<[^/]+>/applicant/$applicantId<[^/]+>/blocks/$blockId<[^/]+>/edit";
    var path = String.format("/programs/%d/applicant/a/blocks/2/edit", program.id);

    Request request =
        fakeRequestBuilder()
            .location("GET", path)
            .build()
            .addAttr(
                Router.Attrs.HANDLER_DEF,
                createHandlerDef(getClass().getClassLoader(), routePattern));

    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);
    AtomicReference<String> delegateThreadName = new AtomicReference<>();
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class)))
        .thenAnswer(
            invocation -> {
              delegateThreadName.set(Thread.currentThread().getName());
              return CompletableFuture.completedFuture(null);
            });
    action.delegate = delegateMock;

    Result result = action.call(request).toCompletableFuture().join();

    assertNull(result);
    assertThat(delegateThreadName.get()).isNotNull().doesNotContain("database.dispatcher");
  }

  @Test
  public void testNonDisabledProgram_handsTheActiveProgramToTheDelegate() {
    ProgramModel program = createProgram(DisplayMode.PUBLIC, LifecycleStage.ACTIVE);
    Request request =
        fakeRequestBuilder()
            .flash(Map.of(FlashKey.REDIRECTED_FROM_PROGRAM_SLUG, program.getSlug()))
            .build();
    ProgramDisabledAction action = instanceOf(ProgramDisabledAction.class);
    Action.Simple delegateMock = mock(Action.Simple.class);
    when(delegateMock.call(any(Request.class))).thenReturn(CompletableFuture.completedFuture(null));
    action.delegate = delegateMock;

    action.call(request).toCompletableFuture().join();

    ArgumentCaptor<Request> delegateRequest = ArgumentCaptor.forClass(Request.class);
    verify(delegateMock).call(delegateRequest.capture());
    assertThat(
            delegateRequest
                .getValue()
                .attrs()
                .getOptional(ProgramAccessChecks.ACTIVE_PROGRAM_DEFINITION))
        .hasValueSatisfying(
            programDefinition ->
                assertThat(programDefinition.adminName())
                    .isEqualTo(program.getProgramDefinition().adminName()));
  }
}
