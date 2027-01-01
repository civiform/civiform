package services.program;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static services.LocalizedStrings.DEFAULT_LOCALE;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import controllers.BadRequestException;
import forms.BlockForm;
import io.ebean.DB;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.AccountModel;
import models.ApiBridgeConfigurationModel.ApiBridgeDefinition;
import models.ApiBridgeConfigurationModel.ApiBridgeDefinitionItem;
import models.ApplicationStep;
import models.CategoryModel;
import models.DisplayMode;
import models.ProgramModel;
import models.ProgramNotificationPreference;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import play.cache.NamedCacheImpl;
import play.cache.SyncCacheApi;
import play.i18n.Lang;
import play.inject.BindingKey;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http.Request;
import repository.CategoryRepository;
import repository.ResetPostgres;
import services.CiviFormError;
import services.ErrorAnd;
import services.ImageDescriptionNotRemovableException;
import services.LocalizedStrings;
import services.ProgramBlockValidationFactory;
import services.TranslationLocales;
import services.TranslationNotFoundException;
import services.applicant.question.Scalar;
import services.program.predicate.AndNode;
import services.program.predicate.LeafOperationExpressionNode;
import services.program.predicate.Operator;
import services.program.predicate.OrNode;
import services.program.predicate.PredicateAction;
import services.program.predicate.PredicateDefinition;
import services.program.predicate.PredicateExpressionNode;
import services.program.predicate.PredicateValue;
import services.question.ReadOnlyQuestionService;
import services.question.exceptions.QuestionNotFoundException;
import services.question.types.AddressQuestionDefinition;
import services.question.types.NameQuestionDefinition;
import services.question.types.QuestionDefinition;
import services.question.types.TextQuestionDefinition;
import services.settings.SettingsManifest;
import support.ProgramBuilder;
import support.SqlStatementCounter.SqlCounts;

@RunWith(JUnitParamsRunner.class)
public final class ProgramServiceTest extends ResetPostgres {

  private QuestionDefinition addressQuestion;
  private QuestionDefinition secondaryAddressQuestion;
  private QuestionDefinition colorQuestion;
  private QuestionDefinition nameQuestion;
  private QuestionDefinition enumeratorQuestion;
  private ProgramService ps;
  private SyncCacheApi programDefCache;
  private CategoryRepository categoryRepository;
  private TranslationLocales translationLocales;
  private SettingsManifest mockSettingsManifest;
  private final Request fakeRequest = fakeRequestBuilder().build();

  @Before
  public void setProgramServiceImpl() {
    BindingKey<SyncCacheApi> programDefKey =
        new BindingKey<>(SyncCacheApi.class)
            .qualifiedWith(new NamedCacheImpl("full-program-definition"));
    programDefCache = instanceOf(programDefKey.asScala());
    translationLocales = mock(TranslationLocales.class);
    ps =
        new ProgramService(
            instanceOf(repository.ProgramRepository.class),
            instanceOf(services.question.QuestionService.class),
            instanceOf(repository.AccountRepository.class),
            instanceOf(repository.VersionRepository.class),
            instanceOf(repository.CategoryRepository.class),
            instanceOf(ClassLoaderExecutionContext.class),
            instanceOf(ProgramBlockValidationFactory.class),
            instanceOf(repository.ApplicationStatusesRepository.class),
            translationLocales); // Inject the mock
  }

  @Before
  public void setUp() {
    addressQuestion = testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    secondaryAddressQuestion =
        testQuestionBank.addressApplicantSecondaryAddress().getQuestionDefinition();
    colorQuestion = testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition();
    nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    enumeratorQuestion =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    categoryRepository = instanceOf(CategoryRepository.class);
    mockSettingsManifest = Mockito.mock(SettingsManifest.class);
  }

  @Test
  public void syncQuestions_constructsAllQuestionDefinitions() {
    QuestionDefinition questionOne = nameQuestion;
    QuestionDefinition questionTwo = addressQuestion;
    QuestionDefinition questionThree = colorQuestion;

    ProgramBuilder.newDraftProgram("program1")
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionThree)
        .buildDefinition();
    ProgramBuilder.newDraftProgram("program2")
        .withBlock()
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .buildDefinition();

    ImmutableList<ProgramDefinition> programDefinitions =
        ps.getActiveAndDraftPrograms().getDraftPrograms();

    QuestionDefinition found = programDefinitions.get(0).getQuestionDefinition(0, 0);
    assertThat(found).isInstanceOf(NameQuestionDefinition.class);
    found = programDefinitions.get(0).getQuestionDefinition(0, 1);
    assertThat(found).isInstanceOf(AddressQuestionDefinition.class);
    found = programDefinitions.get(0).getQuestionDefinition(1, 0);
    assertThat(found).isInstanceOf(TextQuestionDefinition.class);
    found = programDefinitions.get(1).getQuestionDefinition(0, 0);
    assertThat(found).isInstanceOf(AddressQuestionDefinition.class);
    found = programDefinitions.get(1).getQuestionDefinition(1, 0);
    assertThat(found).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void getActiveAndDraftProgramsWithoutQuestionLoad_hasBasicProgramInfo() {
    QuestionDefinition questionOne = nameQuestion;
    QuestionDefinition questionTwo = addressQuestion;
    QuestionDefinition questionThree = colorQuestion;

    ProgramBuilder.newDraftProgram("program1")
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionThree)
        .buildDefinition();
    ProgramBuilder.newActiveProgram("program2")
        .withBlock()
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .buildDefinition();

    ImmutableList<ProgramDefinition> draftPrograms =
        ps.getActiveAndDraftProgramsWithoutQuestionLoad().getDraftPrograms();
    ImmutableList<ProgramDefinition> activePrograms =
        ps.getActiveAndDraftProgramsWithoutQuestionLoad().getActivePrograms();

    ProgramDefinition draftProgramDef = draftPrograms.get(0);
    assertThat(draftProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(draftProgramDef.getQuestionCount()).isEqualTo(3);
    ProgramDefinition activeProgramDef = activePrograms.get(0);
    assertThat(activeProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(activeProgramDef.getQuestionCount()).isEqualTo(2);
  }

  @Test
  public void getDisabledActiveAndDraftProgramsWithoutQuestionLoad_hasBasicProgramInfo() {
    QuestionDefinition questionOne = nameQuestion;
    QuestionDefinition questionTwo = addressQuestion;
    QuestionDefinition questionThree = colorQuestion;

    ProgramBuilder.newDisabledDraftProgram("program1")
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionThree)
        .buildDefinition();
    ProgramBuilder.newActiveProgram("program2", DisplayMode.DISABLED)
        .withBlock()
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .buildDefinition();

    ImmutableList<ProgramDefinition> draftPrograms =
        ps.getDisabledActiveAndDraftProgramsWithoutQuestionLoad().getDraftPrograms();
    ImmutableList<ProgramDefinition> activePrograms =
        ps.getDisabledActiveAndDraftProgramsWithoutQuestionLoad().getActivePrograms();

    ProgramDefinition activeProgramDef = activePrograms.get(0);
    assertThat(activeProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(activeProgramDef.getQuestionCount()).isEqualTo(2);
    ProgramDefinition draftProgramDef = draftPrograms.get(0);
    assertThat(draftProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(draftProgramDef.getQuestionCount()).isEqualTo(3);
  }

  @Test
  public void getInUseActiveAndDraftProgramsWithoutQuestionLoad_hasBasicProgramInfo() {
    QuestionDefinition questionOne = nameQuestion;
    QuestionDefinition questionTwo = addressQuestion;
    QuestionDefinition questionThree = colorQuestion;

    ProgramBuilder.newDraftProgram("program1")
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionThree)
        .buildDefinition();
    ProgramBuilder.newActiveProgram("program2")
        .withBlock()
        .withRequiredQuestionDefinition(questionTwo)
        .withBlock()
        .withRequiredQuestionDefinition(questionOne)
        .buildDefinition();

    ReadOnlyQuestionService roQuestionService =
        instanceOf(services.question.QuestionService.class).getReadOnlyQuestionServiceSync();
    ImmutableList<ProgramDefinition> draftPrograms =
        ps.getInUseActiveAndDraftPrograms(roQuestionService).getDraftPrograms();
    ImmutableList<ProgramDefinition> activePrograms =
        ps.getInUseActiveAndDraftPrograms(roQuestionService).getActivePrograms();

    ProgramDefinition draftProgramDef = draftPrograms.get(0);
    assertThat(draftProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(draftProgramDef.getQuestionCount()).isEqualTo(3);
    ProgramDefinition activeProgramDef = activePrograms.get(0);
    assertThat(activeProgramDef.getBlockCount()).isEqualTo(2);
    assertThat(activeProgramDef.getQuestionCount()).isEqualTo(2);
  }

  @Test
  public void isTranslationComplete_noTranslatableLocales_returnsTrue() throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of());
    ProgramModel program = ProgramBuilder.newDraftProgram("test program").build();
    boolean isComplete = ps.isTranslationComplete(program.getProgramDefinition());

    assertThat(isComplete).isTrue();
  }

  @Test
  public void isTranslationComplete_incomplete_returnsFalse() throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));
    ProgramModel program = ProgramBuilder.newDraftProgram("test program").build();
    boolean isComplete = ps.isTranslationComplete(program.getProgramDefinition());

    assertThat(isComplete).isFalse();
  }

  @Test
  public void isTranslationComplete_confirmationMessage_untranslated_returnsFalse()
      throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));

    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            // Confirmation message is not translated.
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    // Create an updated LocalizedStrings for the confirmation message that has a non-empty default
    LocalizedStrings updatedConfirmationMessage =
        programDefinition
            .localizedConfirmationMessage()
            .updateTranslation(DEFAULT_LOCALE, "Default confirmation message");

    // Create a new ProgramDefinition that includes our updated confirmation message
    programDefinition =
        programDefinition.toBuilder()
            .setLocalizedConfirmationMessage(updatedConfirmationMessage)
            .build();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .build();
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .build();

    assertThat(ps.isTranslationComplete(programDefinition)).isFalse();
  }

  @Test
  public void isTranslationComplete_confirmationMessage_translated_returnsTrue() throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));

    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .build();
    ApplicationStep translatedApplicationStep =
        new ApplicationStep(
            LocalizedStrings.withDefaultValue("Application step title")
                .updateTranslation(Locale.CHINESE, "申请步骤"),
            LocalizedStrings.withDefaultValue("Application step description")
                .updateTranslation(Locale.CHINESE, "申请步骤说明"));
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .setApplicationSteps(ImmutableList.of(translatedApplicationStep))
            .build();

    assertThat(ps.isTranslationComplete(programDefinition)).isTrue();
  }

  @Test
  public void isTranslationComplete_blockEligibilityMessage_untranslated_returnsFalse()
      throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));
    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .withBlock("Screen 1", "Screen 1 description")
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .setLocalizedEligibilityMessage(
                Optional.of(LocalizedStrings.withDefaultValue("eligibility message")))
            .build();
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .build();
    assertThat(ps.isTranslationComplete(programDefinition)).isFalse();
  }

  @Test
  public void isTranslationComplete_blockEligibilityMessage_translated_returnsTrue()
      throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));
    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .withBlock("Screen 1", "Screen 1 description")
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .setLocalizedEligibilityMessage(
                Optional.of(
                    LocalizedStrings.withDefaultValue("eligibility message")
                        .updateTranslation(Locale.CHINESE, "合格信息")))
            .build();
    ApplicationStep translatedApplicationStep =
        new ApplicationStep(
            LocalizedStrings.withDefaultValue("Application step title")
                .updateTranslation(Locale.CHINESE, "申请步骤"),
            LocalizedStrings.withDefaultValue("Application step description")
                .updateTranslation(Locale.CHINESE, "申请步骤说明"));
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .setApplicationSteps(ImmutableList.of(translatedApplicationStep))
            .build();
    assertThat(ps.isTranslationComplete(programDefinition)).isTrue();
  }

  @Test
  public void isTranslationComplete_blockEligibilityMessage_blankEnglish_returnsTrue()
      throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));
    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .withBlock("Screen 1", "Screen 1 description")
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .setLocalizedEligibilityMessage(
                Optional.of(LocalizedStrings.of(Locale.US, "", Locale.CHINESE, "合格信息")))
            .build();
    ApplicationStep translatedApplicationStep =
        new ApplicationStep(
            LocalizedStrings.withDefaultValue("Application step title")
                .updateTranslation(Locale.CHINESE, "申请步骤"),
            LocalizedStrings.withDefaultValue("Application step description")
                .updateTranslation(Locale.CHINESE, "申请步骤说明"));
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .setApplicationSteps(ImmutableList.of(translatedApplicationStep))
            .build();
    assertThat(ps.isTranslationComplete(programDefinition)).isTrue();
  }

  @Test
  public void isTranslationComplete_complete_returnsTrue() throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));

    ProgramModel programModel =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .withBlock("Screen 1", "Screen 1 description")
            .build();
    ProgramDefinition programDefinition = programModel.getProgramDefinition();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .build();
    ApplicationStep translatedApplicationStep =
        new ApplicationStep(
            LocalizedStrings.withDefaultValue("Application step title")
                .updateTranslation(Locale.CHINESE, "申请步骤"),
            LocalizedStrings.withDefaultValue("Application step description")
                .updateTranslation(Locale.CHINESE, "申请步骤说明"));
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .setApplicationSteps(ImmutableList.of(translatedApplicationStep))
            .build();

    assertThat(ps.isTranslationComplete(programDefinition)).isTrue();
  }

  @Test
  public void isTranslationComplete_questionTranslation_incomplete_returnsFalse() throws Exception {
    when(translationLocales.translatableLocales()).thenReturn(ImmutableList.of(Locale.CHINESE));
    services.question.QuestionService questionService =
        mock(services.question.QuestionService.class);
    ReadOnlyQuestionService readOnlyQuestionService = mock(ReadOnlyQuestionService.class);
    when(questionService.getReadOnlyQuestionService())
        .thenReturn(CompletableFuture.completedFuture(readOnlyQuestionService));

    ProgramService psWithMock =
        new ProgramService(
            instanceOf(repository.ProgramRepository.class),
            questionService,
            instanceOf(repository.AccountRepository.class),
            instanceOf(repository.VersionRepository.class),
            instanceOf(repository.CategoryRepository.class),
            instanceOf(ClassLoaderExecutionContext.class),
            instanceOf(ProgramBlockValidationFactory.class),
            instanceOf(repository.ApplicationStatusesRepository.class),
            translationLocales);

    QuestionDefinition question =
        testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition();
    when(readOnlyQuestionService.getQuestionDefinition(question.getId())).thenReturn(question);
    ProgramModel program =
        ProgramBuilder.newDraftProgram("test program", "description")
            .withLocalizedName(Locale.CHINESE, "测试项目")
            .withLocalizedDescription(Locale.CHINESE, "描述")
            .withLocalizedShortDescription(Locale.CHINESE, "简短描述")
            .withLocalizedConfirmationMessage(Locale.CHINESE, "确认信息")
            .withBlock("Screen 1", "Screen 1 description")
            .withQuestionDefinition(question, /* optional= */ true)
            .build();

    ProgramDefinition programDefinition =
        psWithMock.getFullProgramDefinition(program).toCompletableFuture().join();
    BlockDefinition block = programDefinition.getBlockDefinitionByIndex(0).get();
    BlockDefinition translatedBlock =
        block.toBuilder()
            .setLocalizedName(block.localizedName().updateTranslation(Locale.CHINESE, "屏幕 1"))
            .setLocalizedDescription(
                block.localizedDescription().updateTranslation(Locale.CHINESE, "屏幕 1 描述"))
            .build();
    ApplicationStep translatedApplicationStep =
        new ApplicationStep(
            LocalizedStrings.withDefaultValue("Application step title")
                .updateTranslation(Locale.CHINESE, "申请步骤"),
            LocalizedStrings.withDefaultValue("Application step description")
                .updateTranslation(Locale.CHINESE, "申请步骤说明"));
    programDefinition =
        programDefinition.toBuilder()
            .setBlockDefinitions(ImmutableList.of(translatedBlock))
            .setApplicationSteps(ImmutableList.of(translatedApplicationStep))
            .build();

    when(questionService.isTranslationComplete(translationLocales, question)).thenReturn(false);

    assertThat(psWithMock.isTranslationComplete(programDefinition)).isFalse();

    when(questionService.isTranslationComplete(translationLocales, question)).thenReturn(true);

    assertThat(psWithMock.isTranslationComplete(programDefinition)).isTrue();
  }

  @Test
  public void createProgram_setsId() {
    assertThat(ps.getActiveAndDraftPrograms().getActivePrograms()).isEmpty();
    assertThat(ps.getActiveAndDraftPrograms().getDraftPrograms()).isEmpty();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "test-program",
            "description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult()).isNotNull();
    assertThat(result.getResult().id()).isPositive();
  }

  @Test
  public void createProgram_withUsesScoring_persistsSetting() throws Exception {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "scoring-program",
            "description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ true,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult().usesScoring()).isTrue();
    assertThat(ps.getFullProgramDefinition(result.getResult().id()).usesScoring()).isTrue();
  }

  @Test
  public void updateProgram_withUsesScoring_updatesSetting() throws Exception {
    ProgramDefinition originalProgram =
        ProgramBuilder.newDraftProgram("scoring update program").buildDefinition();
    assertThat(originalProgram.usesScoring()).isFalse();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            originalProgram.id(),
            Locale.US,
            "new description",
            "name",
            "description",
            "short description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ true,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult().usesScoring()).isTrue();
  }

  @Test
  public void createProgram_setsNotificationPreferences() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "test-program",
            "description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(
                ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult().notificationPreferences())
        .containsExactlyInAnyOrder(
            ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS);
  }

  @Test
  public void createProgram_hasEmptyBlock() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "test-program",
            "description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult().blockDefinitions()).hasSize(1);
    BlockDefinition firstBlock = result.getResult().getBlockDefinitionByIndex(0).get();
    assertThat(firstBlock.id()).isEqualTo(1L);
    assertThat(firstBlock.name()).isEqualTo("Screen 1");
    assertThat(firstBlock.description()).isEqualTo("Screen 1 description");
  }

  @Test
  public void createProgram_returnsErrors() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of("invalid notification preference"),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactlyInAnyOrder(
            CiviFormError.of("A public display name for the program is required"),
            CiviFormError.of("A public description for the program is required"),
            CiviFormError.of("A program slug is required"),
            CiviFormError.of("One or more notification preferences are invalid"));
  }

  @Test
  public void createProgramWithoutDisplayMode_returnsError() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "test-program",
            "description",
            "name",
            "description",
            "short display description",
            "confirm",
            "https://usa.gov",
            "",
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            /* tiGroup */ ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("A program visibility option must be selected"));
  }

  @Test
  public void createProgramWithTooLongShortDescription_returnsError() {
    // Create a string longer than 100 characters
    String tooLongShortDescription = "a".repeat(101);
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "test-program",
            "description",
            "name",
            "description",
            tooLongShortDescription,
            "confirm",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            /* tiGroup */ ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("Short description must be 100 characters or less"));
  }

  @Test
  public void createProgram_protectsAgainstProgramNameCollisions() {
    ps.createProgramDefinition(
        "name",
        "description",
        "display name",
        "display description",
        "short display description",
        "",
        "https://usa.gov",
        DisplayMode.PUBLIC.getValue(),
        ImmutableList.of(),
        /* eligibilityIsGating= */ true,
        /* loginOnly= */ false,
        /* usesScoring= */ false,
        ProgramType.DEFAULT,
        ImmutableList.of(),
        /* categoryIds= */ ImmutableList.of(),
        ImmutableList.of(new ApplicationStep("title", "description")),
        /* enumeratorImprovementsEnabled= */ false);

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("A program slug of name already exists"));
  }

  @Test
  @Parameters({"name with spaces", "DiFfErEnT-cAsEs", "special-characters-$#@"})
  public void createProgram_requiresSlug(String adminName) {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            adminName,
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(
            CiviFormError.of(
                "A program slug may only contain lowercase letters, numbers, and dashes"));
  }

  @Test
  public void createProgram_protectsAgainstProgramSlugCollisions() {
    // Two programs with names that are different but slugify to same value.
    // To simulate this state, we first create a program with a slugified name, then manually
    // update the Program entity in order to add a name value that slugifies to the same value.
    ProgramDefinition originalProgramDefinition =
        ps.createProgramDefinition(
                "name-one",
                "description",
                "display name",
                "display description",
                "short display description",
                "",
                "https://usa.gov",
                DisplayMode.PUBLIC.getValue(),
                ImmutableList.of(),
                /* eligibilityIsGating= */ true,
                /* loginOnly= */ false,
                /* usesScoring= */ false,
                ProgramType.DEFAULT,
                ImmutableList.of(),
                /* categoryIds= */ ImmutableList.of(),
                ImmutableList.of(new ApplicationStep("title", "description")),
                /* enumeratorImprovementsEnabled= */ false)
            .getResult();
    // Program name here is missing the extra space
    // so that the names are different but the resulting
    // slug is the same.
    ProgramModel updatedProgram =
        originalProgramDefinition.toBuilder().setAdminName("name    one").build().toProgram();
    updatedProgram.update();
    assertThat(updatedProgram.getProgramDefinition().adminName()).isEqualTo("name    one");

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name-one",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("A program slug of name-one already exists"));
  }

  @Test
  public void createProgram_eligibilityIsGating_true() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name-one",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().eligibilityIsGating()).isTrue();
  }

  @Test
  public void createProgram_eligibilityIsGating_false() {
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name-one",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ false,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().eligibilityIsGating()).isFalse();
  }

  @Test
  public void createProgram_allowsSettingDefaultProgram() {
    ps.createProgramDefinition(
        "name-one",
        "description",
        "display name",
        "display description",
        "short display description",
        "",
        "https://usa.gov",
        DisplayMode.PUBLIC.getValue(),
        ImmutableList.of(),
        /* eligibilityIsGating= */ true,
        /* loginOnly= */ false,
        /* usesScoring= */ false,
        ProgramType.PRE_SCREENER_FORM,
        ImmutableList.of(),
        /* categoryIds= */ ImmutableList.of(),
        ImmutableList.of(new ApplicationStep("title", "description")),
        /* enumeratorImprovementsEnabled= */ false);
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name-two",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.DEFAULT);
  }

  @Test
  public void createProgram_clearsExistingPreScreenerForm() {
    ps.createProgramDefinition(
        "name-one",
        "description",
        "display name",
        "display description",
        "short display description",
        "",
        "https://usa.gov",
        DisplayMode.PUBLIC.getValue(),
        ImmutableList.of(),
        /* eligibilityIsGating= */ true,
        /* loginOnly= */ false,
        /* usesScoring= */ false,
        ProgramType.PRE_SCREENER_FORM,
        ImmutableList.of(),
        /* categoryIds= */ ImmutableList.of(),
        ImmutableList.of(new ApplicationStep("title", "description")),
        /* enumeratorImprovementsEnabled= */ false);

    Optional<ProgramDefinition> preScreenerForm = ps.getPreScreenerForm();
    assertThat(preScreenerForm).isPresent();
    assertThat(preScreenerForm.get().adminName()).isEqualTo("name-one");

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.createProgramDefinition(
            "name-two",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            /* usesScoring= */ false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.PRE_SCREENER_FORM);

    preScreenerForm = ps.getPreScreenerForm();
    assertThat(preScreenerForm).isPresent();
    assertThat(preScreenerForm.get().adminName()).isEqualTo("name-two");
    Optional<ProgramDefinition> oldPreScreener =
        ps.getActiveAndDraftPrograms().getDraftProgramDefinition("name-one");
    assertThat(oldPreScreener).isPresent();
    assertThat(oldPreScreener.get().programType()).isEqualTo(ProgramType.DEFAULT);
  }

  @Test
  public void validateProgramDataForCreate_returnsErrors() {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "",
            "",
            "",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of("invalid notification preference"),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactlyInAnyOrder(
            CiviFormError.of("A public display name for the program is required"),
            CiviFormError.of("A public description for the program is required"),
            CiviFormError.of("A program slug is required"),
            CiviFormError.of("One or more notification preferences are invalid"));
  }

  @Test
  public void validateProgramDataForCreate_withInvalidCategory_returnsError() {
    ImmutableMap<Locale, String> categoryTranslations =
        ImmutableMap.of(
            Lang.forCode("en-US").toLocale(), "Health", Lang.forCode("es-US").toLocale(), "Salud");
    CategoryModel category = new CategoryModel(categoryTranslations);
    Long validCategoryId = categoryRepository.fetchOrSaveUniqueCategory(category).getId();
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name",
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(validCategoryId + 1), // This category doesn't exist in the database
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactlyInAnyOrder(CiviFormError.of("Only existing category ids are allowed"));
  }

  @Test
  public void validateProgramDataForCreate_withValidCategory_returnsNoErrors() {
    ImmutableMap<Locale, String> categoryTranslations =
        ImmutableMap.of(
            Lang.forCode("en-US").toLocale(), "Health", Lang.forCode("es-US").toLocale(), "Salud");
    CategoryModel category = new CategoryModel(categoryTranslations);
    Long validCategoryId = categoryRepository.fetchOrSaveUniqueCategory(category).getId();
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name",
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(validCategoryId),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result).isEmpty();
  }

  @Test
  @Parameters({"name with spaces", "DiFfErEnT-cAsEs", "special-characters-$#@"})
  public void validateProgramDataForCreate_requiresSlug(String adminName) {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            adminName,
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactly(
            CiviFormError.of(
                "A program slug may only contain lowercase letters, numbers, and dashes"));
  }

  @Test
  @Parameters({"123", "235", "56789"})
  public void validateProgramDataForCreate_requiresSlugBeingAlphanumerical_failsIfNoLetters(
      String adminName) {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            adminName,
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactly(CiviFormError.of("A program slug must contain at least one letter"));
  }

  @Test
  @Parameters({"a7859", "b8419", "c-302"})
  public void validateProgramDataForCreate_requiresSlugBeingAlphanumerical_validIfOneLetter(
      String adminName) {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            adminName,
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result).isEmpty();
  }

  @Test
  public void validateProgramDataForCreate_requiresTIListInSelectTiMode() {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "program",
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.SELECT_TI.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactly(
            CiviFormError.of("One or more TI Org must be selected for program visibility"));
  }

  @Test
  public void validateProgramDataForUpdate_requiresTIListInSELECT_TIMode() {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForUpdate(
            "description",
            "display name",
            "https://usa.gov",
            DisplayMode.SELECT_TI.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ProgramType.DEFAULT);

    assertThat(result)
        .containsExactly(
            CiviFormError.of("One or more TI Org must be selected for program visibility"));
  }

  @Test
  public void validateProgramDataForCreate_protectsAgainstProgramSlugCollisions() {
    // Two programs with names that are different but slugify to same value.
    // To simulate this state, we first create a program with a slugified name, then manually
    // update the Program entity in order to add a name value that slugifies to the same value.
    ProgramDefinition originalProgramDefinition =
        ps.createProgramDefinition(
                "name-one",
                "description",
                "display name",
                "display description",
                "short display description",
                "",
                "https://usa.gov",
                DisplayMode.PUBLIC.getValue(),
                ImmutableList.of(),
                /* eligibilityIsGating= */ true,
                /* loginOnly= */ false,
                /* usesScoring= */ false,
                ProgramType.DEFAULT,
                ImmutableList.of(),
                /* categoryIds= */ ImmutableList.of(),
                ImmutableList.of(new ApplicationStep("title", "description")),
                /* enumeratorImprovementsEnabled= */ false)
            .getResult();
    // Program name here is missing the extra space
    // so that the names are different but the resulting
    // slug is the same.
    ProgramModel updatedProgram =
        originalProgramDefinition.toBuilder().setAdminName("name    one").build().toProgram();
    updatedProgram.update();
    assertThat(updatedProgram.getProgramDefinition().adminName()).isEqualTo("name    one");

    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name-one",
            "display name",
            "display desc",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);
    assertThat(result)
        .containsExactly(CiviFormError.of("A program slug of name-one already exists"));
  }

  @Test
  public void validateProgramDataForCreate_returnsNoErrorsForValidData() {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name-two",
            "display name",
            "display description",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(
                ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result).isEmpty();
  }

  @Test
  public void validateProgramDataForCreate_returnsNoErrorsInSELECT_TIMode() {
    List<Long> tiGroups = new ArrayList<>();
    tiGroups.add(1L);
    tiGroups.add(3L);
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name-two",
            "display name",
            "display description",
            "https://usa.gov",
            DisplayMode.SELECT_TI.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.copyOf(tiGroups),
            ImmutableList.of(new ApplicationStep("title", "description")),
            ImmutableMap.of(),
            ProgramType.DEFAULT);

    assertThat(result).isEmpty();
  }

  @Test
  public void
      validateProgramDataForCreate_noErrorForWhenMissingApplicationStepsForPreScreenerForm() {
    ImmutableSet<CiviFormError> result =
        ps.validateProgramDataForCreate(
            "name-two",
            "display name",
            "display description",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableList.of(),
            ImmutableMap.of(),
            ProgramType.PRE_SCREENER_FORM);

    assertThat(result).isEmpty();
  }

  @Test
  public void checkApplicationStepErrors_defaultProgram_returnsErrorWhenNoSteps() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableList<ApplicationStep> applicationSteps = ImmutableList.of();
    ImmutableSet<CiviFormError> errors =
        ps.checkApplicationStepErrors(ProgramType.DEFAULT, errorsBuilder, applicationSteps).build();

    assertThat(errors.size()).isEqualTo(1);
    assertThat(
            errors.contains(
                CiviFormError.of("The program must contain at least one application step")))
        .isTrue();
  }

  @Test
  public void
      checkApplicationStepErrors_defaultProgram_returnsErrorWhenMissingTitleOrDescription() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableList<ApplicationStep> applicationSteps =
        ImmutableList.of(
            new ApplicationStep("title one", "description one"),
            new ApplicationStep("title two", ""),
            new ApplicationStep("", "description three"));
    ImmutableSet<CiviFormError> errors =
        ps.checkApplicationStepErrors(ProgramType.DEFAULT, errorsBuilder, applicationSteps).build();

    assertThat(errors.size()).isEqualTo(2);
    assertThat(errors.contains(CiviFormError.of("Application step 2 is missing a description")))
        .isTrue();
    assertThat(errors.contains(CiviFormError.of("Application step 3 is missing a title"))).isTrue();
  }

  @Test
  public void checkApplicationStepErrors_externalProgram_returnsNoErrors() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableList<ApplicationStep> applicationSteps = ImmutableList.of();
    ImmutableSet<CiviFormError> errors =
        ps.checkApplicationStepErrors(ProgramType.EXTERNAL, errorsBuilder, applicationSteps)
            .build();

    assertThat(errors.size()).isEqualTo(0);
  }

  @Test
  public void checkApplicationStepErrors_preScreenerProgram_returnsNoErrors() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableList<ApplicationStep> applicationSteps = ImmutableList.of();
    ImmutableSet<CiviFormError> errors =
        ps.checkApplicationStepErrors(
                ProgramType.PRE_SCREENER_FORM, errorsBuilder, applicationSteps)
            .build();

    assertThat(errors.size()).isEqualTo(0);
  }

  @Test
  public void checkApplicationStepErrors_defaultProgram_returnsErrorWhenTitleTooLong() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    // Create a title longer than 100 characters
    String tooLongTitle = "a".repeat(101);
    ImmutableList<ApplicationStep> applicationSteps =
        ImmutableList.of(
            new ApplicationStep("valid title", "description one"),
            new ApplicationStep(tooLongTitle, "description two"));
    ImmutableSet<CiviFormError> errors =
        ps.checkApplicationStepErrors(ProgramType.DEFAULT, errorsBuilder, applicationSteps).build();

    assertThat(errors.size()).isEqualTo(1);
    assertThat(errors.contains(CiviFormError.of("Step 2 title must be 100 characters or less")))
        .isTrue();
  }

  @Test
  public void checkBridgeDefinitionErrors_defaultProgram_returnsErrorWhenIncomplete() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableMap<String, ApiBridgeDefinition> bridgeDefinitions =
        ImmutableMap.of(
            "/invalid_name_1",
            new ApiBridgeDefinition(
                ImmutableList.of(
                    new ApiBridgeDefinitionItem(
                        /* questionName= */ "",
                        /* questionScalar= */ null,
                        /* externalName= */ "")),
                ImmutableList.of(
                    new ApiBridgeDefinitionItem(
                        /* questionName= */ "",
                        /* questionScalar= */ null,
                        /* externalName= */ ""))));

    ImmutableList<String> errors =
        ps
            .checkBridgeDefinitionErrors(ProgramType.DEFAULT, errorsBuilder, bridgeDefinitions)
            .build()
            .stream()
            .map(x -> x.message())
            .collect(ImmutableList.toImmutableList());

    assertThat(errors.size()).isEqualTo(7);
    assertThat(errors)
        .contains("Bridge definition admin name '/invalid_name_1' does not have a valid format");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing input field question"
                + " name");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing input field question"
                + " scalar");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing input field external"
                + " name");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing output field question"
                + " name");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing output field question"
                + " scalar");
    assertThat(errors)
        .contains(
            "Bridge definition for key '/invalid_name_1' at item 1 missing output field external"
                + " name");
  }

  @Test
  public void checkBridgeDefinitionErrors_defaultProgram_returnsNoErrors() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableMap<String, ApiBridgeDefinition> bridgeDefinitions = ImmutableMap.of();
    ImmutableSet<CiviFormError> errors =
        ps.checkBridgeDefinitionErrors(ProgramType.DEFAULT, errorsBuilder, bridgeDefinitions)
            .build();

    assertThat(errors.size()).isEqualTo(0);
  }

  @Test
  public void checkBridgeDefinitionErrors_externalProgram_returnsNoErrors() {
    ImmutableSet.Builder<CiviFormError> errorsBuilder = ImmutableSet.builder();
    ImmutableMap<String, ApiBridgeDefinition> bridgeDefinitions = ImmutableMap.of();
    ImmutableSet<CiviFormError> errors =
        ps.checkBridgeDefinitionErrors(ProgramType.EXTERNAL, errorsBuilder, bridgeDefinitions)
            .build();

    assertThat(errors.size()).isEqualTo(0);
  }

  @Test
  public void updateProgram_withNoProgram_throwsProgramNotFoundException() {
    assertThatThrownBy(
            () ->
                ps.updateProgramDefinition(
                    1L,
                    Locale.US,
                    "new description",
                    "name",
                    "description",
                    "short description",
                    "",
                    "https://usa.gov",
                    DisplayMode.PUBLIC.getValue(),
                    ImmutableList.of(),
                    /* eligibilityIsGating= */ true,
                    /* loginOnly= */ false,
                    false,
                    ProgramType.DEFAULT,
                    ImmutableList.of(),
                    /* categoryIds= */ ImmutableList.of(),
                    ImmutableList.of(new ApplicationStep("title", "description"))))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessage("Program not found for ID: 1");
  }

  @Test
  public void updateProgram_updatesProgram() throws Exception {
    ProgramDefinition originalProgram =
        ProgramBuilder.newDraftProgram("original", "original description").buildDefinition();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            originalProgram.id(),
            Locale.US,
            "new description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(
                ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgram = result.getResult();

    ProgramDefinition found = ps.getFullProgramDefinition(updatedProgram.id());

    assertThat(ps.getActiveAndDraftPrograms().getDraftPrograms()).hasSize(1);
    assertThat(ps.getActiveAndDraftProgramsWithoutQuestionLoad().getDraftPrograms()).hasSize(1);
    assertThat(found.adminName()).isEqualTo(updatedProgram.adminName());
    assertThat(found.lastModifiedTime().isPresent()).isTrue();
    assertThat(found.notificationPreferences())
        .containsExactlyInAnyOrder(
            ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS);
    assertThat(originalProgram.lastModifiedTime().isPresent()).isTrue();
    assertThat(found.lastModifiedTime().get().isAfter(originalProgram.lastModifiedTime().get()))
        .isTrue();
  }

  @Test
  public void updateProgram_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.addQuestionsToBlock(
        program.id(),
        1L,
        ImmutableList.of(question.getId()),
        /* enumeratorImprovementsEnabled= */ false,
        /* fileUploadQuestionImprovementsEnabled= */ false);

    ProgramDefinition found =
        ps.updateProgramDefinition(
                program.id(),
                Locale.US,
                "new description",
                "name",
                "description",
                "short display description",
                "",
                "https://usa.gov",
                DisplayMode.PUBLIC.getValue(),
                ImmutableList.of(),
                /* eligibilityIsGating= */ true,
                /* loginOnly= */ false,
                /* usesScoring= */ false,
                ProgramType.DEFAULT,
                ImmutableList.of(),
                /* categoryIds= */ ImmutableList.of(),
                ImmutableList.of(new ApplicationStep("title", "description")))
            .getResult();

    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void updateProgram_returnsErrors() throws Exception {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            program.id(),
            Locale.US,
            "",
            "",
            "",
            "",
            "",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isFalse();
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsOnly(
            CiviFormError.of("A public display name for the program is required"),
            CiviFormError.of("A public description for the program is required"));
  }

  @Test
  public void updateProgram_clearsOldConfirmationScreenTranslations() throws Exception {
    ProgramDefinition originalProgram =
        ProgramBuilder.newDraftProgram("original", "original description").buildDefinition();
    ErrorAnd<ProgramDefinition, CiviFormError> resultOne =
        ps.updateProgramDefinition(
            originalProgram.id(),
            Locale.US,
            "new description",
            "name",
            "description",
            "short display description",
            "custom confirmation screen message",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    // check that the confirmation screen message saved
    LocalizedStrings expectedUsString =
        LocalizedStrings.create(ImmutableMap.of(Locale.US, "custom confirmation screen message"));
    ProgramDefinition firstProgramUpdate = resultOne.getResult();
    assertThat(firstProgramUpdate.localizedConfirmationMessage()).isEqualTo(expectedUsString);

    // update the confirmation screen with an translation and check that it saves correctly
    ErrorAnd<ProgramDefinition, CiviFormError> resultTwo =
        ps.updateProgramDefinition(
            firstProgramUpdate.id(),
            Locale.FRANCE,
            "new description",
            "name",
            "description",
            "short display description",
            "french custom confirmation screen message",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));
    ProgramDefinition secondProgramUpdate = resultTwo.getResult();
    assertThat(secondProgramUpdate.localizedConfirmationMessage())
        .isEqualTo(
            expectedUsString.updateTranslation(
                Locale.FRANCE, "french custom confirmation screen message"));

    // delete the english confirmation screen and check that all translations were cleared as well
    ErrorAnd<ProgramDefinition, CiviFormError> resultThree =
        ps.updateProgramDefinition(
            firstProgramUpdate.id(),
            Locale.US,
            "new description",
            "name",
            "description",
            "short display description",
            "",
            "",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));
    ProgramDefinition thirdProgramUpdate = resultThree.getResult();
    assertThat(thirdProgramUpdate.localizedConfirmationMessage())
        .isEqualTo(LocalizedStrings.create(ImmutableMap.of(Locale.US, "")));
  }

  @Test
  public void updateProgram_clearsExistingPreScreenerForm() throws Exception {
    ps.createProgramDefinition(
        "name-one",
        "description",
        "display name",
        "display description",
        "short display description",
        "",
        "https://usa.gov",
        DisplayMode.PUBLIC.getValue(),
        ImmutableList.of(),
        /* eligibilityIsGating= */ true,
        /* loginOnly= */ false,
        false,
        ProgramType.PRE_SCREENER_FORM,
        ImmutableList.of(),
        /* categoryIds= */ ImmutableList.of(),
        ImmutableList.of(new ApplicationStep("title", "description")),
        /* enumeratorImprovementsEnabled= */ false);

    Optional<ProgramDefinition> preScreenerForm = ps.getPreScreenerForm();
    assertThat(preScreenerForm).isPresent();
    assertThat(preScreenerForm.get().adminName()).isEqualTo("name-one");

    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            program.id(),
            Locale.US,
            "a",
            "a",
            "a",
            "a",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.PRE_SCREENER_FORM);
    preScreenerForm = ps.getPreScreenerForm();
    assertThat(preScreenerForm).isPresent();
    assertThat(preScreenerForm.get().adminName()).isEqualTo(program.adminName());
    Optional<ProgramDefinition> oldPreScreener =
        ps.getActiveAndDraftPrograms().getDraftProgramDefinition("name-one");
    assertThat(oldPreScreener).isPresent();
    assertThat(oldPreScreener.get().programType()).isEqualTo(ProgramType.DEFAULT);
  }

  @Test
  public void updateProgram_allowsUpdatingPreScreenerForm() throws Exception {
    ErrorAnd<ProgramDefinition, CiviFormError> preScreenerForm =
        ps.createProgramDefinition(
            "name-one",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            preScreenerForm.getResult().id(),
            Locale.US,
            "a",
            "a",
            "a",
            "a",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
  }

  @Test
  public void updateProgram_allowsUpdatingPreScreenerFormToDefaultProgram() throws Exception {
    ErrorAnd<ProgramDefinition, CiviFormError> preScreenerForm =
        ps.createProgramDefinition(
            "name-one",
            "description",
            "display name",
            "display description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")),
            /* enumeratorImprovementsEnabled= */ false);

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            preScreenerForm.getResult().id(),
            Locale.US,
            "a",
            "a",
            "a",
            "a",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.DEFAULT);
  }

  @Test
  public void updateProgram_clearsEligibilityConditionsWhenSettingPreScreenerForm()
      throws Exception {
    QuestionDefinition question = nameQuestion;
    EligibilityDefinition eligibility =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.FIRST_NAME,
                            Operator.EQUAL_TO,
                            PredicateValue.of(""))),
                    PredicateAction.HIDE_BLOCK))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withEligibilityDefinition(eligibility)
            .withBlock()
            .withEligibilityDefinition(eligibility)
            .buildDefinition();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            program.id(),
            Locale.US,
            "a",
            "a",
            "a",
            "a",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.PRE_SCREENER_FORM,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.PRE_SCREENER_FORM);
    assertThat(result.getResult().getBlockCount()).isEqualTo(2);
    assertThat(result.getResult().getBlockDefinitionByIndex(0).get().eligibilityDefinition())
        .isNotPresent();
    assertThat(result.getResult().getBlockDefinitionByIndex(1).get().eligibilityDefinition())
        .isNotPresent();
  }

  @Test
  public void updateProgram_doesNotClearEligibilityConditionsForDefaultProgram() throws Exception {
    QuestionDefinition question = nameQuestion;
    EligibilityDefinition eligibility =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.FIRST_NAME,
                            Operator.EQUAL_TO,
                            PredicateValue.of(""))),
                    PredicateAction.HIDE_BLOCK))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withEligibilityDefinition(eligibility)
            .buildDefinition();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            program.id(),
            Locale.US,
            "a",
            "a",
            "a",
            "a",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(new ApplicationStep("title", "description")));

    assertThat(result.hasResult()).isTrue();
    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().programType()).isEqualTo(ProgramType.DEFAULT);
    assertThat(result.getResult().getBlockCount()).isEqualTo(1);
    assertThat(result.getResult().getLastBlockDefinition().eligibilityDefinition()).isPresent();
  }

  @Test
  public void updateProgram_preservesExistingTranslationsOnApplicationSteps() throws Exception {
    ProgramDefinition originalProgram =
        ProgramBuilder.newDraftProgram("original", "original description")
            .withApplicationSteps(
                ImmutableList.of(
                    new ApplicationStep(
                        LocalizedStrings.withDefaultValue("step one title")
                            .updateTranslation(Locale.FRENCH, "step one french title"),
                        LocalizedStrings.withDefaultValue("step one description")
                            .updateTranslation(Locale.FRENCH, "step one french description")),
                    new ApplicationStep(
                        LocalizedStrings.withDefaultValue("step two title")
                            .updateTranslation(Locale.FRENCH, "step two french title"),
                        LocalizedStrings.withDefaultValue("step two description")
                            .updateTranslation(Locale.FRENCH, "step two french description")),
                    new ApplicationStep(
                        LocalizedStrings.withDefaultValue("step three title")
                            .updateTranslation(Locale.FRENCH, "step three french title"),
                        LocalizedStrings.withDefaultValue("step three description")
                            .updateTranslation(Locale.FRENCH, "step three french description")),
                    new ApplicationStep(
                        LocalizedStrings.withDefaultValue("step four title")
                            .updateTranslation(Locale.FRENCH, "step four french title"),
                        LocalizedStrings.withDefaultValue("step four description")
                            .updateTranslation(Locale.FRENCH, "step four french description"))))
            .buildDefinition();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateProgramDefinition(
            originalProgram.id(),
            Locale.US,
            "new description",
            "name",
            "description",
            "short display description",
            "",
            "https://usa.gov",
            DisplayMode.PUBLIC.getValue(),
            ImmutableList.of(
                ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
            /* eligibilityIsGating= */ true,
            /* loginOnly= */ false,
            false,
            ProgramType.DEFAULT,
            ImmutableList.of(),
            /* categoryIds= */ ImmutableList.of(),
            ImmutableList.of(
                new ApplicationStep("new step one title", "step one description"),
                new ApplicationStep("step two title", "new step two description"),
                new ApplicationStep("new step three title", "new step three description"),
                new ApplicationStep("step four title", "step four description")));

    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgram = result.getResult();

    ProgramDefinition found = ps.getFullProgramDefinition(updatedProgram.id());

    ApplicationStep stepOne = found.applicationSteps().get(0);
    ApplicationStep stepTwo = found.applicationSteps().get(1);
    ApplicationStep stepThree = found.applicationSteps().get(2);
    ApplicationStep stepFour = found.applicationSteps().get(3);

    // Title changed for step one, so title translations should be cleared but description
    // translations should persist
    assertThat(stepOne.getTitle().getDefault()).isEqualTo("new step one title");
    assertThat(stepOne.getTitle().maybeGet(Locale.FRENCH)).isEqualTo(Optional.empty());
    assertThat(stepOne.getDescription().getDefault()).isEqualTo("step one description");
    assertThat(stepOne.getDescription().maybeGet(Locale.FRENCH))
        .isEqualTo(Optional.of("step one french description"));

    // Description changed for step two, so description translations should be cleared but title
    // translations should persist
    assertThat(stepTwo.getTitle().getDefault()).isEqualTo("step two title");
    assertThat(stepTwo.getTitle().maybeGet(Locale.FRENCH))
        .isEqualTo(Optional.of("step two french title"));
    assertThat(stepTwo.getDescription().getDefault()).isEqualTo("new step two description");
    assertThat(stepTwo.getDescription().maybeGet(Locale.FRENCH)).isEqualTo(Optional.empty());

    // Both title and description changed for step three, so translations for both should have been
    // cleared
    assertThat(stepThree.getTitle().getDefault()).isEqualTo("new step three title");
    assertThat(stepThree.getTitle().maybeGet(Locale.FRENCH)).isEqualTo(Optional.empty());
    assertThat(stepThree.getDescription().getDefault()).isEqualTo("new step three description");
    assertThat(stepThree.getDescription().maybeGet(Locale.FRENCH)).isEqualTo(Optional.empty());

    // Neither title nor description changed for step four, so translations for both should persist
    assertThat(stepFour.getTitle().getDefault()).isEqualTo("step four title");
    assertThat(stepFour.getTitle().maybeGet(Locale.FRENCH))
        .isEqualTo(Optional.of("step four french title"));
    assertThat(stepFour.getDescription().getDefault()).isEqualTo("step four description");
    assertThat(stepFour.getDescription().maybeGet(Locale.FRENCH))
        .isEqualTo(Optional.of("step four french description"));
  }

  @Test
  public void getProgramDefinition() throws Exception {
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();
    ProgramDefinition found = ps.getFullProgramDefinition(programDefinition.id());

    assertThat(found.adminName()).isEqualTo(programDefinition.adminName());
  }

  @Test
  public void getProgramDefinition_throwsWhenProgramNotFound() {
    assertThatThrownBy(() -> ps.getFullProgramDefinition(1L))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID");
  }

  @Test
  public void getProgramDefinition_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.addQuestionsToBlock(
        program.id(),
        1L,
        ImmutableList.of(question.getId()),
        /* enumeratorImprovementsEnabled= */ false,
        /* fileUploadQuestionImprovementsEnabled= */ false);

    ProgramDefinition found = ps.getFullProgramDefinition(program.id());

    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void getProgramDefinitionAsync_getsDraftProgram() {
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getFullProgramDefinitionAsync(programDefinition.id());

    assertThat(found.toCompletableFuture().join().adminName())
        .isEqualTo(programDefinition.adminName());
    assertThat(found.toCompletableFuture().join().id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getProgramDefinitionAsync_getsActiveProgram() {
    ProgramDefinition programDefinition = ProgramBuilder.newActiveProgram().buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getFullProgramDefinitionAsync(programDefinition.id());
    assertThat(found.toCompletableFuture().join().id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getProgramDefinitionAsync_cannotFindRequestedProgram_throwsException() {
    ProgramDefinition programDefinition = ProgramBuilder.newActiveProgram().buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getFullProgramDefinitionAsync(programDefinition.id() + 1);

    assertThatThrownBy(() -> found.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasRootCauseInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID");
  }

  @Test
  public void getProgramDefinitionAsync_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();

    ProgramDefinition found =
        ps.getFullProgramDefinitionAsync(program.id()).toCompletableFuture().join();

    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void getProgramDefinitionAsync_setsCacheWithQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();

    ProgramDefinition found =
        ps.getFullProgramDefinitionAsync(program.id()).toCompletableFuture().join();
    ProgramDefinition cachedProgram =
        (ProgramDefinition) programDefCache.get(String.valueOf(program.id())).get();

    QuestionDefinition foundQuestion =
        cachedProgram
            .blockDefinitions()
            .get(0)
            .programQuestionDefinitions()
            .get(0)
            .getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
    assertThat(found.getQuestionIdsInProgram()).isEqualTo(cachedProgram.getQuestionIdsInProgram());
  }

  @Test
  public void getFullProgramDefinitionAsync_cacheHit_doesNotQueryDatabase() {
    QuestionDefinition question = nameQuestion;
    ProgramModel program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();

    // Prime the full-program-definition cache.
    ProgramDefinition initial =
        ps.getFullProgramDefinitionAsync(program.id).toCompletableFuture().join();
    assertThat(programDefCache.get(String.valueOf(program.id))).isPresent();

    // Subsequent cache hits should not execute any SQL queries (neither getDraftVersion nor
    // lookupProgramSync / syncProgramAssociations).
    sqlStatementsSinceLastCount();
    ProgramDefinition fromIdCache =
        ps.getFullProgramDefinitionAsync(program.id).toCompletableFuture().join();
    ProgramDefinition fromModelCache =
        ps.getFullProgramDefinition(program).toCompletableFuture().join();
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(0));
    assertThat(fromIdCache).isEqualTo(initial);
    assertThat(fromModelCache).isEqualTo(initial);
  }

  @Test
  public void getShallowProgramDefinition_doesNotHydrateQuestionDefinitionsOrPopulateCache()
      throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramModel program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();

    ProgramDefinition found = ps.getShallowProgramDefinition(program.id);

    assertThat(found.id()).isEqualTo(program.id);
    assertThat(found.adminName()).isEqualTo(program.getProgramDefinition().adminName());
    assertThat(
            found
                .blockDefinitions()
                .get(0)
                .programQuestionDefinitions()
                .get(0)
                .hasQuestionDefinition())
        .isFalse();
    assertThat(programDefCache.get(String.valueOf(program.id))).isEmpty();
  }

  @Test
  public void getShallowProgramDefinition_throwsWhenProgramNotFound() {
    assertThatThrownBy(() -> ps.getShallowProgramDefinition(9999L))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID");
  }

  @Test
  public void getShallowProgramDefinition_cacheHit_doesNotQueryDatabase() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramModel program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();

    ProgramDefinition initial =
        ps.getFullProgramDefinitionAsync(program.id).toCompletableFuture().join();
    assertThat(programDefCache.get(String.valueOf(program.id))).isPresent();

    sqlStatementsSinceLastCount();
    ProgramDefinition syncResult = ps.getShallowProgramDefinition(program.id);
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(0));
    assertThat(syncResult).isEqualTo(initial);
  }

  @Test
  public void getProgramDefinitionAsync_doesNotSetCacheForDraft() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();

    ProgramDefinition found =
        ps.getFullProgramDefinitionAsync(program.id()).toCompletableFuture().join();
    Optional<ProgramDefinition> maybeCachedProgram =
        programDefCache.get(String.valueOf(program.id()));

    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
    assertThat(maybeCachedProgram).isEmpty();
  }

  @Test
  public void getActiveProgramDefinitionAsync_getsActiveProgram() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Test Program").buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getActiveFullProgramDefinitionAsync(programDefinition.slug());

    assertThat(found.toCompletableFuture().join().id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getActiveProgramDefinitionAsync_cannotFindRequestedProgram_throwsException() {
    ProgramBuilder.newActiveProgram("Test Program").buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getActiveFullProgramDefinitionAsync("non-existent-program");

    assertThatThrownBy(() -> found.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasRootCauseInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for slug: non-existent-program");
  }

  @Test
  public void getActiveShallowProgramDefinitionAsync_getsActiveProgramWithoutHydratingQuestions() {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Test Program")
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();

    ProgramDefinition found =
        ps.getActiveShallowProgramDefinitionAsync(programDefinition.slug())
            .toCompletableFuture()
            .join();

    assertThat(found.id()).isEqualTo(programDefinition.id());
    assertThat(
            found
                .blockDefinitions()
                .get(0)
                .programQuestionDefinitions()
                .get(0)
                .hasQuestionDefinition())
        .isFalse();
    assertThat(programDefCache.get(String.valueOf(programDefinition.id()))).isEmpty();
  }

  @Test
  public void getActiveShallowProgramDefinitionAsync_cannotFindRequestedProgram_throwsException() {
    ProgramBuilder.newDraftProgram("Draft Only Program").buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getActiveShallowProgramDefinitionAsync("draft-only-program");

    assertThatThrownBy(() -> found.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasRootCauseInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for slug: draft-only-program");
  }

  @Test
  public void getDraftProgramDefinitionAsync_getsDraftProgram() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram("Test Program").buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getActiveOrDraftFullProgramDefinitionAsync(programDefinition.slug());

    assertThat(found.toCompletableFuture().join().id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getActiveOrDraftProgramDefinitionAsync_getsDraftProgram() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Test Program").buildDefinition();

    CompletionStage<ProgramDefinition> found =
        ps.getActiveOrDraftFullProgramDefinitionAsync(programDefinition.slug());

    assertThat(found.toCompletableFuture().join().id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getActiveOrDraftProgramDefinitionAsync_getsActiveProgram() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram("Test Program").buildDefinition();

    ProgramDefinition found = ps.getDraftFullProgramDefinition(programDefinition.slug());

    assertThat(found.id()).isEqualTo(programDefinition.id());
  }

  @Test
  public void getDraftProgramDefinitionAsync_cannotFindRequestedProgram_throwsException() {
    ProgramBuilder.newDraftProgram("Test Program").buildDefinition();

    assertThatThrownBy(() -> ps.getDraftFullProgramDefinition("non-existent-program"))
        .isInstanceOf(ProgramDraftNotFoundException.class)
        .hasMessageContaining("Program draft not found for slug: non-existent-program");
  }

  @Test
  public void getSlug() throws Exception {
    ProgramDefinition programDefinition = ProgramBuilder.newActiveProgram().buildDefinition();
    String foundSlug = ps.getSlug(programDefinition.id());

    assertThat(foundSlug).isEqualTo(programDefinition.slug());
  }

  @Test
  public void getSlug_programMissing_throws() {
    var throwableAssert = assertThatThrownBy(() -> ps.getSlug(1));

    throwableAssert.isExactlyInstanceOf(ProgramNotFoundException.class);
  }

  @Test
  public void getSlugAsync_returnsSlugAndUsesCache() {
    QuestionDefinition question = nameQuestion;
    ProgramModel program =
        ProgramBuilder.newActiveProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();

    // Cache miss reads from DB.
    String slugFromDb = ps.getSlugAsync(program.id).toCompletableFuture().join();
    assertThat(slugFromDb).isEqualTo(program.getSlug());

    // Prime cache, then verify getSlugAsync does zero SQL reads.
    ps.getFullProgramDefinitionAsync(program.id).toCompletableFuture().join();
    sqlStatementsSinceLastCount();
    String slugFromCache = ps.getSlugAsync(program.id).toCompletableFuture().join();
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(0));
    assertThat(slugFromCache).isEqualTo(program.getSlug());
  }

  @Test
  public void getSlugAsync_programMissing_throws() {
    CompletionStage<String> found = ps.getSlugAsync(9999L);

    assertThatThrownBy(() -> found.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasRootCauseInstanceOf(ProgramNotFoundException.class);
  }

  @Test
  public void getActiveProgramId_success() {
    ProgramDefinition activeProgram =
        ProgramBuilder.newActiveProgram("test-program").buildDefinition();
    CompletionStage<Long> result = ps.getActiveProgramId(activeProgram.slug());

    assertThat(result.toCompletableFuture().join()).isEqualTo(activeProgram.id());
  }

  @Test
  public void getActiveProgramId_error_programNotFound() {
    CompletionStage<Long> result = ps.getActiveProgramId("nonexistent-program");

    assertThatThrownBy(() -> result.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasCauseInstanceOf(java.lang.RuntimeException.class)
        .hasMessageContaining("Program not found for slug: nonexistent-program");
  }

  @Test
  public void addBlockToProgram_noProgram_throwsProgramNotFoundException() {
    assertThatThrownBy(
            () ->
                ps.addBlockToProgram(
                    /* programId= */ 1L,
                    /* isEnumerator= */ Optional.empty(),
                    /* enumeratorImprovementsEnabled= */ false))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessage("Program not found for ID: 1");
  }

  @Test
  public void addBlockToProgram_emptyBlock_returnsProgramDefinitionWithBlock() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram().withBlock("Screen 1").buildDefinition();
    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addBlockToProgram(
            /* programId= */ programDefinition.id(),
            /* isEnumerator= */ Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isNotEmpty();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition found = ps.getFullProgramDefinition(programDefinition.id());

    assertThat(found.blockDefinitions()).hasSize(2);
    assertThat(found.blockDefinitions())
        .containsExactlyElementsOf(updatedProgramDefinition.blockDefinitions());

    BlockDefinition emptyBlock = found.blockDefinitions().get(0);
    assertThat(emptyBlock.name()).isEqualTo("Screen 1");
    assertThat(emptyBlock.description()).isEqualTo("");
    assertThat(emptyBlock.programQuestionDefinitions()).hasSize(0);

    BlockDefinition newBlock = found.blockDefinitions().get(1);
    assertThat(newBlock.id()).isEqualTo(addedBlock.id());
    assertThat(newBlock.name()).isEqualTo("Screen 2");
    assertThat(newBlock.description()).isEqualTo("Screen 2 description");
    assertThat(newBlock.programQuestionDefinitions()).hasSize(0);
  }

  @Test
  public void addBlockToProgram_returnsProgramDefinitionWithBlock() throws Exception {
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();
    long programId = programDefinition.id();

    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addBlockToProgram(
            /* programId= */ programDefinition.id(),
            /* isEnumerator= */ Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isNotEmpty();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition found = ps.getFullProgramDefinition(programId);

    assertThat(found.blockDefinitions()).hasSize(2);
    assertThat(found.blockDefinitions())
        .containsExactlyElementsOf(updatedProgramDefinition.blockDefinitions());
    assertThat(found.blockDefinitions().get(1).id()).isEqualTo(addedBlock.id());
  }

  @Test
  public void addBlockToProgram_withIsEnumerator_returnsProgramDefinitionWithEnumeratorBlock()
      throws Exception {
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();
    long programId = programDefinition.id();

    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addBlockToProgram(
            /* programId= */ programDefinition.id(),
            /* isEnumerator= */ Optional.of(true),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isNotEmpty();

    ProgramDefinition found = ps.getFullProgramDefinition(programId);

    assertThat(found.blockDefinitions()).hasSize(2);
    assertThat(found.blockDefinitions())
        .containsExactlyElementsOf(updatedProgramDefinition.blockDefinitions());
    assertThat(found.blockDefinitions().get(1).getIsEnumerator()).isEqualTo(true);
  }

  @Test
  public void addRepeatedBlockToProgram() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs())
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addRepeatedBlockToProgram(program.id, 1L, /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isNotEmpty();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition found = ps.getFullProgramDefinition(program.id);

    assertThat(found.blockDefinitions()).hasSize(4);
    assertThat(found.getBlockDefinitionByIndex(0).get().hasEnumeratorQuestion()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(0).get().isRepeated()).isFalse();
    assertThat(found.getBlockDefinitionByIndex(0).get().getQuestionDefinition(0))
        .isEqualTo(testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition());

    assertThat(found.getBlockDefinitionByIndex(1).get().hasEnumeratorQuestion()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(1).get().isRepeated()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(1).get().enumeratorId()).contains(1L);
    assertThat(found.getBlockDefinitionByIndex(1).get().getQuestionDefinition(0))
        .isEqualTo(
            testQuestionBank
                .enumeratorNestedApplicantHouseholdMemberJobs()
                .getQuestionDefinition());

    // The newly added block.
    assertThat(found.getBlockDefinitionByIndex(2).get().isRepeated()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(2).get().enumeratorId()).contains(1L);
    assertThat(found.getBlockDefinitionByIndex(2).get().getQuestionCount()).isEqualTo(0);
    assertThat(found.getBlockDefinitionByIndex(2).get().id()).isEqualTo(addedBlock.id());

    assertThat(found.getBlockDefinitionByIndex(3).get().isRepeated()).isFalse();
    assertThat(found.getBlockDefinitionByIndex(3).get().getQuestionDefinition(0))
        .isEqualTo(testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition());

    assertThat(found.blockDefinitions())
        .containsExactlyElementsOf(updatedProgramDefinition.blockDefinitions());
  }

  @Test
  public void addRepeatedBlockToProgram_toEndOfBlockList() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorNestedApplicantHouseholdMemberJobs())
            .build();

    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addRepeatedBlockToProgram(program.id, 2L, /* enumeratorImprovementsEnabled= */ false);

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isNotEmpty();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition found = ps.getFullProgramDefinition(program.id);

    assertThat(found.blockDefinitions()).hasSize(4);
    assertThat(found.getBlockDefinitionByIndex(0).get().hasEnumeratorQuestion()).isFalse();
    assertThat(found.getBlockDefinitionByIndex(0).get().isRepeated()).isFalse();
    assertThat(found.getBlockDefinitionByIndex(0).get().getQuestionDefinition(0))
        .isEqualTo(testQuestionBank.textApplicantFavoriteColor().getQuestionDefinition());

    assertThat(found.getBlockDefinitionByIndex(1).get().hasEnumeratorQuestion()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(1).get().isRepeated()).isFalse();
    assertThat(found.getBlockDefinitionByIndex(1).get().getQuestionDefinition(0))
        .isEqualTo(testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition());

    assertThat(found.getBlockDefinitionByIndex(2).get().hasEnumeratorQuestion()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(2).get().isRepeated()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(2).get().enumeratorId()).contains(2L);
    assertThat(found.getBlockDefinitionByIndex(2).get().getQuestionDefinition(0))
        .isEqualTo(
            testQuestionBank
                .enumeratorNestedApplicantHouseholdMemberJobs()
                .getQuestionDefinition());

    // The newly added block.
    assertThat(found.getBlockDefinitionByIndex(3).get().isRepeated()).isTrue();
    assertThat(found.getBlockDefinitionByIndex(3).get().enumeratorId()).contains(2L);
    assertThat(found.getBlockDefinitionByIndex(3).get().getQuestionCount()).isEqualTo(0);
    assertThat(found.blockDefinitions())
        .containsExactlyElementsOf(updatedProgramDefinition.blockDefinitions());
    assertThat(found.getBlockDefinitionByIndex(3).get().id()).isEqualTo(addedBlock.id());
  }

  @Test
  public void addRepeatedBlockToProgram_invalidProgramId_throwsProgramNotFoundException() {
    assertThatThrownBy(
            () -> ps.addRepeatedBlockToProgram(1L, 1L, /* enumeratorImprovementsEnabled= */ false))
        .isInstanceOf(ProgramNotFoundException.class);
  }

  @Test
  public void
      addRepeatedBlockToProgram_invalidEnumeratorId_throwsProgramBlockDefinitionNotFoundException() {
    ProgramModel program = ProgramBuilder.newActiveProgram().build();

    assertThatThrownBy(
            () ->
                ps.addRepeatedBlockToProgram(
                    program.id, 5L, /* enumeratorImprovementsEnabled= */ false))
        .isInstanceOf(ProgramBlockDefinitionNotFoundException.class);
  }

  @Test
  public void updateBlock_noProgram_throwsProgramNotFoundException() {
    assertThatThrownBy(() -> ps.updateBlock(1L, 1L, new BlockForm("block", "description")))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessage("Program not found for ID: 1");
  }

  @Test
  public void updateBlock_invalidBlock_returnsErrors() throws Exception {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateBlock(program.id(), 1L, new BlockForm());

    // Returns the unmodified program definition.
    assertThat(result.hasResult()).isTrue();
    assertThat(result.getResult().adminName()).isEqualTo(program.adminName());
    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsOnly(
            CiviFormError.of("screen name cannot be blank"),
            CiviFormError.of("screen description cannot be blank"));
  }

  @Test
  public void updateBlock() throws Exception {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    BlockForm blockForm = new BlockForm();
    blockForm.setName("new screen name");
    blockForm.setDescription("new description");

    ErrorAnd<ProgramDefinition, CiviFormError> result = ps.updateBlock(program.id(), 1L, blockForm);
    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();

    ProgramDefinition found = ps.getFullProgramDefinition(program.id());

    assertThat(found.blockDefinitions()).hasSize(1);
    assertThat(found.getBlockDefinition(1L).name()).isEqualTo("new screen name");
    assertThat(found.getBlockDefinition(1L).description()).isEqualTo("new description");
  }

  @Test
  public void setBlockQuestions_updatesBlock() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();
    Long programId = programDefinition.id();

    ps.setBlockQuestions(
        programId,
        1L,
        ImmutableList.of(ProgramQuestionDefinition.create(question, Optional.of(programId))));
    ProgramDefinition found = ps.getFullProgramDefinition(programId);

    assertThat(found.blockDefinitions()).hasSize(1);

    BlockDefinition foundBlock = found.blockDefinitions().get(0);
    assertThat(foundBlock.programQuestionDefinitions()).hasSize(1);

    ProgramQuestionDefinition foundPqd =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0);
    assertThat(foundPqd.id()).isEqualTo(question.getId());
    assertThat(foundPqd.getQuestionDefinition()).isInstanceOf(NameQuestionDefinition.class);
    assertThat(foundPqd.getQuestionDefinition().getName()).isEqualTo("applicant name");
  }

  @Test
  public void setBlockQuestions_withBogusBlockId_throwsProgramBlockDefinitionNotFoundException() {
    ProgramDefinition p =
        ps.createProgramDefinition(
                "name",
                "description",
                "name",
                "description",
                "short display description",
                "",
                "https://usa.gov",
                DisplayMode.PUBLIC.getValue(),
                ImmutableList.of(),
                /* eligibilityIsGating= */ true,
                /* loginOnly= */ false,
                /* usesScoring= */ false,
                ProgramType.DEFAULT,
                ImmutableList.of(),
                /* categoryIds= */ ImmutableList.of(),
                ImmutableList.of(new ApplicationStep("title", "description")),
                /* enumeratorImprovementsEnabled= */ false)
            .getResult();
    assertThatThrownBy(() -> ps.setBlockQuestions(p.id(), 100L, ImmutableList.of()))
        .isInstanceOf(ProgramBlockDefinitionNotFoundException.class)
        .hasMessage(
            String.format(
                "Block not found in Program (ID %d) for block definition ID 100", p.id()));
  }

  @Test
  public void setBlockQuestions_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition = ProgramBuilder.newDraftProgram().buildDefinition();
    Long programId = programDefinition.id();

    ProgramDefinition found =
        ps.setBlockQuestions(
            programId,
            1L,
            ImmutableList.of(ProgramQuestionDefinition.create(question, Optional.of(programId))));
    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void setBlockQuestions_overwritesPredicateQuestion_throwsException() {
    QuestionDefinition question = nameQuestion;
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    question.getId(), Scalar.FIRST_NAME, Operator.EQUAL_TO, PredicateValue.of(""))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .withBlock()
            .withVisibilityPredicate(predicate)
            .buildDefinition();

    // Overwriting the question in the first block invalidates the predicate in the second block.
    assertThatExceptionOfType(IllegalPredicateOrderingException.class)
        .isThrownBy(
            () ->
                ps.setBlockQuestions(
                    program.id(),
                    1L,
                    ImmutableList.of(
                        ProgramQuestionDefinition.create(
                            addressQuestion, Optional.of(program.id())))))
        .withMessage("This action would invalidate a block condition");
  }

  @Test
  public void addQuestionsToBlock_withDuplicatedQuestions_throwsCantAddQuestionToBlockException() {
    QuestionDefinition questionA = nameQuestion;

    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(questionA)
            .build();

    assertThatThrownBy(
            () ->
                ps.addQuestionsToBlock(
                    program.id,
                    1L,
                    ImmutableList.of(questionA.getId()),
                    /* enumeratorImprovementsEnabled= */ false,
                    /* fileUploadQuestionImprovementsEnabled= */ false))
        .isInstanceOf(CantAddQuestionToBlockException.class)
        .hasMessage(
            String.format(
                "Can't add question to the block. Error: DUPLICATE. Program ID %d, block ID %d,"
                    + " question ID %d",
                program.id, 1L, questionA.getId()));
  }

  @Test
  public void addQuestionsToBlock_addsQuestionsToTheBlock() throws Exception {
    QuestionDefinition questionA = nameQuestion;
    QuestionDefinition questionB = addressQuestion;

    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(questionA)
            .buildDefinition();

    program =
        ps.addQuestionsToBlock(
            program.id(),
            1L,
            ImmutableList.of(questionB.getId()),
            /* enumeratorImprovementsEnabled= */ false,
            /* fileUploadQuestionImprovementsEnabled= */ false);

    assertThat(program.hasQuestion(questionA)).isTrue();
    assertThat(program.hasQuestion(questionB)).isTrue();
  }

  @Test
  public void addQuestionsToBlock_setsIsEnumeratorOnBlockDefinition_whenQuestionIsEnumerator()
      throws Exception {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().withBlock().buildDefinition();

    program =
        ps.addQuestionsToBlock(
            program.id(),
            1L,
            ImmutableList.of(enumeratorQuestion.getId()),
            /* enumeratorImprovementsEnabled= */ false,
            /* fileUploadQuestionImprovementsEnabled= */ false);

    assertThat(program.hasQuestion(enumeratorQuestion)).isTrue();
    assertThat(program.getBlockDefinitionByIndex(0).get().getIsEnumerator()).isTrue();
  }

  @Test
  public void
      addQuestionsToBlock_isRepeatedBlockWithNonEnumeratorQuestion_enumeratorImprovementsEnabled_createsQuestionCopy()
          throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withName("enumerator")
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock("repeatedBlock")
            .buildDefinition();

    programDefinition =
        ps.addQuestionsToBlock(
            programDefinition.id(),
            2L,
            ImmutableList.of(nameQuestion.getId()),
            /* enumeratorImprovementsEnabled= */ true,
            /* fileUploadQuestionImprovementsEnabled= */ false);
    assertThat(programDefinition.getBlockDefinitionByIndex(0).get().hasEnumeratorQuestion())
        .isTrue();

    BlockDefinition repeatedBlock = programDefinition.getBlockDefinitionByIndex(1).get();
    assertThat(repeatedBlock.isRepeated()).isTrue();
    assertThat(programDefinition.hasQuestion(nameQuestion)).isFalse();
    assertThat(repeatedBlock.getQuestionCount()).isEqualTo(1);

    QuestionDefinition repeatedQuestion = repeatedBlock.getQuestionDefinition(0);
    assertThat(repeatedQuestion.getEnumeratorId().get())
        .isEqualTo(testQuestionBank.enumeratorApplicantHouseholdMembers().id);
    String listSetName =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition().getName();
    assertThat(repeatedQuestion.getName())
        .isEqualTo(String.format("%s (%s)", nameQuestion.getName(), listSetName));
  }

  @Test
  public void
      addQuestionsToBlock_isRepeatedBlockWithNonEnumeratorQuestion_enumeratorImprovementsDisabled_throws()
          throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withName("enumerator")
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .withRepeatedBlock("repeatedBlock")
            .buildDefinition();

    assertThatThrownBy(
            () ->
                ps.addQuestionsToBlock(
                    programDefinition.id(),
                    2L,
                    ImmutableList.of(nameQuestion.getId()),
                    /* enumeratorImprovementsEnabled= */ false,
                    /* fileUploadQuestionImprovementsEnabled= */ false))
        .isInstanceOf(CantAddQuestionToBlockException.class)
        .hasMessage(
            String.format(
                "Can't add question to the block. Error: %s. Program ID %d, block ID %d, question"
                    + " ID %d",
                "ENUMERATOR_MISMATCH", programDefinition.id(), 2L, nameQuestion.getId()));
  }

  @Test
  public void removeQuestionsFromBlock_withoutQuestion_throwsQuestionNotFoundException()
      throws Exception {
    QuestionDefinition questionA = nameQuestion;
    ProgramModel program = ProgramBuilder.newDraftProgram().withBlock().build();

    assertThatThrownBy(
            () ->
                ps.removeQuestionsFromBlock(
                    program.id,
                    1L,
                    ImmutableList.of(questionA.getId()),
                    mockSettingsManifest,
                    fakeRequest))
        .isInstanceOf(QuestionNotFoundException.class)
        .hasMessage(
            String.format(
                "Question (ID %d) not found in Program (ID %d)", questionA.getId(), program.id));
  }

  @Test
  public void removeQuestionsFromBlock_removesQuestionsFromTheBlock() throws Exception {
    QuestionDefinition questionA = nameQuestion;
    QuestionDefinition questionB = addressQuestion;

    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(questionA)
            .withRequiredQuestionDefinition(questionB)
            .buildDefinition();

    program =
        ps.removeQuestionsFromBlock(
            program.id(),
            1L,
            ImmutableList.of(questionB.getId()),
            mockSettingsManifest,
            fakeRequest);

    assertThat(program.hasQuestion(questionA)).isTrue();
    assertThat(program.hasQuestion(questionB)).isFalse();
  }

  @Test
  public void
      removeQuestionsFromBlock_setsIsEnumeratorFalseOnBlockDefinition_withEnumeratorImprovementsDisabled()
          throws Exception {
    when(mockSettingsManifest.getEnumeratorImprovementsEnabled(fakeRequest)).thenReturn(false);

    ProgramDefinition program = ProgramBuilder.newDraftProgram().withBlock().buildDefinition();

    program =
        ps.addQuestionsToBlock(
            program.id(),
            1L,
            ImmutableList.of(enumeratorQuestion.getId()),
            /* enumeratorImprovementsEnabled= */ false,
            /* fileUploadQuestionImprovementsEnabled= */ false);

    assertThat(program.hasQuestion(enumeratorQuestion)).isTrue();
    assertThat(program.getBlockDefinitionByIndex(0).get().getIsEnumerator()).isTrue();

    program =
        ps.removeQuestionsFromBlock(
            program.id(),
            1L,
            ImmutableList.of(enumeratorQuestion.getId()),
            mockSettingsManifest,
            fakeRequest);

    assertThat(program.hasQuestion(enumeratorQuestion)).isFalse();
    assertThat(program.getBlockDefinitionByIndex(0).get().getIsEnumerator()).isFalse();
  }

  @Test
  public void
      removeQuestionsFromBlock_doesNotSetIsEnumeratorFalseOnBlockDefinition_withEnumeratorImprovementsEnabled()
          throws Exception {
    when(mockSettingsManifest.getEnumeratorImprovementsEnabled(fakeRequest)).thenReturn(true);

    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram().withEnumeratorBlock().buildDefinition();

    programDefinition =
        ps.addQuestionsToBlock(
            programDefinition.id(),
            1L,
            ImmutableList.of(enumeratorQuestion.getId()),
            /* enumeratorImprovementsEnabled= */ true,
            /* fileUploadQuestionImprovementsEnabled= */ false);

    assertThat(programDefinition.hasQuestion(enumeratorQuestion)).isTrue();
    assertThat(programDefinition.getBlockDefinitionByIndex(0).get().getIsEnumerator()).isTrue();

    // Remove the enumerator question as in test above, but expect isEnumerator to stay true
    programDefinition =
        ps.removeQuestionsFromBlock(
            programDefinition.id(),
            1L,
            ImmutableList.of(enumeratorQuestion.getId()),
            mockSettingsManifest,
            fakeRequest);

    assertThat(programDefinition.hasQuestion(enumeratorQuestion)).isFalse();
    assertThat(programDefinition.getBlockDefinitionByIndex(0).get().getIsEnumerator()).isTrue();
  }

  @Test
  public void removeQuestionsFromBlock_invalidatesPredicate_throwsException() {
    QuestionDefinition question = nameQuestion;
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    question.getId(), Scalar.FIRST_NAME, Operator.EQUAL_TO, PredicateValue.of(""))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .withBlock()
            .withVisibilityPredicate(predicate)
            .buildDefinition();

    assertThatExceptionOfType(IllegalPredicateOrderingException.class)
        .isThrownBy(
            () ->
                ps.removeQuestionsFromBlock(
                    program.id(),
                    1L,
                    ImmutableList.of(question.getId()),
                    mockSettingsManifest,
                    fakeRequest))
        .withMessage("This action would invalidate a block condition");
  }

  @Test
  public void setBlockPredicate_updatesBlock() throws Exception {
    QuestionModel question = testQuestionBank.addressApplicantAddress();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(question)
            .withBlock()
            .build();

    var cityPredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.CITY, Operator.EQUAL_TO, PredicateValue.of("")));
    var statePredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.STATE, Operator.EQUAL_TO, PredicateValue.of("")));
    var zipPredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.ZIP, Operator.EQUAL_TO, PredicateValue.of("")));
    // Exercise all node types.
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                OrNode.create(
                    ImmutableList.of(
                        cityPredicate,
                        PredicateExpressionNode.create(
                            AndNode.create(ImmutableList.of(statePredicate, zipPredicate)))))),
            PredicateAction.HIDE_BLOCK);

    ps.setBlockVisibilityPredicate(program.id, 2L, Optional.of(predicate));

    ProgramDefinition found = ps.getFullProgramDefinition(program.id);

    // Verify serialization and deserialization.
    assertThat(found.blockDefinitions().get(1).visibilityPredicate()).hasValue(predicate);
  }

  @Test
  public void setBlockPredicate_withBogusBlockId_throwsProgramBlockDefinitionNotFoundException() {
    ProgramDefinition p = ProgramBuilder.newDraftProgram().buildDefinition();
    assertThatThrownBy(
            () ->
                ps.setBlockVisibilityPredicate(
                    p.id(),
                    100L,
                    Optional.of(
                        PredicateDefinition.create(
                            PredicateExpressionNode.create(
                                LeafOperationExpressionNode.create(
                                    1L, Scalar.CITY, Operator.EQUAL_TO, PredicateValue.of(""))),
                            PredicateAction.HIDE_BLOCK))))
        .isInstanceOf(ProgramBlockDefinitionNotFoundException.class)
        .hasMessage(
            String.format(
                "Block not found in Program (ID %d) for block definition ID 100", p.id()));
  }

  @Test
  public void setBlockPredicate_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .withBlock()
            .buildDefinition();
    Long programId = programDefinition.id();

    ProgramDefinition found =
        ps.setBlockVisibilityPredicate(
            programId,
            2L,
            Optional.of(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.CITY,
                            Operator.EQUAL_TO,
                            PredicateValue.of(""))),
                    PredicateAction.HIDE_BLOCK)));

    QuestionDefinition foundQuestion =
        found.blockDefinitions().get(0).programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(foundQuestion).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void setBlockPredicate_illegalPredicate_throwsException() {
    QuestionDefinition question = nameQuestion;
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    question.getId(), Scalar.FIRST_NAME, Operator.EQUAL_TO, PredicateValue.of(""))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock()
            .buildDefinition();

    // This predicate depends on a question that doesn't exist in a prior block.
    assertThatExceptionOfType(IllegalPredicateOrderingException.class)
        .isThrownBy(() -> ps.setBlockVisibilityPredicate(program.id(), 2L, Optional.of(predicate)))
        .withMessage("This action would invalidate a block condition");
  }

  @Test
  public void setBlockEligibilityDefinition_updatesBlock() throws Exception {
    QuestionModel question = testQuestionBank.addressApplicantAddress();
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestion(question)
            .withBlock()
            .build();

    var cityPredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.CITY, Operator.EQUAL_TO, PredicateValue.of("")));
    var statePredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.STATE, Operator.EQUAL_TO, PredicateValue.of("")));
    var zipPredicate =
        PredicateExpressionNode.create(
            LeafOperationExpressionNode.create(
                question.id, Scalar.ZIP, Operator.EQUAL_TO, PredicateValue.of("")));
    // Exercise all node types.
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                OrNode.create(
                    ImmutableList.of(
                        cityPredicate,
                        PredicateExpressionNode.create(
                            AndNode.create(ImmutableList.of(statePredicate, zipPredicate)))))),
            PredicateAction.HIDE_BLOCK);

    ps.setBlockEligibilityDefinition(
        program.id,
        2L,
        Optional.of(EligibilityDefinition.builder().setPredicate(predicate).build()));

    ProgramDefinition found = ps.getFullProgramDefinition(program.id);

    // Verify serialization and deserialization.
    assertThat(found.blockDefinitions().get(1).eligibilityDefinition()).isPresent();
    assertThat(found.blockDefinitions().get(1).eligibilityDefinition().get().predicate())
        .isEqualTo(predicate);
  }

  @Test
  public void setBlockEligibilityDefinition_throwsEligibilityNotValidForProgramTypeException()
      throws Exception {
    QuestionDefinition question = nameQuestion;
    EligibilityDefinition eligibility =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.FIRST_NAME,
                            Operator.EQUAL_TO,
                            PredicateValue.of(""))),
                    PredicateAction.HIDE_BLOCK))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withProgramType(ProgramType.PRE_SCREENER_FORM)
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();

    assertThatExceptionOfType(EligibilityNotValidForProgramTypeException.class)
        .isThrownBy(
            () -> ps.setBlockEligibilityDefinition(program.id(), 1L, Optional.of(eligibility)))
        .withMessage("Eligibility conditions cannot be set for ProgramType PRE_SCREENER_FORM");
  }

  @Test
  public void removeBlockPredicate() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock()
            .build();

    // First set the predicate and assert its presence.
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    addressQuestion.getId(),
                    Scalar.CITY,
                    Operator.EQUAL_TO,
                    PredicateValue.of(""))),
            PredicateAction.HIDE_BLOCK);
    ps.setBlockVisibilityPredicate(program.id, 2L, Optional.of(predicate));

    ProgramDefinition foundWithPredicate = ps.getFullProgramDefinition(program.id);
    assertThat(foundWithPredicate.blockDefinitions().get(1).visibilityPredicate())
        .hasValue(predicate);

    // Then remove that predicate and assert its absence.
    ps.removeBlockPredicate(program.id, 2L);

    ProgramDefinition foundWithoutPredicate = ps.getFullProgramDefinition(program.id);
    assertThat(foundWithoutPredicate.blockDefinitions().get(1).visibilityPredicate()).isEmpty();
  }

  @Test
  public void setProgramQuestionDefinitionOptionality() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .buildDefinition();
    Long programId = programDefinition.id();

    assertThat(
            programDefinition
                .getBlockDefinitionByIndex(0)
                .get()
                .programQuestionDefinitions()
                .get(0)
                .optional())
        .isFalse();

    programDefinition =
        ps.setProgramQuestionDefinitionOptionality(
            programId, 1L, nameQuestion.getId(), /* optional= */ true);
    assertThat(
            programDefinition
                .getBlockDefinitionByIndex(0)
                .get()
                .programQuestionDefinitions()
                .get(0)
                .optional())
        .isTrue();

    programDefinition =
        ps.setProgramQuestionDefinitionOptionality(
            programId, 1L, nameQuestion.getId(), /* optional= */ false);
    assertThat(
            programDefinition
                .getBlockDefinitionByIndex(0)
                .get()
                .programQuestionDefinitions()
                .get(0)
                .optional())
        .isFalse();

    // Checking that there's no problem
    assertThatThrownBy(
            () ->
                ps.setProgramQuestionDefinitionOptionality(
                    programId, 1L, nameQuestion.getId() + 1, false))
        .isInstanceOf(ProgramQuestionDefinitionNotFoundException.class);
  }

  @Test
  public void setProgramQuestionDefinitionAddressCorrectionEnabled() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock()
            .withVisibilityPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.builder()
                            .setQuestionId(addressQuestion.getId())
                            .setScalar(Scalar.SERVICE_AREAS)
                            .setOperator(Operator.IN_SERVICE_AREA)
                            .setComparedValue(PredicateValue.serviceArea("seattle"))
                            .build()),
                    PredicateAction.HIDE_BLOCK))
            .buildDefinition();

    assertThat(
            ps.setProgramQuestionDefinitionAddressCorrectionEnabled(
                    programDefinition.id(),
                    1L,
                    addressQuestion.getId(),
                    /* addressCorrectionEnabled= */ true)
                .getBlockDefinitionByIndex(0)
                .get()
                .programQuestionDefinitions()
                .get(0)
                .addressCorrectionEnabled())
        .isTrue();

    assertThatThrownBy(
            () ->
                ps.setProgramQuestionDefinitionAddressCorrectionEnabled(
                    programDefinition.id(),
                    1L,
                    addressQuestion.getId(),
                    /* addressCorrectionEnabled= */ false))
        .isInstanceOf(BadRequestException.class);
  }

  private void assertQuestionsOrder(ProgramDefinition program, QuestionDefinition... expectedOrder)
      throws Exception {
    var expectedQuestionNames = Arrays.stream(expectedOrder).map(QuestionDefinition::getName);
    var actualQuestionNames =
        program.getLastBlockDefinition().programQuestionDefinitions().stream()
            .map(q -> q.getQuestionDefinition().getName());
    assertThat(actualQuestionNames)
        .containsExactlyElementsOf(expectedQuestionNames.collect(Collectors.toList()));
  }

  @Test
  public void setProgramQuestionDefinitionPosition() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(nameQuestion)
            .withRequiredQuestionDefinition(addressQuestion)
            .withRequiredQuestionDefinition(colorQuestion)
            .buildDefinition();
    BlockDefinition block = programDefinition.getLastBlockDefinition();

    // move address to the beginning
    programDefinition =
        ps.setProgramQuestionDefinitionPosition(
            programDefinition.id(), block.id(), addressQuestion.getId(), 0);
    assertQuestionsOrder(programDefinition, addressQuestion, nameQuestion, colorQuestion);

    // move address to the end
    programDefinition =
        ps.setProgramQuestionDefinitionPosition(
            programDefinition.id(), block.id(), addressQuestion.getId(), 2);
    assertQuestionsOrder(programDefinition, nameQuestion, colorQuestion, addressQuestion);

    // move name to itself (shouldn't change position)
    programDefinition =
        ps.setProgramQuestionDefinitionPosition(
            programDefinition.id(), block.id(), nameQuestion.getId(), 0);
    assertQuestionsOrder(programDefinition, nameQuestion, colorQuestion, addressQuestion);
  }

  @Test
  public void setProgramQuestionDefinitionPosition_invalidPosition() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(nameQuestion)
            .withRequiredQuestionDefinition(addressQuestion)
            .withRequiredQuestionDefinition(colorQuestion)
            .buildDefinition();
    BlockDefinition block = programDefinition.getLastBlockDefinition();

    assertThatThrownBy(
            () ->
                ps.setProgramQuestionDefinitionPosition(
                    programDefinition.id(), block.id(), addressQuestion.getId(), -1))
        .isInstanceOf(InvalidQuestionPositionException.class);
    assertThatThrownBy(
            () ->
                ps.setProgramQuestionDefinitionPosition(
                    programDefinition.id(), block.id(), addressQuestion.getId(), 3))
        .isInstanceOf(InvalidQuestionPositionException.class);
  }

  @Test
  public void setBlockEligibilityMessage_throwsProgramNotFoundException() {
    Optional<LocalizedStrings> eligibilityMsg =
        Optional.of(LocalizedStrings.of(Locale.US, "custom eligibility message"));

    assertThatThrownBy(() -> ps.setBlockEligibilityMessage(1L, 2L, eligibilityMsg))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessage("Program not found for ID: 1");
  }

  @Test
  public void setBlockEligibilityMessage_throwsProgramBlockDefinitionNotFoundException() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram().withBlock("Screen 1").buildDefinition();
    Optional<LocalizedStrings> eligibilityMsg =
        Optional.of(LocalizedStrings.of(Locale.US, "custom eligibility message"));

    assertThatThrownBy(
            () -> ps.setBlockEligibilityMessage(programDefinition.id(), 100L, eligibilityMsg))
        .isInstanceOf(ProgramBlockDefinitionNotFoundException.class)
        .hasMessage(
            String.format(
                "Block not found in Program (ID %d) for block definition ID 100",
                programDefinition.id()));
  }

  @Test
  public void setBlockEligibilityMessage_addsEligibilityMessage() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram().withBlock("Screen 1").buildDefinition();
    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addBlockToProgram(
            /* programId= */ programDefinition.id(),
            /* isEnumerator= */ Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);
    Optional<LocalizedStrings> eligibilityMsg =
        Optional.of(LocalizedStrings.of(Locale.US, "custom eligibility message"));

    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isPresent();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition programAfterEligibilityMessageSet =
        ps.setBlockEligibilityMessage(
            updatedProgramDefinition.id(), addedBlock.id(), eligibilityMsg);
    BlockDefinition blockWithUpdatedEligibilityMessage =
        programAfterEligibilityMessageSet.getBlockDefinition(addedBlock.id());
    assertThat(blockWithUpdatedEligibilityMessage.localizedEligibilityMessage())
        .isEqualTo(eligibilityMsg);
  }

  @Test
  public void setBlockEligibilityMessage_updatesExistingEligibilityMessage() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram().withBlock("Screen 1").buildDefinition();
    ErrorAnd<ProgramBlockAdditionResult, CiviFormError> result =
        ps.addBlockToProgram(
            /* programId= */ programDefinition.id(),
            /* isEnumerator= */ Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);
    Optional<LocalizedStrings> firstEligibilityMsg =
        Optional.of(LocalizedStrings.of(Locale.US, "first custom eligibility message"));
    Optional<LocalizedStrings> secondEligibilityMsg =
        Optional.of(LocalizedStrings.of(Locale.US, "second custom eligibility message"));

    ProgramDefinition updatedProgramDefinition = result.getResult().program();
    assertThat(result.getResult().maybeAddedBlock()).isPresent();
    BlockDefinition addedBlock = result.getResult().maybeAddedBlock().get();

    ProgramDefinition programAfterEligibilityMessageSet =
        ps.setBlockEligibilityMessage(
            updatedProgramDefinition.id(), addedBlock.id(), firstEligibilityMsg);
    BlockDefinition blockWithSetEligibilityMessage =
        programAfterEligibilityMessageSet.getBlockDefinition(addedBlock.id());
    assertThat(blockWithSetEligibilityMessage.localizedEligibilityMessage())
        .isEqualTo(firstEligibilityMsg);

    ProgramDefinition programAfterEligibilityMessageUpdate =
        ps.setBlockEligibilityMessage(
            updatedProgramDefinition.id(), addedBlock.id(), secondEligibilityMsg);
    BlockDefinition blockWithUpdatedEligibilityMessage =
        programAfterEligibilityMessageUpdate.getBlockDefinition(addedBlock.id());
    assertThat(blockWithUpdatedEligibilityMessage.localizedEligibilityMessage())
        .isEqualTo(secondEligibilityMsg);
  }

  @Test
  public void deleteBlock_invalidProgram_throwsProgramNotfoundException() {
    assertThatThrownBy(() -> ps.deleteBlock(1L, 2L))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessage("Program not found for ID: 1");
  }

  @Test
  public void deleteBlock_lastBlock_throwsProgramNeedsABlockException() throws Exception {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();

    assertThatThrownBy(() -> ps.deleteBlock(program.id, 1L))
        .isInstanceOf(ProgramNeedsABlockException.class);
  }

  @Test
  public void deleteBlock_removesEligibilityPredicateQuestion_throwsException() {
    QuestionDefinition question = nameQuestion;
    EligibilityDefinition eligibility =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.FIRST_NAME,
                            Operator.EQUAL_TO,
                            PredicateValue.of(""))),
                    PredicateAction.HIDE_BLOCK))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock()
            .withEligibilityDefinition(eligibility)
            .buildDefinition();

    // This predicate depends on a question that doesn't exist in a prior block.
    assertThatExceptionOfType(IllegalPredicateOrderingException.class)
        .isThrownBy(() -> ps.deleteBlock(program.id(), 1L))
        .withMessage("This action would invalidate a block condition");
  }

  @Test
  public void deleteBlock_removesVisibilityPredicateQuestion_throwsException() {
    QuestionDefinition question = nameQuestion;
    PredicateDefinition predicate =
        PredicateDefinition.create(
            PredicateExpressionNode.create(
                LeafOperationExpressionNode.create(
                    question.getId(), Scalar.FIRST_NAME, Operator.EQUAL_TO, PredicateValue.of(""))),
            PredicateAction.HIDE_BLOCK);
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram()
            .withBlock()
            .withRequiredQuestionDefinition(addressQuestion)
            .withBlock()
            .withVisibilityPredicate(predicate)
            .buildDefinition();

    // This predicate depends on a question that doesn't exist in a prior block.
    assertThatExceptionOfType(IllegalPredicateOrderingException.class)
        .isThrownBy(() -> ps.deleteBlock(program.id(), 1L))
        .withMessage("This action would invalidate a block condition");
  }

  @Test
  public void deleteBlock_constructsQuestionDefinitions() throws Exception {
    QuestionDefinition question = nameQuestion;
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock("screen one")
            .withRequiredQuestionDefinition(question)
            .withBlock()
            .buildDefinition();
    Long programId = programDefinition.id();

    ProgramDefinition result = ps.deleteBlock(programId, 2L);

    assertThat(result.blockDefinitions()).hasSize(1);

    BlockDefinition blockResult = result.blockDefinitions().get(0);
    assertThat(blockResult.name()).isEqualTo("screen one");
    assertThat(blockResult.programQuestionDefinitions()).hasSize(1);

    QuestionDefinition questionResult =
        blockResult.programQuestionDefinitions().get(0).getQuestionDefinition();
    assertThat(questionResult).isInstanceOf(NameQuestionDefinition.class);
  }

  @Test
  public void newProgramFromExisting() throws Exception {
    ProgramModel program = ProgramBuilder.newActiveProgram().build();
    program.save();

    ProgramDefinition newDraft = ps.newDraftOf(program.id);
    assertThat(newDraft.adminName()).isEqualTo(program.getProgramDefinition().adminName());
    assertThat(newDraft.blockDefinitions())
        .isEqualTo(program.getProgramDefinition().blockDefinitions());
    assertThat(newDraft.localizedDescription())
        .isEqualTo(program.getProgramDefinition().localizedDescription());
    assertThat(newDraft.id()).isNotEqualTo(program.id);

    ProgramDefinition secondNewDraft = ps.newDraftOf(program.id);
    assertThat(secondNewDraft.id()).isEqualTo(newDraft.id());
  }

  @Test
  public void updateLocalizations_blockTranslationsProvided() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withLocalizedName(Locale.FRENCH, "existing French name")
            .withLocalizedDescription(Locale.FRENCH, "existing French description")
            .withLocalizedConfirmationMessage(Locale.FRENCH, "")
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.of(
                    Locale.US,
                    "English image description",
                    Locale.FRENCH,
                    "existing French image description"))
            .withBlock("first block", "a description")
            .withBlock("second block", "another description")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedSummaryImageDescription("new French image description")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("a french screen name")
                        .setLocalizedDescription("a french description")
                        .build(),
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(2L)
                        .setLocalizedName("a second french screen name")
                        .setLocalizedDescription("another french description")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    ProgramDefinition definition = result.getResult();
    BlockDefinition firstBlock = definition.getBlockDefinition(1L);
    assertThat(firstBlock.localizedName().get(Locale.FRENCH)).isEqualTo("a french screen name");
    assertThat(firstBlock.localizedDescription().get(Locale.FRENCH))
        .isEqualTo("a french description");
    BlockDefinition secondBlock = definition.getBlockDefinition(2L);
    assertThat(secondBlock.localizedName().get(Locale.FRENCH))
        .isEqualTo("a second french screen name");
    assertThat(secondBlock.localizedDescription().get(Locale.FRENCH))
        .isEqualTo("another french description");
  }

  @Test
  public void updateLocalizations_blockTranslationsForNonexistantBlock() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withLocalizedName(Locale.FRENCH, "existing French name")
            .withLocalizedDescription(Locale.FRENCH, "existing French description")
            .withLocalizedConfirmationMessage(Locale.FRENCH, "")
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.of(
                    Locale.US,
                    "English image description",
                    Locale.FRENCH,
                    "existing French image description"))
            .withBlock("first block", "a description")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedSummaryImageDescription("new French image description")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(3L)
                        .setLocalizedName("a second french screen name")
                        .setLocalizedDescription("another french description")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors()).containsExactly(CiviFormError.of("Found invalid block id 3"));
  }

  @Test
  public void updateLocalizations_blockTranslationsEmpty() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withLocalizedName(Locale.FRENCH, "existing French name")
            .withLocalizedDescription(Locale.FRENCH, "existing French description")
            .withLocalizedConfirmationMessage(Locale.FRENCH, "")
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.of(
                    Locale.US,
                    "English image description",
                    Locale.FRENCH,
                    "existing French image description"))
            .withBlock("first block", "a description")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedSummaryImageDescription("new French image description")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("")
                        .setLocalizedDescription("")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("Screen names cannot be blank"));

    //  TODO: Issue 8109, add test for screen description once enabled
  }

  @Test
  public void updateLocalizations_blankEligibilityMessageTranslation_returnsError()
      throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withBlock("first block", "a description")
            .withEligibilityMessage("You are not eligible")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("nom francais")
                        .setLocalizedDescription("description francaise")
                        .setLocalizedEligibilityMessage("")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("Screen eligibility messages cannot be blank"));
  }

  @Test
  public void updateLocalizations_eligibilityTranslationWithoutEnglishMessage_isIgnored()
      throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withBlock("first block", "a description")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("Screen 1")
                        .setLocalizedDescription("Screen 1 description")
                        .setLocalizedEligibilityMessage("message francais")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().getBlockDefinition(1L).localizedEligibilityMessage()).isEmpty();
  }

  @Test
  public void updateLocalizations_eligibilityTranslationWithBlankEnglishMessage_isCleared()
      throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withBlock("first block", "a description")
            .build();
    ps.setBlockEligibilityMessage(
        program.id,
        1L,
        Optional.of(LocalizedStrings.of(Locale.US, "", Locale.FRENCH, "message francais")));

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("Screen 1")
                        .setLocalizedDescription("Screen 1 description")
                        .setLocalizedEligibilityMessage("message francais")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    assertThat(result.getResult().getBlockDefinition(1L).localizedEligibilityMessage()).isEmpty();
  }

  @Test
  public void updateLocalizations_eligibilityMessageTranslationProvided() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withBlock("first block", "a description")
            .withEligibilityMessage("You are not eligible")
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(
                ImmutableList.of(
                    LocalizationUpdate.ScreenUpdate.builder()
                        .setBlockIdToUpdate(1L)
                        .setLocalizedName("nom francais")
                        .setLocalizedDescription("description francaise")
                        .setLocalizedEligibilityMessage("Vous n'etes pas eligible")
                        .build()))
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    assertThat(
            result
                .getResult()
                .getBlockDefinition(1L)
                .localizedEligibilityMessage()
                .get()
                .get(Locale.FRENCH))
        .isEqualTo("Vous n'etes pas eligible");
  }

  @Test
  public void updateLocalizations_returnsErrorMessages() throws Exception {
    ProgramModel program = ProgramBuilder.newDraftProgram().build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("")
            .setLocalizedDisplayDescription("")
            .setLocalizedShortDescription("")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("")
                        .setLocalizedDescription("")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(
            CiviFormError.of("Program display name cannot be blank"),
            CiviFormError.of("Program short display description cannot be blank"),
            CiviFormError.of("Application steps cannot be blank"));
  }

  @Test
  public void updateLocalizations_returnsErrorIfAnyApplicationStepsAreMissingTranslations()
      throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .withApplicationSteps(
                ImmutableList.of(
                    new ApplicationStep("step 1 title", "step 1 description"),
                    new ApplicationStep("step 2 title", "step 2 description")))
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("program name")
            .setLocalizedDisplayDescription("")
            .setLocalizedShortDescription("short description")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("translated title 1")
                        .setLocalizedDescription("translated description 2")
                        .build(),
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("")
                        .setLocalizedDescription("")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(CiviFormError.of("Application steps cannot be blank"));
  }

  @Test
  public void updateLocalizations_applicationStepValidationIsSkippedForPreScreenerProgram()
      throws Exception {
    ProgramModel program = ProgramBuilder.newActivePreScreenerForm("prescreener").build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("")
            .setLocalizedDisplayDescription("")
            .setLocalizedShortDescription("")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        // blank values for title and description would usually trigger a validation
                        // error
                        .setLocalizedTitle("")
                        .setLocalizedDescription("")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors())
        .containsExactly(
            CiviFormError.of("Program display name cannot be blank"),
            CiviFormError.of("Program short display description cannot be blank"));
  }

  @Test
  public void updateLocalizations_programNotFound_throws() {
    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("a name")
            .setLocalizedDisplayDescription("a description")
            .setLocalizedShortDescription("short desc")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    assertThatThrownBy(() -> ps.updateLocalization(1000L, Locale.FRENCH, updateData))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID: 1000");
  }

  @Test
  public void updateLocalizations_imageDescriptionProvidedWithNoImageConfigured_notUsed()
      throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description").build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("short desc")
            .setLocalizedConfirmationMessage("")
            .setLocalizedSummaryImageDescription("invalid French image description")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("title")
                        .setLocalizedDescription("description")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();

    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    ProgramDefinition definition = result.getResult();
    // Verify we didn't save the French image description because we don't have any image
    // description.
    assertThat(definition.localizedSummaryImageDescription().isPresent()).isFalse();
  }

  @Test
  public void updateLocalizations_addsNewLocale() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram()
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.withDefaultValue("default image description"))
            .withApplicationSteps(
                ImmutableList.of(
                    new ApplicationStep("step one title", "step one description"),
                    new ApplicationStep("step two title", "step two description")))
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("German Name")
            .setLocalizedDisplayDescription("German Description")
            .setLocalizedShortDescription("Short German Desc")
            .setLocalizedConfirmationMessage("")
            .setLocalizedSummaryImageDescription("German Image Description")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("Step one German title")
                        .setLocalizedDescription("Step one German description")
                        .build(),
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("Step two German title")
                        .setLocalizedDescription("Step two German description")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.GERMAN, updateData);

    assertThat(result.isError()).isFalse();
    ProgramDefinition definition = result.getResult();
    assertThat(definition.localizedName().get(Locale.GERMAN)).isEqualTo("German Name");
    assertThat(definition.localizedDescription().get(Locale.GERMAN))
        .isEqualTo("German Description");
    assertThat(definition.localizedShortDescription().get(Locale.GERMAN))
        .isEqualTo("Short German Desc");
    assertThat(definition.localizedSummaryImageDescription().isPresent()).isTrue();
    assertThat(definition.localizedSummaryImageDescription().get().get(Locale.GERMAN))
        .isEqualTo("German Image Description");
    assertThat(definition.applicationSteps().get(0).getTitle().get(Locale.GERMAN))
        .isEqualTo("Step one German title");
    assertThat(definition.applicationSteps().get(0).getDescription().get(Locale.GERMAN))
        .isEqualTo("Step one German description");
    assertThat(definition.applicationSteps().get(1).getTitle().get(Locale.GERMAN))
        .isEqualTo("Step two German title");
    assertThat(definition.applicationSteps().get(1).getDescription().get(Locale.GERMAN))
        .isEqualTo("Step two German description");
  }

  @Test
  public void updateLocalizations_updatesExistingLocale() throws Exception {
    ProgramModel program =
        ProgramBuilder.newDraftProgram("English name", "English description")
            .withLocalizedName(Locale.FRENCH, "existing French name")
            .withLocalizedDescription(Locale.FRENCH, "existing French description")
            .withLocalizedShortDescription(Locale.FRENCH, "existing short French desc")
            .withLocalizedConfirmationMessage(Locale.FRENCH, "")
            .withApplicationSteps(
                ImmutableList.of(
                    new ApplicationStep(
                        LocalizedStrings.of(
                            Locale.US,
                            "English step 1 title",
                            Locale.FRENCH,
                            "existing French step 1 title"),
                        LocalizedStrings.of(
                            Locale.US,
                            "English step 1 description",
                            Locale.FRENCH,
                            "existing French step 1 description")),
                    new ApplicationStep(
                        LocalizedStrings.of(
                            Locale.US,
                            "English step 2 title",
                            Locale.FRENCH,
                            "existing French step 2 title"),
                        LocalizedStrings.of(
                            Locale.US,
                            "English step 2 description",
                            Locale.FRENCH,
                            "existing French step 2 description"))))
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.of(
                    Locale.US,
                    "English image description",
                    Locale.FRENCH,
                    "existing French image description"))
            .build();

    LocalizationUpdate updateData =
        LocalizationUpdate.builder()
            .setLocalizedDisplayName("new French name")
            .setLocalizedDisplayDescription("new French description")
            .setLocalizedShortDescription("new short French desc")
            .setLocalizedSummaryImageDescription("new French image description")
            .setLocalizedConfirmationMessage("")
            .setStatuses(ImmutableList.of())
            .setApplicationSteps(
                ImmutableList.of(
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("new step one French title")
                        .setLocalizedDescription("new step one French description")
                        .build(),
                    LocalizationUpdate.ApplicationStepUpdate.builder()
                        .setLocalizedTitle("new step two French title")
                        .setLocalizedDescription("new step two French description")
                        .build()))
            .setScreens(ImmutableList.of())
            .build();
    ErrorAnd<ProgramDefinition, CiviFormError> result =
        ps.updateLocalization(program.id, Locale.FRENCH, updateData);

    assertThat(result.isError()).isFalse();
    ProgramDefinition definition = result.getResult();
    assertThat(definition.localizedName().get(Locale.FRENCH)).isEqualTo("new French name");
    assertThat(definition.localizedDescription().get(Locale.FRENCH))
        .isEqualTo("new French description");
    assertThat(definition.localizedShortDescription().get(Locale.FRENCH))
        .isEqualTo("new short French desc");
    assertThat(definition.localizedSummaryImageDescription().isPresent()).isTrue();
    assertThat(definition.localizedSummaryImageDescription().get().get(Locale.FRENCH))
        .isEqualTo("new French image description");
    assertThat(definition.applicationSteps().get(0).getTitle().get(Locale.FRENCH))
        .isEqualTo("new step one French title");
    assertThat(definition.applicationSteps().get(0).getDescription().get(Locale.FRENCH))
        .isEqualTo("new step one French description");
    assertThat(definition.applicationSteps().get(1).getTitle().get(Locale.FRENCH))
        .isEqualTo("new step two French title");
    assertThat(definition.applicationSteps().get(1).getDescription().get(Locale.FRENCH))
        .isEqualTo("new step two French description");
  }

  @Test
  public void getNotificationEmailAddresses() {
    String programName = "administered program";
    ProgramModel program = resourceCreator.insertActiveProgram(programName);
    program.save();

    // If there are no admins (uncommon), return empty.
    assertThat(ps.getNotificationEmailAddresses(programName)).isEmpty();

    String globalAdminEmail = "global@admin";
    AccountModel globalAdmin = new AccountModel();
    globalAdmin.setEmailAddress(globalAdminEmail);
    globalAdmin.setGlobalAdmin(true);
    globalAdmin.save();

    // If there are no program admins, return global admins.
    assertThat(ps.getNotificationEmailAddresses(programName)).containsExactly(globalAdminEmail);

    String programAdminEmail = "program@admin";
    AccountModel programAdmin = new AccountModel();
    programAdmin.setEmailAddress(programAdminEmail);
    programAdmin.addAdministeredProgram(program.getProgramDefinition());
    programAdmin.save();

    // Return program admins when there are.
    assertThat(ps.getNotificationEmailAddresses(programName)).containsExactly(programAdminEmail);
  }

  @Test
  public void getProgramDefinitionAsync_reordersBlocksOnRead() throws Exception {
    long programId = ProgramBuilder.newActiveProgram().build().id;
    ImmutableList<BlockDefinition> unorderedBlockDefinitions =
        ImmutableList.<BlockDefinition>builder()
            .add(
                BlockDefinition.builder()
                    .setId(1L)
                    .setName("enumerator")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("enumerator"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank
                                .enumeratorApplicantHouseholdMembers()
                                .getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .add(
                BlockDefinition.builder()
                    .setId(2L)
                    .setName("top level")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("top level"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank.emailApplicantEmail().getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .add(
                BlockDefinition.builder()
                    .setId(3L)
                    .setName("nested enumerator")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("nested enumerator"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .setEnumeratorId(Optional.of(1L))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank
                                .enumeratorNestedApplicantHouseholdMemberJobs()
                                .getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .add(
                BlockDefinition.builder()
                    .setId(4L)
                    .setName("repeated")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("repeated"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .setEnumeratorId(Optional.of(1L))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank
                                .nameRepeatedApplicantHouseholdMemberName()
                                .getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .add(
                BlockDefinition.builder()
                    .setId(5L)
                    .setName("nested repeated")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("nested repeated"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .setEnumeratorId(Optional.of(3L))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank
                                .numberNestedRepeatedApplicantHouseholdMemberDaysWorked()
                                .getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .add(
                BlockDefinition.builder()
                    .setId(6L)
                    .setName("top level 2")
                    .setDescription("description")
                    .setLocalizedName(LocalizedStrings.withDefaultValue("top level 2"))
                    .setLocalizedDescription(LocalizedStrings.withDefaultValue("description"))
                    .addQuestion(
                        ProgramQuestionDefinition.create(
                            testQuestionBank.nameApplicantName().getQuestionDefinition(),
                            Optional.of(programId)))
                    .build())
            .build();
    ObjectMapper mapper = instanceOf(ObjectMapper.class);

    // Directly update the table with DB.sqlUpdate and execute. We can't save it through
    // the ebean model because the preupdate method will correct block ordering, and we
    // want to test that legacy block order is corrected on read.
    String updateString =
        String.format(
            "UPDATE programs SET block_definitions='%s' WHERE id=%d;",
            mapper.writeValueAsString(unorderedBlockDefinitions), programId);
    DB.sqlUpdate(updateString).execute();

    ProgramDefinition found =
        ps.getFullProgramDefinitionAsync(programId).toCompletableFuture().get();

    assertThat(found.hasOrderedBlockDefinitions()).isTrue();
  }

  @Test
  public void setProgramQuestionDefinitionAddressCorrectionEnabled_alreadyEnabled_throws()
      throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newDraftProgram()
            .withBlock("screen one")
            .withQuestionDefinition(addressQuestion, /* optional= */ false)
            .withQuestionDefinition(secondaryAddressQuestion, /* optional= */ false)
            .buildDefinition();

    Long programId = programDefinition.id();
    Long blockDefinitionId = programDefinition.getLastBlockDefinition().id();
    ps.setProgramQuestionDefinitionAddressCorrectionEnabled(
        programId,
        blockDefinitionId,
        addressQuestion.getId(),
        /* addressCorrectionEnabled= */ true);
    assertThatExceptionOfType(ProgramQuestionDefinitionInvalidException.class)
        .isThrownBy(
            () ->
                ps.setProgramQuestionDefinitionAddressCorrectionEnabled(
                    programId,
                    blockDefinitionId,
                    secondaryAddressQuestion.getId(),
                    /* addressCorrectionEnabled= */ true));
  }

  @Test
  public void getPreScreenerForm_ignoresObsoletePrograms() {
    // No pre-screener form in the most recent version of any program, although some programs
    // were previously marked as pre-screener.
    ProgramBuilder.newObsoleteProgram("one").withProgramType(ProgramType.PRE_SCREENER_FORM).build();
    ProgramBuilder.newActiveProgram("two").withProgramType(ProgramType.PRE_SCREENER_FORM).build();
    ProgramBuilder.newDraftProgram("two").withProgramType(ProgramType.DEFAULT).build();

    assertThat(ps.getPreScreenerForm()).isNotPresent();
  }

  @Test
  public void getPreScreenerForm_activePreScreener() {
    ProgramBuilder.newObsoleteProgram("one").withProgramType(ProgramType.PRE_SCREENER_FORM).build();
    ProgramBuilder.newActiveProgram("two").withProgramType(ProgramType.PRE_SCREENER_FORM).build();

    assertThat(ps.getPreScreenerForm()).isPresent();
    assertThat(ps.getPreScreenerForm().get().adminName()).isEqualTo("two");
  }

  @Test
  public void getPreScreenerForm_draftPreScreener() {
    ProgramBuilder.newObsoleteProgram("one").withProgramType(ProgramType.PRE_SCREENER_FORM).build();
    ProgramBuilder.newActiveProgram("two").withProgramType(ProgramType.DEFAULT).build();
    ProgramBuilder.newDraftProgram("two").withProgramType(ProgramType.PRE_SCREENER_FORM).build();

    assertThat(ps.getPreScreenerForm()).isPresent();
    assertThat(ps.getPreScreenerForm().get().adminName()).isEqualTo("two");
  }

  @Test
  public void setSummaryImageDescription_missingProgram_throws() {
    assertThatThrownBy(() -> ps.setSummaryImageDescription(Long.MAX_VALUE, Locale.US, "test"))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID:");
  }

  @Test
  public void setSummaryImageDescription_defaultLocale_createsNewStrings()
      throws ProgramNotFoundException, TranslationNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();

    ProgramDefinition result =
        ps.setSummaryImageDescription(program.id(), DEFAULT_LOCALE, "fake description");

    assertThat(result.localizedSummaryImageDescription().isPresent()).isTrue();
    LocalizedStrings descriptions = result.localizedSummaryImageDescription().get();
    assertThat(descriptions.get(DEFAULT_LOCALE)).isEqualTo("fake description");
    assertThatThrownBy(() -> descriptions.get(Locale.ITALIAN))
        .isInstanceOf(TranslationNotFoundException.class);
  }

  @Test
  public void setSummaryImageDescription_additionalLocale_addsToExisting()
      throws ProgramNotFoundException, TranslationNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.setSummaryImageDescription(program.id(), Locale.US, "US description");

    ProgramDefinition result =
        ps.setSummaryImageDescription(program.id(), Locale.CANADA, "Canada description");

    assertThat(result.localizedSummaryImageDescription().isPresent()).isTrue();
    LocalizedStrings descriptions = result.localizedSummaryImageDescription().get();
    assertThat(descriptions.get(Locale.US)).isEqualTo("US description");
    assertThat(descriptions.get(Locale.CANADA)).isEqualTo("Canada description");
  }

  @Test
  public void setSummaryImageDescription_existingLocale_updates()
      throws ProgramNotFoundException, TranslationNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.setSummaryImageDescription(program.id(), Locale.US, "Old description");

    ProgramDefinition result =
        ps.setSummaryImageDescription(program.id(), Locale.US, "New description");

    assertThat(result.localizedSummaryImageDescription().isPresent()).isTrue();
    LocalizedStrings descriptions = result.localizedSummaryImageDescription().get();
    assertThat(descriptions.get(Locale.US)).isEqualTo("New description");
  }

  @Test
  public void setSummaryImageDescription_defaultLocaleAndBlank_removesAllTranslations()
      throws ProgramNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.setSummaryImageDescription(program.id(), Locale.US, "US description");
    ps.setSummaryImageDescription(program.id(), Locale.CANADA, "Canada description");
    ps.setSummaryImageDescription(program.id(), Locale.KOREAN, "Korean description");

    ProgramDefinition result = ps.setSummaryImageDescription(program.id(), DEFAULT_LOCALE, "");

    assertThat(result.localizedSummaryImageDescription().isPresent()).isFalse();
  }

  @Test
  public void setSummaryImageDescription_blank_hasImageFile_throwsNotRemovableException()
      throws ProgramNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.setSummaryImageDescription(program.id(), Locale.US, "US description");
    ps.setSummaryImageFileKey(program.id(), "fileKey.png");

    assertThatThrownBy(() -> ps.setSummaryImageDescription(program.id(), Locale.US, ""))
        .isInstanceOf(ImageDescriptionNotRemovableException.class)
        .hasMessageContaining("Description can't be removed because an image is present");
  }

  @Test
  public void setSummaryImageFileKey_missingProgram_throws() {
    assertThatThrownBy(() -> ps.setSummaryImageFileKey(Long.MAX_VALUE, "fileKey"))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID:");
  }

  @Test
  public void setSummaryImageFileKey_keySet() throws ProgramNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();

    ProgramDefinition result1 = ps.setSummaryImageFileKey(program.id(), "fileKey1.png");

    assertThat(result1.summaryImageFileKey().isPresent()).isTrue();
    assertThat(result1.summaryImageFileKey().get()).isEqualTo("fileKey1.png");

    ProgramDefinition result2 = ps.setSummaryImageFileKey(program.id(), "fileKey2.png");

    assertThat(result2.summaryImageFileKey().isPresent()).isTrue();
    assertThat(result2.summaryImageFileKey().get()).isEqualTo("fileKey2.png");
  }

  @Test
  public void deleteSummaryImageFileKey_missingProgram_throws() {
    assertThatThrownBy(() -> ps.deleteSummaryImageFileKey(Long.MAX_VALUE))
        .isInstanceOf(ProgramNotFoundException.class)
        .hasMessageContaining("Program not found for ID:");
  }

  @Test
  public void deleteSummaryImageFileKey_noFileKeyPresent_stillNoKey()
      throws ProgramNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();

    ProgramDefinition result = ps.deleteSummaryImageFileKey(program.id());

    assertThat(result.summaryImageFileKey()).isEmpty();
  }

  @Test
  public void deleteSummaryImageFileKey_hadFileKey_keyRemoved()
      throws ProgramNotFoundException, TranslationNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ProgramDefinition setResult = ps.setSummaryImageFileKey(program.id(), "fileKey1.png");
    assertThat(setResult.summaryImageFileKey()).isPresent();
    ps.setSummaryImageDescription(program.id(), Locale.US, "Alt text");

    ProgramDefinition deleteResult = ps.deleteSummaryImageFileKey(program.id());

    assertThat(deleteResult.summaryImageFileKey()).isEmpty();
    assertThat(deleteResult.localizedSummaryImageDescription()).isPresent();
    assertThat(deleteResult.localizedSummaryImageDescription().get().get(Locale.US))
        .isEqualTo("Alt text");
  }

  @Test
  public void deleteSummaryImageFileKey_andClearDescription_clearsFileKeyAndDescription()
      throws ProgramNotFoundException {
    ProgramDefinition program = ProgramBuilder.newDraftProgram().buildDefinition();
    ps.setSummaryImageFileKey(program.id(), "fileKey1.png");
    ps.setSummaryImageDescription(program.id(), Locale.US, "Alt text");

    ps.deleteSummaryImageFileKey(program.id());
    ProgramDefinition deleteResult = ps.setSummaryImageDescription(program.id(), Locale.US, "");

    assertThat(deleteResult.summaryImageFileKey()).isEmpty();
    assertThat(deleteResult.localizedSummaryImageDescription()).isEmpty();
  }

  @Test
  public void anyDisabledPrograms_checks_disabledProgramExist() {
    // When there are no programs, there are no disabled programs.
    assertThat(ps.anyDisabledPrograms()).isFalse();

    // Adding an active program doesn't change the result.
    ProgramBuilder.newActiveProgram("active-program").buildDefinition();
    assertThat(ps.anyDisabledPrograms()).isFalse();

    // Adding a draft program doesn't change the result.
    ProgramBuilder.newDraftProgram("draft-program").buildDefinition();
    assertThat(ps.anyDisabledPrograms()).isFalse();

    // Adding disabled programs changes the result.
    ProgramBuilder.newDisabledDraftProgram("program1").buildDefinition();
    assertThat(ps.anyDisabledPrograms()).isTrue();
    ProgramBuilder.newActiveProgram("program2", DisplayMode.DISABLED).buildDefinition();
    assertThat(ps.anyDisabledPrograms()).isTrue();

    // Adding an active program doesn't change the result.
    ProgramBuilder.newActiveProgram("another-active-program").buildDefinition();
    assertThat(ps.anyDisabledPrograms()).isTrue();
  }

  @Test
  public void createEmptyBlockDefinition_createsExpectedPrefix() {
    ErrorAnd<BlockDefinition, CiviFormError> result =
        ps.createEmptyBlockDefinition(
            1l,
            Optional.of(2L),
            Optional.of(true),
            /* isNested= */ false,
            /* enumeratorImprovementsEnabled= */ true);

    assertThat(result.getResult().namePrefix().get()).isEqualTo("[parent entity] - ");

    ErrorAnd<BlockDefinition, CiviFormError> nestedBlock =
        ps.createEmptyBlockDefinition(
            1l,
            Optional.of(2L),
            Optional.of(true),
            /* isNested= */ true,
            /* enumeratorImprovementsEnabled= */ true);

    assertThat(nestedBlock.getResult().namePrefix().get())
        .isEqualTo("[parent entity] - [child entity] - ");
  }
}
