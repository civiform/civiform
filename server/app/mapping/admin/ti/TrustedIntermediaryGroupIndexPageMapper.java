package mapping.admin.ti;

import com.google.common.collect.ImmutableList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import models.TrustedIntermediaryGroupModel;
import views.admin.ti.TrustedIntermediaryGroupIndexPageViewModel;
import views.admin.ti.TrustedIntermediaryGroupIndexPageViewModel.Group;

/** Maps the trusted intermediary groups to the TrustedIntermediaryGroupIndexPageViewModel. */
public final class TrustedIntermediaryGroupIndexPageMapper {

  /**
   * Maps the groups and the flash state of the last create attempt to the view model.
   *
   * @param tiGroups the groups to list. They're sorted by name to match the table's initial
   *     ascending sort on the name column.
   * @param providedName the name submitted by a failed create, kept sticky in the form
   * @param providedDescription the description submitted by a failed create, kept sticky in the
   *     form
   * @param errorMessage the flash error of a failed create, shown as an error toast
   */
  public TrustedIntermediaryGroupIndexPageViewModel map(
      List<TrustedIntermediaryGroupModel> tiGroups,
      Optional<String> providedName,
      Optional<String> providedDescription,
      Optional<String> errorMessage) {
    ImmutableList<Group> groups =
        tiGroups.stream()
            .sorted(
                Comparator.comparing(
                    TrustedIntermediaryGroupModel::getName, String.CASE_INSENSITIVE_ORDER))
            .map(this::buildGroup)
            .collect(ImmutableList.toImmutableList());

    return TrustedIntermediaryGroupIndexPageViewModel.builder()
        .createGroupUrl(
            controllers.admin.routes.TrustedIntermediaryManagementController.create().url())
        .providedName(providedName.orElse(""))
        .providedDescription(providedDescription.orElse(""))
        // The legacy ToastMessage.errorNonLocalized prefixed the flash text.
        .errorMessage(errorMessage.map(error -> "Error: " + error).orElse(null))
        .groups(groups)
        .build();
  }

  private Group buildGroup(TrustedIntermediaryGroupModel tiGroup) {
    return Group.builder()
        .name(tiGroup.getName())
        .description(tiGroup.getDescription())
        .memberCount(tiGroup.getMembersCount())
        .clientCount(tiGroup.getManagedAccountsCount())
        .editUrl(
            controllers.admin.routes.TrustedIntermediaryManagementController.edit(tiGroup.id).url())
        .deleteUrl(
            controllers.admin.routes.TrustedIntermediaryManagementController.delete(tiGroup.id)
                .url())
        .build();
  }
}
