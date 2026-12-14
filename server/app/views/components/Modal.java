package views.components;

import static j2html.TagCreator.div;
import static views.BaseHtmlView.button;
import static views.BaseHtmlView.iconOnlyButton;

import com.google.auto.value.AutoValue;
import j2html.tags.ContainerTag;
import j2html.tags.specialized.ButtonTag;
import j2html.tags.specialized.DivTag;
import java.util.Optional;
import java.util.UUID;
import play.i18n.Messages;
import services.MessageKey;
import views.style.BaseStyles;
import views.style.ReferenceClasses;
import views.style.StyleUtils;

/**
 * DEPRECATED
 *
 * <p>Utility class for rendering a modal box.
 *
 * <p>Note that this is deprecated in favor of the USWDS modal component. Prefer using {@link
 * views.ViewUtils#makeUswdsModal(ContainerTag, String, String, String, boolean, String, String)}
 * instead of this class. See https://github.com/civiform/civiform/issues/6264.
 */
@AutoValue
public abstract class Modal {

  public abstract String modalId();

  public abstract Optional<Messages> messages();

  public abstract ContainerTag<?> content();

  public abstract String modalTitle();

  public abstract Optional<ButtonTag> triggerButtonContent();

  public abstract Width width();

  public static Modal.RequiredModalId builder() {
    // Set some defaults before the user sets their own values.
    return new AutoValue_Modal.Builder().setWidth(Width.DEFAULT);
  }

  public interface RequiredModalId {
    RequiredContent setModalId(String modalId);
  }

  public interface RequiredContent {
    RequiredTitle setContent(ContainerTag<?> content);
  }

  public interface RequiredTitle {
    Builder setModalTitle(String modalTitle);
  }

  @AutoValue.Builder
  public abstract static class Builder implements RequiredModalId, RequiredTitle, RequiredContent {
    public abstract Builder setMessages(Messages messages);

    public abstract Builder setTriggerButtonContent(ButtonTag triggerButtonContent);

    public abstract Builder setWidth(Width width);

    // Effectively private (here and below). Java does not allow private abstract methods.
    abstract String modalTitle();

    abstract String modalId();

    // This is the build method that AutoValue will generate an implementation for.
    abstract Modal autoBuild();

    // In the client-facing build() method, we set the modal title to the modal ID if it is not
    // already set.
    public Modal build() {
      if (modalTitle() == null) {
        setModalTitle(modalId());
      }
      return autoBuild();
    }
  }

  public enum Width {
    DEFAULT("w-auto"),
    THIRD("w-1/3");

    private final String width;

    Width(String width) {
      this.width = width;
    }

    public String getStyle() {
      return this.width;
    }
  }

  public DivTag getContainerTag() {
    DivTag divTag =
        div()
            .withId(modalId())
            .attr("aria-labelledby", getModalTitleId())
            .attr("tabindex", 0)
            .with(getModalHeader())
            .with(getContent())
            // https://designsystem.digital.gov/components/modal/ recommends putting the close
            // button at the end of the modal so screen readers don't put focus on the close
            // button first.
            .with(getCloseButton());

    String modalStyles =
        StyleUtils.joinStyles(
            ReferenceClasses.MODAL,
            BaseStyles.MODAL,
            "w-11/12",
            "lg:" + width().getStyle(),
            "top-1/2");
    divTag.withClasses(modalStyles);

    return divTag;
  }

  public ButtonTag getButton() {
    String triggerButtonId = getTriggerButtonId();
    if (triggerButtonContent().isPresent()) {
      return triggerButtonContent().get().withId(triggerButtonId);
    } else {
      return button(triggerButtonId, modalTitle());
    }
  }

  public String getTriggerButtonId() {
    return modalId() + "-button";
  }

  private String getModalTitleId() {
    return modalId() + "-title";
  }

  private DivTag getContent() {
    return div(content()).withClasses(BaseStyles.MODAL_CONTENT);
  }

  private DivTag getModalHeader() {
    return div()
        .withId(getModalTitleId())
        .withClasses(BaseStyles.MODAL_HEADER)
        .with(div(modalTitle()).withClasses(BaseStyles.MODAL_TITLE))
        // Leave enough space for the close button so the close button and title
        // don't overlap.
        .with(div().withClasses("w-12"));
  }

  private ButtonTag getCloseButton() {
    String closeButtonLabel;
    if (messages().isPresent()) {
      closeButtonLabel = messages().get().at(MessageKey.BUTTON_CLOSE.getKeyName());
    } else {
      closeButtonLabel = "Close";
    }
    return iconOnlyButton(closeButtonLabel)
        .withClasses(
            ReferenceClasses.MODAL_CLOSE,
            ButtonStyles.CLEAR_WITH_ICON,
            "top-0",
            "right-0",
            "absolute",
            "my-6",
            "mx-4")
        .with(Icons.svg(Icons.CLOSE).withClasses("w-6", "h-6", "cursor-pointer"));
  }

  public static String randomModalId() {
    // We prepend a "uuid-" since element IDs must start with an alphabetic character, whereas UUIDs
    // can start with a numeric character.
    return "uuid-" + UUID.randomUUID();
  }
}
