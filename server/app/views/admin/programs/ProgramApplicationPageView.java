package views.admin.programs;

import com.google.inject.Inject;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/**
 * Thymeleaf view for a program admin viewing a single submitted application, rendering
 * ProgramApplicationPage.html.
 */
public final class ProgramApplicationPageView
    extends AdminLayoutBaseView<ProgramApplicationPageViewModel> {

  @Inject
  public ProgramApplicationPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(ProgramApplicationPageViewModel model, Messages messages) {
    return model.getProgramName() + " - " + model.getApplicantNameWithApplicationId();
  }

  /**
   * The H1 is the program name, like the application list it came from. The applicant name and
   * application id render in the page content, where the cf-application-id class lets browser test
   * screenshots normalize the id.
   */
  @Override
  protected String pageHeading(ProgramApplicationPageViewModel model, Messages messages) {
    return model.getProgramName();
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/ProgramApplicationPage.html";
  }
}
