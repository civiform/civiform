package modules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import org.junit.Test;

public final class FileUploadConfigModuleTest {

  private static Config configWith(String allowedFileTypes) {
    return ConfigFactory.parseString(
        String.format(
            "%s = \"%s\"",
            FileUploadConfigModule.ALLOWED_FILE_TYPES_CONFIG_PATH, allowedFileTypes));
  }

  @Test
  public void validateAllowedFileTypes_defaultStyleList_isAccepted() {
    assertThatCode(
            () ->
                FileUploadConfigModule.validateAllowedFileTypes(
                    configWith("image/jpeg,image/png,.pdf")))
        .doesNotThrowAnyException();
  }

  @Test
  public void validateAllowedFileTypes_wildcardAndExtension_isAccepted() {
    assertThatCode(
            () -> FileUploadConfigModule.validateAllowedFileTypes(configWith("image/*, .PDF")))
        .doesNotThrowAnyException();
  }

  @Test
  public void validateAllowedFileTypes_emptyValue_throwsNamingTheSetting() {
    assertThatThrownBy(() -> FileUploadConfigModule.validateAllowedFileTypes(configWith("")))
        .isInstanceOf(ConfigurationException.class)
        .hasMessageContaining("FILE_UPLOAD_ALLOWED_FILE_TYPE_SPECIFIERS")
        .hasMessageContaining("empty");
  }

  @Test
  public void validateAllowedFileTypes_onlyCommasAndSpaces_throws() {
    assertThatThrownBy(() -> FileUploadConfigModule.validateAllowedFileTypes(configWith(" , ,")))
        .isInstanceOf(ConfigurationException.class);
  }

  @Test
  public void validateAllowedFileTypes_noSupportedEntry_throwsListingTheValue() {
    assertThatThrownBy(
            () -> FileUploadConfigModule.validateAllowedFileTypes(configWith(".heic,.docx")))
        .isInstanceOf(ConfigurationException.class)
        .hasMessageContaining(".heic,.docx")
        .hasMessageContaining(".pdf");
  }

  @Test
  public void validateAllowedFileTypes_someUnsupportedEntries_isAccepted() {
    // The unsupported entry is logged and left out when files are checked, as before.
    assertThatCode(() -> FileUploadConfigModule.validateAllowedFileTypes(configWith(".pdf,.docx")))
        .doesNotThrowAnyException();
  }

  @Test
  public void validateAllowedFileTypes_missingSetting_throws() {
    assertThatThrownBy(() -> FileUploadConfigModule.validateAllowedFileTypes(ConfigFactory.empty()))
        .isInstanceOf(com.typesafe.config.ConfigException.Missing.class);
    assertThat(FileUploadConfigModule.ALLOWED_FILE_TYPES_CONFIG_PATH).isNotBlank();
  }
}
