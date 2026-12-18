package controllers.admin.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.fakeRequest;

import com.google.common.collect.ImmutableMap;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import play.mvc.Result;
import repository.ResetPostgres;

/** The URL checker shows what the remote server answered as text, not as markup. */
public final class AdminToolsControllerTest extends ResetPostgres {

  private static final int RESPONDER_TIMEOUT_MILLIS = 5000;

  @Test
  public void hxTestUrl_statusTextWithMarkup_isShownAsText() throws Exception {
    try (ServerSocket server = new ServerSocket(0)) {
      Thread responder = startResponder(server, "HTTP/1.1 200 <b>bold</b>\r\n\r\n");

      String html = contentAsString(checkUrl("http://localhost:" + server.getLocalPort() + "/"));

      responder.join(RESPONDER_TIMEOUT_MILLIS);
      assertThat(html).doesNotContain("<b>");
      assertThat(html).isEqualTo("[200] &lt;b&gt;bold&lt;/b&gt;");
    }
  }

  @Test
  public void hxTestUrl_plainStatusText_isShown() throws Exception {
    try (ServerSocket server = new ServerSocket(0)) {
      Thread responder = startResponder(server, "HTTP/1.1 200 OK\r\n\r\n");

      String html = contentAsString(checkUrl("http://localhost:" + server.getLocalPort() + "/"));

      responder.join(RESPONDER_TIMEOUT_MILLIS);
      assertThat(html).isEqualTo("[200] OK");
    }
  }

  private Result checkUrl(String url) throws Exception {
    return instanceOf(AdminToolsController.class)
        .hxTestUrl(fakeRequest().method("POST").bodyForm(ImmutableMap.of("url", url)).build())
        .toCompletableFuture()
        .get();
  }

  private static Thread startResponder(ServerSocket server, String response) throws IOException {
    server.setSoTimeout(RESPONDER_TIMEOUT_MILLIS);
    Thread responder =
        new Thread(
            () -> {
              try (Socket socket = server.accept()) {
                socket.getInputStream().read(new byte[4096]);
                socket.getOutputStream().write(response.getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();
              } catch (IOException e) {
                // The test fails on its assertions if the request never completes.
              }
            });
    responder.start();
    return responder;
  }
}
