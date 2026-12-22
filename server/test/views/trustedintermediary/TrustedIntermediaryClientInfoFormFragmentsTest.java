package views.trustedintermediary;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders the fragments of {@code trustedintermediary/fragments/ClientInfoForm.html}, shared by the
 * add client and edit client pages, with thymeleaf-testing and compares the result against the
 * expected USWDS markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code
 * test/resources/thymeleaf/trustedintermediary/clientInfoForm/}.
 */
public final class TrustedIntermediaryClientInfoFormFragmentsTest {

  private static final String DIR = "trustedintermediary/clientInfoForm/";

  @Test
  public void inputField_required_showsIndicatorAndSetsRequired() {
    ThymeleafFragmentTester.run(DIR + "inputFieldRequired.thtest");
  }

  @Test
  public void inputField_withErrors_outlinesInputAndListsErrors() {
    ThymeleafFragmentTester.run(DIR + "inputFieldErrors.thtest");
  }

  /**
   * dobField with errors: HTML required on each memorable-date part, aria-describedby to
   * date-of-birth-errors, aria-invalid on outlined parts, and fieldErrors below the fieldset.
   */
  @Test
  public void clientInfoFormDob_withErrors_setsRequiredAndAssociatesFieldErrors() {
    ThymeleafFragmentTester.run(DIR + "dobFieldErrors.thtest");
  }

  @Test
  public void inputField_withInputmodeAndPlaceholder_rendersBothAttributes() {
    ThymeleafFragmentTester.run(DIR + "inputFieldPhone.thtest");
  }

  @Test
  public void inputField_withTooltip_addsTooltipButtonNextToLabel() {
    ThymeleafFragmentTester.run(DIR + "inputFieldTooltip.thtest");
  }

  @Test
  public void textareaField_rendersValueAsEscapedText() {
    ThymeleafFragmentTester.run(DIR + "textareaField.thtest");
  }

  @Test
  public void nameSuffixSelect_selectsStoredSuffix() {
    ThymeleafFragmentTester.run(DIR + "nameSuffixSelected.thtest");
  }

  @Test
  public void nameSuffixSelect_withoutSuffix_selectsHiddenPlaceholder() {
    ThymeleafFragmentTester.run(DIR + "nameSuffixEmpty.thtest");
  }

  @Test
  public void clientInfoForm_rendersNoteFieldsCsrfTokenAndButtons() {
    ThymeleafFragmentTester.run(DIR + "clientInfoFormFields.thtest");
  }

  @Test
  public void successAlert_withHeading_rendersHeadingAndText() {
    ThymeleafFragmentTester.run(DIR + "successAlertHeading.thtest");
  }

  @Test
  public void successAlert_withoutHeading_omitsHeading() {
    ThymeleafFragmentTester.run(DIR + "successAlertNoHeading.thtest");
  }

  @Test
  public void backLink_rendersArrowIconBeforeText() {
    ThymeleafFragmentTester.run(DIR + "backLink.thtest");
  }
}
