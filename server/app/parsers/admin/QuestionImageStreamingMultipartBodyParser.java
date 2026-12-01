package parsers.admin;

import com.google.common.collect.ImmutableList;
import controllers.ErrorHandler;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.apache.pekko.stream.Materializer;
import org.apache.pekko.util.ByteString;
import parsers.FileTypeSpecifier;
import parsers.FileTypeValidation;
import parsers.StreamingMultipartBodyParser;
import parsers.cloud.MultipartUploadSinks;
import play.core.parsers.Multipart;
import play.libs.F;
import play.libs.streams.Accumulator;
import play.mvc.Http;
import play.mvc.Result;
import services.cloud.BucketType;
import services.cloud.PublicFileNameFormatter;
import services.cloud.PublicStorageClient;

/**
 * Question image upload implementation of the streaming multipart parser.
 *
 * <p>Streams a question image file upload to the public applicant bucket. The cloud-storage file
 * key is generated server-side using {@link services.cloud.PublicFileNameFormatter}.
 */
public final class QuestionImageStreamingMultipartBodyParser extends StreamingMultipartBodyParser {
  // Matches /admin/questions/questionId/hx/image/upload in the request path.
  private static final Pattern QUESTION_IMAGE_UPLOAD_PATH_PATTERN =
      Pattern.compile("/admin/questions/(\\d+)/hx/image/upload(/|$)");

  private long questionId;

  @Inject
  public QuestionImageStreamingMultipartBodyParser(
      Materializer materializer,
      ErrorHandler errorHandler,
      MultipartUploadSinks streamingMultipartUploadSinks,
      FileTypeValidation fileTypeValidation,
      PublicStorageClient publicStorageClient) {
    super(
        materializer,
        errorHandler,
        streamingMultipartUploadSinks,
        fileTypeValidation,
        publicStorageClient.getFileLimitMb() * 1024L * 1024L);
  }

  @Override
  public Accumulator<ByteString, F.Either<Result, Http.MultipartFormData<String>>> apply(
      Http.RequestHeader request) {
    Matcher matcher = QUESTION_IMAGE_UPLOAD_PATH_PATTERN.matcher(request.path());
    if (!matcher.find()) {
      throw new IllegalStateException(
          "Request path does not match expected question image upload pattern: " + request.path());
    }
    this.questionId = Long.parseLong(matcher.group(1));
    return super.apply(request);
  }

  @Override
  protected BucketType getBucketType() {
    return BucketType.PUBLIC_BUCKET;
  }

  @Override
  protected String getFileKey(Multipart.FileInfo fileInfo) {
    return PublicFileNameFormatter.formatPublicQuestionImageFileKey(
        questionId, fileInfo.fileName());
  }

  @Override
  protected ImmutableList<FileTypeSpecifier> getAllowedFileTypeSpecifiers() {
    return ImmutableList.of(FileTypeSpecifier.JPG, FileTypeSpecifier.JPEG, FileTypeSpecifier.PNG);
  }

  @Override
  protected Optional<String> getContentDisposition() {
    return Optional.of("inline");
  }
}
