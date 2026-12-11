package modules;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.collect.ImmutableList;
import com.google.inject.AbstractModule;
import com.typesafe.config.Config;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import parsers.FileTypeSpecifier;
import play.Environment;

/**
 * Checks the file upload settings when the server starts, so a mistake in them stops the server
 * with a message that names the setting. Without this the setting is only read when someone uploads
 * a file, which then fails.
 */
public final class FileUploadConfigModule extends AbstractModule {
  private static final Logger logger = LoggerFactory.getLogger(FileUploadConfigModule.class);

  static final String ALLOWED_FILE_TYPES_CONFIG_PATH = "file_upload_allowed_file_type_specifiers";
  private static final String ALLOWED_FILE_TYPES_ENV_VAR =
      "FILE_UPLOAD_ALLOWED_FILE_TYPE_SPECIFIERS";

  private final Config config;

  // Environment must always be provided as a param, even if it's unused.
  public FileUploadConfigModule(Environment unused, Config config) {
    this.config = checkNotNull(config);
  }

  @Override
  protected void configure() {
    validateAllowedFileTypes(config);
  }

  /**
   * Throws a {@link ConfigurationException} if the allowed file types are empty or none of the
   * entries is a file type the server accepts. Entries that are not recognized are logged and left
   * out when files are checked, so one of them alone does not stop the server.
   */
  static void validateAllowedFileTypes(Config config) {
    String allowedFileTypes = config.getString(ALLOWED_FILE_TYPES_CONFIG_PATH);
    ImmutableList<FileTypeSpecifier> recognized =
        FileTypeSpecifier.parseCommaSeparated(allowedFileTypes);
    ImmutableList<String> unrecognized = FileTypeSpecifier.unrecognizedEntries(allowedFileTypes);

    if (recognized.isEmpty()) {
      throw new ConfigurationException(
          String.format(
              "%s must list at least one supported file type, but it is %s. Supported entries: %s.",
              ALLOWED_FILE_TYPES_ENV_VAR,
              allowedFileTypes.isBlank()
                  ? "empty"
                  : String.format(Locale.ROOT, "\"%s\", which has none", allowedFileTypes),
              String.join(", ", FileTypeSpecifier.supportedEntries())));
    }

    if (!unrecognized.isEmpty()) {
      logger.warn(
          "{} has entries that are not supported and will be ignored: {}. Supported entries: {}.",
          ALLOWED_FILE_TYPES_ENV_VAR,
          String.join(", ", unrecognized),
          String.join(", ", FileTypeSpecifier.supportedEntries()));
    }
  }
}
