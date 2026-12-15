package views.admin.programs;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import org.junit.Test;
import views.admin.programs.ProgramIndexPageViewModel.ProgramCard;
import views.admin.programs.ProgramIndexPageViewModel.ProgramRow;

public final class ProgramIndexPageViewModelTest {

  @Test
  public void getImageRow_prefersDraftRow() {
    ProgramRow draft = row(2L, false);
    ProgramRow active = row(1L, true);

    ProgramCard card = ProgramCard.builder().draftRow(draft).activeRow(active).build();

    assertThat(card.getImageRow()).isSameAs(draft);
  }

  @Test
  public void getImageRow_fallsBackToActiveRow() {
    ProgramRow active = row(1L, true);

    ProgramCard card = ProgramCard.builder().activeRow(active).build();

    assertThat(card.getImageRow()).isSameAs(active);
  }

  private static ProgramRow row(long id, boolean active) {
    return ProgramRow.builder()
        .id(id)
        .active(active)
        .rowActions(ImmutableList.of())
        .extraActions(ImmutableList.of())
        .build();
  }
}
