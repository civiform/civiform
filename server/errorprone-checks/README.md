# CiviForm errorprone checks

Custom [errorprone](https://errorprone.info) checks that run when sbt compiles
the server's `app/` code. A violation fails the build like any other compile
error.

## Checks

| Check                       | What it enforces                                                                                                           |
| --------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| `FinalOrAbstractClass`      | Classes are `final` or `abstract`. Opt out with `@SuppressWarnings("FinalOrAbstractClass")`.                               |
| `FilterInjectsProviders`    | Play filter constructors inject a `Provider<>` of `services` and `repository` types, not the type itself.                  |
| `SecureRequiresAuthorizers` | pac4j `@Secure` on a method or class sets `authorizers` to a non-blank value.                                              |
| `SecureRunsFirst`           | `@Secure` is declared before other action annotations, and a class-level `@Secure` isn't preceded by method-level actions. |

## Adding a check

1. Add a class to `src/main/java/civiform/errorprone/` that extends
   `BugChecker`, implements the matcher interface for the tree you care about
   (`ClassTreeMatcher`, `MethodInvocationTreeMatcher`, ...), and is annotated
   with `@BugPattern`. The class name is the check name. `FinalOrAbstractClass`
   is a small example.
2. Register it by adding its fully qualified name to
   `src/main/resources/META-INF/services/com.google.errorprone.bugpatterns.BugChecker`.
3. Add a test in `src/test/java/civiform/errorprone/` using
   `CompilationTestHelper`, and `BugCheckerRefactoringTestHelper` if the check
   suggests a fix.
4. Registered checks run at their `@BugPattern` severity in both `app/` and
   `test/` code, with no change to `server/build.sbt`. To run a check at a
   different severity, add `-Xep:<CheckName>:<SEVERITY>` to
   `customCheckOptions` in `server/build.sbt`.

Skip generated code (Play routes, AutoValue) by building a `GeneratedSources`
from the check's injected `ErrorProneFlags` and calling `isGenerated(state)`. It
skips sources under the directory the build passes in
`-XepOpt:CiviForm:GeneratedSourceRoot`, which is the server's `target/`. The
build also passes `-XepOpt:CiviForm:ProjectBase` so the check can resolve the
`${BASE}` placeholder in the virtual file URIs zinc hands to javac.

## Running the tests

From `server/`:

```sh
sbt errorproneChecks/test
```

The root project aggregates this one, so `sbt test` runs these tests too.
