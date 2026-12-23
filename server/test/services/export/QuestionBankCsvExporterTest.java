package services.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Optional;
import models.QuestionModel;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.junit.Before;
import org.junit.Test;
import repository.ResetPostgres;
import repository.VersionRepository;
import services.LocalizedStrings;
import services.question.ActiveAndDraftQuestions;
import services.question.QuestionOption;
import services.question.types.MultiOptionQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition.MultiOptionQuestionType;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.TextQuestionDefinition;
import support.ProgramBuilder;

public final class QuestionBankCsvExporterTest extends ResetPostgres {

  private VersionRepository versionRepository;
  private QuestionBankCsvExporter exporter;

  @Before
  public void setUp() {
    versionRepository = instanceOf(VersionRepository.class);
    exporter = instanceOf(QuestionBankCsvExporter.class);
  }

  @Test
  public void export_withNoQuestions_hasOnlyHeaderRow() throws IOException {
    List<CSVRecord> records = export();

    assertThat(records).isEmpty();
  }

  @Test
  public void export_writesQuestionDetails() throws IOException {
    QuestionModel question = textQuestion("applicant-name", "What is your name?", "As on your ID");
    versionRepository.getActiveVersion().addQuestion(question).save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Admin name")).isEqualTo("applicant-name");
    assertThat(record.get("Question text")).isEqualTo("What is your name?");
    assertThat(record.get("Help text")).isEqualTo("As on your ID");
    assertThat(record.get("Admin description")).isEqualTo("a description");
    assertThat(record.get("Question type")).isEqualTo("Text");
    assertThat(record.get("Universal")).isEqualTo("No");
    assertThat(record.get("Status")).isEqualTo("Active");
    assertThat(record.get("Programs")).isEqualTo("0");
    assertThat(record.get("Active programs")).isEqualTo("0");
  }

  @Test
  public void export_sortsRowsByAdminName() throws IOException {
    versionRepository
        .getActiveVersion()
        .addQuestion(textQuestion("b-question", "B", ""))
        .addQuestion(textQuestion("a-question", "A", ""))
        .save();

    assertThat(export())
        .extracting(record -> record.get("Admin name"))
        .containsExactly("a-question", "b-question");
  }

  @Test
  public void export_listsAnswerOptionsOfMultiOptionQuestions() throws IOException {
    QuestionModel dropdown =
        new QuestionModel(
            new MultiOptionQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName("flavor")
                    .setDescription("")
                    .setQuestionText(LocalizedStrings.withDefaultValue("Flavor?"))
                    .setQuestionHelpText(LocalizedStrings.empty())
                    .build(),
                ImmutableList.of(
                    QuestionOption.create(
                        1L, 1L, "vanilla", LocalizedStrings.withDefaultValue("Vanilla")),
                    QuestionOption.create(
                        2L, 2L, "mint", LocalizedStrings.withDefaultValue("Mint"))),
                MultiOptionQuestionType.DROPDOWN));
    dropdown.save();
    versionRepository.getActiveVersion().addQuestion(dropdown).save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Answer options")).isEqualTo("Vanilla; Mint");
  }

  @Test
  public void export_withHiddenAnswerOption_listsOnlyDisplayedOptions() throws IOException {
    QuestionModel yesNo =
        new QuestionModel(
            new MultiOptionQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName("has-pets")
                    .setDescription("")
                    .setQuestionText(LocalizedStrings.withDefaultValue("Do you have pets?"))
                    .setQuestionHelpText(LocalizedStrings.empty())
                    .build(),
                ImmutableList.of(
                    QuestionOption.create(
                        1L,
                        1L,
                        "yes",
                        LocalizedStrings.withDefaultValue("Yes"),
                        /* displayInAnswerOptions= */ Optional.of(true)),
                    QuestionOption.create(
                        0L,
                        2L,
                        "no",
                        LocalizedStrings.withDefaultValue("No"),
                        /* displayInAnswerOptions= */ Optional.of(true)),
                    QuestionOption.create(
                        2L,
                        3L,
                        "not-sure",
                        LocalizedStrings.withDefaultValue("Not sure"),
                        /* displayInAnswerOptions= */ Optional.of(false))),
                MultiOptionQuestionType.YES_NO));
    yesNo.save();
    versionRepository.getActiveVersion().addQuestion(yesNo).save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Answer options")).isEqualTo("Yes; No");
  }

  @Test
  public void export_countsProgramsAndActivePrograms() throws IOException {
    QuestionModel question = textQuestion("shared", "Shared?", "");
    ProgramBuilder.newActiveProgram("active-program")
        .withBlock("Screen 1")
        .withRequiredQuestion(question)
        .build();
    versionRepository.getActiveVersion().addQuestion(question).save();
    ProgramBuilder.newDraftProgram("draft-program")
        .withBlock("Screen 1")
        .withRequiredQuestion(question)
        .build();
    versionRepository.getDraftVersionOrCreate().addQuestion(question).save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Programs")).isEqualTo("2");
    assertThat(record.get("Active programs")).isEqualTo("1");
    assertThat(record.get("Program names")).isEqualTo("active-program; draft-program");
  }

  @Test
  public void export_countsAProgramOnceWhenInActiveAndDraftVersions() throws IOException {
    QuestionModel question = textQuestion("shared", "Shared?", "");
    ProgramBuilder.newActiveProgram("same-program")
        .withBlock("Screen 1")
        .withRequiredQuestion(question)
        .build();
    ProgramBuilder.newDraftProgram("same-program")
        .withBlock("Screen 1")
        .withRequiredQuestion(question)
        .build();
    versionRepository.getActiveVersion().addQuestion(question).save();
    versionRepository.getDraftVersionOrCreate().addQuestion(question).save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Programs")).isEqualTo("1");
    assertThat(record.get("Active programs")).isEqualTo("1");
  }

  @Test
  public void export_usesDraftTextAndMarksActiveQuestionWithDraft() throws IOException {
    versionRepository.getActiveVersion().addQuestion(textQuestion("edited", "Old text", "")).save();
    versionRepository
        .getDraftVersionOrCreate()
        .addQuestion(textQuestion("edited", "New text", ""))
        .save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Question text")).isEqualTo("New text");
    assertThat(record.get("Status")).isEqualTo("Active, with draft");
  }

  @Test
  public void export_marksDraftOnlyQuestion() throws IOException {
    versionRepository
        .getDraftVersionOrCreate()
        .addQuestion(textQuestion("new-question", "New?", ""))
        .save();

    assertThat(export().get(0).get("Status")).isEqualTo("Draft");
  }

  @Test
  public void export_prefixesTextThatSpreadsheetsReadAsFormulas() throws IOException {
    versionRepository
        .getActiveVersion()
        .addQuestion(textQuestion("formula", "=HYPERLINK(\"http://example.com\")", "+1 help"))
        .save();

    CSVRecord record = export().get(0);

    assertThat(record.get("Question text")).isEqualTo("'=HYPERLINK(\"http://example.com\")");
    assertThat(record.get("Help text")).isEqualTo("'+1 help");
  }

  @Test
  public void export_startsWithByteOrderMarkSoExcelReadsUtf8() {
    versionRepository
        .getActiveVersion()
        .addQuestion(textQuestion("accents", "¿Cuál es su nombre?", ""))
        .save();

    String csv =
        exporter.export(ActiveAndDraftQuestions.buildFromCurrentVersions(versionRepository));

    assertThat(csv).startsWith(Character.toString(0xFEFF) + "Admin name");
    assertThat(csv).contains("¿Cuál es su nombre?");
  }

  private List<CSVRecord> export() throws IOException {
    String csv =
        exporter.export(ActiveAndDraftQuestions.buildFromCurrentVersions(versionRepository));
    return CSVFormat.DEFAULT
        .builder()
        .setHeader()
        .setSkipHeaderRecord(true)
        .get()
        .parse(new StringReader(csv.substring(1)))
        .getRecords();
  }

  private static QuestionModel textQuestion(String name, String text, String helpText) {
    QuestionModel question =
        new QuestionModel(
            new TextQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName(name)
                    .setDescription("a description")
                    .setQuestionText(LocalizedStrings.withDefaultValue(text))
                    .setQuestionHelpText(
                        helpText.isEmpty()
                            ? LocalizedStrings.empty()
                            : LocalizedStrings.withDefaultValue(helpText))
                    .build()));
    question.save();
    return question;
  }
}
