package views;

import static j2html.TagCreator.a;
import static j2html.TagCreator.button;
import static j2html.TagCreator.div;
import static j2html.TagCreator.h2;
import static j2html.TagCreator.li;
import static j2html.TagCreator.link;
import static j2html.TagCreator.p;
import static j2html.TagCreator.rawHtml;
import static j2html.TagCreator.span;
import static j2html.TagCreator.ul;

import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import j2html.tags.ContainerTag;
import j2html.tags.specialized.ATag;
import j2html.tags.specialized.ButtonTag;
import j2html.tags.specialized.DivTag;
import j2html.tags.specialized.PTag;
import j2html.tags.specialized.SpanTag;
import java.util.Locale;
import java.util.Optional;
import services.question.types.QuestionDefinition;
import views.components.ButtonStyles;
import views.components.Icons;
import views.components.LinkElement;
import views.style.BaseStyles;

/** Static helpers for building j2html view components. */
public final class ViewUtils {
  private ViewUtils() {}

  public static ButtonTag makeSvgTextButton(String buttonText, Icons icon) {
    return button()
        .with(
            Icons.svg(icon)
                // 4.5 is 18px as defined in tailwind.css
                .withClasses("inline-block", "h-4.5", "w-4.5"),
            span(buttonText).withClass("text-left"));
  }

  /**
   * Used to indicate if a view that shows information about a program is displaying a draft (and
   * thus is editable) or an active program (not editable). Values here match the database statuses
   * but are limited to the statuses that are viewable for civiform admins.
   */
  public enum ProgramDisplayType {
    ACTIVE,
    DRAFT,
    PENDING_DELETION
  }

  public static DivTag makeSvgToolTipRightAnchored(String toolTipText, Icons icon) {
    return makeSvgToolTip(toolTipText, icon, Optional.of("right-1/2 mt-2.5"));
  }

  public static DivTag makeSvgToolTip(String toolTipText, Icons icon) {
    return makeSvgToolTip(toolTipText, icon, Optional.of("mt-2.5"));
  }

  public static DivTag makeSvgToolTipRightAnchoredWithLink(
      String toolTipText, Icons icon, String linkText, String linkRef) {
    ATag link =
        new LinkElement()
            .setStyles("mb-2", "text-sm", "underline")
            .setText(linkText)
            .setHref(linkRef)
            .opensInNewTab()
            .asAnchorText();
    // We must set mt-0 or else a user will be unable to move their mouse inside
    // the tooltip to be able to click on the link without the tooltip disappearing.
    return makeSvgToolTip(toolTipText, icon, Optional.of("right-1/2 mt-0"), link);
  }

  public static DivTag makeSvgToolTip(
      String toolTipText, Icons icon, Optional<String> classes, ContainerTag... otherElements) {
    return div()
        .withClasses("group inline")
        .with(
            Icons.svg(icon).withClasses("inline-block", "w-5", "relative"),
            span(toolTipText)
                .with(otherElements)
                .withClasses(
                    "hidden",
                    "z-50",
                    "group-hover:block",
                    "bg-white",
                    "rounded-3xl",
                    "p-2",
                    "px-4",
                    "text-black",
                    "absolute",
                    "border-gray-200",
                    "border",
                    "text-left",
                    "w-96",
                    "text-sm",
                    "font-normal",
                    "whitespace-normal",
                    "max-w-fit",
                    classes.orElse("")));
  }

  /**
   * Create green "active" or purple "draft" badge. It is used to indicate question or program
   * status in admin view.
   *
   * @param status Status to render.
   * @param extraClasses Additional classes to attach to the outer returned tag. It's useful to add
   *     margin classes to position badge.
   * @return Tag representing the badge. No classes should be added to the returned tag as it will
   *     overwrite existing classes due to how Jhtml works.
   */
  public static PTag makeLifecycleBadge(ProgramDisplayType status, String... extraClasses) {
    String badgeText = "", badgeBGColor = "", badgeFillColor = "";
    switch (status) {
      case ACTIVE -> {
        badgeText = "Active";
        badgeBGColor = BaseStyles.BG_CIVIFORM_GREEN_LIGHT;
        badgeFillColor = BaseStyles.TEXT_CIVIFORM_GREEN;
      }
      case DRAFT -> {
        badgeText = "Draft";
        badgeBGColor = BaseStyles.BG_CIVIFORM_PURPLE_LIGHT;
        badgeFillColor = BaseStyles.TEXT_CIVIFORM_PURPLE;
      }
      case PENDING_DELETION -> {
        badgeText = "Archived";
        badgeBGColor = BaseStyles.BG_CIVIFORM_YELLOW_LIGHT;
        badgeFillColor = BaseStyles.TEXT_CIVIFORM_YELLOW;
      }
    }
    return p().withClasses(
            badgeBGColor,
            badgeFillColor,
            "font-medium",
            "rounded-full",
            "flex",
            "flex-row",
            "gap-x-2",
            "place-items-center",
            "justify-center",
            "h-10",
            "w-32",
            Joiner.on(" ").join(extraClasses))
        .with(
            Icons.svg(Icons.NOISE_CONTROL_OFF).withClasses("inline-block", "w-5", "h-5"),
            span(badgeText).withClass("mr-1"));
  }

  public static SpanTag requiredQuestionIndicator() {
    return requiredQuestionIndicator(/* isVisible= */ true);
  }

  public static SpanTag requiredQuestionIndicator(Boolean isVisible) {
    return span(rawHtml("&nbsp;*"))
        .withClasses("usa-hint--required", isVisible ? "" : "hidden")
        .attr("aria-hidden", true);
  }

  /**
   * Makes a badge with a civiform-teal background, white text, and the given icon.
   *
   * @param icon Icon to use in the badge, left of the text.
   * @param text Text for the badge.
   * @param classes Additional classes to apply to the badge.
   * @return DivTag containing the badge.
   */
  public static DivTag makeBadgeWithIcon(Icons icon, String text, String... classes) {
    return div()
        .withClasses(
            "rounded-lg",
            "flex",
            "max-w-fit",
            "px-2",
            "py-1",
            "space-x-1",
            "text-white",
            "bg-civiform-teal",
            String.join(" ", classes))
        .with(Icons.svg(icon).withClasses("flex", "h-6", "w-4"), span(text));
  }

  /**
   * Makes a universal question badge, with text denoting the question type, and a
   * "cf-universal-badge" class applied.
   *
   * @param questionDefinition The {@link QuestionDefinition} associated with the question this
   *     badge will be applied to.
   * @param classes Additional classes to apply to the badge.
   * @return DivTag containing the badge.
   */
  public static DivTag makeUniversalBadge(
      QuestionDefinition questionDefinition, String... classes) {

    return makeBadgeWithIcon(
        Icons.STAR,
        String.format(
            "Universal %s question",
            questionDefinition.getQuestionType().getLabel().toLowerCase(Locale.getDefault())),
        Lists.asList("cf-universal-badge", classes).toArray(new String[0]));
  }

  /**
   * Makes a USWDS Modal component that opens via a button click.
   * https://designsystem.digital.gov/components/modal/
   *
   * @param body The HTML element that will be the main content of the modal.
   * @param elementIdPrefix The prefix for the HTML element ids.
   * @param headerText The header text for the modal.
   * @param linkButtonText The text that will be on the button that opens the modal.
   * @param hasFooter A boolean value that determines whether to include a footer with action
   *     buttons. If the main content has a form, the buttons will already be included with the
   *     form, so no need for the footer.
   * @param firstButtonText Text for the first footer button.
   * @param secondButtonText Text for the second footer button.
   * @return DivTag containing the button that opens the modal and the modal itself.
   */
  public static DivTag makeUswdsModal(
      ContainerTag body,
      String elementIdPrefix,
      String headerText,
      String linkButtonText,
      boolean hasFooter,
      String firstButtonText,
      String secondButtonText) {
    // These are the html element ids
    String modalId = elementIdPrefix + "-modal";
    String headingId = elementIdPrefix + "-heading";
    String descriptionId = elementIdPrefix + "-description";

    DivTag modalContent =
        div()
            .withClass("usa-modal")
            .withId(modalId)
            .attr("aria-labelledby", headingId)
            .attr("aria-describedby", descriptionId)
            .attr("data-modal-type", elementIdPrefix)
            .with(
                div()
                    .withClass("usa-modal__content")
                    .with(
                        div()
                            .withClasses("mx-4", "usa-modal__main")
                            .with(h2(headerText).withClass("usa-modal__heading").withId(headingId))
                            .with(
                                div()
                                    .withClasses("my-6", "usa-prose")
                                    .with(body)
                                    .withId(descriptionId))
                            .condWith(
                                hasFooter,
                                div()
                                    .withClass("usa-modal__footer")
                                    .with(
                                        ul().withClass("usa-button-group")
                                            .with(
                                                li().withClass("usa-button-group__item")
                                                    .with(
                                                        button(firstButtonText)
                                                            .withType("button")
                                                            .withClass("usa-button")
                                                            .attr("data-close-modal")
                                                            .attr("data-modal-primary", "")
                                                            .attr(
                                                                "data-modal-type",
                                                                elementIdPrefix)))
                                            .with(
                                                li().withClass("usa-button-group__item")
                                                    .with(
                                                        button(secondButtonText)
                                                            .withType("button")
                                                            .withClass(
                                                                "usa-button usa-button--unstyled"
                                                                    + " padding-105 text-center")
                                                            .attr("data-close-modal")
                                                            .attr("data-modal-secondary", "")
                                                            .attr(
                                                                "data-modal-type",
                                                                elementIdPrefix))))))
                    .with(
                        BaseHtmlView.iconOnlyButton("Close this window")
                            .withClasses(
                                "usa-button usa-modal__close", ButtonStyles.CLEAR_WITH_ICON, "pt-4")
                            .attr("data-close-modal")
                            .attr("data-modal-type", elementIdPrefix)
                            .with(
                                Icons.svg(Icons.CLOSE)
                                    .withClasses("usa-icon")
                                    .attr("aria-hidden", "true")
                                    .attr("focusable", "false")
                                    .attr("role", "img"))));

    // This div has the button that opens the modal
    DivTag linkDiv =
        div()
            .withClass("margin-y-3")
            .with(
                a(linkButtonText)
                    .withHref("#" + modalId)
                    .withClasses("usa-button", "bg-blue-600")
                    .attr("aria-controls", modalId)
                    .attr("data-open-modal")
                    .attr("data-modal-type", elementIdPrefix))
            .with(modalContent);

    return linkDiv;
  }
}
