package views;

import static j2html.TagCreator.form;
import static j2html.TagCreator.h1;
import static j2html.TagCreator.input;
import static j2html.TagCreator.text;

import controllers.FlashKey;
import j2html.TagCreator;
import j2html.tags.Tag;
import j2html.tags.specialized.ButtonTag;
import j2html.tags.specialized.FormTag;
import j2html.tags.specialized.H1Tag;
import j2html.tags.specialized.InputTag;
import java.util.function.Function;
import play.mvc.Http;
import services.RandomStringUtils;
import views.components.Icons;
import views.components.ToastMessage;
import views.html.helper.CSRF;
import views.style.StyleUtils;

/**
 * Base class for all HTML views. Provides stateless convenience methods for generating HTML.
 *
 * <p>All derived view classes should inject the layout class(es) in whose context they'll be
 * rendered.
 */
public abstract class BaseHtmlView {

  public static H1Tag renderHeader(String headerText, String... additionalClasses) {
    return h1(headerText).withClasses("mb-4", StyleUtils.joinStyles(additionalClasses));
  }

  /**
   * Creates a button that doesn't display any text but includes an aria label, which is needed for
   * accessibility. The icon SVG should be displayed as a child of this button.
   *
   * @param ariaLabel a label that will be used by screenreaders and other accessibility services to
   *     describe the button's purpose.
   */
  public static ButtonTag iconOnlyButton(String ariaLabel) {
    return TagCreator.button().withType("button").attr("aria-label", ariaLabel);
  }

  public static ButtonTag button(String textContents) {
    return TagCreator.button(text(textContents)).withType("button");
  }

  public static ButtonTag button(String id, String textContents) {
    return button(textContents).withId(id);
  }

  protected static ButtonTag submitButton(String textContents) {
    return TagCreator.button(text(textContents)).withType("submit");
  }

  protected static ButtonTag redirectButton(String text, String redirectUrl) {
    return asRedirectElement(TagCreator.button(text).withClasses("m-2"), redirectUrl);
  }

  protected static ButtonTag redirectButton(String id, String text, String redirectUrl) {
    return redirectButton(text, redirectUrl).withId(id);
  }

  /**
   * Turns provided element into a clickable element. Upon click the user will be redirected to the
   * provided url. It's up to caller of this method to style element appropriately to make it clear
   * that the element is clickable. For example add hover effect and change cursor style.
   *
   * @return The element itself.
   */
  public static <T extends Tag> T asRedirectElement(T element, String redirectUrl) {
    // Attribute `data-redirect-to` is handled in JS by main.ts file.
    element.attr("data-redirect-to", redirectUrl);
    return element;
  }

  protected static ButtonTag makeSvgTextButton(String buttonText, Icons icon) {
    return ViewUtils.makeSvgTextButton(buttonText, icon);
  }

  /**
   * Generates a hidden HTML input tag containing a signed CSRF token. The token and tag must be
   * present in all CiviForm forms.
   */
  protected static InputTag makeCsrfTokenInputTag(Http.Request request) {
    return input().isHidden().withValue(getCsrfToken(request)).withName("csrfToken");
  }

  public static String getCsrfToken(Http.Request request) {
    return CSRF.getToken(request.asScala()).value();
  }

  protected static ButtonTag toLinkButtonForPost(
      ButtonTag buttonEl, String href, Http.Request request) {
    String formId = RandomStringUtils.randomAlphabetic(32);
    FormTag hiddenForm =
        form()
            .withId(formId)
            .withClass("hidden")
            .withMethod("POST")
            .withAction(href)
            .with(input().isHidden().withValue(getCsrfToken(request)).withName("csrfToken"));

    return buttonEl.withForm(formId).with(hiddenForm);
  }

  protected static void addSuccessAndErrorToasts(HtmlBundle htmlBundle, Http.Flash flash) {
    addToastMessagesOnSuccess(htmlBundle, flash);
    addToastMessagesOnError(htmlBundle, flash);
  }

  private static void addToastMessagesOnSuccess(HtmlBundle htmlBundle, Http.Flash flash) {
    addToastMessages(htmlBundle, flash, FlashKey.SUCCESS, ToastMessage::success);
  }

  private static void addToastMessages(
      HtmlBundle htmlBundle,
      Http.Flash flash,
      String key,
      Function<String, ToastMessage> getToastMessage) {
    flash
        .get(key)
        .ifPresent(
            keyValue -> {
              htmlBundle.addToastMessages(getToastMessage.apply(keyValue));
            });
  }

  private static void addToastMessagesOnError(HtmlBundle htmlBundle, Http.Flash flash) {
    addToastMessages(htmlBundle, flash, FlashKey.ERROR, ToastMessage::errorNonLocalized);
  }
}
