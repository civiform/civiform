package views.admin;

import auth.CiviFormProfile;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableList;
import java.util.Optional;
import modules.ThymeleafModule;
import play.mvc.Http;
import services.BundledAssetsFinder;
import views.BaseView;
import views.BaseViewModel;
import views.LayoutTemplate;
import views.admin.shared.AdminCommonHeader;
import views.shared.LayoutDeps;
import views.shared.ScriptElementSettings;

/**
 * {@link TransitionalLayoutBaseView} is used to render the supplied Thymeleaf page template. This
 * view is tied to layout template {@link LayoutTemplate#TRANSITIONAL_LAYOUT}.
 *
 * <p>This view will be phased out during the admin redesign. It is here as a placeholder so the
 * primary template can change without affecting the earlier prototypes.
 *
 * @param <TModel> A class or record that implements {@link BaseViewModel}
 */
public abstract class TransitionalLayoutBaseView<TModel extends BaseViewModel>
    extends BaseView<TModel> {
  private final BundledAssetsFinder bundledAssetsFinder;
  protected final ProfileUtils profileUtils;

  public TransitionalLayoutBaseView(LayoutDeps layoutDeps) {
    super(layoutDeps.baseViewDeps());
    this.bundledAssetsFinder = layoutDeps.bundledAssetsFinder();
    this.profileUtils = layoutDeps.profileUtils();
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
        "adminCommonHeader",
        AdminCommonHeader.builder()
            .activeNavPage(activeNavigationPage())
            .isOnlyProgramAdmin(profile.isOnlyProgramAdmin())
            .isApiBridgeEnabled(settingsManifest.getApiBridgeEnabled(request))
            .build());
  }

  @Override
  protected final Optional<LayoutTemplate> layoutTemplate() {
    return Optional.of(LayoutTemplate.TRANSITIONAL_LAYOUT);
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
