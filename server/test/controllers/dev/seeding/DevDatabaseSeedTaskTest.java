package controllers.dev.seeding;

import static controllers.dev.seeding.SampleQuestionDefinitions.ADDRESS_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.LIST_SET_QUESTION_DEFINITION;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.util.Set;
import models.CategoryModel;
import models.LifecycleStage;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import play.i18n.Lang;
import repository.CategoryRepository;
import repository.ProgramRepository;
import repository.QuestionRepository;
import repository.ResetPostgres;
import services.program.BlockDefinition;
import services.program.ProgramService;
import services.question.QuestionService;
import services.question.types.QuestionDefinition;

public final class DevDatabaseSeedTaskTest extends ResetPostgres {

  private static final String LIST_SET_INITIAL_QUESTION_NAME =
      "Sample Name Question (Sample List Set Question)";

  /** The static sample questions, plus the list set and its initial question. */
  private static final int SEEDED_QUESTION_COUNT =
      SampleQuestionDefinitions.ALL_SAMPLE_QUESTION_DEFINITIONS.size() + 2;

  private QuestionRepository questionRepository;
  private ProgramRepository programRepository;
  private CategoryRepository categoryRepository;
  private DevDatabaseSeedTask devDatabaseSeedTask;

  @Before
  public void setUp() {
    questionRepository = instanceOf(QuestionRepository.class);
    programRepository = instanceOf(ProgramRepository.class);
    categoryRepository = instanceOf(CategoryRepository.class);
    devDatabaseSeedTask = instanceOf(DevDatabaseSeedTask.class);
  }

  @Test
  public void seedQuestions_whenQuestionsNotSeededYet_itSeedsTheQuestions() throws Exception {
    assertThat(getAllQuestions().size()).isEqualTo(0);

    devDatabaseSeedTask.seedQuestions();

    assertThat(getAllQuestions().size()).isEqualTo(SEEDED_QUESTION_COUNT);
  }

  @Test
  public void seedQuestions_whenSomeQuestionsAlreadySeeded_itSeedsTheMissingOnes() {
    instanceOf(QuestionService.class).create(ADDRESS_QUESTION_DEFINITION);
    assertThat(getAllQuestions().size()).isEqualTo(1);

    // Seeding should be idempotent and skip the already seeded ADDRESS_QUESTION_DEFINITION.
    devDatabaseSeedTask.seedQuestions();

    assertThat(getAllQuestions().size()).isEqualTo(SEEDED_QUESTION_COUNT);
  }

  @Test
  public void seedQuestions_whenAllQuestionsAlreadySeeded_doesNotCreateDuplicates() {
    ImmutableList<QuestionDefinition> firstSeeding = devDatabaseSeedTask.seedQuestions();
    ImmutableList<QuestionDefinition> secondSeeding = devDatabaseSeedTask.seedQuestions();

    assertThat(getAllQuestions().size()).isEqualTo(SEEDED_QUESTION_COUNT);
    assertThat(secondSeeding.stream().map(QuestionDefinition::getId))
        .containsExactlyElementsOf(firstSeeding.stream().map(QuestionDefinition::getId).toList());
  }

  @Test
  public void seedQuestions_listSetQuestion_hasCopyOfNameQuestionAsInitialQuestion() {
    ImmutableList<QuestionDefinition> seededQuestions = devDatabaseSeedTask.seedQuestions();

    QuestionDefinition listSet =
        seededQuestions.stream()
            .filter(q -> q.getName().equals(LIST_SET_QUESTION_DEFINITION.getName()))
            .findFirst()
            .orElseThrow();
    QuestionDefinition initialQuestion =
        questionRepository
            .getExistingQuestions(ImmutableSet.of(LIST_SET_INITIAL_QUESTION_NAME))
            .get(LIST_SET_INITIAL_QUESTION_NAME);

    assertThat(initialQuestion).isNotNull();
    assertThat(listSet.getEnumeratorInitialQuestionId()).hasValue(initialQuestion.getId());
    assertThat(initialQuestion.getEnumeratorId()).hasValue(listSet.getId());
    assertThat(initialQuestion.isUniversal()).isFalse();
    assertThat(initialQuestion.getPrimaryApplicantInfoTags()).isEmpty();
  }

  @Test
  public void insertPrograms_seedsPrograms() {
    ImmutableList<QuestionDefinition> seededQuestions = devDatabaseSeedTask.seedQuestions();

    devDatabaseSeedTask.insertMinimalSampleProgram(
        seededQuestions, /* enumeratorImprovementsEnabled= */ false);
    devDatabaseSeedTask.insertComprehensiveSampleProgram(
        seededQuestions, /* enumeratorImprovementsEnabled= */ false);

    assertThat(programRepository.getAllProgramNames())
        .containsExactlyInAnyOrder("comprehensive-sample-program", "minimal-sample-program");
  }

  @Test
  public void insertComprehensiveSampleProgram_enumeratorImprovementsDisabled_addsListSetScreens()
      throws Exception {
    ImmutableList<QuestionDefinition> seededQuestions = devDatabaseSeedTask.seedQuestions();

    devDatabaseSeedTask.insertComprehensiveSampleProgram(
        seededQuestions, /* enumeratorImprovementsEnabled= */ false);

    ImmutableList<BlockDefinition> blocks =
        instanceOf(ProgramService.class)
            .getDraftFullProgramDefinition("comprehensive-sample-program")
            .blockDefinitions();
    BlockDefinition listSetBlock = getBlock(blocks, "list set");
    assertThat(listSetBlock.getQuestionDefinitions().stream().map(QuestionDefinition::getName))
        .containsExactly(LIST_SET_QUESTION_DEFINITION.getName(), LIST_SET_INITIAL_QUESTION_NAME);

    BlockDefinition repeatedBlock = getBlock(blocks, "repeated screen for list set");
    assertThat(repeatedBlock.enumeratorId()).hasValue(listSetBlock.id());
    assertThat(repeatedBlock.getQuestionDefinitions()).hasSize(1);
    QuestionDefinition repeatedQuestion = repeatedBlock.getQuestionDefinitions().get(0);
    assertThat(repeatedQuestion.getName())
        .isEqualTo("Sample Phone Question (Sample List Set Question)");
    assertThat(repeatedQuestion.getEnumeratorId())
        .hasValue(listSetBlock.getEnumeratorQuestionDefinition().getId());
  }

  @Test
  public void seedProgramCategories_insertsCategories() {
    devDatabaseSeedTask.seedProgramCategories();
    ImmutableList<CategoryModel> allCategories = categoryRepository.listCategories();
    ImmutableList<String> supportedLanguages =
        ImmutableList.of("am", "en-US", "es-US", "ko", "lo", "so", "tl", "vi", "zh-TW");

    assertThat(allCategories.size()).isEqualTo(14);
    allCategories.forEach(
        category -> {
          assertThat(category.getLocalizedName().getDefault()).isNotEmpty();
          assertThat(category.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
          supportedLanguages.forEach(
              lang -> {
                assertThat(
                        category
                            .getLocalizedName()
                            .hasTranslationFor(Lang.forCode(lang).toLocale()))
                    .isTrue();
              });
        });
  }

  private static BlockDefinition getBlock(ImmutableList<BlockDefinition> blocks, String name) {
    return blocks.stream().filter(block -> block.name().equals(name)).findFirst().orElseThrow();
  }

  private Set<QuestionModel> getAllQuestions() {
    return questionRepository.listQuestions().toCompletableFuture().join();
  }
}
