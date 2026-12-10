package forms.questions;

import com.google.common.collect.ImmutableSet;
import java.util.OptionalInt;
import services.CiviFormError;
import services.question.types.FileUploadQuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionType;

/** Form for updating a file upload question. */
public final class FileUploadQuestionForm extends QuestionForm {
  /**
   * The maximum number of files as submitted. A caller has to handle both cases, so a value that
   * could not be read as a whole number is never mistaken for a real maximum.
   */
  public sealed interface MaxFilesInput {
    /**
     * A whole number, or no maximum. The question definition checks that the number is in range.
     */
    record Valid(OptionalInt value) implements MaxFilesInput {}

    /** Text that is not a whole number, kept as typed so it can be shown back to the admin. */
    record Invalid(String text) implements MaxFilesInput {}
  }

  private MaxFilesInput maxFiles;

  public FileUploadQuestionForm() {
    super();
    maxFiles = new MaxFilesInput.Valid(OptionalInt.empty());
  }

  public FileUploadQuestionForm(FileUploadQuestionDefinition qd) {
    super(qd);
    maxFiles = new MaxFilesInput.Valid(qd.getMaxFiles());
  }

  public MaxFilesInput getMaxFiles() {
    return maxFiles;
  }

  /** The maximum as it should appear in the form field: the number, or the text as typed. */
  public String getMaxFilesText() {
    return switch (maxFiles) {
      case MaxFilesInput.Valid valid ->
          valid.value().isPresent() ? String.valueOf(valid.value().getAsInt()) : "";
      case MaxFilesInput.Invalid invalid -> invalid.text();
    };
  }

  /**
   * We use a string parameter here so that if the field is empty (i.e. unset), we can correctly set
   * to an empty OptionalInt. If we instead used an int here, we see an "Invalid value" error when
   * binding the empty value in the form.
   *
   * <p>The HTML input is type "number", but a value can still be too large for an int, or not a
   * number if the request was not made with the form. That text is kept as {@link
   * MaxFilesInput.Invalid} instead of the server failing to bind the form.
   */
  public void setMaxFiles(String maxFiles) {
    String trimmedMaxFiles = maxFiles.trim();
    if (trimmedMaxFiles.isEmpty()) {
      this.maxFiles = new MaxFilesInput.Valid(OptionalInt.empty());
      return;
    }
    try {
      this.maxFiles = new MaxFilesInput.Valid(OptionalInt.of(Integer.parseInt(trimmedMaxFiles)));
    } catch (NumberFormatException e) {
      this.maxFiles = new MaxFilesInput.Invalid(trimmedMaxFiles);
    }
  }

  /** Returns the errors for a maximum that could not be read as a whole number. */
  public ImmutableSet<CiviFormError> getMaxFilesErrors() {
    if (maxFiles instanceof MaxFilesInput.Invalid) {
      return ImmutableSet.of(
          CiviFormError.of(
              String.format(
                  "Maximum number of file uploads must be a whole number from 1 to %d",
                  FileUploadQuestionDefinition.MAX_FILES_LIMIT)));
    }
    return ImmutableSet.of();
  }

  @Override
  public QuestionType getQuestionType() {
    return QuestionType.FILEUPLOAD;
  }

  /**
   * Builds the definition. Call {@link #getMaxFilesErrors()} first: a maximum that is not a whole
   * number cannot be built.
   */
  @Override
  public QuestionDefinitionBuilder getBuilder() {
    FileUploadQuestionDefinition.FileUploadValidationPredicates.Builder
        fileUploadPredicatesBuilder =
            FileUploadQuestionDefinition.FileUploadValidationPredicates.builder();

    switch (maxFiles) {
      case MaxFilesInput.Valid valid -> fileUploadPredicatesBuilder.setMaxFiles(valid.value());
      case MaxFilesInput.Invalid invalid ->
          throw new IllegalStateException(
              "The maximum number of files is not a whole number: " + invalid.text());
    }

    return super.getBuilder().setValidationPredicates(fileUploadPredicatesBuilder.build());
  }
}
