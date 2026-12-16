package views.style;

import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Utility class for applying styles. */
public final class StyleUtils {
  public static String FOCUS = "focus";
  public static String HOVER = "hover";
  public static String DISABLED = "disabled";

  public static String RESPONSIVE_2XL = "2xl";

  public static String applyUtilityClass(String utility, String... styles) {
    return applyUtilityClass(utility, Stream.of(styles));
  }

  public static String applyUtilityClass(String utility, Stream<String> styles) {
    return styles.map(entry -> utility + ":" + entry).collect(Collectors.joining(" "));
  }

  public static String disabled(String... styles) {
    return applyUtilityClass(DISABLED, styles);
  }

  public static String focus(String... styles) {
    return applyUtilityClass(FOCUS, styles);
  }

  public static String hover(String... styles) {
    return applyUtilityClass(HOVER, styles);
  }

  public static String responsive2XLarge(String... styles) {
    return applyUtilityClass(RESPONSIVE_2XL, styles);
  }

  public static String joinStyles(String... styles) {
    return String.join(" ", styles);
  }

  public static String removeStyles(String style, String... stylesToRemove) {
    return Stream.of(stylesToRemove)
        .reduce(style, (acc, styleToRemove) -> acc.replace(styleToRemove, ""))
        .trim();
  }
}
