package services;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.util.Optional;
import models.QuestionModel;
import models.VersionModel;
import org.junit.Before;
import org.junit.Test;
import repository.ResetPostgres;
import repository.VersionRepository;
import services.ProgramBlockValidation.AddQuestionResult;
import services.program.BlockDefinition;
import services.program.ProgramDefinition;
import services.program.ProgramNeedsABlockException;
import services.question.QuestionService;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionType;
import support.ProgramBuilder;

public final class ProgramBlockValidationTest extends ResetPostgres {

  private ProgramBlockValidation programBlockValidation;
  private VersionRepository versionRepository;
  private QuestionModel questionForTombstone;
  private QuestionService questionService;
  private QuestionModel questionForEligible;
  private VersionModel version;
  private QuestionModel householdMemberQuestion;
  private QuestionModel nestedHouseholdMemberWageQuestion;
  private QuestionModel repeatedHouseholdMemberNameQuestion;
  private QuestionModel otherTopLevelEnumerator;

  @Before
  public void setProgramBlockValidation()
      throws services.question.exceptions.QuestionNotFoundException {
    versionRepository = instanceOf(repository.VersionRepository.class);
    questionService = instanceOf(services.question.QuestionService.class);
    version = versionRepository.getDraftVersionOrCreate();
    String tombstonedQuestionOneName = "tombstoneOne";
    questionForTombstone = resourceCreator.insertQuestion(tombstonedQuestionOneName);
    version.addQuestion(questionForTombstone);
    versionRepository.addTombstoneForQuestionInVersion(questionForTombstone, version);
    version.save();
    questionForEligible = resourceCreator.insertQuestion("eligible question");
    version.addQuestion(questionForEligible);
    householdMemberQuestion = resourceCreator.insertEnum("householdMemberQuestion");
    nestedHouseholdMemberWageQuestion =
        resourceCreator.insertNestedEnumQuestion(
            "householdMemberWageQuestion", householdMemberQuestion);
    version.addQuestion(householdMemberQuestion);
    version.addQuestion(nestedHouseholdMemberWageQuestion);
    repeatedHouseholdMemberNameQuestion =
        resourceCreator.insertRepeatedTextQuestion("householdMemberName", householdMemberQuestion);
    version.addQuestion(repeatedHouseholdMemberNameQuestion);
    otherTopLevelEnumerator = resourceCreator.insertEnum("otherTopLevelEnumerator");
    version.addQuestion(otherTopLevelEnumerator);
    version.save();
    ProgramBlockValidationFactory programBlockValidationFactory =
        new ProgramBlockValidationFactory(versionRepository, questionService);
    programBlockValidation = programBlockValidationFactory.create();
  }

  @Test
  public void canAddQuestions_cannotAddArchivedQuestion() throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(questionForTombstone.getQuestionDefinition())
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForTombstone.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(services.ProgramBlockValidation.AddQuestionResult.QUESTION_TOMBSTONED);
  }

  @Test
  public void canAddQuestions_cannotAddQuestionNotInActiveDraftState() throws Exception {
    QuestionDefinition householdMemberQuestion =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    QuestionDefinition householdMemberNameQuestion =
        testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion)
            .withRepeatedBlock()
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                householdMemberNameQuestion,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(
            services.ProgramBlockValidation.AddQuestionResult
                .QUESTION_NOT_IN_ACTIVE_OR_DRAFT_STATE);
  }

  @Test
  public void canAddQuestion_eligible() throws Exception {
    QuestionDefinition question = questionForEligible.getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withBlock().buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                question,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void canAddQuestion_duplicate() throws Exception {
    QuestionDefinition question = testQuestionBank.nameApplicantName().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                question,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void canAddQuestion_blockIsSingleQuestion() throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition fileQuestion =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(fileQuestion)
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                nameQuestion,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.BLOCK_IS_SINGLE_QUESTION);
  }

  @Test
  public void canAddQuestion_cannotAddSingleQuestionBlock() throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition fileQuestion =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(nameQuestion)
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                fileQuestion,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.CANT_ADD_SINGLE_BLOCK_QUESTION_TO_NON_EMPTY_BLOCK);
  }

  @Test
  public void canAddQuestion_cannotAddRepeatedQuestionWhenNoEnumeratorQuestionInProgram()
      throws Exception {
    QuestionDefinition repeatedQuestion =
        testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withBlock().buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                repeatedQuestion,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ENUMERATOR_MISMATCH);
  }

  @Test
  public void
      canAddQuestion_cannotAddEnumeratorQuestionToNonEnumeratorBlock_whenEnumeratorImprovementsEnabled()
          throws Exception {
    QuestionDefinition question =
        QuestionDefinition.questionDefinitionSample(QuestionType.ENUMERATOR);
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withBlock().buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                question,
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ENUMERATOR_ON_NON_ENUMERATOR_BLOCK);
  }

  @Test
  public void canAddQuestion_cannotAddRepeatedQuestionThatIsNotAssociatedWithEnumeratorQuestion()
      throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition enumeratorQuestion =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(enumeratorQuestion)
            .withRepeatedBlock()
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                nameQuestion,
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ENUMERATOR_MISMATCH);
  }

  @Test
  public void canAddQuestion_canAddNestedEnumeratorToRepeatedBlock() throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .withRepeatedBlock()
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                nestedHouseholdMemberWageQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_cannotAddTopLevelEnumeratorToNestedEnumeratorBlock_whenEnumeratorImprovementsEnabled()
          throws Exception {
    ProgramDefinition program = programWithNestedEnumeratorBlock();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                otherTopLevelEnumerator.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ENUMERATOR_MISMATCH);
  }

  @Test
  public void
      canAddQuestion_canAddNestedEnumeratorToNestedEnumeratorBlock_whenEnumeratorImprovementsEnabled()
          throws Exception {
    ProgramDefinition program = programWithNestedEnumeratorBlock();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                nestedHouseholdMemberWageQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  /** A program whose last block is an empty enumerator block nested under householdMember. */
  private ProgramDefinition programWithNestedEnumeratorBlock() throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .withRepeatedBlock()
            .buildDefinition();
    BlockDefinition nestedEnumeratorBlock =
        program.getLastBlockDefinition().toBuilder().setIsEnumerator(Optional.of(true)).build();
    return program.toBuilder()
        .setBlockDefinitions(
            ImmutableList.of(program.blockDefinitions().get(0), nestedEnumeratorBlock))
        .build();
  }

  @Test
  public void
      canAddQuestion_canAddNonRepeatedQuestionToRepeatedBlock_whenEnumeratorImprovementsEnabled()
          throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .withRepeatedBlock()
            .buildDefinition();
    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenTextQuestionAsInitialQuestion_eligible()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withEnumeratorBlock().buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(), // text question type
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenCheckboxAsInitialQuestion_invalid()
          throws ProgramNeedsABlockException {
    QuestionDefinition checkboxQuestion =
        testQuestionBank.checkboxApplicantKitchenTools().getQuestionDefinition();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withEnumeratorBlock().buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                checkboxQuestion,
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.INVALID_INITIAL_QUESTION_TYPE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenEnumeratorAsInitialQuestion_invalid()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withEnumeratorBlock().buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                householdMemberQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.INVALID_INITIAL_QUESTION_TYPE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenEnumeratorOnEmptyEnumeratorBlock_eligible()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withEnumeratorBlock().buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                householdMemberQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenNonEnumeratorOnEmptyEnumeratorBlock_invalid()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1").withEnumeratorBlock().buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.NOT_ENUMERATOR_OR_INITIAL_ON_ENUMERATOR_BLOCK);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenNonInitialOnPopulatedEnumeratorBlock_invalid()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.NOT_ENUMERATOR_OR_INITIAL_ON_ENUMERATOR_BLOCK);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenInitialOnLegacyEnumeratorWithoutInitial_eligible()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(), // text question type
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenCheckboxInitialOnLegacyEnumeratorWithoutInitial_invalid()
          throws ProgramNeedsABlockException {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                testQuestionBank.checkboxApplicantKitchenTools().getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.INVALID_INITIAL_QUESTION_TYPE);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenMismatchedInitialOnEnumeratorBlock_invalid()
          throws Exception {
    QuestionModel intendedInitial = resourceCreator.insertQuestion("intended-initial");
    QuestionModel wrongInitial = resourceCreator.insertQuestion("wrong-candidate");
    version.addQuestion(intendedInitial);
    version.addQuestion(wrongInitial);
    version.save();

    QuestionDefinition linkedEnumerator =
        new QuestionDefinitionBuilder(householdMemberQuestion.getQuestionDefinition())
            .setEnumeratorInitialQuestionId(Optional.of(intendedInitial.id))
            .build();

    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(linkedEnumerator)
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                wrongInitial.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.NOT_ENUMERATOR_OR_INITIAL_ON_ENUMERATOR_BLOCK);
  }

  @Test
  public void
      canAddQuestion_whenEnumeratorImprovementsEnabled_whenExpectedInitialOnEnumeratorBlock_eligible()
          throws Exception {
    QuestionDefinition linkedEnumerator =
        new QuestionDefinitionBuilder(householdMemberQuestion.getQuestionDefinition())
            .setEnumeratorInitialQuestionId(Optional.of(questionForEligible.id))
            .build();

    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(linkedEnumerator)
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void canAddQuestion_withInitialQuestionUsedElsewhere_OnNewEnumerator_eligible()
      throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withBlock()
            .withRequiredQuestionDefinition(questionForEligible.getQuestionDefinition())
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getBlockDefinitionByIndex(0).get(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void canAddQuestion_withInitialQuestionCopyAlreadyInProgram_duplicate() throws Exception {
    QuestionDefinition linkedEnumerator =
        new QuestionDefinitionBuilder(householdMemberQuestion.getQuestionDefinition())
            .setEnumeratorInitialQuestionId(Optional.of(repeatedHouseholdMemberNameQuestion.id))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withEnumeratorBlock()
            .withRequiredQuestionDefinition(linkedEnumerator)
            .withRequiredQuestionDefinition(
                repeatedHouseholdMemberNameQuestion.getQuestionDefinition())
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                repeatedHouseholdMemberNameQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ true))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void canAddQuestion_withQuestionUsedElsewhere_OnRepeatedBlock_eligible() throws Exception {
    ProgramDefinition program = programWithUsedQuestionAndRepeatedBlock();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.ELIGIBLE);
  }

  @Test
  public void
      canAddQuestion_withQuestionUsedElsewhere_OnRepeatedBlockAndEnumeratorImprovementsDisabled_duplicate()
          throws Exception {
    ProgramDefinition program = programWithUsedQuestionAndRepeatedBlock();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ false,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void canAddQuestion_withQuestionUsedElsewhere_OnRegularBlock_duplicate() throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(questionForEligible.getQuestionDefinition())
            .withBlock()
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void canAddQuestion_withRepeatedQuestionUsedUnderSameEnumerator_duplicate()
      throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .withRepeatedBlock()
            .withRequiredQuestionDefinition(
                repeatedHouseholdMemberNameQuestion.getQuestionDefinition())
            .withAnotherRepeatedBlock()
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                repeatedHouseholdMemberNameQuestion.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void canAddQuestion_withEnumeratorUsedElsewhere_OnRepeatedBlock_duplicate()
      throws Exception {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram("program1")
            .withBlock()
            .withRequiredQuestionDefinition(otherTopLevelEnumerator.getQuestionDefinition())
            .withBlock()
            .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
            .withRepeatedBlock()
            .buildDefinition();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                otherTopLevelEnumerator.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.DUPLICATE);
  }

  @Test
  public void
      canAddQuestion_withQuestionUsedElsewhere_OnNestedEnumeratorBlock_notEnumeratorOrInitial()
          throws Exception {
    ProgramDefinition program = programWithUsedQuestionAndRepeatedBlock();
    BlockDefinition nestedEnumeratorBlock =
        program.getLastBlockDefinition().toBuilder().setIsEnumerator(Optional.of(true)).build();
    program =
        program.toBuilder()
            .setBlockDefinitions(
                ImmutableList.of(
                    program.blockDefinitions().get(0),
                    program.blockDefinitions().get(1),
                    nestedEnumeratorBlock))
            .build();

    assertThat(
            programBlockValidation.canAddQuestion(
                program,
                program.getLastBlockDefinition(),
                questionForEligible.getQuestionDefinition(),
                /* enumeratorImprovementsEnabled= */ true,
                /* fileUploadQuestionImprovementsEnabled= */ false,
                /* isInitialQuestion= */ false))
        .isEqualTo(AddQuestionResult.NOT_ENUMERATOR_OR_INITIAL_ON_ENUMERATOR_BLOCK);
  }

  /**
   * A program with {@code questionForEligible} on its first block, then a householdMember
   * enumerator block, then an empty repeated block under it.
   */
  private ProgramDefinition programWithUsedQuestionAndRepeatedBlock() throws Exception {
    return ProgramBuilder.newDraftProgram("program1")
        .withBlock()
        .withRequiredQuestionDefinition(questionForEligible.getQuestionDefinition())
        .withBlock()
        .withRequiredQuestionDefinition(householdMemberQuestion.getQuestionDefinition())
        .withRepeatedBlock()
        .buildDefinition();
  }
}
