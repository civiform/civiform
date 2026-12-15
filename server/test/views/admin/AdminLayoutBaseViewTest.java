package views.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;

import auth.CiviFormProfile;
import auth.ProfileFactory;
import auth.ProfileUtils;
import com.google.common.collect.ImmutableList;
import controllers.LanguageUtils;
import controllers.WithMockedProfiles;
import java.time.Clock;
import java.util.Optional;
import modules.ThymeleafModule;
import org.junit.Before;
import org.junit.Test;
import org.thymeleaf.TemplateEngine;
import play.Environment;
import play.i18n.Langs;
import play.i18n.Messages;
import play.i18n.MessagesApi;
import play.mvc.Http;
import repository.AccountRepository;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.settings.SettingsManifest;
import views.BaseViewModel;
import views.shared.BaseViewDeps;
import views.shared.LayoutDeps;

public final class AdminLayoutBaseViewTest extends WithMockedProfiles {
  protected record CustomViewModel() implements BaseViewModel {}

  public static final class CustomView extends AdminLayoutBaseView<CustomViewModel> {
    private final String pageTemplate;

    public CustomView(LayoutDeps layoutDeps, String pageTemplate) {
      super(layoutDeps);
      this.pageTemplate = pageTemplate;
    }

    @Override
    protected String pageTitle(CustomViewModel model, Messages messages) {
      return "page-title-1";
    }

    @Override
    protected String pageTemplate() {
      return pageTemplate;
    }
  }

  private CustomView createView(String pageTemplate) {
    return new CustomView(instanceOf(LayoutDeps.class), pageTemplate);
  }

  private LayoutDeps createLayoutDeps(
      SettingsManifest settingsManifest, ProfileUtils profileUtils, boolean isDev) {
    BaseViewDeps baseViewDeps =
        new BaseViewDeps(
            instanceOf(TemplateEngine.class),
            instanceOf(ThymeleafModule.PlayThymeleafContextFactory.class),
            settingsManifest,
            instanceOf(MessagesApi.class),
            instanceOf(Environment.class));
    return new LayoutDeps(
        baseViewDeps,
        instanceOf(BundledAssetsFinder.class),
        profileUtils,
        new DeploymentType(/* isDev= */ isDev, /* isStaging= */ false),
        instanceOf(Clock.class),
        new LanguageUtils(
            instanceOf(AccountRepository.class),
            instanceOf(Langs.class),
            settingsManifest,
            instanceOf(MessagesApi.class)));
  }

  private SettingsManifest createDemoSettingsManifest() {
    SettingsManifest mockSettingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(Optional.of("demo")).when(mockSettingsManifest).getBannerType(any());
    doReturn(Optional.of("TestCity"))
        .when(mockSettingsManifest)
        .getWhitelabelCivicEntityShortName(any());
    return mockSettingsManifest;
  }

  @Before
  public void setup() {
    createGlobalAdminWithMockedProfile();
  }

  @Test
  public void render_page_with_script_block_smoke_test() {
    CustomView customView = createView("../../test/views/admin/testTemplateWithScriptBlock.html");
    assertThat(customView).isNotNull();

    String result = customView.render(fakeRequest(), new CustomViewModel());

    assertThat(result).isNotNull();
    assertThat(result.isBlank()).isFalse();
    assertThat(result).contains("-uswds_css.min.css");
    assertThat(result).contains("-uswdsinit_js.bundle.js");
    assertThat(result).contains("-uswds.min.js");
    assertThat(result).contains("-admin.bundle.js");
    assertThat(result).contains("page-title-1");
    assertThat(result).contains("page-content-1");
    assertThat(result).contains("page-scripts-1");
  }

  @Test
  public void render_page_without_script_block_smoke_test() {
    CustomView customView =
        createView("../../test/views/admin/testTemplateWithoutScriptBlock.html");
    assertThat(customView).isNotNull();

    String result = customView.render(fakeRequest(), new CustomViewModel());

    assertThat(result).isNotNull();
    assertThat(result.isBlank()).isFalse();
    assertThat(result).contains("-uswds_css.min.css");
    assertThat(result).contains("-uswdsinit_js.bundle.js");
    assertThat(result).contains("-uswds.min.js");
    assertThat(result).contains("-admin.bundle.js");
    assertThat(result).contains("page-title-1");
    assertThat(result).contains("page-content-1");
    assertThat(result).doesNotContain("page-scripts-1");
  }

  @Test
  public void render_demo_banner_highlights_active_civiform_admin_role() {
    // AdminLayout only shows the demo banner on post migration pages.
    SettingsManifest mockSettingsManifest = createDemoSettingsManifest();
    doReturn(true).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());

    LayoutDeps layoutDeps =
        createLayoutDeps(mockSettingsManifest, instanceOf(ProfileUtils.class), true);

    CustomView customView =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html");
    String result = customView.render(fakeRequest(), new CustomViewModel());

    assertThat(result).contains("cf-demo-banner");
    assertThat(result).contains("aria-label=\"Demo mode information\"");
    assertThat(result).contains("Demo: TestCity");
    assertThat(result).contains("View as:");
    assertThat(result)
        .containsPattern(
            "<a\\s+href=\"/logout\"\\s+class=\"usa-button"
                + " usa-button--outline\"\\s+id=\"resident\"\\s*>Resident</a");
    assertThat(result)
        .containsPattern(
            "<div\\s+class=\"usa-button\"\\s+id=\"admin\"\\s*>\\s*<span>Civiform"
                + " Admin</span\\s*><span\\s+class=\"usa-sr-only\">");
    assertThat(result)
        .containsPattern(
            "class=\"usa-button usa-button--outline\"\\s+id=\"program-admin\"\\s*>Program"
                + " Admin</a");
    assertThat(result)
        .containsPattern(
            "class=\"usa-button"
                + " usa-button--outline\"\\s+id=\"trusted-intermediary\"\\s*>Trusted"
                + " Intermediary</a");
    assertThat(result).contains("/assets/Images/uswds/sprite.svg#settings");
  }

  @Test
  public void render_demo_banner_highlights_active_program_admin_role() {
    // AdminLayout only shows the demo banner on post migration pages.
    SettingsManifest mockSettingsManifest = createDemoSettingsManifest();
    doReturn(true).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());

    ProfileFactory profileFactory = instanceOf(ProfileFactory.class);
    CiviFormProfile programAdminProfile =
        profileFactory.wrapProfileData(profileFactory.createNewProgramAdmin());
    ProfileUtils mockProfileUtils = instanceOf(ProfileUtils.class);
    when(mockProfileUtils.currentUserProfile(any())).thenReturn(programAdminProfile);

    LayoutDeps layoutDeps = createLayoutDeps(mockSettingsManifest, mockProfileUtils, true);

    CustomView customView =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html");
    String result = customView.render(fakeRequest(), new CustomViewModel());

    assertThat(result).contains("cf-demo-banner");
    assertThat(result)
        .containsPattern(
            "<a\\s+href=\"/logout\"\\s+class=\"usa-button"
                + " usa-button--outline\"\\s+id=\"resident\"\\s*>Resident</a");
    assertThat(result)
        .containsPattern(
            "class=\"usa-button usa-button--outline\"\\s+id=\"admin\"\\s*>Civiform Admin</a");
    assertThat(result)
        .containsPattern(
            "<div\\s+class=\"usa-button\"\\s+id=\"program-admin\"\\s*>\\s*<span>Program"
                + " Admin</span\\s*><span\\s+class=\"usa-sr-only\">");
  }

  @Test
  public void render_languageSelector_postsToTheAdminsApplicant() {
    SettingsManifest mockSettingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(true).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());

    LayoutDeps layoutDeps =
        createLayoutDeps(mockSettingsManifest, instanceOf(ProfileUtils.class), false);
    Http.Request request = fakeRequestBuilder().location("GET", "/admin/programs?q=1").build();
    long applicantId =
        instanceOf(ProfileUtils.class).currentUserProfile(request).getApplicant().join().id;

    String result =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html")
            .render(request, new CustomViewModel());

    assertThat(result).contains("id=\"select-language-menu\"");
    assertThat(result).contains("action=\"/applicants/" + applicantId + "\"");
    assertThat(result).contains("value=\"/admin/programs?q=1\" name=\"redirectLink\"");
    assertThat(result).contains("id=\"select-language-en-US\"");
    assertThat(result).contains("id=\"select-language-es-US\"");
    assertThat(result).contains("<span lang=\"es-US\">Español</span>");
    // Screen readers also hear each other language named in the current language.
    assertThat(result).contains("<span lang=\"en-US\" class=\"usa-sr-only\">Spanish</span>");
  }

  @Test
  public void render_languageSelector_redirectsHomeFromNonGetRequests() {
    SettingsManifest mockSettingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(true).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());

    LayoutDeps layoutDeps =
        createLayoutDeps(mockSettingsManifest, instanceOf(ProfileUtils.class), false);
    Http.Request request = fakeRequestBuilder().location("POST", "/admin/programs").build();

    String result =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html")
            .render(request, new CustomViewModel());

    assertThat(result).contains("value=\"/\" name=\"redirectLink\"");
  }

  @Test
  public void render_languageSelector_hiddenWithOneEnabledLanguage() {
    SettingsManifest mockSettingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(true).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());
    doReturn(Optional.of(ImmutableList.of("en-US")))
        .when(mockSettingsManifest)
        .getCiviformApplicantEnabledLanguages();

    LayoutDeps layoutDeps =
        createLayoutDeps(mockSettingsManifest, instanceOf(ProfileUtils.class), false);

    String result =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html")
            .render(fakeRequest(), new CustomViewModel());

    assertThat(result).doesNotContain("select-language-menu");
  }

  @Test
  public void render_languageSelector_hiddenWithoutRedesign() {
    SettingsManifest mockSettingsManifest = spy(instanceOf(SettingsManifest.class));
    doReturn(false).when(mockSettingsManifest).getAdminUiMigrationUxRedesignScEnabled(any());

    LayoutDeps layoutDeps =
        createLayoutDeps(mockSettingsManifest, instanceOf(ProfileUtils.class), false);

    String result =
        new CustomView(layoutDeps, "../../test/views/admin/testTemplateWithoutScriptBlock.html")
            .render(fakeRequest(), new CustomViewModel());

    assertThat(result).doesNotContain("select-language-menu");
  }
}
