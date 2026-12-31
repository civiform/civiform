package services.export;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.io.IOException;
import java.io.StringWriter;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.DisplayMode;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import services.DateConverter;
import services.DeletionStatus;
import services.LocalizedStrings;
import services.question.ActiveAndDraftQuestions;
import services.question.ActiveAndDraftQuestions.ReferencingPrograms;
import services.question.LocalizedQuestionOption;
import services.question.types.MultiOptionQuestionDefinition;
import services.question.types.QuestionDefinition;

/**
 * Exports every question in the question bank to CSV, one row per question, sorted by admin name.
 *
 * <p>Each row describes the newest version of the question: the draft if there is one, otherwise
 * the active version. Text cells that a spreadsheet could read as a formula are prefixed with a
 * single quote.
 *
 * <p>Disabled programs are counted apart from active ones because applicants can't apply to them. A
 * program with an active version is disabled if that version is, whatever its draft says.
 */
@Singleton
public final class QuestionBankCsvExporter {

  private static final String UTF8_BYTE_ORDER_MARK = Character.toString(0xFEFF);
  private static final String LIST_SEPARATOR = "; ";

  private static final ImmutableList<String> HEADERS =
      ImmutableList.of(
          "Admin name",
          "Question text",
          "Help text",
          "Admin description",
          "Question type",
          "Answer options",
          "Universal",
          "Status",
          "Programs",
          "Active programs",
          "Disabled programs",
          "Program names",
          "Last modified");

  private final DateConverter dateConverter;

  @Inject
  QuestionBankCsvExporter(DateConverter dateConverter) {
    this.dateConverter = checkNotNull(dateConverter);
  }

  /**
   * Returns the question bank as CSV text. It starts with a byte order mark so Excel reads
   * non-ASCII characters as UTF-8.
   */
  public String export(ActiveAndDraftQuestions questions) {
    StringWriter writer = new StringWriter();
    writer.write(UTF8_BYTE_ORDER_MARK);
    CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(HEADERS.toArray(new String[0])).get();

    try (CSVPrinter printer = new CSVPrinter(writer, format)) {
      for (String name :
          ImmutableSet.copyOf(questions.getQuestionNames()).stream().sorted().toList()) {
        Optional<QuestionDefinition> draft = questions.getDraftQuestionDefinition(name);
        Optional<QuestionDefinition> active = questions.getActiveQuestionDefinition(name);
        Optional<QuestionDefinition> newest = draft.isPresent() ? draft : active;
        if (newest.isEmpty()) {
          continue;
        }
        printer.printRecord(
            row(questions, name, newest.get(), draft.isPresent(), active.isPresent()));
      }
    } catch (IOException e) {
      throw new IllegalStateException("Could not write the question bank CSV", e);
    }
    return writer.toString();
  }

  private ImmutableList<String> row(
      ActiveAndDraftQuestions questions,
      String name,
      QuestionDefinition question,
      boolean hasDraft,
      boolean hasActive) {
    ReferencingPrograms references = questions.getReferencingPrograms(name);
    // Program admin name to whether the program is disabled. Active versions overwrite drafts.
    Map<String, Boolean> disabledByProgramName = new TreeMap<>();
    references
        .draftReferences()
        .forEach(
            preview ->
                disabledByProgramName.put(
                    preview.adminName(), preview.displayMode() == DisplayMode.DISABLED));
    references
        .activeReferences()
        .forEach(
            program ->
                disabledByProgramName.put(
                    program.adminName(), program.displayMode() == DisplayMode.DISABLED));
    long activeProgramCount =
        references.activeReferences().stream()
            .filter(program -> program.displayMode() != DisplayMode.DISABLED)
            .count();
    long disabledProgramCount =
        disabledByProgramName.values().stream().filter(isDisabled -> isDisabled).count();

    return ImmutableList.of(
        safe(question.getName()),
        safe(question.getQuestionText().getDefault()),
        question.getQuestionHelpText().isEmpty()
            ? ""
            : safe(question.getQuestionHelpText().getDefault()),
        safe(question.getDescription()),
        question.getQuestionType().getLabel(),
        safe(answerOptions(question)),
        question.isUniversal() ? "Yes" : "No",
        status(questions.getDeletionStatus(name), hasDraft, hasActive),
        String.valueOf(disabledByProgramName.size()),
        String.valueOf(activeProgramCount),
        String.valueOf(disabledProgramCount),
        safe(String.join(LIST_SEPARATOR, disabledByProgramName.keySet())),
        question.getLastModifiedTime().map(dateConverter::renderDateTimeDataOnly).orElse(""));
  }

  private static String answerOptions(QuestionDefinition question) {
    if (!(question instanceof MultiOptionQuestionDefinition multiOption)) {
      return "";
    }
    return multiOption
        .getDisplayableOptionsForLocaleOrDefault(LocalizedStrings.DEFAULT_LOCALE)
        .stream()
        .map(LocalizedQuestionOption::optionText)
        .collect(Collectors.joining(LIST_SEPARATOR));
  }

  private static String status(DeletionStatus deletionStatus, boolean hasDraft, boolean hasActive) {
    // Archiving a question creates a draft of it, so check for that before the draft.
    if (deletionStatus == DeletionStatus.PENDING_DELETION) {
      return "Archived";
    }
    if (hasDraft) {
      return hasActive ? "Active, with draft" : "Draft";
    }
    return "Active";
  }

  /**
   * Prefixes a single quote when the text starts with a character that Excel, Google Sheets or
   * LibreOffice would treat as the start of a formula.
   */
  static String safe(String text) {
    if (text.isEmpty()) {
      return text;
    }
    return switch (text.charAt(0)) {
      case '=', '+', '-', '@', '\t', '\r' -> "'" + text;
      default -> text;
    };
  }
}
