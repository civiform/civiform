package views.admin.migration;

import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/** Thymeleaf view for the program import page, rendering AdminImportPage.html. */
public final class AdminImportPageView extends AdminLayoutBaseView<AdminImportPageViewModel> {

  @Inject
  public AdminImportPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(AdminImportPageViewModel model, Messages messages) {
    return messages.at("adminProgramImport.heading");
  }

  @Override
  protected Optional<String> pageIntro(AdminImportPageViewModel model, Messages messages) {
    return Optional.of(messages.at("adminProgramImport.description"));
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/migration/AdminImportPage.html";
  }
}
