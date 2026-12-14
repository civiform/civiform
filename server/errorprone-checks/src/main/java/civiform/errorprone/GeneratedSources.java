package civiform.errorprone;

import com.google.errorprone.ErrorProneFlags;
import com.google.errorprone.VisitorState;
import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import javax.tools.JavaFileObject;

/**
 * Identifies generated sources so checks can skip them.
 *
 * <p>Generated code without a {@code @Generated} annotation, such as the Java sources Play
 * generates from {@code conf/routes}, isn't covered by {@code -XepDisableWarningsInGeneratedCode}.
 * sbt writes those sources under the project's {@code target} directory. The build passes that
 * directory as {@code -XepOpt:CiviForm:GeneratedSourceRoot=<file URI>}, and the project's base
 * directory as {@code -XepOpt:CiviForm:ProjectBase=<file URI>}. URIs keep a path containing spaces
 * from splitting the errorprone argument string.
 *
 * <p>sbt's incremental compiler, zinc, hands javac virtual files whose URIs look like {@code
 * vf://tmp/${BASE}/app/Foo.java} rather than real paths. {@code ProjectBase} is what {@code
 * ${BASE}} expands to.
 *
 * <p>Without {@code GeneratedSourceRoot}, no source is treated as generated.
 */
final class GeneratedSources {

  static final String ROOT_FLAG = "CiviForm:GeneratedSourceRoot";
  static final String BASE_FLAG = "CiviForm:ProjectBase";

  private static final String ZINC_SCHEME = "vf";
  private static final String ZINC_BASE_PREFIX = "/${BASE}/";

  private final Optional<Path> root;
  private final Optional<Path> base;

  GeneratedSources(ErrorProneFlags flags) {
    this.root = flags.get(ROOT_FLAG).map(GeneratedSources::fromFlag);
    this.base = flags.get(BASE_FLAG).map(GeneratedSources::fromFlag);
  }

  /** Returns true if the file being compiled lives under the generated source root. */
  boolean isGenerated(VisitorState state) {
    JavaFileObject sourceFile = state.getPath().getCompilationUnit().getSourceFile();
    if (root.isEmpty() || sourceFile == null) {
      return false;
    }

    return resolveSourcePath(sourceFile.toUri(), base)
        .map(path -> path.startsWith(root.get()))
        .orElse(false);
  }

  /**
   * Returns the real path of a source file, expanding zinc's {@code ${BASE}} placeholder against
   * {@code base}. Returns empty for a zinc URI that can't be resolved.
   */
  static Optional<Path> resolveSourcePath(URI uri, Optional<Path> base) {
    String path = uri.getPath();
    if (!ZINC_SCHEME.equals(uri.getScheme())) {
      return Optional.of(Path.of(path).normalize());
    }

    if (base.isEmpty() || !path.startsWith(ZINC_BASE_PREFIX)) {
      return Optional.empty();
    }

    return Optional.of(base.get().resolve(path.substring(ZINC_BASE_PREFIX.length())).normalize());
  }

  private static Path fromFlag(String uri) {
    return Path.of(URI.create(uri).getPath()).normalize();
  }
}
