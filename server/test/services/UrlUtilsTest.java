package services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.Test;

public final class UrlUtilsTest {

  @Test
  public void checkIsRelativeUrl_relativeValues_returnsValue() {
    assertThat(UrlUtils.checkIsRelativeUrl("/programs")).isEqualTo("/programs");
    assertThat(UrlUtils.checkIsRelativeUrl("/programs/1?a=b#c")).isEqualTo("/programs/1?a=b#c");
    assertThat(UrlUtils.checkIsRelativeUrl("programs/1")).isEqualTo("programs/1");
    assertThat(UrlUtils.checkIsRelativeUrl("")).isEmpty();
    assertThat(UrlUtils.checkIsRelativeUrl("  ")).isEqualTo("  ");
  }

  @Test
  public void checkIsRelativeUrl_absoluteUrl_throws() {
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("https://example.com"))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  public void checkIsRelativeUrl_protocolRelativeUrl_throws() {
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("//example.com"))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("//example.com/login"))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  public void checkIsRelativeUrl_extraLeadingSlashes_throws() {
    // Browsers treat these as another host, even though URI parses them as a path.
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("///example.com"))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("////example.com"))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  public void checkIsRelativeUrl_slashBackslash_throws() {
    // Browsers read this as "//example.com". URI.create rejects the backslash.
    assertThatThrownBy(() -> UrlUtils.checkIsRelativeUrl("/\\example.com"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
