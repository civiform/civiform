package views.tags;

import org.junit.Test;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders {@code <cf:button>} elements via {@link ButtonElementTagModelProcessor} with
 * thymeleaf-testing and compares the result against the expected markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code test/resources/thymeleaf/tags/button/}.
 */
public final class ButtonElementTagModelProcessorTest {

  private static final String DIR = "tags/button/";

  @Test
  public void button_with_all_attributes() {
    ThymeleafFragmentTester.run(DIR + "allAttributes.thtest");
  }

  @Test
  public void button_with_all_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "allAttributesPlain.thtest");
  }

  @Test
  public void button_type_submit() {
    ThymeleafFragmentTester.run(DIR + "typeSubmit.thtest");
  }

  @Test
  public void button_type_submit_plain() {
    ThymeleafFragmentTester.run(DIR + "typeSubmitPlain.thtest");
  }

  @Test
  public void button_variant_secondary() {
    ThymeleafFragmentTester.run(DIR + "variantSecondary.thtest");
  }

  @Test
  public void button_variant_secondary_plain() {
    ThymeleafFragmentTester.run(DIR + "variantSecondaryPlain.thtest");
  }

  @Test
  public void button_size_big() {
    ThymeleafFragmentTester.run(DIR + "sizeBig.thtest");
  }

  @Test
  public void button_size_big_plain() {
    ThymeleafFragmentTester.run(DIR + "sizeBigPlain.thtest");
  }

  @Test
  public void button_with_data_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesPlain.thtest");
  }

  @Test
  public void button_with_data_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesThymeleaf.thtest");
  }

  @Test
  public void button_with_aria_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesPlain.thtest");
  }

  @Test
  public void button_with_aria_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesThymeleaf.thtest");
  }

  @Test
  public void button_secondary_outline_big() {
    ThymeleafFragmentTester.run(DIR + "secondaryOutlineBig.thtest");
  }

  @Test
  public void button_submit_with_disabled() {
    ThymeleafFragmentTester.run(DIR + "disabled.thtest");
  }

  @Test
  public void button_submit_with_disabled_plain() {
    ThymeleafFragmentTester.run(DIR + "disabledPlain.thtest");
  }

  @Test
  public void button_inverse_with_variant() {
    ThymeleafFragmentTester.run(DIR + "inverseWithVariant.thtest");
  }

  @Test
  public void button_with_icon_nested_content() {
    ThymeleafFragmentTester.run(DIR + "nestedIconContent.thtest");
  }

  @Test
  public void button_empty_with_no_text_or_content() {
    ThymeleafFragmentTester.run(DIR + "empty.thtest");
  }

  @Test
  public void invalid_size_attribute_values_throw_exceptions() {
    ThymeleafFragmentTester.run(DIR + "invalidSize.thtest");
  }

  @Test
  public void invalid_variant_attribute_values_throw_exceptions() {
    ThymeleafFragmentTester.run(DIR + "invalidVariant.thtest");
  }

  @Test
  public void invalid_type_attribute_values_throw_exceptions() {
    ThymeleafFragmentTester.run(DIR + "invalidType.thtest");
  }

  @Test
  public void button_escapes_html_special_characters() {
    ThymeleafFragmentTester.run(DIR + "escapesHtml.thtest");
  }
}
