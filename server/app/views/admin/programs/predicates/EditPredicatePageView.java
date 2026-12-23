package views.admin.programs.predicates;

import com.google.inject.Inject;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/**
 * Page view for rendering EditPredicatePageView.html. This page is used for editing predicates of a
 * block in a program.
 */
public final class EditPredicatePageView extends AdminLayoutBaseView<EditPredicatePageViewModel> {
  @Inject
  public EditPredicatePageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  /** The program name, shown as the H1 under the program's lifecycle tag. */
  @Override
  protected String pageTitle(EditPredicatePageViewModel model, Messages messages) {
    return model.programHeader().programName();
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/predicates/EditPredicatePageView.html";
  }
}
