package support;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import play.Application;
import play.ApplicationLoader;
import play.Environment;
import play.Mode;
import play.core.server.PekkoHttpServer;
import play.core.server.ServerConfig;
import scala.Option;

/**
 * Boots the CiviForm Play application in {@link Mode#DEV} as a standalone JVM process, without
 * keeping an sbt server resident. Used by native {@code bin/run-browser-test-env} and {@code
 * bin/run-dev} so multiple worktrees can run isolated app servers at ~450 MiB RSS each instead of
 * ~2.3 GiB Docker sbt containers.
 */
public final class NativePlayServer {

  private NativePlayServer() {}

  public static void main(String[] args) throws InterruptedException {
    int port = Integer.parseInt(System.getProperty("http.port", "9000"));
    String address = System.getProperty("http.address", "0.0.0.0");
    File rootDir = new File(".").getAbsoluteFile();

    Environment env = new Environment(rootDir, NativePlayServer.class.getClassLoader(), Mode.DEV);
    ApplicationLoader.Context context = ApplicationLoader.create(env);
    Application app = ApplicationLoader.apply(context).load(context);

    ServerConfig serverConfig =
        ServerConfig.apply(
            NativePlayServer.class.getClassLoader(),
            rootDir,
            Option.apply(port),
            Option.empty(),
            address,
            play.api.Mode.Dev$.MODULE$,
            System.getProperties());

    PekkoHttpServer server = PekkoHttpServer.fromApplication(app.asScala(), serverConfig);
    CountDownLatch stopped = new CountDownLatch(1);

    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  try {
                    server.stop();
                  } finally {
                    stopped.countDown();
                  }
                },
                "native-play-shutdown"));

    System.out.printf("NativePlayServer listening on http://%s:%d%n", address, port);
    System.out.flush();
    stopped.await();
  }
}
