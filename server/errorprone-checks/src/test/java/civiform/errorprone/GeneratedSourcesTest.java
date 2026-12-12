package civiform.errorprone;

import static com.google.common.truth.Truth.assertThat;

import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class GeneratedSourcesTest {

  private static final Optional<Path> BASE =
      Optional.of(Path.of("/home/me/target/civiform/server"));

  @Test
  public void fileUri_resolvesToItsPath() {
    assertThat(GeneratedSources.resolveSourcePath(URI.create("file:/a/b/../c/Foo.java"), BASE))
        .hasValue(Path.of("/a/c/Foo.java"));
  }

  @Test
  public void zincUri_resolvesAgainstProjectBase() {
    URI uri = URI.create("vf://tmp/$%7BBASE%7D/target/scala-2.13/routes/main/router/Routes.java");

    assertThat(GeneratedSources.resolveSourcePath(uri, BASE))
        .hasValue(BASE.get().resolve("target/scala-2.13/routes/main/router/Routes.java"));
  }

  @Test
  public void zincUri_withoutProjectBase_isUnresolved() {
    URI uri = URI.create("vf://tmp/$%7BBASE%7D/app/Foo.java");

    assertThat(GeneratedSources.resolveSourcePath(uri, Optional.empty())).isEmpty();
  }

  @Test
  public void zincUri_withOtherPlaceholder_isUnresolved() {
    URI uri = URI.create("vf://tmp/$%7BJAVA_HOME%7D/Foo.java");

    assertThat(GeneratedSources.resolveSourcePath(uri, BASE)).isEmpty();
  }

  @Test
  public void zincUri_underBaseWithTargetInItsPath_isNotUnderGeneratedRoot() {
    URI uri = URI.create("vf://tmp/$%7BBASE%7D/app/controllers/HomeController.java");
    Path root = BASE.get().resolve("target");

    Optional<Path> resolved = GeneratedSources.resolveSourcePath(uri, BASE);

    assertThat(resolved).isPresent();
    assertThat(resolved.get().startsWith(root)).isFalse();
  }

  @Test
  public void relativeResolution_matchesZincGeneratedSourcesWithoutProjectBase() {
    URI generated =
        URI.create("vf://tmp/$%7BBASE%7D/target/scala-2.13/routes/main/router/Routes.java");
    URI handWritten = URI.create("vf://tmp/$%7BBASE%7D/app/controllers/HomeController.java");
    Path relativeRoot = Path.of("target");

    assertThat(GeneratedSources.resolveRelativeSourcePath(generated, Optional.empty()))
        .hasValue(Path.of("target/scala-2.13/routes/main/router/Routes.java"));
    assertThat(
            GeneratedSources.resolveRelativeSourcePath(generated, Optional.empty())
                .map(p -> p.startsWith(relativeRoot)))
        .hasValue(true);
    assertThat(
            GeneratedSources.resolveRelativeSourcePath(handWritten, Optional.empty())
                .map(p -> p.startsWith(relativeRoot)))
        .hasValue(false);
  }
}
