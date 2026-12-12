package views.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static support.FakeRequestBuilder.fakeRequest;

import com.google.common.collect.ImmutableList;
import controllers.WithMockedProfiles;
import org.junit.Test;

public final class DevToolsPageViewTest extends WithMockedProfiles {

  @Test
  public void render_linksToTheLocalstackTheModelNames() {
    DevToolsPageView view = instanceOf(DevToolsPageView.class);

    String result =
        view.render(
            fakeRequest(),
            DevToolsPageViewModel.builder()
                .isDev(true)
                .durableJobOptions(ImmutableList.of())
                .localstackSesUrl("http://localhost.localstack.cloud:4567/_aws/ses/")
                .localstackPrivateBucketUrl(
                    "http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev")
                .localstackPublicBucketUrl(
                    "http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev-public")
                .build());

    assertThat(result).contains("href=\"http://localhost.localstack.cloud:4567/_aws/ses/\"");
    assertThat(result)
        .contains(
            "href=\"http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev\"");
    assertThat(result)
        .contains(
            "href=\"http://localhost.localstack.cloud:4567/civiform-local-s3-wt0-abc123-dev-public\"");
    assertThat(result).doesNotContain(":4566");
  }
}
