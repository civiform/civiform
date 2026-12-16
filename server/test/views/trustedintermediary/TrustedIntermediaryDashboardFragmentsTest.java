package views.trustedintermediary;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders the trusted intermediary dashboard fragments under {@code trustedintermediary/fragments/}
 * with thymeleaf-testing and compares the result against the expected USWDS markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code
 * test/resources/thymeleaf/trustedintermediary/dashboardFragments/}: it declares the fragment call,
 * the context it needs, and the markup the fragment is expected to produce.
 */
public final class TrustedIntermediaryDashboardFragmentsTest {

  private static final String DIR = "trustedintermediary/dashboardFragments/";

  @Test
  public void tabButtons_clientListIsCurrent() {
    ThymeleafFragmentTester.run(DIR + "tabButtonsClientList.thtest");
  }

  @Test
  public void tabButtons_accountSettingsIsCurrent() {
    ThymeleafFragmentTester.run(DIR + "tabButtonsAccountSettings.thtest");
  }

  @Test
  public void clientCard_complete_showsDateOfBirthContactInfoApplicationsAndNotes() {
    ThymeleafFragmentTester.run(DIR + "clientCardComplete.thtest");
  }

  @Test
  public void clientCard_noApplicant_keepsNotesColumnInPlace() {
    ThymeleafFragmentTester.run(DIR + "clientCardNoApplicant.thtest");
  }

  @Test
  public void clientCard_oneApplication_usesSingularWordingAndOmitsMissingContactInfo() {
    ThymeleafFragmentTester.run(DIR + "clientCardOneApplication.thtest");
  }

  @Test
  public void memorableDate_completeDate_selectsMonthAndShowsNoError() {
    ThymeleafFragmentTester.run(DIR + "memorableDateValues.thtest");
  }

  /**
   * Incomplete memorable date outlines empty parts; incomplete-date copy is owned by the caller.
   */
  @Test
  public void memorableDate_incompleteDate_outlinesEmptyParts() {
    ThymeleafFragmentTester.run(DIR + "memorableDateError.thtest");
  }

  /** Complete but invalid day (e.g. 33) outlines only the day input. */
  @Test
  public void memorableDate_completeInvalidDay_outlinesOnlyDay() {
    ThymeleafFragmentTester.run(DIR + "memorableDateCompleteInvalid.thtest");
  }
}
