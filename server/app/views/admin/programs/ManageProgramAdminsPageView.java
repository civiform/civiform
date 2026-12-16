package views.admin.programs;

import com.google.inject.Inject;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/** Thymeleaf view for the manage program admins page, rendering ManageProgramAdminsPage.html. */
public final class ManageProgramAdminsPageView
    extends AdminLayoutBaseView<ManageProgramAdminsPageViewModel> {

  @Inject
  public ManageProgramAdminsPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(ManageProgramAdminsPageViewModel model, Messages messages) {
    return messages.at("adminProgramAdmins.heading", model.getProgramAdminName());
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/ManageProgramAdminsPage.html";
  }
}
