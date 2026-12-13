package views.dev.componentcatalog;

import com.google.inject.Inject;
import play.i18n.Messages;
import views.admin.DevLayoutBaseView;
import views.shared.LayoutDeps;

public final class CatalogPageView extends DevLayoutBaseView<CatalogPageViewModel> {

  @Inject
  public CatalogPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(CatalogPageViewModel model, Messages messages) {
    return model.getLabel();
  }

  @Override
  protected String pageTemplate() {
    return "dev/componentcatalog/CatalogPage.html";
  }
}
