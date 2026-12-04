package views.admin.programs;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders the application view fragments under {@code admin/programs/fragments/} ({@code
 * ApplicationBlockCard.html}, {@code LegacyModal.html}, {@code ApplicationNoteModal.html}, {@code
 * ApplicationStatusModal.html}) with thymeleaf-testing and compares the result against the expected
 * markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code
 * test/resources/thymeleaf/admin/programs/programApplicationFragments/}: it declares the fragment
 * call, the context it needs, and the markup the fragment is expected to produce.
 */
public final class ProgramApplicationFragmentsTest {

  private static final String DIR = "admin/programs/programApplicationFragments/";

  /** A screen with a plain text answer. */
  @Test
  public void blockCard_textAnswerWithoutEligibility() {
    ThymeleafFragmentTester.run(DIR + "blockCardTextAnswer.thtest");
  }

  /** Multiple-file and single-file answers. */
  @Test
  public void blockCard_multipleAndSingleFileAnswers() {
    ThymeleafFragmentTester.run(DIR + "blockCardFileAnswers.thtest");
  }

  @Test
  public void answer_eligibilityMet() {
    ThymeleafFragmentTester.run(DIR + "answerEligibilityMet.thtest");
  }

  @Test
  public void answer_eligibilityNotMet() {
    ThymeleafFragmentTester.run(DIR + "answerEligibilityNotMet.thtest");
  }

  /** Modal shell capped at tablet-lg width, with the close button last. */
  @Test
  public void modal_shellWithContentFragmentAndCloseButton() {
    ThymeleafFragmentTester.run(DIR + "legacyModalShell.thtest");
  }

  /** Note form with no note yet. */
  @Test
  public void noteForm_withoutExistingNote() {
    ThymeleafFragmentTester.run(DIR + "noteFormEmpty.thtest");
  }

  /** Note form with an existing note. */
  @Test
  public void noteForm_withExistingNote() {
    ThymeleafFragmentTester.run(DIR + "noteFormWithNote.thtest");
  }

  /** Status form when the status has no email body configured. */
  @Test
  public void statusUpdateForm_noEmailContentForStatus() {
    ThymeleafFragmentTester.run(DIR + "statusFormNoEmailContent.thtest");
  }

  /** Status form when the applicant has no email. */
  @Test
  public void statusUpdateForm_applicantWithoutEmail() {
    ThymeleafFragmentTester.run(DIR + "statusFormNoApplicantEmail.thtest");
  }

  /** Status form with the notify checkbox shown. */
  @Test
  public void statusUpdateForm_notifyApplicant() {
    ThymeleafFragmentTester.run(DIR + "statusFormNotify.thtest");
  }
}
