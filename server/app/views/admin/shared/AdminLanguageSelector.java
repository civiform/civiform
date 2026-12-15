package views.admin.shared;

import com.google.common.collect.ImmutableList;
import java.util.Optional;
import lombok.Builder;

/**
 * This record contains values used by the language selector in the {@code
 * admin/shared/AdminCommonHeader.html} file.
 *
 * @param updateLanguageUrl Target of the language selector form
 * @param redirectUrl Page to return to after the language changes
 * @param preferredLanguageCode Code of the language the page is currently shown in
 * @param languageOptions Languages the admin can pick from
 */
@Builder
public record AdminLanguageSelector(
    String updateLanguageUrl,
    String redirectUrl,
    String preferredLanguageCode,
    ImmutableList<LanguageOption> languageOptions) {

  /**
   * A language the admin can switch to.
   *
   * @param code Language tag, for example es-US
   * @param label Name of the language in that language, for example Español
   * @param labelInPreferredLanguage Name of the language in the current page language, for screen
   *     readers. Empty for the current language.
   */
  public record LanguageOption(
      String code, String label, Optional<String> labelInPreferredLanguage) {}

  /** There is nothing to switch between when only one language is enabled. */
  public boolean show() {
    return languageOptions.size() > 1;
  }
}
