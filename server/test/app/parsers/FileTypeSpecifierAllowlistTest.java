package parsers;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class FileTypeSpecifierAllowlistTest {

  @Test
  public void unrecognizedEntries_allKnown_isEmpty() {
    assertThat(FileTypeSpecifier.unrecognizedEntries("image/jpeg, .PNG,.pdf,image/*")).isEmpty();
  }

  @Test
  public void unrecognizedEntries_unknownEntries_areReturnedInOrderAsWritten() {
    assertThat(FileTypeSpecifier.unrecognizedEntries(".pdf,.HEIC,image/png,.docx"))
        .containsExactly(".HEIC", ".docx");
  }

  @Test
  public void unrecognizedEntries_emptyOrBlankEntries_areIgnored() {
    assertThat(FileTypeSpecifier.unrecognizedEntries("")).isEmpty();
    assertThat(FileTypeSpecifier.unrecognizedEntries(" , ,")).isEmpty();
  }

  @Test
  public void supportedEntries_listsExtensionsAndMimeTypesOnce() {
    assertThat(FileTypeSpecifier.supportedEntries())
        .contains(".pdf", "application/pdf", ".jpg", ".jpeg", "image/jpeg", "image/*")
        .doesNotHaveDuplicates();
  }
}
