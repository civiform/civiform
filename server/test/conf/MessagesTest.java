package conf;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSortedMap;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests that the messages files are in sync. Reads in the keys from the primary language file,
 * `messages`, and ensures the keys are in sync with the `messages.*` files.
 */
@RunWith(JUnitParamsRunner.class)
public final class MessagesTest {

  // The directory where messages files are stored.
  private static final String PREFIX_PATH = "conf/i18n/";

  // The file name of the primary language file.
  private static final String PRIMARY_LANGUAGE_FILE_NAME = "messages";

  // The file name of the en-US file.
  private static final String EN_US_LANGUAGE_FILE_NAME = "messages.en-US";

  private static final String PRIMARY_LANGUAGE_FILE_PATH = PREFIX_PATH + PRIMARY_LANGUAGE_FILE_NAME;

  private static final String EN_US_LANGUAGE_FILE_PATH = PREFIX_PATH + EN_US_LANGUAGE_FILE_NAME;

  private static final String LOW_RIGHT_DOUBLE_QUOTATION_MARK = "\u201E";
  private static final String LEFT_DOUBLE_QUOTATION_MARK = "\u201C";

  // Check for prohibited characters, such as smart quotes, that may have been added by mistake by
  // Excel or Sheets
  private static final Set<String> PROHIBITED_CHARACTERS =
      Set.of(
          // "Smart quotes"
          "\u2019", // RIGHT SINGLE QUOTATION MARK
          LEFT_DOUBLE_QUOTATION_MARK,
          "\u201D" // RIGHT DOUBLE QUOTATION MARK
          );

  // Words that should not be in the internationalization files, such as civic entity-specific
  // names.
  private static final Set<String> PROHIBITED_WORDS =
      Set.of(
          "Seattle",
          "Washington",
          "Bloomington",
          "Indiana",
          "Arkansas",
          "Charlotte",
          "North Carolina");

  // Cached entries for all messages files, loaded once before tests run.
  private static ImmutableMap<String, ImmutableSortedMap<String, String>> entriesByFile;

  @BeforeClass
  public static void loadMessageFiles() throws Exception {
    ImmutableMap.Builder<String, ImmutableSortedMap<String, String>> builder =
        ImmutableMap.builder();
    builder.put(PRIMARY_LANGUAGE_FILE_PATH, readEntriesFromFile(PRIMARY_LANGUAGE_FILE_PATH));
    builder.put(EN_US_LANGUAGE_FILE_PATH, readEntriesFromFile(EN_US_LANGUAGE_FILE_PATH));

    for (String foreignLanguageFile : foreignLanguageFiles()) {
      builder.put(foreignLanguageFile, readEntriesFromFile(foreignLanguageFile));
    }

    entriesByFile = builder.buildOrThrow();
  }

  @Test
  @Parameters(method = "foreignLanguageFiles")
  public void messages_keysInForeignLanguageFileAreInPrimaryLanguageFile(String foreignLanguageFile)
      throws Exception {
    Set<String> keysInPrimaryFile = keysInFile(PRIMARY_LANGUAGE_FILE_PATH);
    Set<String> keysInForeignLangFile = keysInFile(foreignLanguageFile);

    // Checks that the foreign language file is a subset of the primary language file.
    assertThat(keysInPrimaryFile)
        .withFailMessage(
            errorMessage(keysInPrimaryFile, keysInForeignLangFile, foreignLanguageFile))
        .containsAll(keysInForeignLangFile);
  }

  @Test
  public void messages_MessagesEnUs_isEmpty() throws Exception {
    Map<String, String> entriesInEnUsLanguageFile = entriesInFile(EN_US_LANGUAGE_FILE_PATH);

    // messages.en-US should be empty and allow all keys to fall back to the messages file.
    assertThat(entriesInEnUsLanguageFile).isEmpty();
  }

  @Test
  public void messages_primaryFile_containsNoProhibitedWords() throws Exception {
    Map<String, String> entriesInPrimaryLanguageFile = entriesInFile(PRIMARY_LANGUAGE_FILE_PATH);

    assertThat(entriesInPrimaryLanguageFile.values())
        .allSatisfy(
            sourceString -> {
              PROHIBITED_WORDS.forEach(
                  prohibitedWord -> {
                    assertThat(sourceString.toLowerCase(Locale.US))
                        .withFailMessage(prohibitedWord + " found in primary language file.")
                        .doesNotContain(prohibitedWord.toLowerCase(Locale.US));
                  });
            });
  }

  @Test
  public void messages_primaryFile_containsNoProhibitedCharacters() throws Exception {
    Map<String, String> entriesInPrimaryLanguageFile = entriesInFile(PRIMARY_LANGUAGE_FILE_PATH);

    assertThat(entriesInPrimaryLanguageFile)
        .withFailMessage("Prohibited characters found in primary language file.")
        .allSatisfy(
            (key, value) -> {
              assertThat(key).doesNotContain(PROHIBITED_CHARACTERS);
              assertThat(value).doesNotContain(PROHIBITED_CHARACTERS);
            });
  }

  @Test
  public void messages_primaryFile_escapesApostrophes() {
    Map<String, String> entriesInPrimaryLanguageFile = entriesInFile(PRIMARY_LANGUAGE_FILE_PATH);

    Map<String, String> entriesWithUnescapedApostrophes =
        entriesInPrimaryLanguageFile.entrySet().stream()
            .filter(entry -> entry.getValue().replace("''", "").contains("'"))
            .collect(
                Collectors.toMap(
                    Map.Entry::getKey, Map.Entry::getValue, (v1, v2) -> v1, TreeMap::new));

    assertThat(entriesWithUnescapedApostrophes)
        .withFailMessage(
            "Found entries with unescaped apostrophes in %s. Escape apostrophes as '' (see"
                + " server/conf/i18n/README.md): %s",
            PRIMARY_LANGUAGE_FILE_PATH, entriesWithUnescapedApostrophes)
        .isEmpty();
  }

  @Test
  @Parameters(method = "foreignLanguageFiles")
  public void messages_foreignLanguageFiles_containNoProhibitedCharacters(
      String foreignLanguageFile) throws Exception {
    Map<String, String> entriesInforeignLanguageFile = entriesInFile(foreignLanguageFile);

    for (Map.Entry<String, String> entry : entriesInforeignLanguageFile.entrySet()) {
      String key = (String) entry.getKey();
      String value = (String) entry.getValue();

      assertThat(key).doesNotContain(PROHIBITED_CHARACTERS);
      for (String prohibitedChar : PROHIBITED_CHARACTERS) {
        if (value.contains(prohibitedChar)) {
          // German language has a different set of quotes, so we expect to see the left
          // quote, but want to make sure the low right quote is also present.
          if (foreignLanguageFile.endsWith("de")) {
            if (value.contains(LEFT_DOUBLE_QUOTATION_MARK)
                && value.contains(LOW_RIGHT_DOUBLE_QUOTATION_MARK)) {
              continue;
            }
          }
          assertThat(value)
              .withFailMessage(
                  String.format(
                      "Value for key '%s' contains prohibited character '%s'", key, prohibitedChar))
              .doesNotContain(PROHIBITED_CHARACTERS);
        }
      }
    }
  }

  private static Set<String> keysInFile(String filePath) {
    return entriesInFile(filePath).keySet();
  }

  private static ImmutableSortedMap<String, String> entriesInFile(String filePath) {
    ImmutableSortedMap<String, String> entries = entriesByFile.get(filePath);
    if (entries == null) {
      throw new IllegalArgumentException("Message file was not loaded: " + filePath);
    }
    return entries;
  }

  /**
   * Returns the String-String entries present in a given messages file. The keys are returned in
   * sorted order, even though the {@link Properties} class reads them into a HashMap with no
   * ordering guarantees (regardless of the ordering of the language files themselves).
   */
  private static ImmutableSortedMap<String, String> readEntriesFromFile(String filePath)
      throws IOException {
    try (InputStream input = new FileInputStream(filePath);
        InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {

      Properties prop = new Properties();
      prop.load(reader);

      return prop.entrySet().stream()
          // Filter out categories, which won't be used like other static strings.
          .filter(entry -> !entry.getKey().toString().startsWith("category.tag."))
          .collect(
              ImmutableSortedMap.toImmutableSortedMap(
                  String::compareTo,
                  entry -> (String) entry.getKey(),
                  entry -> (String) entry.getValue(),
                  (v1, v2) -> v1));
    }
  }

  // The file paths of all foreign language files.
  private static String[] foreignLanguageFiles() throws Exception {
    try (Stream<Path> stream = Files.list(Paths.get(PREFIX_PATH))) {
      return stream
          .filter(path -> path.getFileName().toString().matches("messages.*"))
          // Exclude primary language file.
          .filter(path -> !path.getFileName().toString().equals(PRIMARY_LANGUAGE_FILE_NAME))
          // Exclude messages.en-US, which should be empty
          .filter(path -> !path.getFileName().toString().equals(EN_US_LANGUAGE_FILE_NAME))
          .map(Path::toString)
          .toArray(String[]::new);
    }
  }

  private String errorMessage(
      Set<String> primaryLangKeys, Set<String> foreignLangKeys, String foreignLanguageFile) {

    Set<String> keysInForeignLangFileCopy = new TreeSet<>(foreignLangKeys);
    keysInForeignLangFileCopy.removeAll(primaryLangKeys);
    if (!keysInForeignLangFileCopy.isEmpty()) {
      return String.format(
          "%s found in %s file but not in primary language file. Add these keys to primary"
              + " language file to resolve this issue.",
          keysInForeignLangFileCopy, foreignLanguageFile);
    }

    return "No fail message available";
  }
}
