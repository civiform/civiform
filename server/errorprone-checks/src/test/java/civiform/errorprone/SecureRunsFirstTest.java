package civiform.errorprone;

import com.google.errorprone.BugCheckerRefactoringTestHelper;
import com.google.errorprone.CompilationTestHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class SecureRunsFirstTest {

  private static final String[] WITH = {
    "package play.mvc;",
    "import java.lang.annotation.ElementType;",
    "import java.lang.annotation.Retention;",
    "import java.lang.annotation.RetentionPolicy;",
    "import java.lang.annotation.Target;",
    "@Retention(RetentionPolicy.RUNTIME)",
    "@Target({ElementType.METHOD, ElementType.TYPE, ElementType.ANNOTATION_TYPE})",
    "public @interface With {",
    "  Class<?>[] value();",
    "}"
  };

  private static final String[] SECURE = {
    "package org.pac4j.play.java;",
    "import java.lang.annotation.ElementType;",
    "import java.lang.annotation.Retention;",
    "import java.lang.annotation.RetentionPolicy;",
    "import java.lang.annotation.Target;",
    "import play.mvc.With;",
    "@With(SecureAction.class)",
    "@Retention(RetentionPolicy.RUNTIME)",
    "@Target({ElementType.METHOD, ElementType.TYPE})",
    "public @interface Secure {",
    "  String authorizers() default \"\";",
    "}"
  };

  private static final String[] SECURE_ACTION = {
    "package org.pac4j.play.java;", "public final class SecureAction {}"
  };

  private static final String[] ACTIONS = {
    "package actions;",
    "public final class Actions {",
    "  public static final class AuditAction {}",
    "  public static final class LoadUserAction {}",
    "}"
  };

  private static final String[] AUDITED = {
    "package actions;",
    "import java.lang.annotation.Retention;",
    "import java.lang.annotation.RetentionPolicy;",
    "import play.mvc.With;",
    "@With(Actions.AuditAction.class)",
    "@Retention(RetentionPolicy.RUNTIME)",
    "public @interface Audited {}"
  };

  private static final String[] BODY_PARSER = {
    "package play.mvc;", "public @interface BodyParser {}"
  };

  private final CompilationTestHelper compilationHelper =
      CompilationTestHelper.newInstance(SecureRunsFirst.class, getClass())
          .addSourceLines("play/mvc/With.java", WITH)
          .addSourceLines("play/mvc/BodyParser.java", BODY_PARSER)
          .addSourceLines("org/pac4j/play/java/Secure.java", SECURE)
          .addSourceLines("org/pac4j/play/java/SecureAction.java", SECURE_ACTION)
          .addSourceLines("actions/Actions.java", ACTIONS)
          .addSourceLines("actions/Audited.java", AUDITED);

  private final BugCheckerRefactoringTestHelper refactoringHelper =
      BugCheckerRefactoringTestHelper.newInstance(SecureRunsFirst.class, getClass())
          .addInputLines("play/mvc/With.java", WITH)
          .expectUnchanged()
          .addInputLines("play/mvc/BodyParser.java", BODY_PARSER)
          .expectUnchanged()
          .addInputLines("org/pac4j/play/java/Secure.java", SECURE)
          .expectUnchanged()
          .addInputLines("org/pac4j/play/java/SecureAction.java", SECURE_ACTION)
          .expectUnchanged()
          .addInputLines("actions/Actions.java", ACTIONS)
          .expectUnchanged();

  @Test
  public void secureBeforeActions_isNotFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import actions.Actions.LoadUserAction;",
            "import actions.Audited;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.BodyParser;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @Secure(authorizers = \"admin\")",
            "  @With({AuditAction.class, LoadUserAction.class})",
            "  public void withArray() {}",
            "  @Secure(authorizers = \"admin\")",
            "  @Audited",
            "  public void withCustomAction() {}",
            "  @BodyParser",
            "  @Secure(authorizers = \"admin\")",
            "  @With(AuditAction.class)",
            "  public void nonActionAnnotationFirst() {}",
            "  @With(AuditAction.class)",
            "  public void noSecure() {}",
            "}")
        .doTest();
  }

  @Test
  public void withBeforeSecure_onMethod_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @With(AuditAction.class)",
            "  // BUG: Diagnostic contains: Declare @Secure before @With",
            "  @Secure(authorizers = \"admin\")",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void customActionBeforeSecure_onMethod_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Audited;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  @Audited",
            "  // BUG: Diagnostic contains: Declare @Secure before @Audited",
            "  @Secure(authorizers = \"admin\")",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void withBeforeSecure_onClass_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "@With(AuditAction.class)",
            "// BUG: Diagnostic contains: SecureRunsFirst",
            "@Secure(authorizers = \"admin\")",
            "public final class MyController {}")
        .doTest();
  }

  @Test
  public void methodActionUnderClassLevelSecure_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import actions.Audited;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "@Secure(authorizers = \"admin\")",
            "public final class MyController {",
            "  // BUG: Diagnostic contains: runs before the class-level @Secure",
            "  @With(AuditAction.class)",
            "  public void withAction() {}",
            "  // BUG: Diagnostic contains: runs before the class-level @Secure",
            "  @Audited",
            "  public void withCustomAction() {}",
            "  public void noAction() {}",
            "}")
        .doTest();
  }

  @Test
  public void methodActionUnderClassLevelSecure_withMethodSecureFirst_isNotFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "@Secure(authorizers = \"admin\")",
            "public final class MyController {",
            "  @Secure(authorizers = \"admin\")",
            "  @With(AuditAction.class)",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void declarationOrderMessage_includesFixedExample() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.BodyParser;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @BodyParser",
            "  @With(AuditAction.class)",
            "  // BUG: Diagnostic matches: EXAMPLE",
            "  @Secure(authorizers = \"admin\")",
            "  public void action() {}",
            "}")
        .expectErrorMessage(
            "EXAMPLE",
            message ->
                withoutJavacIndent(message)
                    .contains(
                        "For example:\n\n"
                            + "  @BodyParser\n"
                            + "  @Secure(authorizers = \"admin\")\n"
                            + "  @With(AuditAction.class)\n"
                            + "  void action(...) { ... }"))
        .doTest();
  }

  @Test
  public void classLevelSecureMessage_includesMethodSecureExample() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "@Secure(authorizers = \"admin\")",
            "public final class MyController {",
            "  // BUG: Diagnostic matches: EXAMPLE",
            "  @With(AuditAction.class)",
            "  public String action() { return \"\"; }",
            "}")
        .expectErrorMessage(
            "EXAMPLE",
            message ->
                withoutJavacIndent(message)
                    .contains(
                        "For example:\n\n"
                            + "  @Secure(authorizers = \"admin\")\n"
                            + "  @With(AuditAction.class)\n"
                            + "  String action(...) { ... }"))
        .doTest();
  }

  @Test
  public void suppressWarnings_allowsActionBeforeSecure() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @SuppressWarnings(\"SecureRunsFirst\")",
            "  @With(AuditAction.class)",
            "  @Secure(authorizers = \"admin\")",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void fix_movesSecureBeforeFirstAction() {
    refactoringHelper
        .addInputLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.BodyParser;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @BodyParser",
            "  @With(AuditAction.class)",
            "  @Secure(authorizers = \"admin\")",
            "  public void action() {}",
            "}")
        .addOutputLines(
            "controllers/MyController.java",
            "package controllers;",
            "import actions.Actions.AuditAction;",
            "import org.pac4j.play.java.Secure;",
            "import play.mvc.BodyParser;",
            "import play.mvc.With;",
            "public final class MyController {",
            "  @BodyParser",
            "  @Secure(authorizers = \"admin\")",
            "  @With(AuditAction.class)",
            "  public void action() {}",
            "}")
        .doTest();
  }

  /** javac indents each line after the first in a diagnostic by two spaces. */
  private static String withoutJavacIndent(String message) {
    return message.replace("\n  ", "\n");
  }
}
