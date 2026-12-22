package forms.translation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.UUID;
import org.junit.Test;
import services.LocalizedStrings;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.TextQuestionDefinition;
import support.TestQuestionBank;

public final class QuestionTranslationFormTest {

  private static final class QuestionTranslationFormImpl extends QuestionTranslationForm {}

  private final TestQuestionBank questionBank = new TestQuestionBank(false);

  @Test
  public void builder_updatesExistingTextTranslations() throws Exception {
    QuestionDefinition question = questionBank.nameApplicantName().getQuestionDefinition();

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("new text");
    form.setQuestionHelpText("new help text");

    QuestionDefinition updated =
        form.builderWithUpdates(question, LocalizedStrings.DEFAULT_LOCALE).build();

    assertThat(updated.getQuestionText().getDefault()).isEqualTo("new text");
    assertThat(updated.getQuestionHelpText().getDefault()).isEqualTo("new help text");
  }

  @Test
  public void builder_addsTranslationsForNewLocale() throws Exception {
    QuestionDefinition question = questionBank.nameApplicantName().getQuestionDefinition();

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("new locale");
    form.setQuestionHelpText("new help locale");

    QuestionDefinition updated = form.builderWithUpdates(question, Locale.CANADA).build();

    assertThat(updated.getQuestionText().get(Locale.CANADA)).isEqualTo("new locale");
    assertThat(updated.getQuestionHelpText().get(Locale.CANADA)).isEqualTo("new help locale");
  }

  @Test
  public void builder_noHelpText_onlyUpdatesQuestionText() throws Exception {
    QuestionDefinition question =
        new TextQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("test")
                .setDescription("test")
                .setQuestionText(LocalizedStrings.withDefaultValue("question?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .build());

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("new locale");
    form.setQuestionHelpText("");

    QuestionDefinition updated = form.builderWithUpdates(question, Locale.CANADA).build();

    assertThat(updated.getQuestionText().get(Locale.CANADA)).isEqualTo("new locale");
    assertThat(updated.getQuestionHelpText()).isEqualTo(LocalizedStrings.empty());
  }

  @Test
  public void builder_includesConcurrencyTokenWhenSet() throws Exception {
    UUID initialToken = UUID.randomUUID();
    QuestionDefinition question = questionBank.nameApplicantName().getQuestionDefinition();

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setConcurrencyToken(initialToken);

    QuestionDefinition updated =
        form.builderWithUpdates(question, LocalizedStrings.DEFAULT_LOCALE).build();

    assertThat(updated.getConcurrencyToken()).hasValue(initialToken);
  }

  @Test
  public void builder_generatesConcurrencyTokenWhenUnset() throws Exception {
    QuestionDefinition question = questionBank.nameApplicantName().getQuestionDefinition();

    QuestionTranslationForm form = new QuestionTranslationFormImpl();

    QuestionDefinition updated =
        form.builderWithUpdates(question, LocalizedStrings.DEFAULT_LOCALE).build();

    assertThat(updated.getConcurrencyToken()).isNotEmpty();
  }

  @Test
  public void builder_withImageDescription_updatesImageDescription() throws Exception {
    QuestionDefinition question =
        new TextQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("test")
                .setDescription("test")
                .setQuestionText(LocalizedStrings.withDefaultValue("question?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .setImageFileKey("test-key")
                .setLocalizedImageDescription(LocalizedStrings.withDefaultValue("default alt text"))
                .build());

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("question?");
    form.setImageDescription("spanish alt text");

    QuestionDefinition updated =
        form.builderWithUpdates(question, Locale.forLanguageTag("es-US")).build();

    assertThat(updated.getLocalizedImageDescription().get().get(Locale.forLanguageTag("es-US")))
        .isEqualTo("spanish alt text");
    assertThat(updated.getLocalizedImageDescription().get().getDefault())
        .isEqualTo("default alt text");
  }

  @Test
  public void builder_withBlankImageDescription_clearsTranslationForLocale() throws Exception {
    QuestionDefinition question =
        new TextQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("test")
                .setDescription("test")
                .setQuestionText(LocalizedStrings.withDefaultValue("question?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .setImageFileKey("test-key")
                .setLocalizedImageDescription(
                    LocalizedStrings.of(
                        LocalizedStrings.DEFAULT_LOCALE,
                        "default alt text",
                        Locale.forLanguageTag("es-US"),
                        "existing spanish alt text"))
                .build());

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("question?");
    form.setImageDescription("  ");

    QuestionDefinition updated =
        form.builderWithUpdates(question, Locale.forLanguageTag("es-US")).build();

    assertThat(
            updated
                .getLocalizedImageDescription()
                .get()
                .hasTranslationFor(Locale.forLanguageTag("es-US")))
        .isFalse();
    assertThat(updated.getLocalizedImageDescription().get().getDefault())
        .isEqualTo("default alt text");
  }

  @Test
  public void builder_withoutImageDescription_preservesExistingTranslationForLocale()
      throws Exception {
    QuestionDefinition question =
        new TextQuestionDefinition(
            QuestionDefinitionConfig.builder()
                .setName("test")
                .setDescription("test")
                .setQuestionText(LocalizedStrings.withDefaultValue("question?"))
                .setQuestionHelpText(LocalizedStrings.empty())
                .setImageFileKey("test-key")
                .setLocalizedImageDescription(
                    LocalizedStrings.of(
                        LocalizedStrings.DEFAULT_LOCALE,
                        "default alt text",
                        Locale.forLanguageTag("es-US"),
                        "existing spanish alt text"))
                .build());

    QuestionTranslationForm form = new QuestionTranslationFormImpl();
    form.setQuestionText("question?");

    QuestionDefinition updated =
        form.builderWithUpdates(question, Locale.forLanguageTag("es-US")).build();

    assertThat(updated.getLocalizedImageDescription().get().get(Locale.forLanguageTag("es-US")))
        .isEqualTo("existing spanish alt text");
    assertThat(updated.getLocalizedImageDescription().get().getDefault())
        .isEqualTo("default alt text");
  }
}
