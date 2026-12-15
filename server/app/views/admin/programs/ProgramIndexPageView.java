package views.admin.programs;

import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/** Thymeleaf view for the CiviForm admin's program dashboard, rendering ProgramIndexPage.html. */
public final class ProgramIndexPageView extends AdminLayoutBaseView<ProgramIndexPageViewModel> {

  @Inject
  public ProgramIndexPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(ProgramIndexPageViewModel model, Messages messages) {
    return model.getTitle();
  }

  @Override
  protected Optional<String> pageIntro(ProgramIndexPageViewModel model, Messages messages) {
    return Optional.ofNullable(model.getExplanation());
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/ProgramIndexPage.html";
  }
}
