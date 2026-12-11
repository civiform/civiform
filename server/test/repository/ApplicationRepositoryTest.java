package repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationModel;
import models.EligibilityDetermination;
import models.LifecycleStage;
import models.ProgramModel;
import org.junit.Before;
import org.junit.Test;
import services.DateConverter;
import services.LocalizedStrings;
import services.Path;
import services.applicant.ApplicantData;
import services.applicant.ApplicationScores;
import services.applicant.exception.DuplicateApplicationException;
import services.question.QuestionAnswerer;
import services.question.QuestionOption;
import services.question.types.MultiOptionQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition.MultiOptionQuestionType;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionConfig;
import support.CfTestHelpers;
import support.ProgramBuilder;
import support.SqlStatementCounter.SqlCounts;

public final class ApplicationRepositoryTest extends ResetPostgres {
  private ApplicationRepository repo;
  private DateConverter dateConverter;

  @Before
  public void setUp() {
    repo = instanceOf(ApplicationRepository.class);
    dateConverter = instanceOf(DateConverter.class);
  }

  @Test
  public void submitApplication_updatesOtherApplicationVersions() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createDraftProgram("Program");

    ApplicationModel appOne =
        repo.submitApplication(
                applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
            .toCompletableFuture()
            .join();
    Instant initialSubmitTime = appOne.getSubmitTime();

    ApplicationModel appTwoDraft =
        repo.createOrUpdateDraft(applicant, program).toCompletableFuture().join();

    assertThat(
            repo.getApplication(appTwoDraft.id)
                .toCompletableFuture()
                .join()
                .get()
                .getLifecycleStage())
        .isEqualTo(LifecycleStage.DRAFT);

    // Submit another application for the same program and applicant, but update the applicantData
    // object so it is not detected as a duplicate.
    applicant.getApplicantData().putString(Path.create("text"), "text");
    repo.submitApplication(
            applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
        .toCompletableFuture()
        .join();

    assertThat(
            repo.getApplication(appOne.id).toCompletableFuture().join().get().getLifecycleStage())
        .isEqualTo(LifecycleStage.OBSOLETE);
    assertThat(appOne.getSubmitTime()).isEqualTo(initialSubmitTime);

    ApplicationModel appTwoSubmitted =
        repo.getApplication(appTwoDraft.id).toCompletableFuture().join().get();
    assertThat(appTwoSubmitted.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
    assertThat(appTwoSubmitted.getApplicant().getApplicantName().get()).isEqualTo("Alice");
    assertThat(
            repo.getApplication(appOne.id)
                .toCompletableFuture()
                .join()
                .get()
                .getSubmitTime()
                .truncatedTo(ChronoUnit.SECONDS))
        .isEqualTo(initialSubmitTime.truncatedTo(ChronoUnit.SECONDS));
  }

  @Test
  public void submitApplication_doesNotUpdateOtherProgramApplications() {
    ApplicantModel applicant1 = saveApplicant("Alice");
    ApplicantModel applicant2 = saveApplicant("Bob");

    ProgramModel program1 = createDraftProgram("Program");
    ProgramModel program2 = createDraftProgram("OtherProgram");

    repo.createOrUpdateDraft(applicant1, program1).toCompletableFuture().join();

    ApplicationModel app2 =
        repo.submitApplication(
                applicant2, program2, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
            .toCompletableFuture()
            .join();
    Instant appTwoInitialSubmitTime = app2.getSubmitTime();

    repo.submitApplication(
            applicant1, program1, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
        .toCompletableFuture()
        .join();

    assertThat(app2.getSubmitTime()).isEqualTo(appTwoInitialSubmitTime);
    assertThat(app2.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
  }

  @Test
  public void createOrUpdateDraftApplication_updatesExistingDraft() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createActiveProgram("Program");
    ApplicationModel appDraft1 =
        repo.createOrUpdateDraft(applicant, program).toCompletableFuture().join();

    // If the applicant already has an application to a different version of
    // the same program, that version should be used.
    ProgramModel programV2 = createDraftProgram("Program");

    assertThat(program.id).isNotEqualTo(programV2.id);

    ApplicationModel appDraft2 =
        repo.createOrUpdateDraft(applicant, programV2).toCompletableFuture().join();

    assertThat(appDraft1.id).isEqualTo(appDraft2.id);
    // Since this is a draft application, it shouldn't have a submit time set.
    assertThat(appDraft2.getSubmitTime()).isNull();
    // Applicant data is not saved in the application until it is submitted.
    assertThat(appDraft1.getApplicantData().asJsonString()).isEqualTo("{}");
    assertThat(appDraft2.getApplicantData().asJsonString()).isEqualTo("{}");
  }

  @Test
  public void submitApplication_twoDraftsThrowsException() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createDraftProgram("Program");
    ApplicationModel appDraft1 = ApplicationModel.create(applicant, program, LifecycleStage.DRAFT);
    appDraft1.save();
    ApplicationModel appDraft2 = ApplicationModel.create(applicant, program, LifecycleStage.DRAFT);
    appDraft2.save();

    assertThatThrownBy(
            () ->
                repo.submitApplication(
                        applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
                    .toCompletableFuture()
                    .join())
        .isInstanceOf(RuntimeException.class)
        .cause()
        .hasMessageContaining("Found more than one DRAFT application");

    assertThat(
            repo.getApplication(appDraft1.id)
                .toCompletableFuture()
                .join()
                .get()
                .getLifecycleStage())
        .isEqualTo(LifecycleStage.DRAFT);
    assertThat(
            repo.getApplication(appDraft2.id)
                .toCompletableFuture()
                .join()
                .get()
                .getLifecycleStage())
        .isEqualTo(LifecycleStage.DRAFT);
  }

  @Test
  public void submitApplication_updatesAccountLastActivityTime() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createActiveProgram("Program");

    Instant activitytimeBeforeUpdate = applicant.getAccount().getLastActivityTime();
    ApplicationModel app =
        repo.submitApplication(
                applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
            .toCompletableFuture()
            .join();
    app.refresh();

    // Check if the account activity time has changed
    Instant activitytimeAfterUpdate = applicant.getAccount().getLastActivityTime();
    assertThat(activitytimeAfterUpdate).isNotEqualTo(activitytimeBeforeUpdate);
  }

  @Test
  public void submitApplication_noDrafts() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createDraftProgram("Program");
    ApplicationModel app =
        repo.submitApplication(
                applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
            .toCompletableFuture()
            .join();
    assertThat(repo.getApplication(app.id).toCompletableFuture().join().get().getLifecycleStage())
        .isEqualTo(LifecycleStage.ACTIVE);
  }

  @Test
  public void submitApplication_duplicateSubmissionsThrowsException() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createDraftProgram("Program");

    repo.submitApplication(
            applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
        .toCompletableFuture()
        .join();
    assertThatThrownBy(
            () ->
                repo.submitApplication(
                        applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
                    .toCompletableFuture()
                    .join())
        .cause()
        .isInstanceOf(DuplicateApplicationException.class);
  }

  @Test
  public void submitApplication_eligibilityDeterminationDefaultNotComputed() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel program = createDraftProgram("Program");
    ApplicationModel application =
        repo.submitApplication(
                applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
            .toCompletableFuture()
            .join();
    assertThat(application.getEligibilityDetermination())
        .isEqualTo(EligibilityDetermination.NOT_COMPUTED);
  }

  private ApplicationModel createSubmittedAppAtInstant(
      ProgramModel program, Instant submitTime, String applicantName) {
    // Use a distinct applicant for each application since it's not possible to create multiple
    // submitted applications for the same program for a given applicant.
    ApplicantModel applicant = saveApplicant(applicantName);
    ApplicationModel app =
        repo.createOrUpdateDraft(applicant, program).toCompletableFuture().join();
    CfTestHelpers.withMockedInstantNow(
        submitTime.toString(),
        () -> {
          app.setLifecycleStage(LifecycleStage.ACTIVE);
          app.setSubmitTimeToNow();
          app.save();
        });
    app.refresh();
    return app;
  }

  @Test
  public void getApplications() {
    ProgramModel programOne = createDraftProgram("first");
    ProgramModel programTwo = createDraftProgram("second");

    Instant yesterday = dateConverter.parseIso8601DateToStartOfLocalDateInstant("2022-01-02");
    Instant today = dateConverter.parseIso8601DateToStartOfLocalDateInstant("2022-01-03");
    Instant tomorrow = dateConverter.parseIso8601DateToStartOfLocalDateInstant("2022-01-04");

    // Create applications at each instant in each program.
    ApplicationModel programOneYesterday = createSubmittedAppAtInstant(programOne, yesterday, "a");
    ApplicationModel programOneToday = createSubmittedAppAtInstant(programOne, today, "b");
    ApplicationModel programOneTomorrow = createSubmittedAppAtInstant(programOne, tomorrow, "c");
    ApplicationModel programTwoYesterday = createSubmittedAppAtInstant(programTwo, yesterday, "d");
    ApplicationModel programTwoToday = createSubmittedAppAtInstant(programTwo, today, "e");
    ApplicationModel programTwoTomorrow = createSubmittedAppAtInstant(programTwo, tomorrow, "f");

    // No filters. Includes all.
    assertThat(repo.getApplications(TimeFilter.EMPTY).stream().map(a -> a.id))
        .containsExactly(
            programOneYesterday.id,
            programOneToday.id,
            programOneTomorrow.id,
            programTwoYesterday.id,
            programTwoToday.id,
            programTwoTomorrow.id);

    // Only from.
    TimeFilter fromFilter = TimeFilter.builder().setFromTime(Optional.of(today)).build();
    assertThat(repo.getApplications(fromFilter).stream().map(a -> a.id))
        .containsExactly(
            programOneToday.id, programOneTomorrow.id, programTwoToday.id, programTwoTomorrow.id);

    // Only to.
    TimeFilter toFilter = TimeFilter.builder().setUntilTime(Optional.of(today)).build();
    assertThat(repo.getApplications(toFilter).stream().map(a -> a.id))
        .containsExactly(programOneYesterday.id, programTwoYesterday.id);

    // Both.
    TimeFilter bothFilter =
        TimeFilter.builder()
            .setFromTime(Optional.of(today))
            .setUntilTime(Optional.of(tomorrow))
            .build();
    assertThat(repo.getApplications(bothFilter).stream().map(a -> a.id))
        .containsExactly(programOneToday.id, programTwoToday.id);

    // Overly restrictive, no apps.
    TimeFilter restrictiveFilter =
        TimeFilter.builder().setFromTime(Optional.of(Instant.now())).build();
    assertThat(repo.getApplications(restrictiveFilter)).isEmpty();
  }

  @Test
  public void getApplicationsForApplicant() throws Exception {
    ApplicantModel applicant = saveApplicant("Applicant");

    ProgramModel program = createDraftProgram("Program");
    ApplicationModel appDraft1 = ApplicationModel.create(applicant, program, LifecycleStage.DRAFT);
    appDraft1.save();
    ApplicationModel appDraft2 = ApplicationModel.create(applicant, program, LifecycleStage.DRAFT);
    appDraft2.save();
    ApplicationModel appActive1 =
        ApplicationModel.create(applicant, program, LifecycleStage.ACTIVE);
    appActive1.save();
    ApplicationModel appActive2 =
        ApplicationModel.create(applicant, program, LifecycleStage.ACTIVE);
    appActive2.save();
    ApplicationModel appObsolete1 =
        ApplicationModel.create(applicant, program, LifecycleStage.OBSOLETE);
    appObsolete1.save();
    ApplicationModel appObsolete2 =
        ApplicationModel.create(applicant, program, LifecycleStage.OBSOLETE);
    appObsolete2.save();

    ImmutableSet<ApplicationModel> result =
        repo.getApplicationsForApplicant(
                applicant.id,
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result.stream().map(a -> a.id))
        .containsExactlyInAnyOrder(
            appDraft1.id,
            appDraft2.id,
            appActive1.id,
            appActive2.id,
            appObsolete1.id,
            appObsolete2.id);

    result =
        repo.getApplicationsForApplicant(applicant.id, ImmutableSet.of(LifecycleStage.DRAFT))
            .toCompletableFuture()
            .get();
    assertThat(result.stream().map(a -> a.id))
        .containsExactlyInAnyOrder(appDraft1.id, appDraft2.id);

    result =
        repo.getApplicationsForApplicant(applicant.id, ImmutableSet.of())
            .toCompletableFuture()
            .get();
    assertThat(result).isEmpty();
  }

  @Test
  public void getApplicationsForApplicant_filtersById() throws Exception {
    ApplicantModel primaryApplicant = saveApplicant("Applicant");
    ApplicantModel otherApplicant = saveApplicant("Other");

    ProgramModel program = createDraftProgram("Program");
    ApplicationModel primaryApplicantDraftApp =
        ApplicationModel.create(primaryApplicant, program, LifecycleStage.DRAFT);
    primaryApplicantDraftApp.save();
    ApplicationModel otherApplicantActiveApp =
        ApplicationModel.create(otherApplicant, program, LifecycleStage.ACTIVE);
    otherApplicantActiveApp.save();

    ImmutableSet<ApplicationModel> result =
        repo.getApplicationsForApplicant(
                otherApplicant.id,
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result.stream().map(a -> a.id))
        .containsExactlyInAnyOrder(otherApplicantActiveApp.id);

    result =
        repo.getApplicationsForApplicant(
                primaryApplicant.id,
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result.stream().map(a -> a.id))
        .containsExactlyInAnyOrder(primaryApplicantDraftApp.id);

    // Unknown applicant.
    result =
        repo.getApplicationsForApplicant(
                Integer.MAX_VALUE,
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result).isEmpty();
  }

  @Test
  public void getLatestProgramId_whenNoMatchingApplicantId() throws Exception {
    ProgramModel program = createDraftProgram("Program");
    program.getSlug();
    program.save();

    Long nonExistentApplicantId = 999L;
    Optional<Long> result =
        repo.getLatestProgramId(
                nonExistentApplicantId,
                program.getSlug(),
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result).isEmpty();
  }

  @Test
  public void getLatestProgramId_whenNoMatchingProgramSlug() throws Exception {
    ApplicantModel applicant = saveApplicant("TestApplicant");

    String nonExistentProgramSlug = "non-existent-slug";
    Optional<Long> result =
        repo.getLatestProgramId(
                applicant.id,
                nonExistentProgramSlug,
                ImmutableSet.of(
                    LifecycleStage.DRAFT, LifecycleStage.ACTIVE, LifecycleStage.OBSOLETE))
            .toCompletableFuture()
            .get();
    assertThat(result).isEmpty();
  }

  @Test
  public void getLatestProgramId() {
    ProgramModel programX = createActiveProgram("Program X");
    programX.getSlug();
    programX.save();
    ProgramModel programY = createActiveProgram("Program Y");
    programY.getSlug();
    programY.save();

    ApplicantModel applicant = saveApplicant("Applicant");
    ApplicationModel activeApplicationX =
        ApplicationModel.create(applicant, programX, LifecycleStage.ACTIVE);
    activeApplicationX.save();
    ApplicationModel draftApplicationX =
        ApplicationModel.create(applicant, programX, LifecycleStage.DRAFT);
    draftApplicationX.save();
    ApplicationModel draftApplicationY =
        ApplicationModel.create(applicant, programY, LifecycleStage.DRAFT);
    draftApplicationY.save();

    Optional<Long> result =
        repo.getLatestProgramId(
                applicant.id,
                programX.getSlug(),
                ImmutableSet.of(LifecycleStage.ACTIVE, LifecycleStage.DRAFT))
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(programX.id);

    result =
        repo.getLatestProgramId(
                applicant.id, programY.getSlug(), ImmutableSet.of(LifecycleStage.DRAFT))
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(programY.id);
  }

  @Test
  public void getLatestProgramId_whenProgramVersionChanges() {
    // Create the first version of a program
    ProgramModel programV1 = createActiveProgram("Program");
    programV1.getSlug();
    programV1.save();

    // Create an active application for the first version program
    ApplicantModel applicant = saveApplicant("Applicant");
    ApplicationModel activeApplication =
        ApplicationModel.create(applicant, programV1, LifecycleStage.ACTIVE);
    activeApplication.save();

    // Latest program id is from application for program v1
    Optional<Long> result =
        repo.getLatestProgramId(
                applicant.id,
                programV1.getSlug(),
                ImmutableSet.of(LifecycleStage.ACTIVE, LifecycleStage.DRAFT))
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(programV1.id);

    // Create a new version of the program
    ProgramModel programV2 = createActiveProgram("Program");
    programV2.getSlug();
    programV2.save();
    assertThat(programV1.id).isNotEqualTo(programV2.id);
    assertThat(programV1.getSlug()).isEqualTo(programV2.getSlug());

    // Latest program id is from application for program v1
    result =
        repo.getLatestProgramId(
                applicant.id,
                programV1.getSlug(),
                ImmutableSet.of(LifecycleStage.ACTIVE, LifecycleStage.DRAFT))
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(programV1.id);

    // Create a draft application for the new program version
    ApplicationModel draftApplication =
        ApplicationModel.create(applicant, programV2, LifecycleStage.ACTIVE);
    draftApplication.save();

    // Latest program id is from application for program v2
    result =
        repo.getLatestProgramId(
                applicant.id,
                programV1.getSlug(),
                ImmutableSet.of(LifecycleStage.ACTIVE, LifecycleStage.DRAFT))
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(programV2.id);
  }

  @Test
  public void updateDraftApplicationProgram_updatesExistingDraft() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel programV1 = createActiveProgram("Program");

    // Check the application points to program v1
    ApplicationModel application =
        repo.createOrUpdateDraft(applicant, programV1).toCompletableFuture().join();
    assertThat(application.getProgram().id).isEqualTo(programV1.id);

    // Update the application program v2
    ProgramModel programV2 = createActiveProgram("Program");
    repo.updateDraftApplicationProgram(applicant.id, programV2.id);

    // Reload the application and check that it points to program v2
    application = repo.getApplication(application.id).toCompletableFuture().join().get();
    assertThat(application.getProgram().id).isEqualTo(programV2.id);
  }

  @Test
  public void updateDraftApplicationProgram_updatesAccountLastActivityTime() {
    ApplicantModel applicant = saveApplicant("Alice");
    Instant activitytimeBeforeUpdate = applicant.getAccount().getLastActivityTime();
    ProgramModel programV1 = createActiveProgram("Program");

    // Check the application points to program v1
    ApplicationModel application =
        repo.createOrUpdateDraft(applicant, programV1).toCompletableFuture().join();
    assertThat(application.getProgram().id).isEqualTo(programV1.id);

    // Update the application program v2
    ProgramModel programV2 = createActiveProgram("Program");
    repo.updateDraftApplicationProgram(applicant.id, programV2.id);

    // Check if the account activity time has changed
    Instant activitytimeAfterUpdate = applicant.getAccount().getLastActivityTime();
    assertThat(activitytimeAfterUpdate).isNotEqualTo(activitytimeBeforeUpdate);
  }

  @Test
  public void updateDraftApplicationProgram_throwIfProgramNotFound() {
    ApplicantModel applicant = saveApplicant("Alice");
    ProgramModel programV1 = createActiveProgram("Program");

    // Check the application points to program v1
    ApplicationModel application =
        repo.createOrUpdateDraft(applicant, programV1).toCompletableFuture().join();
    assertThat(application.getProgram().id).isEqualTo(programV1.id);

    // Update the application program v2
    long fakeProgramV2Id = -1;
    assertThatThrownBy(() -> repo.updateDraftApplicationProgram(applicant.id, fakeProgramV2Id))
        .isInstanceOf(RuntimeException.class)
        .hasMessageContaining("Program not found");
  }

  private QuestionDefinition saveScoredDropdown(String name, double score) {
    return testQuestionBank
        .maybeSave(
            new MultiOptionQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName(name)
                    .setDescription(name)
                    .setQuestionText(LocalizedStrings.of(Locale.US, name + "?"))
                    .setQuestionHelpText(LocalizedStrings.empty())
                    .build(),
                ImmutableList.of(
                    QuestionOption.create(
                        /* id= */ 1L,
                        /* displayOrder= */ 0L,
                        /* adminName= */ "scored_option",
                        /* optionText= */ LocalizedStrings.of(Locale.US, "scored option"),
                        /* displayInAnswerOptions= */ Optional.of(true),
                        /* score= */ Optional.of(score))),
                MultiOptionQuestionType.DROPDOWN),
            LifecycleStage.ACTIVE)
        .getQuestionDefinition();
  }

  private Path answerScoredDropdown(ApplicantModel applicant, QuestionDefinition dropdown) {
    Path path = Path.create("applicant").join(dropdown.getQuestionPathSegment());
    QuestionAnswerer.answerSingleSelectQuestion(applicant.getApplicantData(), path, 1L);
    applicant.save();
    return path;
  }

  /** Scores as the service would compute them for a single scored dropdown answer. */
  private static ApplicationScores scoresFor(Path questionPath, double score) {
    return ApplicationScores.builder().total(score).singleSelectScore(questionPath, score).build();
  }

  @Test
  public void submitApplication_withScores_writesMetadataToApplicationOnly() {
    ApplicantModel applicant = saveApplicant("Alice");
    QuestionDefinition dropdown = saveScoredDropdown("applied dropdown", 10.5);
    ProgramModel program =
        ProgramBuilder.newActiveProgram("scoring-applied")
            .withBlock()
            .withRequiredQuestionDefinition(dropdown)
            .build();
    Path questionPath = answerScoredDropdown(applicant, dropdown);
    applicant.getApplicantData().setPreferredLocale(Locale.FRENCH);
    applicant.save();
    String applicantJsonBefore = applicant.getApplicantData().asJsonString();

    ApplicationModel application =
        repo.submitApplication(
                applicant.id,
                program.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                Optional.of(scoresFor(questionPath, 10.5)))
            .toCompletableFuture()
            .join()
            .get();

    // The application's copy carries the score metadata and keeps the source's preferred locale.
    assertThat(application.getApplicantData().readDouble(ApplicationScores.TOTAL_SCORE_PATH))
        .hasValue(10.5);
    assertThat(application.getApplicantData().readDouble(ApplicantData.scorePath(questionPath)))
        .hasValue(10.5);
    assertThat(application.getApplicantData().preferredLocale()).isEqualTo(Locale.FRENCH);

    // The applicant's own shared row never carries score metadata.
    ApplicantModel refreshedApplicant =
        instanceOf(AccountRepository.class)
            .lookupApplicant(applicant.id)
            .toCompletableFuture()
            .join()
            .get();
    assertThat(refreshedApplicant.getApplicantData().asJsonString())
        .doesNotContain("\"score\":")
        .doesNotContain("\"total_score\":");
    assertThat(refreshedApplicant.getApplicantData().asJsonString()).isEqualTo(applicantJsonBefore);
  }

  @Test
  public void submitApplication_duplicateOfScoredApplication_stillDetected() {
    ApplicantModel applicant = saveApplicant("Alice");
    QuestionDefinition dropdown = saveScoredDropdown("duplicate dropdown", 10);
    ProgramModel program =
        ProgramBuilder.newActiveProgram("scored-duplicate")
            .withBlock()
            .withRequiredQuestionDefinition(dropdown)
            .build();
    Path questionPath = answerScoredDropdown(applicant, dropdown);

    repo.submitApplication(
            applicant.id,
            program.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            Optional.of(scoresFor(questionPath, 10)))
        .toCompletableFuture()
        .join();

    // The previous application carries score metadata and the live applicant does not; identical
    // answers must still be detected as a duplicate.
    assertThatThrownBy(
            () ->
                repo.submitApplication(
                        applicant, program, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
                    .toCompletableFuture()
                    .join())
        .hasCauseInstanceOf(DuplicateApplicationException.class);
  }

  @Test
  public void getActiveApplicationProgramIdsByApplicant_emptyInput_returnsEmptyWithoutQuery() {
    sqlStatementsSinceLastCount();

    ImmutableListMultimap<Long, Long> result =
        repo.getActiveApplicationProgramIdsByApplicant(ImmutableList.of());

    assertThat(result.isEmpty()).isTrue();
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(0));
  }

  @Test
  public void getActiveApplicationProgramIdsByApplicant_batchesActiveAppsInSingleQuery() {
    ApplicantModel applicantOne = saveApplicant("Alice");
    ApplicantModel applicantTwo = saveApplicant("Bob");
    ApplicantModel applicantThree = saveApplicant("Carol");
    ProgramModel programOne = createActiveProgram("Program One");
    ProgramModel programTwo = createActiveProgram("Program Two");
    ProgramModel programThree = createActiveProgram("Program Three");

    ApplicationModel.create(applicantOne, programOne, LifecycleStage.ACTIVE);
    ApplicationModel.create(applicantOne, programTwo, LifecycleStage.DRAFT);
    ApplicationModel.create(applicantOne, programThree, LifecycleStage.OBSOLETE);
    ApplicationModel.create(applicantOne, programThree, LifecycleStage.ACTIVE);
    ApplicationModel.create(applicantTwo, programTwo, LifecycleStage.ACTIVE);
    ApplicationModel.create(applicantThree, programOne, LifecycleStage.DRAFT);

    sqlStatementsSinceLastCount();
    ImmutableListMultimap<Long, Long> result =
        repo.getActiveApplicationProgramIdsByApplicant(
            ImmutableList.of(applicantOne.id, applicantTwo.id, applicantThree.id));

    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(1));
    assertThat(result.get(applicantOne.id)).containsExactly(programOne.id, programThree.id);
    assertThat(result.get(applicantTwo.id)).containsExactly(programTwo.id);
    assertThat(result.get(applicantThree.id)).isEmpty();
  }

  private ApplicantModel saveApplicant(String name) {
    AccountModel account = new AccountModel();
    // TODO (#5503): This can be removed when we are no longer checking name
    // against the account email in ApplicantData#getApplicantName
    account.setEmailAddress(String.format("%s@email.com", name.toLowerCase(Locale.ROOT)));
    account.save();

    ApplicantModel applicant = new ApplicantModel();
    applicant.setUserName(name);
    applicant.setAccount(account);
    applicant.save();
    return applicant;
  }

  private ProgramModel createDraftProgram(String name) {
    return ProgramBuilder.newDraftProgram(name).build();
  }

  private ProgramModel createActiveProgram(String name) {
    return ProgramBuilder.newActiveProgram(name).build();
  }

  @Test
  public void hasApplicationForProgramAsync_draftApplication_returnsTrue() {
    ProgramModel program = resourceCreator.insertActiveProgram("has-application-program");
    ApplicantModel applicant = insertApplicantWithAccount();
    resourceCreator.insertApplication(applicant, program, LifecycleStage.DRAFT);

    assertThat(
            repo.hasApplicationForProgramAsync(applicant.id, "has-application-program")
                .toCompletableFuture()
                .join())
        .isTrue();
  }

  @Test
  public void hasApplicationForProgramAsync_submittedApplication_returnsTrue() {
    ProgramModel program = resourceCreator.insertActiveProgram("has-application-program");
    ApplicantModel applicant = insertApplicantWithAccount();
    resourceCreator.insertApplication(applicant, program, LifecycleStage.ACTIVE);

    assertThat(
            repo.hasApplicationForProgramAsync(applicant.id, "has-application-program")
                .toCompletableFuture()
                .join())
        .isTrue();
  }

  @Test
  public void hasApplicationForProgramAsync_obsoleteApplication_returnsFalse() {
    ProgramModel program = resourceCreator.insertActiveProgram("has-application-program");
    ApplicantModel applicant = insertApplicantWithAccount();
    resourceCreator.insertApplication(applicant, program, LifecycleStage.OBSOLETE);

    assertThat(
            repo.hasApplicationForProgramAsync(applicant.id, "has-application-program")
                .toCompletableFuture()
                .join())
        .isFalse();
  }

  @Test
  public void hasApplicationForProgramAsync_anotherApplicantsApplication_returnsFalse() {
    ProgramModel program = resourceCreator.insertActiveProgram("has-application-program");
    ApplicantModel otherApplicant = insertApplicantWithAccount();
    ApplicantModel applicant = insertApplicantWithAccount();
    resourceCreator.insertApplication(otherApplicant, program, LifecycleStage.ACTIVE);

    assertThat(
            repo.hasApplicationForProgramAsync(applicant.id, "has-application-program")
                .toCompletableFuture()
                .join())
        .isFalse();
  }

  @Test
  public void hasApplicationForProgramAsync_applicationToADifferentProgram_returnsFalse() {
    ProgramModel otherProgram = resourceCreator.insertActiveProgram("other-program");
    ApplicantModel applicant = insertApplicantWithAccount();
    resourceCreator.insertApplication(applicant, otherProgram, LifecycleStage.ACTIVE);

    assertThat(
            repo.hasApplicationForProgramAsync(applicant.id, "has-application-program")
                .toCompletableFuture()
                .join())
        .isFalse();
  }

  private ApplicantModel insertApplicantWithAccount() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    return applicant;
  }
}
