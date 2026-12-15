package services.question.types;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableSet;
import java.util.Optional;
import java.util.OptionalInt;
import services.CiviFormError;

/** Defines a file upload question. */
public final class FileUploadQuestionDefinition extends QuestionDefinition {

  /**
   * The most files an applicant can upload to one file upload question. An admin can set a lower
   * maximum on the question, and a question without a maximum is held to this one.
   */
  public static final int MAX_FILES_LIMIT = 1000;

  public FileUploadQuestionDefinition(@JsonProperty("config") QuestionDefinitionConfig config) {
    super(config);
  }

  @JsonDeserialize(
      builder = AutoValue_FileUploadQuestionDefinition_FileUploadValidationPredicates.Builder.class)
  @AutoValue
  public abstract static class FileUploadValidationPredicates extends ValidationPredicates {

    public static FileUploadValidationPredicates parse(String jsonString) {
      try {
        return mapper.readValue(
            jsonString,
            AutoValue_FileUploadQuestionDefinition_FileUploadValidationPredicates.class);
      } catch (JsonProcessingException e) {
        throw new RuntimeException(e);
      }
    }

    @JsonProperty("maxFiles")
    public abstract OptionalInt maxFiles();

    public static FileUploadValidationPredicates create() {
      return builder().setMaxFiles(OptionalInt.empty()).build();
    }

    public static Builder builder() {
      return new AutoValue_FileUploadQuestionDefinition_FileUploadValidationPredicates.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {

      @JsonProperty("maxFiles")
      public abstract Builder setMaxFiles(OptionalInt allowMultipleUpload);

      public abstract FileUploadValidationPredicates build();
    }
  }

  @JsonIgnore
  public OptionalInt getMaxFiles() {
    return getFileUploadValidationPredicates().maxFiles();
  }

  /**
   * The most files an applicant can upload to this question: the maximum the admin set, or {@link
   * #MAX_FILES_LIMIT} if there is none or it is higher than that.
   */
  @JsonIgnore
  public int getEffectiveMaxFiles() {
    return Math.min(getMaxFiles().orElse(MAX_FILES_LIMIT), MAX_FILES_LIMIT);
  }

  @Override
  ImmutableSet<CiviFormError> internalValidate(Optional<QuestionDefinition> previousDefinition) {
    OptionalInt maxFiles = getMaxFiles();
    if (maxFiles.isPresent()
        && (maxFiles.getAsInt() < 1 || maxFiles.getAsInt() > MAX_FILES_LIMIT)) {
      return ImmutableSet.of(
          CiviFormError.of(
              String.format(
                  "Maximum number of file uploads must be a whole number from 1 to %d",
                  MAX_FILES_LIMIT)));
    }
    return ImmutableSet.of();
  }

  @Override
  public QuestionType getQuestionType() {
    return QuestionType.FILEUPLOAD;
  }

  @Override
  ValidationPredicates getDefaultValidationPredicates() {
    return FileUploadValidationPredicates.create();
  }

  @JsonIgnore
  private FileUploadValidationPredicates getFileUploadValidationPredicates() {
    return (FileUploadValidationPredicates) getValidationPredicates();
  }
}
