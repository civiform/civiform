package views.admin;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.CiviFormProfile;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableList;
import controllers.LanguageUtils;
import java.time.Clock;
import java.util.Optional;
import modules.ThymeleafModule;
import play.i18n.Lang;
import play.mvc.Http;
import services.BundledAssetsFinder;
import services.DeploymentType;
import views.BaseView;
import views.BaseViewModel;
import views.LayoutTemplate;
import views.admin.shared.AdminCommonHeader;
import views.admin.shared.AdminLanguageSelector;
import views.admin.shared.Footer;
import views.shared.DemoBanner;
import views.shared.LayoutDeps;
import views.shared.ScriptElementSettings;

/**
 * {@link AdminLayoutBaseView} is used to render the supplied Thymeleaf page template. This view is
 * tied to layout template {@link LayoutTemplate#ADMIN_LAYOUT}.
 *
 * @param <TModel> A class or record that implements {@link BaseViewModel}
 */
public abstract class AdminLayoutBaseView<TModel extends BaseViewModel> extends BaseView<TModel> {
  protected final BundledAssetsFinder bundledAssetsFinder;
  protected final ProfileUtils profileUtils;
  protected final DeploymentType deploymentType;
  protected final Clock clock;
  protected final LanguageUtils languageUtils;

  public AdminLayoutBaseView(LayoutDeps layoutDeps) {
    checkNotNull(layoutDeps);
    super(layoutDeps.baseViewDeps());
    this.bundledAssetsFinder = layoutDeps.bundledAssetsFinder();
    this.profileUtils = layoutDeps.profileUtils();
    this.deploymentType = layoutDeps.deploymentType();
    this.clock = layoutDeps.clock();
    this.languageUtils = layoutDeps.languageUtils();
  }

  /** Override to set the active page for top header navigation. */
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.NULL_PAGE;
  }

  @Override
  protected void customizeContext(
      Http.Request request, ThymeleafModule.PlayThymeleafContext context) {
    CiviFormProfile profile = profileUtils.currentUserProfile(request);

    context.setVariable("showSessionTimeoutModals", settingsManifest.getSessionTimeoutEnabled());
    context.setVariable(
        "extendSessionUrl", controllers.routes.SessionController.extendSession().url());

    context.setVariable(
        "demoBanner",
        DemoBanner.create(
            settingsManifest,
            request,
            Optional.of(profile),
            deploymentType.isDevOrStaging(),
            clock));

    context.setVariable(
        "adminCommonHeader",
        AdminCommonHeader.builder()
            .activeNavPage(activeNavigationPage())
            .isOnlyProgramAdmin(profile.isOnlyProgramAdmin())
            .isApiBridgeEnabled(settingsManifest.getApiBridgeEnabled(request))
            .build());

    context.setVariable("adminLanguageSelector", buildLanguageSelector(request, profile));

    // Set values for the footer
    context.setVariable(
        "footer",
        Footer.builder()
            .technicalSupportEmail(
                settingsManifest
                    .getSupportEmailAddress(request)
                    .orElse("SUPPORT EMAIL ADDRESS MISSING"))
            .build());
  }

  /**
   * Builds the header language selector. It posts to the same endpoint as the applicant selector,
   * which saves the choice on the admin's own applicant and sets the language cookie.
   */
  private AdminLanguageSelector buildLanguageSelector(
      Http.Request request, CiviFormProfile profile) {
    Lang preferredLanguage = languageUtils.getPreferredLanguage(request);
    long applicantId =
        profileUtils.getApplicantId(request).orElseGet(() -> profile.getApplicant().join().id);

    // Pages rendered from a POST, such as a form with validation errors, can't be returned to
    // with a GET, so send the admin to their home page instead.
    String redirectUrl =
        request.method().equals("GET")
            ? request.uri()
            : controllers.routes.HomeController.index().url();

    ImmutableList<AdminLanguageSelector.LanguageOption> languageOptions =
        languageUtils.getApplicantEnabledLanguages().stream()
            .map(
                lang ->
                    new AdminLanguageSelector.LanguageOption(
                        lang.code(),
                        languageUtils.getDisplayString(lang.toLocale()),
                        lang.equals(preferredLanguage)
                            ? Optional.empty()
                            : Optional.of(
                                lang.toLocale().getDisplayLanguage(preferredLanguage.toLocale()))))
            .collect(ImmutableList.toImmutableList());

    return AdminLanguageSelector.builder()
        .updateLanguageUrl(
            controllers.applicant.routes.ApplicantInformationController.setLangFromSwitcher(
                    applicantId)
                .url())
        .redirectUrl(redirectUrl)
        .preferredLanguageCode(preferredLanguage.code())
        .languageOptions(languageOptions)
        .build();
  }

  @Override
  protected final Optional<LayoutTemplate> layoutTemplate() {
    return Optional.of(LayoutTemplate.ADMIN_LAYOUT);
  }

  @Override
  protected final ImmutableList<String> getSiteStylesheets() {
    return ImmutableList.<String>builder()
        .add(bundledAssetsFinder.getUswdsStylesheet())
        .add(bundledAssetsFinder.getMapLibreGLStylesheet())
        .build();
  }

  @Override
  protected final ImmutableList<ScriptElementSettings> getSiteHeadScripts() {
    var builder = ImmutableList.<ScriptElementSettings>builder();

    if (bundledAssetsFinder.useBundlerDevServer()) {
      builder.add(ScriptElementSettings.builder().src(bundledAssetsFinder.viteClientUrl()).build());
    }

    return builder
        .add(
            ScriptElementSettings.builder()
                .src(bundledAssetsFinder.getUswdsJsInit())
                .type("text/javascript")
                .build())
        .add(ScriptElementSettings.builder().src(bundledAssetsFinder.getAdminJsBundle()).build())
        .build();
  }

  @Override
  protected final ImmutableList<ScriptElementSettings> getSiteBodyScripts() {
    return ImmutableList.<ScriptElementSettings>builder()
        .add(ScriptElementSettings.builder().src(bundledAssetsFinder.getUswdsJsBundle()).build())
        .build();
  }
}
