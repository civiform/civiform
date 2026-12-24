package parsers;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.text.ListFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Stream;
import lombok.Getter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Allowlist extensions for {@link FileTypeValidation}. Each constant defines a supported extension
 * or a wildcard such as {@code image/*}) and the MIME type or wildcard used when checking uploads.
 */
@Getter
public enum FileTypeSpecifier {
  IMAGE_WILDCARD("image/*", "image/*", "image"),

  PNG(".png", "image/png", "PNG"),
  JPG(".jpg", "image/jpeg", "JPEG"),
  JPEG(".jpeg", "image/jpeg", "JPEG"),
  GIF(".gif", "image/gif", "GIF"),
  PDF(".pdf", "application/pdf", "PDF"),
  BMP(".bmp", "image/bmp", "BMP"),
  WEBP(".webp", "image/webp", "WebP"),
  TIFF(".tiff", "image/tiff", "TIFF");

  private static final Logger logger = LoggerFactory.getLogger(FileTypeSpecifier.class);

  static final ImmutableMap<String, String> MIME_BY_EXTENSION_MAP = buildMimeByExtension();

  private final String extension;
  private final String mimeType;

  /** The name shown to applicants for this type. Specifiers with the same MIME type share one. */
  private final String displayName;

  FileTypeSpecifier(String extension, String mimeType, String displayName) {
    String extensionValue = checkNotNull(extension, "extension");
    String mimeTypeValue = checkNotNull(mimeType, "mimeType");
    if (extensionValue.isEmpty() || mimeTypeValue.isEmpty()) {
      throw new IllegalArgumentException("extension and mimeType must be non-empty");
    }
    this.extension = extensionValue;
    this.mimeType = mimeTypeValue;
    this.displayName = checkNotNull(displayName, "displayName");
  }

  private static ImmutableMap<String, String> buildMimeByExtension() {
    ImmutableMap.Builder<String, String> builder = ImmutableMap.builder();
    for (FileTypeSpecifier specifier : values()) {
      if (specifier.getExtension().startsWith(".")) {
        builder.put(specifier.getExtension(), specifier.getMimeType());
      }
    }
    return builder.build();
  }

  /**
   * Parses a comma-separated allowlist. Extension and wildcard tokens match one constant; a MIME
   * token matches every constant with that MIME (e.g. {@code image/jpeg} yields both {@link #JPG}
   * and {@link #JPEG}).
   */
  public static ImmutableList<FileTypeSpecifier> parseCommaSeparated(String specifiers) {
    ImmutableList.Builder<FileTypeSpecifier> builder = ImmutableList.builder();
    for (String allowlistPart :
        Splitter.on(',').trimResults().omitEmptyStrings().split(specifiers)) {
      String normalizedAllowlistPart = allowlistPart.toLowerCase(Locale.ROOT);
      FileTypeSpecifier extensionMatch = null;
      for (FileTypeSpecifier specifier : values()) {
        if (specifier.getExtension().equals(normalizedAllowlistPart)) {
          extensionMatch = specifier;
          break;
        }
      }
      if (extensionMatch != null) {
        builder.add(extensionMatch);
        continue;
      }
      ImmutableList.Builder<FileTypeSpecifier> mimeMatches = ImmutableList.builder();
      for (FileTypeSpecifier specifier : values()) {
        if (specifier.getMimeType().equals(normalizedAllowlistPart)) {
          mimeMatches.add(specifier);
        }
      }
      ImmutableList<FileTypeSpecifier> mimeList = mimeMatches.build();
      if (mimeList.isEmpty()) {
        logger.error("Unknown file type specifier: {}", allowlistPart);
        continue;
      }
      builder.addAll(mimeList);
    }
    return builder.build();
  }

  /**
   * Returns the entries of a comma-separated allowlist that are not a known extension, MIME type or
   * wildcard, in the order they appear. {@link #parseCommaSeparated} leaves these out.
   */
  public static ImmutableList<String> unrecognizedEntries(String specifiers) {
    ImmutableList.Builder<String> unrecognized = ImmutableList.builder();
    for (String allowlistPart :
        Splitter.on(',').trimResults().omitEmptyStrings().split(specifiers)) {
      String normalizedAllowlistPart = allowlistPart.toLowerCase(Locale.ROOT);
      boolean recognized =
          Arrays.stream(values())
              .anyMatch(
                  specifier ->
                      specifier.getExtension().equals(normalizedAllowlistPart)
                          || specifier.getMimeType().equals(normalizedAllowlistPart));
      if (!recognized) {
        unrecognized.add(allowlistPart);
      }
    }
    return unrecognized.build();
  }

  /** The extensions and MIME types that an allowlist entry can be, for error messages. */
  public static ImmutableList<String> supportedEntries() {
    return Arrays.stream(values())
        .flatMap(specifier -> Stream.of(specifier.getExtension(), specifier.getMimeType()))
        .distinct()
        .collect(ImmutableList.toImmutableList());
  }

  /**
   * Returns the names of the types in a comma-separated allowlist, in order and without repeats, as
   * a list for showing to applicants in the given locale. For example {@code
   * "image/jpeg,.png,.pdf"} gives {@code "JPEG, PNG, and PDF"} in English. Tokens that are not
   * recognized are left out, as they are when checking uploads.
   */
  public static String displayNames(String specifiers, Locale locale) {
    ImmutableList<String> names =
        parseCommaSeparated(specifiers).stream()
            .map(FileTypeSpecifier::getDisplayName)
            .distinct()
            .collect(ImmutableList.toImmutableList());
    return ListFormat.getInstance(locale, ListFormat.Type.STANDARD, ListFormat.Style.FULL)
        .format(names);
  }

  /** MIME or wildcard string used by {@link FileTypeValidation} allowlist checks. */
  String normalizedAllowEntry() {
    return getMimeType();
  }

  /**
   * Returns the MIME type corresponding to the given file extension (e.g. ".png" -> "image/png").
   */
  public static java.util.Optional<String> getMimeTypeForExtension(String extension) {
    if (extension == null || extension.isBlank()) {
      return java.util.Optional.empty();
    }
    String normalizedExtension =
        extension.startsWith(".")
            ? extension.toLowerCase(Locale.ROOT)
            : "." + extension.toLowerCase(Locale.ROOT);
    return java.util.Optional.ofNullable(MIME_BY_EXTENSION_MAP.get(normalizedExtension));
  }
}
