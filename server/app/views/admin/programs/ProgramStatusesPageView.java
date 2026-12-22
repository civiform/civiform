package views.admin.programs;

import com.google.inject.Inject;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/**
 * Thymeleaf view for the admin "Manage application statuses" page, rendering
 * ProgramStatusesPage.html.
 */
public final class ProgramStatusesPageView
    extends AdminLayoutBaseView<ProgramStatusesPageViewModel> {

  @Inject
  public ProgramStatusesPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(ProgramStatusesPageViewModel model, Messages messages) {
    return "Manage program statuses";
  }

  @Override
  protected String pageHeading(ProgramStatusesPageViewModel model, Messages messages) {
    return messages.at("adminProgramStatuses.heading");
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/ProgramStatusesPage.html";
  }
}
