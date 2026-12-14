package services.applicant.question;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.ApplicantModel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import repository.ResetPostgres;
import services.LocalizedStrings;
import services.MessageKey;
import services.Path;
import services.applicant.ApplicantData;
import services.applicant.RepeatedEntity;
import services.applicant.ValidationErrorMessage;
import services.question.PrimaryApplicantInfoTag;
import services.question.QuestionAnswerer;
import services.question.types.DateQuestionDefinition;
import services.question.types.DateQuestionDefinition.DateValidationOption;
import services.question.types.DateQuestionDefinition.DateValidationOption.DateType;
import services.question.types.DateQuestionDefinition.DateValidationPredicates;
import services.question.types.EnumeratorQuestionDefinition;
import services.question.types.QuestionDefinitionConfig;

@RunWith(JUnitParamsRunner.class)
public final class DateQuestionTest extends ResetPostgres {
  private static final DateQuestionDefinition dateQuestionDefinition =
      new DateQuestionDefinition(
          QuestionDefinitionConfig.builder()
              .setName("question name")
              .setDescription("description")
              .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
              .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
              .setId(OptionalLong.of(1))
              .setLastModifiedTime(Optional.empty())
              .build());

  @SuppressWarnings({"TimeInStaticInitializer", "JavaTimeDefaultTimeZone"})
  private static final LocalDate TODAY = LocalDate.now(Clock.systemDefaultZone());

  @SuppressWarnings({"TimeInStaticInitializer", "JavaTimeDefaultTimeZone"})
  private static final LocalDate TOMORROW = TODAY.plusDays(1);

  @SuppressWarnings({"TimeInStaticInitializer", "JavaTimeDefaultTimeZone"})
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);

  private static final DateValidationOption MIN_DATE_TODAY =
      DateValidationOption.builder().setDateType(DateType.APPLICATION_DATE).build();
  private static final DateValidationOption MAX_DATE_TODAY =
      DateValidationOption.builder().setDateType(DateType.APPLICATION_DATE).build();
  private static final DateValidationOption MIN_DATE_CUSTOM_YESTERDAY =
      DateValidationOption.builder()
          .setDateType(DateType.CUSTOM)
          .setCustomDate(Optional.of(YESTERDAY))
          .build();
  private static final DateValidationOption MAX_DATE_CUSTOM_TOMORROW =
      DateValidationOption.builder()
          .setDateType(DateType.CUSTOM)
          .setCustomDate(Optional.of(TOMORROW))
          .build();

  private ApplicantModel applicant;
  private ApplicantData applicantData;

  @Before
  public void setUp() {
    applicant = new ApplicantModel();
    applicantData = applicant.getApplicantData();
  }

  @Test
  public void withEmptyApplicantData() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors()).isEmpty();
  }

  @Test
  public void withApplicantData_passesValidation() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantData, applicantQuestion.getContextualizedPath(), "2021-05-10");

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getDateValue().get()).isEqualTo("2021-05-10");
    assertThat(dateQuestion.getValidationErrors()).isEmpty();
    assertThat(dateQuestion.getYearValue().get()).isEqualTo(2021);
    assertThat(dateQuestion.getMonthValue().get()).isEqualTo(5);
    assertThat(dateQuestion.getDayValue().get()).isEqualTo(10);
  }

  @Test
  public void withApplicantData_failsValidationOnYearLessThanAllowableYear() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantData, applicantQuestion.getContextualizedPath(), "0049-05-10");

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors()).hasSize(1);
    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(
                        MessageKey.DATE_VALIDATION_DATE_BEYOND_ALLOWABLE_YEARS_IN_PAST,
                        DateQuestion.ALLOWABLE_YEAR_FOR_DATE_VALIDATION))));
  }

  @Test
  public void withApplicantData_failsValidationOnYearMoreThanAllowableYear() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantData, applicantQuestion.getContextualizedPath(), "2549-05-10");

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors()).hasSize(1);
    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(
                        MessageKey.DATE_VALIDATION_DATE_BEYOND_ALLOWABLE_YEARS_IN_FUTURE,
                        DateQuestion.ALLOWABLE_YEAR_FOR_DATE_VALIDATION))));
  }

  @SuppressWarnings("unused")
  private Object[] passingDateValidationCases() {
    return new Object[] {
      new Object[] {MIN_DATE_TODAY, MAX_DATE_TODAY, TODAY.format(DateTimeFormatter.ISO_LOCAL_DATE)},
      new Object[] {
        MIN_DATE_CUSTOM_YESTERDAY,
        MAX_DATE_CUSTOM_TOMORROW,
        TODAY.format(DateTimeFormatter.ISO_LOCAL_DATE)
      },
      new Object[] {
        MIN_DATE_TODAY, MAX_DATE_CUSTOM_TOMORROW, TOMORROW.format(DateTimeFormatter.ISO_LOCAL_DATE)
      },
      new Object[] {
        MIN_DATE_CUSTOM_YESTERDAY,
        MAX_DATE_TODAY,
        YESTERDAY.format(DateTimeFormatter.ISO_LOCAL_DATE)
      },
    };
  }

  @Test
  @Parameters(method = "passingDateValidationCases")
  public void withApplicantData_withMinMaxDate_passesValidation(
      DateValidationOption minDate, DateValidationOption maxDate, String applicantAnswer) {
    DateQuestionDefinition questionDefinition = createDateQuestionDefinition(minDate, maxDate);
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(
            questionDefinition, new ApplicantModel(), new ApplicantData(), Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantQuestion.getApplicantData(),
        applicantQuestion.getContextualizedPath(),
        applicantAnswer);

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors()).isEmpty();
  }

  @SuppressWarnings("unused")
  private Object[] failingDateValidationCases() {
    return new Object[] {
      new Object[] {
        MIN_DATE_TODAY,
        MAX_DATE_TODAY,
        YESTERDAY.format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_CURRENT_DATE_REQUIRED,
        new Object[] {},
      },
      new Object[] {
        MIN_DATE_CUSTOM_YESTERDAY,
        MAX_DATE_CUSTOM_TOMORROW,
        TODAY.plusDays(2).format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_DATE_NOT_IN_RANGE,
        new Object[] {YESTERDAY.toString(), TOMORROW.toString()},
      },
      new Object[] {
        MIN_DATE_TODAY,
        MAX_DATE_CUSTOM_TOMORROW,
        YESTERDAY.format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_FUTURE_DATE_REQUIRED,
        new Object[] {},
      },
      new Object[] {
        MIN_DATE_CUSTOM_YESTERDAY,
        MAX_DATE_TODAY,
        TOMORROW.format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_PAST_DATE_REQUIRED,
        new Object[] {},
      },
      new Object[] {
        MIN_DATE_CUSTOM_YESTERDAY,
        DateValidationOption.builder().setDateType(DateType.ANY).build(),
        YESTERDAY.minusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_DATE_TOO_FAR_IN_PAST,
        new Object[] {YESTERDAY.toString()},
      },
      new Object[] {
        DateValidationOption.builder().setDateType(DateType.ANY).build(),
        MAX_DATE_CUSTOM_TOMORROW,
        TOMORROW.plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE),
        MessageKey.DATE_VALIDATION_DATE_TOO_FAR_IN_FUTURE,
        new Object[] {TOMORROW.toString()},
      },
    };
  }

  @Test
  @Parameters(method = "failingDateValidationCases")
  public void withApplicantData_withMinMaxDate_failsValidation(
      DateValidationOption minDate,
      DateValidationOption maxDate,
      String applicantAnswer,
      MessageKey expectedMessage,
      Object[] messageArgs) {
    DateQuestionDefinition questionDefinition = createDateQuestionDefinition(minDate, maxDate);
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(
            questionDefinition, new ApplicantModel(), new ApplicantData(), Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantQuestion.getApplicantData(),
        applicantQuestion.getContextualizedPath(),
        applicantAnswer);

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(ValidationErrorMessage.create(expectedMessage, messageArgs))));
    assertThat(dateQuestion.hasYearError()).isTrue();
    assertThat(dateQuestion.hasMonthError()).isTrue();
    assertThat(dateQuestion.hasDayError()).isTrue();
  }

  @Test
  public void getValidationErrors_initialQuestionOfListSet_addsListItemAfterTheDates() {
    EnumeratorQuestionDefinition enumerator =
        new EnumeratorQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("household members")
                .setDescription("description")
                .setQuestionText(LocalizedStrings.of(Locale.US, "Who are your household members?"))
                .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                .setId(OptionalLong.of(10))
                .setEnumeratorInitialQuestionId(1L)
                .setLastModifiedTime(Optional.empty())
                .build(),
            LocalizedStrings.of(Locale.US, "household member"));
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(
            createDateQuestionDefinition(MIN_DATE_CUSTOM_YESTERDAY, MAX_DATE_CUSTOM_TOMORROW),
            new ApplicantModel(),
            new ApplicantData(),
            Optional.of(RepeatedEntity.createForPreview(enumerator, /* index= */ 0)));
    QuestionAnswerer.answerDateQuestion(
        applicantQuestion.getApplicantData(),
        applicantQuestion.getContextualizedPath(),
        TODAY.plusDays(2).format(DateTimeFormatter.ISO_LOCAL_DATE));

    DateQuestion dateQuestion = new DateQuestion(applicantQuestion);

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(
                        MessageKey.DATE_VALIDATION_DATE_NOT_IN_RANGE_FOR_LIST_ITEM,
                        "household member",
                        1,
                        YESTERDAY.toString(),
                        TOMORROW.toString()))));
  }

  @Test
  public void withMisformattedDate() {
    Path datePath =
        ApplicantData.APPLICANT_PATH
            .join(dateQuestionDefinition.getQuestionPathSegment())
            .join(Scalar.DATE);
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, "invalid_input"));
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(
                        MessageKey.DATE_VALIDATION_INVALID_DATE_FORMAT))));
    assertThat(dateQuestion.getDateValue().isPresent()).isFalse();
  }

  @Test
  public void withShortYear_usesFourDigitYearMessage() {
    Path datePath =
        ApplicantData.APPLICANT_PATH
            .join(dateQuestionDefinition.getQuestionPathSegment())
            .join(Scalar.DATE);
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, "202-01-20"));
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(
                        MessageKey.DATE_VALIDATION_YEAR_MUST_BE_FOUR_DIGITS))));
    assertThat(dateQuestion.hasYearError()).isTrue();
    assertThat(dateQuestion.hasMonthError()).isFalse();
    assertThat(dateQuestion.hasDayError()).isFalse();
  }

  @Test
  public void failedUpdate_showsEnteredDateInsteadOfSavedAnswer() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantData, applicantQuestion.getContextualizedPath(), "2020-01-15");
    Path datePath = applicantQuestion.getContextualizedPath().join(Scalar.DATE);
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, "202-06-31"));

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    assertThat(dateQuestion.getDateValue()).hasValue(LocalDate.of(2020, 1, 15));
    assertThat(dateQuestion.getYearValue()).hasValue(202);
    assertThat(dateQuestion.getMonthValue()).hasValue(6);
    assertThat(dateQuestion.getDayValue()).hasValue(31);
  }

  @Test
  public void withMissingMonth_usesMonthMessage() {
    // cleanDateQuestions zero-pads an unselected month to "00".
    DateQuestion dateQuestion = dateQuestionWithFailedUpdate("1996-00-20");

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(MessageKey.DATE_VALIDATION_MONTH_REQUIRED))));
    assertThat(dateQuestion.hasYearError()).isFalse();
    assertThat(dateQuestion.hasMonthError()).isTrue();
    assertThat(dateQuestion.hasDayError()).isFalse();
  }

  @Test
  public void withInvalidDay_usesDayMessage() {
    DateQuestion dateQuestion = dateQuestionWithFailedUpdate("1996-02-31");

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(MessageKey.DATE_VALIDATION_DAY_INVALID))));
    assertThat(dateQuestion.hasYearError()).isFalse();
    assertThat(dateQuestion.hasMonthError()).isFalse();
    assertThat(dateQuestion.hasDayError()).isTrue();
  }

  @Test
  public void withBlankDay_usesDayRequiredMessage() {
    // cleanDateQuestions zero-pads a blank day to "00".
    DateQuestion dateQuestion = dateQuestionWithFailedUpdate("1996-01-00");

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(MessageKey.DATE_VALIDATION_DAY_REQUIRED))));
    assertThat(dateQuestion.hasYearError()).isFalse();
    assertThat(dateQuestion.hasMonthError()).isFalse();
    assertThat(dateQuestion.hasDayError()).isTrue();
  }

  @Test
  public void withBlankDayAndShortYear_flagsDayAndYear() {
    // Message follows display order (month → day → year), so day wins over year.
    DateQuestion dateQuestion = dateQuestionWithFailedUpdate("202-01-00");

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(MessageKey.DATE_VALIDATION_DAY_REQUIRED))));
    assertThat(dateQuestion.hasYearError()).isTrue();
    assertThat(dateQuestion.hasMonthError()).isFalse();
    assertThat(dateQuestion.hasDayError()).isTrue();
  }

  @Test
  public void withMissingMonthAndShortYear_flagsMonthAndYear() {
    // Message follows display order (month → day → year), so month wins over year.
    DateQuestion dateQuestion = dateQuestionWithFailedUpdate("202-00-20");

    assertThat(dateQuestion.getValidationErrors())
        .isEqualTo(
            ImmutableMap.of(
                dateQuestion.getDatePath(),
                ImmutableSet.of(
                    ValidationErrorMessage.create(MessageKey.DATE_VALIDATION_MONTH_REQUIRED))));
    assertThat(dateQuestion.hasYearError()).isTrue();
    assertThat(dateQuestion.hasMonthError()).isTrue();
    assertThat(dateQuestion.hasDayError()).isFalse();
  }

  @Test
  public void withMisformattedDate_retainsValuesOnFailedUpdate() {
    Path datePath =
        ApplicantData.APPLICANT_PATH
            .join(dateQuestionDefinition.getQuestionPathSegment())
            .join(Scalar.DATE);
    // User input from the 3 fields are concatenated in YYYY-MM-DD format.
    // Test a date with no year and an invalid month.
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, "-invalid-10"));
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    // Date should have validation errors.
    assertThat(dateQuestion.getDateValue()).isEmpty();
    assertThat(dateQuestion.getValidationErrors()).isNotEmpty();
    // Previously entered integer values should be kept so the user doesn't lose their input.
    assertThat(dateQuestion.getYearValue()).isEmpty();
    assertThat(dateQuestion.getMonthValue()).isEmpty();
    assertThat(dateQuestion.getDayValue()).hasValue(10);
  }

  @Test
  public void getDateValue_returnsPAIValueWhenTagged() {
    DateQuestionDefinition dateQuestionDefinitionWithPAI =
        new DateQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("question name")
                .setDescription("description")
                .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                .setId(OptionalLong.of(1))
                .setLastModifiedTime(Optional.empty())
                // Tag the question as a PAI question
                .setPrimaryApplicantInfoTags(ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_DOB))
                .build());

    // Save applicant's dob to the PAI column
    applicant.setDateOfBirth("2001-01-01");

    DateQuestion dateQuestion =
        new ApplicantQuestion(
                dateQuestionDefinitionWithPAI, applicant, applicantData, Optional.empty())
            .createDateQuestion();

    assertThat(dateQuestion.getDateValue().get()).isEqualTo(applicant.getDateOfBirth().get());
  }

  @Test
  public void emptyFieldsDetection_withPartialDate() {
    Path datePath =
        ApplicantData.APPLICANT_PATH
            .join(dateQuestionDefinition.getQuestionPathSegment())
            .join(Scalar.DATE);
    // Missing year, valid month (5), valid day (10)
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, "-5-10"));
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    assertThat(dateQuestion.isYearEmpty()).isTrue();
    assertThat(dateQuestion.isMonthEmpty()).isFalse();
    assertThat(dateQuestion.isDayEmpty()).isFalse();
    assertThat(dateQuestion.allFieldsPresent()).isFalse();
  }

  @Test
  public void allFieldsPresent_withCompleteDate() {
    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty());
    QuestionAnswerer.answerDateQuestion(
        applicantData, applicantQuestion.getContextualizedPath(), "2021-05-10");

    DateQuestion dateQuestion = applicantQuestion.createDateQuestion();

    assertThat(dateQuestion.isYearEmpty()).isFalse();
    assertThat(dateQuestion.isMonthEmpty()).isFalse();
    assertThat(dateQuestion.isDayEmpty()).isFalse();
    assertThat(dateQuestion.allFieldsPresent()).isTrue();
  }

  private DateQuestion dateQuestionWithFailedUpdate(String failedDate) {
    Path datePath =
        ApplicantData.APPLICANT_PATH
            .join(dateQuestionDefinition.getQuestionPathSegment())
            .join(Scalar.DATE);
    applicantData.setFailedUpdates(ImmutableMap.of(datePath, failedDate));
    return new ApplicantQuestion(dateQuestionDefinition, applicant, applicantData, Optional.empty())
        .createDateQuestion();
  }

  private DateQuestionDefinition createDateQuestionDefinition(
      DateValidationOption minDate, DateValidationOption maxDate) {
    return new DateQuestionDefinition(
        QuestionDefinitionConfig.builder()
            .setName("question name")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
            .setId(OptionalLong.of(1))
            .setLastModifiedTime(Optional.empty())
            .setValidationPredicates(
                DateValidationPredicates.create(Optional.of(minDate), Optional.of(maxDate)))
            .build());
  }
}
