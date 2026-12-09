package views.style;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class StyleUtilsTest {

  @Test
  public void applyUtilityClass_singleReturnsExpected() {
    String expected = "hover:bg-blue-100";
    String result = StyleUtils.applyUtilityClass(StyleUtils.HOVER, "bg-blue-100");

    assertThat(result).isEqualTo(expected);
  }

  @Test
  public void applyUtility_multiReturnsExpected() {
    String expected = "focus:outline-none focus:ring-2";
    String result = StyleUtils.applyUtilityClass(StyleUtils.FOCUS, "outline-none", "ring-2");

    assertThat(result).isEqualTo(expected);
  }

  @Test
  public void focus_returnsExpected() {
    String expected = "focus:outline-none focus:ring-2";
    String result = StyleUtils.focus("outline-none", "ring-2");
    assertThat(result).isEqualTo(expected);

    expected = "focus:outline-none";
    result = StyleUtils.focus("outline-none");
    assertThat(result).isEqualTo(expected);
  }

  @Test
  public void hover_returnsExpected() {
    String expected = "hover:outline-none hover:ring-2";
    String result = StyleUtils.hover("outline-none", "ring-2");
    assertThat(result).isEqualTo(expected);

    expected = "hover:outline-none";
    result = StyleUtils.hover("outline-none");
    assertThat(result).isEqualTo(expected);
  }
}
