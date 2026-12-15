package views.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static support.FakeRequestBuilder.fakeRequest;

import auth.ProfileUtils;
import controllers.LanguageUtils;
import controllers.WithMockedProfiles;
import java.time.Clock;
import modules.ThymeleafModule;
import org.junit.Before;
import org.junit.Test;
import org.thymeleaf.TemplateEngine;
import play.Environment;
import play.i18n.Messages;
import play.i18n.MessagesApi;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.settings.SettingsManifest;
import views.BaseViewModel;
import views.shared.BaseViewDeps;
import views.shared.LayoutDeps;

public final class TransitionalLayoutBaseViewTest extends WithMockedProfiles {
  private static final String PAGE_TEMPLATE =
      "../../test/views/admin/testTemplateWithoutScriptBlock.html";

  private record CustomViewModel() implements BaseViewModel {}

  private static final class CustomView extends TransitionalLayoutBaseView<CustomViewModel> {
    CustomView(LayoutDeps layoutDeps) {
      super(layoutDeps);
    }

    @Override
    protected String pageTitle(CustomViewModel model, Messages messages) {
      return "page-title-1";
    }

    @Override
    protected String pageTemplate() {
      return PAGE_TEMPLATE;
    }
  }

  @Before
  public void setup() {
    createGlobalAdminWithMockedProfile();
  }

  @Test
  public void render_includesSessionTimeoutModals_whenEnabled() {
    String result = render(/* sessionTimeoutEnabled= */ true);

    assertThat(result).contains("id=\"session-inactivity-warning-modal\"");
    assertThat(result).contains("id=\"session-length-warning-modal\"");
    assertThat(result).contains("id=\"session-timeout-messages\"");
    assertThat(result).contains("hx-post=\"/extend-session\"");
  }

  @Test
  public void render_omitsSessionTimeoutModals_whenDisabled() {
    String result = render(/* sessionTimeoutEnabled= */ false);

    assertThat(result).contains("page-content-1");
    assertThat(result).doesNotContain("session-inactivity-warning-modal");
    assertThat(result).doesNotContain("session-length-warning-modal");
  }

  @Test
  public void render_includesLegacyModalContainer() {
    String result = render(/* sessionTimeoutEnabled= */ false);

    assertThat(result).contains("id=\"modal-container\"");
    assertThat(result).contains("id=\"modal-glass-pane\"");
  }

  private String render(boolean sessionTimeoutEnabled) {
    SettingsManifest settingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(sessionTimeoutEnabled).when(settingsManifest).getSessionTimeoutEnabled();

    BaseViewDeps baseViewDeps =
        new BaseViewDeps(
            instanceOf(TemplateEngine.class),
            instanceOf(ThymeleafModule.PlayThymeleafContextFactory.class),
            settingsManifest,
            instanceOf(MessagesApi.class),
            instanceOf(Environment.class));
    LayoutDeps layoutDeps =
        new LayoutDeps(
            baseViewDeps,
            instanceOf(BundledAssetsFinder.class),
            instanceOf(ProfileUtils.class),
            new DeploymentType(/* isDev= */ false, /* isStaging= */ false),
            instanceOf(Clock.class),
            instanceOf(LanguageUtils.class));

    return new CustomView(layoutDeps).render(fakeRequest(), new CustomViewModel());
  }
}
