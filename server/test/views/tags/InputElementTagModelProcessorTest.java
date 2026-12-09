package views.tags;

import org.junit.Test;
import play.data.validation.Constraints;
import support.thymeleaf.ThymeleafFragmentTester;

/**
 * Renders {@code <cf:input>} elements via {@link InputElementTagModelProcessor} with
 * thymeleaf-testing and compares the result against the expected markup.
 *
 * <p>Each case is a {@code .thtest} file under {@code test/resources/thymeleaf/tags/input/}.
 */
public final class InputElementTagModelProcessorTest {

  private static final String DIR = "tags/input/";

  public static final class ConstraintModel {
    @Constraints.Required private String name;

    public ConstraintModel(String name) {
      this.name = name;
    }

    public String getName() {
      return this.name;
    }

    public String getClassName() {
      return this.getClass().getName();
    }
  }

  @Test
  public void basic_text_input() {
    ThymeleafFragmentTester.run(DIR + "basic.thtest");
  }

  @Test
  public void basic_text_input_plain() {
    ThymeleafFragmentTester.run(DIR + "basicPlain.thtest");
  }

  @Test
  public void disabled_input() {
    ThymeleafFragmentTester.run(DIR + "disabled.thtest");
  }

  @Test
  public void disabled_input_plain() {
    ThymeleafFragmentTester.run(DIR + "disabledPlain.thtest");
  }

  @Test
  public void readonly_input() {
    ThymeleafFragmentTester.run(DIR + "readonly.thtest");
  }

  @Test
  public void readonly_input_plain() {
    ThymeleafFragmentTester.run(DIR + "readonlyPlain.thtest");
  }

  @Test
  public void input_with_value() {
    ThymeleafFragmentTester.run(DIR + "value.thtest");
  }

  @Test
  public void input_with_value_plain() {
    ThymeleafFragmentTester.run(DIR + "valuePlain.thtest");
  }

  @Test
  public void input_with_placeholder() {
    ThymeleafFragmentTester.run(DIR + "placeholder.thtest");
  }

  @Test
  public void input_with_placeholder_plain() {
    ThymeleafFragmentTester.run(DIR + "placeholderPlain.thtest");
  }

  @Test
  public void input_with_help_text() {
    ThymeleafFragmentTester.run(DIR + "helpText.thtest");
  }

  @Test
  public void input_with_help_text_plain() {
    ThymeleafFragmentTester.run(DIR + "helpTextPlain.thtest");
  }

  @Test
  public void input_with_validation_error() {
    ThymeleafFragmentTester.run(DIR + "validationError.thtest");
  }

  @Test
  public void input_with_validation_error_plain() {
    ThymeleafFragmentTester.run(DIR + "validationErrorPlain.thtest");
  }

  @Test
  public void required_input() {
    ThymeleafFragmentTester.run(DIR + "required.thtest");
  }

  @Test
  public void required_input_plain() {
    ThymeleafFragmentTester.run(DIR + "requiredPlain.thtest");
  }

  @Test
  public void input_type_date() {
    ThymeleafFragmentTester.run(DIR + "typeDate.thtest");
  }

  @Test
  public void input_type_email() {
    ThymeleafFragmentTester.run(DIR + "typeEmail.thtest");
  }

  @Test
  public void input_type_password() {
    ThymeleafFragmentTester.run(DIR + "typePassword.thtest");
  }

  @Test
  public void input_type_number() {
    ThymeleafFragmentTester.run(DIR + "typeNumber.thtest");
  }

  @Test
  public void input_type_tel() {
    ThymeleafFragmentTester.run(DIR + "typeTel.thtest");
  }

  @Test
  public void input_type_url() {
    ThymeleafFragmentTester.run(DIR + "typeUrl.thtest");
  }

  @Test
  public void input_size_2xs() {
    ThymeleafFragmentTester.run(DIR + "size2xs.thtest");
  }

  @Test
  public void input_size_small() {
    ThymeleafFragmentTester.run(DIR + "sizeSmall.thtest");
  }

  @Test
  public void input_size_medium() {
    ThymeleafFragmentTester.run(DIR + "sizeMedium.thtest");
  }

  @Test
  public void input_with_all_attributes() {
    ThymeleafFragmentTester.run(DIR + "allAttributes.thtest");
  }

  @Test
  public void input_with_all_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "allAttributesPlain.thtest");
  }

  @Test
  public void input_with_error_and_help_text() {
    ThymeleafFragmentTester.run(DIR + "errorAndHelpText.thtest");
  }

  @Test
  public void input_with_data_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesPlain.thtest");
  }

  @Test
  public void input_with_data_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "dataAttributesThymeleaf.thtest");
  }

  @Test
  public void input_with_aria_attributes_plain() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesPlain.thtest");
  }

  @Test
  public void input_with_aria_attributes_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "ariaAttributesThymeleaf.thtest");
  }

  @Test
  public void input_with_complex_name() {
    ThymeleafFragmentTester.run(DIR + "complexName.thtest");
  }

  @Test
  public void mixed_thymeleaf_and_plain_attributes() {
    ThymeleafFragmentTester.run(DIR + "mixedAttributes.thtest");
  }

  @Test
  public void basic_text_input_databound_validation() {
    ThymeleafFragmentTester.run(DIR + "databoundValidation.thtest");
  }

  @Test
  public void input_without_id_throws() {
    ThymeleafFragmentTester.run(DIR + "missingId.thtest");
  }

  @Test
  public void input_with_blank_id_throws() {
    ThymeleafFragmentTester.run(DIR + "blankId.thtest");
  }

  @Test
  public void input_without_name_throws() {
    ThymeleafFragmentTester.run(DIR + "missingName.thtest");
  }

  @Test
  public void input_with_blank_name_throws() {
    ThymeleafFragmentTester.run(DIR + "blankName.thtest");
  }

  @Test
  public void input_without_label_throws() {
    ThymeleafFragmentTester.run(DIR + "missingLabel.thtest");
  }

  @Test
  public void input_with_blank_label_throws() {
    ThymeleafFragmentTester.run(DIR + "blankLabel.thtest");
  }

  @Test
  public void input_with_invalid_size_throws() {
    ThymeleafFragmentTester.run(DIR + "invalidSize.thtest");
  }

  @Test
  public void input_with_validation_class_without_field_throws() {
    ThymeleafFragmentTester.run(DIR + "validationClassWithoutField.thtest");
  }

  @Test
  public void input_with_validation_field_without_class_throws() {
    ThymeleafFragmentTester.run(DIR + "validationFieldWithoutClass.thtest");
  }

  @Test
  public void input_with_invalid_minLength_throws() {
    ThymeleafFragmentTester.run(DIR + "invalidMinLength.thtest");
  }

  @Test
  public void input_with_invalid_maxLength_throws() {
    ThymeleafFragmentTester.run(DIR + "invalidMaxLength.thtest");
  }

  @Test
  public void input_with_null_id_thymeleaf_throws() {
    ThymeleafFragmentTester.run(DIR + "nullId.thtest");
  }

  @Test
  public void input_with_null_name_thymeleaf_throws() {
    ThymeleafFragmentTester.run(DIR + "nullName.thtest");
  }

  @Test
  public void input_with_null_label_thymeleaf_throws() {
    ThymeleafFragmentTester.run(DIR + "nullLabel.thtest");
  }

  @Test
  public void input_with_whitespace_only_id_throws() {
    ThymeleafFragmentTester.run(DIR + "whitespaceId.thtest");
  }

  @Test
  public void input_with_whitespace_only_name_throws() {
    ThymeleafFragmentTester.run(DIR + "whitespaceName.thtest");
  }

  @Test
  public void input_with_whitespace_only_label_throws() {
    ThymeleafFragmentTester.run(DIR + "whitespaceLabel.thtest");
  }

  @Test
  public void input_with_name_containing_spaces_throws() {
    ThymeleafFragmentTester.run(DIR + "nameWithSpaces.thtest");
  }

  @Test
  public void input_escapes_html_special_characters_thymeleaf() {
    ThymeleafFragmentTester.run(DIR + "escapesHtmlThymeleaf.thtest");
  }

  @Test
  public void input_escapes_html_special_characters_plain_entities() {
    ThymeleafFragmentTester.run(DIR + "escapesHtmlPlainEntities.thtest");
  }

  @Test
  public void input_escapes_html_special_characters_literal_entities() {
    ThymeleafFragmentTester.run(DIR + "escapesHtmlLiteralEntities.thtest");
  }
}
