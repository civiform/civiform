package controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static play.mvc.Http.Status.INTERNAL_SERVER_ERROR;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.route;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import play.mvc.Result;
import repository.ResetPostgres;

/** The error page shows the exception ID from the URL as text, not as markup. */
public final class InternalServerErrorControllerTest extends ResetPostgres {

  private static final String EXCEPTION_ID_WITH_MARKUP =
      "err-1\"&subject=x<b>injected</b><form action=\"https://evil.example/\">";

  @Test
  public void index_exceptionIdWithMarkup_isShownAsText() {
    Result result = getErrorPage(EXCEPTION_ID_WITH_MARKUP);

    assertThat(result.status()).isEqualTo(INTERNAL_SERVER_ERROR);
    String html = contentAsString(result);
    assertThat(html).doesNotContain("<b>injected</b>");
    assertThat(html).doesNotContain("<form action=\"https://evil.example/\">");
    assertThat(html).contains("include this error ID err-1&quot;&amp;subject=x&lt;b&gt;injected");
  }

  @Test
  public void index_exceptionIdWithMarkup_isEncodedInSupportEmailLink() {
    Result result = getErrorPage(EXCEPTION_ID_WITH_MARKUP);

    String html = contentAsString(result);
    assertThat(html).doesNotContain("\"&subject=x");
    assertThat(html)
        .contains(
            "?body=[CiviForm Error ID: err-1%22%26subject%3Dx%3Cb%3Einjected%3C/b%3E"
                + "%3Cform%20action%3D%22https://evil.example/%22%3E]\"");
  }

  @Test
  public void index_plainExceptionId_isShownInTextAndSupportEmailLink() {
    Result result = getErrorPage("abc123");

    assertThat(result.status()).isEqualTo(INTERNAL_SERVER_ERROR);
    String html = contentAsString(result);
    assertThat(html).contains("?body=[CiviForm Error ID: abc123]\"");
    assertThat(html).contains("include this error ID abc123.");
  }

  private Result getErrorPage(String exceptionId) {
    return route(
        app,
        fakeRequestBuilder()
            .method("GET")
            .uri("/error?exceptionId=" + URLEncoder.encode(exceptionId, StandardCharsets.UTF_8)));
  }
}
