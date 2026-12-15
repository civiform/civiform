package views.admin.shared;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

public final class AdminSharedFragmentsTest {

  @Test
  public void sharedFragments() {
    ThymeleafFragmentTester.run("admin/shared/sharedFragments/");
  }
}
