package parsers.cloud;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableMap;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigException.BadValue;
import com.typesafe.config.ConfigFactory;
import java.util.concurrent.CompletionStage;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.stream.javadsl.Sink;
import org.apache.pekko.stream.javadsl.Source;
import org.apache.pekko.util.ByteString;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import parsers.FileUploadTypeException;
import parsers.StreamingMultipartUploadResult;
import parsers.cloud.aws.AwsS3MultipartUploadSinkProvider;
import parsers.cloud.gcp.GcpMultipartUploadSinkProvider;
import services.cloud.BucketType;
import services.cloud.StorageServiceName;

public final class MultipartUploadSinksTest {
  private static final String FILE_KEY = "test-file-key";
  private static final Integer CHUNK_SIZE = 1024 * 1024; // 1 MB

  private MultipartUploadSinks uploadSinks;
  private Config config;
  private ActorSystem system;

  @Before
  public void setUp() {
    system = ActorSystem.create("TestSystem");
  }

  @After
  public void tearDown() {
    system.terminate();
  }

  @Test
  public void getSinkForCloudProvider_awsS3_returnsAwsSink() throws Exception {
    createUploadSink(StorageServiceName.AWS_S3.getString());

    assertThat(uploadSinks.getUploadSinkProvider().getClass())
        .isEqualTo(AwsS3MultipartUploadSinkProvider.class);
  }

  @Test
  public void getSinkForCloudProvider_gcp_returnsGcpSink() throws Exception {
    createUploadSink(StorageServiceName.GCP_S3.getString());

    assertThat(uploadSinks.getUploadSinkProvider().getClass())
        .isEqualTo(GcpMultipartUploadSinkProvider.class);
  }

  @Test
  public void getSinkForCloudProvider_azure_returnsInvalid() throws Exception {
    createUploadSink(StorageServiceName.AZURE_BLOB.getString());

    StreamingMultipartUploadResult result = runSink();

    assertThat(result.getStatus()).isEqualTo(StreamingMultipartUploadResult.Status.NOT_IMPLEMENTED);
    assertThat(result.getStorageServiceName()).isEqualTo(StorageServiceName.AZURE_BLOB);
    assertThat(result.getStoredFilePath()).isEmpty();
  }

  @Test
  public void getSinkForCloudProvider_azure_propagatesUpstreamFailure() {
    createUploadSink(StorageServiceName.AZURE_BLOB.getString());
    Sink<ByteString, CompletionStage<StreamingMultipartUploadResult>> sink =
        checkNotNull(uploadSinks)
            .getSinkForCloudProvider(BucketType.PRIVATE_BUCKET, FILE_KEY, CHUNK_SIZE);

    CompletionStage<StreamingMultipartUploadResult> completionStage =
        Source.<ByteString>failed(new FileUploadTypeException("Invalid file type"))
            .runWith(sink, system);

    assertThatThrownBy(() -> completionStage.toCompletableFuture().join())
        .hasCauseInstanceOf(FileUploadTypeException.class)
        .hasMessageContaining("Invalid file type");
  }

  @Test
  public void getSinkForCloudProvider_invalidCloudProviderConfigured_throws() throws Exception {
    BadValue e = assertThrows(BadValue.class, () -> createUploadSink("AN_ACTUAL_CLOUD"));

    assertThat(e).hasMessageContaining("AN_ACTUAL_CLOUD is not a valid storage provider.");
  }

  private StreamingMultipartUploadResult runSink() throws Exception {
    Sink<ByteString, CompletionStage<StreamingMultipartUploadResult>> sink =
        checkNotNull(uploadSinks)
            .getSinkForCloudProvider(BucketType.PRIVATE_BUCKET, FILE_KEY, CHUNK_SIZE);
    CompletionStage<StreamingMultipartUploadResult> completionStage =
        Source.single(ByteString.fromString("test")).runWith(sink, system);

    return completionStage.toCompletableFuture().get();
  }

  private void createUploadSink(String storageProvider) {
    config =
        ConfigFactory.parseMap(
            ImmutableMap.of(
                "cloud.storage", storageProvider,
                "aws.s3.bucket", "test-aws-bucket",
                "aws.s3.public_bucket", "test-aws-public-bucket",
                "gcp.s3.bucket", "test-gcp-bucket",
                "gcp.s3.public_bucket", "test-gcp-public-bucket"));
    uploadSinks = new MultipartUploadSinks(config);
  }
}
