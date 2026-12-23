package parsers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.Test;

public final class FileTypeSpecifierTest {

  @Test
  public void displayNames_listsEachTypeOnceInOrder() {
    assertThat(FileTypeSpecifier.displayNames("image/jpeg,.png,.pdf", Locale.US))
        .isEqualTo("JPEG, PNG, and PDF");
  }

  @Test
  public void displayNames_extensionsWithTheSameMimeTypeAreListedOnce() {
    assertThat(FileTypeSpecifier.displayNames(".jpg,.jpeg,.png", Locale.US))
        .isEqualTo("JPEG and PNG");
  }

  @Test
  public void displayNames_imageWildcard_isListedAsImage() {
    assertThat(FileTypeSpecifier.displayNames("image/*,.pdf", Locale.US))
        .isEqualTo("image and PDF");
  }

  @Test
  public void displayNames_unknownSpecifiersAreLeftOut() {
    assertThat(FileTypeSpecifier.displayNames(".png,.heic", Locale.US)).isEqualTo("PNG");
  }

  @Test
  public void displayNames_usesTheLocalesWordForAnd() {
    assertThat(FileTypeSpecifier.displayNames(".png,.pdf", Locale.forLanguageTag("es")))
        .isEqualTo("PNG y PDF");
  }
}
