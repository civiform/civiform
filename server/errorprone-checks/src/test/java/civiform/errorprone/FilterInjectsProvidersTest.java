package civiform.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class FilterInjectsProvidersTest {

  private final CompilationTestHelper compilationHelper =
      CompilationTestHelper.newInstance(FilterInjectsProviders.class, getClass())
          .addSourceLines(
              "play/api/mvc/EssentialFilter.java",
              "package play.api.mvc;",
              "public interface EssentialFilter {}")
          .addSourceLines(
              "play/mvc/EssentialFilter.java",
              "package play.mvc;",
              "public abstract class EssentialFilter implements play.api.mvc.EssentialFilter {}")
          .addSourceLines(
              "play/mvc/Filter.java",
              "package play.mvc;",
              "public abstract class Filter extends EssentialFilter {}")
          .addSourceLines(
              "services/settings/SettingsService.java",
              "package services.settings;",
              "public final class SettingsService {}")
          .addSourceLines("services/Clock.java", "package services;", "public final class Clock {}")
          .addSourceLines(
              "repository/AccountRepository.java",
              "package repository;",
              "public final class AccountRepository {}")
          .addSourceLines(
              "servicesextra/Helper.java",
              "package servicesextra;",
              "public final class Helper {}");

  @Test
  public void essentialFilter_injectingServicesAndRepositories_isFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import play.mvc.EssentialFilter;",
            "import repository.AccountRepository;",
            "import services.Clock;",
            "import services.settings.SettingsService;",
            "public final class MyFilter extends EssentialFilter {",
            "  public MyFilter(",
            "      // BUG: Diagnostic contains: Provider<SettingsService>",
            "      SettingsService settingsService,",
            "      // BUG: Diagnostic contains: Provider<AccountRepository>",
            "      AccountRepository accountRepository,",
            "      // BUG: Diagnostic contains: Provider<Clock>",
            "      Clock clock,",
            "      String other) {}",
            "}")
        .doTest();
  }

  @Test
  public void filterSubclasses_areFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import play.mvc.Filter;",
            "import services.settings.SettingsService;",
            "public final class MyFilter extends Filter {",
            "  // BUG: Diagnostic contains: FilterInjectsProviders",
            "  public MyFilter(SettingsService settingsService) {}",
            "}")
        .doTest();
  }

  @Test
  public void scalaEssentialFilterImplementations_areFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import services.settings.SettingsService;",
            "public final class MyFilter implements play.api.mvc.EssentialFilter {",
            "  // BUG: Diagnostic contains: FilterInjectsProviders",
            "  public MyFilter(SettingsService settingsService) {}",
            "}")
        .doTest();
  }

  @Test
  public void providers_areNotFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import javax.inject.Provider;",
            "import play.mvc.EssentialFilter;",
            "import repository.AccountRepository;",
            "import services.settings.SettingsService;",
            "public final class MyFilter extends EssentialFilter {",
            "  public MyFilter(",
            "      Provider<SettingsService> settingsService,",
            "      Provider<AccountRepository> accountRepository) {}",
            "}")
        .doTest();
  }

  @Test
  public void otherPackages_areNotFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import play.mvc.EssentialFilter;",
            "import servicesextra.Helper;",
            "public final class MyFilter extends EssentialFilter {",
            "  public MyFilter(Helper helper, java.util.concurrent.Executor exec) {}",
            "}")
        .doTest();
  }

  @Test
  public void nonFilterClasses_areNotFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/Helper.java",
            "package filters;",
            "import services.settings.SettingsService;",
            "public final class Helper {",
            "  public Helper(SettingsService settingsService) {}",
            "}")
        .doTest();
  }

  @Test
  public void nonConstructorMethods_areNotFlagged() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import play.mvc.EssentialFilter;",
            "import services.settings.SettingsService;",
            "public final class MyFilter extends EssentialFilter {",
            "  void use(SettingsService settingsService) {}",
            "}")
        .doTest();
  }

  @Test
  public void suppressWarnings_allowsDirectInjection() {
    compilationHelper
        .addSourceLines(
            "filters/MyFilter.java",
            "package filters;",
            "import play.mvc.EssentialFilter;",
            "import services.settings.SettingsService;",
            "public final class MyFilter extends EssentialFilter {",
            "  @SuppressWarnings(\"FilterInjectsProviders\")",
            "  public MyFilter(SettingsService settingsService) {}",
            "}")
        .doTest();
  }
}
