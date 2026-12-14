package controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static play.test.Helpers.fakeApplication;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import play.test.TestServer;

/**
 * Sends raw HTTP requests to a running server to check that a path starting with a second slash is
 * turned away, so the trailing slash redirect can't be made to point at another host.
 *
 * <p>Fake requests can't cover this: they don't go through the HTTP parser, which decides what path
 * the router sees.
 */
public final class RejectedPathServerTest {

  private static TestServer server;
  private static int port;

  @BeforeClass
  public static void startServer() {
    server = new TestServer(/* port= */ 0, fakeApplication());
    server.start();
    port = server.getRunningHttpPort().orElseThrow();
  }

  @AfterClass
  public static void stopServer() {
    server.stop();
  }

  @Test
  public void trailingSlash_ordinaryPath_redirectsToPathWithoutTrailingSlash() throws IOException {
    // Guards the tests below: a 404 there only means something if this path is still redirected.
    String response = send("GET /assets/example/ HTTP/1.1");

    assertThat(response).startsWith("HTTP/1.1 301 ");
    assertThat(response).containsIgnoringCase("\r\nLocation: /assets/example\r\n");
  }

  @Test
  public void trailingSlash_pathStartingWithTwoSlashes_returnsNotFound() throws IOException {
    String response = send("GET ////example.com/ HTTP/1.1");

    assertThat(response).startsWith("HTTP/1.1 404 ");
    assertThat(response).doesNotContainIgnoringCase("\r\nLocation:");
  }

  @Test
  public void trailingSlash_absoluteFormPathStartingWithTwoSlashes_returnsNotFound()
      throws IOException {
    String response = send("GET http://localhost//example.com/ HTTP/1.1");

    assertThat(response).startsWith("HTTP/1.1 404 ");
    assertThat(response).doesNotContainIgnoringCase("\r\nLocation:");
  }

  @Test
  public void pathStartingWithTwoSlashes_withoutTrailingSlash_returnsNotFound() throws IOException {
    assertThat(send("GET http://localhost//example.com HTTP/1.1")).startsWith("HTTP/1.1 404 ");
  }

  private static String send(String requestLine) throws IOException {
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      OutputStream out = socket.getOutputStream();
      out.write(
          (requestLine + "\r\nHost: localhost\r\nConnection: close\r\n\r\n")
              .getBytes(StandardCharsets.US_ASCII));
      out.flush();
      InputStream in = socket.getInputStream();
      String response = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
      // Everything before the body is enough to see the status and any Location header.
      int headersEnd = response.indexOf("\r\n\r\n");
      assertThat(headersEnd).as("response has a header section").isGreaterThan(0);
      return response.substring(0, headersEnd + 2);
    }
  }
}
