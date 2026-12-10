package forms.questions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.Test;
import services.CiviFormError;
import services.LocalizedStrings;
import services.question.types.FileUploadQuestionDefinition;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionDefinitionConfig;

public final class FileUploadQuestionFormTest {
  @Test
  public void getBuilder_returnsCompleteBuilder() throws Exception {
    UUID initialToken = UUID.randomUUID();
    FileUploadQuestionForm form = new FileUploadQuestionForm();
    form.setQuestionName("file upload");
    form.setQuestionDescription("description");
    form.setQuestionText("What is the question text?");
    form.setQuestionHelpText("");
    form.setConcurrencyToken(initialToken);
    form.setMaxFiles("4");
    QuestionDefinitionBuilder builder = form.getBuilder();

    FileUploadQuestionDefinition expected =
        new FileUploadQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("file upload")
                .setDescription("description")
                .setQuestionText(LocalizedStrings.of(Locale.US, "What is the question text?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .setConcurrencyToken(initialToken)
                .setValidationPredicates(
                    FileUploadQuestionDefinition.FileUploadValidationPredicates.builder()
                        .setMaxFiles(OptionalInt.of(4))
                        .build())
                .build());

    QuestionDefinition actual = builder.build();

    assertThat(actual).isEqualTo(expected);
  }

  @Test
  public void getBuilder_withQdConstructor_returnsCompleteBuilder() throws Exception {
    FileUploadQuestionDefinition originalQd =
        new FileUploadQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("file upload")
                .setDescription("description")
                .setQuestionText(LocalizedStrings.of(Locale.US, "What is the question text?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .setConcurrencyToken(UUID.randomUUID())
                .setValidationPredicates(
                    FileUploadQuestionDefinition.FileUploadValidationPredicates.builder()
                        .setMaxFiles(OptionalInt.of(4))
                        .build())
                .build());

    FileUploadQuestionForm form = new FileUploadQuestionForm(originalQd);
    QuestionDefinitionBuilder builder = form.getBuilder();

    QuestionDefinition actual = builder.build();

    assertThat(actual).isEqualTo(originalQd);
  }

  @Test
  public void setMaxFiles_emptyStringClearsMaxFiles() throws Exception {
    FileUploadQuestionForm form = new FileUploadQuestionForm();
    form.setMaxFiles("4");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Valid(OptionalInt.of(4)));

    form.setMaxFiles("");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Valid(OptionalInt.empty()));
  }

  @Test
  public void setMaxFiles_emptyValue_isUnset() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles("");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Valid(OptionalInt.empty()));
    assertThat(form.getMaxFilesText()).isEmpty();
    assertThat(form.getMaxFilesErrors()).isEmpty();
  }

  @Test
  public void setMaxFiles_valueWithSpaces_isTrimmed() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles(" 12 ");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Valid(OptionalInt.of(12)));
    assertThat(form.getMaxFilesText()).isEqualTo("12");
  }

  @Test
  public void setMaxFiles_outOfRangeWholeNumber_isLeftForTheDefinitionToReject() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles("5000");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Valid(OptionalInt.of(5000)));
    assertThat(form.getMaxFilesErrors()).isEmpty();
  }

  @Test
  public void setMaxFiles_numberTooLargeForAnInt_keepsTheTextAndReportsAnError() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles("1000000000000000000000000000");

    assertThat(form.getMaxFiles())
        .isEqualTo(
            new FileUploadQuestionForm.MaxFilesInput.Invalid("1000000000000000000000000000"));
    assertThat(form.getMaxFilesText()).isEqualTo("1000000000000000000000000000");
    assertThat(form.getMaxFilesErrors()).hasSize(1);
  }

  @Test
  public void setMaxFiles_decimal_keepsTheTextAndReportsAnError() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles("1.2");

    assertThat(form.getMaxFiles())
        .isEqualTo(new FileUploadQuestionForm.MaxFilesInput.Invalid("1.2"));
    assertThat(form.getMaxFilesText()).isEqualTo("1.2");
    assertThat(form.getMaxFilesErrors())
        .extracting(CiviFormError::message)
        .containsExactly("Maximum number of file uploads must be a whole number from 1 to 1000");
  }

  @Test
  public void setMaxFiles_notANumber_keepsTheTextAndReportsAnError() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();

    form.setMaxFiles("many");

    assertThat(form.getMaxFilesText()).isEqualTo("many");
    assertThat(form.getMaxFilesErrors()).hasSize(1);
  }

  @Test
  public void getBuilder_maxFilesNotAWholeNumber_throws() {
    FileUploadQuestionForm form = new FileUploadQuestionForm();
    form.setMaxFiles("1.2");

    assertThatThrownBy(form::getBuilder).isInstanceOf(IllegalStateException.class);
  }
}
