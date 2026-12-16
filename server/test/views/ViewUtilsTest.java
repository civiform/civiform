package views;

import static j2html.TagCreator.p;
import static org.assertj.core.api.Assertions.assertThat;

import j2html.tags.specialized.DivTag;
import org.apache.commons.lang3.StringUtils;
import org.junit.Test;

public final class ViewUtilsTest {

  @Test
  public void makeUswdsModal_doesNotIncludeFooterIfHasFooterIsFalse() {
    DivTag modal =
        ViewUtils.makeUswdsModal(
            p("Welcome to the test modal!"),
            "test-modal",
            "header",
            "Button text",
            /* hasFooter= */ false,
            /* firstButtonText= */ "",
            /* secondButtonText= */ "");
    assertThat(modal.render()).doesNotContain("usa-modal__footer");
  }

  @Test
  public void makeUswdsModal_includesCorrectDataAttributes() {
    String elementIdPrefix = "test-uswds-modal";
    DivTag modal =
        ViewUtils.makeUswdsModal(
            p("Test modal content"),
            elementIdPrefix,
            "Test Header",
            "Open Modal Button Text",
            true,
            "Primary Button Text",
            "Secondary Button Text");
    String rendered = modal.render();

    // Check modal container has correct type attribute
    assertThat(rendered)
        .containsPattern("class=\"usa-modal\"[^>]*data-modal-type=\"" + elementIdPrefix + "\"");

    // Check primary button has all required attributes in that order(regex is attribute order
    // sensitive).
    assertThat(rendered)
        .containsPattern(
            "button[^>]*class=\"usa-button\"[^>]*data-close-modal[^>]*data-modal-primary[^>]*data-modal-type=\""
                + elementIdPrefix
                + "\"");

    // Check secondary button has all required attributes in that order.
    assertThat(rendered)
        .containsPattern(
            "button[^>]*class=\"usa-button usa-button--unstyled padding-105"
                + " text-center\"[^>]*data-close-modal[^>]*data-modal-secondary[^>]*data-modal-type=\""
                + elementIdPrefix
                + "\"");

    // Verify total number of modal type attributes
    String targetString = "data-modal-type=\"" + elementIdPrefix + "\"";
    int count = StringUtils.countMatches(rendered, targetString);
    assertThat(count).isEqualTo(5);
  }
}
