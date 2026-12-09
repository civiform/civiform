package views.tags;

import org.junit.Test;
import play.data.validation.Constraints;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders {@code <cf:textarea>} elements via {@link TextAreaElementTagModelProcessor} with
 * thymeleaf-testing and compares the result against the expected markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code test/resources/thymeleaf/tags/textarea/}.
 */
public final class TextAreaElementTagModelProcessorTest {

  private static final String DIR = "tags/textarea/";

  public static final class ConstraintModel {
    @Constraints.Required private String description;

    public ConstraintModel(String description) {
      this.description = description;
    }

    public String getDescription() {
      return this.description;
    }

    public String getClassName() {
      return this.getClass().getName();
    }
  }

  @Test
  public void basic_textarea() {
    ThymeleafFragmentTester.run(DIR + "basic.thtest");
  }

  @Test
  public void basic_textarea_plain() {
    ThymeleafFragmentTester.run(DIR + "basicPlain.thtest");
  }

  @Test
  public void disabled_textarea() {
    ThymeleafFragmentTester.run(DIR + "disabled.thtest");
  }

  @Test
  public void readonly_textarea() {
    ThymeleafFragmentTester.run(DIR + "readonly.thtest");
  }

  @Test
  public void textarea_with_value() {
    ThymeleafFragmentTester.run(DIR + "value.thtest");
  }

  @Test
  public void textarea_with_placeholder() {
    ThymeleafFragmentTester.run(DIR + "placeholder.thtest");
  }

  @Test
  public void textarea_with_help_text() {
    ThymeleafFragmentTester.run(DIR + "helpText.thtest");
  }

  @Test
  public void textarea_with_validation_error() {
    ThymeleafFragmentTester.run(DIR + "validationError.thtest");
  }

  @Test
  public void textarea_with_error_and_help_text() {
    ThymeleafFragmentTester.run(DIR + "errorAndHelpText.thtest");
  }

  @Test
  public void required_textarea() {
    ThymeleafFragmentTester.run(DIR + "required.thtest");
  }

  @Test
  public void textarea_with_size_small() {
    ThymeleafFragmentTester.run(DIR + "sizeSmall.thtest");
  }

  @Test
  public void textarea_with_medium_size() {
    ThymeleafFragmentTester.run(DIR + "sizeMedium.thtest");
  }

  @Test
  public void textarea_with_all_attributes() {
    ThymeleafFragmentTester.run(DIR + "allAttributes.thtest");
  }

  @Test
  public void textarea_with_all_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "allAttributesPlain.thtest");
  }

  @Test
  public void textarea_with_data_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesPlain.thtest");
  }

  @Test
  public void textarea_with_data_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesThymeleaf.thtest");
  }

  @Test
  public void textarea_with_aria_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesPlain.thtest");
  }

  @Test
  public void textarea_with_aria_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesThymeleaf.thtest");
  }

  @Test
  public void textarea_with_complex_name() {
    ThymeleafFragmentTester.run(DIR + "complexName.thtest");
  }

  @Test
  public void mixed_thymeleaf_and_plain_attributes() {
    ThymeleafFragmentTester.run(DIR + "mixedAttributes.thtest");
  }

  @Test
  public void basic_textarea_databound_validation() {
    ThymeleafFragmentTester.run(DIR + "databoundValidation.thtest");
  }

  @Test
  public void textarea_with_invalid_size_throws() {
    ThymeleafFragmentTester.run(DIR + "invalidSize.thtest");
  }

  @Test
  public void textarea_with_name_containing_spaces_throws() {
    ThymeleafFragmentTester.run(DIR + "nameWithSpaces.thtest");
  }

  @Test
  public void textarea_escapes_html_special_characters() {
    ThymeleafFragmentTester.run(DIR + "escapesHtml.thtest");
  }
}
