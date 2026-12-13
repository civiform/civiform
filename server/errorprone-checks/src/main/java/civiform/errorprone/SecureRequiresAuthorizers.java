package civiform.errorprone;

import static com.google.errorprone.BugPattern.LinkType.NONE;
import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.errorprone.matchers.Description.NO_MATCH;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.AnnotationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AnnotationTree;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.ExecutableElement;

/**
 * Requires every pac4j {@code @Secure} annotation to set {@code authorizers} to a non-blank value.
 *
 * <p>Applies to {@code @Secure} on both controller action methods and controller classes. A
 * class-level {@code @Secure} covers every action in the class, so it needs authorizers just as
 * much as a method-level one.
 *
 * <p>Without {@code authorizers}, {@code @Secure} only checks that the request has a profile, so
 * any signed in user, including a guest applicant, can call the action. Naming the authorizer makes
 * the access decision explicit at every action.
 */
@BugPattern(
    summary =
        "@Secure must set authorizers. Without it, any user with a profile can call the action."
            + " Use a value from Authorizers.Labels.",
    severity = ERROR,
    linkType = NONE)
public final class SecureRequiresAuthorizers extends BugChecker implements AnnotationTreeMatcher {

  private static final String SECURE_ANNOTATION = "org.pac4j.play.java.Secure";

  private static final String AUTHORIZERS = "authorizers";

  private static final String EXAMPLE =
      String.join(
          "\n",
          "",
          "",
          "For example:",
          "",
          "  @Secure(authorizers = Authorizers.Labels.CIVIFORM_ADMIN)",
          "  public Result index(Http.Request request) { ... }");

  @Override
  public Description matchAnnotation(AnnotationTree tree, VisitorState state) {
    AnnotationMirror annotation = ASTHelpers.getAnnotationMirror(tree);
    if (annotation == null
        || !annotation.getAnnotationType().toString().equals(SECURE_ANNOTATION)) {
      return NO_MATCH;
    }

    return hasAuthorizers(annotation)
        ? NO_MATCH
        : buildDescription(tree).setMessage(message() + EXAMPLE).build();
  }

  /** Whether {@code authorizers} is set explicitly to a non-blank string. */
  private static boolean hasAuthorizers(AnnotationMirror annotation) {
    for (var entry : annotation.getElementValues().entrySet()) {
      ExecutableElement element = entry.getKey();
      if (!element.getSimpleName().contentEquals(AUTHORIZERS)) {
        continue;
      }

      AnnotationValue value = entry.getValue();
      return value.getValue() instanceof String authorizers && !authorizers.isBlank();
    }

    return false;
  }
}
