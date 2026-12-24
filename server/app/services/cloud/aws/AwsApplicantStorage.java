package services.cloud.aws;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.typesafe.config.Config;
import javax.inject.Inject;
import javax.inject.Singleton;
import play.Environment;
import play.inject.ApplicationLifecycle;
import services.cloud.StorageServiceName;
import services.cloud.generic_s3.AbstractS3ApplicantStorage;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;

/** An AWS Simple Storage Service (S3) extension of {@link AbstractS3ApplicantStorage}. */
@Singleton
public final class AwsApplicantStorage extends AbstractS3ApplicantStorage {


  private static final String AWS_S3_BUCKET_CONF_PATH = "aws.s3.bucket";

  @VisibleForTesting static final String AWS_S3_FILE_LIMIT_CONF_PATH = "aws.s3.file_limit_mb";

  @Inject
  public AwsApplicantStorage(
      AwsStorageUtils awsStorageUtils,
      AwsRegion region,
      Credentials credentials,
      Config config,
      Environment environment,
      ApplicationLifecycle appLifecycle) {
    super(awsStorageUtils, region, credentials, config, environment, appLifecycle);
  }


  /** The bucket path defined in the conf file */
  @Override
  protected String getBucketConfigPath() {
    return AWS_S3_BUCKET_CONF_PATH;
  }

  /** The file limit path in the conf file */
  @Override
  protected String getFileLimitMbPath() {
    return AWS_S3_FILE_LIMIT_CONF_PATH;
  }


  /** Gets the {@link StorageServiceName} for the current storage client. */
  @Override
  public StorageServiceName getStorageServiceName() {
    return StorageServiceName.AWS_S3;
  }
}
