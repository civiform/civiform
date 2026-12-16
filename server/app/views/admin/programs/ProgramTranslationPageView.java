package views.admin.programs;

import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/** Thymeleaf view for the program translations page, rendering ProgramTranslationPage.html. */
public final class ProgramTranslationPageView
    extends AdminLayoutBaseView<ProgramTranslationPageViewModel> {

  @Inject
  public ProgramTranslationPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(ProgramTranslationPageViewModel model, Messages messages) {
    return model.getTitle();
  }

  @Override
  protected Optional<String> pageIntro(ProgramTranslationPageViewModel model, Messages messages) {
    return Optional.of(messages.at("adminProgramTranslations.instructions"));
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.PROGRAMS;
  }

  @Override
  protected String pageTemplate() {
    return "admin/programs/ProgramTranslationPage.html";
  }
}
