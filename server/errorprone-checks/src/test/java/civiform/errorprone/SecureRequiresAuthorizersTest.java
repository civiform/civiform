package civiform.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class SecureRequiresAuthorizersTest {

  private final CompilationTestHelper compilationHelper =
      CompilationTestHelper.newInstance(SecureRequiresAuthorizers.class, getClass())
          .addSourceLines(
              "org/pac4j/play/java/Secure.java",
              "package org.pac4j.play.java;",
              "import java.lang.annotation.ElementType;",
              "import java.lang.annotation.Retention;",
              "import java.lang.annotation.RetentionPolicy;",
              "import java.lang.annotation.Target;",
              "@Retention(RetentionPolicy.RUNTIME)",
              "@Target({ElementType.METHOD, ElementType.TYPE})",
              "public @interface Secure {",
              "  String clients() default \"\";",
              "  String authorizers() default \"\";",
              "  String matchers() default \"\";",
              "}")
          .addSourceLines(
              "auth/Authorizers.java",
              "package auth;",
              "public final class Authorizers {",
              "  public static final class Labels {",
              "    public static final String CIVIFORM_ADMIN = \"civiform_admin\";",
              "  }",
              "}");

  @Test
  public void secureWithAuthorizers_isNotFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import auth.Authorizers;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  @Secure(authorizers = Authorizers.Labels.CIVIFORM_ADMIN)",
            "  public void constant() {}",
            "  @Secure(clients = \"x\", authorizers = \"applicant\")",
            "  public void literal() {}",
            "}")
        .doTest();
  }

  @Test
  public void secureWithoutAuthorizers_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  // BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "  @Secure",
            "  public void bare() {}",
            "  // BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "  @Secure()",
            "  public void emptyParens() {}",
            "  // BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "  @Secure(clients = \"x\")",
            "  public void otherAttributes() {}",
            "}")
        .doTest();
  }

  @Test
  public void message_includesExample() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  // BUG: Diagnostic matches: EXAMPLE",
            "  @Secure",
            "  public void action() {}",
            "}")
        .expectErrorMessage(
            "EXAMPLE",
            message ->
                withoutJavacIndent(message)
                    .contains(
                        "For example:\n\n"
                            + "  @Secure(authorizers = Authorizers.Labels.CIVIFORM_ADMIN)\n"
                            + "  public Result index(Http.Request request) { ... }"))
        .doTest();
  }

  @Test
  public void secureWithBlankAuthorizers_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  // BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "  @Secure(authorizers = \"\")",
            "  public void empty() {}",
            "  // BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "  @Secure(authorizers = \"  \")",
            "  public void blank() {}",
            "}")
        .doTest();
  }

  @Test
  public void classLevelSecureWithoutAuthorizers_isFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import org.pac4j.play.java.Secure;",
            "// BUG: Diagnostic contains: SecureRequiresAuthorizers",
            "@Secure",
            "public final class MyController {}")
        .doTest();
  }

  @Test
  public void classLevelSecureWithAuthorizers_isNotFlagged() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import auth.Authorizers;",
            "import org.pac4j.play.java.Secure;",
            "@Secure(authorizers = Authorizers.Labels.CIVIFORM_ADMIN)",
            "public final class MyController {",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void otherSecureAnnotations_areNotFlagged() {
    compilationHelper
        .addSourceLines("other/Secure.java", "package other;", "public @interface Secure {}")
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "public final class MyController {",
            "  @other.Secure",
            "  public void action() {}",
            "}")
        .doTest();
  }

  @Test
  public void suppressWarnings_allowsMissingAuthorizers() {
    compilationHelper
        .addSourceLines(
            "controllers/MyController.java",
            "package controllers;",
            "import org.pac4j.play.java.Secure;",
            "public final class MyController {",
            "  @SuppressWarnings(\"SecureRequiresAuthorizers\")",
            "  @Secure",
            "  public void action() {}",
            "}")
        .doTest();
  }

  /** javac indents each line after the first in a diagnostic by two spaces. */
  private static String withoutJavacIndent(String message) {
    return message.replace("\n  ", "\n");
  }
}
