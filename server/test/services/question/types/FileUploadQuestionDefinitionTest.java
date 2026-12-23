package services.question.types;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableSet;
import java.util.Locale;
import java.util.OptionalInt;
import org.junit.Test;
import services.CiviFormError;
import services.LocalizedStrings;
import services.question.types.FileUploadQuestionDefinition.FileUploadValidationPredicates;

public final class FileUploadQuestionDefinitionTest {

  private static FileUploadQuestionDefinition definitionWithMaxFiles(OptionalInt maxFiles) {
    return new FileUploadQuestionDefinition(
        QuestionDefinitionConfig.builder()
            .setName("file upload")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.empty())
            .setValidationPredicates(
                FileUploadValidationPredicates.builder().setMaxFiles(maxFiles).build())
            .build());
  }

  @Test
  public void validate_noMaximum_hasNoErrors() {
    assertThat(definitionWithMaxFiles(OptionalInt.empty()).validate()).isEmpty();
  }

  @Test
  public void validate_maximumOfOne_hasNoErrors() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(1)).validate()).isEmpty();
  }

  @Test
  public void validate_maximumAtTheLimit_hasNoErrors() {
    assertThat(
            definitionWithMaxFiles(OptionalInt.of(FileUploadQuestionDefinition.MAX_FILES_LIMIT))
                .validate())
        .isEmpty();
  }

  @Test
  public void validate_maximumOverTheLimit_hasAnErrorNamingTheRange() {
    ImmutableSet<CiviFormError> errors =
        definitionWithMaxFiles(OptionalInt.of(FileUploadQuestionDefinition.MAX_FILES_LIMIT + 1))
            .validate();

    assertThat(errors)
        .containsExactly(
            CiviFormError.of(
                "Maximum number of file uploads must be a whole number from 1 to 1000"));
  }

  @Test
  public void validate_maximumTooLargeForAnInt_hasAnError() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(Integer.MAX_VALUE)).validate()).hasSize(1);
  }

  @Test
  public void validate_zeroMaximum_hasAnError() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(0)).validate()).hasSize(1);
  }

  @Test
  public void validate_negativeMaximum_hasAnError() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(-5)).validate()).hasSize(1);
  }

  @Test
  public void getEffectiveMaxFiles_noMaximum_isTheLimit() {
    assertThat(definitionWithMaxFiles(OptionalInt.empty()).getEffectiveMaxFiles()).isEqualTo(1000);
  }

  @Test
  public void getEffectiveMaxFiles_lowerMaximum_isThatMaximum() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(3)).getEffectiveMaxFiles()).isEqualTo(3);
  }

  @Test
  public void getEffectiveMaxFiles_savedMaximumOverTheLimit_isTheLimit() {
    assertThat(definitionWithMaxFiles(OptionalInt.of(5000)).getEffectiveMaxFiles()).isEqualTo(1000);
  }
}
