package controllers.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static play.mvc.Http.Status.BAD_REQUEST;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.stubMessagesApi;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import com.google.common.collect.ImmutableMap;
import java.util.Locale;
import models.LifecycleStage;
import models.ProgramModel;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http.Request;
import play.mvc.Result;
import repository.ResetPostgres;
import services.LocalizedStrings;
import services.program.BlockDefinition;
import services.program.InvalidQuestionPositionException;
import services.program.ProgramBlockDefinitionNotFoundException;
import services.program.ProgramDefinition;
import services.program.ProgramNotFoundException;
import services.program.ProgramQuestionDefinition;
import services.program.ProgramService;
import services.question.QuestionService;
import services.question.exceptions.InvalidUpdateException;
import services.question.exceptions.UnsupportedQuestionTypeException;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.TextQuestionDefinition;
import support.ProgramBuilder;
import views.admin.programs.ProgramBlocksView;

public final class AdminProgramBlockQuestionsControllerTest extends ResetPostgres {

  private AdminProgramBlockQuestionsController controller;
  private ProgramService programService;
  private QuestionService questionService;

  @Before
  public void setUp() {
    controller = instanceOf(AdminProgramBlockQuestionsController.class);
    programService = instanceOf(ProgramService.class);
    questionService = instanceOf(QuestionService.class);
  }

  @Test
  public void create_addOldRevisionAddsLatestRevision() throws UnsupportedQuestionTypeException {
    // Setup.
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    Long activeId = nameQuestion.getId();
    Long draftId = activeId + 100000;
    QuestionDefinition toUpdate =
        new QuestionDefinitionBuilder(nameQuestion)
            .setId(draftId)
            .setQuestionText(LocalizedStrings.withDefaultValue("draft version"))
            .build();
    testQuestionBank.maybeSave(toUpdate, LifecycleStage.DRAFT);
    ProgramBuilder programBuilder = ProgramBuilder.newDraftProgram();
    ProgramModel program = programBuilder.withBlock("block1").build();

    // Execute.
    Request request =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.create(program.id, 1))
            .langCookie(Locale.forLanguageTag("es-US"), stubMessagesApi())
            .bodyForm(ImmutableMap.of("question-", activeId.toString()))
            .build();
    Result result = controller.create(request, program.id, 1);

    // Verify.
    assertThat(result.status()).withFailMessage(contentAsString(result)).isEqualTo(SEE_OTHER);
    program.refresh();
    assertThat(program.getProgramDefinition().hasQuestion(toUpdate)).isTrue();
    assertThat(program.getProgramDefinition().hasQuestion(nameQuestion)).isFalse();
  }

  @Test
  public void create_addEnumeratorWithInitialQuestion_addsInitialQuestionToBlock()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    var enumeratorQuestionModel =
        testQuestionBank.enumeratorWithInitialQuestionApplicantHouseholdMembers();
    long enumeratorId = enumeratorQuestionModel.id;
    long initialQuestionId =
        enumeratorQuestionModel
            .getQuestionDefinition()
            .getEnumeratorInitialQuestionId()
            .orElseThrow();

    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    // Execute. Submit only the enumerator question to the block.
    Request request =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.create(program.id, 1))
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(ImmutableMap.of("question-", String.valueOf(enumeratorId)))
            .build();
    Result result = controller.create(request, program.id, 1);

    // Verify.
    assertThat(result.status()).withFailMessage(contentAsString(result)).isEqualTo(SEE_OTHER);
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(1L);
    assertThat(blockAfter.programQuestionDefinitions().stream().map(ProgramQuestionDefinition::id))
        .containsExactly(enumeratorId, initialQuestionId);
  }

  @Test
  public void hxCreateEnumerator_addsNewEnumeratorQuestionToBlock()
      throws ProgramBlockDefinitionNotFoundException {
    QuestionDefinition initialQuestion =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramBuilder programBuilder = ProgramBuilder.newDraftProgram();
    ProgramModel program = programBuilder.withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    "initialQuestionId", String.valueOf(initialQuestion.getId())))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);

    assertThat(contentAsString(result)).contains("id=\"repeated-set-question-section-heading\"");
    assertThat(contentAsString(result))
        .contains("data-testid=\"question-admin-name-pets enumerator\"");
  }

  @Test
  public void hxCreateEnumerator_withExistingInitialQuestion_createsCopyAndAddsBothToBlock()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    QuestionDefinition initialQuestion =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    "initialQuestionId", String.valueOf(initialQuestion.getId())))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);

    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(1L);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(2);
    QuestionDefinition enumeratorOnBlock =
        blockAfter.programQuestionDefinitions().get(0).getQuestionDefinition();
    QuestionDefinition initialOnBlock =
        blockAfter.programQuestionDefinitions().get(1).getQuestionDefinition();
    assertThat(enumeratorOnBlock.isEnumerator()).isTrue();
    // A copy of the initial question was created with the list set name as a suffix.
    assertThat(initialOnBlock.getName())
        .isEqualTo(String.format("%s (pets enumerator)", initialQuestion.getName()));
    assertThat(initialOnBlock.getEnumeratorId()).contains(enumeratorOnBlock.getId());
    // The enumerator links to the persisted initial question copy.
    assertThat(enumeratorOnBlock.getEnumeratorInitialQuestionId()).contains(initialOnBlock.getId());
  }

  @Test
  public void hxCreateEnumerator_withNewlyCreatedInitialQuestion_updatesInPlaceAndAddsBothToBlock()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    // Mimic a question just created via the "Create new question" flow — a draft that hasn't
    // been attached to any enumerator yet.
    QuestionDefinition initialQuestion =
        testQuestionBank
            .maybeSave(
                new TextQuestionDefinition(
                    QuestionDefinitionConfig.builder()
                        .setName("newly-created-initial-question")
                        .setDescription("desc")
                        .setQuestionText(LocalizedStrings.of(Locale.US, "?"))
                        .build()),
                LifecycleStage.DRAFT)
            .getQuestionDefinition();
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    "initialQuestionId", String.valueOf(initialQuestion.getId()),
                    "initialQuestionWasNewlyCreated", "true"))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);

    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(1L);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(2);
    QuestionDefinition enumeratorOnBlock =
        blockAfter.programQuestionDefinitions().get(0).getQuestionDefinition();
    QuestionDefinition initialOnBlock =
        blockAfter.programQuestionDefinitions().get(1).getQuestionDefinition();
    assertThat(enumeratorOnBlock.isEnumerator()).isTrue();
    // Update-in-place: same id, no list set suffix on the name.
    assertThat(initialOnBlock.getId()).isEqualTo(initialQuestion.getId());
    assertThat(initialOnBlock.getName()).isEqualTo(initialQuestion.getName());
    assertThat(initialOnBlock.getEnumeratorId()).contains(enumeratorOnBlock.getId());
    assertThat(enumeratorOnBlock.getEnumeratorInitialQuestionId()).contains(initialOnBlock.getId());
  }

  @Test
  public void hxCreateEnumerator_onNestedBlock_setsEnumeratorIdToParentEnumerator()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    QuestionDefinition initialQuestion =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionModel parentEnumerator = testQuestionBank.enumeratorApplicantHouseholdMembers();
    ProgramModel program =
        ProgramBuilder.newDraftProgram().withBlock().withRequiredQuestion(parentEnumerator).build();
    long nestedBlockId =
        programService
            .addNestedRepeatedSetToProgram(
                program.id,
                /* parentEnumeratorBlockId= */ 1L,
                /* enumeratorImprovementsEnabled= */ true)
            .getResult()
            .maybeAddedBlock()
            .orElseThrow()
            .id();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Jobs",
                    "questionName", "jobs enumerator",
                    // No "$this", which the new flow doesn't require.
                    "questionText", "List the jobs.",
                    "questionHelpText", "help text",
                    "initialQuestionId", String.valueOf(initialQuestion.getId())))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, nestedBlockId);

    assertThat(result.status()).withFailMessage(contentAsString(result)).isEqualTo(OK);
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(nestedBlockId);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(2);
    QuestionDefinition enumeratorOnBlock =
        blockAfter.programQuestionDefinitions().get(0).getQuestionDefinition();
    QuestionDefinition initialOnBlock =
        blockAfter.programQuestionDefinitions().get(1).getQuestionDefinition();
    assertThat(enumeratorOnBlock.isEnumerator()).isTrue();
    assertThat(enumeratorOnBlock.getEnumeratorId()).contains(parentEnumerator.id);
    assertThat(initialOnBlock.getEnumeratorId()).contains(enumeratorOnBlock.getId());
  }

  @Test
  public void hxCreateEnumerator_withUnknownInitialQuestionId_returnsErrorMessage() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    "initialQuestionId", "99999"))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Initial question not found");
  }

  @Test
  public void hxCreateEnumerator_withArchivedInitialQuestion_returnsErrorMessage()
      throws InvalidUpdateException,
          ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException {
    QuestionDefinition initialQuestion =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    // Archiving tombstones the question's name on the draft version.
    questionService.archiveQuestion(initialQuestion.getId());
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    "initialQuestionId", String.valueOf(initialQuestion.getId())))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Initial question has been archived");
    // The controller bails before creating the enumerator question or touching the block.
    assertThat(
            questionService.getReadOnlyQuestionServiceSync().getAllQuestions().stream()
                .map(QuestionDefinition::getName))
        .doesNotContain("pets enumerator");
    assertThat(
            programService
                .getFullProgramDefinition(program.id)
                .getBlockDefinition(1L)
                .programQuestionDefinitions())
        .isEmpty();
  }

  @Test
  public void hxCreateEnumerator_withOldRevisionInitialQuestionId_usesLatestRevision()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          UnsupportedQuestionTypeException {
    // The admin's browser may hold a stale id. The controller resolves it to the latest revision
    // rather than using the id verbatim.
    QuestionDefinition activeQuestion =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition draftRevision =
        new QuestionDefinitionBuilder(activeQuestion)
            .setId(activeQuestion.getId() + 100000)
            .setQuestionText(LocalizedStrings.withDefaultValue("draft version"))
            .build();
    testQuestionBank.maybeSave(draftRevision, LifecycleStage.DRAFT);
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionText", "List your pets.",
                    "questionHelpText", "help text",
                    // Submit the *active* (stale) id.
                    "initialQuestionId", String.valueOf(activeQuestion.getId())))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).withFailMessage(contentAsString(result)).isEqualTo(OK);
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(1L);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(2);
    QuestionDefinition initialOnBlock =
        blockAfter.programQuestionDefinitions().get(1).getQuestionDefinition();
    // The question is a copy so we can't check the ID; instead check the
    // draft text.
    assertThat(initialOnBlock.getQuestionText().getDefault()).isEqualTo("draft version");
  }

  @Test
  public void hxCreateEnumerator_withIncompleteForm_returnsEnumeratorFormWithErrorMessage()
      throws ProgramBlockDefinitionNotFoundException {

    ProgramBuilder programBuilder = ProgramBuilder.newDraftProgram();
    ProgramModel program = programBuilder.withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                // Missing questionText and initialQuestionId
                ImmutableMap.of(
                    "entityType", "Pets",
                    "questionName", "pets enumerator",
                    "questionHelpText", "help text"))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains("<div id=\"enumerator-setup\" class=\"maxw-mobile-lg\">");
    assertThat(contentAsString(result))
        .contains("Error: Enter prompt text. Please add an initial question.");
  }

  @Test
  public void hxCreateEnumerator_onNestedBlockWithoutInitialQuestion_doesNotRequireThis()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .build();
    long nestedBlockId =
        programService
            .addNestedRepeatedSetToProgram(
                program.id,
                /* parentEnumeratorBlockId= */ 1L,
                /* enumeratorImprovementsEnabled= */ true)
            .getResult()
            .maybeAddedBlock()
            .orElseThrow()
            .id();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                // Missing initialQuestionId, and no "$this" in the question text.
                ImmutableMap.of(
                    "entityType", "Jobs",
                    "questionName", "jobs enumerator",
                    "questionText", "List the jobs.",
                    "questionHelpText", "help text"))
            .build();

    Result result = controller.hxCreateEnumerator(request, program.id, nestedBlockId);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).contains("Error: Please add an initial question.");
    assertThat(contentAsString(result)).doesNotContain("Repeated questions must reference");
  }

  @Test
  public void hxSelectInitialQuestion_returnsSlotFragmentAndCloseTrigger() {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    // The initial question card
    assertThat(contentAsString(result))
        .contains("<div data-testid=\"question-admin-name-" + nameQuestion.getName());
    assertThat(contentAsString(result))
        .contains(
            """
            <input type="hidden" name="initialQuestionId" value="%s">\
            """
                .formatted(nameQuestion.getId()));
    assertThat(result.header("HX-Trigger-After-Swap")).hasValue("closeQuestionBank");
  }

  @Test
  public void hxSelectInitialQuestion_doesNotAddQuestionToBlock()
      throws ProgramBlockDefinitionNotFoundException {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    program.refresh();
    BlockDefinition blockAfter = program.getProgramDefinition().getBlockDefinition(1L);
    assertThat(blockAfter.programQuestionDefinitions()).isEmpty();
  }

  @Test
  public void hxSelectInitialQuestion_onLegacyEnumeratorBlock_onlyStagesTheSelection()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains(
            """
            <input type="hidden" name="initialQuestionId" value="%s">\
            """
                .formatted(nameQuestion.getId()));
    assertThat(result.header("HX-Trigger-After-Swap")).hasValue("closeQuestionBank");
    // Nothing is saved: the block still holds only the enumerator question, and the enumerator
    // still has no initial question.
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(blockId);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(1);
    assertThat(blockAfter.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId())
        .isEmpty();
  }

  @Test
  public void hxBackfillInitialQuestion_attachesInitialQuestionToEnumeratorAndBlock()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ true), program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    // The bank is already closed when Save can be clicked, so there is nothing to close.
    assertThat(result.header("HX-Trigger")).isEmpty();
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(blockId);
    // The enumerator and its new initial question are both on the block.
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(2);
    QuestionDefinition enumeratorAfter = blockAfter.getEnumeratorQuestionDefinition();
    long initialQuestionId = enumeratorAfter.getEnumeratorInitialQuestionId().orElseThrow();
    QuestionDefinition initialQuestion =
        blockAfter.getQuestionDefinitions().stream()
            .filter(q -> q.getId() == initialQuestionId)
            .findFirst()
            .orElseThrow();
    // The initial question is a copy that repeats under the enumerator.
    assertThat(initialQuestion.getEnumeratorId()).hasValue(enumeratorAfter.getId());
    assertThat(initialQuestion.getName()).isNotEqualTo(nameQuestion.getName());
  }

  @Test
  public void hxBackfillInitialQuestion_withQuestionUsedElsewhere_savesCopyAndKeepsOriginal()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .withBlock()
            .withRequiredQuestionDefinition(nameQuestion)
            .build();
    long enumeratorBlockId = program.getProgramDefinition().blockDefinitions().get(0).id();
    long otherBlockId = program.getProgramDefinition().blockDefinitions().get(1).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ true),
            program.id,
            enumeratorBlockId);

    assertThat(result.status()).isEqualTo(OK);
    ProgramDefinition programAfter = programService.getFullProgramDefinition(program.id);
    BlockDefinition enumeratorBlockAfter = programAfter.getBlockDefinition(enumeratorBlockId);
    long initialQuestionId =
        enumeratorBlockAfter
            .getEnumeratorQuestionDefinition()
            .getEnumeratorInitialQuestionId()
            .orElseThrow();
    QuestionDefinition initialQuestion =
        enumeratorBlockAfter.getQuestionDefinitions().stream()
            .filter(q -> q.getId() == initialQuestionId)
            .findFirst()
            .orElseThrow();
    // The initial question is a copy, and the original stays on its own screen.
    assertThat(initialQuestion.getName()).isNotEqualTo(nameQuestion.getName());
    assertThat(programAfter.getBlockDefinition(otherBlockId).getQuestionDefinition(0).getId())
        .isEqualTo(nameQuestion.getId());
  }

  @Test
  public void
      hxBackfillInitialQuestion_propagatesInitialQuestionToOtherDraftProgramsUsingEnumerator()
          throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    ProgramModel otherDraft =
        ProgramBuilder.newDraftProgram("program two")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();
    long otherBlockId = otherDraft.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ true), program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    BlockDefinition savedBlock =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(blockId);
    long initialQuestionId =
        savedBlock.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId().orElseThrow();
    BlockDefinition otherBlock =
        programService.getFullProgramDefinition(otherDraft.id).getBlockDefinition(otherBlockId);
    // The other program uses the same shared initial question, not another copy.
    assertThat(otherBlock.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId())
        .hasValue(initialQuestionId);
    assertThat(otherBlock.getQuestionDefinitions().stream().map(QuestionDefinition::getId))
        .contains(initialQuestionId);
  }

  @Test
  public void
      hxBackfillInitialQuestion_propagatesInitialQuestionToOtherActiveProgramsUsingEnumerator()
          throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    ProgramBuilder.newActiveProgram("published program")
        .withBlock()
        .withRequiredQuestion(enumeratorQuestion)
        .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ true), program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    long initialQuestionId =
        programService
            .getFullProgramDefinition(program.id)
            .getBlockDefinition(blockId)
            .getEnumeratorQuestionDefinition()
            .getEnumeratorInitialQuestionId()
            .orElseThrow();
    // Saving made a draft of the published program, and the draft has the initial question.
    ProgramDefinition draftOfPublished =
        programService
            .getActiveAndDraftPrograms()
            .getDraftProgramDefinition("published program")
            .orElseThrow();
    BlockDefinition otherBlock = draftOfPublished.blockDefinitions().get(0);
    assertThat(otherBlock.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId())
        .hasValue(initialQuestionId);
    assertThat(otherBlock.getQuestionDefinitions().stream().map(QuestionDefinition::getId))
        .contains(initialQuestionId);
  }

  @Test
  public void hxBackfillInitialQuestion_whenPropagationFails_savesNothing() throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionModel nameQuestion = testQuestionBank.nameApplicantName();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    // Another program uses the same enumerator and already has the question that is about to
    // become the initial question, so adding it to that enumerator screen fails as a duplicate.
    ProgramBuilder.newDraftProgram("program two")
        .withBlock()
        .withRequiredQuestion(enumeratorQuestion)
        .withBlock()
        .withRequiredQuestion(nameQuestion)
        .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .bodyForm(
                    ImmutableMap.of(
                        "initialQuestionId",
                        String.valueOf(nameQuestion.id),
                        "initialQuestionWasNewlyCreated",
                        "true"))
                .build(),
            program.id,
            blockId);

    assertThat(result.status()).isNotEqualTo(OK);
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(blockId);
    assertThat(blockAfter.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId())
        .isEmpty();
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(1);
  }

  @Test
  public void hxBackfillInitialQuestion_whenEnumeratorAlreadyHasInitialQuestion_isBadRequest() {
    QuestionModel enumeratorQuestion =
        testQuestionBank.enumeratorWithInitialQuestionApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ true), program.id, blockId);

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
  }

  @Test
  public void hxBackfillInitialQuestion_withInvalidQuestionType_isBadRequestAndSavesNothing()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition checkboxQuestion =
        testQuestionBank.checkboxApplicantKitchenTools().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(checkboxQuestion.getId(), /* flagOn= */ true), program.id, blockId);

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
    BlockDefinition blockAfter =
        programService.getFullProgramDefinition(program.id).getBlockDefinition(blockId);
    assertThat(blockAfter.programQuestionDefinitions()).hasSize(1);
    assertThat(blockAfter.getEnumeratorQuestionDefinition().getEnumeratorInitialQuestionId())
        .isEmpty();
  }

  @Test
  public void hxBackfillInitialQuestion_withFlagOff_isBadRequest() {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxBackfillInitialQuestion(
            backfillRequest(nameQuestion.getId(), /* flagOn= */ false), program.id, blockId);

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
  }

  private Request backfillRequest(long initialQuestionId, boolean flagOn) {
    return fakeRequestBuilder()
        .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", String.valueOf(flagOn))
        .bodyForm(ImmutableMap.of("initialQuestionId", String.valueOf(initialQuestionId)))
        .build();
  }

  @Test
  public void hxSelectInitialQuestion_onLegacyEnumeratorBlock_warningSaysHowManyOtherProgramsUseIt()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    ProgramBuilder.newDraftProgram("program two")
        .withBlock()
        .withRequiredQuestion(enumeratorQuestion)
        .build();
    ProgramBuilder.newActiveProgram("program three")
        .withBlock()
        .withRequiredQuestion(enumeratorQuestion)
        .build();
    // A program that doesn't use the enumerator isn't counted.
    ProgramBuilder.newDraftProgram("program four")
        .withBlock()
        .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
        .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains("This will also update <b>2 programs</b> that use this list set.");
  }

  @Test
  public void
      hxSelectInitialQuestion_onLegacyEnumeratorBlock_whenOneOtherProgramUsesIt_usesSingular()
          throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    ProgramBuilder.newDraftProgram("program two")
        .withBlock()
        .withRequiredQuestion(enumeratorQuestion)
        .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result))
        .contains("This will also update <b>1 program</b> that uses this list set.");
  }

  @Test
  public void hxSelectInitialQuestion_onLegacyEnumeratorBlock_whenNoOtherProgramUsesIt_hasNoCount()
      throws Exception {
    QuestionModel enumeratorQuestion = testQuestionBank.enumeratorApplicantHouseholdMembers();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram("program one")
            .withBlock()
            .withRequiredQuestion(enumeratorQuestion)
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Request request =
        fakeRequestBuilder()
            .bodyForm(
                ImmutableMap.of(
                    "question-" + nameQuestion.getId(), String.valueOf(nameQuestion.getId())))
            .build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, blockId);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(contentAsString(result)).doesNotContain("This will also update");
  }

  @Test
  public void hxSelectInitialQuestion_withNoQuestionInForm_returnsBadRequest() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request = fakeRequestBuilder().bodyForm(ImmutableMap.of()).build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, 1);

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
  }

  @Test
  public void hxSelectInitialQuestion_withUnknownQuestionId_returnsNotFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Request request =
        fakeRequestBuilder().bodyForm(ImmutableMap.of("question-99999", "99999")).build();

    Result result = controller.hxSelectInitialQuestion(request, program.id, 1);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void hxSelectInitialQuestion_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(
            () -> controller.hxSelectInitialQuestion(fakeRequest(), programId, /* blockId= */ 1))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void hxClearInitialQuestionSlot_returnsEmptySlot() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Result result = controller.hxClearInitialQuestionSlot(fakeRequest(), program.id, 1);

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains("id=\"initial-question-slot\"");
    assertThat(content).contains("Add initial question");
  }

  @Test
  public void hxClearInitialQuestionSlot_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(
            () -> controller.hxClearInitialQuestionSlot(fakeRequest(), programId, /* blockId= */ 1))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void create_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(() -> controller.create(fakeRequest(), programId, /* blockId= */ 1))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void delete_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(
            () ->
                controller.delete(
                    fakeRequest(),
                    programId,
                    /* blockDefinitionId= */ 1,
                    /* questionDefinitionId= */ 1))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void delete_removesQuestionFromBlock()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock("block1")
            .withRequiredQuestionDefinition(nameQuestion)
            .build();

    Result result =
        controller.delete(
            fakeRequest(), program.id, /* blockDefinitionId= */ 1, nameQuestion.getId());

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(
            programService
                .getFullProgramDefinition(program.id)
                .getBlockDefinition(1L)
                .programQuestionDefinitions())
        .isEmpty();
  }

  @Test
  public void delete_enumeratorWithInitialQuestion_removesBothFromBlock()
      throws ProgramBlockDefinitionNotFoundException, ProgramNotFoundException {
    var enumeratorQuestionModel =
        testQuestionBank.enumeratorWithInitialQuestionApplicantHouseholdMembers();
    long enumeratorId = enumeratorQuestionModel.id;

    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    // Add the enumerator (and its paired initial question) to the block.
    Request createRequest =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.create(program.id, 1))
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(ImmutableMap.of("question-", String.valueOf(enumeratorId)))
            .build();
    controller.create(createRequest, program.id, 1);
    assertThat(
            programService
                .getFullProgramDefinition(program.id)
                .getBlockDefinition(1L)
                .programQuestionDefinitions())
        .hasSize(2);

    // Execute. Delete only the enumerator question.
    Result result =
        controller.delete(fakeRequest(), program.id, /* blockDefinitionId= */ 1, enumeratorId);

    // Verify. Both the enumerator and its initial question are removed from the block.
    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(
            programService
                .getFullProgramDefinition(program.id)
                .getBlockDefinition(1L)
                .programQuestionDefinitions())
        .isEmpty();
  }

  @Test
  public void setOptional_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(
            () ->
                controller.setOptional(
                    fakeRequest(),
                    programId,
                    /* blockDefinitionId= */ 1,
                    /* questionDefinitionId= */ 1))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void move_changesOrderOfQuestions() throws Exception {
    // Setup.
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    ProgramBuilder programBuilder = ProgramBuilder.newDraftProgram();
    ProgramModel program =
        programBuilder
            .withBlock("block1")
            .withOptionalQuestion(nameQuestion)
            .withOptionalQuestion(addressQuestion)
            .build();
    BlockDefinition block = program.getProgramDefinition().getLastBlockDefinition();

    // Execute. Move "name" question to position 1.
    Request request =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.move(
                    program.id, block.id(), nameQuestion.getId()))
            .langCookie(Locale.forLanguageTag("es-US"), stubMessagesApi())
            .bodyForm(ImmutableMap.of(ProgramBlocksView.MOVE_QUESTION_POSITION_FIELD, "1"))
            .build();
    Result result = controller.move(request, program.id, block.id(), nameQuestion.getId());

    // Verify.
    assertThat(result.status()).withFailMessage(contentAsString(result)).isEqualTo(SEE_OTHER);
    program.refresh();
    assertThat(
            program
                .getProgramDefinition()
                .getLastBlockDefinition()
                .programQuestionDefinitions()
                .stream()
                .map(ProgramQuestionDefinition::id))
        .containsExactly(addressQuestion.getId(), nameQuestion.getId());
  }

  @Test
  public void move_invalidPositionInput() throws Exception {
    // Setup.
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramBuilder programBuilder = ProgramBuilder.newDraftProgram();
    ProgramModel program =
        programBuilder.withBlock("block1").withOptionalQuestion(nameQuestion).build();
    BlockDefinition block = program.getProgramDefinition().getLastBlockDefinition();

    // Missing position value.
    Request requestWithNoPosition =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.move(
                    program.id, block.id(), nameQuestion.getId()))
            .langCookie(Locale.forLanguageTag("es-US"), stubMessagesApi())
            .build();
    assertThatThrownBy(
            () ->
                controller.move(
                    requestWithNoPosition, program.id, block.id(), nameQuestion.getId()))
        .isInstanceOf(InvalidQuestionPositionException.class);

    // Position is not a number.
    Request requestWithInvalidPosition =
        fakeRequestBuilder()
            .call(
                controllers.admin.routes.AdminProgramBlockQuestionsController.move(
                    program.id, block.id(), nameQuestion.getId()))
            .langCookie(Locale.forLanguageTag("es-US"), stubMessagesApi())
            .bodyForm(ImmutableMap.of(ProgramBlocksView.MOVE_QUESTION_POSITION_FIELD, "foobar"))
            .build();
    assertThatThrownBy(
            () ->
                controller.move(
                    requestWithInvalidPosition, program.id, block.id(), nameQuestion.getId()))
        .isInstanceOf(InvalidQuestionPositionException.class);
  }
}
