package forms.questions;

import java.util.OptionalInt;
import services.question.types.FileUploadQuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionType;

/** Form for updating a file upload question. */
public final class FileUploadQuestionForm extends QuestionForm {
  private OptionalInt maxFiles;

  public FileUploadQuestionForm() {
    super();
    maxFiles = OptionalInt.empty();
  }

  public FileUploadQuestionForm(FileUploadQuestionDefinition qd) {
    super(qd);
    maxFiles = qd.getMaxFiles();
  }

  public OptionalInt getMaxFiles() {
    return maxFiles;
  }

  /**
   * We use a string parameter here so that if the field is empty (i.e. unset), we can correctly set
   * to an empty OptionalInt. If we instead used an int here, we see an "Invalid value" error when
   * binding the empty value in the form.
   *
   * <p>The HTML input is type "number", but a value can still be too large for an int, or not a
   * number if the request was not made with the form. Such a value is kept as the largest or
   * smallest int, so that {@link FileUploadQuestionDefinition} rejects it with its message about
   * the allowed range, instead of the server failing to bind the form.
   */
  public void setMaxFiles(String maxFiles) {
    String trimmedMaxFiles = maxFiles.trim();
    if (trimmedMaxFiles.isEmpty()) {
      this.maxFiles = OptionalInt.empty();
      return;
    }
    try {
      this.maxFiles = OptionalInt.of(Integer.parseInt(trimmedMaxFiles));
    } catch (NumberFormatException e) {
      this.maxFiles =
          OptionalInt.of(trimmedMaxFiles.startsWith("-") ? Integer.MIN_VALUE : Integer.MAX_VALUE);
    }
  }

  @Override
  public QuestionType getQuestionType() {
    return QuestionType.FILEUPLOAD;
  }

  @Override
  public QuestionDefinitionBuilder getBuilder() {
    FileUploadQuestionDefinition.FileUploadValidationPredicates.Builder
        fileUploadPredicatesBuilder =
            FileUploadQuestionDefinition.FileUploadValidationPredicates.builder();

    fileUploadPredicatesBuilder.setMaxFiles(getMaxFiles());

    return super.getBuilder().setValidationPredicates(fileUploadPredicatesBuilder.build());
  }
}
