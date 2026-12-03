package helpers;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.inject.Inject;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import repository.QuestionRepository;
import services.LocalizedStrings;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.TextQuestionDefinition;

/** Class to generate a new, unique admin name for program questions. */
public final class UniqueAdminNameGenerator {
  /** {@link #numberToWords} only spells out numbers below this. */
  private static final int ONE_MILLION_LIMIT = 1_000_000;

  /**
   * From this copy number on, {@link #generate} logs a warning that it will stop working at {@link
   * #ONE_MILLION_LIMIT}.
   */
  private static final int COPY_NUMBER_WARNING_THRESHOLD = 999_000;

  private static final Logger logger = LoggerFactory.getLogger(UniqueAdminNameGenerator.class);

  /**
   * Words for 0 through 9, indexed by value. Used on their own, after a tens word ("twenty one"),
   * and before "hundred" ("one hundred"). Zero is empty because it's never used in those places.
   */
  private static final String[] ONES = {
    "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"
  };

  /** Words for 10 through 19, indexed by value minus 10. */
  private static final String[] TEENS = {
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen"
  };

  /**
   * Words for the tens from 20 through 90, indexed by the tens digit. 0 and 1 are empty because
   * those ranges use {@link #ONES} and {@link #TEENS}.
   */
  private static final String[] TENS = {
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
  };

  /** A regex alternation that matches any individual word {@link #numberToWords} can write */
  private static final String NUMBER_WORD =
      Stream.concat(
              Stream.of(ONES, TEENS, TENS).flatMap(Arrays::stream),
              Stream.of("hundred", "thousand"))
          .filter(word -> !word.isEmpty())
          .collect(Collectors.joining("|"));

  /**
   * A regex pattern that matches suffixes this class adds to create naming sequences: "- copy", "-
   * copy two", "- copy thirty seven", etc.
   *
   * <p>Only spelled-out number words count, so "fees - copy form" does not match as it is not part
   * of the sequence.
   *
   * <p>It does not attempt to match only valid sequences of the words as that is onerous.
   *
   * <p>Legacy " -_- a" suffixes are left as part of the base name, and any future changes need to
   * account for all preceding formats as the admin ID key generator elides name values to generate
   * the keys, and we can't change the key that is generated. See {@link
   * QuestionDefinition#getQuestionNameKey()}
   */
  private static final Pattern SUFFIX_PATTERN =
      Pattern.compile(String.format(" - copy(?: (?:%s))*$", NUMBER_WORD));

  private final QuestionRepository questionRepository;

  @Inject
  public UniqueAdminNameGenerator(QuestionRepository questionRepository) {
    this.questionRepository = checkNotNull(questionRepository);
  }

  /**
   * Generate a new admin name for a question of the format "original admin name - copy", or
   * "original admin name - copy two" (three, four, ...) for later copies.
   *
   * <p>A copy suffix on {@code originalName} (" - copy", " - copy two", ...) is removed first and
   * updated for the first sequence item available for the base name, but only if a question exists
   * for the base name. This represents that this name was most likely a system generated copy of
   * another one, and not something the user entered. A user could still create the same sequence,
   * but that edge case is not handled due to the unlikelihood, the difficulty in preventing it, and
   * that the impact is minor.
   *
   * <p>If a question doesn't exist with the base name, the suffix is treated as part of the base
   * name, assuming that the admin wrote it.
   *
   * <p>The first name in the sequence that isn't already a question's admin name is chosen,
   * regardless of which copy numbers exist or are skipped. For example:
   *
   * <ul>
   *   <li>If "sample question", "sample question - copy" and "sample question - copy two" exist,
   *       copying "sample question" or "sample question - copy ten" generates "sample question -
   *       copy three".
   *   <li>If "fee", "fee - copy" and "fee - copy three" exist, copying "fee - copy three" generates
   *       "fee - copy two".
   *   <li>If "fee" doesn't exist, copying "fee - copy two" generates "fee - copy two - copy".
   *   <li>"fee - copy form" has no copy suffix ("form" isn't a number), so copying it generates
   *       "fee - copy form - copy".
   * </ul>
   *
   * <p>The count is spelled out in words because question admin id keys drop digits (see {@link
   * QuestionDefinition#getQuestionNameKey()}), so "copy 2" and "copy 3" would share a key.
   *
   * <p>A previous version of this used the suffix scheme "-_- a" but that was deemed not
   * human-readable as the value became more visible to admins such as in the enumerator list set
   * flow which makes copies; so we switched to this format.
   *
   * <p>Note: always generates a new name. Callers should ensure that the {@code originalName}
   * already exists before calling this method, as otherwise it may be returned.
   */
  public String generate(String originalName, List<String> newNamesSoFar) {
    // If the question name has a copy suffix (for example "admin name - copy two") and the question
    // it would be a copy of exists, strip the suffix to find the base name. This lets us correctly
    // increment the copy number so we don't end up with admin names like "admin name - copy -
    // copy" when this method generated the first "- copy". If that question
    // doesn't  exist, the suffix is included as part of the name.
    Matcher matcher = SUFFIX_PATTERN.matcher(originalName);
    String newNameBase = originalName;
    if (matcher.find()) {
      String strippedName = originalName.substring(0, matcher.start());
      if (nameHasConflict(strippedName, newNamesSoFar)) {
        newNameBase = strippedName;
      }
    }

    // Loop through the copy sequence values until we find one not used
    // already.
    int copyNumber = 0;
    String newName;
    do {
      ++copyNumber;
      try {
        newName = formatCopyName(newNameBase, copyNumber);
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException(
            String.format(
                "Can't generate a new admin name for a copy of \"%s\": %s",
                newNameBase, e.getMessage()),
            e);
      }
    } while (nameHasConflict(newName, newNamesSoFar));

    if (copyNumber >= COPY_NUMBER_WARNING_THRESHOLD) {
      logger.warn(
          "Generated admin name \"{}\", copy number {} of \"{}\". Generating copy names stops"
              + " working at copy number one million.",
          newName,
          copyNumber,
          newNameBase);
    }
    return newName;
  }

  /**
   * The first copy is "{base} - copy"; later ones are "{base} - copy two", " {base} - copy three",
   * etc.
   */
  private static String formatCopyName(String base, int copyNumber) {
    return copyNumber == 1
        ? "%s - copy".formatted(base)
        : "%s - copy %s".formatted(base, numberToWords(copyNumber));
  }

  /**
   * Spells out a positive number below one million in lowercase words separated by spaces, for
   * example 21 becomes "twenty one" and 1105 becomes "one thousand one hundred five". Words are
   * separated by spaces rather than hyphens so each number keeps a distinct question key.
   *
   * <p>Zero gives an empty string, so a zero remainder adds nothing: 100 is "one hundred", not "one
   * hundred zero".
   *
   * @throws IllegalArgumentException if {@code number} is one million or more
   */
  static String numberToWords(int number) {
    if (number >= ONE_MILLION_LIMIT) {
      throw new IllegalArgumentException(
          String.format("Can't spell out %d; it must be less than one million.", number));
    }
    if (number < 10) {
      return ONES[number];
    }
    if (number < 20) {
      return TEENS[number - 10];
    }
    if (number < 100) {
      return joinWords(TENS[number / 10], ONES[number % 10]);
    }
    if (number < 1000) {
      return joinWords(ONES[number / 100] + " hundred", numberToWords(number % 100));
    }
    return joinWords(numberToWords(number / 1000) + " thousand", numberToWords(number % 1000));
  }

  private static String joinWords(String first, String second) {
    return second.isEmpty() ? first : first + " " + second;
  }

  /**
   * Checks whether {@code name} is contained in {@code newNamesSoFar}, or whether there is an
   * already existing question with the same admin name.
   */
  public boolean nameHasConflict(String name, List<String> newNamesSoFar) {
    // Check if any of the names we've already generated might conflict with this one.
    // We can compare raw names, rather than keys, because everything we generate
    // follows the same pattern and will reduce to keys in the same way.
    if (newNamesSoFar.contains(name)) {
      return true;
    }
    QuestionDefinition testQuestion =
        new TextQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName(name)
                .setDescription("description")
                .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                .build());

    return questionRepository.findConflictingQuestion(testQuestion).isPresent();
  }
}
