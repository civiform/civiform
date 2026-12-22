package services.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import helpers.UniqueAdminNameGenerator;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import models.LifecycleStage;
import models.QuestionModel;
import org.junit.Before;
import org.junit.Test;
import repository.GeoJsonDataRepository;
import repository.QuestionRepository;
import repository.ResetPostgres;
import repository.TransactionManager;
import repository.VersionRepository;
import services.CiviFormError;
import services.ErrorAnd;
import services.ImageDescriptionNotRemovableException;
import services.LocalizedStrings;
import services.Path;
import services.TranslationLocales;
import services.question.exceptions.InvalidUpdateException;
import services.question.exceptions.QuestionNotFoundException;
import services.question.exceptions.UnsupportedQuestionTypeException;
import services.question.types.EnumeratorQuestionDefinition;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionBuilder;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.QuestionType;
import services.question.types.TextQuestionDefinition;
import support.ProgramBuilder;

public final class QuestionServiceTest extends ResetPostgres {
  private static final QuestionDefinition questionDefinition =
      new TextQuestionDefinition(
          QuestionDefinitionConfig.builder()
              .setName("my name")
              .setDescription("description")
              .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
              .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
              .build());

  QuestionService questionService;
  VersionRepository versionRepository;

  @Before
  public void setUp() {
    questionService = instanceOf(QuestionService.class);
    versionRepository = instanceOf(VersionRepository.class);
  }

  @Test
  public void create_failsWhenQuestionsConflict() throws Exception {
    QuestionDefinition householdMemberName =
        testQuestionBank.nameRepeatedApplicantHouseholdMemberName().getQuestionDefinition();
    QuestionDefinition questionDefinition =
        new QuestionDefinitionBuilder(householdMemberName)
            .clearId()
            .setName(householdMemberName.getName() + "_")
            .build();

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.create(questionDefinition);

    assertThat(errorAndResult.hasResult()).isFalse();
    assertThat(errorAndResult.isError()).isTrue();
    assertThat(errorAndResult.getErrors())
        .containsOnly(
            CiviFormError.of(
                String.format(
                    "Administrative identifier '%s' generates JSON path '%s'"
                        + " which would conflict with the existing question with admin ID '%s'",
                    questionDefinition.getName(),
                    Path.create(questionDefinition.getQuestionPathSegment()),
                    householdMemberName.getName())));
  }

  @Test
  public void create_handlesSerializationFailure() throws Exception {
    TransactionManager mockTransactionManager = mock(TransactionManager.class);
    GeoJsonDataRepository geoJsonDataRepository = mock(GeoJsonDataRepository.class);
    UniqueAdminNameGenerator uniqueAdminNameGenerator = mock(UniqueAdminNameGenerator.class);
    when(mockTransactionManager.execute(any(), any()))
        .then(
            invocation -> {
              Supplier<ErrorAnd<QuestionDefinition, CiviFormError>> onSerializationFailure =
                  invocation.getArgument(1);
              return onSerializationFailure.get();
            });

    QuestionService questionServiceWithFailingTransactionManager =
        new QuestionService(
            instanceOf(QuestionRepository.class),
            () -> versionRepository,
            mockTransactionManager,
            geoJsonDataRepository,
            uniqueAdminNameGenerator);

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionServiceWithFailingTransactionManager.create(questionDefinition);

    assertThat(errorAndResult.hasResult()).isFalse();
    assertThat(errorAndResult.isError()).isTrue();
    assertThat(errorAndResult.getErrors())
        .containsOnly(
            CiviFormError.of(
                "A question with a conflicting admin name was created at the same time. Please try"
                    + " again"));
  }

  @Test
  public void create_returnsQuestionDefinitionWhenSucceeds() {
    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.create(questionDefinition);

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();
    assertThat(errorAndResult.getResult().getQuestionPathSegment())
        .isEqualTo(questionDefinition.getQuestionPathSegment());
  }

  @Test
  public void createCopy_withEnumerator_nameConflict_appendsUniqueSuffix() throws Exception {
    QuestionDefinition enumerator = createEnumerator("pet list set");
    QuestionDefinition original = createTextQuestion("license date");

    questionService.createCopy(original, enumerator);
    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.createCopy(original, enumerator);

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.getResult().getName())
        .isEqualTo("license date (pet list set) - copy");
  }

  @Test
  public void createCopy_appliesSuppliedEnumeratorId() throws Exception {
    QuestionDefinition enumerator = createEnumerator("pet list set");
    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.createCopy(questionDefinition, enumerator);

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();
    assertThat(errorAndResult.getResult().getEnumeratorId()).hasValue(enumerator.getId());
  }

  @Test
  public void createCopy_withEnumerator_namesCopyAfterListSet() throws Exception {
    QuestionDefinition enumerator = createEnumerator("pet list set");
    QuestionDefinition original = createTextQuestion("license date");

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.createCopy(original, enumerator);

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();
    assertThat(errorAndResult.getResult().getName()).isEqualTo("license date (pet list set)");
  }

  @Test
  public void createCopy_universalQuestion_copyIsNotUniversal() throws Exception {
    QuestionDefinition universalQuestion =
        new QuestionDefinitionBuilder(questionDefinition)
            .setUniversal(true)
            .setPrimaryApplicantInfoTags(ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_NAME))
            .build();
    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.createCopy(universalQuestion, createEnumerator("pet list set"));

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();

    QuestionDefinition questionCopy = errorAndResult.getResult();
    assertThat(questionCopy.isUniversal()).isFalse();
    assertThat(questionCopy.getPrimaryApplicantInfoTags()).isEmpty();
  }

  @Test
  public void createCopy_includesTranslations() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(ImmutableList.of(Locale.US, Locale.FRANCE, Locale.JAPAN));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(
                LocalizedStrings.of(
                    Locale.US, "text", Locale.FRANCE, "texte", Locale.JAPAN, "テキスト"))
            .setQuestionHelpText(
                LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide", Locale.JAPAN, "ヘルプ"))
            .build();

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult =
        questionService.createCopy(question, createEnumerator("pet list set"));
    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();

    QuestionDefinition questionCopy = errorAndResult.getResult();
    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
    assertThat(questionService.isTranslationComplete(translationLocales, questionCopy)).isTrue();
  }

  @Test
  public void
      copyOrUpdateInitialQuestionAndLinkToEnumerator_withExistingInitialQuestion_createsCopy()
          throws Exception {
    QuestionDefinition enumerator = createEnumerator("test-enumerator");
    QuestionDefinition originalInitialQuestion = createTextQuestion("text-question");

    QuestionService.EnumAndInitialQuestion result =
        questionService.copyOrUpdateInitialQuestionAndAttachToEnumerator(
            enumerator, originalInitialQuestion, /* initialQuestionWasNewlyCreated= */ false);

    // The initial question is a fresh copy — new id, list set suffix on name, enumeratorId set.
    assertThat(result.initialQuestion().getId()).isNotEqualTo(originalInitialQuestion.getId());
    assertThat(result.initialQuestion().getName()).isEqualTo("text-question (test-enumerator)");
    assertThat(result.initialQuestion().getEnumeratorId()).hasValue(enumerator.getId());
    // The enumerator now links to the persisted initial question.
    assertThat(result.enumeratorQuestion().getEnumeratorInitialQuestionId())
        .hasValue(result.initialQuestion().getId());
  }

  @Test
  public void
      copyOrUpdateInitialQuestionAndLinkToEnumerator_withNewlyCreatedInitialQuestion_updatesInPlaceAndPersistsAttach()
          throws Exception {
    QuestionDefinition enumerator = createEnumerator("test-enumerator");
    QuestionDefinition originalInitialQuestion = createTextQuestion("text-question");

    QuestionService.EnumAndInitialQuestion result =
        questionService.copyOrUpdateInitialQuestionAndAttachToEnumerator(
            enumerator, originalInitialQuestion, /* initialQuestionWasNewlyCreated= */ true);

    // The initial question is updated in place — same id, same name, enumeratorId now set.
    assertThat(result.initialQuestion().getId()).isEqualTo(originalInitialQuestion.getId());
    assertThat(result.initialQuestion().getName()).isEqualTo(originalInitialQuestion.getName());
    assertThat(result.initialQuestion().getEnumeratorId()).hasValue(enumerator.getId());
    // The enumerator now links to the persisted initial question.
    assertThat(result.enumeratorQuestion().getEnumeratorInitialQuestionId())
        .hasValue(result.initialQuestion().getId());

    // The enumerator link is persisted — reload from DB and verify.
    QuestionDefinition reloadedEnumerator =
        questionService
            .getReadOnlyQuestionServiceSync()
            .getQuestionDefinition(result.enumeratorQuestion().getId());
    assertThat(reloadedEnumerator.getEnumeratorInitialQuestionId())
        .hasValue(result.initialQuestion().getId());
  }

  private QuestionDefinition createEnumerator(String name) {
    return questionService
        .create(
            new EnumeratorQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName(name)
                    .setDescription("desc")
                    .setQuestionText(LocalizedStrings.of(Locale.US, "?"))
                    .build(),
                LocalizedStrings.withDefaultValue("member")))
        .getResult();
  }

  private QuestionDefinition createTextQuestion(String name) {
    return questionService
        .create(
            new TextQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName(name)
                    .setDescription("desc")
                    .setQuestionText(LocalizedStrings.of(Locale.US, "?"))
                    .build()))
        .getResult();
  }

  @Test
  public void getReadOnlyQuestionService() {
    questionService.create(questionDefinition);

    CompletionStage<ReadOnlyQuestionService> completionStage =
        questionService.getReadOnlyQuestionService();

    ReadOnlyQuestionService roService = completionStage.toCompletableFuture().join();

    assertThat(roService.getAllQuestions().size()).isEqualTo(1);
  }

  @Test
  public void getReadOnlyQuestionService_empty() {
    CompletionStage<ReadOnlyQuestionService> completionStage =
        questionService.getReadOnlyQuestionService();

    ReadOnlyQuestionService emptyService = completionStage.toCompletableFuture().join();

    assertThat(emptyService.getAllQuestions()).isEmpty();
  }

  @Test
  public void update_returnsQuestionDefinitionWhenSucceeds() throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    QuestionDefinition toUpdate =
        new QuestionDefinitionBuilder(nameQuestion).setDescription("updated description").build();

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult = questionService.update(toUpdate);

    assertThat(errorAndResult.isError()).isFalse();
    assertThat(errorAndResult.hasResult()).isTrue();
    assertThat(errorAndResult.getResult().getDescription()).isEqualTo("updated description");
  }

  @Test
  public void update_failsWhenQuestionNotPersisted() {
    assertThatThrownBy(() -> questionService.update(questionDefinition))
        .isInstanceOf(InvalidUpdateException.class)
        .hasMessageContaining("question definition is not persisted");
  }

  @Test
  public void update_failsWhenQuestionNotExistent() throws UnsupportedQuestionTypeException {
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition).setId(9999L).build();
    assertThatThrownBy(() -> questionService.update(question))
        .isInstanceOf(InvalidUpdateException.class)
        .hasMessageContaining("question with id 9999 does not exist");
  }

  @Test
  public void update_failsWhenQuestionImmutableMembersChange() throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();

    QuestionDefinition toUpdate =
        new QuestionDefinitionBuilder(nameQuestion)
            .setName("this is a new name")
            .setEnumeratorId(Optional.of(100L))
            .setQuestionText(LocalizedStrings.withDefaultValue("$this new name"))
            .setQuestionHelpText(LocalizedStrings.withDefaultValue("$this again"))
            .build();

    ErrorAnd<QuestionDefinition, CiviFormError> errorAndResult = questionService.update(toUpdate);

    assertThat(errorAndResult.hasResult()).isFalse();
    assertThat(errorAndResult.isError()).isTrue();
    assertThat(errorAndResult.getErrors())
        .containsOnly(
            CiviFormError.of(
                String.format(
                    "question names mismatch: %s does not match %s",
                    nameQuestion.getName(), toUpdate.getName())),
            CiviFormError.of(
                String.format(
                    "question path segment mismatch: %s does not match %s",
                    nameQuestion.getQuestionPathSegment(), toUpdate.getQuestionPathSegment())),
            CiviFormError.of(
                String.format(
                    "question enumerator ids mismatch: [no enumerator] does not match %s",
                    toUpdate.getEnumeratorId().get())));
  }

  @Test
  public void discardDraft() throws Exception {
    QuestionDefinition nameQuestion = testQuestionBank.nameApplicantName().getQuestionDefinition();
    long draftId = nameQuestion.getId() + 100000;
    QuestionDefinition toUpdate =
        new QuestionDefinitionBuilder(nameQuestion)
            .setId(draftId)
            .setQuestionText(LocalizedStrings.withDefaultValue("a different string"))
            .build();
    testQuestionBank.maybeSave(toUpdate, LifecycleStage.DRAFT);

    // Verify the draft is there.
    Optional<QuestionModel> draftQuestion =
        versionRepository.getQuestionByNameForVersion(
            nameQuestion.getName(), versionRepository.getDraftVersionOrCreate());
    assertThat(draftQuestion).isPresent();
    assertThat(draftQuestion.get().getQuestionDefinition().getQuestionText())
        .isEqualTo(toUpdate.getQuestionText());

    // Execute.
    questionService.discardDraft(draftId);

    // Verify.
    assertThat(
            versionRepository.getQuestionByNameForVersion(
                nameQuestion.getName(), versionRepository.getDraftVersionOrCreate()))
        .isNotPresent();
  }

  @Test
  public void discardDraft_updatesQuestionReferences() throws Exception {
    // Make a draft of an enumerator, and set a question to reference that draft.
    QuestionDefinition enumeratorQuestion =
        testQuestionBank
            .getSampleQuestionsForAllTypes()
            .get(QuestionType.ENUMERATOR)
            .getQuestionDefinition();
    long enumeratorActiveId = enumeratorQuestion.getId();
    long enumeratorDraftId = enumeratorActiveId + 100000;

    testQuestionBank.maybeSave(
        new QuestionDefinitionBuilder(enumeratorQuestion).setId(enumeratorDraftId).build(),
        LifecycleStage.DRAFT);

    QuestionDefinition dependentQuestion =
        new QuestionDefinitionBuilder(questionDefinition)
            .setEnumeratorId(Optional.of(enumeratorDraftId))
            .build();
    testQuestionBank.maybeSave(dependentQuestion, LifecycleStage.DRAFT);

    // Execute.
    questionService.discardDraft(enumeratorDraftId);

    // Verify.
    Optional<QuestionModel> dependentDraft =
        versionRepository.getQuestionByNameForVersion(
            dependentQuestion.getName(), versionRepository.getDraftVersionOrCreate());
    assertThat(dependentDraft).isPresent();
    assertThat(dependentDraft.get().getQuestionDefinition().getEnumeratorId().get())
        .isEqualTo(enumeratorActiveId);
  }

  @Test
  public void archiveQuestion_notReferencedSucceeds() throws Exception {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();

    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());
    questionService.archiveQuestion(addressQuestion.id);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .contains(addressQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void archiveQuestion_referencedFails() {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();
    // Create a program that references the question.
    ProgramBuilder.newDraftProgram()
        .withBlock()
        .withRequiredQuestion(addressQuestion)
        .withBlock()
        .build();

    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());
    assertThatThrownBy(() -> questionService.archiveQuestion(addressQuestion.id))
        .isInstanceOf(InvalidUpdateException.class);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void archiveQuestion_alreadyArchivedFails() throws Exception {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();
    questionService.archiveQuestion(addressQuestion.id);

    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .contains(addressQuestion.getQuestionDefinition().getName());
    assertThatThrownBy(() -> questionService.archiveQuestion(addressQuestion.id))
        .isInstanceOf(InvalidUpdateException.class);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .contains(addressQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void archiveQuestion_invalidIdFails() {
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
    assertThatThrownBy(() -> questionService.archiveQuestion(Long.MAX_VALUE))
        .isInstanceOf(InvalidUpdateException.class);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
  }

  @Test
  public void archiveQuestion_createsDraftIfNoneExists() throws Exception {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();

    assertThat(
            versionRepository.getQuestionNamesForVersion(
                versionRepository.getDraftVersionOrCreate()))
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());

    questionService.archiveQuestion(addressQuestion.id);

    assertThat(
            versionRepository.getQuestionNamesForVersion(
                versionRepository.getDraftVersionOrCreate()))
        .contains(addressQuestion.getQuestionDefinition().getName());
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .contains(addressQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void restoreQuestion_pendingDeletionSucceeds() throws Exception {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();
    questionService.archiveQuestion(addressQuestion.id);

    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .contains(addressQuestion.getQuestionDefinition().getName());
    questionService.restoreQuestion(addressQuestion.id);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames())
        .doesNotContain(addressQuestion.getQuestionDefinition().getName());
  }

  @Test
  public void restoreQuestion_notArchivedFails() {
    QuestionModel addressQuestion = testQuestionBank.addressApplicantAddress();

    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
    assertThatThrownBy(() -> questionService.restoreQuestion(addressQuestion.id))
        .isInstanceOf(InvalidUpdateException.class);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
  }

  @Test
  public void restoreQuestion_invalidIdFails() {
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
    assertThatThrownBy(() -> questionService.restoreQuestion(Long.MAX_VALUE))
        .isInstanceOf(InvalidUpdateException.class);
    assertThat(versionRepository.getDraftVersionOrCreate().getTombstonedQuestionNames()).isEmpty();
  }

  @Test
  public void isTranslationComplete_noSupportedLanguages_returnsTrue()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of());
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text"))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  @Test
  public void isTranslationComplete_allTranslationsPresent_returnsTrue()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(
            com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE, Locale.JAPAN));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(
                LocalizedStrings.of(
                    Locale.US, "text", Locale.FRANCE, "texte", Locale.JAPAN, "テキスト"))
            .setQuestionHelpText(
                LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide", Locale.JAPAN, "ヘルプ"))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  @Test
  public void isTranslationComplete_missingQuestionTextTranslation_returnsFalse()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(
            com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE, Locale.JAPAN));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(
                LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide", Locale.JAPAN, "ヘルプ"))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void isTranslationComplete_missingQuestionHelpTextTranslation_returnsFalse()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(
            com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE, Locale.JAPAN));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(
                LocalizedStrings.of(
                    Locale.US, "text", Locale.FRANCE, "texte", Locale.JAPAN, "テキスト"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void isTranslationComplete_missingOptionTranslation_returnsFalse() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionType(QuestionType.DROPDOWN)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setQuestionOptions(
                ImmutableList.of(
                    QuestionOption.create(
                        1L,
                        "admin name",
                        LocalizedStrings.of(Locale.US, "one", Locale.FRANCE, "un")),
                    QuestionOption.create(2L, "admin name", LocalizedStrings.of(Locale.US, "two"))))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void isTranslationComplete_missingSettingTranslation_returnsFalse() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder()
            .setQuestionType(QuestionType.MAP)
            .setName("map question")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setQuestionSettings(
                ImmutableSet.of(
                    QuestionSetting.create("name", MapSettingType.LOCATION_NAME_GEO_JSON_KEY),
                    QuestionSetting.create("address", MapSettingType.LOCATION_ADDRESS_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "details_url", MapSettingType.LOCATION_DETAILS_URL_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "tag1",
                        MapSettingType.LOCATION_TAG_GEO_JSON_KEY,
                        Optional.of(
                            LocalizedStrings.of(Locale.US, "Tag One", Locale.FRANCE, "Tag Un")),
                        Optional.of("value1"),
                        Optional.of(LocalizedStrings.of(Locale.US, "Tag Text"))),
                    QuestionSetting.create(
                        "testKey1",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(LocalizedStrings.of(Locale.US, "one", Locale.FRANCE, "un"))),
                    QuestionSetting.create(
                        "testKey2",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(LocalizedStrings.of(Locale.US, "two")))))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void isTranslationComplete_allOptionsTranslated_returnsTrue() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionType(QuestionType.DROPDOWN)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setQuestionOptions(
                ImmutableList.of(
                    QuestionOption.create(
                        1L,
                        "admin name",
                        LocalizedStrings.of(Locale.US, "one", Locale.FRANCE, "un")),
                    QuestionOption.create(
                        2L,
                        "admin name",
                        LocalizedStrings.of(Locale.US, "two", Locale.FRANCE, "deux"))))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  @Test
  public void isTranslationComplete_allSettingsTranslated_returnsTrue() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder()
            .setQuestionType(QuestionType.MAP)
            .setName("map question")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setQuestionSettings(
                ImmutableSet.of(
                    QuestionSetting.create("name", MapSettingType.LOCATION_NAME_GEO_JSON_KEY),
                    QuestionSetting.create("address", MapSettingType.LOCATION_ADDRESS_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "details_url", MapSettingType.LOCATION_DETAILS_URL_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "tag1",
                        MapSettingType.LOCATION_TAG_GEO_JSON_KEY,
                        Optional.of(LocalizedStrings.of(Locale.US, "Tag", Locale.FRANCE, "Balise")),
                        Optional.of("tagValue"),
                        Optional.of(
                            LocalizedStrings.of(
                                Locale.US, "Tag Alert", Locale.FRANCE, "Alerte balise"))),
                    QuestionSetting.create(
                        "filter1",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(
                            LocalizedStrings.of(
                                Locale.US, "Filter One", Locale.FRANCE, "Filtre Un"))),
                    QuestionSetting.create(
                        "filter2",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(
                            LocalizedStrings.of(
                                Locale.US, "Filter Two", Locale.FRANCE, "Filtre Deux")))))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  @Test
  public void isTranslationComplete_noTagsAllFiltersTranslated_returnsTrue() throws Exception {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder()
            .setQuestionType(QuestionType.MAP)
            .setName("map question")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setQuestionSettings(
                ImmutableSet.of(
                    QuestionSetting.create("name", MapSettingType.LOCATION_NAME_GEO_JSON_KEY),
                    QuestionSetting.create("address", MapSettingType.LOCATION_ADDRESS_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "details_url", MapSettingType.LOCATION_DETAILS_URL_GEO_JSON_KEY),
                    QuestionSetting.create(
                        "filter1",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(
                            LocalizedStrings.of(
                                Locale.US, "Filter One", Locale.FRANCE, "Filtre Un"))),
                    QuestionSetting.create(
                        "filter2",
                        MapSettingType.LOCATION_FILTER_GEO_JSON_KEY,
                        Optional.of(
                            LocalizedStrings.of(
                                Locale.US, "Filter Two", Locale.FRANCE, "Filtre Deux")))))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  // =========================================================================
  // Question Image Tests
  // =========================================================================

  @Test
  public void setImageFileKeyAndDescription_missingQuestion_throws() {
    assertThatThrownBy(
            () ->
                questionService.setImageFileKeyAndDescription(
                    Long.MAX_VALUE, Optional.of("fileKey"), Locale.US, "description"))
        .isInstanceOf(QuestionNotFoundException.class);
  }

  @Test
  public void setImageFileKeyAndDescription_keySet() throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();

    QuestionDefinition result1 =
        questionService.setImageFileKeyAndDescription(
            question.getId(), Optional.of("fileKey1.png"), Locale.US, "description1");
    assertThat(result1.getImageFileKey()).contains("fileKey1.png");

    QuestionDefinition result2 =
        questionService.setImageFileKeyAndDescription(
            question.getId(), Optional.of("fileKey2.png"), Locale.US, "description2");
    assertThat(result2.getImageFileKey()).contains("fileKey2.png");
  }

  @Test
  public void setImageFileKeyAndDescription_defaultLocale_createsNewStrings() throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();

    QuestionDefinition result =
        questionService.setImageFileKeyAndDescription(
            question.getId(),
            Optional.empty(),
            LocalizedStrings.DEFAULT_LOCALE,
            "fake description");

    assertThat(result.getLocalizedImageDescription()).isPresent();
    LocalizedStrings descriptions = result.getLocalizedImageDescription().get();
    assertThat(descriptions.get(LocalizedStrings.DEFAULT_LOCALE)).isEqualTo("fake description");
    assertThatThrownBy(() -> descriptions.get(Locale.ITALIAN))
        .isInstanceOf(services.TranslationNotFoundException.class);
  }

  @Test
  public void setImageFileKeyAndDescription_additionalLocale_addsToExisting() throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.empty(), Locale.US, "US description");

    QuestionDefinition result =
        questionService.setImageFileKeyAndDescription(
            question.getId(), Optional.empty(), Locale.FRANCE, "French description");

    assertThat(result.getLocalizedImageDescription()).isPresent();
    LocalizedStrings descriptions = result.getLocalizedImageDescription().get();
    assertThat(descriptions.get(Locale.US)).isEqualTo("US description");
    assertThat(descriptions.get(Locale.FRANCE)).isEqualTo("French description");
  }

  @Test
  public void setImageFileKeyAndDescription_existingLocale_updates() throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.empty(), Locale.US, "Old description");

    QuestionDefinition result =
        questionService.setImageFileKeyAndDescription(
            question.getId(), Optional.empty(), Locale.US, "New description");

    assertThat(result.getLocalizedImageDescription()).isPresent();
    LocalizedStrings descriptions = result.getLocalizedImageDescription().get();
    assertThat(descriptions.get(Locale.US)).isEqualTo("New description");
  }

  @Test
  public void setImageFileKeyAndDescription_defaultLocaleAndBlank_removesAllTranslations()
      throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.empty(), Locale.US, "US description");
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.empty(), Locale.FRANCE, "French description");

    QuestionDefinition result =
        questionService.setImageFileKeyAndDescription(
            question.getId(), Optional.empty(), LocalizedStrings.DEFAULT_LOCALE, "");

    assertThat(result.getLocalizedImageDescription()).isEmpty();
  }

  @Test
  public void setImageFileKeyAndDescription_blank_hasImageFile_throwsNotRemovableException()
      throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();
    // Save image with description
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.of("fileKey.png"), Locale.US, "US description");

    // Attempting to clear description while image is still present throws exception
    assertThatThrownBy(
            () ->
                questionService.setImageFileKeyAndDescription(
                    question.getId(), Optional.empty(), LocalizedStrings.DEFAULT_LOCALE, ""))
        .isInstanceOf(ImageDescriptionNotRemovableException.class)
        .hasMessageContaining("Description can't be removed because an image is present");

    assertThatThrownBy(
            () ->
                questionService.setImageFileKeyAndDescription(
                    question.getId(), Optional.empty(), LocalizedStrings.DEFAULT_LOCALE, "   "))
        .isInstanceOf(ImageDescriptionNotRemovableException.class)
        .hasMessageContaining("Description can't be removed because an image is present");
  }

  @Test
  public void deleteImageFileKey_hadFileKey_clearsFileKeyAndDescription() throws Exception {
    QuestionDefinition question = questionService.create(questionDefinition).getResult();
    // Save both file key and description in one call
    questionService.setImageFileKeyAndDescription(
        question.getId(), Optional.of("fileKey1.png"), Locale.US, "Alt text");

    QuestionDefinition result = questionService.deleteImageFromQuestion(question.getId());

    assertThat(result.getImageFileKey()).isEmpty();
    assertThat(result.getLocalizedImageDescription()).isEmpty();
  }

  @Test
  public void isTranslationComplete_questionWithImage_allImageDescriptionsTranslated_returnsTrue()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setImageFileKey(Optional.of("test-image-key"))
            .setLocalizedImageDescription(
                Optional.of(LocalizedStrings.of(Locale.US, "alt-en", Locale.FRANCE, "alt-fr")))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }

  @Test
  public void
      isTranslationComplete_questionWithImage_missingImageDescriptionTranslation_returnsFalse()
          throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setImageFileKey(Optional.of("test-image-key"))
            .setLocalizedImageDescription(Optional.of(LocalizedStrings.of(Locale.US, "alt-en")))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void
      isTranslationComplete_questionWithImage_blankImageDescriptionTranslation_returnsFalse()
          throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setImageFileKey(Optional.of("test-image-key"))
            .setLocalizedImageDescription(
                Optional.of(LocalizedStrings.of(Locale.US, "alt-en", Locale.FRANCE, "   ")))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isFalse();
  }

  @Test
  public void isTranslationComplete_questionWithoutImage_missingImageDescription_returnsTrue()
      throws UnsupportedQuestionTypeException {
    TranslationLocales translationLocales = mock(TranslationLocales.class);
    when(translationLocales.translatableLocales())
        .thenReturn(com.google.common.collect.ImmutableList.of(Locale.US, Locale.FRANCE));
    QuestionDefinition question =
        new QuestionDefinitionBuilder(questionDefinition)
            .setQuestionText(LocalizedStrings.of(Locale.US, "text", Locale.FRANCE, "texte"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help", Locale.FRANCE, "aide"))
            .setImageFileKey(Optional.empty())
            .setLocalizedImageDescription(Optional.of(LocalizedStrings.of(Locale.US, "alt-en")))
            .build();

    assertThat(questionService.isTranslationComplete(translationLocales, question)).isTrue();
  }
}
