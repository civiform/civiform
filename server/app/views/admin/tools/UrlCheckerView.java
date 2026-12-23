package views.admin.tools;

import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

public final class UrlCheckerView extends AdminLayoutBaseView<UrlCheckerViewModel> {
  @Inject
  public UrlCheckerView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(UrlCheckerViewModel model, Messages messages) {
    return "URL Checker";
  }

  @Override
  protected Optional<String> pageIntro(UrlCheckerViewModel model, Messages messages) {
    return Optional.of("This form can be used to test if CiviForm is able to reach a URL.");
  }

  @Override
  protected String pageTemplate() {
    return "admin/tools/UrlChecker.html";
  }
}
