package controllers.dev.seeding;

import static com.google.common.base.Preconditions.checkNotNull;
import static controllers.dev.seeding.SampleQuestionDefinitions.ADDRESS_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.CHECKBOX_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.CURRENCY_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.DATE_PREDICATE_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.DATE_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.DROPDOWN_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.EMAIL_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.ENUMERATOR_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.FILE_UPLOAD_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.ID_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.LIST_SET_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.NAME_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.NUMBER_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.PHONE_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.RADIO_BUTTON_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.STATIC_CONTENT_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.TEXT_QUESTION_DEFINITION;
import static controllers.dev.seeding.SampleQuestionDefinitions.dateEnumeratedQuestionDefinition;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import forms.BlockForm;
import io.ebean.DB;
import io.ebean.Database;
import io.ebean.SerializableConflictException;
import io.ebean.Transaction;
import io.ebean.TxScope;
import io.ebean.annotation.TxIsolation;
import jakarta.persistence.NonUniqueResultException;
import jakarta.persistence.RollbackException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Collectors;
import javax.inject.Inject;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationModel;
import models.ApplicationStep;
import models.CategoryModel;
import models.DisplayMode;
import models.LifecycleStage;
import models.ProgramNotificationPreference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import repository.CategoryRepository;
import repository.VersionRepository;
import services.CiviFormError;
import services.ErrorAnd;
import services.LocalizedStrings;
import services.applicant.question.Scalar;
import services.program.CantAddQuestionToBlockException;
import services.program.IllegalPredicateOrderingException;
import services.program.ProgramBlockDefinitionNotFoundException;
import services.program.ProgramDefinition;
import services.program.ProgramNotFoundException;
import services.program.ProgramQuestionDefinitionNotFoundException;
import services.program.ProgramService;
import services.program.ProgramType;
import services.program.predicate.LeafOperationExpressionNode;
import services.program.predicate.Operator;
import services.program.predicate.PredicateAction;
import services.program.predicate.PredicateDefinition;
import services.program.predicate.PredicateExpressionNode;
import services.program.predicate.PredicateValue;
import services.question.QuestionService;
import services.question.exceptions.InvalidUpdateException;
import services.question.exceptions.UnsupportedQuestionTypeException;
import services.question.types.QuestionDefinition;
import services.statuses.DuplicateStatusException;
import services.statuses.StatusDefinitions;
import services.statuses.StatusService;

/**
 * Task for seeding the development database for manual and automated testing. Seeding for prod
 * should take place in {@link services.seeding.DatabaseSeedTask}.
 *
 * <p>To avoid attempting to insert duplicate resources it uses a thread-local database transaction
 * with a transaction scope of SERIALIZABLE. If the transaction fails it retries up to {@code
 * MAX_RETRIES} times, sleeping the thread with exponential backoff + jitter before each retry.
 *
 * <p>If the task fails {@code MAX_RETRIES} times, it throws a {@code RuntimeException} wrapping the
 * exception causing it to fail. This will not cause the server itself to crash or prevent it from
 * starting and serving requests.
 */
public final class DevDatabaseSeedTask {

  private static final Logger logger = LoggerFactory.getLogger(DevDatabaseSeedTask.class);
  private static final int MAX_RETRIES = 10;

  private final QuestionService questionService;
  private final ProgramService programService;
  private final StatusService statusService;
  private final VersionRepository versionRepository;
  private final CategoryRepository categoryRepository;
  private final Database database;
  private final CategoryTranslationFileParser categoryTranslationFileParser;

  @Inject
  public DevDatabaseSeedTask(
      QuestionService questionService,
      ProgramService programService,
      StatusService statusService,
      VersionRepository versionRepository,
      CategoryRepository categoryRepository,
      CategoryTranslationFileParser categoryTranslationFileParser) {
    this.questionService = checkNotNull(questionService);
    this.statusService = checkNotNull(statusService);
    this.versionRepository = checkNotNull(versionRepository);
    this.categoryRepository = checkNotNull(categoryRepository);
    this.programService = checkNotNull(programService);
    this.database = DB.getDefault();
    this.categoryTranslationFileParser = checkNotNull(categoryTranslationFileParser);
  }

  /**
   * Ensures that all questions in {@link SampleQuestionDefinitions} are present in the database,
   * inserting the definitions in if any aren't found.
   *
   * @return the sample questions, including the list set but not the copy of the name question that
   *     is its initial question, since the copy is not a sample question in its own right
   */
  public ImmutableList<QuestionDefinition> seedQuestions() {
    ImmutableList<QuestionDefinition> sampleQuestionDefinitions =
        SampleQuestionDefinitions.ALL_SAMPLE_QUESTION_DEFINITIONS;
    ImmutableSet<String> sampleQuestionNames =
        sampleQuestionDefinitions.stream()
            .map(QuestionDefinition::getName)
            .collect(ImmutableSet.toImmutableSet());
    ImmutableMap<String, QuestionDefinition> existingSampleQuestions =
        questionService.getExistingQuestions(sampleQuestionNames);
    if (existingSampleQuestions.size() < sampleQuestionNames.size()) {
      // Ensure a draft version exists to avoid transaction collisions with getDraftVersion.
      versionRepository.getDraftVersionOrCreate();
    }

    ImmutableList.Builder<QuestionDefinition> questionDefinitions = ImmutableList.builder();
    for (QuestionDefinition questionDefinition : sampleQuestionDefinitions) {
      if (existingSampleQuestions.containsKey(questionDefinition.getName())) {
        logger.info("Sample question \"{}\" exists at server start", questionDefinition.getName());
        questionDefinitions.add(existingSampleQuestions.get(questionDefinition.getName()));
      } else {
        inSerializableTransaction(
            () -> {
              Optional<QuestionDefinition> question = createQuestion(questionDefinition);
              question.ifPresent(questionDefinitions::add);
            },
            1);
      }
    }
    questionDefinitions.add(seedListSetQuestion(questionDefinitions.build()));
    return questionDefinitions.build();
  }

  /**
   * Ensures that the sample list set is present in the database, with a copy of the sample name
   * question as its initial question. Both are created in one transaction so that the list set is
   * never saved without its initial question.
   */
  private QuestionDefinition seedListSetQuestion(
      ImmutableList<QuestionDefinition> createdSampleQuestions) {
    String listSetName = LIST_SET_QUESTION_DEFINITION.getName();
    Optional<QuestionDefinition> existingListSet = findExistingQuestion(listSetName);
    if (existingListSet.isPresent()) {
      logger.info("Sample question \"{}\" exists at server start", listSetName);
      return existingListSet.get();
    }

    QuestionDefinition nameQuestion =
        createdSampleQuestions.stream()
            .filter(q -> q.getName().equals(NAME_QUESTION_DEFINITION.getName()))
            .findFirst()
            .orElseThrow();
    // Ensure a draft version exists to avoid transaction collisions with getDraftVersion.
    versionRepository.getDraftVersionOrCreate();
    inSerializableTransaction(() -> createListSetWithInitialQuestion(nameQuestion), 1);
    return findExistingQuestion(listSetName).orElseThrow();
  }

  private void createListSetWithInitialQuestion(QuestionDefinition initialQuestion) {
    QuestionDefinition listSet = createQuestion(LIST_SET_QUESTION_DEFINITION).orElseThrow();
    try {
      questionService.copyOrUpdateInitialQuestionAndAttachToEnumerator(
          listSet, initialQuestion, /* initialQuestionWasNewlyCreated= */ false);
    } catch (InvalidUpdateException | UnsupportedQuestionTypeException e) {
      throw new RuntimeException(
          String.format(
              "Could not add initial question \"%s\" to sample list set \"%s\"",
              initialQuestion.getName(), listSet.getName()),
          e);
    }
  }

  private Optional<QuestionDefinition> findExistingQuestion(String name) {
    return Optional.ofNullable(
        questionService.getExistingQuestions(ImmutableSet.of(name)).get(name));
  }

  private Optional<QuestionDefinition> createQuestion(QuestionDefinition questionDefinition) {
    ErrorAnd<QuestionDefinition, CiviFormError> result = questionService.create(questionDefinition);

    if (result.isError()) {
      String errorMessages =
          result.getErrors().stream().map(CiviFormError::message).collect(Collectors.joining(", "));

      logger.error(
          String.format(
              "Unable to create sample question \"%s\" due to %s",
              questionDefinition.getName(), errorMessages));
      return Optional.empty();
    } else {
      logger.info("Sample sample question \"{}\"", questionDefinition.getName());
      return Optional.of(result.getResult());
    }
  }

  public void insertMinimalSampleProgram(
      ImmutableList<QuestionDefinition> createdSampleQuestions,
      boolean enumeratorImprovementsEnabled) {
    try {
      ErrorAnd<ProgramDefinition, CiviFormError> programDefinitionResult =
          programService.createProgramDefinition(
              "minimal-sample-program",
              "desc",
              "Minimal Sample Program",
              "display description",
              "short description",
              /* defaultConfirmationMessage= */ "",
              /* externalLink= */ "",
              DisplayMode.PUBLIC.getValue(),
              ImmutableList.of(
                  ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
              /* eligibilityIsGating= */ true,
              /* loginOnly= */ false,
              /* usesScoring= */ false,
              /* programType= */ ProgramType.DEFAULT,
              ImmutableList.of(),
              /* categoryIds= */ ImmutableList.of(),
              /* applicationSteps= */ ImmutableList.of(
                  new ApplicationStep("step 1 title", "step 1 description")),
              enumeratorImprovementsEnabled);
      if (programDefinitionResult.isError()) {
        throw new RuntimeException(programDefinitionResult.getErrors().toString());
      }
      ProgramDefinition programDefinition = programDefinitionResult.getResult();
      long programId = programDefinition.id();

      long blockId = 1L;
      BlockForm blockForm = new BlockForm();
      blockForm.setName("Screen 1");
      blockForm.setDescription("Screen 1");
      programService.updateBlock(programId, blockId, blockForm).getResult();

      long nameQuestionId = getCreatedId(NAME_QUESTION_DEFINITION, createdSampleQuestions);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(nameQuestionId),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);
      programService.setProgramQuestionDefinitionOptionality(
          programId, blockId, nameQuestionId, true);

    } catch (ProgramNotFoundException
        | ProgramBlockDefinitionNotFoundException
        | CantAddQuestionToBlockException
        | ProgramQuestionDefinitionNotFoundException e) {
      throw new RuntimeException(e);
    }
  }

  public void insertComprehensiveSampleProgram(
      ImmutableList<QuestionDefinition> createdSampleQuestions,
      boolean enumeratorImprovementsEnabled) {
    try {
      ErrorAnd<ProgramDefinition, CiviFormError> programDefinitionResult =
          programService.createProgramDefinition(
              "comprehensive-sample-program",
              "desc",
              "Comprehensive Sample Program",
              "display description",
              "short description",
              /* defaultConfirmationMessage= */ "",
              "",
              DisplayMode.PUBLIC.getValue(),
              ImmutableList.of(
                  ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS.getValue()),
              /* eligibilityIsGating= */ true,
              /* loginOnly= */ false,
              /* usesScoring= */ false,
              /* programType= */ ProgramType.DEFAULT,
              ImmutableList.of(),
              /* categoryIds= */ ImmutableList.of(),
              /* applicationSteps= */ ImmutableList.of(
                  new ApplicationStep("step 1 title", "step 1 description")),
              enumeratorImprovementsEnabled);
      if (programDefinitionResult.isError()) {
        throw new RuntimeException(programDefinitionResult.getErrors().toString());
      }
      ProgramDefinition programDefinition = programDefinitionResult.getResult();
      String programName = programDefinition.adminName();

      ErrorAnd<StatusDefinitions, CiviFormError> appendStatusResult =
          statusService.appendStatus(
              programName,
              StatusDefinitions.Status.builder()
                  .setStatusText("Pending Review")
                  .setDefaultStatus(Optional.of(true))
                  .setLocalizedStatusText(LocalizedStrings.withDefaultValue("Pending Review"))
                  .setLocalizedEmailBodyText(Optional.empty())
                  .build());
      if (appendStatusResult.isError()) {
        throw new RuntimeException(appendStatusResult.getErrors().toString());
      }
      long programId = programDefinition.id();
      long blockId = 1L;
      BlockForm blockForm = new BlockForm();
      blockForm.setName("Screen 1");
      blockForm.setDescription("one of each question type - part 1");
      programService.updateBlock(programId, blockId, blockForm).getResult();
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(
              getCreatedId(STATIC_CONTENT_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(ADDRESS_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(CHECKBOX_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(CURRENCY_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(DATE_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(DROPDOWN_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(PHONE_QUESTION_DEFINITION, createdSampleQuestions)),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);

      blockId =
          programService
              .addBlockToProgram(programId, Optional.empty(), enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("Screen 2");
      blockForm.setDescription("one of each question type - part 2");
      programService.updateBlock(programId, blockId, blockForm);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(
              getCreatedId(EMAIL_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(ID_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(NAME_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(NUMBER_QUESTION_DEFINITION, createdSampleQuestions),
              getCreatedId(TEXT_QUESTION_DEFINITION, createdSampleQuestions)),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);

      blockId =
          programService
              .addBlockToProgram(programId, Optional.of(true), enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("enumerator");
      blockForm.setDescription("this is for an enumerator");
      programService.updateBlock(programId, blockId, blockForm);
      long enumeratorId = getCreatedId(ENUMERATOR_QUESTION_DEFINITION, createdSampleQuestions);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(enumeratorId),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);
      // Create repeated screens based on enumerator.
      long enumeratorBlockId = blockId;
      blockId =
          programService
              .addRepeatedBlockToProgram(
                  programId, enumeratorBlockId, enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("repeated screen for enumerator");
      blockForm.setDescription("this is a repeated screen for an enumerator");
      programService.updateBlock(programId, blockId, blockForm);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(
              // This is the only sample question for which we must call create here, because it
              // includes an enumeratorId that only gets generated after
              // ENUMERATOR_QUESTION_DEFINITION is created.
              questionService
                  .create(dateEnumeratedQuestionDefinition(enumeratorId))
                  .getResult()
                  .getId()),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);

      addListSetScreens(programId, createdSampleQuestions, enumeratorImprovementsEnabled);

      blockId =
          programService
              .addBlockToProgram(programId, Optional.empty(), enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("Screen 3");
      blockForm.setDescription("Random information");
      programService.updateBlock(programId, blockId, blockForm);
      long radioButtonQuestionId =
          getCreatedId(RADIO_BUTTON_QUESTION_DEFINITION, createdSampleQuestions);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(radioButtonQuestionId),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);

      blockId =
          programService
              .addBlockToProgram(programId, Optional.empty(), enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("Screen with Predicate");
      blockForm.setDescription("May be hidden");
      programService.updateBlock(programId, blockId, blockForm);
      // Add an unanswered question to the block so it is considered incomplete.
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(
              getCreatedId(DATE_PREDICATE_QUESTION_DEFINITION, createdSampleQuestions)),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);
      // Add a predicate based on the "favorite season" radio button question in Block 3
      LeafOperationExpressionNode operation =
          LeafOperationExpressionNode.create(
              radioButtonQuestionId,
              Scalar.SELECTION,
              Operator.IN,
              PredicateValue.listOfStrings(ImmutableList.of("2", "3")));
      PredicateDefinition predicate =
          PredicateDefinition.create(
              PredicateExpressionNode.create(operation), PredicateAction.SHOW_BLOCK);
      programService.setBlockVisibilityPredicate(programId, blockId, Optional.of(predicate));

      // Add file upload as optional to make local testing easier.
      blockId =
          programService
              .addBlockToProgram(programId, Optional.empty(), enumeratorImprovementsEnabled)
              .getResult()
              .maybeAddedBlock()
              .get()
              .id();
      blockForm.setName("file upload");
      blockForm.setDescription("this is for file upload");
      programService.updateBlock(programId, blockId, blockForm);
      long fileQuestionId = getCreatedId(FILE_UPLOAD_QUESTION_DEFINITION, createdSampleQuestions);
      programService.addQuestionsToBlock(
          programId,
          blockId,
          ImmutableList.of(fileQuestionId),
          /* enumeratorImprovementsEnabled= */ false,
          /* fileUploadQuestionImprovementsEnabled= */ false);
      programService.setProgramQuestionDefinitionOptionality(
          programId, blockId, fileQuestionId, true);

    } catch (ProgramNotFoundException
        | ProgramBlockDefinitionNotFoundException
        | IllegalPredicateOrderingException
        | CantAddQuestionToBlockException
        | ProgramQuestionDefinitionNotFoundException
        | DuplicateStatusException e) {
      throw new RuntimeException(e);
    }
  }

  /**
   * Adds a screen with the sample list set and its initial question, followed by a repeated screen
   * with a copy of the sample phone question.
   *
   * <p>The questions are always added as if enumerator improvements are enabled. Otherwise, the
   * initial question would be rejected and the phone question wouldn't be copied.
   */
  private void addListSetScreens(
      long programId,
      ImmutableList<QuestionDefinition> createdSampleQuestions,
      boolean enumeratorImprovementsEnabled)
      throws ProgramNotFoundException,
          ProgramBlockDefinitionNotFoundException,
          CantAddQuestionToBlockException {
    QuestionDefinition listSet =
        createdSampleQuestions.stream()
            .filter(q -> q.getName().equals(LIST_SET_QUESTION_DEFINITION.getName()))
            .findFirst()
            .orElseThrow();

    long listSetBlockId =
        programService
            .addBlockToProgram(programId, Optional.of(true), enumeratorImprovementsEnabled)
            .getResult()
            .maybeAddedBlock()
            .get()
            .id();
    BlockForm blockForm = new BlockForm();
    blockForm.setName("list set");
    blockForm.setDescription("this is for a list set with an initial question");
    programService.updateBlock(programId, listSetBlockId, blockForm);
    programService.addQuestionsToBlock(
        programId,
        listSetBlockId,
        // The list set must come before its initial question.
        ImmutableList.of(listSet.getId(), listSet.getEnumeratorInitialQuestionId().orElseThrow()),
        /* enumeratorImprovementsEnabled= */ true,
        /* fileUploadQuestionImprovementsEnabled= */ false);

    long repeatedBlockId =
        programService
            .addRepeatedBlockToProgram(programId, listSetBlockId, enumeratorImprovementsEnabled)
            .getResult()
            .maybeAddedBlock()
            .get()
            .id();
    blockForm.setName("repeated screen for list set");
    blockForm.setDescription("this is a repeated screen for a list set");
    programService.updateBlock(programId, repeatedBlockId, blockForm);
    programService.addQuestionsToBlock(
        programId,
        repeatedBlockId,
        ImmutableList.of(getCreatedId(PHONE_QUESTION_DEFINITION, createdSampleQuestions)),
        /* enumeratorImprovementsEnabled= */ true,
        /* fileUploadQuestionImprovementsEnabled= */ false);
  }

  /** Seeds the predefined program categories from the category translation files. */
  public List<CategoryModel> seedProgramCategories() {
    List<CategoryModel> categories = categoryTranslationFileParser.createCategoryModelList();

    List<CategoryModel> dbCategories = new ArrayList<>();
    categories.forEach(
        category -> {
          inSerializableTransaction(
              () -> {
                CategoryModel inserted = categoryRepository.fetchOrSaveUniqueCategory(category);
                if (inserted != null) {
                  dbCategories.add(inserted);
                }
              },
              1);
        });

    return dbCategories;
  }

  private void inSerializableTransaction(Runnable fn, int tryCount) {
    Transaction transaction =
        database.beginTransaction(TxScope.required().setIsolation(TxIsolation.SERIALIZABLE));

    try {
      fn.run();
      transaction.commit();
    } catch (NonUniqueResultException | SerializableConflictException | RollbackException e) {
      logger.warn("Database seed transaction failed: {}", e);

      if (tryCount > MAX_RETRIES) {
        throw new RuntimeException(e);
      }

      transaction.end();

      long sleepDurMillis = Math.round(Math.pow(2, tryCount)) + new Random().nextInt(100);

      try {
        Thread.sleep(sleepDurMillis);
      } catch (InterruptedException ie) {
        throw new RuntimeException(ie);
      }

      inSerializableTransaction(fn, ++tryCount);
    } finally {
      if (transaction.isActive()) {
        transaction.end();
      }
    }
  }

  /** Seed the specified program with {@code count} number of empty applications. */
  public void seedApplications(String programSlug, int count) {
    try {
      // Find the program by slug
      long programId = programService.getActiveProgramId(programSlug).toCompletableFuture().join();
      ProgramDefinition programDefinition = programService.getFullProgramDefinition(programId);

      for (int i = 0; i < count; i++) {
        inSerializableTransaction(
            () -> {
              // Create a new guest applicant for each application
              ApplicantModel applicant = new ApplicantModel();
              applicant.save();

              // Create guest account
              AccountModel account = new AccountModel();
              account.save();

              applicant.setAccount(account);
              applicant.save();

              account.setApplicants(ImmutableList.of(applicant));
              account.save();

              // Create the application
              ApplicationModel.create(
                  applicant, programDefinition.toProgram(), LifecycleStage.ACTIVE);
            },
            1);
      }
      logger.info("Created {} applications for program \"{}\"", count, programSlug);
    } catch (ProgramNotFoundException e) {
      logger.error("Program not found: {}", programSlug, e);
      throw new RuntimeException("Program not found: " + programSlug, e);
    }
  }

  /**
   * Gets the seeded question definition's ID from the list of created sample questions. The ID is
   * necessarily not available in {@link SampleQuestionDefinitions}.
   */
  private long getCreatedId(
      QuestionDefinition questionDefinition,
      ImmutableList<QuestionDefinition> createdSampleQuestions) {
    return createdSampleQuestions.stream()
        .filter(q -> q.getName().equals(questionDefinition.getName()))
        .findFirst()
        .map(QuestionDefinition::getId)
        .orElseThrow();
  }
}
