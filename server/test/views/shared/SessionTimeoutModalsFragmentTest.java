package views.shared;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders {@code shared/SessionTimeoutModals.html} with thymeleaf-testing and compares the result
 * against the expected markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code
 * test/resources/thymeleaf/shared/sessionTimeoutModals/}.
 */
public final class SessionTimeoutModalsFragmentTest {

  private static final String DIR = "shared/sessionTimeoutModals/";

  /** Both modals and the localized messages render when the setting is on. */
  @Test
  public void sessionTimeoutModals_shown() {
    ThymeleafFragmentTester.run(DIR + "shown.thtest");
  }

  /** Nothing renders when the setting is off. */
  @Test
  public void sessionTimeoutModals_hidden() {
    ThymeleafFragmentTester.run(DIR + "hidden.thtest");
  }
}
