package controllers.dev;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import com.typesafe.config.ConfigFactory;
import org.junit.Test;

public final class LocalstackLinksTest {

  @Test
  public void fromConfig_usesTheBrowserEndpointAndConfiguredBuckets() {
    LocalstackLinks links =
        LocalstackLinks.fromConfig(
            ConfigFactory.parseMap(
                ImmutableMap.of(
                    "localstack.endpoint", "http://localhost.localstack.cloud:4566",
                    "localstack.browser_endpoint", "http://localhost.localstack.cloud:4567/",
                    "aws.s3.bucket", "civiform-local-s3-wt0-abc123-dev",
                    "aws.s3.public_bucket", "civiform-local-s3-wt0-abc123-dev-public")));

    assertThat(links.sesUrl()).isEqualTo("http://localhost.localstack.cloud:4567/_aws/ses/");
    assertThat(links.privateBucketUrl())
        .isEqualTo("http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev");
    assertThat(links.publicBucketUrl())
        .isEqualTo(
            "http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev-public");
  }

  @Test
  public void fromConfig_fallsBackToTheServerEndpoint() {
    LocalstackLinks links =
        LocalstackLinks.fromConfig(
            ConfigFactory.parseMap(
                ImmutableMap.of("localstack.endpoint", "http://localhost.localstack.cloud:20005")));

    assertThat(links.sesUrl()).isEqualTo("http://localhost.localstack.cloud:20005/_aws/ses/");
    assertThat(links.privateBucketUrl())
        .isEqualTo("http://localhost.localstack.cloud:20005/civiform-local-s3");
  }

  @Test
  public void fromConfig_withNothingConfigured_keepsTheDockerDefaults() {
    LocalstackLinks links = LocalstackLinks.fromConfig(ConfigFactory.empty());

    assertThat(links.sesUrl()).isEqualTo("http://localhost.localstack.cloud:4566/_aws/ses/");
    assertThat(links.publicBucketUrl())
        .isEqualTo("http://localhost.localstack.cloud:4566/civiform-local-s3-public");
  }
}
