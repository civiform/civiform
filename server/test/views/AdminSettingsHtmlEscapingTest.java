package views;

import static org.assertj.core.api.Assertions.assertThat;
import static play.api.test.Helpers.testServerPort;
import static play.test.Helpers.contentAsString;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import com.google.common.collect.ImmutableMap;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import play.mvc.Http;
import repository.ResetPostgres;
import services.settings.SettingsService;
import support.CfTestHelpers;

/**
 * Settings that a CiviForm admin can edit are put into HTML on applicant pages. A value with markup
 * in it has to show up as text, not as markup.
 */
public final class AdminSettingsHtmlEscapingTest extends ResetPostgres {

  private static final String LINK_BREAKOUT =
      "https://x'><base href='https://evil.example/'><a href='";
  private static final String EMAIL_BREAKOUT =
      "a@b.com\"><base href=\"https://evil.example/\"><a x=\"";

  @Test
  public void programIndex_immigrationBannerLearnMoreUrlWithMarkup_isEscaped() {
    updateSettings(
        ImmutableMap.of(
            "IMMIGRATION_STATUS_INFO_BANNER_ENABLED",
            "true",
            "IMMIGRATION_STATUS_INFO_BANNER_LEARN_MORE_URL",
            LINK_BREAKOUT));

    String body = getPage("/programs");

    assertThat(body).contains("usa-site-alert");
    assertThat(body).doesNotContain("<base ");
    assertThat(body).contains("&lt;base href=");
  }

  @Test
  public void programIndex_immigrationBannerLearnMoreUrlWithoutMarkup_linksToUrl() {
    updateSettings(
        ImmutableMap.of(
            "IMMIGRATION_STATUS_INFO_BANNER_ENABLED",
            "true",
            "IMMIGRATION_STATUS_INFO_BANNER_LEARN_MORE_URL",
            "https://example.com/immigrants?a=1&b=2"));

    String body = getPage("/programs");

    assertThat(body).contains("href=\"https://example.com/immigrants?a=1&amp;b=2\"");
  }

  @Test
  public void internalServerErrorPage_supportEmailWithMarkup_isEscaped() {
    updateSettings(ImmutableMap.of("SUPPORT_EMAIL_ADDRESS", EMAIL_BREAKOUT));

    String body = getPage("/error?exceptionId=abc");

    assertThat(body).contains("abc");
    assertThat(body).doesNotContain("<base ");
    assertThat(body).contains("&lt;base href=");
  }

  private void updateSettings(Map<String, String> changes) {
    SettingsService settingsService = instanceOf(SettingsService.class);
    Map<String, String> settings =
        new HashMap<>(settingsService.loadSettings().toCompletableFuture().join().orElseThrow());
    settings.putAll(changes);

    SettingsService.SettingsGroupUpdateResult result =
        settingsService.updateSettings(ImmutableMap.copyOf(settings), "test");

    assertThat(result.hasErrors()).isFalse();
  }

  private String getPage(String uri) {
    Http.RequestBuilder request =
        fakeRequestBuilder()
            .method("GET")
            .uri(uri)
            .header(Http.HeaderNames.HOST, "localhost:" + testServerPort());
    return contentAsString(CfTestHelpers.doRequestWithInternalRedirects(app, request).getResult());
  }
}
