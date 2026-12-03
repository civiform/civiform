package services.migration;

import static controllers.admin.AdminImportControllerTest.PROGRAM_JSON_WITH_ONE_QUESTION;
import static controllers.admin.AdminImportControllerTest.PROGRAM_JSON_WITH_PREDICATES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static support.TestQuestionBank.createDropdownQuestionDefinition;
import static support.TestQuestionBank.createQuestionDefinition;
import static support.TestQuestionBank.createQuestionDefinitionWithEnumId;
import static support.TestQuestionBank.createQuestionDefinitionWithEnumInitialId;
import static support.TestQuestionBank.createYesNoQuestionDefinition;

import auth.ProgramAcls;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import controllers.admin.ProgramMigrationWrapper;
import helpers.UniqueAdminNameGenerator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import models.CategoryModel;
import models.DisplayMode;
import models.ProgramModel;
import models.ProgramNotificationPreference;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import play.i18n.Lang;
import repository.ApplicationStatusesRepository;
import repository.ProgramRepository;
import repository.QuestionRepository;
import repository.ResetPostgres;
import repository.TransactionManager;
import repository.VersionRepository;
import services.CiviFormError;
import services.ErrorAnd;
import services.LocalizedStrings;
import services.program.ProgramDefinition;
import services.program.ProgramQuestionDefinition;
import services.program.ProgramType;
import services.question.QuestionOption;
import services.question.QuestionService;
import services.question.types.EnumeratorQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition.MultiOptionQuestionType;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.QuestionType;
import support.ProgramBuilder;

/**
 * Test class for ProgramMigrationService, covering various scenarios of program and question
 * migration, serialization, deserialization, and handling of duplicate questions.
 *
 * <p>This test suite verifies the behavior of program migration operations including: - Serializing
 * and deserializing program definitions - Handling duplicate question names - Preparing programs
 * for export and import - Saving imported programs with different configuration options
 */
public final class ProgramMigrationServiceTest extends ResetPostgres {
  private static final String CREATE_DUPLICATE = "CREATE_DUPLICATE";
  private static final String OVERWRITE_EXISTING = "OVERWRITE_EXISTING";
  private static final String QUESTION_1_NAME = "questionOne";
  private static final String QUESTION_2_NAME = "questionTwo";
  private static final String QUESTION_3_NAME = "questionThree";
  private static final String QUESTION_4_NAME = "questionFour";
  private static final String VALID_YES_NO_NAME = "validYesNoQuestion";
  private static final String INVALID_YES_NO_NAME = "invalidYesNoQuestion";
  private static final String DROPDOWN_QUESTION_NAME = "dropdownQuestion";

  private static final QuestionDefinition QUESTION_1 =
      createQuestionDefinition(QUESTION_1_NAME, 1L, QuestionType.TEXT);
  private static final QuestionDefinition QUESTION_2 =
      createQuestionDefinition(QUESTION_2_NAME, 2L, QuestionType.TEXT);
  private static final QuestionDefinition QUESTION_3 =
      createQuestionDefinition(QUESTION_3_NAME, 3L, QuestionType.ADDRESS);
  private static final QuestionDefinition ENUMERATOR =
      createQuestionDefinition("enumerator", 4L, QuestionType.ENUMERATOR);
  private static final QuestionDefinition REPEATED =
      createQuestionDefinitionWithEnumId("repeated", 5L, QuestionType.TEXT, 4L);
  private static final QuestionDefinition VALID_YES_NO_QUESTION =
      createYesNoQuestionDefinition(
          VALID_YES_NO_NAME, 6L, ImmutableList.of("yes", "no", "maybe", "not-sure"));
  private static final QuestionDefinition INVALID_YES_NO_QUESTION =
      createYesNoQuestionDefinition(
          INVALID_YES_NO_NAME, 7L, ImmutableList.of("yes", "no", "absolutely"));
  private static final QuestionDefinition MINIMAL_VALID_YES_NO_QUESTION =
      createYesNoQuestionDefinition("minimalValidYesNo", 8L, ImmutableList.of("yes", "no"));
  private static final QuestionDefinition DROPDOWN_QUESTION =
      createDropdownQuestionDefinition(
          DROPDOWN_QUESTION_NAME, 9L, ImmutableList.of("option1", "option2"));

  private static final ImmutableList<QuestionDefinition> QUESTIONS_1_2 =
      ImmutableList.of(QUESTION_1, QUESTION_2);
  private static final String PROGRAM_NAME_1 = "Program 1";
  private static final String PROGRAM_NAME_2 = "Program 2";
  private static final Long PROGRAM_ID_1 = 1000L;

  private final ProgramMigrationService service =
      new ProgramMigrationService(
          instanceOf(ApplicationStatusesRepository.class),
          instanceOf(ObjectMapper.class),
          instanceOf(ProgramRepository.class),
          instanceOf(QuestionRepository.class),
          instanceOf(QuestionService.class),
          instanceOf(VersionRepository.class),
          instanceOf(TransactionManager.class),
          instanceOf(UniqueAdminNameGenerator.class));
  ApplicationStatusesRepository applicationStatusesRepository;
  private QuestionRepository questionRepository;
  private TransactionManager transactionManager;
  private VersionRepository versionRepository;

  @Before
  public void setup() {
    applicationStatusesRepository = instanceOf(ApplicationStatusesRepository.class);
    questionRepository = instanceOf(QuestionRepository.class);
    transactionManager = instanceOf(TransactionManager.class);
    versionRepository = instanceOf(VersionRepository.class);
  }

  @Test
  public void serialize_mapperThrowsException_returnsError() throws JsonProcessingException {
    ObjectMapper badObjectMapper = spy(instanceOf(ObjectMapper.class));
    ObjectWriter badObjectWriter = spy(badObjectMapper.writerWithDefaultPrettyPrinter());
    when(badObjectMapper.writerWithDefaultPrettyPrinter()).thenReturn(badObjectWriter);
    when(badObjectWriter.writeValueAsString(any()))
        .thenThrow(new JsonProcessingException("Test exception!") {});

    ProgramMigrationService badMapperService =
        new ProgramMigrationService(
            instanceOf(ApplicationStatusesRepository.class),
            badObjectMapper,
            instanceOf(ProgramRepository.class),
            instanceOf(QuestionRepository.class),
            instanceOf(QuestionService.class),
            instanceOf(VersionRepository.class),
            instanceOf(TransactionManager.class),
            instanceOf(UniqueAdminNameGenerator.class));

    ErrorAnd<String, String> result =
        badMapperService.serialize(
            ProgramBuilder.newActiveProgram().build().getProgramDefinition(), ImmutableList.of());

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors()).hasSize(1);
    String error = result.getErrors().stream().findFirst().get();
    assertThat(error).contains("Program could not be serialized");
    assertThat(error).contains("Test exception!");
  }

  @Test
  public void serialize_normalMapper_returnsStringWithProgramDefAndQuestionDefs() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Active Program")
            .withProgramType(ProgramType.DEFAULT)
            .withBlock("Block A")
            .withBlock("Block B")
            .buildDefinition();

    QuestionDefinition addressQuestionDefinition =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    QuestionDefinition nameQuestionDefinition =
        testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition emailQuestionDefinition =
        testQuestionBank.emailApplicantEmail().getQuestionDefinition();

    ImmutableList<QuestionDefinition> questions =
        ImmutableList.of(
            addressQuestionDefinition, nameQuestionDefinition, emailQuestionDefinition);

    ErrorAnd<String, String> result = service.serialize(programDefinition, questions);

    assertThat(result.isError()).isFalse();
    String resultString = result.getResult();
    assertThat(resultString).contains("\"adminName\" : \"Active Program\"");
    assertThat(resultString).contains("\"programType\" : \"DEFAULT\"");
    assertThat(resultString).contains("\"localizedName\"");
    assertThat(resultString).contains("\"en_US\" : \"Active Program\"");
    assertThat(resultString).contains("\"blockDefinitions\" : [");
    assertThat(resultString).contains("\"Block A\"");
    assertThat(resultString).contains("\"Block B\"");
    assertThat(resultString).contains("What is your address?");
    assertThat(resultString).contains("what is your name?");
    assertThat(resultString).contains("What is your Email?");
    // the enumeratorId field should only show up if there is an enumerator question in the programs
    assertFalse(resultString.contains("enumeratorId"));
    // Initial question should only show up if there's a repeated question.
    assertFalse(resultString.contains("enumeratorInitialQuestionId"));
  }

  @Test
  public void deserialize_malformattedJson_returnsError() {
    ErrorAnd<ProgramMigrationWrapper, String> result =
        service.deserialize("{\"adminName\" : \"admin-name\"");

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors()).hasSize(1);
    String error = result.getErrors().stream().findFirst().get();
    assertThat(error).contains("JSON is incorrectly formatted");
  }

  @Test
  public void deserialize_notEnoughInfoToCreateProgramDef_returnsError() {
    ErrorAnd<ProgramMigrationWrapper, String> result =
        service.deserialize(
            "{ \"program\" : {\"id\" : 32, \"adminName\" : \"admin-name\","
                + " \"adminDescription\" : \"description\"}}");

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors()).hasSize(1);
    String error = result.getErrors().stream().findFirst().get();
    assertThat(error).contains("JSON is incorrectly formatted");
  }

  @Test
  public void deserialize_jsonHasAllInfo_returnsResult() {
    ErrorAnd<ProgramMigrationWrapper, String> result =
        service.deserialize(PROGRAM_JSON_WITH_ONE_QUESTION);

    assertThat(result.isError()).isFalse();
    ProgramMigrationWrapper wrapperResult = result.getResult();
    assertThat(wrapperResult.getProgram()).isNotNull();
    assertThat(wrapperResult.getDuplicateQuestionHandlingOptions()).isNotNull();
    assertThat(wrapperResult.getDuplicateQuestionHandlingOptions()).isEmpty();

    ProgramDefinition program = wrapperResult.getProgram();
    QuestionDefinition question = wrapperResult.getQuestions().get(0);

    assertThat(program.adminName()).isEqualTo("minimal-sample-program");
    assertThat(program.adminDescription()).isEqualTo("desc");
    assertThat(program.externalLink()).isEqualTo("https://github.com/civiform/civiform");
    assertThat(program.displayMode()).isEqualTo(DisplayMode.PUBLIC);
    assertThat(program.programType()).isEqualTo(ProgramType.DEFAULT);
    assertThat(question.getName()).isEqualTo("Name");
    assertThat(question.getDescription()).isEqualTo("The applicant's name");
    assertThat(question.getQuestionText().getDefault())
        .isEqualTo("Please enter your first and last name");
  }

  @Test
  public void deserialize_badDuplicateHandlingOptionIncluded_returnsError() {
    ErrorAnd<ProgramMigrationWrapper, String> result =
        service.deserialize(PROGRAM_JSON_WITH_ONE_QUESTION, ImmutableMap.of("NAME", "FOO"));

    assertThat(result.isError()).isTrue();
    assertThat(result.getErrors()).hasSize(1);
    assertThat(result.getErrors())
        .contains(
            "JSON is incorrectly formatted: No enum constant"
                + " controllers.admin.ProgramMigrationWrapper.DuplicateQuestionHandlingOption.FOO");
  }

  @Test
  public void deserialize_duplicateHandlingOptionsIncluded_parsesEverything() {
    ErrorAnd<ProgramMigrationWrapper, String> result =
        service.deserialize(
            PROGRAM_JSON_WITH_ONE_QUESTION,
            ImmutableMap.of("NAME", OVERWRITE_EXISTING, "Text", CREATE_DUPLICATE));

    assertThat(result.isError()).isFalse();
    ProgramMigrationWrapper wrapperResult = result.getResult();
    assertThat(wrapperResult.getProgram()).isNotNull();
    assertThat(wrapperResult.getDuplicateQuestionHandlingOptions()).isNotNull();

    ProgramDefinition program = wrapperResult.getProgram();
    QuestionDefinition question = wrapperResult.getQuestions().get(0);
    ImmutableMap<String, ProgramMigrationWrapper.DuplicateQuestionHandlingOption>
        duplicateQuestionHandlingOptions = wrapperResult.getDuplicateQuestionHandlingOptions();

    assertThat(program.adminName()).isEqualTo("minimal-sample-program");
    assertThat(program.adminDescription()).isEqualTo("desc");
    assertThat(program.externalLink()).isEqualTo("https://github.com/civiform/civiform");
    assertThat(program.displayMode()).isEqualTo(DisplayMode.PUBLIC);
    assertThat(program.programType()).isEqualTo(ProgramType.DEFAULT);
    assertThat(question.getName()).isEqualTo("Name");
    assertThat(question.getDescription()).isEqualTo("The applicant's name");
    assertThat(question.getQuestionText().getDefault())
        .isEqualTo("Please enter your first and last name");
    assertThat(duplicateQuestionHandlingOptions).hasSize(2);
    assertThat(duplicateQuestionHandlingOptions.get("NAME"))
        .isEqualTo(ProgramMigrationWrapper.DuplicateQuestionHandlingOption.OVERWRITE_EXISTING);
    assertThat(duplicateQuestionHandlingOptions.get("Text"))
        .isEqualTo(ProgramMigrationWrapper.DuplicateQuestionHandlingOption.CREATE_DUPLICATE);
  }

  @Test
  public void maybeOverwriteQuestionName_onlyOverwritesQuestionNamesIfAMatchIsFound() {
    ImmutableList<QuestionDefinition> questionsOne =
        service.deserialize(PROGRAM_JSON_WITH_PREDICATES).getResult().getQuestions();
    // Execute in a transaction so bulkCreateQuestions doesn't throw
    transactionManager.execute(
        () -> {
          questionRepository.bulkCreateQuestions(questionsOne);
        });

    // There are two questions in PROGRAM_JSON_WITH_PREDICATES: "id-test" and "text test"
    // We want to update the admin name of one of them so we can test that it is not changed by the
    // method
    String UPDATED_JSON = PROGRAM_JSON_WITH_PREDICATES.replace("text test", "new text test");

    ImmutableList<QuestionDefinition> questionsTwo =
        service.deserialize(UPDATED_JSON).getResult().getQuestions();
    ImmutableMap<String, QuestionDefinition> updatedQuestions =
        service.maybeOverwriteQuestionName(questionsTwo);

    // "id-test" should have been updated by the method
    assertThat(updatedQuestions.get("id-test").getName()).isEqualTo("id-test - copy");
    // "new text test" should have not have been changed
    assertThat(updatedQuestions.get("new text test").getName()).isEqualTo("new text test");
  }

  @Test
  public void prepForExport_clearsNotificationPreferences() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .setNotificationPreferences(
                ImmutableList.of(ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS))
            .build()
            .getProgramDefinition();

    ProgramDefinition output = service.prepForExport(program);

    assertThat(output.notificationPreferences()).isEmpty();
  }

  @Test
  public void prepForExport_clearsTiGroupAcls() {
    ImmutableList<Long> tiGroups = ImmutableList.of(1L, 2L, 3L);
    ProgramAcls programAcls = new ProgramAcls(new HashSet<>(tiGroups));
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram().withAcls(programAcls).build().getProgramDefinition();

    ProgramDefinition output = service.prepForExport(program);

    assertThat(output.acls().getTiProgramViewAcls()).isEmpty();
  }

  @Test
  public void prepForExport_clearsCategories() {
    ImmutableMap<Locale, String> translations =
        ImmutableMap.of(
            Lang.forCode("en-US").toLocale(), "Health", Lang.forCode("es-US").toLocale(), "Salud");
    CategoryModel category = new CategoryModel(translations);
    category.save();

    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withCategories(ImmutableList.of(category))
            .build()
            .getProgramDefinition();

    ProgramDefinition output = service.prepForExport(program);

    assertThat(output.categories()).isEmpty();
  }

  @Test
  public void prepForExport_clearsPreScreenerSetting() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram()
            .withProgramType(ProgramType.PRE_SCREENER_FORM)
            .build()
            .getProgramDefinition();

    ProgramDefinition output = service.prepForExport(program);

    assertThat(output.programType()).isEqualTo(ProgramType.DEFAULT);
  }

  /** Builds a two-option question whose options carry the given scores, in order. */
  private static QuestionDefinition createMultiOptionQuestionWithScores(
      String adminName,
      long id,
      MultiOptionQuestionType multiOptionType,
      Optional<Double> firstScore,
      Optional<Double> secondScore) {
    QuestionDefinitionConfig config =
        QuestionDefinitionConfig.builder()
            .setName(adminName)
            .setDescription(adminName)
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.empty())
            .setId(id)
            .build();
    ImmutableList<QuestionOption> options =
        ImmutableList.of(
            QuestionOption.create(
                /* id= */ 1L,
                /* displayOrder= */ 0L,
                /* adminName= */ "yes",
                /* optionText= */ LocalizedStrings.of(Locale.US, "first"),
                /* displayInAnswerOptions= */ Optional.of(true),
                /* score= */ firstScore),
            QuestionOption.create(
                /* id= */ 2L,
                /* displayOrder= */ 1L,
                /* adminName= */ "no",
                /* optionText= */ LocalizedStrings.of(Locale.US, "second"),
                /* displayInAnswerOptions= */ Optional.of(true),
                /* score= */ secondScore));
    return new MultiOptionQuestionDefinition(config, options, multiOptionType);
  }

  private static QuestionDefinition createFullyScoredMultiOptionQuestion(
      String adminName, long id, MultiOptionQuestionType multiOptionType) {
    return createMultiOptionQuestionWithScores(
        adminName, id, multiOptionType, Optional.of(10.5), Optional.of(0.0));
  }

  private static boolean mentionsScores(CiviFormError error) {
    return error.message().toLowerCase(Locale.ROOT).contains("score");
  }

  @Test
  public void serializeThenDeserialize_dropdownWithScores_roundTrips() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Scored Program").buildDefinition();
    // Partially scored on purpose: serialization must round-trip an absent score as well as a
    // present one. Validation of the all-or-none rule is covered separately.
    QuestionDefinition scoredDropdown =
        createMultiOptionQuestionWithScores(
            "scored dropdown",
            15L,
            MultiOptionQuestionType.DROPDOWN,
            Optional.of(10.5),
            Optional.empty());

    ErrorAnd<String, String> serializeResult =
        service.serialize(programDefinition, ImmutableList.of(scoredDropdown));
    assertThat(serializeResult.isError()).isFalse();

    ErrorAnd<ProgramMigrationWrapper, String> deserializeResult =
        service.deserialize(serializeResult.getResult());

    assertThat(deserializeResult.isError()).isFalse();
    MultiOptionQuestionDefinition question =
        (MultiOptionQuestionDefinition) deserializeResult.getResult().getQuestions().get(0);
    // The unscored option reads back as empty.
    assertThat(question.getOptions().stream().map(QuestionOption::score))
        .containsExactly(Optional.of(10.5), Optional.empty());
  }

  @Test
  public void deserializeThenValidate_doubleOverflowingScore_returnsFiniteError() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("Scored Program").buildDefinition();
    QuestionDefinition scoredDropdown =
        createMultiOptionQuestionWithScores(
            "scored dropdown",
            15L,
            MultiOptionQuestionType.DROPDOWN,
            Optional.of(10.5),
            Optional.of(2.0));
    String programJson =
        service.serialize(programDefinition, ImmutableList.of(scoredDropdown)).getResult();
    // 1e999 is a valid JSON number, so Jackson binds it to infinity rather than rejecting it.
    // Deserialization succeeds and the finite check happens in question validation.
    String overflowingJson = programJson.replace("\"score\" : 10.5", "\"score\" : 1e999");
    assertThat(overflowingJson).isNotEqualTo(programJson);

    ErrorAnd<ProgramMigrationWrapper, String> deserializeResult =
        service.deserialize(overflowingJson);
    assertThat(deserializeResult.isError()).isFalse();

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            deserializeResult.getResult().getProgram(),
            deserializeResult.getResult().getQuestions(),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);
    assertThat(errors.stream().map(CiviFormError::message))
        .contains(
            "Option score on option 'yes' of question 'scored dropdown' must be a finite number.");
  }

  @Test
  public void validateQuestions_scoreOnYesNoQuestion_returnsError() {
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinition scoredYesNo =
        createFullyScoredMultiOptionQuestion("scored yes no", 16L, MultiOptionQuestionType.YES_NO);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(scoredYesNo),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors)
        .anyMatch(
            error ->
                error.message().contains("cannot have a score on option")
                    && error.message().contains("scored yes no"));
  }

  @Test
  public void validateQuestions_nonFiniteScore_returnsError() {
    // Jackson binds overflowing JSON numbers to infinity, so this check is the only guard.
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinitionConfig config =
        QuestionDefinitionConfig.builder()
            .setName("infinite score")
            .setDescription("infinite score")
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.empty())
            .setId(18L)
            .build();
    QuestionDefinition infiniteScoreDropdown =
        new MultiOptionQuestionDefinition(
            config,
            ImmutableList.of(
                QuestionOption.create(
                    /* id= */ 1L,
                    /* displayOrder= */ 0L,
                    /* adminName= */ "opt1",
                    /* optionText= */ LocalizedStrings.of(Locale.US, "first"),
                    /* displayInAnswerOptions= */ Optional.of(true),
                    /* score= */ Optional.of(Double.POSITIVE_INFINITY))),
            MultiOptionQuestionType.DROPDOWN);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(infiniteScoreDropdown),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).anyMatch(error -> error.message().contains("must be a finite number"));
  }

  @Test
  public void validateQuestions_scoreBeyondLimit_returnsError() {
    // A finite but enormous score would overflow totals, so it is rejected.
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinitionConfig config =
        QuestionDefinitionConfig.builder()
            .setName("huge score")
            .setDescription("huge score")
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.empty())
            .setId(19L)
            .build();
    QuestionDefinition hugeScoreDropdown =
        new MultiOptionQuestionDefinition(
            config,
            ImmutableList.of(
                QuestionOption.create(
                    /* id= */ 1L,
                    /* displayOrder= */ 0L,
                    /* adminName= */ "opt1",
                    /* optionText= */ LocalizedStrings.of(Locale.US, "first"),
                    /* displayInAnswerOptions= */ Optional.of(true),
                    /* score= */ Optional.of(1e308))),
            MultiOptionQuestionType.DROPDOWN);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(hugeScoreDropdown),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors)
        .anyMatch(
            error ->
                error
                    .message()
                    .contains(
                        "Option score on option 'opt1' of question 'huge score' must be between"
                            + " -999999999999999 and 999999999999999."));
  }

  @Test
  public void validateQuestions_fullyScoredDropdownQuestion_noScoreError() {
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinition scoredDropdown =
        createFullyScoredMultiOptionQuestion(
            "scored dropdown", 17L, MultiOptionQuestionType.DROPDOWN);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(scoredDropdown),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).noneMatch(ProgramMigrationServiceTest::mentionsScores);
  }

  @Test
  public void validateQuestions_partiallyScoredQuestion_returnsError() {
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinition partiallyScored =
        createMultiOptionQuestionWithScores(
            "partially scored",
            19L,
            MultiOptionQuestionType.RADIO_BUTTON,
            Optional.of(3.0),
            Optional.empty());

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(partiallyScored),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors.stream().map(CiviFormError::message))
        .contains(
            "Question 'partially scored' must have a score on every option or on none. Options"
                + " missing a score: 'no'.");
  }

  @Test
  public void validateQuestions_unscoredQuestion_noScoreError() {
    ProgramDefinition program = ProgramBuilder.newActiveProgram().buildDefinition();
    QuestionDefinition unscored =
        createMultiOptionQuestionWithScores(
            "unscored", 20L, MultiOptionQuestionType.CHECKBOX, Optional.empty(), Optional.empty());

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(unscored),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).noneMatch(ProgramMigrationServiceTest::mentionsScores);
  }

  @Test
  public void validateQuestions_scoredQuestionInProgramNotUsingScoring_noScoreError() {
    // Scores are allowed whether or not the program uses scoring.
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram().buildDefinition().toBuilder()
            .setUsesScoring(false)
            .build();
    QuestionDefinition scoredDropdown =
        createFullyScoredMultiOptionQuestion(
            "scored dropdown", 21L, MultiOptionQuestionType.DROPDOWN);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(scoredDropdown),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).noneMatch(ProgramMigrationServiceTest::mentionsScores);
  }

  @Test
  public void validateQuestions_scoredQuestionInProgramUsingScoring_noScoreError() {
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram().buildDefinition().toBuilder()
            .setUsesScoring(true)
            .build();
    QuestionDefinition scoredDropdown =
        createFullyScoredMultiOptionQuestion(
            "scored dropdown", 22L, MultiOptionQuestionType.DROPDOWN);

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            program,
            ImmutableList.of(scoredDropdown),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).noneMatch(ProgramMigrationServiceTest::mentionsScores);
  }

  @Test
  public void prepForImport_setNotificationPreferencesToDefaults() {
    ProgramDefinition program = ProgramBuilder.newActiveProgram().build().getProgramDefinition();

    ProgramDefinition output = service.prepForImport(program);

    assertThat(output.notificationPreferences())
        .containsExactlyInAnyOrderElementsOf(ProgramNotificationPreference.getDefaults());
  }

  @Test
  public void saveImportedProgram_withNullQuestionDefinitions_savesProgram() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram(PROGRAM_NAME_1)
            .withProgramType(ProgramType.DEFAULT)
            .withBlock("Block A")
            .buildDefinition();

    ErrorAnd<ProgramModel, String> savedProgram =
        service.saveImportedProgram(
            programDefinition, /* questionDefinitions= */ null, ImmutableMap.of());

    assertThat(savedProgram.hasResult()).isTrue();
    assertThat(savedProgram.getResult().getProgramDefinition().adminName())
        .isEqualTo(PROGRAM_NAME_1);
    assertThat(savedProgram.getResult().getProgramDefinition().blockDefinitions()).hasSize(1);
    assertThat(savedProgram.getResult().getProgramDefinition().blockDefinitions().get(0).name())
        .isEqualTo("Block A");
  }

  @Test
  public void saveImportedProgram_duplicateHandlingEnabled_renamesSpecifiedQuestions()
      throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(QUESTION_2)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> savedProgram =
        service.saveImportedProgram(
            programDefinition,
            QUESTIONS_1_2,
            ImmutableMap.of(
                QUESTION_1_NAME,
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.CREATE_DUPLICATE));

    ImmutableList<ProgramQuestionDefinition> savedQs =
        savedProgram
            .getResult()
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .get()
            .programQuestionDefinitions();
    QuestionModel savedQuestion1 =
        questionRepository.lookupQuestion(savedQs.get(0).id()).toCompletableFuture().join().get();
    savedQuestion1.loadQuestionDefinition();
    assertThat(savedQuestion1.getQuestionDefinition().getName())
        .isEqualTo(QUESTION_1_NAME + " - copy");
    QuestionModel savedQuestion2 =
        questionRepository.lookupQuestion(savedQs.get(1).id()).toCompletableFuture().join().get();
    savedQuestion2.loadQuestionDefinition();
    assertThat(savedQuestion2.getQuestionDefinition().getName()).isEqualTo(QUESTION_2_NAME);
  }

  @Test
  public void saveImportedProgram_duplicateHandlingEnabled_newAndDuplicateNamesCollide()
      throws Exception {
    // Q3 has the same name as Q1 would have after adding a deduping suffix
    QuestionDefinition question3 =
        createQuestionDefinition(QUESTION_1_NAME + " - copy", 3L, QuestionType.ADDRESS);
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(question3)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> savedProgram =
        service.saveImportedProgram(
            programDefinition,
            ImmutableList.of(QUESTION_1, question3),
            ImmutableMap.of(
                QUESTION_1_NAME,
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.CREATE_DUPLICATE));

    ImmutableList<ProgramQuestionDefinition> savedQs =
        savedProgram
            .getResult()
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .get()
            .programQuestionDefinitions();
    QuestionModel savedQuestion1 =
        questionRepository.lookupQuestion(savedQs.get(0).id()).toCompletableFuture().join().get();
    savedQuestion1.loadQuestionDefinition();
    // Q1 was renamed with `- copy two` since Q3 had already "reserved" `- copy`
    assertThat(savedQuestion1.getQuestionDefinition().getName())
        .isEqualTo(QUESTION_1_NAME + " - copy two");
    assertThat(savedQuestion1.getQuestionDefinition().getQuestionType())
        .isEqualTo(QuestionType.TEXT);
    QuestionModel savedQuestion2 =
        questionRepository.lookupQuestion(savedQs.get(1).id()).toCompletableFuture().join().get();
    savedQuestion2.loadQuestionDefinition();
    assertThat(savedQuestion2.getQuestionDefinition().getName())
        .isEqualTo(QUESTION_1_NAME + " - copy");
    assertThat(savedQuestion2.getQuestionDefinition().getQuestionType())
        .isEqualTo(QuestionType.ADDRESS);
  }

  @Test
  public void
      saveImportedProgram_duplicateHandlingEnabled_overwritesWithExistingDrafts_returnsError()
          throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(QUESTION_2)
            .buildDefinition();
    // Create an existing draft program
    ProgramBuilder.newDraftProgram(PROGRAM_NAME_2).withProgramType(ProgramType.DEFAULT).build();

    ErrorAnd<ProgramModel, String> savedProgram =
        service.saveImportedProgram(
            programDefinition,
            QUESTIONS_1_2,
            ImmutableMap.of(
                QUESTION_1_NAME,
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.OVERWRITE_EXISTING));

    // Verify error
    assertThat(savedProgram.hasResult()).isFalse();
    assertThat(savedProgram.getErrors())
        .containsExactly(
            "Overwriting question definitions is only supported when there are no existing drafts."
                + " Please publish all drafts and try again.");
  }

  @Test
  public void saveImportedProgram_duplicateHandlingEnabled_overwritesAndReusesSpecifiedQuestions()
      throws Exception {
    QuestionModel question1 = new QuestionModel(QUESTION_1);
    question1.addVersion(versionRepository.getActiveVersion()).save();
    QuestionModel question2 = new QuestionModel(QUESTION_2);
    question2.addVersion(versionRepository.getActiveVersion()).save();
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(QUESTION_2)
            .withRequiredQuestionDefinition(QUESTION_3)
            .buildDefinition();

    // Verify the "current" definitions of Questions 1 & 2
    ImmutableMap<String, QuestionDefinition> currentQuestions =
        questionRepository.getExistingQuestions(
            ImmutableSet.of(QUESTION_1_NAME, QUESTION_2_NAME, QUESTION_3_NAME));
    assertThat(currentQuestions).hasSize(2);
    assertThat(currentQuestions.get(QUESTION_1_NAME).getQuestionText())
        .isEqualTo(QUESTION_1.getQuestionText());
    assertThat(currentQuestions.get(QUESTION_2_NAME).getQuestionText())
        .isEqualTo(QUESTION_2.getQuestionText());
    assertThat(versionRepository.getDraftVersion()).isEmpty();

    service.saveImportedProgram(
        programDefinition,
        ImmutableList.of(
            new QuestionDefinitionBuilder()
                .setName(QUESTION_1_NAME)
                .setId(QUESTION_1.getId())
                .setQuestionType(QuestionType.TEXT)
                .setQuestionText(LocalizedStrings.withDefaultValue("Question one new text"))
                .setDescription(QUESTION_1_NAME)
                .build(),
            new QuestionDefinitionBuilder()
                .setName(QUESTION_2_NAME)
                .setId(QUESTION_2.getId())
                .setQuestionType(QuestionType.TEXT)
                .setQuestionText(LocalizedStrings.withDefaultValue("Question two new text"))
                .setDescription(QUESTION_2_NAME)
                .build(),
            QUESTION_3),
        ImmutableMap.of(
            QUESTION_1_NAME,
            ProgramMigrationWrapper.DuplicateQuestionHandlingOption.OVERWRITE_EXISTING,
            QUESTION_2_NAME,
            ProgramMigrationWrapper.DuplicateQuestionHandlingOption.USE_EXISTING));

    currentQuestions =
        questionRepository.getExistingQuestions(
            ImmutableSet.of(QUESTION_1_NAME, QUESTION_2_NAME, QUESTION_3_NAME));
    assertThat(currentQuestions).hasSize(3);
    assertThat(currentQuestions.get(QUESTION_1_NAME).getQuestionText().getDefault())
        .isEqualTo("Question one new text");
    assertThat(currentQuestions.get(QUESTION_2_NAME).getQuestionText())
        .isEqualTo(QUESTION_2.getQuestionText());
    assertThat(currentQuestions.get(QUESTION_3_NAME).getQuestionText())
        .isEqualTo(QUESTION_3.getQuestionText());
  }

  @Test
  public void saveImportedProgram_duplicateHandlingEnabled_executesWithinTransaction()
      throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_1)
            .buildDefinition();
    ProgramDefinition conflictingProgramDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(QUESTION_2)
            .buildDefinition();

    service.saveImportedProgram(programDefinition, ImmutableList.of(QUESTION_1), ImmutableMap.of());

    ImmutableMap<String, QuestionDefinition> currentQuestions =
        questionRepository.getExistingQuestions(ImmutableSet.of(QUESTION_1_NAME, QUESTION_2_NAME));
    assertThat(currentQuestions).hasSize(1);

    Exception e =
        assertThrows(
            RuntimeException.class,
            () ->
                service.saveImportedProgram(
                    conflictingProgramDefinition, ImmutableList.of(QUESTION_2), ImmutableMap.of()));

    assertThat(e).hasMessageContaining("Program program1 already has a draft!");
    // Confirm that the questions (which are written before attempting to save the program) were
    // rolled back since the transaction failed.
    currentQuestions =
        questionRepository.getExistingQuestions(ImmutableSet.of(QUESTION_1_NAME, QUESTION_2_NAME));
    assertThat(currentQuestions).hasSize(1);
  }

  @Test
  public void saveImportedProgram_createsStatusDefinitions() throws Exception {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram(PROGRAM_NAME_1)
            .withProgramType(ProgramType.DEFAULT)
            .buildDefinition();
    QuestionDefinition question = createQuestionDefinition(QUESTION_1_NAME, 1L, QuestionType.TEXT);
    ImmutableList<QuestionDefinition> questionDefinitions = ImmutableList.of(question);

    service.saveImportedProgram(programDefinition, questionDefinitions, ImmutableMap.of());

    assertThat(applicationStatusesRepository.lookupActiveStatusDefinitions(PROGRAM_NAME_1))
        .isNotNull();
  }

  @Test
  public void updateEnumeratorIdsAndSaveQuestions_noEnumeratorIds_savesProgramAndQuestions()
      throws Exception {
    // Create question definitions without enumerator IDs
    ImmutableList<QuestionDefinition> questionsToWrite = ImmutableList.of(QUESTION_1, QUESTION_2);

    // Execute in a transaction so bulkCreateQuestions doesn't throw
    ImmutableMap<String, QuestionDefinition> result =
        transactionManager.execute(
            () ->
                service.updateEnumeratorIdsAndSaveQuestions(
                    questionsToWrite,
                    ImmutableList.of(),
                    ImmutableMap.of(1L, QUESTION_1, 2L, QUESTION_2)));

    assertThat(result).hasSize(2);
    assertThat(result).containsKeys(QUESTION_1_NAME, QUESTION_2_NAME);
    assertThat(result.get(QUESTION_1_NAME).getName()).isEqualTo(QUESTION_1.getName());
    assertThat(result.get(QUESTION_2_NAME).getName()).isEqualTo(QUESTION_2.getName());
    assertThat(result.get(QUESTION_1_NAME).getEnumeratorId()).isEmpty();
    assertThat(result.get(QUESTION_2_NAME).getEnumeratorId()).isEmpty();
  }

  @Test
  public void
      updateEnumeratorIdsAndSaveQuestions_withEnumeratorIds_updatesProgramQuestionsBeforeSaving()
          throws Exception {
    // Create child questions with enumerator IDs
    String enumeratorQuestionName = "enumerator";
    // We can't control the DBs IDs so just try to start with something huge.
    Long hugeIdStartingPoint = 1000000000L;
    Long childQuestionId = hugeIdStartingPoint + 2L;
    QuestionDefinition enumeratorQuestion =
        createQuestionDefinitionWithEnumInitialId(
            enumeratorQuestionName,
            hugeIdStartingPoint + 1L,
            QuestionType.ENUMERATOR,
            childQuestionId);
    QuestionDefinition childQuestion1 =
        createQuestionDefinitionWithEnumId(
            QUESTION_2_NAME, childQuestionId, QuestionType.TEXT, enumeratorQuestion.getId());
    QuestionDefinition childQuestion2 =
        createQuestionDefinitionWithEnumId(
            QUESTION_3_NAME,
            hugeIdStartingPoint + 3L,
            QuestionType.TEXT,
            enumeratorQuestion.getId());
    QuestionDefinition childQuestion3 =
        createQuestionDefinitionWithEnumId(
            QUESTION_4_NAME,
            hugeIdStartingPoint + 4L,
            QuestionType.TEXT,
            enumeratorQuestion.getId());
    QuestionModel childQuestion3model = new QuestionModel(childQuestion3);
    childQuestion3model.addVersion(versionRepository.getActiveVersion()).save();

    ImmutableList<QuestionDefinition> questionsToWrite =
        ImmutableList.of(enumeratorQuestion, childQuestion1, childQuestion2);

    // Execute in a transaction so bulkCreateQuestions doesn't throw
    ImmutableMap<String, QuestionDefinition> result =
        transactionManager.execute(
            () -> {
              return service.updateEnumeratorIdsAndSaveQuestions(
                  questionsToWrite,
                  /* questionsToReuseFromBank= */ ImmutableList.of(childQuestion3),
                  /* questionsOnJsonById= */ ImmutableMap.of(
                      enumeratorQuestion.getId(),
                      enumeratorQuestion,
                      childQuestion1.getId(),
                      childQuestion1,
                      childQuestion2.getId(),
                      childQuestion2,
                      childQuestion3.getId(),
                      childQuestion3));
            });

    assertThat(result).hasSize(4);
    assertThat(result)
        .containsKeys(enumeratorQuestionName, QUESTION_2_NAME, QUESTION_3_NAME, QUESTION_4_NAME);
    EnumeratorQuestionDefinition gotEnumeratorQuestion =
        (EnumeratorQuestionDefinition) result.get(enumeratorQuestionName);
    QuestionDefinition gotChildQuestion1 = result.get(QUESTION_2_NAME);
    QuestionDefinition gotChildQuestion2 = result.get(QUESTION_3_NAME);
    QuestionDefinition gotChildQuestion3 = result.get(QUESTION_4_NAME);
    assertThat(gotEnumeratorQuestion).isNotNull();
    assertThat(gotChildQuestion1).isNotNull();
    assertThat(gotChildQuestion2).isNotNull();
    assertThat(gotChildQuestion3).isNotNull();
    // Verify the IDs were updated.
    assertThat(gotEnumeratorQuestion.getId()).isNotEqualTo(enumeratorQuestion.getId());
    assertThat(gotChildQuestion1.getId()).isNotEqualTo(childQuestion1.getId());
    assertThat(gotChildQuestion2.getId()).isNotEqualTo(childQuestion2.getId());
    // Question 3 should be the same ID as it was reused.
    assertThat(gotChildQuestion3.getId()).isEqualTo(childQuestion3.getId());

    assertThat(gotEnumeratorQuestion.getName()).isEqualTo(enumeratorQuestion.getName());
    assertThat(gotChildQuestion1.getName()).isEqualTo(childQuestion1.getName());
    assertThat(gotChildQuestion2.getName()).isEqualTo(childQuestion2.getName());
    assertThat(gotEnumeratorQuestion.getEnumeratorId()).isEmpty();
    assertThat(gotEnumeratorQuestion.getEnumeratorInitialQuestionId())
        .hasValue(gotChildQuestion1.getId());
    assertThat(gotChildQuestion1.getEnumeratorId()).hasValue(gotEnumeratorQuestion.getId());
    assertThat(gotChildQuestion2.getEnumeratorId()).hasValue(gotEnumeratorQuestion.getId());
    assertThat(gotChildQuestion3.getEnumeratorId())
        .hasValueSatisfying(
            id -> {
              // Since we are reusing the child question, the enumerator ID should not be the newly
              // saved parent question's ID.
              // Note: this is disallowed further upstream, in the
              // validateEnumeratorAndRepeatedQuestions method
              assertThat(id).isNotEqualTo(gotEnumeratorQuestion.getId());
            });
  }

  @Test
  public void addProgramsToDraft_withDuplicateHandling_addsOnlyRelevantProgramsToDraft() {
    // Create question & program definitions, and automatically save them to the DB
    QuestionModel question1 = resourceCreator.insertQuestion(QUESTION_1_NAME);
    question1.addVersion(versionRepository.getActiveVersion()).save();
    ProgramBuilder.newActiveProgram(PROGRAM_NAME_1)
        .withProgramType(ProgramType.DEFAULT)
        .withBlock("Block 1")
        .withRequiredQuestion(question1)
        .buildDefinition();
    ProgramBuilder.newDraftProgram(PROGRAM_NAME_2)
        .withProgramType(ProgramType.DEFAULT)
        .withBlock("Block 1")
        .withRequiredQuestion(question1)
        .buildDefinition();
    ProgramBuilder.newActiveProgram("Program 3")
        .withProgramType(ProgramType.DEFAULT)
        .buildDefinition();

    // Verify that there is only one draft program, and no draft questions
    assertThat(versionRepository.getDraftVersion()).isNotEmpty();
    assertThat(versionRepository.isDraft(question1)).isFalse();
    assertThat(
            versionRepository.getProgramNamesForVersion(versionRepository.getDraftVersion().get()))
        .containsExactly(PROGRAM_NAME_2);

    service.addProgramsToDraft(/* overwrittenAdminNames= */ ImmutableList.of(QUESTION_1_NAME));

    // Verify that the draft version contains both programs that reference the question
    assertThat(versionRepository.getDraftVersion()).isPresent();
    assertThat(
            versionRepository.getProgramNamesForVersion(versionRepository.getDraftVersion().get()))
        .containsExactlyInAnyOrder(PROGRAM_NAME_1, PROGRAM_NAME_2);
  }

  @Test
  public void validateQuestionKeyUniqueness_noConflicts_doesNotThrow() {
    service.validateQuestionKeyUniqueness(QUESTIONS_1_2);
  }

  @Test
  public void validateQuestionKeyUniqueness_importTwoConflictingKeys_throws() {
    QuestionDefinition conflictingQuestion =
        createQuestionDefinition(QUESTION_1_NAME + "01_023", 2L, QuestionType.TEXT);
    ImmutableList<QuestionDefinition> questions = ImmutableList.of(QUESTION_1, conflictingQuestion);

    Exception e =
        assertThrows(
            RuntimeException.class, () -> service.validateQuestionKeyUniqueness(questions));

    assertThat(e)
        .hasMessageContaining(
            "Question keys (Admin IDs with non-letter characters removed and spaces transformed to"
                + " underscores) must be unique. Duplicate question keys found:");
  }

  @Test
  public void validateQuestionKeyUniqueness_existingKeyConflictHasDifferentName_throws() {
    resourceCreator.insertQuestion(QUESTION_1_NAME);
    QuestionDefinition conflictingQuestion =
        createQuestionDefinition(QUESTION_1_NAME + "01_023", 2L, QuestionType.TEXT);
    ImmutableList<QuestionDefinition> questions = ImmutableList.of(conflictingQuestion);

    Exception e =
        assertThrows(
            RuntimeException.class, () -> service.validateQuestionKeyUniqueness(questions));

    assertThat(e)
        .hasMessageContaining(
            "Please change the Admin ID so it either matches the existing one, or compiles to a"
                + " different question key.");
  }

  @Test
  public void validateEnumeratorAndRepeatedQuestions_noConflicts_doesNotThrow() {
    service.validateEnumeratorAndRepeatedQuestions(
        ImmutableList.of(ENUMERATOR, REPEATED),
        /* overwrittenQuestions= */ ImmutableList.of(),
        /* duplicatedQuestions= */ ImmutableList.of(ENUMERATOR.getName(), REPEATED.getName()),
        /* reusedQuestions= */ ImmutableList.of());
  }

  @Test
  public void validateEnumeratorAndRepeatedQuestions_reuseRepeatedWithDuplicateEnumerator_throws() {
    ImmutableList<QuestionDefinition> questions = ImmutableList.of(ENUMERATOR, REPEATED);
    ImmutableList<String> overwrittenQuestions = ImmutableList.of();
    ImmutableList<String> duplicatedQuestions = ImmutableList.of(ENUMERATOR.getName());
    ImmutableList<String> reusedQuestions = ImmutableList.of(REPEATED.getName());
    Exception e =
        assertThrows(
            RuntimeException.class,
            () ->
                service.validateEnumeratorAndRepeatedQuestions(
                    questions, overwrittenQuestions, duplicatedQuestions, reusedQuestions));
    assertThat(e)
        .hasMessageContaining(
            String.format(
                "Cannot overwrite/reuse repeated question %s because enumerator %s is duplicated",
                REPEATED.getName(), ENUMERATOR.getName()));
  }

  @Test
  public void validateQuestions_validYesNoQuestion_noErrors() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(VALID_YES_NO_QUESTION)
            .buildDefinition();

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            programDefinition,
            ImmutableList.of(VALID_YES_NO_QUESTION),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).isEmpty();
  }

  @Test
  public void validateQuestions_invalidYesNoQuestion_returnsError() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(INVALID_YES_NO_QUESTION)
            .buildDefinition();

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            programDefinition,
            ImmutableList.of(INVALID_YES_NO_QUESTION),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).hasSize(1);
    assertThat(errors.iterator().next().message())
        .contains(
            "YES_NO question '" + INVALID_YES_NO_NAME + "' contains invalid option 'absolutely'");
    assertThat(errors.iterator().next().message())
        .contains("Only 'yes', 'no', 'maybe', and 'not-sure' options are allowed.");
  }

  @Test
  public void validateQuestions_mixedQuestionsWithInvalidYesNo_returnsYesNoError() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(INVALID_YES_NO_QUESTION)
            .buildDefinition();

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            programDefinition,
            ImmutableList.of(QUESTION_1, INVALID_YES_NO_QUESTION),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).hasSize(1);
    assertThat(errors.iterator().next().message())
        .contains(
            "YES_NO question '" + INVALID_YES_NO_NAME + "' contains invalid option 'absolutely'");
  }

  @Test
  public void validateQuestions_withoutYesNoQuestions_noErrors() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(QUESTION_1)
            .withRequiredQuestionDefinition(DROPDOWN_QUESTION)
            .buildDefinition();

    ImmutableSet<CiviFormError> errors =
        service.validateQuestions(
            programDefinition,
            ImmutableList.of(QUESTION_1, DROPDOWN_QUESTION),
            ImmutableList.of(),
            /* enumeratorImprovementsEnabled= */ false);

    assertThat(errors).isEmpty();
  }

  @Test
  public void saveImportedProgram_validYesNoQuestion_succeeds() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(MINIMAL_VALID_YES_NO_QUESTION)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> result =
        service.saveImportedProgram(
            programDefinition, ImmutableList.of(MINIMAL_VALID_YES_NO_QUESTION), ImmutableMap.of());

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
  }

  @Test
  public void saveImportedProgram_nonYesNoQuestionWithCustomOptions_succeeds() {
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test-program")
            .withBlock("Test Block")
            .withRequiredQuestionDefinition(DROPDOWN_QUESTION)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> result =
        service.saveImportedProgram(
            programDefinition, ImmutableList.of(DROPDOWN_QUESTION), ImmutableMap.of());

    assertThat(result.isError()).isFalse();
    assertThat(result.hasResult()).isTrue();
  }

  @Test
  public void getExistingQuestionNamesWithImages_returnsOnlyQuestionsWithImages() throws Exception {
    QuestionDefinition questionWithImage =
        new QuestionDefinitionBuilder()
            .setName("static-with-image")
            .setDescription("static question with image")
            .setQuestionText(LocalizedStrings.withDefaultValue("Static text"))
            .setQuestionType(QuestionType.STATIC)
            .setImageFileKey(Optional.of("question-image/question-1/photo.png"))
            .setLocalizedImageDescription(
                Optional.of(LocalizedStrings.withDefaultValue("Photo description")))
            .build();
    QuestionDefinition questionWithoutImage =
        new QuestionDefinitionBuilder()
            .setName("static-without-image")
            .setDescription("static question without image")
            .setQuestionText(LocalizedStrings.withDefaultValue("Static text"))
            .setQuestionType(QuestionType.STATIC)
            .build();
    new QuestionModel(questionWithImage).addVersion(versionRepository.getActiveVersion()).save();
    new QuestionModel(questionWithoutImage).addVersion(versionRepository.getActiveVersion()).save();

    assertThat(service.getExistingQuestionNamesWithImages(ImmutableList.of())).isEmpty();
    assertThat(
            service.getExistingQuestionNamesWithImages(
                ImmutableList.of("static-with-image", "static-without-image", "missing")))
        .containsExactly("static-with-image");
  }

  @Test
  public void saveImportedProgram_overwriteExisting_preservesImageAndUsesImportedAltText()
      throws Exception {
    String existingFileKey = "question-image/question-1/cat.png";
    LocalizedStrings existingAltText =
        LocalizedStrings.of(Locale.US, "Old alt text", Locale.FRANCE, "Ancien texte alternatif");
    QuestionDefinition existingStaticQuestion =
        new QuestionDefinitionBuilder()
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Original text"))
            .setQuestionType(QuestionType.STATIC)
            .setImageFileKey(Optional.of(existingFileKey))
            .setLocalizedImageDescription(Optional.of(existingAltText))
            .build();
    QuestionModel existingModel = new QuestionModel(existingStaticQuestion);
    existingModel.addVersion(versionRepository.getActiveVersion()).save();

    LocalizedStrings importedAltText =
        LocalizedStrings.of(Locale.US, "New alt text", Locale.FRANCE, "Nouveau texte alternatif");
    QuestionDefinition importedStaticQuestion =
        new QuestionDefinitionBuilder()
            .setId(existingModel.id)
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Updated text"))
            .setQuestionType(QuestionType.STATIC)
            .setLocalizedImageDescription(Optional.of(importedAltText))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(importedStaticQuestion)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> result =
        service.saveImportedProgram(
            programDefinition,
            ImmutableList.of(importedStaticQuestion),
            ImmutableMap.of(
                "static-image-q",
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.OVERWRITE_EXISTING));

    assertThat(result.isError()).isFalse();
    QuestionDefinition savedDraft =
        questionRepository
            .getExistingQuestions(ImmutableSet.of("static-image-q"))
            .get("static-image-q");
    assertThat(savedDraft.getQuestionText().getDefault()).isEqualTo("Updated text");
    assertThat(savedDraft.getImageFileKey()).contains(existingFileKey);
    assertThat(savedDraft.getLocalizedImageDescription()).contains(importedAltText);
  }

  @Test
  public void saveImportedProgram_overwriteExisting_keepsExistingAltTextWhenImportOmitsAltText()
      throws Exception {
    String existingFileKey = "question-image/question-1/cat.png";
    LocalizedStrings existingAltText =
        LocalizedStrings.of(Locale.US, "Existing alt text", Locale.FRANCE, "Texte existant");
    QuestionDefinition existingStaticQuestion =
        new QuestionDefinitionBuilder()
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Original text"))
            .setQuestionType(QuestionType.STATIC)
            .setImageFileKey(Optional.of(existingFileKey))
            .setLocalizedImageDescription(Optional.of(existingAltText))
            .build();
    QuestionModel existingModel = new QuestionModel(existingStaticQuestion);
    existingModel.addVersion(versionRepository.getActiveVersion()).save();

    QuestionDefinition importedStaticQuestion =
        new QuestionDefinitionBuilder()
            .setId(existingModel.id)
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Updated text"))
            .setQuestionType(QuestionType.STATIC)
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(importedStaticQuestion)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> result =
        service.saveImportedProgram(
            programDefinition,
            ImmutableList.of(importedStaticQuestion),
            ImmutableMap.of(
                "static-image-q",
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.OVERWRITE_EXISTING));

    assertThat(result.isError()).isFalse();
    QuestionDefinition savedDraft =
        questionRepository
            .getExistingQuestions(ImmutableSet.of("static-image-q"))
            .get("static-image-q");
    assertThat(savedDraft.getQuestionText().getDefault()).isEqualTo("Updated text");
    assertThat(savedDraft.getImageFileKey()).contains(existingFileKey);
    assertThat(savedDraft.getLocalizedImageDescription()).contains(existingAltText);
  }

  @Test
  public void saveImportedProgram_createDuplicate_keepsImportedAltTextWithoutImage()
      throws Exception {
    String existingFileKey = "question-image/question-1/cat.png";
    LocalizedStrings altText =
        LocalizedStrings.of(Locale.US, "Cat alt text", Locale.FRANCE, "Texte chat");
    QuestionDefinition existingStaticQuestion =
        new QuestionDefinitionBuilder()
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Original text"))
            .setQuestionType(QuestionType.STATIC)
            .setImageFileKey(Optional.of(existingFileKey))
            .setLocalizedImageDescription(Optional.of(altText))
            .build();
    QuestionModel existingModel = new QuestionModel(existingStaticQuestion);
    existingModel.addVersion(versionRepository.getActiveVersion()).save();

    QuestionDefinition importedStaticQuestion =
        new QuestionDefinitionBuilder()
            .setId(existingModel.id)
            .setName("static-image-q")
            .setDescription("static question")
            .setQuestionText(LocalizedStrings.withDefaultValue("Duplicated text"))
            .setQuestionType(QuestionType.STATIC)
            .setLocalizedImageDescription(Optional.of(altText))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newProgram("program1", PROGRAM_ID_1)
            .withBlock("Block A")
            .withRequiredQuestionDefinition(importedStaticQuestion)
            .buildDefinition();

    ErrorAnd<ProgramModel, String> result =
        service.saveImportedProgram(
            programDefinition,
            ImmutableList.of(importedStaticQuestion),
            ImmutableMap.of(
                "static-image-q",
                ProgramMigrationWrapper.DuplicateQuestionHandlingOption.CREATE_DUPLICATE));

    assertThat(result.isError()).isFalse();
    ImmutableMap<String, QuestionDefinition> savedQuestions =
        questionRepository.getExistingQuestions(
            ImmutableSet.of("static-image-q", "static-image-q - copy"));
    assertThat(savedQuestions.get("static-image-q").getImageFileKey()).contains(existingFileKey);
    assertThat(savedQuestions.get("static-image-q").getLocalizedImageDescription())
        .contains(altText);
    assertThat(savedQuestions.get("static-image-q - copy").getImageFileKey()).isEmpty();
    assertThat(savedQuestions.get("static-image-q - copy").getLocalizedImageDescription())
        .contains(altText);
  }
}
