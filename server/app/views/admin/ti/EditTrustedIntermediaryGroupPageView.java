package views.admin.ti;

import com.google.common.base.Strings;
import com.google.inject.Inject;
import java.util.Optional;
import play.i18n.Messages;
import views.admin.AdminLayout;
import views.admin.AdminLayoutBaseView;
import views.shared.LayoutDeps;

/**
 * Thymeleaf view for the trusted intermediary group edit page, rendering
 * EditTrustedIntermediaryGroupPage.html.
 */
public final class EditTrustedIntermediaryGroupPageView
    extends AdminLayoutBaseView<EditTrustedIntermediaryGroupPageViewModel> {

  @Inject
  public EditTrustedIntermediaryGroupPageView(LayoutDeps layoutDeps) {
    super(layoutDeps);
  }

  @Override
  protected String pageTitle(EditTrustedIntermediaryGroupPageViewModel model, Messages messages) {
    return "Trusted intermediary groups";
  }

  @Override
  protected String pageHeading(EditTrustedIntermediaryGroupPageViewModel model, Messages messages) {
    return model.getGroupName();
  }

  /** The group description, shown below the group name when the group has one. */
  @Override
  protected Optional<String> pageIntro(
      EditTrustedIntermediaryGroupPageViewModel model, Messages messages) {
    return Optional.ofNullable(Strings.emptyToNull(model.getGroupDescription()));
  }

  @Override
  protected AdminLayout.NavPage activeNavigationPage() {
    return AdminLayout.NavPage.INTERMEDIARIES;
  }

  @Override
  protected String pageTemplate() {
    return "admin/ti/EditTrustedIntermediaryGroupPage.html";
  }
}
