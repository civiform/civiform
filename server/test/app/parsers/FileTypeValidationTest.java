package parsers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pekko.stream.javadsl.Sink;
import org.apache.pekko.stream.javadsl.Source;
import org.apache.pekko.util.ByteString;
import org.junit.Before;
import org.junit.Test;
import repository.ResetPostgres;

public final class FileTypeValidationTest extends ResetPostgres {
  private static final ImmutableList<String> ALLOWED =
      FileTypeValidation.parseSpecifiers("image/*,.pdf");

  private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
  private static final byte[] PDF_MAGIC = {0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34};
  private static final byte[] UNKNOWN = {0x00, 0x01, 0x02, 0x03};
  // The first 16 bytes of an ISO base media file: a 24 byte "ftyp" box with the given brand.
  private static final byte[] HEIC_BRAND_HEADER = {
    0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x68, 0x65, 0x69, 0x63, 0x00, 0x00, 0x00, 0x00
  };
  private static final byte[] HEIF_BRAND_HEADER = {
    0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x69, 0x66, 0x31, 0x00, 0x00, 0x00, 0x00
  };
  private FileTypeValidation validator;

  @Before
  public void setup() {
    validator = instanceOf(FileTypeValidation.class);
  }

  @Test
  public void parseSpecifiers_translatesExtensionsAndPreservesWildcards() {
    assertThat(ALLOWED).containsExactly("image/*", "application/pdf");
  }

  @Test
  public void parseSpecifiers_acceptsHeicAndHeifExtensions() {
    assertThat(FileTypeValidation.parseSpecifiers(".heic,.heif,.pdf"))
        .containsExactly("image/heic", "image/heif", "application/pdf");
  }

  @Test
  public void parseSpecifiers_dropsUnknownExtensions() {
    assertThat(FileTypeValidation.parseSpecifiers(".png,.xyz,.pdf"))
        .containsExactly("image/png", "application/pdf");
  }

  @Test
  public void validateHeaderBytes_realPng_passes() {
    validator.validateHeaderBytes(ByteString.fromArray(PNG_MAGIC), "photo.png", ALLOWED);
  }

  @Test
  public void validateHeaderBytes_pdfBytesNamedPng_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(ByteString.fromArray(PDF_MAGIC), "fake.png", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
  }

  @Test
  public void validateHeaderBytes_pngBytesNamedPdf_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(ByteString.fromArray(PNG_MAGIC), "fake.pdf", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
  }

  @Test
  public void validateHeaderBytes_unknownExtension_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(
                    ByteString.fromArray(UNKNOWN), "malware.exe", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("not a supported upload type");
  }

  @Test
  public void validateHeaderBytes_noExtension_throws() {
    assertThatThrownBy(
            () -> validator.validateHeaderBytes(ByteString.fromArray(PNG_MAGIC), "photo", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("not a supported upload type");
  }

  @Test
  public void validateHeaderBytes_extensionNotInAllowList_throws() {
    ImmutableList<String> imagesOnly = FileTypeValidation.parseSpecifiers("image/*");
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(
                    ByteString.fromArray(PDF_MAGIC), "doc.pdf", imagesOnly))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("not an allowed upload type");
  }

  @Test
  public void validateHeaderBytes_heicBytesNamedHeic_passes() {
    String detected =
        validator.validateHeaderBytes(
            ByteString.fromArray(HEIC_BRAND_HEADER), "IMG_0001.heic", ALLOWED);

    assertThat(detected).isEqualTo("image/heic");
  }

  @Test
  public void validateHeaderBytes_upperCaseHeicExtension_passes() {
    String detected =
        validator.validateHeaderBytes(
            ByteString.fromArray(HEIC_BRAND_HEADER), "IMG_0001.HEIC", ALLOWED);

    assertThat(detected).isEqualTo("image/heic");
  }

  @Test
  public void validateHeaderBytes_heifBytesNamedHeif_passes() {
    String detected =
        validator.validateHeaderBytes(
            ByteString.fromArray(HEIF_BRAND_HEADER), "IMG_0001.heif", ALLOWED);

    assertThat(detected).isEqualTo("image/heif");
  }

  @Test
  public void validateHeaderBytes_heifBrandNamedHeic_passes() {
    String detected =
        validator.validateHeaderBytes(
            ByteString.fromArray(HEIF_BRAND_HEADER), "IMG_0001.heic", ALLOWED);

    assertThat(detected).isEqualTo("image/heif");
  }

  @Test
  public void validateHeaderBytes_heicBytesNamedJpg_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(
                    ByteString.fromArray(HEIC_BRAND_HEADER), "IMG_0001.jpg", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
  }

  @Test
  public void validateHeaderBytes_pngBytesNamedHeic_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(
                    ByteString.fromArray(PNG_MAGIC), "IMG_0001.heic", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
  }

  @Test
  public void validateHeaderBytes_heicWhenOnlyJpegAndPngAllowed_throws() {
    ImmutableList<String> jpegAndPng = FileTypeValidation.parseSpecifiers("image/jpeg,image/png");

    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(
                    ByteString.fromArray(HEIC_BRAND_HEADER), "IMG_0001.heic", jpegAndPng))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("not an allowed upload type");
  }

  @Test
  public void sniffingFlow_heicFile_emitsAllBytesAndReportsHeic() {
    byte[] heicBytes = new byte[HEIC_BRAND_HEADER.length + 8];
    System.arraycopy(HEIC_BRAND_HEADER, 0, heicBytes, 0, HEIC_BRAND_HEADER.length);
    AtomicReference<String> detectedRef = new AtomicReference<>(null);

    ByteString received =
        Source.single(ByteString.fromArray(heicBytes))
            .via(
                validator.sniffingFlow(
                    "IMG_0001.heic",
                    detectedRef,
                    FileTypeSpecifier.parseCommaSeparated("image/*,.pdf")))
            .runWith(Sink.fold(ByteString.emptyByteString(), ByteString::concat), mat)
            .toCompletableFuture()
            .join();

    assertThat(detectedRef.get()).isEqualTo("image/heic");
    assertThat(received.toArray()).isEqualTo(heicBytes);
  }

  @Test
  public void sniffingFlow_fileSmallerThanHeaderSize_throwsAndEmitsNoBytes() {
    ByteString tinyBytes = ByteString.fromArray(new byte[] {0x00, 0x01, 0x02, 0x03});
    AtomicReference<String> detectedRef = new AtomicReference<>(null);
    AtomicInteger downstreamBytes = new AtomicInteger(0);

    assertThatThrownBy(
            () ->
                Source.single(tinyBytes)
                    .via(
                        validator.sniffingFlow(
                            "photo.png",
                            detectedRef,
                            FileTypeSpecifier.parseCommaSeparated("image/*,.pdf")))
                    .runWith(Sink.foreach(chunk -> downstreamBytes.addAndGet(chunk.size())), mat)
                    .toCompletableFuture()
                    .join())
        .hasCauseInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("too small");
    assertThat(detectedRef.get()).isNull();
    assertThat(downstreamBytes.get()).isZero();
  }

  @Test
  public void sniffingFlow_mismatchedContentInSmallChunks_throwsAndEmitsNoBytes() {
    // 18-byte PDF header split into 4-byte chunks, renamed as .png
    byte[] pdfHeader = {
      0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34,
      0x0A, 0x25, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06,
      0x07, 0x08
    };
    List<ByteString> chunks =
        List.of(
            ByteString.fromArray(pdfHeader, 0, 4),
            ByteString.fromArray(pdfHeader, 4, 4),
            ByteString.fromArray(pdfHeader, 8, 4),
            ByteString.fromArray(pdfHeader, 12, 6));
    AtomicReference<String> detectedRef = new AtomicReference<>(null);
    AtomicInteger downstreamBytes = new AtomicInteger(0);

    assertThatThrownBy(
            () ->
                Source.from(chunks)
                    .via(
                        validator.sniffingFlow(
                            "pdf-renamed.png",
                            detectedRef,
                            FileTypeSpecifier.parseCommaSeparated("image/*,.pdf")))
                    .runWith(Sink.foreach(chunk -> downstreamBytes.addAndGet(chunk.size())), mat)
                    .toCompletableFuture()
                    .join())
        .hasCauseInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
    assertThat(detectedRef.get()).isNull();
    assertThat(downstreamBytes.get()).isZero();
  }

  @Test
  public void sniffingFlow_validFileInSmallChunks_buffersHeaderAndEmitsAllBytesIntact() {
    byte[] pngBytes = {
      (byte) 0x89,
      0x50,
      0x4E,
      0x47,
      0x0D,
      0x0A,
      0x1A,
      0x0A,
      0x00,
      0x00,
      0x00,
      0x0D,
      0x49,
      0x48,
      0x44,
      0x52,
      0x01,
      0x02,
      0x03,
      0x04
    };
    List<ByteString> chunks =
        List.of(
            ByteString.fromArray(pngBytes, 0, 5),
            ByteString.fromArray(pngBytes, 5, 5),
            ByteString.fromArray(pngBytes, 10, 6),
            ByteString.fromArray(pngBytes, 16, 4));
    AtomicReference<String> detectedRef = new AtomicReference<>(null);

    ByteString received =
        Source.from(chunks)
            .via(
                validator.sniffingFlow(
                    "photo.png",
                    detectedRef,
                    FileTypeSpecifier.parseCommaSeparated("image/*,.pdf")))
            .runWith(Sink.fold(ByteString.emptyByteString(), ByteString::concat), mat)
            .toCompletableFuture()
            .join();

    assertThat(detectedRef.get()).isEqualTo("image/png");
    assertThat(received.toArray()).isEqualTo(pngBytes);
  }

  @Test
  public void validateHeaderBytes_unknownBytesForKnownExtension_throws() {
    assertThatThrownBy(
            () ->
                validator.validateHeaderBytes(ByteString.fromArray(UNKNOWN), "photo.png", ALLOWED))
        .isInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("do not match extension");
  }

  @Test
  public void fileTypeSpecifier_getMimeTypeForExtension() {
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(".png")).contains("image/png");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension("png")).contains("image/png");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(".jpg")).contains("image/jpeg");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension("jpeg")).contains("image/jpeg");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(".pdf")).contains("application/pdf");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(".heic")).contains("image/heic");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension("HEIF")).contains("image/heif");
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(".xyz")).isEmpty();
    assertThat(FileTypeSpecifier.getMimeTypeForExtension(null)).isEmpty();
    assertThat(FileTypeSpecifier.getMimeTypeForExtension("")).isEmpty();
  }

  @Test
  public void determineMimeType_knownExtensions_returnsCorrectMimeType() {
    assertThat(FileTypeValidation.determineMimeType("photo.png")).contains("image/png");
    assertThat(FileTypeValidation.determineMimeType("photo.jpg")).contains("image/jpeg");
    assertThat(FileTypeValidation.determineMimeType("photo.jpeg")).contains("image/jpeg");
    assertThat(FileTypeValidation.determineMimeType("photo.gif")).contains("image/gif");
    assertThat(FileTypeValidation.determineMimeType("document.pdf")).contains("application/pdf");
    assertThat(FileTypeValidation.determineMimeType("photo.webp")).contains("image/webp");
    assertThat(FileTypeValidation.determineMimeType("path/to/nested/photo.png"))
        .contains("image/png");
    assertThat(FileTypeValidation.determineMimeType("unknown.unknownextension123")).isEmpty();
    assertThat(FileTypeValidation.determineMimeType("unknownfile")).isEmpty();
    assertThat(FileTypeValidation.determineMimeType(null)).isEmpty();
    assertThat(FileTypeValidation.determineMimeType("")).isEmpty();
  }
}
