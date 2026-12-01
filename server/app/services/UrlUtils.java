package services;

import java.net.URI;

/** Contains helpers related to parsing and validating URLs. */
public final class UrlUtils {
  private UrlUtils() {}

  /**
   * Returns the value if it is a path on this site and throws otherwise. A protocol-relative URL
   * such as {@code //example.com} has no scheme but still names another host, so it is rejected
   * along with absolute URLs.
   */
  public static String checkIsRelativeUrl(String value) {
    if (value.isBlank()) {
      return value;
    }
    // URI.create throws for a backslash, so a value like "/\host" never gets past it.
    URI uri = URI.create(value);
    if (uri.isAbsolute() || value.startsWith("//")) {
      throw new RuntimeException("Invalid absolute URL. Only relative URLs are allowed.");
    }
    return value;
  }
}
