package controllers.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static play.mvc.Http.Status.BAD_REQUEST;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SEE_OTHER;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import com.google.common.collect.ImmutableMap;
import controllers.FlashKey;
import models.ProgramModel;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import play.mvc.Http.Request;
import play.mvc.Result;
import play.test.Helpers;
import repository.ResetPostgres;
import services.LocalizedStrings;
import services.program.ProgramDefinition;
import services.question.QuestionService;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import support.ProgramBuilder;
import views.admin.programs.ProgramBlocksView;
import views.components.ProgramQuestionBank;

public final class AdminProgramBlocksControllerTest extends ResetPostgres {

  private AdminProgramBlocksController controller;
  private QuestionService questionService;

  @Before
  public void setup() {
    controller = instanceOf(AdminProgramBlocksController.class);
    questionService = instanceOf(QuestionService.class);
  }

  @Test
  public void index_withInvalidProgram_notFound() {
    Result result = controller.index(/* programId= */ 1L);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void index_withProgram_redirectsToEdit() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();

    Result result = controller.index(program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                .url());
  }

  @Test
  public void index_withRepeatedLastBlockWithoutEnumeratorQuestion_redirectsToEnumeratorScreen() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram().withEnumeratorBlock().withRepeatedBlock().build();

    Result result = controller.index(program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                .url());
  }

  @Test
  public void index_withRepeatedLastBlockWithEnumeratorQuestion_redirectsToLastBlock() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    Result result = controller.index(program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 2L)
                .url());
  }

  @Test
  public void readOnlyIndex_readOnly_redirectsToShow() {
    ProgramModel program = ProgramBuilder.newActiveProgram().build();

    Result result = controller.readOnlyIndex(program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.show(program.id, /* blockDefinitionId= */ 1L)
                .url());
  }

  @Test
  public void create_withInvalidProgram_notFound() {
    Request request = fakeRequest();
    assertThatThrownBy(() -> controller.create(request, /* programId= */ 1L))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void create_withProgram_addsBlock() {
    Request request = fakeRequest();
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    Result result = controller.create(request, program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 2L)
                .url());

    program.refresh();
    assertThat(program.getProgramDefinition().blockDefinitions()).hasSize(2);
  }

  @Test
  public void create_withProgram_addsRepeatedBlock() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    Request request = fakeRequestBuilder().bodyForm(ImmutableMap.of("enumeratorId", "1")).build();
    Result result = controller.create(request, program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    // Ensures we're redirected to the newly created block rather than the last
    // block in the program (see issue #1885).
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 3L)
                .url());

    program.refresh();
    assertThat(program.getProgramDefinition().blockDefinitions()).hasSize(3);
  }

  @Test
  public void create_withProgram_andEnumeratorBlockType_addsBothEnumeratorAndRepeatedBlocks() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    Request request =
        fakeRequestBuilder().bodyForm(ImmutableMap.of("blockType", "ENUMERATOR")).build();
    Result result = controller.create(request, program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    // Ensures we're redirected to the newly-created enumerator block rather than the repeated
    // block.
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 2L)
                .url());

    program.refresh();
    var blockDefinitions = program.getProgramDefinition().blockDefinitions();
    assertThat(blockDefinitions).hasSize(3);
    assertThat(blockDefinitions.get(1).getIsEnumerator()).isEqualTo(true);
    assertThat(blockDefinitions.get(2).isRepeated()).isEqualTo(true);
  }

  @Test
  public void create_withProgram_withEnumeratorIdAndEnumeratorBlockType_addsNestedSetAndRepeated() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    program.refresh();
    var initialBlockDefinitions = program.getProgramDefinition().blockDefinitions();
    long parentEnumeratorId = initialBlockDefinitions.get(0).id();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "enumeratorId", String.valueOf(parentEnumeratorId), "blockType", "ENUMERATOR"))
            .build();
    Result result = controller.create(request, program.id);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    program.refresh();
    var blockDefinitions = program.getProgramDefinition().blockDefinitions();
    assertThat(blockDefinitions).hasSize(4);

    long nestedEnumeratorId =
        blockDefinitions.stream()
            .filter(
                block ->
                    block.getIsEnumerator()
                        && block
                            .enumeratorId()
                            .map(id -> id.equals(parentEnumeratorId))
                            .orElse(false))
            .findFirst()
            .orElseThrow()
            .id();
    // The repeated block under the nested enumerator was also created.
    assertThat(
            blockDefinitions.stream()
                .anyMatch(
                    block ->
                        block.isRepeated()
                            && block
                                .enumeratorId()
                                .map(id -> id.equals(nestedEnumeratorId))
                                .orElse(false)))
        .isTrue();

    // We're redirected to the nested enumerator block rather than its repeated block, since
    // setting up the enumerator question is the admin's next step.
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(
                    program.id, /* blockDefinitionId= */ nestedEnumeratorId)
                .url());
  }

  @Test
  public void show_withNoneActiveProgram_throwsNotViewableException() throws Exception {
    ProgramModel program = ProgramBuilder.newDraftProgram("test program").build();

    assertThatThrownBy(() -> controller.show(fakeRequest(), program.id, /* blockId= */ 1L))
        .isInstanceOf(NotViewableException.class);
  }

  @Test
  public void show_withInvalidProgram_notFound() {
    Request request = fakeRequest();
    assertThatThrownBy(() -> controller.show(request, /* programId= */ 1L, /* blockId= */ 1L))
        .isInstanceOf(NotViewableException.class);
  }

  @Test
  public void show_withInvalidBlock_notFound() {
    ProgramModel program = ProgramBuilder.newActiveProgram().build();
    Request request = fakeRequest();
    Result result = controller.show(request, program.id, /* blockId= */ 2L);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void show() throws Exception {
    ProgramModel program =
        ProgramBuilder.newActiveProgram("Public name", "Public description")
            // Override only admin name and description to distinguish from applicant-visible
            // name/description.
            .withName("Admin name")
            .withDescription("Admin description")
            .build();
    QuestionModel applicantName = testQuestionBank.nameApplicantName();
    applicantName.save();
    Result result = controller.show(fakeRequest(), program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(OK);
    String html = Helpers.contentAsString(result);
    assertThat(html)
        .contains("Public name")
        .contains("Public description")
        .contains("Admin description")
        // Similar to program index page we don't show admin name.
        .doesNotContain("Admin name");
    // The read only program viewing does not include the question bank
    assertThat(html)
        .doesNotContain(applicantName.getQuestionDefinition().getQuestionText().getDefault());
  }

  @Test
  public void edit_withInvalidProgram_notFound() {
    Request request = fakeRequest();
    assertThatThrownBy(() -> controller.edit(request, /* programId= */ 1L, /* blockId= */ 1L))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void edit_withInvalidBlock_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    Request request = fakeRequest();
    Result result = controller.edit(request, program.id, /* blockId= */ 2L);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void edit() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("Public name", "Public description")
            // Override only admin name and description to distinguish from applicant-visible
            // name/description.
            .withName("Admin name")
            .withDescription("Admin description")
            .build();
    QuestionModel applicantName = testQuestionBank.nameApplicantName();
    applicantName.save();
    Result result = controller.edit(fakeRequest(), program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(OK);
    String html = Helpers.contentAsString(result);
    assertThat(html).contains(applicantName.getQuestionDefinition().getQuestionText().getDefault());
    assertThat(html)
        .contains(applicantName.getQuestionDefinition().getQuestionHelpText().getDefault());
    assertThat(html).contains("Admin ID: " + applicantName.getQuestionDefinition().getName());
    assertThat(html)
        .contains("Public name")
        .contains("Public description")
        .contains("Admin description")
        // Similar to program index page we don't show admin name.
        .doesNotContain("Admin name");

    QuestionDefinition otherQuestionDef =
        new QuestionDefinitionBuilder(applicantName.getQuestionDefinition())
            .setQuestionText(LocalizedStrings.withDefaultValue("NEW QUESTION TEXT"))
            .build();

    questionService.update(otherQuestionDef);
    result = controller.edit(fakeRequest(), program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(OK);
    assertThat(Helpers.contentAsString(result))
        .doesNotContain(applicantName.getQuestionDefinition().getQuestionText().getDefault());
    assertThat(Helpers.contentAsString(result))
        .contains(otherQuestionDef.getQuestionText().getDefault());
  }

  @Test
  public void
      edit_withEnumeratorImprovementsEnabled_showsNestedButtonOnParentEnumeratorAndDirectRepeatedScreens() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    program.refresh();
    long parentEnumeratorId = program.getProgramDefinition().blockDefinitions().get(0).id();

    controller.create(
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .bodyForm(
                ImmutableMap.of(
                    "enumeratorId", String.valueOf(parentEnumeratorId), "blockType", "ENUMERATOR"))
            .build(),
        program.id);

    program.refresh();
    var blockDefinitions = program.getProgramDefinition().blockDefinitions();
    long repeatedUnderParentId =
        blockDefinitions.stream()
            .filter(
                block ->
                    block.isRepeated()
                        && block
                            .enumeratorId()
                            .map(id -> id.equals(parentEnumeratorId))
                            .orElse(false))
            .findFirst()
            .orElseThrow()
            .id();
    long nestedEnumeratorId =
        blockDefinitions.stream()
            .filter(
                block ->
                    block.getIsEnumerator()
                        && block
                            .enumeratorId()
                            .map(id -> id.equals(parentEnumeratorId))
                            .orElse(false))
            .findFirst()
            .orElseThrow()
            .id();
    long repeatedUnderNestedId =
        blockDefinitions.stream()
            .filter(
                block ->
                    block.isRepeated()
                        && block
                            .enumeratorId()
                            .map(id -> id.equals(nestedEnumeratorId))
                            .orElse(false))
            .findFirst()
            .orElseThrow()
            .id();

    Result parentEnumeratorResult =
        controller.edit(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            /* blockId= */ parentEnumeratorId);
    String parentEnumeratorHtml = Helpers.contentAsString(parentEnumeratorResult);
    assertThat(parentEnumeratorHtml).contains("id=\"create-nested-set-button\"");

    Result repeatedUnderParentResult =
        controller.edit(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            /* blockId= */ repeatedUnderParentId);
    String repeatedUnderParentHtml = Helpers.contentAsString(repeatedUnderParentResult);
    assertThat(repeatedUnderParentHtml).contains("id=\"create-nested-set-button\"");

    Result nestedEnumeratorResult =
        controller.edit(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            /* blockId= */ nestedEnumeratorId);
    String nestedEnumeratorHtml = Helpers.contentAsString(nestedEnumeratorResult);
    assertThat(nestedEnumeratorHtml).doesNotContain("id=\"create-nested-set-button\"");

    Result repeatedUnderNestedResult =
        controller.edit(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            /* blockId= */ repeatedUnderNestedId);
    String repeatedUnderNestedHtml = Helpers.contentAsString(repeatedUnderNestedResult);
    assertThat(repeatedUnderNestedHtml).doesNotContain("id=\"create-nested-set-button\"");
  }

  @Test
  public void
      edit_withEnumeratorImprovementsEnabled_onRepeatedBlock_setsNestedFormEnumeratorIdToParent() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    program.refresh();
    var blockDefinitions = program.getProgramDefinition().blockDefinitions();
    long parentEnumeratorId = blockDefinitions.get(0).id();
    long repeatedUnderParentId =
        blockDefinitions.stream()
            .filter(
                block ->
                    block.isRepeated()
                        && block
                            .enumeratorId()
                            .map(id -> id.equals(parentEnumeratorId))
                            .orElse(false))
            .findFirst()
            .orElseThrow()
            .id();

    Result result =
        controller.edit(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            /* blockId= */ repeatedUnderParentId);

    assertThat(result.status()).isEqualTo(OK);
    String html = Helpers.contentAsString(result);
    assertThat(html).contains("id=\"nested-repeated-set-create-form\"");
    assertThat(html).contains("name=\"enumeratorId\"");
    assertThat(html).contains("value=\"" + parentEnumeratorId + "\"");
  }

  @Test
  public void
      edit_withNewlyCreatedQuestionId_whenNotEnumeratorSetup_autoAddsQuestionAndRedirects() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    QuestionModel question = testQuestionBank.nameApplicantName();
    question.save();

    Request request =
        fakeRequestBuilder()
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                        .url()
                    + "?"
                    + views.components.ProgramQuestionBank.NEWLY_CREATED_QUESTION_ID_PARAM
                    + "="
                    + question.id)
            .build();

    Result result = controller.edit(request, program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                .url());

    program.refresh();
    assertThat(
            program.getProgramDefinition().blockDefinitions().get(0).programQuestionDefinitions())
        .hasSize(1);
    assertThat(
            program
                .getProgramDefinition()
                .blockDefinitions()
                .get(0)
                .programQuestionDefinitions()
                .get(0)
                .id())
        .isEqualTo(question.id);
  }

  @Test
  public void
      edit_withNewlyCreatedQuestionId_whenNotEnumeratorSetupAndQuestionDoesNotExist_redirectsWithErrorFlash() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    long nonexistentQuestionId = 999999L;

    Request request =
        fakeRequestBuilder()
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                        .url()
                    + "?"
                    + views.components.ProgramQuestionBank.NEWLY_CREATED_QUESTION_ID_PARAM
                    + "="
                    + nonexistentQuestionId)
            .build();

    Result result = controller.edit(request, program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                .url());
    assertThat(result.flash().get(FlashKey.ERROR))
        .hasValue("Question created, but could not be added to the program block");

    program.refresh();
    assertThat(
            program.getProgramDefinition().blockDefinitions().get(0).programQuestionDefinitions())
        .isEmpty();
  }

  @Test
  public void
      edit_withNewlyCreatedQuestionId_whenBackfillingLegacyEnumerator_redirectsWithInitialQuestionIdAndDoesNotAddToBlock() {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();
    QuestionModel question = testQuestionBank.nameApplicantName();
    question.save();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, blockId).url()
                    + "?"
                    + views.components.ProgramQuestionBank.NEWLY_CREATED_QUESTION_ID_PARAM
                    + "="
                    + question.id)
            .build();

    Result result = controller.edit(request, program.id, blockId);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, blockId).url()
                + "?"
                + ProgramBlocksView.INITIAL_QUESTION_ID_PARAM
                + "="
                + question.id);

    // The new question is only staged: the block still holds just the enumerator question.
    program.refresh();
    assertThat(
            program.getProgramDefinition().blockDefinitions().get(0).programQuestionDefinitions())
        .hasSize(1);
  }

  @Test
  public void
      edit_withNewlyCreatedQuestionId_whenEnumeratorSetup_redirectsWithInitialQuestionIdAndDoesNotAddToBlock() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();
    QuestionModel question = testQuestionBank.nameApplicantName();
    question.save();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                        .url()
                    + "?"
                    + views.components.ProgramQuestionBank.NEWLY_CREATED_QUESTION_ID_PARAM
                    + "="
                    + question.id)
            .build();

    Result result = controller.edit(request, program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L).url()
                + "?"
                + ProgramBlocksView.INITIAL_QUESTION_ID_PARAM
                + "="
                + question.id);

    program.refresh();
    assertThat(
            program.getProgramDefinition().blockDefinitions().get(0).programQuestionDefinitions())
        .isEmpty();
  }

  @Test
  public void edit_withNewlyCreatedQuestionId_whenEmptyEnumeratorBlockAndFlagOff_autoAddsToBlock() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();
    QuestionModel question = testQuestionBank.nameApplicantName();
    question.save();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "false")
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                        .url()
                    + "?"
                    + views.components.ProgramQuestionBank.NEWLY_CREATED_QUESTION_ID_PARAM
                    + "="
                    + question.id)
            .build();

    Result result = controller.edit(request, program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                .url());

    program.refresh();
    assertThat(
            program.getProgramDefinition().blockDefinitions().get(0).programQuestionDefinitions())
        .hasSize(1);
    assertThat(
            program
                .getProgramDefinition()
                .blockDefinitions()
                .get(0)
                .programQuestionDefinitions()
                .get(0)
                .id())
        .isEqualTo(question.id);
  }

  @Test
  public void
      edit_withInitialQuestionIdQueryParam_whenEnumeratorSetup_rendersInitialQuestionCard() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();
    QuestionDefinition question = testQuestionBank.nameApplicantName().getQuestionDefinition();

    Request request =
        fakeRequestBuilder()
            .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
            .uri(
                routes.AdminProgramBlocksController.edit(program.id, /* blockDefinitionId= */ 1L)
                        .url()
                    + "?"
                    + ProgramBlocksView.INITIAL_QUESTION_ID_PARAM
                    + "="
                    + question.getId())
            .build();

    Result result = controller.edit(request, program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains("data-testid=\"question-admin-name-" + question.getName() + "\"");
    assertThat(content)
        .contains(
            """
            <input type="hidden" name="initialQuestionWasNewlyCreated" value="true">\
            """);
  }

  @Test
  public void update_withInvalidProgram_notFound() {
    Request request =
        fakeRequestBuilder()
            .bodyForm(ImmutableMap.of("name", "name", "description", "description"))
            .build();

    assertThatThrownBy(() -> controller.update(request, /* programId= */ 1L, /* blockId= */ 1L))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void update_withInvalidBlockId_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    Request request =
        fakeRequestBuilder()
            .bodyForm(ImmutableMap.of("name", "name", "description", "description"))
            .build();

    Result result = controller.update(request, program.id, /* blockId= */ 2L);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void update_overwritesExistingBlock() {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    Request request =
        fakeRequestBuilder()
            .bodyForm(ImmutableMap.of("name", "updated name", "description", "updated description"))
            .build();

    Result result =
        controller.update(
            request,
            program.id(),
            program.getBlockDefinitionByIndex(/* blockIndex= */ 0).get().id());

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(
            routes.AdminProgramBlocksController.edit(
                    program.id(), program.getBlockDefinitionByIndex(/* blockIndex= */ 0).get().id())
                .url());

    Result redirectResult =
        controller.edit(
            fakeRequest(),
            program.id(),
            program.getBlockDefinitionByIndex(/* blockIndex= */ 0).get().id());
    assertThat(contentAsString(redirectResult)).contains("updated name");
  }

  @Test
  public void delete_withInvalidProgram_notFound() {
    assertThatThrownBy(() -> controller.delete(/* programId= */ 1L, /* blockId= */ 1L))
        .isInstanceOf(NotChangeableException.class);
  }

  @Test
  public void delete_programWithTwoBlocks_redirects() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withBlock().withBlock().build();
    Result result = controller.delete(program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(SEE_OTHER);
    assertThat(result.redirectLocation())
        .hasValue(routes.AdminProgramBlocksController.index(program.id).url());
  }

  @Test
  public void delete_lastBlock_notFound() {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();
    Result result = controller.delete(program.id, /* blockId= */ 1L);

    assertThat(result.status()).isEqualTo(NOT_FOUND);
  }

  @Test
  public void hxQuestionBankPartial_withAnyEligibleMode_returnsPanelForm() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withBlock().build();

    Result result =
        controller.hxQuestionBankPartial(
            fakeRequest(),
            program.id,
            /* blockId= */ 1L,
            ProgramQuestionBank.Mode.ANY_ELIGIBLE.name());

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains("id=\"question-bank-panel-form\"");
    assertThat(content)
        .contains(
            """
            action="/admin/programs/%s/blocks/1/questions\"\
            """
                .formatted(program.id));
    assertThat(content).doesNotContain("hx-post");
    assertThat(content).contains("Create new question");
    assertThat(result.header("HX-Trigger-After-Swap")).hasValue("openQuestionBank");
  }

  @Test
  public void hxQuestionBankPartial_withInitialQuestionMode_returnsHtmxFormAndCreateButton() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Result result =
        controller.hxQuestionBankPartial(
            fakeRequest(),
            program.id,
            /* blockId= */ 1L,
            ProgramQuestionBank.Mode.INITIAL_QUESTION.name());

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains("id=\"question-bank-panel-form\"");
    assertThat(content)
        .contains(
            """
            hx-post="/admin/programs/%s/blocks/1/hx/selectInitialQuestion\"\
            """
                .formatted(program.id));
    assertThat(content).contains("hx-target=\"#initial-question-slot\"");
    assertThat(content).contains("hx-swap=\"outerHTML\"");
    assertThat(content).contains("Create new question");
    // INITIAL_QUESTION mode is HTMX-only: no native fallback method/action on the form.
    assertThat(content)
        .doesNotContain(
            """
            action="/admin/programs/%s/blocks/1\
            """
                .formatted(program.id));
  }

  @Test
  public void
      hxQuestionBankPartial_withInitialQuestionMode_onLegacyEnumeratorBlock_offersOnlyValidTypes() {
    QuestionModel nameQuestion = testQuestionBank.nameApplicantName();
    QuestionModel fileUploadQuestion = testQuestionBank.fileUploadApplicantFile();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .build();
    long blockId = program.getProgramDefinition().blockDefinitions().get(0).id();

    Result result =
        controller.hxQuestionBankPartial(
            fakeRequestBuilder()
                .addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true")
                .build(),
            program.id,
            blockId,
            ProgramQuestionBank.Mode.INITIAL_QUESTION.name());

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains(nameQuestion.getQuestionDefinition().getName());
    assertThat(content).doesNotContain(fileUploadQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void hxQuestionBankPartial_withExistingEnumeratorOnlyMode_filtersToEnumeratorsOnly() {
    QuestionDefinition enumeratorQuestion =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramModel program = ProgramBuilder.newDraftProgram().withEnumeratorBlock().build();

    Result result =
        controller.hxQuestionBankPartial(
            fakeRequest(),
            program.id,
            /* blockId= */ 1L,
            ProgramQuestionBank.Mode.EXISTING_ENUMERATOR_ONLY.name());

    assertThat(result.status()).isEqualTo(OK);
    String content = contentAsString(result);
    assertThat(content).contains(enumeratorQuestion.getName());
    assertThat(content).doesNotContain(nameQuestion.getName());
    assertThat(content).doesNotContain("Create new question");
  }

  @Test
  public void hxQuestionBankPartial_withUnknownMode_returnsBadRequest() {
    ProgramModel program = ProgramBuilder.newDraftProgram().withBlock().build();

    Result result =
        controller.hxQuestionBankPartial(fakeRequest(), program.id, /* blockId= */ 1L, "GARBAGE");

    assertThat(result.status()).isEqualTo(BAD_REQUEST);
  }

  @Test
  public void hxQuestionBankPartial_withActiveProgram_throws() {
    Long programId = resourceCreator.insertActiveProgram("active program").id;
    assertThatThrownBy(
            () ->
                controller.hxQuestionBankPartial(
                    fakeRequest(),
                    programId,
                    /* blockId= */ 1L,
                    ProgramQuestionBank.Mode.ANY_ELIGIBLE.name()))
        .isInstanceOf(NotChangeableException.class);
  }
}
