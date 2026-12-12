package controllers.dev;

import static com.google.common.base.Preconditions.checkNotNull;

import com.typesafe.config.Config;

/**
 * Links from the dev tools page into the Localstack this server uses: its SES mailbox and its two
 * S3 buckets, at the endpoint a browser on the host can reach.
 *
 * <p>The endpoint comes from {@code localstack.browser_endpoint}, which only the dev configuration
 * sets (to the server's own {@code localstack.endpoint} unless a Docker stack publishes Localstack
 * on another host port). The buckets are the server's configured ones, so a native server's
 * per-worktree buckets show up rather than the Docker stack's defaults.
 */
public record LocalstackLinks(String sesUrl, String privateBucketUrl, String publicBucketUrl) {

  static final String DEFAULT_ENDPOINT = "http://localhost.localstack.cloud:4566";
  static final String DEFAULT_BUCKET = "civiform-local-s3";
  static final String DEFAULT_PUBLIC_BUCKET = "civiform-local-s3-public";

  public LocalstackLinks {
    checkNotNull(sesUrl);
    checkNotNull(privateBucketUrl);
    checkNotNull(publicBucketUrl);
  }

  /** The links for the Localstack and buckets {@code config} names. */
  public static LocalstackLinks fromConfig(Config config) {
    String endpoint =
        stripTrailingSlash(
            string(
                config,
                "localstack.browser_endpoint",
                string(config, "localstack.endpoint", DEFAULT_ENDPOINT)));

    return new LocalstackLinks(
        endpoint + "/_aws/ses/",
        endpoint + "/" + string(config, "aws.s3.bucket", DEFAULT_BUCKET),
        endpoint + "/" + string(config, "aws.s3.public_bucket", DEFAULT_PUBLIC_BUCKET));
  }

  private static String string(Config config, String path, String fallback) {
    return config.hasPath(path) ? config.getString(path) : fallback;
  }

  private static String stripTrailingSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }
}
