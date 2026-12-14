package views.components;

import static org.assertj.core.api.Assertions.assertThat;

import j2html.attributes.Attr;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.Test;

public final class FieldWithLabelTest {

  @Test
  public void createInput_rendersInput() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.input().setId("id");
    assertThat(fieldWithLabel.getInputTag().render()).contains("<input");
  }

  @Test
  public void createTextArea_rendersTextArea() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.textArea().setId("id");
    String fieldHtml = fieldWithLabel.getTextareaTag().render();
    assertThat(fieldHtml).contains("id=\"id\"");
    assertThat(fieldHtml).contains("<textarea");
  }

  @Test
  public void createNumber_rendersNumberInput() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number();
    assertThat(fieldWithLabel.getNumberTag().render()).contains("<input");
    assertThat(fieldWithLabel.getNumberTag().render()).contains("type=\"number\"");
  }

  @Test
  public void createTextArea_setsRandomId() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.textArea().setId("id");
    // Check that we do not have an empty id.
    assertThat(fieldWithLabel.getTextareaTag().render()).doesNotContain("id ");
    assertThat(fieldWithLabel.getTextareaTag().render()).doesNotContain("id=\"\"");
  }

  @Test
  public void createInput_setsRandomId() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.input();
    // Check that we do not have an empty id.
    assertThat(fieldWithLabel.getInputTag().render()).doesNotContain("id ");
    assertThat(fieldWithLabel.getInputTag().render()).doesNotContain("id=\"\"");
  }

  @Test
  public void createInput_setsMaxLengthDefault() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.input();
    // Check that we set the max length.
    assertThat(fieldWithLabel.getInputTag().render()).contains("maxlength=\"10000\"");
  }

  @Test
  public void createNumber_setsRandomId() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number();
    // Check that we do not have an empty id.
    assertThat(fieldWithLabel.getNumberTag().render()).doesNotContain("id ");
    assertThat(fieldWithLabel.getNumberTag().render()).doesNotContain("id=\"\"");
  }

  @Test
  public void number_setsNoValueByDefault() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number();
    // No "value"="some-value" attribute. But allow "this.value" in script.
    assertThat(fieldWithLabel.getNumberTag().render()).doesNotContain(" value");
  }

  @Test
  public void number_setsGivenNumberValue() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number().setValue(OptionalInt.of(6));
    assertThat(fieldWithLabel.getNumberTag().render()).contains("value=\"6\"");
  }

  @Test
  public void number_setsMaxValue() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number().setMax(OptionalLong.of(5L));
    assertThat(fieldWithLabel.getNumberTag().render()).contains("max=\"5\"");
  }

  @Test
  public void number_setsMinValue() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number().setMin(OptionalLong.of(1L));
    assertThat(fieldWithLabel.getNumberTag().render()).contains("min=\"1\"");
  }

  @Test
  public void number_setsInputmodeDecimal() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number();
    assertThat(fieldWithLabel.getNumberTag().render()).contains("inputmode=\"decimal\"");
  }

  @Test
  public void number_setsStepAnyDefault() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number().setMax(OptionalLong.of(5L));
    assertThat(fieldWithLabel.getNumberTag().render()).contains("step=\"any\"");
  }

  @Test
  public void withNoErrors_DoesNotContainAriaAttributes() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.number().setId("field-id");
    String rendered = fieldWithLabel.getNumberTag().render();

    assertThat(rendered)
        .containsPattern("<div id=\"field-id-errors\" class=\"[^\"]*hidden[^\"]*\">");
  }

  @Test
  public void canChangeId() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.textArea().setId("id");
    fieldWithLabel.setId("other_id");
    String fieldHtml = fieldWithLabel.getTextareaTag().render();
    assertThat(fieldHtml).contains("id=\"other_id\"");
  }

  @Test
  public void createTextarea_setsMaxLengthDefault() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.textArea();
    fieldWithLabel.setMaxLength(4567);

    assertThat(fieldWithLabel.getInputTag().render()).contains("maxlength=\"4567\"");
  }

  @Test
  public void canEditAfterRender() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.textArea().setId("id");
    String fieldHtml = fieldWithLabel.getTextareaTag().render();
    assertThat(fieldWithLabel.getTextareaTag().render()).isEqualTo(fieldHtml);
    fieldWithLabel.setId("other_id");
    String otherFieldHtml = fieldWithLabel.getTextareaTag().render();
    assertThat(otherFieldHtml).isNotEqualTo(fieldHtml);
    fieldWithLabel.setValue("value");
    assertThat(fieldWithLabel.getTextareaTag().render()).isNotEqualTo(otherFieldHtml);
    assertThat(fieldWithLabel.getTextareaTag().render()).isNotEqualTo(fieldHtml);
    fieldWithLabel.setId("id");
    fieldWithLabel.setValue("");
    assertThat(fieldWithLabel.getTextareaTag().render()).isEqualTo(fieldHtml);
  }

  @Test
  public void autofocusIsNotPresent() {
    FieldWithLabel fieldWithLabel = FieldWithLabel.input();
    String rendered = fieldWithLabel.getInputTag().render();

    assertThat(rendered).doesNotContain(Attr.AUTOFOCUS);
  }

  @Test
  public void renderFieldWithGenericLabel_usesInputLabelClass() {
    FieldWithLabel fieldWithLabel =
        FieldWithLabel.input()
            .setId("test-id")
            .setFieldName("test-field")
            .setLabelText("Test Label");

    String rendered = fieldWithLabel.getInputTag().render();

    // Should use the regular INPUT_LABEL class which includes pointer-events-none
    assertThat(rendered).contains("pointer-events-none");
    assertThat(rendered).contains("text-gray-600");
    assertThat(rendered).contains("text-base");
  }

  @Test
  public void renderFieldWithSubLabel_hasSubLabel() {
    FieldWithLabel fieldWithLabel =
        FieldWithLabel.input()
            .setId("test-id")
            .setFieldName("test-field")
            .setLabelText("Test Label")
            .setSubLabelText("sub test");

    String rendered = fieldWithLabel.getInputTag().render();

    // Should use the regular INPUT_LABEL class which includes pointer-events-none
    assertThat(rendered)
        .contains(
            "<p class=\"text-xs text-gray-500 pb-3 text-base px-1\"><span>sub test</span></p>");
  }
}
