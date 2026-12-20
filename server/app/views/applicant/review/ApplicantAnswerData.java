package views.applicant.review;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.Optional;
import services.applicant.AnswerData;
import services.applicant.question.MultiSelectQuestion;
import services.applicant.question.SingleSelectQuestion;
import services.question.LocalizedQuestionOption;
import services.question.types.QuestionType;

// Wrapper for AnswerData for ease of rendering in Thymeleaf.
// It's safer to process data in Java than at runtime in Thymeleaf.
public final class ApplicantAnswerData implements Comparable<ApplicantAnswerData> {
  private final AnswerData answerData;
  private final long applicantId;

  public ApplicantAnswerData(AnswerData data, long applicantId) {
    this.answerData = checkNotNull(data);
    this.applicantId = applicantId;
  }

  public String blockId() {
    return answerData.blockId();
  }

  public int questionIndex() {
    return answerData.questionIndex();
  }

  public String questionHtml(String ariaLabelForNewTabs) {
    return answerData.applicantQuestion().getFormattedQuestionText(ariaLabelForNewTabs);
  }

  /** One review-page answer line, and whether its text is sanitized option markdown. */
  public record AnswerLine(String text, boolean rendersMarkdown) {}

  public ImmutableList<AnswerLine> multilineAnswerText(String ariaLabelForNewTabs) {
    String defaultAnswerString =
        answerData.applicantQuestion().getQuestion().getDefaultAnswerString();
    boolean hasAnswerText =
        !answerData.answerText().isBlank() && !answerData.answerText().equals(defaultAnswerString);
    boolean isAnswered = answerData.isAnswered() || hasAnswerText;
    boolean isFileUploadQuestion =
        answerData.questionDefinition().getQuestionType() == QuestionType.FILEUPLOAD;
    boolean hasFiles = !answerData.encodedFileKeys().isEmpty();
    boolean isEnumeratorQuestion =
        answerData.questionDefinition().getQuestionType() == QuestionType.ENUMERATOR;

    if (isFileUploadQuestion && hasFiles) {
      // TODO(#8985): Allow user to download files on this page
      return plainAnswerLines(fileNames());
    } else if (isEnumeratorQuestion && isAnswered) {
      // One line per entity so the names don't run together.
      return answerData.applicantQuestion().createEnumeratorQuestion().getEntityNames();
    } else if (isAnswered) {
      ImmutableList<String> formattedOptions = formattedSelectedOptionAnswers(ariaLabelForNewTabs);
      if (!formattedOptions.isEmpty()) {
        ArrayList<AnswerLine> answerLines = new ArrayList<AnswerLine>();
        for (String formattedOption : formattedOptions) {
          answerLines.add(new AnswerLine(formattedOption, /* rendersMarkdown= */ true));
        }
        return ImmutableList.copyOf(answerLines);
      }
      return ImmutableList.of(
          new AnswerLine(answerData.answerText(), /* rendersMarkdown= */ false));
    } else {
      return ImmutableList.of(new AnswerLine(defaultAnswerString, /* rendersMarkdown= */ false));
    }
  }

  private static ImmutableList<AnswerLine> plainAnswerLines(ImmutableList<String> lines) {
    ArrayList<AnswerLine> answerLines = new ArrayList<AnswerLine>();
    for (String line : lines) {
      answerLines.add(new AnswerLine(line, /* rendersMarkdown= */ false));
    }
    return ImmutableList.copyOf(answerLines);
  }

  /**
   * Returns sanitized markdown HTML for each selected checkbox or radio option. Empty when this
   * question is not an answered checkbox or radio question.
   */
  private ImmutableList<String> formattedSelectedOptionAnswers(String ariaLabelForNewTabs) {
    QuestionType questionType = answerData.questionDefinition().getQuestionType();
    ArrayList<String> formattedOptions = new ArrayList<String>();

    if (questionType == QuestionType.CHECKBOX) {
      MultiSelectQuestion multiSelectQuestion =
          answerData.applicantQuestion().createMultiSelectQuestion();
      Optional<ImmutableList<LocalizedQuestionOption>> selectedOptions =
          multiSelectQuestion.getSelectedOptionValues();
      if (selectedOptions.isPresent()) {
        for (LocalizedQuestionOption option : selectedOptions.get()) {
          formattedOptions.add(option.formattedOptionText(ariaLabelForNewTabs));
        }
      }
    } else if (questionType == QuestionType.RADIO_BUTTON) {
      SingleSelectQuestion singleSelectQuestion =
          answerData.applicantQuestion().createSingleSelectQuestion();
      Optional<LocalizedQuestionOption> selectedOption =
          singleSelectQuestion.getSelectedOptionValue();
      if (selectedOption.isPresent()) {
        formattedOptions.add(selectedOption.get().formattedOptionText(ariaLabelForNewTabs));
      }
    }

    return ImmutableList.copyOf(formattedOptions);
  }

  /**
   * Assumes this question is a file upload question.
   *
   * @return A list of file names (may be empty)
   */
  private ImmutableList<String> fileNames() {
    ArrayList<String> fileNames = new ArrayList<String>();
    for (int i = 0; i < answerData.encodedFileKeys().size(); i++) {
      String fileName = answerData.fileNames().get(i);
      fileNames.add(fileName);
    }
    return ImmutableList.copyOf(fileNames);
  }

  public ImmutableList<String> urls() {
    ArrayList<String> urls = new ArrayList<String>();

    AnswerData data = this.answerData;
    if (!data.encodedFileKeys().isEmpty()) {
      for (int i = 0; i < data.encodedFileKeys().size(); i++) {
        String encodedFileKey = data.encodedFileKeys().get(i);
        String fileUrl = controllers.routes.FileController.show(applicantId, encodedFileKey).url();
        urls.add(fileUrl);
      }
    } else if (data.encodedFileKey().isPresent()) {
      // TODO(#7493): When single encoded file key is deprecated, delete this branch
      String encodedFileKey = data.encodedFileKey().get();
      String fileUrl = controllers.routes.FileController.show(applicantId, encodedFileKey).url();
      urls.add(fileUrl);
    }
    return ImmutableList.copyOf(urls);
  }

  @Override
  public int compareTo(ApplicantAnswerData other) {
    return Integer.compare(this.questionIndex(), other.questionIndex());
  }
}
