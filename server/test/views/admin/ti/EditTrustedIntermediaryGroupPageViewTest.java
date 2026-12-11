package views.admin.ti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import com.google.common.collect.ImmutableList;
import org.junit.Before;
import org.junit.Test;
import play.i18n.Messages;
import views.shared.LayoutDeps;

public final class EditTrustedIntermediaryGroupPageViewTest {

  private EditTrustedIntermediaryGroupPageView view;
  private Messages messages;

  @Before
  public void setup() {
    view = new EditTrustedIntermediaryGroupPageView(mock(LayoutDeps.class, RETURNS_DEEP_STUBS));
    messages = mock(Messages.class);
  }

  private static EditTrustedIntermediaryGroupPageViewModel model(String description) {
    return EditTrustedIntermediaryGroupPageViewModel.builder()
        .groupName("Group name")
        .groupDescription(description)
        .members(ImmutableList.of())
        .build();
  }

  @Test
  public void pageHeading_isGroupName() {
    assertThat(view.pageHeading(model("Group description"), messages)).isEqualTo("Group name");
  }

  @Test
  public void pageIntro_isGroupDescription() {
    assertThat(view.pageIntro(model("Group description"), messages)).hasValue("Group description");
  }

  @Test
  public void pageIntro_emptyDescription_isEmpty() {
    assertThat(view.pageIntro(model(""), messages)).isEmpty();
    assertThat(view.pageIntro(model(null), messages)).isEmpty();
  }
}
