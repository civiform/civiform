package views.admin.migration;

import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/** Thymeleaf view for the program export page, rendering AdminExportPage.html. */
public final class AdminExportPageView extends AdminLayoutBaseView<AdminExportPageViewModel> {

  @Inject
  public AdminExportPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(AdminExportPageViewModel model, Messages messages) {
    return messages.at("adminProgramExport.heading");
  }

  @Override
  protected Optional<String> pageIntro(AdminExportPageViewModel model, Messages messages) {
    return Optional.of(messages.at("adminProgramExport.description"));
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/migration/AdminExportPage.html";
  }
}
