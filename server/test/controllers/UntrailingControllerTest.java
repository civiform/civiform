package controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static play.mvc.Http.Status.MOVED_PERMANENTLY;

import org.junit.Test;
import play.mvc.Result;

public final class UntrailingControllerTest {
  private final UntrailingController controller = new UntrailingController();

  @Test
  public void untrail_ordinaryPath_redirectsToPathWithoutTrailingSlash() {
    Result result = controller.untrail("programs/1");

    assertThat(result.status()).isEqualTo(MOVED_PERMANENTLY);
    assertThat(result.redirectLocation()).hasValue("/programs/1");
  }
}
