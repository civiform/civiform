package services.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.pdf.PdfArray;
import com.itextpdf.text.pdf.PdfDictionary;
import com.itextpdf.text.pdf.PdfName;
import com.itextpdf.text.pdf.PdfObject;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.PdfString;
import com.itextpdf.text.pdf.parser.ImageRenderInfo;
import com.itextpdf.text.pdf.parser.LocationTextExtractionStrategy;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import com.itextpdf.text.pdf.parser.TextExtractionStrategy;
import com.itextpdf.text.pdf.parser.TextRenderInfo;
import com.itextpdf.text.pdf.parser.Vector;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import models.ApplicantModel;
import models.ApplicationModel;
import models.LifecycleStage;
import models.ProgramModel;
import models.QuestionModel;
import org.apache.commons.lang3.StringUtils;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import repository.QuestionRepository;
import services.Path;
import services.applicant.ApplicantData;
import services.applicant.ApplicationScores;
import services.applications.PdfExporterService;
import services.program.BlockDefinition;
import services.program.ProgramDefinition;
import services.question.QuestionAnswerer;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionType;

@RunWith(JUnitParamsRunner.class)
public final class PdfExporterTest extends AbstractExporterTest {
  /** The horizontal position of unindented text in the PDF. */
  private static final float PAGE_LEFT_MARGIN = 36f;

  @Before
  public void createTestData() throws Exception {
    createFakeQuestions();
    createFakeProgram();
    createFakeApplications();
  }

  @Test
  public void exportApplication() throws IOException, DocumentException {
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String applicantName = "name-unavailable";
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationOne.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationOne, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();

    int pages = pdfReader.getNumberOfPages();
    for (int pageNum = 1; pageNum < pages; pageNum++) {
      textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, pageNum));
      assertFileUploadLink(
          pdfReader.getPageN(pageNum),
          0,
          "http://localhost:9000/applicants/"
              + applicationOne.getApplicant().id
              + "/files/my-file-key");
    }

    pdfReader.close();
    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    assertThat(textFromPDF).isNotNull();
    String programName = applicationOne.getProgram().getProgramDefinition().adminName();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);
    assertThat(linesFromPDF.get(2)).isEqualTo("Status: " + STATUS_VALUE);
    List<String> linesFromStaticString = Splitter.on("\n").splitToList(APPLICATION_ONE_STRING);
    for (int lineNum = 4; lineNum < linesFromPDF.size(); lineNum++) {
      assertThat(linesFromPDF.get(lineNum)).isEqualTo(linesFromStaticString.get(lineNum));
    }
  }

  @Test
  public void exportApplication_optionalFileUploadWithFile_asAdmin_singleFile()
      throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestion(
        applicantFive.getApplicantData(), answerPath, "my-file-key");

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    // The applicant for this application has a value for the name, so ensure that
    // it is reflected in the generated filename, and later, in the PDF contents.
    assertThat(applicationFive.getApplicant().getApplicantName().isPresent()).isTrue();
    String applicantName = applicationFive.getApplicant().getApplicantName().get();
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationFive.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ true, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();

    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    assertFileUploadLink(
        pdfReader.getPageN(1), 0, "http://localhost:9000/admin/applicant-files/my-file-key");

    pdfReader.close();
    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    assertThat(textFromPDF).isNotNull();
    String programName = applicationFive.getProgram().getProgramDefinition().adminName();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);
    List<String> linesFromStaticString =
        Splitter.on("\n").splitToList(APPLICATION_FIVE_STRING_SINGLE_FILE);

    for (int i = 3; i < linesFromPDF.size(); i++) {
      assertThat(linesFromPDF.get(i)).isEqualTo(linesFromStaticString.get(i));
    }
  }

  @Test
  public void exportApplication_optionalFileUploadWithFile_asAdmin()
      throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantFive.getApplicantData(),
        answerPath,
        ImmutableList.of("my-file-key-1", "my-file-key-2"));

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    // The applicant for this application has a value for the name, so ensure that
    // it is reflected in the generated filename, and later, in the PDF contents.
    assertThat(applicationFive.getApplicant().getApplicantName().isPresent()).isTrue();
    String applicantName = applicationFive.getApplicant().getApplicantName().get();
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationFive.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ true, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();

    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    PdfDictionary pdfDictionary = pdfReader.getPageN(1);
    assertFileUploadLink(
        pdfDictionary, 0, "http://localhost:9000/admin/applicant-files/my-file-key-1");
    assertFileUploadLink(
        pdfDictionary, 1, "http://localhost:9000/admin/applicant-files/my-file-key-2");

    pdfReader.close();
    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    assertThat(textFromPDF).isNotNull();
    String programName = applicationFive.getProgram().getProgramDefinition().adminName();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);
    List<String> linesFromStaticString = Splitter.on("\n").splitToList(APPLICATION_FIVE_STRING);

    for (int i = 3; i < linesFromPDF.size(); i++) {
      assertThat(linesFromPDF.get(i)).isEqualTo(linesFromStaticString.get(i));
    }
  }

  @Test
  public void
      exportApplication_optionalFileUploadWithFile_asApplicantUsesDifferentLinkWithSameContent_singleFile()
          throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestion(
        applicantFive.getApplicantData(), answerPath, "my-file-key");

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();

    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    assertFileUploadLink(
        pdfReader.getPageN(1),
        0,
        "http://localhost:9000/applicants/"
            + applicationFive.getApplicant().id
            + "/files/my-file-key");

    pdfReader.close();

    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    List<String> linesFromStaticString =
        Splitter.on("\n").splitToList(APPLICATION_FIVE_STRING_SINGLE_FILE);

    for (int i = 3; i < linesFromPDF.size(); i++) {
      assertThat(linesFromPDF.get(i)).isEqualTo(linesFromStaticString.get(i));
    }
  }

  @Test
  public void
      exportApplication_whenOriginalApplicantIdIsSet_fileLinksUseOriginalApplicantId_singleFile()
          throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestion(
        applicantFive.getApplicantData(), answerPath, "my-file-key");

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    long originalApplicantId = 99999L;
    applicationFive.setOriginalApplicantId(originalApplicantId);
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());

    assertFileUploadLink(
        pdfReader.getPageN(1),
        0,
        "http://localhost:9000/applicants/" + originalApplicantId + "/files/my-file-key");

    pdfReader.close();
  }

  @Test
  public void
      exportApplication_whenOriginalApplicantIdIsSet_fileLinksUseOriginalApplicantId_multipleFiles()
          throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantFive.getApplicantData(),
        answerPath,
        ImmutableList.of("my-file-key-1", "my-file-key-2"));

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    long originalApplicantId = 99999L;
    applicationFive.setOriginalApplicantId(originalApplicantId);
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());

    assertFileUploadLink(
        pdfReader.getPageN(1),
        0,
        "http://localhost:9000/applicants/" + originalApplicantId + "/files/my-file-key-1");
    assertFileUploadLink(
        pdfReader.getPageN(1),
        1,
        "http://localhost:9000/applicants/" + originalApplicantId + "/files/my-file-key-2");

    pdfReader.close();
  }

  @Test
  public void
      exportApplication_optionalFileUploadWithFile_asApplicantUsesDifferentLinkWithSameContent()
          throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    Path answerPath =
        fileQuestion
            .getQuestionDefinition()
            .getContextualizedPath(
                /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);

    QuestionAnswerer.answerFileQuestionWithMultipleUpload(
        applicantFive.getApplicantData(),
        answerPath,
        ImmutableList.of("my-file-key-1", "my-file-key-2"));

    applicantFive.save();
    applicationFive.setApplicantData(applicantFive.getApplicantData());
    applicationFive.save();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();
    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    assertFileUploadLink(
        pdfReader.getPageN(1),
        0,
        "http://localhost:9000/applicants/"
            + applicationFive.getApplicant().id
            + "/files/my-file-key-1");
    assertFileUploadLink(
        pdfReader.getPageN(1),
        1,
        "http://localhost:9000/applicants/"
            + applicationFive.getApplicant().id
            + "/files/my-file-key-2");

    pdfReader.close();

    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    List<String> linesFromStaticString = Splitter.on("\n").splitToList(APPLICATION_FIVE_STRING);

    for (int i = 3; i < linesFromPDF.size(); i++) {
      assertThat(linesFromPDF.get(i)).isEqualTo(linesFromStaticString.get(i));
    }
  }

  @Test
  public void exportApplication_optionalFileUploadWithoutFile()
      throws IOException, DocumentException {

    QuestionModel fileQuestion = testQuestionBank.fileUploadApplicantFile();

    createFakeProgramWithOptionalQuestion(fileQuestion);

    PdfExporter exporter = instanceOf(PdfExporter.class);

    assertThat(applicationFive.getApplicant().getApplicantName().isPresent()).isTrue();
    String applicantName = applicationFive.getApplicant().getApplicantName().get();
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationFive.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationFive, /* isAdmin= */ true, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();

    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));

    // Check for URL, annots is null if url is not present.
    PdfDictionary pdfDictionary = pdfReader.getPageN(1);
    PdfArray annots = pdfDictionary.getAsArray(PdfName.ANNOTS);
    assertThat(annots).isNull();

    pdfReader.close();
    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    assertThat(textFromPDF).isNotNull();
    String programName = applicationFive.getProgram().getProgramDefinition().adminName();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);

    List<String> linesFromStaticString =
        Splitter.on("\n").splitToList(APPLICATION_FIVE_WITHOUT_FILE_STRING);

    for (int i = 3; i < linesFromPDF.size(); i++) {
      assertThat(linesFromPDF.get(i)).isEqualTo(linesFromStaticString.get(i));
    }
  }

  @Test
  public void exportApplication_hiddenQuestionIncludedForAdmins()
      throws IOException, DocumentException {
    createFakeProgramWithVisibilityPredicate();

    PdfExporter exporter = instanceOf(PdfExporter.class);
    String applicantName = "name-unavailable";
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationSeven.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationSeven, /* isAdmin= */ true, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();
    String programName = applicationSeven.getProgram().getProgramDefinition().adminName();
    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    pdfReader.close();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());

    assertThat(textFromPDF).isNotNull();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);
    assertThat(textFromPDF).contains("Hidden Questions");
  }

  @Test
  @Parameters({"true", "false"})
  public void exportApplication_enumeratorWithInitialQuestion_omitsInitialQuestion(boolean isAdmin)
      throws IOException, DocumentException {
    ProgramModel program = createFakeProgramWithEnumeratorAndInitialQuestion();
    QuestionDefinition enumerator =
        testQuestionBank
            .enumeratorWithInitialQuestionApplicantHouseholdMembers()
            .getQuestionDefinition();
    QuestionModel initialQuestion =
        instanceOf(QuestionRepository.class)
            .lookupQuestionSync(enumerator.getEnumeratorInitialQuestionId().orElseThrow())
            .orElseThrow();
    ApplicantModel applicant = resourceCreator.insertApplicantWithAccount();
    Path enumeratorPath = ApplicantData.APPLICANT_PATH.join(enumerator.getQuestionPathSegment());
    QuestionAnswerer.answerEnumeratorQuestion(
        applicant.getApplicantData(), enumeratorPath, ImmutableList.of("Sarah Brown"));
    QuestionAnswerer.answerTextQuestion(
        applicant.getApplicantData(),
        enumeratorPath
            .atIndex(0)
            .join(initialQuestion.getQuestionDefinition().getQuestionPathSegment()),
        "Sarah Brown ");
    applicant.save();
    ApplicationModel application = new ApplicationModel(applicant, program, LifecycleStage.ACTIVE);
    application.setApplicantData(applicant.getApplicantData());
    application.save();

    String pdfText =
        extractAllPdfText(
            instanceOf(PdfExporter.class)
                .exportApplication(application, isAdmin, /* includeScores= */ false));

    // The initial question's answers are shown under the enumerator, so only the enumerator is
    // listed, with a single "Answered on" date.
    // We don't care about the Submit time for this test, it just serves to
    // show we're checking all the questions.
    assertThat(pdfText)
        .endsWith(
            """
            Submit Time: Application submitted without submission time marked.
            \s
            applicant household members
            Sarah Brown
            Answered on : 1969-12-31\
            """);
  }

  @Test
  public void exportApplication_eligibilityShowsForAdmins() throws IOException, DocumentException {
    createFakeProgramWithEligibilityPredicateAndThreeApplications();

    PdfExporter exporter = instanceOf(PdfExporter.class);

    String applicantName = "name-unavailable";
    String applicantNameWithApplicationId =
        String.format("%s (%d)", applicantName, applicationTwo.id);
    PdfExporter.InMemoryPdf result =
        exporter.exportApplication(
            applicationTwo, /* isAdmin= */ false, /* includeScores= */ false);
    PdfReader pdfReader = new PdfReader(result.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();
    textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, 1));
    pdfReader.close();
    assertThat(textFromPDF).isNotNull();
    List<String> linesFromPDF = Splitter.on('\n').splitToList(textFromPDF.toString());
    String programName = applicationTwo.getProgram().getProgramDefinition().adminName();
    assertThat(linesFromPDF.get(0)).isEqualTo(applicantNameWithApplicationId);
    assertThat(linesFromPDF.get(1)).isEqualTo("Program Name : " + programName);
    assertThat(textFromPDF).doesNotContain("Meets eligibility");
    PdfExporter.InMemoryPdf resultWithEligibility =
        exporter.exportApplication(applicationTwo, /* isAdmin= */ true, /* includeScores= */ false);
    PdfReader pdfReaderTwo = new PdfReader(resultWithEligibility.getByteArray());
    StringBuilder textFromPDFTwo = new StringBuilder();
    textFromPDFTwo.append(PdfTextExtractor.getTextFromPage(pdfReaderTwo, 1));
    pdfReaderTwo.close();
    assertThat(textFromPDFTwo).isNotNull();
    List<String> linesFromPDFTwo = Splitter.on('\n').splitToList(textFromPDFTwo.toString());
    assertThat(linesFromPDFTwo.get(1)).isEqualTo("Program Name : " + programName);
    assertThat(textFromPDFTwo).contains("Meets eligibility");
  }

  private void addScoreMetadataToApplicationOne(
      double total, double dropdownScore, List<Double> checkboxScores) {
    ApplicantData data = applicationOne.getApplicantData();
    data.putDouble(
        ApplicantData.scorePath(sampleQuestionPath(QuestionType.DROPDOWN)), dropdownScore);
    data.putArray(
        ApplicantData.scoresPath(sampleQuestionPath(QuestionType.CHECKBOX)), checkboxScores);
    data.putDouble(ApplicationScores.TOTAL_SCORE_PATH, total);
    applicationOne.setApplicantData(data);
    applicationOne.save();
  }

  private Path sampleQuestionPath(QuestionType questionType) {
    return testQuestionBank
        .getSampleQuestionsForAllTypes()
        .get(questionType)
        .getQuestionDefinition()
        .getContextualizedPath(
            /* repeatedEntity= */ Optional.empty(), ApplicantData.APPLICANT_PATH);
  }

  private String extractAllPdfText(PdfExporter.InMemoryPdf pdf) throws IOException {
    PdfReader pdfReader = new PdfReader(pdf.getByteArray());
    StringBuilder textFromPDF = new StringBuilder();
    for (int pageNum = 1; pageNum <= pdfReader.getNumberOfPages(); pageNum++) {
      textFromPDF.append(PdfTextExtractor.getTextFromPage(pdfReader, pageNum));
    }
    pdfReader.close();
    return textFromPDF.toString();
  }

  @Test
  public void exportApplication_withScores_asAdmin_rendersTotalAndQuestionAndPerAnswerScores()
      throws IOException, DocumentException {
    // applicationOne answered the sample dropdown (option 2) and checkbox (options 1 and 2).
    // Whole and fractional values both render without trailing zeros.
    List<Double> checkboxScores = new ArrayList<>();
    checkboxScores.add(2.25);
    checkboxScores.add(null);
    addScoreMetadataToApplicationOne(/* total= */ 7.25, /* dropdownScore= */ 5.0, checkboxScores);
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ true));

    assertThat(text).contains("Total Calculated Score: 7.25");
    // Scores render inline with the option text they belong to.
    assertThat(text).contains("Question Score: 5");
    assertThat(text).doesNotContain("Score: 5.0");
    assertThat(text).contains("Toaster (Score: 2.25)");
    // The unscored checkbox selection renders its line without a score suffix.
    assertThat(text).contains("Pepper Grinder");
    assertThat(text).doesNotContain("Pepper Grinder (Score");
  }

  @Test
  public void exportApplication_withScores_zeroTotal_rendersZero()
      throws IOException, DocumentException {
    ApplicantData data = applicationOne.getApplicantData();
    data.putDouble(ApplicationScores.TOTAL_SCORE_PATH, 0.0);
    applicationOne.setApplicantData(data);
    applicationOne.save();
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ true));

    assertThat(text).contains("Total Calculated Score: 0");
  }

  @Test
  public void exportApplication_withScores_includeScoresFalse_noScoreText()
      throws IOException, DocumentException {
    List<Double> checkboxScores = new ArrayList<>();
    checkboxScores.add(2.25);
    checkboxScores.add(null);
    addScoreMetadataToApplicationOne(/* total= */ 7.25, /* dropdownScore= */ 5.0, checkboxScores);
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ false));

    assertThat(text).doesNotContain("Total Calculated Score");
    assertThat(text).doesNotContain("Score:");
  }

  @Test
  public void exportApplication_applicationWithoutScoreMetadata_noScoreText()
      throws IOException, DocumentException {
    // An application predating scoring (or from a non-scoring program) has no total_score.
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ true));

    assertThat(text).doesNotContain("Total Calculated Score");
    assertThat(text).doesNotContain("Score:");
  }

  @Test
  public void exportApplication_checkboxScoreLengthMismatch_rendersAnswerWithoutScores()
      throws IOException, DocumentException {
    // Two selections but only one score entry: corrupt metadata renders without checkbox scores.
    List<Double> mismatchedScores = new ArrayList<>();
    mismatchedScores.add(2.25);
    addScoreMetadataToApplicationOne(/* total= */ 7.25, /* dropdownScore= */ 5.0, mismatchedScores);
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ true));

    assertThat(text).contains("Total Calculated Score: 7.25");
    // The intact single-select score still renders; the corrupt checkbox metadata does not.
    assertThat(text).contains("Question Score: 5");
    assertThat(text).doesNotContain("(Score: 2.25)");
  }

  @Test
  public void exportApplication_noScoredCheckboxOptions_noQuestionScore()
      throws IOException, DocumentException {
    List<Double> checkboxScores = new ArrayList<>();
    checkboxScores.add(null);
    checkboxScores.add(null);
    addScoreMetadataToApplicationOne(/* total= */ 5, /* dropdownScore= */ 5.0, checkboxScores);
    PdfExporter exporter = instanceOf(PdfExporter.class);

    String text =
        extractAllPdfText(
            exporter.exportApplication(
                applicationOne, /* isAdmin= */ true, /* includeScores= */ true));

    assertThat(text).contains("Total Calculated Score: 5");
    // Dropdown question has Question Score but checkbox question does not
    assertThat(text).contains("Question Score: 5");
    assertThat(StringUtils.countMatches(text, "Question Score")).isEqualTo(1);
  }

  @Test
  public void exportProgram_hasMainProgramInfo() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef = fakeProgram.getProgramDefinition();
    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    List<String> linesFromPdf = getPdfLines(result);
    assertThat(linesFromPdf).isNotEmpty();
    assertThat(linesFromPdf.get(0)).isEqualTo(programDef.localizedName().getDefault());
    assertThat(linesFromPdf.get(1)).isEqualTo("Admin name: " + programDef.adminName());
    assertThat(linesFromPdf.get(2))
        .isEqualTo("Admin description: " + programDef.adminDescription());
    assertThat(linesFromPdf.get(3))
        .contains(
            "Admin short description: " + programDef.localizedShortDescription().getDefault());
    assertThat(linesFromPdf.get(4))
        .isEqualTo("Admin long description: " + programDef.localizedDescription().getDefault());
    assertThat(linesFromPdf.get(5)).contains("Time of export:");
    assertThat(linesFromPdf.get(6)).isEqualTo("Origin of export: http://localhost:9000");
    assertThat(linesFromPdf.get(7)).isEqualTo(" ");
    assertThat(linesFromPdf.get(8)).isEqualTo("Application steps");
    String step1 =
        programDef.applicationSteps().get(0).getTitle().getDefault()
            + " : "
            + programDef.applicationSteps().get(0).getDescription().getDefault();
    String step2 =
        programDef.applicationSteps().get(1).getTitle().getDefault()
            + " : "
            + programDef.applicationSteps().get(1).getDescription().getDefault();
    assertThat(linesFromPdf.get(9)).isEqualTo(step1);
    assertThat(linesFromPdf.get(10)).isEqualTo(step2);
    assertThat(linesFromPdf.get(11)).isEqualTo(" ");
    assertThat(linesFromPdf.get(12)).isEqualTo("Application confirmation message");
    assertThat(linesFromPdf.get(13))
        .isEqualTo(programDef.localizedConfirmationMessage().getDefault());
    assertThat(linesFromPdf.get(15)).isEqualTo("Statuses");
    assertThat(linesFromPdf.get(17)).isEqualTo("(Default status)");
    assertThat(linesFromPdf.get(18)).isEqualTo("Pending");
    assertThat(linesFromPdf.get(19)).isEqualTo("We are reviewing your application!");
    assertThat(linesFromPdf.get(21)).isEqualTo("approved");
    assertThat(linesFromPdf.get(22)).isEqualTo("You are approved");
  }

  @Test
  public void exportProgram_hasBlocksAndQuestions() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef = fakeProgram.getProgramDefinition();

    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    String pdfText = getPdfText(result);
    // For every block (which is every question, since our fake program creates one block per
    // question): Verify the PDF has the block name, question text, question help text, admin name,
    // admin description, and question type.
    for (int i = 0; i < fakeQuestions.size(); i++) {
      BlockDefinition block = programDef.blockDefinitions().get(i);
      QuestionDefinition questionDefinition = fakeQuestions.get(i).getQuestionDefinition();
      pdfText = assertContainsThenCrop(pdfText, "Screen " + (i + 1));
      pdfText = assertContainsThenCrop(pdfText, questionDefinition.getQuestionText().getDefault());
      if (!questionDefinition.getQuestionHelpText().isEmpty()) {
        pdfText =
            assertContainsThenCrop(pdfText, questionDefinition.getQuestionHelpText().getDefault());
      }
      pdfText =
          assertContainsThenCrop(
              pdfText,
              block.programQuestionDefinitions().stream()
                      .filter(pqd -> pqd.id() == questionDefinition.getId())
                      .findFirst()
                      .get()
                      .optional()
                  ? "Optional Question"
                  : "Required Question");
      pdfText = assertContainsThenCrop(pdfText, "Admin name: " + questionDefinition.getName());
      pdfText =
          assertContainsThenCrop(
              pdfText, "Admin description: " + questionDefinition.getDescription());
      pdfText =
          assertContainsThenCrop(
              pdfText,
              "Question type: "
                  + fakeQuestions.get(i).getQuestionDefinition().getQuestionType().name());
    }
  }

  /**
   * Asserts that {@code expected} is contained in {@code actual}, then crops {@code actual} to just
   * be the substring after the first occurrence of {@code expected}.
   *
   * <p>This is used for asserting program info is in the PDF in the right order. Because the
   * program info is split across multiple pages and then concatenated together, there may be extra
   * spaces within the PDF string and we can't assert that lines are exactly equal to particular
   * values. Instead, we can only assert that all the information is in the PDF in the right order.
   */
  private String assertContainsThenCrop(String actual, String expected) {
    assertThat(actual).contains(expected);
    return actual.substring(actual.indexOf(expected) + expected.length());
  }

  @Test
  public void exportProgram_hasQuestionOptions() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef = fakeProgram.getProgramDefinition();

    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    String pdfText = getPdfText(result);

    // Dropdown options
    assertThat(pdfText).contains("- Chocolate");
    assertThat(pdfText).contains("- Strawberry");
    assertThat(pdfText).contains("- Vanilla");
    assertThat(pdfText).contains("- Coffee");

    // Checkbox options
    assertThat(pdfText).contains("- Toaster");
    assertThat(pdfText).contains("- Pepper Grinder");
    assertThat(pdfText).contains("- Garlic Press");

    // Radio button options
    assertThat(pdfText).contains("- Winter");
    assertThat(pdfText).contains("- Spring");
    assertThat(pdfText).contains("- Summer");
    assertThat(pdfText).contains("- Fall");
  }

  @Test
  public void exportProgram_hasEligibilityPredicate() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef =
        createFakeProgramWithEligibilityPredicateAndThreeApplications().getProgramDefinition();

    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    String pdfText = getPdfText(result);
    assertThat(pdfText)
        .contains(
            "Applicant is eligible if \"applicant favorite color\" text is equal to \"blue\"");
  }

  @Test
  public void exportProgram_hasVisibilityPredicate() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef =
        createFakeProgramWithVisibilityPredicate().getProgramDefinition();

    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    String pdfText = getPdfText(result);
    assertThat(pdfText)
        .contains("Screen 2 is hidden if \"applicant favorite color\" text is equal to \"red\"");
  }

  @Test
  public void exportProgram_nestedEnumeratorQuestionsShown() throws IOException {
    PdfExporterService service = instanceOf(PdfExporterService.class);
    ProgramDefinition programDef =
        createFakeProgramWithEnumeratorAndAnswerQuestions().getProgramDefinition();

    PdfExporter.InMemoryPdf result =
        service.generateProgramPreviewPdf(programDef, getFakeQuestionDefinitions());

    String pdfText = getPdfText(result);
    // Enumerators without an initial question keep their answer placeholder.
    assertThat(pdfText)
        .contains(
            """
            Question type: ENUMERATOR
            [                     ]
            """);
    assertThat(pdfText).contains("What is the $this's name?");
    assertThat(pdfText).contains("household members name");
    assertThat(pdfText).contains("What are the $this's jobs?");
    assertThat(pdfText).contains("household members jobs");
    assertThat(pdfText).contains("How many days has $this.parent worked at $this?");
    assertThat(pdfText).contains("household members days worked");
  }

  /**
   * Compares the enumerator's block as one continuous section of the document, so text missing from
   * the expected value is checked as well.
   *
   * <ul>
   *   <li>The enumerator has no "[ ]" answer placeholder.
   *   <li>The initial question's text and help text ("What is your name?" and "This is sample
   *       initial question help text.") are omitted.
   *   <li>The initial question is labeled "Initial Question" rather than "Required Question".
   *   <li>The initial question is indented one level under the enumerator.
   * </ul>
   */
  @Test
  public void exportProgram_enumeratorWithInitialQuestion() throws IOException {
    PdfExporter.InMemoryPdf result =
        instanceOf(PdfExporterService.class)
            .generateProgramPreviewPdf(
                createFakeProgramWithEnumeratorAndInitialQuestion().getProgramDefinition(),
                getFakeQuestionDefinitions());

    assertThat(getPdfTextWithIndentation(result))
        .contains(
            """
            Who are your household members?
            This is sample enumerator help text.
            Required Question
            Admin name: applicant household members
            Admin description: The applicant's household members
            Question type: ENUMERATOR
            \s
              Initial Question
              Admin name: applicant's household member's name
              Admin description: The household member's name
              Question type: TEXT
              [                     ]
            """);
  }

  /**
   * Returns the PDF as a text string.
   *
   * <ul>
   *   <li>Indentation is represented as 2 spaces.
   *   <li>>Blank lines are represented as a single space.
   * </ul>
   */
  private static String getPdfTextWithIndentation(PdfExporter.InMemoryPdf pdf) throws IOException {
    return getPdfText(pdf, IndentationPreservingStrategy::new);
  }

  public static List<String> getPdfLines(PdfExporter.InMemoryPdf pdf) throws IOException {
    return Splitter.on('\n').splitToList(getPdfText(pdf));
  }

  /**
   * Returns the PDF as a text string.
   *
   * <ul>
   *   <li>Indentation is removed.
   *   <li>>Blank lines are represented as a single space.
   * </ul>
   */
  private static String getPdfText(PdfExporter.InMemoryPdf pdf) throws IOException {
    return getPdfText(pdf, LocationTextExtractionStrategy::new);
  }

  private static String getPdfText(
      PdfExporter.InMemoryPdf pdf, Supplier<TextExtractionStrategy> strategy) throws IOException {
    PdfReader pdfReader = new PdfReader(pdf.getByteArray());
    StringBuilder textFromPdf = new StringBuilder();
    int pages = pdfReader.getNumberOfPages();
    for (int pageNum = 1; pageNum <= pages; pageNum++) {
      textFromPdf.append(PdfTextExtractor.getTextFromPage(pdfReader, pageNum, strategy.get()));
    }
    pdfReader.close();
    return textFromPdf.toString();
  }

  /** Extracts a page's text, with two leading spaces per level of indentation. */
  private static final class IndentationPreservingStrategy implements TextExtractionStrategy {
    // X & Y Coordinate indicators.
    private static final int X_COORD = Vector.I1;
    private static final int Y_COORD = Vector.I2;

    private final StringBuilder text = new StringBuilder();
    private float lastY = Float.NaN;

    @Override
    public void renderText(TextRenderInfo renderInfo) {
      Vector start = renderInfo.getBaseline().getStartPoint();
      // Pieces of text at the same height are on the same line, like a list symbol and item.
      if (start.get(Y_COORD) != lastY) {
        lastY = start.get(Y_COORD);
        int level = Math.round((start.get(X_COORD) - PAGE_LEFT_MARGIN) / 25f);
        text.append('\n').append("  ".repeat(level));
      }
      text.append(renderInfo.getText());
    }

    @Override
    public String getResultantText() {
      return text.toString();
    }

    @Override
    public void beginTextBlock() {}

    @Override
    public void endTextBlock() {}

    @Override
    public void renderImage(ImageRenderInfo renderInfo) {}
  }

  private static void assertFileUploadLink(
      PdfDictionary pdfDictionary, int index, String expectedLink) {
    PdfArray annots = pdfDictionary.getAsArray(PdfName.ANNOTS);
    PdfObject current = annots.getPdfObject(index);
    PdfDictionary currentPdfDictionary = (PdfDictionary) PdfReader.getPdfObject(current);
    assertThat(currentPdfDictionary.get(PdfName.SUBTYPE)).isEqualTo(PdfName.LINK);
    PdfDictionary AnnotationAction = currentPdfDictionary.getAsDict(PdfName.A);
    assertThat(AnnotationAction.get(PdfName.S)).isEqualTo(PdfName.URI);
    PdfString link = AnnotationAction.getAsString(PdfName.URI);
    assertThat(link.toString()).isEqualTo(expectedLink);
  }

  public static final String APPLICATION_FIVE_WITHOUT_FILE_STRING =
      """
      Optional.empty (558)
      Program Name : Fake Optional Question Program
      Status: none
      Submit Time: 2021/12/31 at 4:00 PM PST
      \s
      applicant name
      Example Five
      Answered on : 1969-12-31
      applicant file
      -- NO FILE SELECTED --
      Answered on : 1969-12-31
      """;

  public static final String APPLICATION_FIVE_STRING_SINGLE_FILE =
      """
      Optional.empty (558)
      Program Name : Fake Optional Question Program
      Status: none
      Submit Time: 2021/12/31 at 4:00 PM PST
      \s
      applicant name
      Example Five
      Answered on : 1969-12-31
      applicant file
      -- my-file-key UPLOADED (click to download) --
      Answered on : 1969-12-31
      """;

  public static final String APPLICATION_FIVE_STRING =
      """
      Optional.empty (558)
      Program Name : Fake Optional Question Program
      Status: none
      Submit Time: 2021/12/31 at 4:00 PM PST
      \s
      applicant name
      Example Five
      Answered on : 1969-12-31
      applicant file
      my-file-key-1
      my-file-key-2
      Answered on : 1969-12-31
      """;

  public static final String APPLICATION_ONE_STRING =
      """
      Optional.empty (48)
      Program Name : Fake Program
      Status: \
      %s
      Submit Time: 2021/12/31 at 4:00 PM PST
      \s
      applicant address
      street st
      apt 100
      city, AB 54321
      Answered on : 1969-12-31
      applicant birth date
      01/01/1980
      Answered on : 1969-12-31
      applicant email address
      one@example.com
      Answered on : 1969-12-31
      applicant favorite color
      Some Value " containing ,,, special characters
      Answered on : 1969-12-31
      applicant favorite season
      Winter
      Answered on : 1969-12-31
      applicant file
      -- my-file-key UPLOADED (click to download) --
      Answered on : 1969-12-31
      applicant has a dog
      Yes
      Answered on : 1969-12-31
      applicant household members
      item1
      item2
      Answered on : 1969-12-31
      applicant ice cream
      Strawberry
      Answered on : 1969-12-31
      applicant id
      012
      Answered on : 1969-12-31
      applicant monthly income
      1234.56
      Answered on : 1969-12-31
      applicant name
      Alice M Appleton Jr
      Answered on : 1969-12-31
      applicant phone
      +1 615-757-1010
      Answered on : 1969-12-31
      kitchen tools
      Toaster
      Pepper Grinder
      Answered on : 1969-12-31
      number of items applicant can juggle
      123456
      Answered on : 1969-12-31
      """
          .formatted(STATUS_VALUE);
}
