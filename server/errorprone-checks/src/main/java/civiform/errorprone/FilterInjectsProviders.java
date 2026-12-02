package civiform.errorprone;

import static com.google.errorprone.BugPattern.LinkType.CUSTOM;
import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.errorprone.matchers.Description.NO_MATCH;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Type;

/**
 * Requires Play filters to inject a {@code Provider<>} of any dependency from the {@code services}
 * or {@code repository} packages, rather than the dependency itself.
 *
 * <p>Play builds filters when the server starts. A service or repository constructed at that point
 * may query the database, and if the database isn't ready the prod-mode server crash loops. See
 * https://github.com/civiform/civiform/pull/5376. Injecting a {@code Provider<>} defers
 * construction until the filter first handles a request.
 *
 * <p>A filter is any subclass of {@code play.mvc.EssentialFilter} (which includes {@code
 * play.mvc.Filter}) or {@code play.api.mvc.EssentialFilter}.
 */
@BugPattern(
    summary =
        "Filters must inject a Provider<> of services and repositories. Constructing them when"
            + " the server starts can access the database before it is ready and crash loop the"
            + " server.",
    severity = ERROR,
    linkType = CUSTOM,
    link = "https://github.com/civiform/civiform/pull/5376")
public final class FilterInjectsProviders extends BugChecker implements MethodTreeMatcher {

  private static final ImmutableList<String> FILTER_TYPES =
      ImmutableList.of("play.mvc.EssentialFilter", "play.api.mvc.EssentialFilter");

  private static final ImmutableSet<String> DATABASE_PACKAGE_ROOTS =
      ImmutableSet.of("services", "repository");

  @Override
  public Description matchMethod(MethodTree tree, VisitorState state) {
    MethodSymbol method = ASTHelpers.getSymbol(tree);
    if (!method.isConstructor() || !isFilter(method.enclClass(), state)) {
      return NO_MATCH;
    }

    for (VariableTree param : tree.getParameters()) {
      Type type = ASTHelpers.getType(param);
      if (type != null && isInDatabasePackage(type)) {
        state.reportMatch(
            buildDescription(param)
                .setMessage(
                    String.format(
                        "Inject Provider<%s> instead of %s. %s",
                        type.tsym.getSimpleName(), type.tsym.getSimpleName(), message()))
                .build());
      }
    }

    return NO_MATCH;
  }

  private static boolean isFilter(ClassSymbol clazz, VisitorState state) {
    return FILTER_TYPES.stream()
        .map(state::getTypeFromString)
        .anyMatch(
            filterType ->
                filterType != null && ASTHelpers.isSubtype(clazz.type, filterType, state));
  }

  private static boolean isInDatabasePackage(Type type) {
    if (type.tsym == null || type.tsym.packge() == null) {
      return false;
    }

    String pkg = type.tsym.packge().getQualifiedName().toString();
    return DATABASE_PACKAGE_ROOTS.stream()
        .anyMatch(root -> pkg.equals(root) || pkg.startsWith(root + "."));
  }
}
