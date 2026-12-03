package views;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.Test;
import repository.ResetPostgres;
import services.LocalizedStrings;
import services.program.ProgramDefinition;
import support.ProgramBuilder;

public final class ProgramImageUtilsTest extends ResetPostgres {
  private final String englishDescription = "Program description in English";
  private final String chineseDescription = "程序中文說明";
  private final String englishProgramName = "Program Name in English";
  private final String chineseProgramName = "程式的中文名稱";

  @Test
  public void getProgramImageAltText_picksTranslation() {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram(englishProgramName)
            .setLocalizedSummaryImageDescription(
                LocalizedStrings.of(
                    Locale.ENGLISH, englishDescription, Locale.CHINESE, chineseDescription))
            .build()
            .getProgramDefinition();

    String actual = ProgramImageUtils.getProgramImageAltText(program, Locale.CHINESE);
    assertThat(actual).isEqualTo(chineseDescription);
  }

  @Test
  public void getProgramImageAltText_fallsBackToDefault() {
    ProgramDefinition program =
        ProgramBuilder.newDraftProgram(englishProgramName)
            .withLocalizedName(Locale.CHINESE, chineseProgramName)
            .build()
            .getProgramDefinition();

    // Chinese description is not available, so expect the Chinese program name
    String actual = ProgramImageUtils.getProgramImageAltText(program, Locale.CHINESE);
    assertThat(actual).isEqualTo(chineseProgramName);
  }
}
