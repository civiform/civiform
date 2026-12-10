package views.tags;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders {@code <cf:radio>} elements via {@link RadioElementTagModelProcessor} with
 * thymeleaf-testing and compares the result against the expected markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code test/resources/thymeleaf/tags/radio/}.
 */
public final class RadioElementTagModelProcessorTest {

  private static final String DIR = "tags/radio/";

  @Test
  public void basic_radio() {
    ThymeleafFragmentTester.run(DIR + "basic.thtest");
  }

  @Test
  public void basic_radio_with_plain_attributes() {
    ThymeleafFragmentTester.run(DIR + "basicPlain.thtest");
  }

  @Test
  public void radio_with_help_text() {
    ThymeleafFragmentTester.run(DIR + "helpText.thtest");
  }

  @Test
  public void radio_with_validation_error() {
    ThymeleafFragmentTester.run(DIR + "validationError.thtest");
  }

  @Test
  public void radio_with_error_and_help_text() {
    ThymeleafFragmentTester.run(DIR + "errorAndHelpText.thtest");
  }

  @Test
  public void required_radio() {
    ThymeleafFragmentTester.run(DIR + "required.thtest");
  }

  @Test
  public void radio_with_selected_item() {
    ThymeleafFragmentTester.run(DIR + "selectedItem.thtest");
  }

  @Test
  public void radio_with_disabled_item() {
    ThymeleafFragmentTester.run(DIR + "disabledItem.thtest");
  }

  @Test
  public void radio_with_item_descriptions() {
    ThymeleafFragmentTester.run(DIR + "itemDescriptions.thtest");
  }

  @Test
  public void radio_not_tiled() {
    ThymeleafFragmentTester.run(DIR + "notTiled.thtest");
  }

  @Test
  public void radio_with_thymeleaf_item_attributes() {
    ThymeleafFragmentTester.run(DIR + "thymeleafItemAttributes.thtest");
  }

  @Test
  public void radio_with_data_attributes() {
    ThymeleafFragmentTester.run(DIR + "dataAttributes.thtest");
  }

  @Test
  public void radio_with_aria_attributes() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributes.thtest");
  }

  @Test
  public void radio_with_all_attributes() {
    ThymeleafFragmentTester.run(DIR + "allAttributes.thtest");
  }

  @Test
  public void radio_item_without_value_throws() {
    ThymeleafFragmentTester.run(DIR + "itemMissingValue.thtest");
  }

  @Test
  public void radio_item_without_label_throws() {
    ThymeleafFragmentTester.run(DIR + "itemMissingLabel.thtest");
  }

  @Test
  public void radio_escapes_html_special_characters() {
    ThymeleafFragmentTester.run(DIR + "escapesHtml.thtest");
  }
}
