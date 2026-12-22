package civiform.errorprone;

import static com.google.errorprone.BugPattern.LinkType.CUSTOM;
import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.errorprone.matchers.Description.NO_MATCH;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.ClassTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.fixes.SuggestedFix;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Requires pac4j's {@code @Secure} to run before any other Play action composed onto the same
 * controller action.
 *
 * <p>{@code @Secure} is meta-annotated with {@code @With(SecureAction.class)}, so Play composes it
 * like any other action. On one element, declaration order is execution order: the first action
 * annotation wraps the rest and runs first. An action declared before {@code @Secure} runs for
 * requests that fail authentication or authorization, and can't use the signed in profile.
 *
 * <p>The check reports two cases:
 *
 * <ul>
 *   <li>On a method or class, an action annotation ({@code @With}, or any annotation meta-annotated
 *       with {@code @With}) declared before {@code @Secure}. The fix moves {@code @Secure} first.
 *   <li>On a method of a class with a class-level {@code @Secure}, an action annotation when the
 *       method has no {@code @Secure} of its own. With Play's default {@code
 *       play.http.actionComposition.controllerAnnotationsFirst = false}, method-level actions run
 *       before class-level ones, so the method's action runs before the class's {@code @Secure}.
 * </ul>
 *
 * <p>An action that must run for every request, signed in or not (request logging, rate limiting),
 * opts out with {@code @SuppressWarnings("SecureRunsFirst")}.
 */
@BugPattern(
    summary =
        "@Secure must run before other actions on a controller action. An action that runs first"
            + " also runs for requests that fail authentication or authorization, and can't use"
            + " the signed in profile.",
    severity = ERROR,
    linkType = CUSTOM,
    link = "https://www.playframework.com/documentation/latest/JavaActionsComposition")
public final class SecureRunsFirst extends BugChecker
    implements ClassTreeMatcher, MethodTreeMatcher {

  private static final String SECURE_ANNOTATION = "org.pac4j.play.java.Secure";

  private static final String WITH_ANNOTATION = "play.mvc.With";

  @Override
  public Description matchClass(ClassTree tree, VisitorState state) {
    return checkDeclarationOrder(
        tree.getModifiers(), "class " + tree.getSimpleName() + " { ... }", state);
  }

  @Override
  public Description matchMethod(MethodTree tree, VisitorState state) {
    ModifiersTree modifiers = tree.getModifiers();
    String declaration = methodDeclaration(tree, state);
    if (findSecure(modifiers.getAnnotations(), state).isPresent()) {
      return checkDeclarationOrder(modifiers, declaration, state);
    }

    ClassSymbol enclosingClass = ASTHelpers.getSymbol(tree).enclClass();
    if (enclosingClass == null
        || !ASTHelpers.hasAnnotation(enclosingClass, SECURE_ANNOTATION, state)) {
      return NO_MATCH;
    }

    // Suggest repeating the class's @Secure on the method, ahead of its actions.
    String classSecure =
        Optional.ofNullable(state.findEnclosing(ClassTree.class))
            .flatMap(classTree -> findSecure(classTree.getModifiers().getAnnotations(), state))
            .map(state::getSourceForNode)
            .orElse("@Secure(authorizers = ...)");
    ImmutableList<String> fixedOrder =
        ImmutableList.<String>builder()
            .add(classSecure)
            .addAll(modifiers.getAnnotations().stream().map(state::getSourceForNode).iterator())
            .build();

    for (AnnotationTree annotation : modifiers.getAnnotations()) {
      if (isAction(annotation, state)) {
        state.reportMatch(
            buildDescription(annotation)
                .setMessage(
                    String.format(
                        "@%s runs before the class-level @Secure, because Play runs method-level"
                            + " actions before class-level ones by default. Add @Secure to the"
                            + " method before it. %s%s",
                        state.getSourceForNode(annotation.getAnnotationType()),
                        message(),
                        example(fixedOrder, declaration)))
                .build());
      }
    }

    return NO_MATCH;
  }

  /** Reports {@code @Secure} if any action annotation is declared before it on the element. */
  private Description checkDeclarationOrder(
      ModifiersTree modifiers, String declaration, VisitorState state) {
    List<? extends AnnotationTree> annotations = modifiers.getAnnotations();
    Optional<AnnotationTree> secure = findSecure(annotations, state);
    if (secure.isEmpty()) {
      return NO_MATCH;
    }

    ImmutableList<AnnotationTree> actionsBeforeSecure =
        annotations.subList(0, annotations.indexOf(secure.get())).stream()
            .filter(annotation -> isAction(annotation, state))
            .collect(ImmutableList.toImmutableList());
    if (actionsBeforeSecure.isEmpty()) {
      return NO_MATCH;
    }

    AnnotationTree firstAction = actionsBeforeSecure.get(0);
    List<AnnotationTree> fixedOrder = new ArrayList<>(annotations);
    fixedOrder.remove(secure.get());
    fixedOrder.add(fixedOrder.indexOf(firstAction), secure.get());

    SuggestedFix fix =
        SuggestedFix.builder()
            .delete(secure.get())
            .prefixWith(
                firstAction,
                state.getSourceForNode(secure.get()) + separatorBefore(firstAction, state))
            .build();

    return buildDescription(secure.get())
        .setMessage(
            String.format(
                "Declare @Secure before @%s. %s%s",
                state.getSourceForNode(firstAction.getAnnotationType()),
                message(),
                example(
                    fixedOrder.stream()
                        .map(state::getSourceForNode)
                        .collect(ImmutableList.toImmutableList()),
                    declaration)))
        .addFix(fix)
        .build();
  }

  /** A code sample showing the annotations, one a line, above the declaration. */
  private static String example(ImmutableList<String> annotations, String declaration) {
    StringBuilder example = new StringBuilder("\n\nFor example:\n\n");
    for (String annotation : annotations) {
      example.append("  ").append(annotation).append('\n');
    }

    return example.append("  ").append(declaration).toString();
  }

  private static String methodDeclaration(MethodTree tree, VisitorState state) {
    String returnType =
        tree.getReturnType() == null ? "" : state.getSourceForNode(tree.getReturnType()) + " ";
    return returnType + tree.getName() + "(...) { ... }";
  }

  private static Optional<AnnotationTree> findSecure(
      List<? extends AnnotationTree> annotations, VisitorState state) {
    return annotations.stream()
        .filter(annotation -> isAnnotationType(annotation, SECURE_ANNOTATION))
        .map(annotation -> (AnnotationTree) annotation)
        .findFirst();
  }

  /** Whether the annotation composes a Play action, other than {@code @Secure} itself. */
  private static boolean isAction(AnnotationTree annotation, VisitorState state) {
    if (isAnnotationType(annotation, SECURE_ANNOTATION)) {
      return false;
    }

    Symbol type = ASTHelpers.getSymbol(annotation.getAnnotationType());
    return type != null
        && (type.getQualifiedName().contentEquals(WITH_ANNOTATION)
            || ASTHelpers.hasAnnotation(type, WITH_ANNOTATION, state));
  }

  private static boolean isAnnotationType(AnnotationTree annotation, String qualifiedName) {
    Symbol type = ASTHelpers.getSymbol(annotation.getAnnotationType());
    return type != null && type.getQualifiedName().contentEquals(qualifiedName);
  }

  /**
   * The text to put between the moved {@code @Secure} and the annotation after it: a new line at
   * the same indentation when the annotation starts its line, otherwise a space.
   */
  private static String separatorBefore(AnnotationTree annotation, VisitorState state) {
    CharSequence source = state.getSourceCode();
    int start = ASTHelpers.getStartPosition(annotation);
    int lineStart = start;
    while (lineStart > 0 && source.charAt(lineStart - 1) != '\n') {
      lineStart--;
    }

    String prefix = source.subSequence(lineStart, start).toString();
    return prefix.isBlank() ? "\n" + prefix : " ";
  }
}
