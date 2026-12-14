package views.admin;

import com.google.inject.Inject;
import play.i18n.MessagesApi;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.TranslationLocales;
import services.settings.SettingsManifest;

public final class AdminLayoutFactory {

  private final SettingsManifest settingsManifest;
  private final TranslationLocales translationLocales;
  private final DeploymentType deploymentType;
  private final BundledAssetsFinder bundledAssetsFinder;
  private final MessagesApi messagesApi;

  @Inject
  public AdminLayoutFactory(
      SettingsManifest settingsManifest,
      TranslationLocales translationLocales,
      DeploymentType deploymentType,
      BundledAssetsFinder bundledAssetsFinder,
      MessagesApi messagesApi) {
    this.settingsManifest = settingsManifest;
    this.translationLocales = translationLocales;
    this.deploymentType = deploymentType;
    this.bundledAssetsFinder = bundledAssetsFinder;
    this.messagesApi = messagesApi;
  }

  public AdminLayout getLayout(AdminLayout.NavPage navPage) {
    return new AdminLayout(
        navPage,
        settingsManifest,
        translationLocales,
        deploymentType,
        bundledAssetsFinder,
        messagesApi);
  }
}
