package support.thymeleaf;

import static org.assertj.core.api.Assertions.fail;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.thymeleaf.dialect.AbstractProcessorDialect;
import org.thymeleaf.dialect.IDialect;
import org.thymeleaf.processor.IProcessor;
import org.thymeleaf.standard.StandardDialect;
import org.thymeleaf.testing.templateengine.engine.TestExecutor;
import org.thymeleaf.testing.templateengine.report.ConsoleTestReporter;
import org.thymeleaf.testing.templateengine.testable.ITestResult;
import views.tags.ButtonElementTagModelProcessor;
import views.tags.CheckboxElementTagModelProcessor;
import views.tags.InputElementTagModelProcessor;
import views.tags.RadioElementTagModelProcessor;
import views.tags.SelectElementTagModelProcessor;
import views.tags.TextAreaElementTagModelProcessor;

/**
 * Runs a thymeleaf-testing {@code .thtest} file (or a folder of them) and fails the JUnit test if
 * any of the contained tests did not match its expected output.
 *
 * <p>Test files live under {@code test/resources/thymeleaf/}. Paths are relative to the {@code
 * server/} directory, which is the working directory of the forked test JVM.
 *
 * <p>Production templates referenced from a test's {@code %INPUT} markup (e.g. {@code
 * ~{admin/shared/LegacySvgFragments :: iconDelete(...)}}) are resolved automatically against {@code
 * app/views/} by {@link AppViewsTestableResolver} — no {@code %INPUT[name]} declaration is needed
 * unless the test wants to substitute its own markup for a template.
 */
public final class ThymeleafFragmentTester {

  private static final String TEST_RESOURCE_ROOT = "test/resources/thymeleaf/";

  private static final IDialect CIVIFORM_FORM_DIALECT =
      new AbstractProcessorDialect("CiviForm", "cf", 10) {
        @Override
        public Set<IProcessor> getProcessors(String dialectPrefix) {
          return Set.of(
              new ButtonElementTagModelProcessor(getPrefix()),
              new CheckboxElementTagModelProcessor(getPrefix()),
              new InputElementTagModelProcessor(getPrefix()),
              new RadioElementTagModelProcessor(getPrefix()),
              new SelectElementTagModelProcessor(getPrefix()),
              new TextAreaElementTagModelProcessor(getPrefix()));
        }
      };

  private ThymeleafFragmentTester() {}

  /**
   * Executes the given test file or folder.
   *
   * @param path path under {@code test/resources/thymeleaf/}, e.g. {@code
   *     admin/shared/sharedFragments/markdownIndicator.thtest}
   */
  public static void run(String path) {
    ConsoleTestReporter reporter = new ConsoleTestReporter();

    // The single-argument TestExecutor constructor passes a null name to its own null-check.
    TestExecutor executor =
        new TestExecutor("ThymeleafFragmentTester", new NonWebProcessingContextBuilder());
    executor.setDialects(List.of(new StandardDialect(), CIVIFORM_FORM_DIALECT));
    executor.setTestableResolver(new AppViewsTestableResolver());
    executor.setReporter(reporter);
    executor.execute("file:" + TEST_RESOURCE_ROOT + path);

    if (reporter.isAllOK()) {
      return;
    }

    String failures =
        reporter.getAllTestNames().stream()
            .filter(testName -> !reporter.getResultByTestName(testName).isOK())
            .map(testName -> describe(testName, reporter.getResultByTestName(testName)))
            .collect(Collectors.joining("\n\n"));

    fail("Thymeleaf test(s) failed for %s:\n\n%s", path, failures);
  }

  private static String describe(String testName, ITestResult result) {
    StringBuilder description = new StringBuilder(testName);
    if (result.hasMessage()) {
      description.append('\n').append(result.getMessage());
    }
    if (result.hasThrowable()) {
      description.append('\n').append(result.getThrowable());
    }
    return description.toString();
  }
}
