package helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import junitparams.naming.TestCaseName;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import repository.QuestionRepository;
import repository.ResetPostgres;

@RunWith(JUnitParamsRunner.class)
public final class UniqueAdminNameGeneratorTest extends ResetPostgres {
  private static final String MAX_COPY_NUMBER_WORDS =
      "nine hundred ninety nine thousand nine hundred ninety nine";
  private UniqueAdminNameGenerator generator;

  @Before
  public void setUp() {
    generator = new UniqueAdminNameGenerator(instanceOf(QuestionRepository.class));
  }

  @Test
  public void generate_noExistingMatch_makesFirst() {
    // Existing unrelated question.
    resourceCreator.insertQuestion("name-question");

    // Generates a new name and doesn't use an existing questions name.
    assertThat(generator.generate("admin-name-unmatched", new ArrayList<>()))
        .isEqualTo("admin-name-unmatched - copy");
  }

  @Test
  @Parameters({
    "name-question", // base name
    "name-question - copy two", // copy that exists
    "name-question - copy ten" // future name that skips previous names.
  })
  public void generate_intermediateCopies_findsNext(String originalName) {
    resourceCreator.insertQuestion("name-question");
    resourceCreator.insertQuestion("name-question - copy");
    resourceCreator.insertQuestion("name-question - copy two");

    // Copying the original or any copy (even a later one, like "copy ten") gives the first free
    // copy name.
    assertThat(generator.generate(originalName, new ArrayList<>()))
        .isEqualTo("name-question - copy three");
  }

  @Test
  @Parameters(method = "copySuffixCases")
  public void generate_copySuffix_onlyStrippedWhenBaseQuestionExists(
      String[] existingNames, String originalName, String expectedName) {
    for (String existingName : existingNames) {
      resourceCreator.insertQuestion(existingName);
    }

    assertThat(generator.generate(originalName, new ArrayList<>())).isEqualTo(expectedName);
  }

  /**
   * Each case is {questions that exist, name being copied, expected new name}. A " - copy ..."
   * suffix is only stripped when the name before it exists and the words after "copy" are a
   * spelled-out number.
   */
  @SuppressWarnings("unused") // Used by @Parameters
  private static Object[] copySuffixCases() {
    return new Object[] {
      // The base question exists, so the suffix is ours: pick the first free copy name.
      new Object[] {
        new String[] {"fee", "fee - copy", "fee - copy two"}, "fee - copy two", "fee - copy three"
      },
      new Object[] {new String[] {"fee", "fee - copy"}, "fee - copy", "fee - copy two"},
      // Which copy numbers exist doesn't matter, only which is free first.
      new Object[] {
        new String[] {"fee", "fee - copy", "fee - copy three"}, "fee - copy three", "fee - copy two"
      },
      new Object[] {new String[] {"fee", "fee - copy three"}, "fee - copy three", "fee - copy"},
      // The base question doesn't exist, so the suffix is part of the name.
      new Object[] {new String[] {"fee - copy two"}, "fee - copy two", "fee - copy two - copy"},
      new Object[] {new String[] {"fee - copy"}, "fee - copy", "fee - copy - copy"},
      // Not a number after "copy", so there is no copy suffix, even if the base question exists.
      new Object[] {new String[] {"fee - copy form"}, "fee - copy form", "fee - copy form - copy"},
      new Object[] {
        new String[] {"fee", "fee - copy form"}, "fee - copy form", "fee - copy form - copy"
      },
    };
  }

  @Test
  public void generate_keepsLegacySuffix() {
    resourceCreator.insertQuestion("name-question");
    resourceCreator.insertQuestion("name-question -_- a");

    String newAdminName = generator.generate("name-question -_- a", new ArrayList<>());
    assertThat(newAdminName).isEqualTo("name-question -_- a - copy");
  }

  @Test
  @Parameters({
    "license date (pet list set - copy)", // question in a list set that is itself a copy
    "license date (pet list set - copy) - copy" // a copy of that question
  })
  public void generate_listSetNameIsACopy_keepsListSetSuffix(String originalName) {
    resourceCreator.insertQuestion("license date (pet list set - copy)");
    resourceCreator.insertQuestion("license date (pet list set - copy) - copy");

    // Only a "- copy" suffix at the end of the name is replaced. The list set's own "- copy",
    // inside the parentheses, stays part of the base name.
    assertThat(generator.generate(originalName, new ArrayList<>()))
        .isEqualTo("license date (pet list set - copy) - copy two");
  }

  @Test
  public void generate_manyCopies_eachHasADistinctName() {
    resourceCreator.insertQuestion("name-question");
    List<String> namesSoFar = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      namesSoFar.add(generator.generate("name-question", namesSoFar));
    }

    assertThat(namesSoFar).doesNotHaveDuplicates();
    assertThat(namesSoFar.getFirst()).isEqualTo("name-question - copy");
    assertThat(namesSoFar.get(20)).isEqualTo("name-question - copy twenty one");
    assertThat(namesSoFar.get(24)).isEqualTo("name-question - copy twenty five");
  }

  @Test
  @Parameters(method = "numberWordCases")
  @TestCaseName("{method}({0} -> \"{1}\")")
  public void numberToWords_spellsOutNumber(int number, String expectedWords) {
    assertThat(UniqueAdminNameGenerator.numberToWords(number)).isEqualTo(expectedWords);
  }

  /** Every ONES and TEENS value, every TENS word, and both sides of each unit boundary. */
  @SuppressWarnings("unused") // Used by @Parameters
  private static Object[] numberWordCases() {
    return new Object[] {
      // ONES: 1 through 9; TEENS: 10 through 19
      new Object[] {1, "one"},
      new Object[] {2, "two"},
      new Object[] {3, "three"},
      new Object[] {4, "four"},
      new Object[] {5, "five"},
      new Object[] {6, "six"},
      new Object[] {7, "seven"},
      new Object[] {8, "eight"},
      new Object[] {9, "nine"},
      new Object[] {10, "ten"},
      new Object[] {11, "eleven"},
      new Object[] {12, "twelve"},
      new Object[] {13, "thirteen"},
      new Object[] {14, "fourteen"},
      new Object[] {15, "fifteen"},
      new Object[] {16, "sixteen"},
      new Object[] {17, "seventeen"},
      new Object[] {18, "eighteen"},
      new Object[] {19, "nineteen"},
      // Tens boundaries: each X9 -> (X+1)0, and the first value after each tens word
      new Object[] {20, "twenty"},
      new Object[] {21, "twenty one"},
      new Object[] {29, "twenty nine"},
      new Object[] {30, "thirty"},
      new Object[] {31, "thirty one"},
      new Object[] {39, "thirty nine"},
      new Object[] {40, "forty"},
      new Object[] {41, "forty one"},
      new Object[] {49, "forty nine"},
      new Object[] {50, "fifty"},
      new Object[] {51, "fifty one"},
      new Object[] {59, "fifty nine"},
      new Object[] {60, "sixty"},
      new Object[] {61, "sixty one"},
      new Object[] {69, "sixty nine"},
      new Object[] {70, "seventy"},
      new Object[] {71, "seventy one"},
      new Object[] {79, "seventy nine"},
      new Object[] {80, "eighty"},
      new Object[] {81, "eighty one"},
      new Object[] {89, "eighty nine"},
      new Object[] {90, "ninety"},
      new Object[] {91, "ninety one"},
      // Tens -> hundreds
      new Object[] {99, "ninety nine"},
      new Object[] {100, "one hundred"},
      new Object[] {101, "one hundred one"},
      new Object[] {109, "one hundred nine"},
      new Object[] {110, "one hundred ten"},
      new Object[] {119, "one hundred nineteen"},
      new Object[] {120, "one hundred twenty"},
      new Object[] {199, "one hundred ninety nine"},
      new Object[] {200, "two hundred"},
      // Hundreds -> thousands
      new Object[] {999, "nine hundred ninety nine"},
      new Object[] {1000, "one thousand"},
      new Object[] {1001, "one thousand one"},
      new Object[] {1099, "one thousand ninety nine"},
      new Object[] {1100, "one thousand one hundred"},
      new Object[] {9999, "nine thousand nine hundred ninety nine"},
      new Object[] {10_000, "ten thousand"},
      new Object[] {99_999, "ninety nine thousand nine hundred ninety nine"},
      new Object[] {100_000, "one hundred thousand"},
      // Thousands -> just below one million (the limit)
      new Object[] {999_999, MAX_COPY_NUMBER_WORDS},
    };
  }

  @Test
  @Parameters({"1000000", "1000001", "2000000", "2147483647"})
  public void numberToWords_oneMillionOrMore_throws(int number) {
    assertThatThrownBy(() -> UniqueAdminNameGenerator.numberToWords(number))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Can't spell out");
  }

  @Test
  @Parameters(method = "generateBoundaryCases")
  @TestCaseName("{method}(copies 1..{0} taken -> \"{1}\")")
  public void generate_crossesBoundary(int lastTakenCopy, String expectedName) {
    List<String> namesSoFar = new ArrayList<>(List.of("name-question - copy"));
    for (int i = 2; i <= lastTakenCopy; i++) {
      namesSoFar.add("name-question - copy " + UniqueAdminNameGenerator.numberToWords(i));
    }

    assertThat(generator.generate("name-question", namesSoFar)).isEqualTo(expectedName);
  }

  /** Boundary cases from the Nth copy to the next expected value in words. */
  @SuppressWarnings("unused") // Used by @Parameters
  private static Object[] generateBoundaryCases() {
    return new Object[] {
      new Object[] {1, "name-question - copy two"},
      new Object[] {9, "name-question - copy ten"},
      new Object[] {19, "name-question - copy twenty"},
      new Object[] {20, "name-question - copy twenty one"},
      new Object[] {29, "name-question - copy thirty"},
      new Object[] {99, "name-question - copy one hundred"},
      new Object[] {100, "name-question - copy one hundred one"},
      new Object[] {119, "name-question - copy one hundred twenty"},
      new Object[] {999, "name-question - copy one thousand"},
    };
  }

  @Test
  public void nameHasConflict_happyPath_noConflict() {
    resourceCreator.insertQuestion("name-question");
    assertThat(generator.nameHasConflict("new-name-question", new ArrayList<>())).isEqualTo(false);
  }

  @Test
  public void nameHasConflict_existingQuestionContainsConflict_findsConflict() {
    resourceCreator.insertQuestion("name-question");
    assertThat(generator.nameHasConflict("name-question", new ArrayList<>())).isEqualTo(true);
  }

  @Test
  public void nameHasConflict_newNamesSoFarContainsConflict_findsConflict() {
    ArrayList<String> newNamesSoFar = new ArrayList<>();
    newNamesSoFar.add("name-question");
    assertThat(generator.nameHasConflict("name-question", newNamesSoFar)).isEqualTo(true);
  }
}
