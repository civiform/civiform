package services.applicant;

import static org.assertj.core.api.Assertions.assertThat;

import auth.ProgramAcls;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.ApplicantModel;
import models.ApplicationStep;
import models.DisplayMode;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import repository.QuestionRepository;
import repository.ResetPostgres;
import services.LocalizedStrings;
import services.Path;
import services.applicant.predicate.JsonPathPredicateGeneratorFactory;
import services.applicant.question.ApplicantQuestion;
import services.applicant.question.Scalar;
import services.program.EligibilityDefinition;
import services.program.ProgramDefinition;
import services.program.ProgramType;
import services.program.predicate.LeafOperationExpressionNode;
import services.program.predicate.Operator;
import services.program.predicate.PredicateAction;
import services.program.predicate.PredicateDefinition;
import services.program.predicate.PredicateExpressionNode;
import services.program.predicate.PredicateValue;
import services.question.QuestionAnswerer;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionType;
import services.question.types.ScalarType;
import support.ProgramBuilder;

@RunWith(JUnitParamsRunner.class)
public final class ReadOnlyApplicantProgramServiceTest extends ResetPostgres {
  private QuestionDefinition nameQuestion;
  private QuestionDefinition colorQuestion;
  private QuestionDefinition addressQuestion;
  private QuestionDefinition staticQuestion;
  private ApplicantModel applicant;
  private ApplicantData applicantData;
  private ProgramDefinition programDefinition;
  private JsonPathPredicateGeneratorFactory jsonPathPredicateGeneratorFactory;
  private QuestionDefinition initialQuestionEnumerator;
  private QuestionDefinition initialQuestion;

  @Before
  public void setUp() {
    jsonPathPredicateGeneratorFactory = instanceOf(JsonPathPredicateGeneratorFactory.class);
    applicant = new ApplicantModel();
    applicantData = new ApplicantData();
    nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    colorQuestion = testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition();
    addressQuestion = testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    staticQuestion = testQuestionBank.staticContent().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram(
                "My Program setup", "My Program long description", "Short description")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredQuestionDefinition(colorQuestion)
            .withRequiredQuestionDefinition(addressQuestion)
            .buildDefinition();
  }

  @Test
  public void getProgramTitle_returnsProgramTitleInDefaultLocale() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramTitle()).isEqualTo("My Program setup");
  }

  @Test
  public void getProgramDefinition_returnsProgramDefinition() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramDefinition()).isEqualTo(programDefinition);
  }

  @Test
  public void getProgramTitle_returnsProgramTitleForPreferredLocale() {
    applicantData.setPreferredLocale(Locale.GERMAN);
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramTitle()).isEqualTo("Mein Programm");
  }

  @Test
  public void getProgramDescription_returnsProgramDescription() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramDescription()).isEqualTo("My Program long description");
  }

  @Test
  public void getProgramShortDescription_returnsProgramShortDescription() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramShortDescription()).isEqualTo("Short description");
  }

  @Test
  public void getProgramShortDescription_escapesHtml() {
    ProgramDefinition programWithMarkup =
        ProgramBuilder.newDraftProgram(
                "Markup program", "My Program long description", "<b>Food</b> & \"housing\"")
            .buildDefinition();
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programWithMarkup,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getProgramShortDescription())
        .isEqualTo("&lt;b&gt;Food&lt;/b&gt; &amp; &quot;housing&quot;");
  }

  @Test
  public void getStoredFileKeys_worksForMultipleFileUploads() {
    QuestionDefinition fileQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withBlock("file-one")
            .withRequiredQuestionDefinition(fileQuestionDefinition)
            .buildDefinition();

    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileQuestionDefinition.getQuestionPathSegment()),
        ImmutableList.of("file-key", "file-key-2"));

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(service.getStoredFileKeys()).containsOnly("file-key", "file-key-2");
  }

  @Test
  public void getStoredFileKeys_doesNotReturnOldKeyWhenMultipleFileEnabled() {
    QuestionDefinition fileQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withBlock("file-one")
            .withRequiredQuestionDefinition(fileQuestionDefinition)
            .buildDefinition();

    QuestionAnswerer.answerFileQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileQuestionDefinition.getQuestionPathSegment()),
        "oldKey");

    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileQuestionDefinition.getQuestionPathSegment()),
        ImmutableList.of("file-key", "file-key-2"));

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(service.getStoredFileKeys()).containsOnly("file-key", "file-key-2");
  }

  @Test
  public void getAllQuestions_includesAllQuestions() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.SHOW_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock("visibility question")
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock("enumeration - household members")
            .withVisibilityPredicate(predicate)
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock("repeated - household members name")
            .withRequiredQuestion(testQuestionBank.nameRepeatedApplicantHouseholdMemberName())
            .withAnotherRepeatedBlock("repeated - household members jobs")
            .withRequiredQuestion(testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs())
            .withRepeatedBlock("deeply repeated - household members number days worked")
            .withRequiredQuestion(
                testQuestionBank.numberNestedRepeatedApplicantHouseholdMemberDaysWorked())
            .buildDefinition();

    // Answer predicate question so that the block should be hidden (we expect it to be included
    // even if hidden)
    answerColorQuestion(program.id(), "red");

    // Add repeated entities to applicant data
    Path enumerationPath =
        ApplicantData.APPLICANT_PATH.join(
            testQuestionBank
                .enumeratorApplicantHouseholdMembers()
                .getQuestionDefinition()
                .getQuestionPathSegment());
    applicantData.putString(enumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "first entity");
    applicantData.putString(enumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "second entity");
    applicantData.putString(enumerationPath.atIndex(2).join(Scalar.ENTITY_NAME), "third entity");
    Path deepEnumerationPath =
        enumerationPath
            .atIndex(2)
            .join(
                testQuestionBank
                    .enumeratorNestedApplicantHouseholdMemberJobs()
                    .getQuestionDefinition()
                    .getQuestionPathSegment());
    applicantData.putString(
        deepEnumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "nested first job");
    applicantData.putString(
        deepEnumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "nested second job");

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<ApplicantQuestion> applicantQuestions =
        subject.getAllQuestions().collect(ImmutableList.toImmutableList());

    assertThat(applicantQuestions)
        .hasSize(
            1 // favorite color
                + 1 // household members enumerator
                + 2 * 3 // (household member name and job enumerator) * 3 entities
                + 2 // num days worked for 2 repeated job entities for 1 household member
            );
    ImmutableList<QuestionDefinition> questionDefinitions =
        applicantQuestions.stream()
            .map(aq -> aq.getQuestionDefinition())
            .collect(ImmutableList.toImmutableList());
    assertThat(questionDefinitions)
        .containsExactly(
            testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition(),
            testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition(),
            testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition(),
            testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs().getQuestionDefinition(),
            testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition(),
            testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs().getQuestionDefinition(),
            testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition(),
            testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs().getQuestionDefinition(),
            testQuestionBank
                .numberNestedRepeatedApplicantHouseholdMemberDaysWorked()
                .getQuestionDefinition(),
            testQuestionBank
                .numberNestedRepeatedApplicantHouseholdMemberDaysWorked()
                .getQuestionDefinition());
  }

  @Test
  public void getAllBlocks_includesPreviouslyCompletedBlocks() {
    ProgramDefinition programDefinitionWithStatic =
        ProgramBuilder.newDraftProgram("My Program")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredQuestionDefinition(colorQuestion)
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock("Block three")
            .withRequiredQuestionDefinition(staticQuestion)
            .buildDefinition();
    // Answer first block in a separate program
    answerNameQuestion(programDefinitionWithStatic.id() + 1);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinitionWithStatic,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> allBlocks = subject.getAllActiveBlocks();

    assertThat(allBlocks).hasSize(3);
    assertThat(allBlocks.get(0).getName()).isEqualTo("Block one");
    assertThat(allBlocks.get(1).getName()).isEqualTo("Block two");
    assertThat(allBlocks.get(2).getName()).isEqualTo("Block three");
  }

  @Test
  public void getAllBlocks_onlyStaticBlock() {
    ProgramDefinition programDefinitionWithStatic =
        ProgramBuilder.newDraftProgram("My Program")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(staticQuestion)
            .buildDefinition();

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinitionWithStatic,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> allBlocks = subject.getAllActiveBlocks();

    assertThat(allBlocks).hasSize(1);
    assertThat(allBlocks.get(0).getName()).isEqualTo("Block one");

    ImmutableList<Block> inProgressBlocks = subject.getInProgressBlocks();

    assertThat(inProgressBlocks).hasSize(1);
    assertThat(inProgressBlocks.get(0).getName()).isEqualTo("Block one");

    Optional<Block> firstIncompleteBlock =
        subject.getFirstBlockRequiringAction(/* includeStatic= */ true);
    Optional<Block> firstIncompleteExcludingStatic =
        subject.getFirstBlockRequiringAction(/* includeStatic= */ false);

    assertThat(firstIncompleteBlock.isPresent()).isTrue();
    assertThat(firstIncompleteBlock.get().getName()).isEqualTo("Block one");
    assertThat(firstIncompleteExcludingStatic.isPresent()).isFalse();
  }

  @Test
  public void getAllBlocks_doesNotIncludeBlocksThatAreHidden() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Previous block with color question
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock() // Block with predicate
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(
                addressQuestion) // Include a question that has not been answered
            .buildDefinition();

    // Answer predicate question so that the block should be hidden
    answerColorQuestion(program.id(), "blue");

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> allBlocks = subject.getAllActiveBlocks();

    assertThat(allBlocks).hasSize(1);
  }

  @Test
  public void getAllBlocks_IncludesBlocksThatAreNotHidden() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Previous block with color question
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock() // Block with predicate
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(
                addressQuestion) // Include a question that has not been answered
            .buildDefinition();

    // Answer predicate question so that the block should be hidden
    answerColorQuestion(program.id(), "red");

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> allBlocks = subject.getAllActiveBlocks();

    assertThat(allBlocks).hasSize(2);
  }

  @Test
  public void getAllBlocks_doesNotIncludeRepeatedEntitiesThatAreHidden() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.SHOW_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock("visibility question")
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock("enumeration - household members")
            .withVisibilityPredicate(predicate)
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock("repeated - household members name")
            .withRequiredQuestion(testQuestionBank.nameRepeatedApplicantHouseholdMemberName())
            .withAnotherRepeatedBlock("repeated - household members jobs")
            .withRequiredQuestion(testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs())
            .withRepeatedBlock("deeply repeated - household members number days worked")
            .withRequiredQuestion(
                testQuestionBank.numberNestedRepeatedApplicantHouseholdMemberDaysWorked())
            .buildDefinition();

    // Answer predicate question so that the block should be visible
    answerColorQuestion(program.id(), "blue");

    // Add repeated entities to applicant data
    Path enumerationPath =
        ApplicantData.APPLICANT_PATH.join(
            testQuestionBank
                .enumeratorApplicantHouseholdMembers()
                .getQuestionDefinition()
                .getQuestionPathSegment());
    applicantData.putString(enumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "first entity");
    applicantData.putString(enumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "second entity");
    applicantData.putString(enumerationPath.atIndex(2).join(Scalar.ENTITY_NAME), "third entity");
    Path deepEnumerationPath =
        enumerationPath
            .atIndex(2)
            .join(
                testQuestionBank
                    .enumeratorNestedApplicantHouseholdMemberJobs()
                    .getQuestionDefinition()
                    .getQuestionPathSegment());
    applicantData.putString(
        deepEnumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "nested first job");
    applicantData.putString(
        deepEnumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "nested second job");

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blocks = service.getAllActiveBlocks();

    assertThat(blocks).as("The block count when the Predicate evluates to visible").hasSize(10);

    // Answer predicate question so that the enum should no longer be visible
    answerColorQuestion(program.id(), "red");
    ReadOnlyApplicantProgramService serviceWhenHidden =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blocksWhenHidden = serviceWhenHidden.getAllActiveBlocks();

    assertThat(blocks).isNotEqualTo(blocksWhenHidden);
    assertThat(blocksWhenHidden)
        .as("The block count when the Predicate evluates to hidden")
        .hasSize(1);
  }

  @Test
  public void getAllBlocks_includesBlockWithStaticEvenWhenOthersAreAnswered() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock("Block one") // Previous block with color question
            .withRequiredQuestionDefinition(colorQuestion)
            .withRequiredQuestionDefinition(staticQuestion)
            .withBlock("Block two") // Block required skipped question
            .withRequiredQuestionDefinition(addressQuestion)
            .buildDefinition();

    // Answer color question
    answerColorQuestion(program.id(), "blue");

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<Block> allBlocks = subject.getAllActiveBlocks();
    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);
    Optional<Block> maybeBlockExcludeStatic =
        subject.getFirstBlockRequiringAction(/* includeStatic= */ false);

    assertThat(allBlocks).hasSize(2);
    assertThat(maybeBlock).isNotEmpty();
    assertThat(maybeBlock.get().getName()).isEqualTo("Block one");
    assertThat(maybeBlockExcludeStatic).isNotEmpty();
    assertThat(maybeBlockExcludeStatic.get().getName()).isEqualTo("Block two");
  }

  @Test
  public void getAllBlocks_includesRepeatedBlocks() {
    programDefinition =
        ProgramBuilder.newActiveProgram()
            .withBlock("name")
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .withBlock("address")
            .withRequiredQuestion(testQuestionBank.addressApplicantAddress())
            .withBlock("enumeration - household members")
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock("repeated - household members name")
            .withRequiredQuestion(testQuestionBank.nameRepeatedApplicantHouseholdMemberName())
            .withAnotherRepeatedBlock("repeated - household members jobs")
            .withRequiredQuestion(testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs())
            .withRepeatedBlock("deeply repeated - household members number days worked")
            .withRequiredQuestion(
                testQuestionBank.numberNestedRepeatedApplicantHouseholdMemberDaysWorked())
            .buildDefinition();

    // Add repeated entities to applicant data
    Path enumerationPath =
        ApplicantData.APPLICANT_PATH.join(
            testQuestionBank
                .enumeratorApplicantHouseholdMembers()
                .getQuestionDefinition()
                .getQuestionPathSegment());
    applicantData.putString(enumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "first entity");
    applicantData.putString(enumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "second entity");
    applicantData.putString(enumerationPath.atIndex(2).join(Scalar.ENTITY_NAME), "third entity");
    Path deepEnumerationPath =
        enumerationPath
            .atIndex(2)
            .join(
                testQuestionBank
                    .enumeratorNestedApplicantHouseholdMemberJobs()
                    .getQuestionDefinition()
                    .getQuestionPathSegment());
    applicantData.putString(
        deepEnumerationPath.atIndex(0).join(Scalar.ENTITY_NAME), "nested first job");
    applicantData.putString(
        deepEnumerationPath.atIndex(1).join(Scalar.ENTITY_NAME), "nested second job");

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<Block> blocks = service.getAllActiveBlocks();

    assertThat(blocks).hasSize(11);

    assertThat(blocks.get(3).getId()).isEqualTo("4-0");
    Path questionPath = enumerationPath.atIndex(0).join("household_members_name");
    assertThat(blocks.get(3).getVisibleQuestions().get(0).getContextualizedScalars())
        .containsExactlyInAnyOrderEntriesOf(
            ImmutableMap.of(
                questionPath.join(Scalar.FIRST_NAME), ScalarType.STRING,
                questionPath.join(Scalar.MIDDLE_NAME), ScalarType.STRING,
                questionPath.join(Scalar.LAST_NAME), ScalarType.STRING,
                questionPath.join(Scalar.NAME_SUFFIX), ScalarType.STRING,
                questionPath.join(Scalar.PROGRAM_UPDATED_IN), ScalarType.LONG,
                questionPath.join(Scalar.UPDATED_AT), ScalarType.LONG));

    assertThat(blocks.get(4).getId()).isEqualTo("5-0");
    assertThat(blocks.get(4).isEnumerator()).isTrue();

    assertThat(blocks.get(5).getId()).isEqualTo("4-1");
    questionPath = enumerationPath.atIndex(1).join("household_members_name");
    assertThat(blocks.get(5).getVisibleQuestions().get(0).getContextualizedScalars())
        .containsExactlyInAnyOrderEntriesOf(
            ImmutableMap.of(
                questionPath.join(Scalar.FIRST_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.MIDDLE_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.LAST_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.NAME_SUFFIX),
                ScalarType.STRING,
                questionPath.join(Scalar.PROGRAM_UPDATED_IN),
                ScalarType.LONG,
                questionPath.join(Scalar.UPDATED_AT),
                ScalarType.LONG));

    assertThat(blocks.get(6).getId()).isEqualTo("5-1");
    assertThat(blocks.get(6).isEnumerator()).isTrue();

    assertThat(blocks.get(7).getId()).isEqualTo("4-2");
    questionPath = enumerationPath.atIndex(2).join("household_members_name");
    assertThat(blocks.get(7).getVisibleQuestions().get(0).getContextualizedScalars())
        .containsExactlyInAnyOrderEntriesOf(
            ImmutableMap.of(
                questionPath.join(Scalar.FIRST_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.MIDDLE_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.LAST_NAME),
                ScalarType.STRING,
                questionPath.join(Scalar.NAME_SUFFIX),
                ScalarType.STRING,
                questionPath.join(Scalar.PROGRAM_UPDATED_IN),
                ScalarType.LONG,
                questionPath.join(Scalar.UPDATED_AT),
                ScalarType.LONG));

    assertThat(blocks.get(8).getId()).isEqualTo("5-2");
    assertThat(blocks.get(8).isEnumerator()).isTrue();

    assertThat(blocks.get(9).getId()).isEqualTo("6-2-0");
    questionPath = deepEnumerationPath.atIndex(0).join("household_members_days_worked");
    assertThat(blocks.get(9).getVisibleQuestions().get(0).getContextualizedScalars())
        .containsExactlyInAnyOrderEntriesOf(
            ImmutableMap.of(
                questionPath.join(Scalar.NUMBER),
                ScalarType.LONG,
                questionPath.join(Scalar.PROGRAM_UPDATED_IN),
                ScalarType.LONG,
                questionPath.join(Scalar.UPDATED_AT),
                ScalarType.LONG));

    assertThat(blocks.get(10).getId()).isEqualTo("6-2-1");
    questionPath = deepEnumerationPath.atIndex(1).join("household_members_days_worked");
    assertThat(blocks.get(10).getVisibleQuestions().get(0).getContextualizedScalars())
        .containsExactlyInAnyOrderEntriesOf(
            ImmutableMap.of(
                questionPath.join(Scalar.NUMBER),
                ScalarType.LONG,
                questionPath.join(Scalar.PROGRAM_UPDATED_IN),
                ScalarType.LONG,
                questionPath.join(Scalar.UPDATED_AT),
                ScalarType.LONG));

    RepeatedEntity repeatedEntity = blocks.get(10).getRepeatedEntity().get();
    assertThat(repeatedEntity.index()).isEqualTo(1);
    assertThat(repeatedEntity.entityName()).isEqualTo("nested second job");
    assertThat(repeatedEntity.parent().get().index()).isEqualTo(2);
    assertThat(repeatedEntity.parent().get().entityName()).isEqualTo("third entity");
  }

  @Test
  public void getInProgressBlocks_getsTheApplicantSpecificBlocksForTheProgram() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blockList = subject.getInProgressBlocks();

    assertThat(blockList).hasSize(2);
    Block block = blockList.get(0);
    assertThat(block.getName()).isEqualTo("Block one");
  }

  @Test
  public void getInProgressBlocks_doesNotIncludeCompleteBlocks() {
    // Answer block one questions
    answerNameQuestion(programDefinition.id() + 1);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blockList = subject.getInProgressBlocks();

    assertThat(blockList).hasSize(1);
    assertThat(blockList.get(0).getName()).isEqualTo("Block two");
  }

  @Test
  public void getInProgressBlocks_returnsEmptyListIfAllBlocksCompletedInAnotherProgram() {
    // Answer all questions for a different program.
    answerNameQuestion(programDefinition.id() + 1);
    answerColorQuestion(programDefinition.id() + 1);
    answerAddressQuestion(programDefinition.id() + 1);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blockList = subject.getInProgressBlocks();

    assertThat(blockList).isEmpty();
  }

  @Test
  public void getInProgressBlocks_includesBlocksThatWereCompletedInThisProgram() {
    // Answer block 1 questions in this program session
    answerNameQuestion(programDefinition.id());

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<Block> blockList = subject.getInProgressBlocks();

    // Block 1 should still be there
    assertThat(blockList).hasSize(2);
    Block block = blockList.get(0);
    assertThat(block.getName()).isEqualTo("Block one");
  }

  @Test
  public void getInProgressBlocks_includesBlocksThatWerePartiallyCompletedInAnotherProgram() {
    // Answer one of block 2 questions in another program
    answerAddressQuestion(programDefinition.id() + 1);

    // Answer the other block 2 questions in this program session
    answerColorQuestion(programDefinition.id());

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<Block> blockList = subject.getInProgressBlocks();

    // Block 1 should still be there
    Block block = blockList.get(0);
    assertThat(block.getName()).isEqualTo("Block one");

    // Block 2 should still be there, even though it was partially completed by another program.
    assertThat(blockList).hasSize(2);
  }

  @Test
  public void getInProgressBlocks_handlesBlockWithShowBlockActionPredicate() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.SHOW_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Previous block with color question
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock() // Block with predicate
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(
                addressQuestion) // Include a question that has not been answered
            .buildDefinition();

    // Answer "blue" to the question - the predicate is true, so we should show the block.
    answerColorQuestion(program.id(), "blue");
    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(service.getInProgressBlocks()).hasSize(2);

    // Answer "green" to the question - the predicate is now false, so we should not show the block.
    answerColorQuestion(program.id(), "green");
    service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(service.getInProgressBlocks()).hasSize(1);
  }

  @Test
  public void getInProgressBlocks_handlesBlockWithHideBlockActionPredicate() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock()
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(
                addressQuestion) // Include a skipped question so the block is incomplete
            .buildDefinition();

    // Answer "blue" to the question - the predicate is true, so we should hide the block.
    answerColorQuestion(program.id(), "blue");
    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(service.getInProgressBlocks()).hasSize(1);

    // Answer "green" to the question - the predicate is now false, so we should show the block.
    answerColorQuestion(program.id(), "green");
    service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(service.getInProgressBlocks()).hasSize(2);
  }

  @Test
  public void getInProgressBlocks_predicateAnswerUndefined_includesBlockInList() {
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestion.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Block is completed
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock() // Block incomplete; this is what predicate is based on
            .withRequiredQuestionDefinition(colorQuestion)
            .withBlock()
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(
                addressQuestion) // Include a skipped question so the block is incomplete
            .buildDefinition();

    // The color question is not answered yet - we should default to show the block that uses the
    // color question in a predicate.
    answerNameQuestion(program.id());
    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(service.getInProgressBlocks()).hasSize(3);
  }

  @Test
  public void getAllActiveBlocks_predicateOnRepeatedQuestion() {
    QuestionDefinition enumeratorQuestion =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    QuestionDefinition repeatedNumberQuestion =
        testQuestionBank.numberRepeatedHouseholdMemberNumber().getQuestionDefinition();
    QuestionDefinition repeatedTextQuestion =
        testQuestionBank
            .textRepeatedApplicantHouseholdMemberFavoriteShape()
            .getQuestionDefinition();
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    repeatedNumberQuestion.getId(),
                    Scalar.NUMBER,
                    Operator.GREATER_THAN,
                    PredicateValue.of(5))),
            PredicateAction.SHOW_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock("enumerator")
            .withRequiredQuestionDefinition(enumeratorQuestion)
            .withRepeatedBlock("repeated")
            .withRequiredQuestionDefinition(repeatedNumberQuestion)
            .withAnotherRepeatedBlock("repeated follow-up")
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(repeatedTextQuestion)
            .withBlock("after enumerator")
            .withVisibilityPredicate(predicate)
            .withRequiredQuestionDefinition(colorQuestion)
            .buildDefinition();

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorQuestion.getQuestionPathSegment());
    QuestionAnswerer.answerEnumeratorQuestion(
        applicantData, enumeratorPath, ImmutableList.of("member one", "member two"));
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        enumeratorPath.atIndex(0).join(repeatedNumberQuestion.getQuestionPathSegment()),
        10);
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        enumeratorPath.atIndex(1).join(repeatedNumberQuestion.getQuestionPathSegment()),
        1);

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Function<Block, String> nameWithEntity =
        block ->
            block.getName()
                + block
                    .getRepeatedEntity()
                    .map(entity -> " (" + entity.entityName() + ")")
                    .orElse("");

    // The repeated follow-up block reads the number answered for its own household member, so it's
    // shown only for the member whose number is over 5.
    assertThat(service.getAllActiveBlocks().stream().map(nameWithEntity))
        .containsExactly(
            "enumerator",
            "repeated (member one)",
            "repeated follow-up (member one)",
            "repeated (member two)");
    assertThat(service.getAllHiddenBlocks().stream().map(nameWithEntity))
        .containsExactlyInAnyOrder(
            "repeated follow-up (member two)",
            // TODO(#14624): While we are fabricating the circumstance of the issue
            // this test asserts the circumstances of it, that when an inaccessible
            // question is used in visibility predicates that the result is incorrect.
            // A valid value exists but the predicate doesn't show as configured.
            "after enumerator");
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_hasAnsweredEligibilityQuestionsIneligibleAndGatingEligibility_isTrue() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(true).build();

    // Answer the question with ineligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        2);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isTrue();
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_hasAnsweredEligibilityQuestionsEligibleAndGatingEligibility_isTrue() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(true).build();

    // Answer the question with eligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        5);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isTrue();
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_noAnsweredEligibilityQuestionsAndGatingEligibility_isFalse() {
    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(true).build();

    // no questions answered

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isFalse();
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_hasAnsweredEligibilityQuestionsIneligibleAndNoGatingEligibility_isFalse() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(false).build();

    // Answer the question with ineligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        2);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isFalse();
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_hasAnsweredEligibilityQuestionsEligibleAndNoGatingEligibility_isTrue() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(false).build();

    // Answer the question with eligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        5);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isTrue();
  }

  @Test
  public void
      shouldDisplayEligibilityMessage_noAnsweredEligibilityQuestionsAndNoGatingEligibility_isFalse() {
    programDefinition =
        createProgramWithEligibilityConditions().toBuilder().setEligibilityIsGating(false).build();

    // no questions answered

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.shouldDisplayEligibilityMessage()).isFalse();
  }

  @Test
  public void getIneligibleQuestionsForProgram_doesNotIncludeUnansweredQuestions() {
    programDefinition = createProgramWithEligibilityConditions();

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<ApplicantQuestion> eligibilityQuestions = subject.getIneligibleQuestions();

    // The number question should not be in the list of eligibility questions, since the question
    // hasn't been answered.
    assertThat(eligibilityQuestions).hasSize(0);
  }

  @Test
  public void getIneligibleQuestionsForProgram_includesQuestionsWithIneligibleAnswers() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition = createProgramWithEligibilityConditions();

    // Answer the question with ineligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        2);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<ApplicantQuestion> eligibilityQuestions = subject.getIneligibleQuestions();

    // The number question should be in the list of eligibility questions, since the answer makes
    // the applicant not eligible.
    assertThat(eligibilityQuestions).hasSize(1);
    assertThat(eligibilityQuestions.stream().findFirst().get().getQuestionDefinition())
        .isEqualTo(testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition());
  }

  @Test
  public void getIneligibleQuestionsForProgram_doesNotIncludeQuestionsWithEligibleAnswers() {
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();

    programDefinition = createProgramWithEligibilityConditions();

    // Answer the question with eligible answer
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        5);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<ApplicantQuestion> eligibilityQuestions = subject.getIneligibleQuestions();

    // The number question should not be in the list of eligibility questions, since the answer
    // makes the applicant eligible.
    assertThat(eligibilityQuestions).hasSize(0);
  }

  @Test
  public void getActiveAndCompletedInProgramBlockCount_withSkippedOptional() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Block is completed
            .withQuestionDefinition(nameQuestion, /* optional= */ true)
            .withBlock() // Block incomplete; this is what predicate is based on
            .withQuestionDefinition(colorQuestion, /* optional= */ false)
            .buildDefinition();
    QuestionAnswerer.addMetadata(
        applicantData,
        nameQuestion.getContextualizedPath(Optional.empty(), ApplicantData.APPLICANT_PATH),
        program.id(),
        0L);

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(service.getActiveAndCompletedInProgramBlockCount()).isEqualTo(1);
  }

  @Test
  public void getActiveAndCompletedInProgramBlockCount_withSkippedOptionalInDifferentProgram() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Block is completed
            .withQuestionDefinition(nameQuestion, /* optional= */ true)
            .withBlock() // Block incomplete; this is what predicate is based on
            .withQuestionDefinition(colorQuestion, /* optional= */ false)
            .buildDefinition();
    QuestionAnswerer.addMetadata(
        applicantData,
        nameQuestion.getContextualizedPath(Optional.empty(), ApplicantData.APPLICANT_PATH),
        program.id() + 1,
        0L);

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(service.getActiveAndCompletedInProgramBlockCount()).isEqualTo(0);
  }

  @Test
  public void getActiveAndCompletedInProgramBlockCount_withRequiredSkipped() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock() // Block is completed
            .withQuestionDefinition(nameQuestion, /* optional= */ false)
            .withBlock() // Block incomplete; this is what predicate is based on
            .withQuestionDefinition(colorQuestion, /* optional= */ false)
            .buildDefinition();
    QuestionAnswerer.addMetadata(
        applicantData,
        nameQuestion.getContextualizedPath(Optional.empty(), ApplicantData.APPLICANT_PATH),
        program.id(),
        0L);

    ReadOnlyApplicantProgramService service =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            program,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(service.getActiveAndCompletedInProgramBlockCount()).isEqualTo(0);
  }

  @Test
  public void getActiveBlock_blockExists_returnsTheBlock() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getActiveBlock("1");

    assertThat(maybeBlock).isPresent();
    assertThat(maybeBlock.get().getId()).isEqualTo("1");
  }

  @Test
  public void getActiveBlock_blockNotInList_returnsEmpty() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getActiveBlock("111");

    assertThat(maybeBlock).isEmpty();
  }

  @Test
  public void getBlockAfter_thereExistsABlockAfter_returnsTheBlockAfterTheGivenBlock() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getInProgressBlockAfter("1");

    assertThat(maybeBlock).isPresent();
    assertThat(maybeBlock.get().getId()).isEqualTo("2");
  }

  @Test
  public void getBlockAfter_argIsLastBlock_returnsEmpty() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getInProgressBlockAfter("321");

    assertThat(maybeBlock).isEmpty();
  }

  @Test
  public void getBlockAfter_emptyBlocks_returnsEmpty() {
    ApplicantModel newApplicant = new ApplicantModel();
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            newApplicant,
            newApplicant.getApplicantData(),
            ProgramDefinition.builder()
                .setId(123L)
                .setAdminName("Admin program name")
                .setAdminDescription("Admin description")
                .setLocalizedName(LocalizedStrings.of(Locale.US, "The Program"))
                .setLocalizedDescription(
                    LocalizedStrings.of(Locale.US, "This program is for testing."))
                .setLocalizedShortDescription(LocalizedStrings.of(Locale.US, "Short description"))
                .setExternalLink("")
                .setDisplayMode(DisplayMode.PUBLIC)
                .setProgramType(ProgramType.DEFAULT)
                .setEligibilityIsGating(true)
                .setLoginOnly(false)
                .setAcls(new ProgramAcls())
                .setCategories(ImmutableList.of())
                .setApplicationSteps(ImmutableList.of(new ApplicationStep("title", "description")))
                .setBridgeDefinitions(ImmutableMap.of())
                .build(),
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getInProgressBlockAfter("321");

    assertThat(maybeBlock).isEmpty();
  }

  @Test
  public void getFirstIncompleteBlock_firstIncompleteBlockReturned() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);

    assertThat(maybeBlock).isNotEmpty();
    assertThat(maybeBlock.get().getName()).isEqualTo("Block one");
  }

  @Test
  public void getFirstIncompleteBlock_returnsFirstIncompleteIfFirstBlockCompleted() {
    // Answer the first block in this program - it will still be in getInProgressBlocks;
    answerNameQuestion(programDefinition.id());

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getInProgressBlocks().get(0).getName()).isEqualTo("Block one");

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);

    assertThat(maybeBlock).isNotEmpty();
    assertThat(maybeBlock.get().getName()).isEqualTo("Block two");
  }

  @Test
  public void
      getFirstBlockRequiringAction_returnsBlockWithUncorrectedAddress_whenAddressPreFilled() {
    ProgramDefinition programWithCorrection =
        ProgramBuilder.newDraftProgram("Program with correction")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .buildDefinition();

    // Answer all questions in a DIFFERENT program (without correction).
    long otherProgramId = programWithCorrection.id() + 1;
    answerNameQuestion(otherProgramId);
    answerAddressQuestion(otherProgramId);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programWithCorrection,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);

    assertThat(maybeBlock).isNotEmpty();
    assertThat(maybeBlock.get().getName()).isEqualTo("Block two");
  }

  @Test
  public void getFirstBlockRequiringAction_skipsBlockWithCorrectedAddress() {
    ProgramDefinition programWithCorrection =
        ProgramBuilder.newDraftProgram("Program with corrected address")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .buildDefinition();

    answerNameQuestion(programWithCorrection.id());

    Path addressPath = Path.create("applicant.applicant_address");
    QuestionAnswerer.answerAddressQuestion(
        applicantData,
        addressPath,
        "123 Rhode St.",
        "",
        "Seattle",
        "WA",
        "12345",
        "Corrected",
        47.6,
        -122.3,
        1234L,
        ImmutableList.of());
    QuestionAnswerer.addMetadata(applicantData, addressPath, programWithCorrection.id(), 12345L);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programWithCorrection,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);

    assertThat(maybeBlock).isEmpty();
  }

  @Test
  public void getFirstBlockRequiringAction_skipsBlockWithCorrectedAddress_fromAnotherProgram() {
    ProgramDefinition programWithCorrection1 =
        ProgramBuilder.newDraftProgram("Program with corrected address 1")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .buildDefinition();

    ProgramDefinition programWithCorrection2 =
        ProgramBuilder.newDraftProgram("Program with corrected address 2")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withBlock("Block two")
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .buildDefinition();

    answerNameQuestion(programWithCorrection1.id());

    Path addressPath = Path.create("applicant.applicant_address");
    QuestionAnswerer.answerAddressQuestion(
        applicantData,
        addressPath,
        "123 Rhode St.",
        "",
        "Seattle",
        "WA",
        "12345",
        "Corrected",
        47.6,
        -122.3,
        1234L,
        ImmutableList.of());
    QuestionAnswerer.addMetadata(applicantData, addressPath, programWithCorrection1.id(), 12345L);

    answerNameQuestion(programWithCorrection2.id());

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programWithCorrection2,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ true);

    assertThat(maybeBlock).isEmpty();
  }

  @Test
  public void preferredLanguageSupported_returnsTrueForDefaults() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(subject.preferredLanguageSupported()).isTrue();
  }

  @Test
  public void preferredLanguageSupported_returnsFalseForUnsupportedLang() {
    applicantData.setPreferredLocale(Locale.CHINESE);

    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.preferredLanguageSupported()).isFalse();
  }

  @Parameters({"true", "false"})
  @Test
  public void getSummaryDataOnlyActive_returnsCompletedData(boolean multipleFilesEnabled) {
    // Create a program with lots of questions
    QuestionDefinition singleSelectQuestionDefinition =
        testQuestionBank.radioApplicantFavoriteSeason().getQuestionDefinition();
    QuestionDefinition multiSelectQuestionDefinition =
        testQuestionBank.checkboxApplicantKitchenTools().getQuestionDefinition();
    QuestionDefinition fileQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    QuestionDefinition enumeratorQuestionDefinition =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    QuestionDefinition repeatedQuestionDefinition =
        testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition();
    QuestionDefinition newFlowEnumeratorQuestionDefinition =
        testQuestionBank.enumeratorWithInitialQuestion(QuestionType.TEXT).getQuestionDefinition();
    QuestionDefinition initialQuestionDefinition =
        instanceOf(QuestionRepository.class)
            .lookupQuestionSync(
                newFlowEnumeratorQuestionDefinition.getEnumeratorInitialQuestionId().orElseThrow())
            .orElseThrow()
            .getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withLocalizedName(Locale.GERMAN, "Mein Programm")
            .withBlock("Block one")
            .withRequiredQuestionDefinitions(
                ImmutableList.of(
                    nameQuestion,
                    colorQuestion,
                    addressQuestion,
                    singleSelectQuestionDefinition,
                    multiSelectQuestionDefinition))
            .withBlock("file")
            .withRequiredQuestionDefinition(fileQuestionDefinition)
            .withBlock("enumerator")
            .withRequiredQuestionDefinition(enumeratorQuestionDefinition)
            .withRepeatedBlock("repeated")
            .withRequiredQuestionDefinition(repeatedQuestionDefinition)
            .withBlock("new flow enumerator")
            .withRequiredQuestionDefinitions(
                ImmutableList.of(newFlowEnumeratorQuestionDefinition, initialQuestionDefinition))
            .buildDefinition();
    answerNameQuestion(programDefinition.id());
    answerColorQuestion(programDefinition.id());
    answerAddressQuestion(programDefinition.id());

    // Answer the questions
    QuestionAnswerer.answerSingleSelectQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(singleSelectQuestionDefinition.getQuestionPathSegment()),
        1L);
    QuestionAnswerer.answerMultiSelectQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(multiSelectQuestionDefinition.getQuestionPathSegment()),
        0,
        1L);
    QuestionAnswerer.answerMultiSelectQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(multiSelectQuestionDefinition.getQuestionPathSegment()),
        1,
        2L);
    if (multipleFilesEnabled) {
      QuestionAnswerer.answerFileQuestionWithMultipleUpload(
          applicantData,
          ApplicantData.APPLICANT_PATH.join(fileQuestionDefinition.getQuestionPathSegment()),
          ImmutableList.of("file-key-1", "file-key-2"));
    } else {
      QuestionAnswerer.answerFileQuestion(
          applicantData,
          ApplicantData.APPLICANT_PATH.join(fileQuestionDefinition.getQuestionPathSegment()),
          "file-key");
    }

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorQuestionDefinition.getQuestionPathSegment());
    QuestionAnswerer.answerEnumeratorQuestion(
        applicantData, enumeratorPath, ImmutableList.of("enum one", "enum two"));
    QuestionAnswerer.answerNameQuestion(
        applicantData,
        enumeratorPath.atIndex(0).join(repeatedQuestionDefinition.getQuestionPathSegment()),
        "first",
        "middle",
        "last",
        "suffix");
    QuestionAnswerer.answerNameQuestion(
        applicantData,
        enumeratorPath.atIndex(1).join(repeatedQuestionDefinition.getQuestionPathSegment()),
        "foo",
        "bar",
        "baz",
        "qux");

    // The new flow enumerator's entities are answered through its initial question, per entity.
    Path newFlowEnumeratorPath =
        ApplicantData.APPLICANT_PATH.join(
            newFlowEnumeratorQuestionDefinition.getQuestionPathSegment());
    QuestionAnswerer.answerEnumeratorQuestion(
        applicantData, newFlowEnumeratorPath, ImmutableList.of("plant one"));
    QuestionAnswerer.answerTextQuestion(
        applicantData,
        newFlowEnumeratorPath.atIndex(0).join(initialQuestionDefinition.getQuestionPathSegment()),
        "plant one");

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(10);
    assertThat(result.get(0).answerText()).isEqualTo("Alice Middle Last Jr.");
    assertThat(result.get(1).answerText()).isEqualTo("mauve");
    assertThat(result.get(2).answerText()).isEqualTo("123 Rhode St.\nSeattle, WA 12345");

    // Check single and multi select answers
    assertThat(result.get(3).questionIndex()).isEqualTo(3);
    assertThat(result.get(4).questionIndex()).isEqualTo(4);

    // check file answer
    assertThat(result.get(5).questionIndex()).isEqualTo(0);

    // Check enumerator and repeated answers
    assertThat(result.get(6).questionIndex()).isEqualTo(0);
    assertThat(result.get(7).questionIndex()).isEqualTo(0);
    assertThat(result.get(8).questionIndex()).isEqualTo(0);

    // Check the new flow enumerator is included and its initial question is not, since the initial
    // question's answers are shown under the enumerator
    assertThat(result.get(9).questionDefinition().getId())
        .isEqualTo(newFlowEnumeratorQuestionDefinition.getId());
    assertThat(result.get(9).answerText()).isEqualTo("plant one");

    // The admin summary also omits the initial question
    assertThat(subject.getSummaryDataOnlyActiveForAdmin())
        .extracting(answerData -> answerData.questionDefinition().getId())
        .containsExactlyElementsOf(
            result.stream()
                .map(answerData -> answerData.questionDefinition().getId())
                .collect(ImmutableList.toImmutableList()))
        .doesNotContain(initialQuestionDefinition.getId());

    for (int i = 0; i < result.size(); ++i) {
      assertThat(result.get(i).isEligible())
          .withFailMessage("Result index %d should be eligible", i)
          .isTrue();
    }
  }

  @Test
  public void getSummaryDataOnlyActive_returnsKeysForUploadedFileForSingleFile() {
    // Create a program with a fileupload question and a non-fileupload question
    QuestionDefinition fileUploadQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withRequiredQuestionDefinition(fileUploadQuestionDefinition)
            .buildDefinition();
    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerFileQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileUploadQuestionDefinition.getQuestionPathSegment()),
        "test-file-key");

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(2);
    // Non-fileupload question does not have a file key
    assertThat(result.get(0).encodedFileKey()).isEmpty();
    // Fileupload question has a file key
    assertThat(result.get(1).encodedFileKey()).isNotEmpty();
  }

  @Test
  public void getSummaryDataOnlyActive_returnsKeysForUploadedFiles() {
    // Create a program with a fileupload question and a non-fileupload question
    QuestionDefinition fileUploadQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withRequiredQuestionDefinition(fileUploadQuestionDefinition)
            .buildDefinition();
    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileUploadQuestionDefinition.getQuestionPathSegment()),
        ImmutableList.of("file-key-1", "file-key-2"));

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(2);
    assertThat(result.get(0).encodedFileKeys()).isEmpty();
    assertThat(result.get(1).encodedFileKeys()).containsExactly("file-key-1", "file-key-2");

    // When no original filenames are set, then the file-key is returned as the filename.
    assertThat(result.get(0).fileNames()).isEmpty();
    assertThat(result.get(1).fileNames()).containsExactly("file-key-1", "file-key-2");
  }

  @Test
  public void getSummaryDataOnlyActive_returnsFileNamesForUploadedFiles() {
    // Create a program with a fileupload question and a non-fileupload question
    QuestionDefinition fileUploadQuestionDefinition =
        testQuestionBank.fileUploadApplicantFile().getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(nameQuestion)
            .withRequiredQuestionDefinition(fileUploadQuestionDefinition)
            .buildDefinition();
    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileUploadQuestionDefinition.getQuestionPathSegment()),
        ImmutableList.of("file-key-1", "file-key-2"));
    QuestionAnswerer.answerFileQuestionWithMultipleUploadOriginalNames(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(fileUploadQuestionDefinition.getQuestionPathSegment()),
        ImmutableList.of("file-name-1", "file-name-2"));

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(2);
    // The file set will be returned (as expected)
    assertThat(result.get(0).encodedFileKeys()).isEmpty();
    assertThat(result.get(1).encodedFileKeys()).containsExactly("file-key-1", "file-key-2");

    // The set original filenames will be returned (instead of the filekeys)
    assertThat(result.get(0).fileNames()).isEmpty();
    assertThat(result.get(1).fileNames()).containsExactly("file-name-1", "file-name-2");
  }

  @Test
  @Parameters({"5, true", "1, false"})
  public void getSummaryDataOnlyActive_isEligible(long answer, boolean expectedResult) {
    // Create a program with an eligibility condition == 5 and answer it with different values.
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    numberQuestionDefinition.getId(),
                    Scalar.NUMBER,
                    Operator.EQUAL_TO,
                    PredicateValue.of("5"))),
            PredicateAction.SHOW_BLOCK);

    EligibilityDefinition eligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(predicate).build();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(numberQuestionDefinition)
            .withEligibilityDefinition(eligibilityDefinition)
            .buildDefinition();

    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        answer);

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(1);
    assertThat(result.get(0).isEligible()).isEqualTo(expectedResult);
  }

  @Test
  public void getSummaryDataOnlyActive_returnsWithEmptyData() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<AnswerData> result = subject.getSummaryDataOnlyActive();

    assertThat(result).hasSize(3);
    assertThat(result.get(0).answerText()).isEqualTo("");
    assertThat(result.get(1).answerText()).isEqualTo("-");
    assertThat(result.get(2).answerText()).isEqualTo("");
  }

  @Test
  public void getBlockIndex() {
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getBlockIndex("1")).isEqualTo(0);
    assertThat(subject.getBlockIndex("2")).isEqualTo(1);
    assertThat(subject.getBlockIndex("not a real block id")).isEqualTo(-1);
  }

  @Test
  @Parameters({"5, true", "1, false"})
  public void getIsApplicationEligible(long answer, boolean expectedResult) {
    // Create a program with an eligibility condition == 5 and answer it with different values.
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    numberQuestionDefinition.getId(),
                    Scalar.NUMBER,
                    Operator.EQUAL_TO,
                    PredicateValue.of("5"))),
            PredicateAction.SHOW_BLOCK);

    EligibilityDefinition eligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(predicate).build();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(numberQuestionDefinition)
            .withEligibilityDefinition(eligibilityDefinition)
            .buildDefinition();

    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        answer);

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(subject.isApplicationEligible()).isEqualTo(expectedResult);
  }

  @Test
  @Parameters({"5, blue, false", "5, purple, true", "1, blue, true"})
  public void getIsApplicationNotEligible(
      long numberAnswer, String textAnswer, boolean expectedResult) {
    // Create a program with one block that has an eligibility condition == 5
    // and another with eligibility condition == "blue" answer it with different values.

    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();
    PredicateDefinition numberPredicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    numberQuestionDefinition.getId(),
                    Scalar.NUMBER,
                    Operator.EQUAL_TO,
                    PredicateValue.of("5"))),
            PredicateAction.SHOW_BLOCK);

    QuestionDefinition colorQuestionDefinition =
        testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition();
    PredicateDefinition colorPredicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestionDefinition.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);

    EligibilityDefinition numberEligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(numberPredicate).build();
    EligibilityDefinition colorEligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(colorPredicate).build();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(numberQuestionDefinition)
            .withEligibilityDefinition(numberEligibilityDefinition)
            .withBlock("Block two")
            .withRequiredQuestionDefinition(colorQuestionDefinition)
            .withEligibilityDefinition(colorEligibilityDefinition)
            .buildDefinition();

    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        numberAnswer);
    QuestionAnswerer.answerTextQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(colorQuestionDefinition.getQuestionPathSegment()),
        textAnswer);

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(subject.isApplicationNotEligible()).isEqualTo(expectedResult);
  }

  @Test
  @Parameters({"5, false", "1, true"})
  public void getIsApplicationNotEligible_oneBlockUnanswered(
      long numberAnswer, boolean expectedResult) {
    // Create a program with one block that has an eligibility condition == 5
    // and another with eligibility condition == "blue" answer only the first
    // block with different values.

    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();
    PredicateDefinition numberPredicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    numberQuestionDefinition.getId(),
                    Scalar.NUMBER,
                    Operator.EQUAL_TO,
                    PredicateValue.of("5"))),
            PredicateAction.SHOW_BLOCK);

    QuestionDefinition colorQuestionDefinition =
        testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition();
    PredicateDefinition colorPredicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    colorQuestionDefinition.getId(),
                    Scalar.TEXT,
                    Operator.EQUAL_TO,
                    PredicateValue.of("blue"))),
            PredicateAction.HIDE_BLOCK);

    EligibilityDefinition numberEligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(numberPredicate).build();
    EligibilityDefinition colorEligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(colorPredicate).build();
    programDefinition =
        ProgramBuilder.newDraftProgram("My Program")
            .withBlock("Block one")
            .withRequiredQuestionDefinition(numberQuestionDefinition)
            .withEligibilityDefinition(numberEligibilityDefinition)
            .withBlock("Block two")
            .withRequiredQuestionDefinition(colorQuestionDefinition)
            .withEligibilityDefinition(colorEligibilityDefinition)
            .buildDefinition();

    // Answer the questions
    answerNameQuestion(programDefinition.id());
    QuestionAnswerer.answerNumberQuestion(
        applicantData,
        ApplicantData.APPLICANT_PATH.join(numberQuestionDefinition.getQuestionPathSegment()),
        numberAnswer);

    // Test the summary data
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(subject.isApplicationNotEligible()).isEqualTo(expectedResult);
  }

  @Test
  public void
      getFirstBlockRequiringAction_legacyEntitiesInThisProgram_withFlagOn_returnsEnumerator() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id());
    ReadOnlyApplicantProgramService subject = subjectWithEnumeratorImprovements();

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ false);

    assertThat(maybeBlock).isPresent();
    assertThat(maybeBlock.get().getName()).isEqualTo("Enumerator block");
    assertThat(subject.getActiveAndCompletedInProgramBlockCount()).isEqualTo(1);
  }

  @Test
  public void
      getFirstBlockRequiringAction_legacyEntitiesInAnotherProgram_withFlagOn_returnsEnumerator() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id() + 1);
    ReadOnlyApplicantProgramService subject = subjectWithEnumeratorImprovements();

    Optional<Block> maybeBlock = subject.getFirstBlockRequiringAction(/* includeStatic= */ false);

    assertThat(maybeBlock).isPresent();
    assertThat(maybeBlock.get().getName()).isEqualTo("Enumerator block");
  }

  @Test
  public void getFirstBlockRequiringAction_legacyEntities_withFlagOff_returnsEmpty() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id());
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(subject.getFirstBlockRequiringAction(/* includeStatic= */ false)).isEmpty();
    assertThat(subject.getActiveAndCompletedInProgramBlockCount()).isEqualTo(2);
  }

  @Test
  public void getInProgressBlockAfter_legacyEntitiesInAnotherProgram_withFlagOff_returnsEmpty() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id() + 1);
    ReadOnlyApplicantProgramService subject =
        new ReadOnlyApplicantProgramService(
            jsonPathPredicateGeneratorFactory,
            applicant,
            applicantData,
            programDefinition,
            /* failedUpdates= */ ImmutableMap.of(),
            /* enumeratorImprovementsEnabled= */ false);

    // The enumerator block was completed in another program, so it's skipped.
    assertThat(subject.getInProgressBlockAfter("1")).isEmpty();
  }

  @Test
  public void
      getInProgressBlockAfter_legacyEntitiesInAnotherProgram_withFlagOn_returnsEnumerator() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id() + 1);
    ReadOnlyApplicantProgramService subject = subjectWithEnumeratorImprovements();

    // The initial question still needs an answer for each entity.
    Optional<Block> maybeBlock = subject.getInProgressBlockAfter("1");
    assertThat(maybeBlock).isPresent();
    assertThat(maybeBlock.get().getName()).isEqualTo("Enumerator block");
  }

  @Test
  public void getFirstBlockRequiringAction_initialQuestionAnswered_withFlagOn_returnsEmpty() {
    programDefinition = setUpProgramWithInitialQuestionEnumerator();
    answerNameQuestion(programDefinition.id());
    answerEnumeratorWithLegacyInput(/* programId= */ programDefinition.id());
    for (int i = 0; i < 2; i++) {
      Path initialQuestionPath =
          initialQuestionEnumeratorPath().atIndex(i).join(initialQuestion.getQuestionPathSegment());
      QuestionAnswerer.answerTextQuestion(applicantData, initialQuestionPath, "plant " + i);
      QuestionAnswerer.addMetadata(
          applicantData, initialQuestionPath, programDefinition.id(), 12345L);
    }
    ReadOnlyApplicantProgramService subject = subjectWithEnumeratorImprovements();

    assertThat(subject.getFirstBlockRequiringAction(/* includeStatic= */ false)).isEmpty();
  }

  /**
   * Sets up a program with a name block followed by an enumerator block whose enumerator has a text
   * initial question.
   */
  private ProgramDefinition setUpProgramWithInitialQuestionEnumerator() {
    initialQuestionEnumerator =
        testQuestionBank.enumeratorWithInitialQuestion(QuestionType.TEXT).getQuestionDefinition();
    initialQuestion =
        instanceOf(QuestionRepository.class)
            .lookupQuestionSync(
                initialQuestionEnumerator.getEnumeratorInitialQuestionId().orElseThrow())
            .orElseThrow()
            .getQuestionDefinition();
    return ProgramBuilder.newDraftProgram("My Program")
        .withBlock("Name block")
        .withRequiredQuestionDefinition(nameQuestion)
        .withBlock("Enumerator block")
        .withRequiredQuestionDefinitions(
            ImmutableList.of(initialQuestionEnumerator, initialQuestion))
        .buildDefinition();
  }

  /**
   * Builds the service for {@code programDefinition} as it is built for a request that has the
   * enumerator improvements flag on.
   */
  private ReadOnlyApplicantProgramService subjectWithEnumeratorImprovements() {
    return new ReadOnlyApplicantProgramService(
        jsonPathPredicateGeneratorFactory,
        applicant,
        applicantData,
        programDefinition,
        /* failedUpdates= */ ImmutableMap.of(),
        /* enumeratorImprovementsEnabled= */ true);
  }

  private Path initialQuestionEnumeratorPath() {
    return ApplicantData.APPLICANT_PATH.join(initialQuestionEnumerator.getQuestionPathSegment());
  }

  /**
   * Saves entity names the way the legacy free-text input does (e.g. with the enumerator
   * improvements flag off): on the enumerator question only, with nothing at the initial question's
   * path.
   */
  private void answerEnumeratorWithLegacyInput(long programId) {
    QuestionAnswerer.answerEnumeratorQuestion(
        applicantData, initialQuestionEnumeratorPath(), ImmutableList.of("Alice", "Bob"));
    QuestionAnswerer.addMetadata(
        applicantData, initialQuestionEnumeratorPath().atIndex(0), programId, 12345L);
  }

  private void answerNameQuestion(long programId) {
    Path path = Path.create("applicant.applicant_name");
    QuestionAnswerer.answerNameQuestion(applicantData, path, "Alice", "Middle", "Last", "Jr.");
    QuestionAnswerer.addMetadata(applicantData, path, programId, 12345L);
  }

  private void answerColorQuestion(long programId) {
    answerColorQuestion(programId, "mauve");
  }

  private void answerColorQuestion(long programId, String color) {
    Path path = Path.create("applicant.applicant_favorite_color");
    QuestionAnswerer.answerTextQuestion(applicantData, path, "mauve");
    QuestionAnswerer.answerTextQuestion(applicantData, path, color);
    QuestionAnswerer.addMetadata(applicantData, path, programId, 12345L);
  }

  private void answerAddressQuestion(long programId) {
    Path path = Path.create("applicant.applicant_address");
    QuestionAnswerer.answerAddressQuestion(
        applicantData, path, "123 Rhode St.", "", "Seattle", "WA", "12345");
    QuestionAnswerer.addMetadata(applicantData, path, programId, 12345L);
  }

  private ProgramDefinition createProgramWithEligibilityConditions() {
    // Create an eligibility condition with number question == 5.
    QuestionDefinition numberQuestionDefinition =
        testQuestionBank.numberApplicantJugglingNumber().getQuestionDefinition();
    PredicateDefinition numberPredicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    numberQuestionDefinition.getId(),
                    Scalar.NUMBER,
                    Operator.EQUAL_TO,
                    PredicateValue.of("5"))),
            PredicateAction.SHOW_BLOCK);

    EligibilityDefinition eligibilityDefinition =
        EligibilityDefinition.builder().setPredicate(numberPredicate).build();
    return ProgramBuilder.newDraftProgram("My Program")
        .withBlock("Block one")
        .withRequiredQuestionDefinition(numberQuestionDefinition)
        .withEligibilityDefinition(eligibilityDefinition)
        .buildDefinition();
  }
}
