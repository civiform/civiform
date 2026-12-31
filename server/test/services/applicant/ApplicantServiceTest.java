package services.applicant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static support.FakeRequestBuilder.fakeRequest;
import static support.FakeRequestBuilder.fakeRequestBuilder;
import static support.TestProgramUtility.createProgramWithNongatingEligibility;

import auth.CiviFormProfile;
import auth.ProfileFactory;
import auth.ProgramAcls;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import io.ebean.DB;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import models.AccountModel;
import models.ApplicantModel;
import models.ApplicationEventModel;
import models.ApplicationModel;
import models.ApplicationStep;
import models.DisplayMode;
import models.EligibilityDetermination;
import models.LifecycleStage;
import models.ProgramModel;
import models.ProgramNotificationPreference;
import models.QuestionModel;
import models.StoredFileModel;
import models.TrustedIntermediaryGroupModel;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import play.i18n.Lang;
import play.i18n.Messages;
import play.i18n.MessagesApi;
import play.mvc.Http.Request;
import repository.AccountRepository;
import repository.ApplicationEventRepository;
import repository.ApplicationRepository;
import repository.ApplicationStatusesRepository;
import repository.QuestionRepository;
import repository.ResetPostgres;
import repository.VersionRepository;
import services.Address;
import services.LocalizedStrings;
import services.MessageKey;
import services.Path;
import services.applicant.ApplicantPersonalInfo.Representation;
import services.applicant.ApplicantService.ApplicantProgramData;
import services.applicant.exception.ApplicantNotFoundException;
import services.applicant.exception.ApplicationNotEligibleException;
import services.applicant.exception.ApplicationOutOfDateException;
import services.applicant.exception.ApplicationSubmissionException;
import services.applicant.exception.ProgramBlockNotFoundException;
import services.applicant.question.AddressQuestion;
import services.applicant.question.ApplicantQuestion;
import services.applicant.question.Scalar;
import services.application.ApplicationEventDetails.StatusEvent;
import services.email.EmailSendClient;
import services.geo.AddressLocation;
import services.geo.AddressSuggestion;
import services.geo.AddressSuggestionGroup;
import services.geo.CorrectedAddressState;
import services.geo.ServiceAreaInclusion;
import services.geo.ServiceAreaState;
import services.program.BlockDefinition;
import services.program.EligibilityDefinition;
import services.program.PathNotInBlockException;
import services.program.ProgramBlockDefinitionNotFoundException;
import services.program.ProgramDefinition;
import services.program.ProgramNotFoundException;
import services.program.ProgramQuestionDefinitionInvalidException;
import services.program.ProgramQuestionDefinitionNotFoundException;
import services.program.ProgramService;
import services.program.ProgramType;
import services.program.predicate.LeafAddressServiceAreaExpressionNode;
import services.program.predicate.LeafOperationExpressionNode;
import services.program.predicate.Operator;
import services.program.predicate.PredicateAction;
import services.program.predicate.PredicateDefinition;
import services.program.predicate.PredicateExpressionNode;
import services.program.predicate.PredicateValue;
import services.question.PrimaryApplicantInfoTag;
import services.question.QuestionOption;
import services.question.QuestionService;
import services.question.types.DateQuestionDefinition;
import services.question.types.EmailQuestionDefinition;
import services.question.types.EnumeratorQuestionDefinition;
import services.question.types.FileUploadQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition;
import services.question.types.MultiOptionQuestionDefinition.MultiOptionQuestionType;
import services.question.types.NameQuestionDefinition;
import services.question.types.PhoneQuestionDefinition;
import services.question.types.QuestionDefinition;
import services.question.types.QuestionDefinitionConfig;
import services.question.types.QuestionType;
import services.statuses.StatusDefinitions;
import support.ProgramBuilder;
import support.SqlStatementCounter.SqlCounts;
import views.applicant.addresscorrection.AddressCorrectionBlockView;

public final class ApplicantServiceTest extends ResetPostgres {

  private ApplicantService subject;
  private QuestionService questionService;
  private NameQuestionDefinition questionDefinition;
  private ProgramDefinition programDefinition;
  private AccountRepository accountRepository;
  private ApplicationRepository applicationRepository;
  private VersionRepository versionRepository;
  private CiviFormProfile trustedIntermediaryProfile;
  private ApplicantModel tiApplicant;
  private ProgramService programService;
  private String baseUrl;
  private EmailSendClient emailSendClient;
  private MessagesApi messagesApi;
  private CiviFormProfile applicantProfile;
  private ProfileFactory profileFactory;
  private ApplicationStatusesRepository repo;
  private ApplicationEventRepository applicationEventRepository;

  @Before
  public void setUp() throws Exception {
    profileFactory = instanceOf(ProfileFactory.class);
    Config config = ConfigFactory.load();
    baseUrl = config.getString("base_url");
    subject = instanceOf(ApplicantService.class);
    questionService = instanceOf(QuestionService.class);
    accountRepository = instanceOf(AccountRepository.class);
    applicationRepository = instanceOf(ApplicationRepository.class);
    versionRepository = instanceOf(VersionRepository.class);
    repo = instanceOf(ApplicationStatusesRepository.class);
    applicationEventRepository = instanceOf(ApplicationEventRepository.class);
    createQuestions();
    createProgram();

    trustedIntermediaryProfile = Mockito.mock(CiviFormProfile.class);
    applicantProfile = Mockito.mock(CiviFormProfile.class);
    tiApplicant = resourceCreator.insertApplicantWithAccount(Optional.of("ti@tis.com"));
    Mockito.when(trustedIntermediaryProfile.isTrustedIntermediary()).thenReturn(true);
    Mockito.when(trustedIntermediaryProfile.getAccount())
        .thenReturn(CompletableFuture.completedFuture(tiApplicant.getAccount()));
    Mockito.when(trustedIntermediaryProfile.getEmailAddress())
        .thenReturn(CompletableFuture.completedFuture("ti@tis.com"));
    Mockito.when(applicantProfile.isTrustedIntermediary()).thenReturn(false);
    AccountModel applicantAccount = new AccountModel();
    applicantAccount.setEmailAddress("applicant@example.com");
    Mockito.when(applicantProfile.getAccount())
        .thenReturn(CompletableFuture.completedFuture(applicantAccount));
    Mockito.when(applicantProfile.getEmailAddress())
        .thenReturn(CompletableFuture.completedFuture("applicant@example.com"));

    programService = instanceOf(ProgramService.class);

    emailSendClient = Mockito.mock(EmailSendClient.class);
    FieldUtils.writeField(subject, "emailSendClient", emailSendClient, /* forceAccess= */ true);

    messagesApi = instanceOf(MessagesApi.class);
  }

  private static final StatusDefinitions.Status APPROVED_STATUS =
      StatusDefinitions.Status.builder()
          .setStatusText("Approved")
          .setLocalizedStatusText(LocalizedStrings.of(Locale.US, "Approved"))
          .setLocalizedEmailBodyText(
              Optional.of(
                  LocalizedStrings.of(
                      Locale.US, "I'm a US email!",
                      Locale.KOREA, "I'm a KOREAN email!")))
          .build();

  private static final StatusDefinitions.Status FIRST_STEP_STATUS =
      StatusDefinitions.Status.builder()
          .setStatusText("First Step")
          .setLocalizedStatusText(LocalizedStrings.of(Locale.US, "First Step"))
          .setLocalizedEmailBodyText(
              Optional.of(
                  LocalizedStrings.of(
                      Locale.US, "I'm a US email!",
                      Locale.KOREA, "I'm a KOREAN email!")))
          .build();

  private static final StatusDefinitions.Status SECOND_STEP_STATUS =
      StatusDefinitions.Status.builder()
          .setStatusText("Second Stage Processing")
          .setLocalizedStatusText(LocalizedStrings.of(Locale.US, "Second Stage Processing"))
          .setLocalizedEmailBodyText(
              Optional.of(
                  LocalizedStrings.of(
                      Locale.US, "I'm a US email!",
                      Locale.KOREA, "I'm a KOREAN email!")))
          .build();

  @Test
  public void stageAndUpdateIfValid_emptySetOfUpdates_leavesQuestionsUnansweredAndUpdatesMetadata()
      throws Exception {
    // We make the question optional since it's not valid to stage empty updates
    // for a required question.
    createProgramWithOptionalQuestion(questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            ImmutableMap.of(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    Scalar.getScalars(questionDefinition.getQuestionType()).stream()
        .map(questionPath::join)
        .forEach(path -> assertThat(applicantData.hasPath(path)).isFalse());
    assertThat(applicantData.readLong(questionPath.join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
  }

  @Test
  public void stageAndUpdateIfValid_withUpdatesWithEmptyStrings_deletesJsonData() {
    // We make the question optional since it's not valid to update a required
    // question with an empty string (done below).
    createProgramWithOptionalQuestion(questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path questionPath = Path.create("applicant.name");

    // Put something in there
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Alice")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "Doe")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataMiddle =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataMiddle.asJsonString()).contains("Alice", "Doe");

    // Now put empty updates
    updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.hasPath(questionPath.join(Scalar.FIRST_NAME))).isFalse();
    assertThat(applicantDataAfter.hasPath(questionPath.join(Scalar.LAST_NAME))).isFalse();
    assertThat(applicantDataAfter.readLong(questionPath.join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
  }

  @Test
  public void stageAndUpdateIfValid_withEmptyUpdatesForMultiSelect_deletesMultiSelectJsonData() {
    // We make the question optional since it's not valid to stage empty updates
    createProgramWithOptionalQuestion(
        testQuestionBank.checkboxApplicantKitchenTools().getQuestionDefinition());
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path questionPath = Path.create("applicant.kitchen_tools");

    // Put checkbox answer in
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.SELECTIONS).asArrayElement().atIndex(0).toString(), "1")
            .put(questionPath.join(Scalar.SELECTIONS).asArrayElement().atIndex(1).toString(), "2")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataMiddle =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataMiddle.readLongList(questionPath.join(Scalar.SELECTIONS))).isNotEmpty();

    // Now put empty updates
    updates = ImmutableMap.of(questionPath.join(Scalar.SELECTIONS).asArrayElement().toString(), "");
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.hasPath(questionPath.join(Scalar.SELECTIONS))).isFalse();
    assertThat(applicantDataAfter.readLong(questionPath.join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
  }

  private Path applicantPathForQuestion(QuestionModel question) {
    return ApplicantData.APPLICANT_PATH.join(
        question.getQuestionDefinition().getQuestionPathSegment());
  }

  @Test
  public void stageAndUpdateIfValid_unansweringRequiredQuestionFailsAtomically() {
    QuestionModel numberQuestion = testQuestionBank.numberApplicantJugglingNumber();
    Path numberPath = applicantPathForQuestion(numberQuestion).join(Scalar.NUMBER);
    QuestionModel dropdownQuestion = testQuestionBank.dropdownApplicantIceCream();
    Path dropdownPath = applicantPathForQuestion(dropdownQuestion).join(Scalar.SELECTION);

    createProgram(numberQuestion.getQuestionDefinition(), dropdownQuestion.getQuestionDefinition());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(numberPath.toString(), "4")
            // Radio values are their id's not their visible text.
            .put(dropdownPath.toString(), "1")
            .build();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    // First, save an answer.
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    updates =
        ImmutableMap.<String, String>builder()
            .put(numberPath.toString(), "")
            .put(dropdownPath.toString(), "2")
            .build();

    // Then, try to remove the answer to one question, and change the value of another. Neither
    // update should go through because
    // removing the required answer is invalid.
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantData.readLong(numberPath)).contains(4l);
    assertThat(applicantData.readString(dropdownPath)).contains("1");
  }

  @Test
  public void stageAndUpdateIfValid_forceUpdate() {
    QuestionModel numberQuestion = testQuestionBank.numberApplicantJugglingNumber();
    Path numberPath = applicantPathForQuestion(numberQuestion).join(Scalar.NUMBER);
    createProgram(numberQuestion.getQuestionDefinition());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder().put(numberPath.toString(), "4").build();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    // First, save an answer.
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    updates = ImmutableMap.<String, String>builder().put(numberPath.toString(), "").build();

    // Then remove force removing it. This is a required question, so unless we force an update, it
    // will fail.
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            /* forceUpdate= */ true,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantData.hasPath(numberPath)).isFalse();
  }

  @Test
  public void stageAndUpdateIfvalid_invalidInputsForQuestionTypes() {
    QuestionModel dateQuestion = testQuestionBank.dateApplicantBirthdate();
    Path datePath = applicantPathForQuestion(dateQuestion).join(Scalar.DATE);
    QuestionModel currencyQuestion = testQuestionBank.currencyApplicantMonthlyIncome();
    Path currencyPath = applicantPathForQuestion(currencyQuestion).join(Scalar.CURRENCY_CENTS);
    QuestionModel numberQuestion = testQuestionBank.numberApplicantJugglingNumber();
    Path numberPath = applicantPathForQuestion(numberQuestion).join(Scalar.NUMBER);
    QuestionModel phoneQuestion = testQuestionBank.phoneApplicantPhone();
    Path phonePath = applicantPathForQuestion(phoneQuestion).join(Scalar.PHONE_NUMBER);
    createProgram(
        dateQuestion.getQuestionDefinition(),
        currencyQuestion.getQuestionDefinition(),
        numberQuestion.getQuestionDefinition(),
        phoneQuestion.getQuestionDefinition());

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    // Stage invalid updates for each question.
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(datePath.toString(), "invalid_date_input")
            .put(currencyPath.toString(), "invalid_currency_input")
            .put(numberPath.toString(), "invalid_number_input")
            .put(phonePath.toString(), "invalid_phone_input")
            .build();

    // We grab the result of the stage call to assert that it contains
    // data suitable for displaying errors downstream.
    ReadOnlyApplicantProgramService resultService =
        subject
            .stageAndUpdateIfValid(
                applicant.id,
                programDefinition.id(),
                "1",
                updates,
                false,
                false,
                /* apiBridgeEnabled= */ false,
                /* enumeratorImprovementsEnabled= */ false)
            .toCompletableFuture()
            .join();

    // Applicant data is not updated and is considered invalid.
    ApplicantData resultApplicantData = resultService.getApplicantData();
    assertThat(resultApplicantData.hasPath(datePath)).isFalse();
    assertThat(resultApplicantData.hasPath(currencyPath)).isFalse();
    assertThat(resultApplicantData.hasPath(numberPath)).isFalse();
    assertThat(resultApplicantData.hasPath(phonePath)).isFalse();
    assertThat(resultApplicantData.getFailedUpdates())
        .isEqualTo(
            ImmutableMap.of(
                datePath,
                "invalid_date_input",
                currencyPath,
                "invalid_currency_input",
                numberPath,
                "invalid_number_input",
                phonePath,
                "invalid_phone_input"));

    ApplicantData freshApplicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(freshApplicantDataAfter.hasPath(datePath)).isFalse();
    assertThat(freshApplicantDataAfter.hasPath(currencyPath)).isFalse();
    assertThat(freshApplicantDataAfter.hasPath(numberPath)).isFalse();
    assertThat(resultApplicantData.hasPath(phonePath)).isFalse();
  }

  @Test
  public void
      stageAndUpdateIfValid_forEnumeratorBlock_putsMetadataWithEmptyUpdate_andCanPutRealRepeatedEntitiesInAfter() {
    // We make the question optional since it's not valid to stage empty updates
    createProgramWithOptionalQuestion(
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition());
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(
            testQuestionBank
                .enumeratorApplicantHouseholdMembers()
                .getQuestionDefinition()
                .getQuestionPathSegment());

    // Empty update should put metadata in
    ImmutableMap<String, String> updates = ImmutableMap.of();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataMiddle =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(
            applicantDataMiddle.readLong(
                enumeratorPath.withoutArrayReference().join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());

    // Put enumerators in
    updates =
        ImmutableMap.of(
            enumeratorPath.atIndex(0).toString(), "first",
            enumeratorPath.atIndex(1).toString(), "second");
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath)).hasSize(2);
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME)))
        .contains("first");
    assertThat(
            applicantDataAfter.readLong(enumeratorPath.atIndex(0).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(1).join(Scalar.ENTITY_NAME)))
        .contains("second");
    assertThat(
            applicantDataAfter.readLong(enumeratorPath.atIndex(1).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());

    // Deleting should result in just having metadata again
    Path deletionPath = Path.empty().join(Scalar.DELETE_ENTITY).asArrayElement();
    updates =
        ImmutableMap.of(
            deletionPath.atIndex(0).toString(), "0",
            deletionPath.atIndex(1).toString(), "1");
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataAfterDeletion =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(
            applicantDataAfterDeletion.readLong(
                enumeratorPath.withoutArrayReference().join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
  }

  @Test
  public void stageAndUpdateIfValid_forEnumeratorBlock_withEmptyUpdates_doesNotDeleteRealData() {
    programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.enumeratorApplicantHouseholdMembers())
            .buildDefinition();
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(
            testQuestionBank
                .enumeratorApplicantHouseholdMembers()
                .getQuestionDefinition()
                .getQuestionPathSegment());

    // Put enumerators in
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            enumeratorPath.atIndex(0).toString(), "first",
            enumeratorPath.atIndex(1).toString(), "second");
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataBefore =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataBefore.readRepeatedEntities(enumeratorPath)).hasSize(2);
    assertThat(applicantDataBefore.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME)))
        .contains("first");
    assertThat(
            applicantDataBefore.readLong(enumeratorPath.atIndex(0).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
    assertThat(applicantDataBefore.readString(enumeratorPath.atIndex(1).join(Scalar.ENTITY_NAME)))
        .contains("second");
    assertThat(
            applicantDataBefore.readLong(enumeratorPath.atIndex(1).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());

    // Empty update SHOULD NOT DELETE enumerator data. This case shouldn't normally happen in
    // normal flow of code, but just a sanity check that data for repeated entities won't just
    // get deleted.
    updates = ImmutableMap.of();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath)).hasSize(2);
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME)))
        .contains("first");
    assertThat(
            applicantDataAfter.readLong(enumeratorPath.atIndex(0).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(1).join(Scalar.ENTITY_NAME)))
        .contains("second");
    assertThat(
            applicantDataAfter.readLong(enumeratorPath.atIndex(1).join(Scalar.PROGRAM_UPDATED_IN)))
        .contains(programDefinition.id());
  }

  public ImmutableMap<String, String> applicationUpdates() {
    return applicationUpdates("Alice", "Doe");
  }

  public ImmutableMap<String, String> applicationUpdates(String first, String last) {
    return ImmutableMap.<String, String>builder()
        .put(Path.create("applicant.name").join(Scalar.FIRST_NAME).toString(), first)
        .put(Path.create("applicant.name").join(Scalar.LAST_NAME).toString(), last)
        .build();
  }

  @Test
  public void stageAndUpdateIfValid_withUpdates_isOk() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    sqlStatementsSinceLastCount();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    // Guards against query count regressions when an applicant saves a block.
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withReadsAndWrites(26, 1));

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.asJsonString()).contains("Alice", "Doe");
  }

  @Test
  public void stageAndUpdateIfValid_withUpdates_apiBridgeEnabled_isOk() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ true,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.asJsonString()).contains("Alice", "Doe");
  }

  @Test
  public void stageAndUpdateIfValid_updatesMetadataForQuestionOnce() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Path programIdPath = Path.create("applicant.name").join(Scalar.PROGRAM_UPDATED_IN);
    Path timestampPath = Path.create("applicant.name").join(Scalar.UPDATED_AT);
    assertThat(applicantDataAfter.readLong(programIdPath)).hasValue(programDefinition.id());
    assertThat(applicantDataAfter.readLong(timestampPath)).isPresent();
  }

  @Test
  public void stageAndUpdateIfValid_updatesContainMultiSelectAnswers_isOk() {
    QuestionDefinitionConfig config =
        QuestionDefinitionConfig.builder()
            .setName("checkbox")
            .setDescription("description")
            .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
            .build();

    ImmutableList<QuestionOption> questionOptions =
        ImmutableList.of(
            QuestionOption.create(1L, "cat_admin", LocalizedStrings.of(Locale.US, "cat")),
            QuestionOption.create(2L, "dog_admin", LocalizedStrings.of(Locale.US, "dog")),
            QuestionOption.create(3L, "horse_admin", LocalizedStrings.of(Locale.US, "horse")));
    QuestionDefinition multiSelectQuestion =
        questionService
            .create(
                new MultiOptionQuestionDefinition(
                    config, questionOptions, MultiOptionQuestionType.CHECKBOX))
            .getResult();

    // We make the question optional since it's not valid to stage empty updates
    createProgramWithOptionalQuestion(multiSelectQuestion);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path checkboxPath = Path.create("applicant.checkbox").join(Scalar.SELECTIONS).asArrayElement();
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(checkboxPath.atIndex(0).toString(), "1")
            .put(checkboxPath.atIndex(1).toString(), "2")
            .put(checkboxPath.atIndex(2).toString(), "3")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(
            applicantDataAfter.readLongList(
                Path.create("applicant.checkbox").join(Scalar.SELECTIONS)))
        .hasValue(ImmutableList.of(1L, 2L, 3L));

    // Ensure that we can successfully overwrite the array.
    updates =
        ImmutableMap.<String, String>builder()
            .put(checkboxPath.atIndex(0).toString(), "3")
            .put(checkboxPath.atIndex(1).toString(), "1")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(
            applicantDataAfter.readLongList(
                Path.create("applicant.checkbox").join(Scalar.SELECTIONS)))
        .hasValue(ImmutableList.of(3L, 1L));

    // Clear values by sending an empty item.
    updates =
        ImmutableMap.<String, String>builder().put(checkboxPath.atIndex(0).toString(), "").build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(
            applicantDataAfter.readLongList(
                Path.create("applicant.checkbox").join(Scalar.SELECTIONS)))
        .isEmpty();
  }

  @Test
  public void stageAndUpdateIfValid_withEnumeratorChangesAndDeletes_isOk() {
    QuestionDefinition enumeratorQuestionDefinition =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();
    createProgram(enumeratorQuestionDefinition);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorQuestionDefinition.getQuestionPathSegment());
    Path deletionPath = Path.empty().join(Scalar.DELETE_ENTITY).asArrayElement();
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            enumeratorPath.atIndex(0).toString(), "first",
            enumeratorPath.atIndex(1).toString(), "second",
            enumeratorPath.atIndex(2).toString(), "third",
            deletionPath.atIndex(0).toString(), "2",
            deletionPath.atIndex(1).toString(), "0");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath)).containsExactly("second");
  }

  @Test
  public void
      stageAndUpdateIfValid_enumeratorWithTextInitialQuestion_savesPerEntityAnswerAndDerivesEntityName() {
    QuestionDefinition enumeratorDefinition =
        testQuestionBank
            .enumeratorWithInitialQuestionApplicantHouseholdMembers()
            .getQuestionDefinition();
    QuestionDefinition initialQuestionDefinition = initialQuestionDefinition(enumeratorDefinition);
    createProgram(enumeratorDefinition, initialQuestionDefinition);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    // Concrete paths for this program:
    //   enumeratorPath     = applicant.applicant_household_members[]
    //   firstEntityAnswer  =
    // applicant.applicant_household_members[0].applicants_household_members_name
    //   secondEntityAnswer =
    // applicant.applicant_household_members[1].applicants_household_members_name
    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorDefinition.getQuestionPathSegment());
    Path firstEntityAnswer =
        enumeratorPath.atIndex(0).join(initialQuestionDefinition.getQuestionPathSegment());
    Path secondEntityAnswer =
        enumeratorPath.atIndex(1).join(initialQuestionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            firstEntityAnswer.join(Scalar.TEXT).toString(), "Fern",
            secondEntityAnswer.join(Scalar.TEXT).toString(), "Cactus");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    // The initial question field values are saved at their per-entity paths.
    assertThat(applicantDataAfter.readString(firstEntityAnswer.join(Scalar.TEXT))).hasValue("Fern");
    assertThat(applicantDataAfter.readString(secondEntityAnswer.join(Scalar.TEXT)))
        .hasValue("Cactus");
    // Each entity name is derived from that entity's initial question answer, so the listed
    // entities read back as the answers.
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME)))
        .hasValue("Fern");
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(1).join(Scalar.ENTITY_NAME)))
        .hasValue("Cactus");
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath))
        .containsExactly("Fern", "Cactus");
  }

  @Test
  public void
      stageAndUpdateIfValid_enumeratorWithNameInitialQuestion_derivesEntityNameFromJoinedScalars() {
    QuestionDefinition enumeratorDefinition =
        testQuestionBank.enumeratorWithInitialQuestion(QuestionType.NAME).getQuestionDefinition();
    QuestionDefinition initialQuestionDefinition = initialQuestionDefinition(enumeratorDefinition);
    createProgram(enumeratorDefinition, initialQuestionDefinition);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    // Concrete paths for this program:
    //   enumeratorPath = applicant.household_members_by_name[]
    //   nameAnswer     = applicant.household_members_by_name[0].household_member_name
    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorDefinition.getQuestionPathSegment());
    Path nameAnswer =
        enumeratorPath.atIndex(0).join(initialQuestionDefinition.getQuestionPathSegment());
    // The applicant leaves the middle name blank, as the form would submit for an empty field.
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            nameAnswer.join(Scalar.FIRST_NAME).toString(), "Sarah",
            nameAnswer.join(Scalar.MIDDLE_NAME).toString(), "",
            nameAnswer.join(Scalar.LAST_NAME).toString(), "Brown");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.readString(nameAnswer.join(Scalar.FIRST_NAME))).hasValue("Sarah");
    assertThat(applicantDataAfter.readString(nameAnswer.join(Scalar.LAST_NAME))).hasValue("Brown");
    // The entity name joins the non-blank scalars with spaces, skipping the blank middle name.
    assertThat(applicantDataAfter.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME)))
        .hasValue("Sarah Brown");
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath))
        .containsExactly("Sarah Brown");
  }

  @Test
  public void stageAndUpdateIfValid_enumeratorWithInitialQuestionNotOnBlock_savesEntityNames() {
    // With the enumerator improvements flag off, adding a list set to a program doesn't add its
    // initial question to the block.
    QuestionDefinition enumeratorDefinition =
        testQuestionBank.enumeratorWithInitialQuestion(QuestionType.NAME).getQuestionDefinition();
    createProgram(enumeratorDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorDefinition.getQuestionPathSegment());

    stageEnumeratorUpdates(
        programDefinition,
        applicant,
        "1",
        ImmutableMap.of(enumeratorPath.atIndex(0).toString(), "Sarah"));

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath)).containsExactly("Sarah");
  }

  /** Looks up the definition of the initial question linked to the given enumerator question. */
  private QuestionDefinition initialQuestionDefinition(QuestionDefinition enumeratorDefinition) {
    long initialQuestionId = enumeratorDefinition.getEnumeratorInitialQuestionId().orElseThrow();
    return questionService
        .getReadOnlyQuestionServiceSync()
        .getQuestionDefinition(initialQuestionId);
  }

  @Test
  public void stageAndUpdateIfValid_dateInitialQuestion_storesTypedDateAndDerivesName() {
    // The memorable-date UI submits separate year/month/day fields, which the controller
    // consolidates
    // into the single date scalar before staging.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.DATE,
            ImmutableMap.of(Scalar.YEAR, "2020", Scalar.MONTH, "1", Scalar.DAY, "15"));

    // Stored as a typed date (readable by readDate), not the raw "2020-01-15" string.
    assertThat(staged.applicantData().readDate(staged.initialQuestionPath().join(Scalar.DATE)))
        .hasValue(LocalDate.of(2020, 1, 15));
    // The entity name is the formatted answer, not blank.
    assertThat(staged.entityName()).hasValue("01/15/2020");
  }

  @Test
  public void stageAndUpdateIfValid_numberInitialQuestion_storesTypedLongAndDerivesName() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(QuestionType.NUMBER, ImmutableMap.of(Scalar.NUMBER, "5"));

    assertThat(staged.applicantData().readLong(staged.initialQuestionPath().join(Scalar.NUMBER)))
        .hasValue(5L);
    assertThat(staged.entityName()).hasValue("5");
  }

  @Test
  public void stageAndUpdateIfValid_currencyInitialQuestion_storesCentsAndDerivesName() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.CURRENCY, ImmutableMap.of(Scalar.CURRENCY_CENTS, "100.50"));

    // Stored as cents (10050), not the raw "100.50" dollar string.
    assertThat(
            staged
                .applicantData()
                .readLong(staged.initialQuestionPath().join(Scalar.CURRENCY_CENTS)))
        .hasValue(10050L);
    assertThat(staged.entityName()).hasValue("100.50");
  }

  @Test
  public void stageAndUpdateIfValid_phoneInitialQuestion_storesDigitsAndDerivesName() {
    // Only the phone number is submitted; the controller derives the country code before staging.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.PHONE, ImmutableMap.of(Scalar.PHONE_NUMBER, "(253) 867-5309"));

    // Stored stripped to digits, not the raw "(253) 867-5309" string.
    assertThat(
            staged
                .applicantData()
                .readString(staged.initialQuestionPath().join(Scalar.PHONE_NUMBER)))
        .hasValue("2538675309");
    // The country code is derived and stored.
    assertThat(
            staged
                .applicantData()
                .readString(staged.initialQuestionPath().join(Scalar.COUNTRY_CODE)))
        .hasValue("US");
    // The entity name is the phone number formatted for display.
    assertThat(staged.entityName()).hasValue("+1 253-867-5309");
  }

  @Test
  public void stageAndUpdateIfValid_idInitialQuestion_storesValueAndDerivesName() {
    // ID questions only accept digits, so the derived entity name is the numeric id.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(QuestionType.ID, ImmutableMap.of(Scalar.ID, "12345"));

    assertThat(staged.applicantData().readString(staged.initialQuestionPath().join(Scalar.ID)))
        .hasValue("12345");
    assertThat(staged.entityName()).hasValue("12345");
  }

  @Test
  public void stageAndUpdateIfValid_emailInitialQuestion_storesValueAndDerivesName() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.EMAIL, ImmutableMap.of(Scalar.EMAIL, "resident@example.com"));

    assertThat(staged.applicantData().readString(staged.initialQuestionPath().join(Scalar.EMAIL)))
        .hasValue("resident@example.com");
    assertThat(staged.entityName()).hasValue("resident@example.com");
  }

  @Test
  public void stageAndUpdateIfValid_addressInitialQuestion_storesFieldsAndDerivesName() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.ADDRESS,
            ImmutableMap.of(
                Scalar.STREET, "123 Main St",
                Scalar.CITY, "Seattle",
                Scalar.STATE, "WA",
                Scalar.ZIP, "98101"));

    assertThat(staged.applicantData().readString(staged.initialQuestionPath().join(Scalar.STREET)))
        .hasValue("123 Main St");
    // The entity name is the address formatted for display across lines.
    assertThat(staged.entityName()).hasValue("123 Main St\nSeattle, WA 98101");
  }

  @Test
  public void stageAndUpdateIfValid_dropdownInitialQuestion_storesSelectionAndDerivesName() {
    // The submitted selection is the option id; the entity name is the selected option's text.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(QuestionType.DROPDOWN, ImmutableMap.of(Scalar.SELECTION, "1"));

    assertThat(staged.applicantData().readLong(staged.initialQuestionPath().join(Scalar.SELECTION)))
        .hasValue(1L);
    assertThat(staged.entityName()).hasValue("Option One");
  }

  @Test
  public void stageAndUpdateIfValid_radioButtonInitialQuestion_storesSelectionAndDerivesName() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.RADIO_BUTTON, ImmutableMap.of(Scalar.SELECTION, "2"));

    assertThat(staged.applicantData().readLong(staged.initialQuestionPath().join(Scalar.SELECTION)))
        .hasValue(2L);
    assertThat(staged.entityName()).hasValue("Option Two");
  }

  @Test
  public void stageAndUpdateIfValid_initialQuestionAllFieldsEmpty_blockHasGroupRequiredError() {
    // A fully empty required entry behaves like a standalone required name question: a single
    // top-level "required" error at the question path.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.NAME, ImmutableMap.of(Scalar.FIRST_NAME, "", Scalar.LAST_NAME, ""));

    assertThat(staged.block().hasErrors()).isTrue();
    assertThat(
            staged
                .initialQuestion()
                .getQuestion()
                .getValidationErrors()
                .get(staged.initialQuestionPath()))
        .anyMatch(ValidationErrorMessage::isRequiredError);
  }

  @Test
  public void
      stageAndUpdateIfValid_radioInitialQuestionNothingSelected_keepsEntityWithRequiredError() {
    // An unselected radio group submits no field, so only the row's marker is sent. The entity
    // should still be created so the row stays on the screen with its error.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(QuestionType.RADIO_BUTTON, ImmutableMap.of());

    assertThat(staged.block().getContextualizedInitialQuestions()).hasSize(1);
    assertThat(staged.block().hasErrors()).isTrue();
    assertThat(
            staged
                .initialQuestion()
                .getQuestion()
                .getValidationErrors()
                .get(staged.initialQuestionPath()))
        .anyMatch(ValidationErrorMessage::isRequiredError);
  }

  @Test
  public void
      stageAndUpdateIfValid_dateInitialQuestionAllFieldsEmpty_keepsEntityWithRequiredError() {
    // Date cleanup drops a fully empty date, so only the row's marker is left. The entity should
    // still be created so the row stays on the screen with its error.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.DATE, ImmutableMap.of(Scalar.YEAR, "", Scalar.MONTH, "", Scalar.DAY, ""));

    assertThat(staged.block().getContextualizedInitialQuestions()).hasSize(1);
    assertThat(staged.block().hasErrors()).isTrue();
    assertThat(
            staged
                .initialQuestion()
                .getQuestion()
                .getValidationErrors()
                .get(staged.initialQuestionPath()))
        .anyMatch(ValidationErrorMessage::isRequiredError);
  }

  @Test
  public void stageAndUpdateIfValid_initialQuestionMissingOneRequiredField_blockHasFieldError() {
    // Only the last name is missing, so (like a standalone name question) a field-specific error
    // attaches to the last-name path and there is no top-level "required" error.
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.NAME, ImmutableMap.of(Scalar.FIRST_NAME, "Sarah", Scalar.LAST_NAME, ""));

    assertThat(staged.block().hasErrors()).isTrue();
    ImmutableMap<Path, ImmutableSet<ValidationErrorMessage>> errors =
        staged.initialQuestion().getQuestion().getValidationErrors();
    assertThat(errors.get(staged.initialQuestionPath().join(Scalar.LAST_NAME)))
        .contains(
            ValidationErrorMessage.create(
                MessageKey.NAME_VALIDATION_LAST_REQUIRED_FOR_LIST_ITEM, "household member", 1));
    // A partially answered entry has no top-level "required" error.
    assertThat(errors).doesNotContainKey(staged.initialQuestionPath());
  }

  @Test
  public void stageAndUpdateIfValid_initialQuestionFullyAnswered_blockHasNoErrors() {
    StagedInitialQuestion staged =
        stageInitialQuestionAnswer(
            QuestionType.NAME,
            ImmutableMap.of(Scalar.FIRST_NAME, "Sarah", Scalar.LAST_NAME, "Brown"));

    assertThat(staged.block().hasErrors()).isFalse();
    assertThat(staged.initialQuestion().getQuestion().getValidationErrors()).isEmpty();
  }

  /** The saved applicant data and key paths after staging a one-entity initial-question answer. */
  private record StagedInitialQuestion(
      ApplicantData applicantData, Path enumeratorPath, Path initialQuestionPath, Block block) {
    Optional<String> entityName() {
      return applicantData.readString(enumeratorPath.atIndex(0).join(Scalar.ENTITY_NAME));
    }

    /** The contextualized initial question for the single entity (index 0) after staging. */
    ApplicantQuestion initialQuestion() {
      return block.createContextualizedInitialQuestion(0).orElseThrow();
    }
  }

  /**
   * Builds a program whose enumerator has an initial question of the given type, submits the given
   * field values for a single entity (index 0) through the same form-data preprocessing the
   * controller runs (date and phone cleanup) and then staging, and returns the saved data plus the
   * entity's paths.
   */
  private StagedInitialQuestion stageInitialQuestionAnswer(
      QuestionType initialQuestionType, ImmutableMap<Scalar, String> fieldValues) {
    QuestionDefinition enumeratorDefinition =
        testQuestionBank.enumeratorWithInitialQuestion(initialQuestionType).getQuestionDefinition();
    QuestionDefinition initialQuestionDefinition = initialQuestionDefinition(enumeratorDefinition);
    createProgram(enumeratorDefinition, initialQuestionDefinition);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorDefinition.getQuestionPathSegment());
    // Base path of the first entity's initial-question answer; each scalar field is joined onto it.
    // E.g. for a name initial question on an applicant.household_members[] enumerator, this is
    // applicant.household_members[0].member_name, and first_name/last_name hang off it.
    Path initialQuestionPath =
        enumeratorPath.atIndex(0).join(initialQuestionDefinition.getQuestionPathSegment());
    // Every entity row also submits a blank row marker, as the form does.
    ImmutableMap<String, String> formData =
        ImmutableMap.<String, String>builder()
            .put(enumeratorPath.atIndex(0).join(RepeatedEntity.ENTITY_ROW_MARKER).toString(), "")
            .putAll(
                fieldValues.entrySet().stream()
                    .collect(
                        ImmutableMap.toImmutableMap(
                            entry -> initialQuestionPath.join(entry.getKey()).toString(),
                            entry -> entry.getValue())))
            .build();

    // Run the controller's form-data preprocessing (memorable-date consolidation, phone country
    // code) so these are exercised for the initial question before staging.
    Block block =
        subject
            .getReadOnlyApplicantProgramService(
                applicant.id, programDefinition.id(), /* enumeratorImprovementsEnabled= */ true)
            .toCompletableFuture()
            .join()
            .getActiveBlock("1")
            .orElseThrow();
    ImmutableMap<String, String> cleanedUpdates =
        subject
            .cleanDateQuestions(programDefinition.id(), Optional.of(block), "1", formData)
            .thenCompose(
                dateCleaned ->
                    subject.setPhoneCountryCode(
                        programDefinition.id(), Optional.of(block), "1", dateCleaned))
            .toCompletableFuture()
            .join();

    // On a validation error, stageAndUpdateIfValid keeps the staged changes in memory and does not
    // save them to the database. Those changes live in the service it returns, so the post-staging
    // block must come from that returned service rather than a database re-read.
    ReadOnlyApplicantProgramService postStagingService =
        subject
            .stageAndUpdateIfValid(
                applicant.id,
                programDefinition.id(),
                "1",
                cleanedUpdates,
                false,
                false,
                /* apiBridgeEnabled= */ false,
                /* enumeratorImprovementsEnabled= */ true)
            .toCompletableFuture()
            .join();
    Block postStagingBlock = postStagingService.getActiveBlock("1").orElseThrow();

    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    return new StagedInitialQuestion(
        applicantData, enumeratorPath, initialQuestionPath, postStagingBlock);
  }

  @Test
  public void stageAndUpdateIfValid_enumeratorNotAnswered_stillWritesPathToApplicantData() {
    QuestionDefinition enumeratorQuestionDefinition =
        testQuestionBank.enumeratorApplicantHouseholdMembers().getQuestionDefinition();

    // We make the question optional since it's not valid to stage empty updates
    createProgramWithOptionalQuestion(enumeratorQuestionDefinition);

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorQuestionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates = ImmutableMap.of();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    assertThat(applicantDataAfter.hasPath(enumeratorPath.withoutArrayReference())).isTrue();
    assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath)).isEmpty();
  }

  @Test
  public void stageAndUpdateIfValid_hasApplicantNotFoundException() {
    ImmutableMap<String, String> updates = ImmutableMap.of();
    long badApplicantId = 1L;

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        badApplicantId,
                        programDefinition.id(),
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ApplicantNotFoundException.class)
        .withMessageContaining("Applicant not found for ID 1");
  }

  @Test
  public void stageAndUpdateIfValid_hasProgramNotFoundException() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ImmutableMap<String, String> updates = ImmutableMap.of();
    long badProgramId = programDefinition.id() + 1000L;

    Throwable thrown =
        catchThrowable(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        badProgramId,
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join());

    assertThat(thrown).isInstanceOf(CompletionException.class);
    assertThat(thrown).hasRootCauseInstanceOf(ProgramNotFoundException.class);
  }

  @Test
  public void stageAndUpdateIfValid_hasProgramBlockNotFoundException() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ImmutableMap<String, String> updates = ImmutableMap.of();
    String badBlockId = "100";

    Throwable thrown =
        catchThrowable(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        badBlockId,
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join());

    assertThat(thrown).isInstanceOf(CompletionException.class);
    assertThat(thrown).hasCauseInstanceOf(ProgramBlockNotFoundException.class);
  }

  @Test
  public void stageAndUpdateIfValid_hasPathNotInBlockException() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            Path.create("applicant.name.first").toString(), "Alice",
            Path.create("this.is.not.in.block").toString(), "Doe");

    Throwable thrown =
        catchThrowable(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join());

    assertThat(thrown).isInstanceOf(CompletionException.class);
    assertThat(thrown).hasCauseInstanceOf(PathNotInBlockException.class);
  }

  @Test
  public void stageAndUpdateIfValid_hasIllegalArgumentExceptionForReservedMetadataScalarKeys() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    String reservedScalar = Path.create("applicant.name").join(Scalar.UPDATED_AT).toString();
    ImmutableMap<String, String> updates = ImmutableMap.of(reservedScalar, "12345");

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(IllegalArgumentException.class)
        .withMessageContaining("Path contained reserved scalar key");
  }

  @Test
  public void
      stageAndUpdateIfValid_withIllegalArrayElement_hasIllegalArgumentExceptionForReservedMetadataScalarKeys() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    String reservedScalar =
        Path.create("applicant.name")
            .join(Scalar.UPDATED_AT)
            .asArrayElement()
            .atIndex(0)
            .toString();
    ImmutableMap<String, String> updates = ImmutableMap.of(reservedScalar, "12345");

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(IllegalArgumentException.class)
        .withMessageContaining("Path contained reserved scalar key");
  }

  @Test
  public void stageAndUpdateIfValid_pathEndingInReservedScoreKey_isRejected() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ImmutableMap<String, String> updates =
        ImmutableMap.of(
            "applicant.color.score", "9999",
            "applicant.toppings.scores[0]", "9999",
            "total_score", "9999");

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        "1",
                        updates,
                        false,
                        false,
                        /* apiBridgeEnabled= */ false,
                        /* enumeratorImprovementsEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(IllegalArgumentException.class)
        .withMessageContaining("Path contained reserved score key");
  }

  @Test
  public void isReservedAddressDerivedUpdate_rejectsNonEmptyDerivedScalarWrites() {
    Path address = Path.create("applicant.applicant_address");

    assertThat(
            ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.LATITUDE), "100.0"))
        .isTrue();
    assertThat(ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.LONGITUDE), "1"))
        .isTrue();
    assertThat(
            ApplicantService.isReservedAddressDerivedUpdate(
                address.join(Scalar.WELL_KNOWN_ID), "1"))
        .isTrue();
    assertThat(ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.CORRECTED), "x"))
        .isTrue();
    // Whitespace is not the empty value the update flow uses to clear a scalar.
    assertThat(ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.LATITUDE), " "))
        .isTrue();
  }

  @Test
  public void isReservedAddressDerivedUpdate_allowsEmptyValuesEntityPathsAndOrdinaryScalars() {
    Path address = Path.create("applicant.applicant_address");

    assertThat(ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.LATITUDE), ""))
        .isFalse();
    assertThat(ApplicantService.isReservedAddressDerivedUpdate(address.join(Scalar.CORRECTED), ""))
        .isFalse();
    // Enumerator entities addressed directly, e.g. an enumerator named "latitude".
    assertThat(
            ApplicantService.isReservedAddressDerivedUpdate(
                Path.create("applicant.latitude[0]"), "x"))
        .isFalse();
    assertThat(
            ApplicantService.isReservedAddressDerivedUpdate(
                address.join(Scalar.STREET), "1 Main St"))
        .isFalse();
  }

  @Test
  public void isReservedScoreUpdatePath_rejectsScoreKeyWrites() {
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("total_score"))).isTrue();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("total_score[0]"))).isTrue();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.color.score")))
        .isTrue();
    assertThat(
            ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.toppings.scores[0]")))
        .isTrue();
    assertThat(
            ApplicantService.isReservedScoreUpdatePath(
                Path.create("applicant.household[0].toppings.scores[1]")))
        .isTrue();
  }

  @Test
  public void isReservedScoreUpdatePath_allowsEnumeratorEntityAndOrdinaryPaths() {
    // Enumerator entity updates address the question's array element directly; the service
    // appends entity_name later.
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.score[0]")))
        .isFalse();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.scores[2]")))
        .isFalse();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.total_score[0]")))
        .isFalse();
    assertThat(
            ApplicantService.isReservedScoreUpdatePath(
                Path.create("applicant.household[0].score[1]")))
        .isFalse();
    // Scalars of questions named like a score key, and ordinary answers.
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.score.text")))
        .isFalse();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.create("applicant.color.selection")))
        .isFalse();
    assertThat(ApplicantService.isReservedScoreUpdatePath(Path.empty())).isFalse();
  }

  @Test
  public void stageAndUpdateIfValid_enumeratorNamedLikeScoreKey_addsAndRenamesEntities() {
    for (String adminName : ImmutableList.of("score", "scores", "total score")) {
      QuestionDefinition enumerator = createEnumeratorQuestion(adminName);
      ProgramDefinition progDef =
          ProgramBuilder.newDraftProgram("enumerator " + adminName, "desc")
              .withBlock()
              .withRequiredQuestionDefinition(enumerator)
              .buildDefinition();
      versionRepository.publishNewSynchronizedVersion();
      ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
      Path enumeratorPath = ApplicantData.APPLICANT_PATH.join(enumerator.getQuestionPathSegment());

      stageEnumeratorUpdates(
          progDef, applicant, "1", ImmutableMap.of(enumeratorPath.atIndex(0).toString(), "Alice"));
      stageEnumeratorUpdates(
          progDef,
          applicant,
          "1",
          ImmutableMap.of(
              enumeratorPath.atIndex(0).toString(), "Alicia",
              enumeratorPath.atIndex(1).toString(), "Bob"));

      ApplicantData applicantDataAfter =
          accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
      assertThat(applicantDataAfter.readRepeatedEntities(enumeratorPath))
          .as(adminName)
          .containsExactly("Alicia", "Bob");
    }
  }

  private QuestionDefinition createEnumeratorQuestion(String adminName) {
    return questionService
        .create(
            new EnumeratorQuestionDefinition(
                QuestionDefinitionConfig.builder()
                    .setName(adminName)
                    .setDescription("description")
                    .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                    .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                    .build(),
                LocalizedStrings.empty()))
        .getResult();
  }

  private void stageEnumeratorUpdates(
      ProgramDefinition progDef,
      ApplicantModel applicant,
      String blockId,
      ImmutableMap<String, String> updates) {
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            progDef.id(),
            blockId,
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
  }

  @Test
  public void createApplicant_createsANewApplicant() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    assertThat(applicant.id).isNotNull();
  }

  @Test
  public void createApplicant_ApplicantTime() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Instant t = Instant.now();

    assertThat(applicant.getWhenCreated()).isNotNull();
    assertThat(applicant.getWhenCreated()).isBefore(t);
  }

  @Test
  public void getReadOnlyApplicantService_getsReadOnlyApplicantServiceForTheApplicantAndProgram() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    ReadOnlyApplicantProgramService roApplicantProgramService =
        subject
            .getReadOnlyApplicantProgramService(
                applicant.id, programDefinition.id(), /* enumeratorImprovementsEnabled= */ false)
            .toCompletableFuture()
            .join();

    assertThat(roApplicantProgramService).isInstanceOf(ReadOnlyApplicantProgramService.class);
  }

  @Test
  public void submitApplication_returnsSavedApplication() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    sqlStatementsSinceLastCount();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    // Guards against query count regressions when an applicant submits an application.
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withReadsAndWrites(23, 1));

    assertThat(application.getApplicant()).isEqualTo(applicant);
    assertThat(application.getProgram().id).isEqualTo(programDefinition.id());
    assertThat(application.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
    assertThat(application.getApplicantData().asJsonString()).contains("Alice", "Doe");
  }

  @Test
  public void submitApplication_savesTiEmailAsSubmitterEmail() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    assertThat(application.getSubmitterEmail()).isPresent();
    assertThat(application.getSubmitterEmail().get()).isEqualTo("ti@tis.com");
  }

  @Test
  public void
      submitApplication_whenTiIsSubmittingForThemsleves_doesNotSaveTiEmailAsSubmitterEmail() {
    subject
        .stageAndUpdateIfValid(
            tiApplicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                tiApplicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    assertThat(application.getSubmitterEmail()).isEmpty();
  }

  @Test
  public void submitApplication_emailSentToGuestApplicantWhoAnsweredPaiEmailQuestion() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    EmailQuestionDefinition emailQuestion =
        (EmailQuestionDefinition)
            questionService
                .create(
                    new EmailQuestionDefinition(
                        QuestionDefinitionConfig.builder()
                            .setName("emailplz")
                            .setDescription("Email plz")
                            .setQuestionText(LocalizedStrings.of(Locale.US, "Give email plz"))
                            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "Email!"))
                            .setPrimaryApplicantInfoTags(
                                ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_EMAIL))
                            .build()))
                .getResult();

    ProgramDefinition progDef =
        ProgramBuilder.newDraftProgram("Email program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(emailQuestion))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();
    StatusDefinitions.Status status =
        APPROVED_STATUS.toBuilder().setDefaultStatus(Optional.of(true)).build();
    repo.createOrUpdateStatusDefinitions(
        progDef.adminName(), new StatusDefinitions(ImmutableList.of(status)));

    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(
                Path.create("applicant.emailplz").join(Scalar.EMAIL).toString(),
                "picard@starfleet.com")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            progDef.id(),
            "1",
            updates,
            /* addressServiceAreaValidationEnabled= */ false,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                progDef.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    assertThat(application.getEligibilityDetermination())
        .isEqualTo(EligibilityDetermination.NO_ELIGIBILITY_CRITERIA);
    Messages messages = getMessages(Locale.US);
    String programName = progDef.adminName();
    Mockito.verify(emailSendClient)
        .send(
            "picard@starfleet.com",
            messages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName),
            String.format(
                "%s\n%s",
                APPROVED_STATUS.localizedEmailBodyText().get().getOrDefault(Locale.US),
                messages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl)));
  }

  @Test
  public void submitApplication_savesCompletedOrBlankPrimaryApplicantInfoAnswers() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Add PAI questions
    NameQuestionDefinition nameQuestion =
        (NameQuestionDefinition)
            questionService
                .create(
                    new NameQuestionDefinition(
                        QuestionDefinitionConfig.builder()
                            .setName("nameplz")
                            .setDescription("Name plz")
                            .setQuestionText(LocalizedStrings.of(Locale.US, "Give name plz"))
                            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "Name!"))
                            .setPrimaryApplicantInfoTags(
                                ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_NAME))
                            .build()))
                .getResult();

    DateQuestionDefinition dateQuestion =
        (DateQuestionDefinition)
            questionService
                .create(
                    new DateQuestionDefinition(
                        QuestionDefinitionConfig.builder()
                            .setName("dateplz")
                            .setDescription("Date plz")
                            .setQuestionText(LocalizedStrings.of(Locale.US, "Give date plz"))
                            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "Date!"))
                            .setPrimaryApplicantInfoTags(
                                ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_DOB))
                            .build()))
                .getResult();

    EmailQuestionDefinition emailQuestion =
        (EmailQuestionDefinition)
            questionService
                .create(
                    new EmailQuestionDefinition(
                        QuestionDefinitionConfig.builder()
                            .setName("emailplz")
                            .setDescription("Email plz")
                            .setQuestionText(LocalizedStrings.of(Locale.US, "Give email plz"))
                            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "Email!"))
                            .setPrimaryApplicantInfoTags(
                                ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_EMAIL))
                            .build()))
                .getResult();

    PhoneQuestionDefinition phoneQuestion =
        (PhoneQuestionDefinition)
            questionService
                .create(
                    new PhoneQuestionDefinition(
                        QuestionDefinitionConfig.builder()
                            .setName("phoneplz")
                            .setDescription("Phone plz")
                            .setQuestionText(LocalizedStrings.of(Locale.US, "Give phone plz"))
                            .setQuestionHelpText(LocalizedStrings.of(Locale.US, "Phone!"))
                            .setPrimaryApplicantInfoTags(
                                ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_PHONE))
                            .build()))
                .getResult();

    // Build program with optional PAI questions
    ProgramDefinition progDef =
        ProgramBuilder.newDraftProgram("PAI program", "desc")
            .withBlock()
            .withOptionalQuestion(nameQuestion)
            .withOptionalQuestion(dateQuestion)
            .withOptionalQuestion(emailQuestion)
            .withOptionalQuestion(phoneQuestion)
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();

    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(Path.create("applicant.nameplz").join(Scalar.FIRST_NAME).toString(), "Jean")
            .put(Path.create("applicant.nameplz").join(Scalar.MIDDLE_NAME).toString(), "Luc")
            .put(Path.create("applicant.nameplz").join(Scalar.LAST_NAME).toString(), "Picard")
            .put(Path.create("applicant.nameplz").join(Scalar.NAME_SUFFIX).toString(), "Sr.")
            .put(Path.create("applicant.dateplz").join(Scalar.DATE).toString(), "1999-01-07")
            .put(
                Path.create("applicant.emailplz").join(Scalar.EMAIL).toString(),
                "picard@starfleet.com")
            .put(
                Path.create("applicant.phoneplz").join(Scalar.PHONE_NUMBER).toString(),
                "5032161111")
            .put(Path.create("applicant.phoneplz").join(Scalar.COUNTRY_CODE).toString(), "US")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            progDef.id(),
            "1",
            updates,
            /* addressServiceAreaValidationEnabled= */ false,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                progDef.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    applicant.refresh();
    // All values from questions should be saved to the PAI columns in the db
    assertThat(application.getApplicant()).isEqualTo(applicant);
    assertThat(application.getProgram().id).isEqualTo(progDef.id());
    assertThat(application.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
    assertThat(applicant.getFirstName().get()).isEqualTo("Jean");
    assertThat(applicant.getMiddleName().get()).isEqualTo("Luc");
    assertThat(applicant.getLastName().get()).isEqualTo("Picard");
    assertThat(applicant.getSuffix().get()).isEqualTo("Sr.");
    assertThat(applicant.getDateOfBirth().get()).isEqualTo("1999-01-07");
    assertThat(applicant.getEmailAddress().get()).isEqualTo("picard@starfleet.com");
    assertThat(applicant.getPhoneNumber().get()).isEqualTo("5032161111");
    assertThat(applicant.getCountryCode().get()).isEqualTo("US");

    // Create a new applicant who will leave all the questions blank
    ApplicantModel blankApplicant = subject.createApplicant().toCompletableFuture().join();
    blankApplicant.setAccount(resourceCreator.insertAccount());
    blankApplicant.save();

    ImmutableMap<String, String> blankUpdates =
        ImmutableMap.<String, String>builder()
            .put(Path.create("applicant.nameplz").join(Scalar.FIRST_NAME).toString(), "")
            .put(Path.create("applicant.nameplz").join(Scalar.LAST_NAME).toString(), "")
            .put(Path.create("applicant.dateplz").join(Scalar.DATE).toString(), "")
            .put(Path.create("applicant.emailplz").join(Scalar.EMAIL).toString(), "")
            .put(Path.create("applicant.phoneplz").join(Scalar.PHONE_NUMBER).toString(), "")
            .build();

    subject
        .stageAndUpdateIfValid(
            blankApplicant.id,
            progDef.id(),
            "1",
            blankUpdates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    subject
        .submitApplication(
            blankApplicant.id,
            progDef.id(),
            trustedIntermediaryProfile,
            fakeRequest(),
            /* answerOptionScoringEnabled= */ false)
        .toCompletableFuture()
        .join();

    blankApplicant.refresh();
    // All saved PAI values should be null/empty
    assertThat(blankApplicant.getFirstName()).isEmpty();
    assertThat(blankApplicant.getMiddleName()).isEmpty();
    assertThat(blankApplicant.getLastName()).isEmpty();
    assertThat(blankApplicant.getSuffix()).isEmpty();
    assertThat(blankApplicant.getDateOfBirth()).isEmpty();
    assertThat(blankApplicant.getEmailAddress()).isEmpty();
    assertThat(blankApplicant.getPhoneNumber()).isEmpty();
    assertThat(blankApplicant.getCountryCode()).isEmpty();
  }

  @Test
  public void submitApplication_addsProgramToStoredFileAcls() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    var fileKey = "test-file-key";

    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(
                Path.create("applicant.fileupload")
                    .join(Scalar.FILE_KEY_LIST + Path.ARRAY_SUFFIX)
                    .atIndex(0)
                    .toString(),
                fileKey)
            .build();

    var fileUploadQuestion =
        questionService
            .create(
                new FileUploadQuestionDefinition(
                    QuestionDefinitionConfig.builder()
                        .setName("fileupload")
                        .setDescription("description")
                        .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                        .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                        .build()))
            .getResult();

    // Publish version and fetch results
    versionRepository.publishNewSynchronizedVersion();

    ProgramModel firstProgram =
        ProgramBuilder.newActiveProgram("first test program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(fileUploadQuestion))
            .build();
    firstProgram.save();

    ProgramModel secondProgram =
        ProgramBuilder.newActiveProgram("second test program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(fileUploadQuestion))
            .build();
    secondProgram.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            firstProgram.id,
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    var storedFile = new StoredFileModel().setName(fileKey);
    // The real upload callback records the uploader in applicantReadAcls at creation
    // (getOrMakeFileRecord); submission only expands program ACLs for files the
    // applicant can read.
    storedFile.getAcls().addApplicantToReaders(applicant.id);
    storedFile.save();

    Request request = fakeRequest();
    subject
        .submitApplication(
            applicant.id,
            firstProgram.id,
            trustedIntermediaryProfile,
            request,
            /* answerOptionScoringEnabled= */ false)
        .toCompletableFuture()
        .join();

    storedFile.refresh();
    assertThat(storedFile.getAcls().getProgramReadAcls())
        .containsOnly(firstProgram.getProgramDefinition().adminName());

    subject
        .submitApplication(
            applicant.id,
            secondProgram.id,
            trustedIntermediaryProfile,
            request,
            /* answerOptionScoringEnabled= */ false)
        .toCompletableFuture()
        .join();

    storedFile.refresh();
    assertThat(storedFile.getAcls().getProgramReadAcls())
        .containsOnly(
            firstProgram.getProgramDefinition().adminName(),
            secondProgram.getProgramDefinition().adminName());
  }

  @Test
  public void submitApplication_foreignFileKey_doesNotGrantUnrelatedProgramReadAccess() {
    // An applicant who references another applicant's exact StoredFile key must not cause an
    // unrelated program (or its admins) to gain read access to that file at submission.

    // Victim owns a stored file.
    ApplicantModel victim = subject.createApplicant().toCompletableFuture().join();
    victim.setAccount(resourceCreator.insertAccount());
    victim.save();
    var victimFileKey = "victim-file-key";
    var victimFile = new StoredFileModel().setName(victimFileKey);
    victimFile.getAcls().addApplicantToReaders(victim.id);
    victimFile.save();

    // Attacker is a different applicant.
    ApplicantModel attacker = subject.createApplicant().toCompletableFuture().join();
    attacker.setAccount(resourceCreator.insertAccount());
    attacker.save();

    var fileUploadQuestion =
        questionService
            .create(
                new FileUploadQuestionDefinition(
                    QuestionDefinitionConfig.builder()
                        .setName("fileupload")
                        .setDescription("description")
                        .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                        .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                        .build()))
            .getResult();
    versionRepository.publishNewSynchronizedVersion();

    ProgramModel programB =
        ProgramBuilder.newActiveProgram("attacker destination program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(fileUploadQuestion))
            .build();
    programB.save();

    // A program admin for the unrelated destination program.
    AccountModel programBAdmin = resourceCreator.insertAccount();
    programBAdmin.addAdministeredProgram(programB.getProgramDefinition());
    programBAdmin.save();

    // Preconditions: program B is absent from the victim file's ACL and its admin cannot read it.
    victimFile.refresh();
    assertThat(victimFile.getAcls().getProgramReadAcls()).isEmpty();
    assertThat(victimFile.getAcls().hasProgramReadPermission(programBAdmin)).isFalse();

    // Attacker stages a file-upload answer referencing the victim's exact file key.
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(
                Path.create("applicant.fileupload")
                    .join(Scalar.FILE_KEY_LIST + Path.ARRAY_SUFFIX)
                    .atIndex(0)
                    .toString(),
                victimFileKey)
            .build();
    subject
        .stageAndUpdateIfValid(
            attacker.id,
            programB.id,
            "1",
            updates,
            /* addressServiceAreaValidationEnabled= */ false,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    // Attacker submits to program B.
    subject
        .submitApplication(
            attacker.id,
            programB.id,
            trustedIntermediaryProfile,
            fakeRequest(),
            /* answerOptionScoringEnabled= */ false)
        .toCompletableFuture()
        .join();

    // The foreign reference must not delegate the victim's file to the unrelated program.
    victimFile.refresh();
    assertThat(victimFile.getAcls().getProgramReadAcls())
        .doesNotContain(programB.getProgramDefinition().adminName());
    assertThat(victimFile.getAcls().hasProgramReadPermission(programBAdmin)).isFalse();
    assertThat(victimFile.getAcls().hasApplicantReadPermission(attacker.id)).isFalse();
  }

  @Test
  public void submitApplication_obsoletesOldApplication() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    Request request = fakeRequest();
    ApplicationModel oldApplication =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates("Bob", "Elisa"),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel newApplication =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    oldApplication.refresh();
    assertThat(oldApplication.getApplicant()).isEqualTo(applicant);
    assertThat(oldApplication.getProgram().id).isEqualTo(programDefinition.id());
    assertThat(oldApplication.getLifecycleStage()).isEqualTo(LifecycleStage.OBSOLETE);
    assertThat(oldApplication.getApplicantData().asJsonString()).contains("Alice", "Doe");

    assertThat(newApplication.getApplicant()).isEqualTo(applicant);
    assertThat(newApplication.getProgram().id).isEqualTo(programDefinition.id());
    assertThat(newApplication.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
    assertThat(newApplication.getApplicantData().asJsonString()).contains("Bob", "Elisa");
  }

  @Test
  public void submitApplication_setsStatusToDefault() {
    StatusDefinitions.Status status =
        APPROVED_STATUS.toBuilder().setDefaultStatus(Optional.of(true)).build();
    createProgramWithStatusDefinitions(new StatusDefinitions(ImmutableList.of(status)));

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    assertThat(application.getLatestStatus().get()).isEqualTo("Approved");
    assertThat(application.getApplicationEvents().size()).isEqualTo(1);
    ApplicationEventModel event = application.getApplicationEvents().get(0);
    assertThat(event.getEventType().name()).isEqualTo("STATUS_CHANGE");
    assertThat(event.getDetails().statusEvent()).isNotEmpty();
    assertThat(event.getDetails().statusEvent().get().statusText()).isEqualTo("Approved");
    assertThat(event.getDetails().statusEvent().get().emailSent()).isEqualTo(true);
  }

  @Test
  public void submitApplication_sendsEmailsWithoutDefaultStatus() {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .setNotificationPreferences(
                ImmutableList.of(ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS))
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();

    AccountModel admin = resourceCreator.insertAccountWithEmail("admin@example.com");
    admin.addAdministeredProgram(programDefinition);
    admin.save();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccountWithEmail("user1@example.com"));
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    Messages messages = getMessages(Locale.US);
    String programName = programDefinition.adminName();

    // Program admin email
    Mockito.verify(emailSendClient)
        .send(
            ImmutableList.of("admin@example.com"),
            String.format("New application %d submitted", application.id),
            String.format(
                "Applicant %d submitted a new application %d to program %s.\n"
                    + "View the application at %s.",
                applicant.id,
                application.id,
                programName,
                baseUrl
                    + String.format(
                        "/admin/programs/%d/applications/%d",
                        programDefinition.id(), application.id)));
    // TI email
    Mockito.verify(emailSendClient)
        .send(
            "ti@tis.com",
            messages.at(
                MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_SUBJECT.getKeyName(),
                programName,
                applicant.id),
            String.format(
                "%s\n%s",
                messages.at(
                    MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_BODY.getKeyName(),
                    programName,
                    applicant.id,
                    application.id),
                messages.at(
                    MessageKey.EMAIL_TI_MANAGE_YOUR_CLIENTS.getKeyName(),
                    baseUrl + "/admin/tiDash?page=1")));

    // Applicant email
    Mockito.verify(emailSendClient)
        .send(
            "user1@example.com",
            messages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName),
            String.format(
                "%s\n%s",
                messages.at(
                    MessageKey.EMAIL_APPLICATION_RECEIVED_BODY.getKeyName(),
                    programName,
                    applicant.id,
                    application.id),
                messages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl)));
  }

  @Test
  public void submitApplication_sendsEmailsWithDefaultStatus() {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .setNotificationPreferences(
                ImmutableList.of(ProgramNotificationPreference.EMAIL_PROGRAM_ADMIN_ALL_SUBMISSIONS))
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();

    StatusDefinitions.Status status =
        APPROVED_STATUS.toBuilder().setDefaultStatus(Optional.of(true)).build();
    repo.createOrUpdateStatusDefinitions(
        programDefinition.adminName(), new StatusDefinitions(ImmutableList.of(status)));

    AccountModel admin = resourceCreator.insertAccountWithEmail("admin@example.com");
    admin.addAdministeredProgram(programDefinition);
    admin.save();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccountWithEmail("user1@example.com"));
    applicant.save();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    Messages messages = getMessages(Locale.US);
    String programName = programDefinition.adminName();

    // Program admin email
    Mockito.verify(emailSendClient)
        .send(
            ImmutableList.of("admin@example.com"),
            String.format("New application %d submitted", application.id),
            String.format(
                "Applicant %d submitted a new application %d to program %s.\n"
                    + "View the application at %s.",
                applicant.id,
                application.id,
                programName,
                baseUrl
                    + String.format(
                        "/admin/programs/%d/applications/%d",
                        programDefinition.id(), application.id)));
    // TI email
    Mockito.verify(emailSendClient)
        .send(
            "ti@tis.com",
            messages.at(
                MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_SUBJECT.getKeyName(),
                programName,
                applicant.id),
            String.format(
                "%s\n%s",
                "I'm a US email!",
                messages.at(
                    MessageKey.EMAIL_TI_MANAGE_YOUR_CLIENTS.getKeyName(),
                    baseUrl + "/admin/tiDash?page=1")));

    // Applicant email
    Mockito.verify(emailSendClient)
        .send(
            "user1@example.com",
            messages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName),
            "I'm a US email!\n"
                + messages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl));
  }

  @Test
  public void submitApplication_sendsLocalizedTIEmail() {
    StatusDefinitions.Status status =
        APPROVED_STATUS.toBuilder().setDefaultStatus(Optional.of(true)).build();
    createProgramWithStatusDefinitions(new StatusDefinitions(ImmutableList.of(status)));

    AccountModel tiAccount = resourceCreator.insertAccountWithEmail("ti@example.com");
    ApplicantModel tiApplicant = subject.createApplicant().toCompletableFuture().join();
    tiApplicant.setAccount(tiAccount);
    tiApplicant.getApplicantData().setPreferredLocale(Locale.KOREA);
    tiApplicant.save();
    tiAccount.setApplicants(ImmutableList.of(tiApplicant));
    tiAccount.save();
    Mockito.when(trustedIntermediaryProfile.getAccount())
        .thenReturn(CompletableFuture.completedFuture(tiAccount));

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccountWithEmail("user2@example.com"));
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    Messages koMessages = getMessages(Locale.KOREA);
    Messages enMessages = getMessages(Locale.US);
    String programName = programDefinition.adminName();

    // TI email
    Mockito.verify(emailSendClient)
        .send(
            "ti@example.com",
            koMessages.at(
                MessageKey.EMAIL_TI_APPLICATION_SUBMITTED_SUBJECT.getKeyName(),
                programName,
                applicant.id),
            String.format(
                "%s\n%s",
                "I'm a KOREAN email!",
                koMessages.at(
                    MessageKey.EMAIL_TI_MANAGE_YOUR_CLIENTS.getKeyName(),
                    baseUrl + "/admin/tiDash?page=1")));

    // Applicant email
    Mockito.verify(emailSendClient)
        .send(
            "user2@example.com",
            enMessages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName),
            "I'm a US email!\n"
                + enMessages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl));
  }

  @Test
  public void submitApplication_sendsLocalizedDefaultStatusEmail() {
    StatusDefinitions.Status status =
        APPROVED_STATUS.toBuilder().setDefaultStatus(Optional.of(true)).build();
    createProgramWithStatusDefinitions(new StatusDefinitions(ImmutableList.of(status)));

    CiviFormProfile applicantProfile = Mockito.mock(CiviFormProfile.class);
    AccountModel account = resourceCreator.insertAccountWithEmail("user3@example.com");
    Mockito.when(applicantProfile.isTrustedIntermediary()).thenReturn(false);
    Mockito.when(applicantProfile.getAccount())
        .thenReturn(CompletableFuture.completedFuture(account));

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(account);
    applicant.getApplicantData().setPreferredLocale(Locale.KOREA);
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                applicantProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    Messages messages = getMessages(Locale.KOREA);
    String programName = programDefinition.adminName();

    // Applicant email
    Mockito.verify(emailSendClient)
        .send(
            "user3@example.com",
            messages.at(MessageKey.EMAIL_APPLICATION_RECEIVED_SUBJECT.getKeyName(), programName),
            "I'm a KOREAN email!\n"
                + messages.at(MessageKey.EMAIL_LOGIN_TO_CIVIFORM.getKeyName(), baseUrl));
  }

  @Test
  public void submitApplication_doesNotSendProgramAdminEmailsWhenPreferenceIsNotSet() {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .setNotificationPreferences(ImmutableList.of())
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();

    AccountModel admin = resourceCreator.insertAccountWithEmail("admin@example.com");
    admin.addAdministeredProgram(programDefinition);
    admin.save();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccountWithEmail("user1@example.com"));
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    // Program admin email not sent
    Mockito.verify(emailSendClient, Mockito.times(0))
        .send(eq(ImmutableList.of("admin@example.com")), anyString(), anyString());
  }

  @Test
  public void submitApplication_doesNotChangeStatusWhenNoDefaultStatus() {
    StatusDefinitions.Status status =
        StatusDefinitions.Status.builder()
            .setStatusText("Waiting")
            .setLocalizedStatusText(LocalizedStrings.withDefaultValue("Waiting"))
            .setDefaultStatus(Optional.of(false))
            .build();
    createProgramWithStatusDefinitions(new StatusDefinitions(ImmutableList.of(status)));

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            applicationUpdates(),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    Request request = fakeRequest();
    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();
    application.refresh();

    assertThat(application.getLatestStatus()).isEmpty();
    assertThat(application.getApplicationEvents().size()).isEqualTo(0);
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

  private ProgramDefinition createScoringProgram(
      String name, boolean usesScoring, QuestionDefinition dropdown) {
    return ProgramBuilder.newActiveProgram(name)
        .withUsesScoring(usesScoring)
        .withBlock()
        .withRequiredQuestionDefinition(dropdown)
        .buildDefinition();
  }

  /** Answers the scored dropdown through the service so the answer carries its metadata. */
  private Path answerScoredDropdown(
      ApplicantModel applicant, ProgramDefinition program, QuestionDefinition dropdown) {
    Path questionPath = ApplicantData.APPLICANT_PATH.join(dropdown.getQuestionPathSegment());
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            program.id(),
            "1",
            ImmutableMap.of(questionPath.join(Scalar.SELECTION).toString(), "1"),
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    return questionPath;
  }

  @Test
  public void submitApplication_scoringFlagOff_writesNoScores() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    QuestionDefinition dropdown = saveScoredDropdown("flag off dropdown", 10);
    ProgramDefinition program = createScoringProgram("flag-off", /* usesScoring= */ true, dropdown);
    Path questionPath = answerScoredDropdown(applicant, program, dropdown);

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                program.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    ApplicantData submittedApplicantData = application.getApplicantData();
    assertThat(submittedApplicantData.hasPath(ApplicationScores.TOTAL_SCORE_PATH)).isFalse();
    assertThat(submittedApplicantData.hasPath(ApplicantData.scorePath(questionPath))).isFalse();
  }

  @Test
  public void submitApplication_flagOnButProgramNotScoring_writesNoScores() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    QuestionDefinition dropdown = saveScoredDropdown("program off dropdown", 10);
    ProgramDefinition program =
        createScoringProgram("program-not-scoring", /* usesScoring= */ false, dropdown);
    Path questionPath = answerScoredDropdown(applicant, program, dropdown);

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                program.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ true)
            .toCompletableFuture()
            .join();

    ApplicantData submittedApplicantData = application.getApplicantData();
    assertThat(submittedApplicantData.hasPath(ApplicationScores.TOTAL_SCORE_PATH)).isFalse();
    assertThat(submittedApplicantData.hasPath(ApplicantData.scorePath(questionPath))).isFalse();
  }

  @Test
  public void submitApplication_scoringApplies_writesScoresToApplicationOnly() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    QuestionDefinition dropdown = saveScoredDropdown("applied dropdown", 10.5);
    ProgramDefinition program =
        createScoringProgram("scoring-applied", /* usesScoring= */ true, dropdown);
    Path questionPath = answerScoredDropdown(applicant, program, dropdown);
    String applicantJsonBefore =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData().asJsonString();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                program.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ true)
            .toCompletableFuture()
            .join();

    ApplicantData submittedApplicantData = application.getApplicantData();
    assertThat(submittedApplicantData.readDouble(ApplicationScores.TOTAL_SCORE_PATH))
        .hasValue(10.5);
    assertThat(submittedApplicantData.readDouble(ApplicantData.scorePath(questionPath)))
        .hasValue(10.5);

    // The applicant's own row never carries score metadata.
    String applicantJsonAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData().asJsonString();
    assertThat(applicantJsonAfter).isEqualTo(applicantJsonBefore);
    assertThat(applicantJsonAfter).doesNotContain("\"score\":").doesNotContain("\"total_score\":");
  }

  @Test
  public void submitApplication_failsWithApplicationSubmissionException() {
    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .submitApplication(
                        9999L,
                        9999L,
                        /* tiSubmitterEmail= */ Optional.empty(),
                        /* eligibilityDetermination= */ EligibilityDetermination.NOT_COMPUTED,
                        /* scores= */ Optional.empty())
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ApplicationSubmissionException.class)
        .withMessageContaining("Application", "failed to save");
  }

  @Test
  public void submitApplication_missingProgram_failsWithProgramNotFoundException() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .submitApplication(
                        applicant.id,
                        999999L,
                        trustedIntermediaryProfile,
                        fakeRequest(),
                        /* answerOptionScoringEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ProgramNotFoundException.class);
  }

  @Test
  public void submitApplication_failsWithApplicationNotEligibleException() {
    createProgramWithEligibility(questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // First name is matched for eligibility.
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Ineligible answer")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "irrelevant answer")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .submitApplication(
                        applicant.id,
                        programDefinition.id(),
                        trustedIntermediaryProfile,
                        fakeRequest(),
                        /* answerOptionScoringEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ApplicationNotEligibleException.class)
        .withMessageContaining("Application", "failed to save");
  }

  @Test
  public void
      submitApplication_allowsIneligibleApplicationToBeSubmittedWhenEligibilityIsNongating() {
    programDefinition =
        createProgramWithNongatingEligibility(
            questionService, versionRepository, questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // First name is matched for eligibility.
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Ineligible answer")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "irrelevant answer")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                fakeRequest(),
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    assertThat(application.getEligibilityDetermination())
        .isEqualTo(EligibilityDetermination.INELIGIBLE);
    assertThat(application.getApplicant()).isEqualTo(applicant);
    assertThat(application.getProgram().id).isEqualTo(programDefinition.id());
    assertThat(application.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
  }

  @Test
  public void stageAndUpdateIfValid_forgedAddressScalars_doNotGrantServiceAreaInclusion() {
    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafAddressServiceAreaExpressionNode.create(
                            addressQuestion.getId(), "Seattle", Operator.IN_SERVICE_AREA)),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    Path rootPath = Path.create("applicant.applicant_address");
    Path serviceAreaPath = rootPath.join(Scalar.SERVICE_AREAS).asArrayElement();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            ImmutableMap.<String, String>builder()
                .put(rootPath.join(Scalar.STREET).toString(), "555 E 5th St")
                .put(rootPath.join(Scalar.CITY).toString(), "City")
                .put(rootPath.join(Scalar.STATE).toString(), "State")
                .put(rootPath.join(Scalar.ZIP).toString(), "55555")
                .build(),
            true,
            false,
            false,
            false)
        .toCompletableFuture()
        .join();

    // Posting only the scalars the geocoding service derives must be rejected.
    assertThatThrownBy(
            () ->
                subject
                    .stageAndUpdateIfValid(
                        applicant.id,
                        programDefinition.id(),
                        "1",
                        ImmutableMap.<String, String>builder()
                            .put(rootPath.join(Scalar.CORRECTED).toString(), "Corrected")
                            .put(rootPath.join(Scalar.LATITUDE).toString(), "100.0")
                            .put(rootPath.join(Scalar.LONGITUDE).toString(), "-100.0")
                            .put(rootPath.join(Scalar.WELL_KNOWN_ID).toString(), "4326")
                            .build(),
                        true,
                        false,
                        false,
                        false)
                    .toCompletableFuture()
                    .join())
        .hasCauseInstanceOf(IllegalArgumentException.class);

    ApplicantData data =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    assertThat(data.readServiceAreaList(serviceAreaPath)).isEmpty();
  }

  @Test
  public void stageAndUpdateIfValid_with_correctedAddress_and_esriServiceAreaValidation() {

    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafAddressServiceAreaExpressionNode.create(
                            addressQuestion.getId(), "Seattle", Operator.IN_SERVICE_AREA)),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path rootPath = Path.create("applicant.applicant_address");
    Path serviceAreaPath = rootPath.join(Scalar.SERVICE_AREAS).asArrayElement();

    // Mimic the applicant entering an address that will be corrected
    ImmutableMap<String, String> initialUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            /* blockId= */ "1",
            initialUpdates,
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Optional<ImmutableList<ServiceAreaInclusion>> optionalServiceAreaInclusionsBeforeCorrected =
        applicantDataAfter.readServiceAreaList(serviceAreaPath);

    assertThat(optionalServiceAreaInclusionsBeforeCorrected.isPresent()).isFalse();

    // Mimic the applicant selecting a corrected address
    ImmutableMap<String, String> correctedUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Legit Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .put(
                rootPath.join(Scalar.CORRECTED).toString(),
                CorrectedAddressState.CORRECTED.getSerializationFormat())
            .put(rootPath.join(Scalar.LATITUDE).toString(), "100.0")
            .put(rootPath.join(Scalar.LONGITUDE).toString(), "-100.0")
            .put(rootPath.join(Scalar.WELL_KNOWN_ID).toString(), "4326")
            .build();

    subject
        .stageAndUpdateIfValidForAddressCorrection(
            applicant.id,
            programDefinition.id(),
            "1",
            correctedUpdates,
            true,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfterCorrected =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Optional<ImmutableList<ServiceAreaInclusion>> optionalServiceAreaInclusionsAfterCorrected =
        applicantDataAfterCorrected.readServiceAreaList(serviceAreaPath);

    assertThat(optionalServiceAreaInclusionsAfterCorrected.isPresent()).isTrue();

    ImmutableList<ServiceAreaInclusion> serviceAreaInclusions =
        optionalServiceAreaInclusionsAfterCorrected.get();

    assertThat(serviceAreaInclusions.size()).isEqualTo(1);

    var serviceAreaInclusion = serviceAreaInclusions.stream().findFirst();
    assertThat(serviceAreaInclusion.isPresent()).isTrue();
    assertThat(serviceAreaInclusion.get().getServiceAreaId()).isEqualTo("Seattle");
    assertThat(serviceAreaInclusion.get().getState()).isEqualTo(ServiceAreaState.IN_AREA);
    assertThat(serviceAreaInclusion.get().getTimeStamp()).isGreaterThan(0);
  }

  @Test
  public void
      stageAndUpdateIfValid_with_correctedAddress_and_esriServiceAreaValidation_with_existing_service_areas() {
    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafAddressServiceAreaExpressionNode.create(
                            addressQuestion.getId(), "Seattle", Operator.IN_SERVICE_AREA)),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();

    Path rootPath = Path.create("applicant.applicant_address");
    Path serviceAreaPath = rootPath.join(Scalar.SERVICE_AREAS).asArrayElement();

    // Mimic the applicant entering an address that will be corrected
    ImmutableMap<String, String> initialUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            /* blockId= */ "1",
            initialUpdates,
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfter =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Optional<ImmutableList<ServiceAreaInclusion>> optionalServiceAreaInclusionsBeforeCorrected =
        applicantDataAfter.readServiceAreaList(serviceAreaPath);

    assertThat(optionalServiceAreaInclusionsBeforeCorrected.isPresent()).isFalse();

    // Mimic the applicant selecting a corrected address
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Legit Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .put(
                rootPath.join(Scalar.CORRECTED).toString(),
                CorrectedAddressState.CORRECTED.getSerializationFormat())
            .put(rootPath.join(Scalar.LATITUDE).toString(), "100.0")
            .put(rootPath.join(Scalar.LONGITUDE).toString(), "-100.0")
            .put(rootPath.join(Scalar.WELL_KNOWN_ID).toString(), "4326")
            .put(serviceAreaPath.atIndex(0).join(Scalar.SERVICE_AREA_ID).toString(), "Bloomington")
            .put(
                serviceAreaPath.atIndex(0).join(Scalar.SERVICE_AREA_STATE).toString(),
                ServiceAreaState.NOT_IN_AREA.getSerializationFormat())
            .put(serviceAreaPath.atIndex(0).join(Scalar.TIMESTAMP).toString(), "1234")
            .put(serviceAreaPath.atIndex(1).join(Scalar.SERVICE_AREA_ID).toString(), "Seattle")
            .put(
                serviceAreaPath.atIndex(1).join(Scalar.SERVICE_AREA_STATE).toString(),
                ServiceAreaState.FAILED.getSerializationFormat())
            .put(serviceAreaPath.atIndex(1).join(Scalar.TIMESTAMP).toString(), "4567")
            .build();

    subject
        .stageAndUpdateIfValidForAddressCorrection(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            true,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfterCorrected =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Optional<ImmutableList<ServiceAreaInclusion>> optionalServiceAreaInclusions =
        applicantDataAfterCorrected.readServiceAreaList(serviceAreaPath);

    assertThat(optionalServiceAreaInclusions.isPresent()).isTrue();

    ImmutableList<ServiceAreaInclusion> serviceAreaInclusions = optionalServiceAreaInclusions.get();

    assertThat(serviceAreaInclusions.size()).isEqualTo(2);

    var bloomington =
        serviceAreaInclusions.stream()
            .filter(x -> x.getServiceAreaId().equals("Bloomington"))
            .findFirst();
    assertThat(bloomington.isPresent()).isTrue();
    assertThat(bloomington.get().getState()).isEqualTo(ServiceAreaState.NOT_IN_AREA);
    assertThat(bloomington.get().getTimeStamp()).isEqualTo(1234);

    var seattle =
        serviceAreaInclusions.stream()
            .filter(x -> x.getServiceAreaId().equals("Seattle"))
            .findFirst();
    assertThat(seattle.isPresent()).isTrue();
    assertThat(seattle.get().getState()).isEqualTo(ServiceAreaState.IN_AREA);
    assertThat(seattle.get().getTimeStamp()).isNotEqualTo(4567);
  }

  @Test
  public void stageAndUpdateIfValid_esriServiceAreaValidation_isPreservedWhenNoChangesInData() {

    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafAddressServiceAreaExpressionNode.create(
                            addressQuestion.getId(), "Seattle", Operator.IN_SERVICE_AREA)),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramDefinition programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();

    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.save();

    Path rootPath = Path.create("applicant.applicant_address");
    Path serviceAreaPath = rootPath.join(Scalar.SERVICE_AREAS).asArrayElement();

    // Mimic the applicant entering an address that will be corrected
    ImmutableMap<String, String> initialUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            /* blockId= */ "1",
            initialUpdates,
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    // Mimic the applicant selecting a corrected address
    ImmutableMap<String, String> correctedUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Legit Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .put(
                rootPath.join(Scalar.CORRECTED).toString(),
                CorrectedAddressState.CORRECTED.getSerializationFormat())
            .put(rootPath.join(Scalar.LATITUDE).toString(), "100.0")
            .put(rootPath.join(Scalar.LONGITUDE).toString(), "-100.0")
            .put(rootPath.join(Scalar.WELL_KNOWN_ID).toString(), "4326")
            .build();

    subject
        .stageAndUpdateIfValidForAddressCorrection(
            applicant.id,
            programDefinition.id(),
            "1",
            correctedUpdates,
            true,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfterCorrected =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    Optional<ImmutableList<ServiceAreaInclusion>> optionalServiceAreaInclusionsAfterCorrected =
        applicantDataAfterCorrected.readServiceAreaList(serviceAreaPath);

    assertThat(optionalServiceAreaInclusionsAfterCorrected.isPresent()).isTrue();

    ImmutableList<ServiceAreaInclusion> serviceAreaInclusionsAfterCorrected =
        optionalServiceAreaInclusionsAfterCorrected.get();

    // Mimic the applicant submitting the same data without the "Corrected" field
    // This occurs when the applicant goes to the edit question screen but doesn't make any changes
    ImmutableMap<String, String> unchangedUpdates =
        ImmutableMap.<String, String>builder()
            .put(rootPath.join(Scalar.STREET).toString(), "Legit Address")
            .put(rootPath.join(Scalar.CITY).toString(), "City")
            .put(rootPath.join(Scalar.STATE).toString(), "State")
            .put(rootPath.join(Scalar.ZIP).toString(), "55555")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            unchangedUpdates,
            true,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantData applicantDataAfterUnchangedSubmission =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();

    ImmutableList<ServiceAreaInclusion> serviceAreaInclusionsAfterUnchangedSubmission =
        applicantDataAfterUnchangedSubmission.readServiceAreaList(serviceAreaPath).get();

    assertThat(serviceAreaInclusionsAfterUnchangedSubmission)
        .isEqualTo(serviceAreaInclusionsAfterCorrected);
  }

  /**
   * Returns a program with a corrected address question and a service area eligibility rule, after
   * the applicant has entered an address and picked a corrected one that is in the service area.
   */
  private ProgramDefinition programWithCorrectedInAreaAddress(ApplicantModel applicant) {
    QuestionDefinition addressQuestion =
        testQuestionBank.addressApplicantAddress().getQuestionDefinition();
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafAddressServiceAreaExpressionNode.create(
                            addressQuestion.getId(), "Seattle", Operator.IN_SERVICE_AREA)),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramDefinition program =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredCorrectedAddressQuestion(testQuestionBank.addressApplicantAddress())
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();
    Path rootPath = Path.create("applicant.applicant_address");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            program.id(),
            /* blockId= */ "1",
            ImmutableMap.of(
                rootPath.join(Scalar.STREET).toString(), "Address",
                rootPath.join(Scalar.CITY).toString(), "City",
                rootPath.join(Scalar.STATE).toString(), "State",
                rootPath.join(Scalar.ZIP).toString(), "55555"),
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    subject
        .stageAndUpdateIfValidForAddressCorrection(
            applicant.id,
            program.id(),
            /* blockId= */ "1",
            ImmutableMap.<String, String>builder()
                .put(rootPath.join(Scalar.STREET).toString(), "Legit Address")
                .put(rootPath.join(Scalar.CITY).toString(), "City")
                .put(rootPath.join(Scalar.STATE).toString(), "State")
                .put(rootPath.join(Scalar.ZIP).toString(), "55555")
                .put(
                    rootPath.join(Scalar.CORRECTED).toString(),
                    CorrectedAddressState.CORRECTED.getSerializationFormat())
                .put(rootPath.join(Scalar.LATITUDE).toString(), "100.0")
                .put(rootPath.join(Scalar.LONGITUDE).toString(), "-100.0")
                .put(rootPath.join(Scalar.WELL_KNOWN_ID).toString(), "4326")
                .build(),
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    return program;
  }

  private void assertCorrectionAndServiceAreasCleared(long applicantId) {
    Path rootPath = Path.create("applicant.applicant_address");
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicantId).get().getApplicantData();
    assertThat(applicantData.readString(rootPath.join(Scalar.STREET)))
        .hasValue("999 Out Of Area Rd");
    assertThat(applicantData.readString(rootPath.join(Scalar.CORRECTED))).isEmpty();
    assertThat(applicantData.readString(rootPath.join(Scalar.LATITUDE))).isEmpty();
    assertThat(applicantData.readString(rootPath.join(Scalar.LONGITUDE))).isEmpty();
    assertThat(applicantData.readString(rootPath.join(Scalar.WELL_KNOWN_ID))).isEmpty();
    assertThat(
            applicantData.readServiceAreaList(rootPath.join(Scalar.SERVICE_AREAS).asArrayElement()))
        .isEmpty();
  }

  @Test
  public void stageAndUpdateIfValid_changedAddressWithoutLine2_clearsCorrectionAndServiceAreas() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ProgramDefinition program = programWithCorrectedInAreaAddress(applicant);
    Path rootPath = Path.create("applicant.applicant_address");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            program.id(),
            /* blockId= */ "1",
            ImmutableMap.of(
                rootPath.join(Scalar.STREET).toString(), "999 Out Of Area Rd",
                rootPath.join(Scalar.CITY).toString(), "Faraway",
                rootPath.join(Scalar.STATE).toString(), "State",
                rootPath.join(Scalar.ZIP).toString(), "99999"),
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    assertCorrectionAndServiceAreasCleared(applicant.id);
  }

  @Test
  public void stageAndUpdateIfValid_addressChangedInProgramWithoutCorrection_clearsEligibility() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ProgramDefinition programWithEligibility = programWithCorrectedInAreaAddress(applicant);
    ProgramDefinition programWithoutCorrection =
        ProgramBuilder.newActiveProgram("program without correction", "desc")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.addressApplicantAddress())
            .buildDefinition();
    Path rootPath = Path.create("applicant.applicant_address");

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programWithoutCorrection.id(),
            /* blockId= */ "1",
            ImmutableMap.of(
                rootPath.join(Scalar.STREET).toString(), "999 Out Of Area Rd",
                rootPath.join(Scalar.LINE2).toString(), "",
                rootPath.join(Scalar.CITY).toString(), "Faraway",
                rootPath.join(Scalar.STATE).toString(), "State",
                rootPath.join(Scalar.ZIP).toString(), "99999"),
            /* addressServiceAreaValidationEnabled= */ true,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    assertCorrectionAndServiceAreasCleared(applicant.id);
    assertThat(
            subject
                .getReadOnlyApplicantProgramService(
                    applicant.id,
                    programWithEligibility.id(),
                    /* enumeratorImprovementsEnabled= */ false)
                .toCompletableFuture()
                .join()
                .isApplicationEligible())
        .isFalse();
  }

  @Test
  public void submitApplication_failsWithApplicationOutOfDateException() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .submitApplication(
                        applicant.id,
                        programDefinition.id(),
                        trustedIntermediaryProfile,
                        fakeRequest(),
                        /* answerOptionScoringEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ApplicationOutOfDateException.class)
        .withMessageContaining("Application", "failed to save");
  }

  @Test
  public void submitApplication_legacyEntitiesWithoutInitialQuestionAnswers_withFlagOn_fails() {
    ApplicantModel applicant = createApplicantWithLegacyEntitiesInInitialQuestionProgram();
    Request request =
        fakeRequestBuilder().addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "true").build();

    assertThatExceptionOfType(CompletionException.class)
        .isThrownBy(
            () ->
                subject
                    .submitApplication(
                        applicant.id,
                        programDefinition.id(),
                        trustedIntermediaryProfile,
                        request,
                        /* answerOptionScoringEnabled= */ false)
                    .toCompletableFuture()
                    .join())
        .withCauseInstanceOf(ApplicationOutOfDateException.class);
  }

  @Test
  public void submitApplication_legacyEntitiesWithoutInitialQuestionAnswers_withFlagOff_succeeds() {
    ApplicantModel applicant = createApplicantWithLegacyEntitiesInInitialQuestionProgram();
    Request request =
        fakeRequestBuilder().addCiviFormSetting("ENUMERATOR_IMPROVEMENTS_ENABLED", "false").build();

    ApplicationModel application =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    assertThat(application.getLifecycleStage()).isEqualTo(LifecycleStage.ACTIVE);
  }

  /**
   * Sets {@code programDefinition} to a program with an enumerator that has an initial question,
   * and returns an applicant who entered the list items through the legacy free-text input (as with
   * the enumerator improvements flag off), so the initial question has no answers.
   */
  private ApplicantModel createApplicantWithLegacyEntitiesInInitialQuestionProgram() {
    QuestionDefinition enumeratorQuestion =
        testQuestionBank.enumeratorWithInitialQuestion(QuestionType.TEXT).getQuestionDefinition();
    QuestionDefinition initialQuestion =
        instanceOf(QuestionRepository.class)
            .lookupQuestion(enumeratorQuestion.getEnumeratorInitialQuestionId().orElseThrow())
            .orElseThrow()
            .getQuestionDefinition();
    programDefinition =
        ProgramBuilder.newActiveProgram("initial question program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(enumeratorQuestion, initialQuestion))
            .buildDefinition();
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    Path enumeratorPath =
        ApplicantData.APPLICANT_PATH.join(enumeratorQuestion.getQuestionPathSegment());
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            /* blockId= */ "1",
            ImmutableMap.of(
                enumeratorPath.atIndex(0).toString(), "Alice",
                enumeratorPath.atIndex(1).toString(), "Bob"),
            /* addressServiceAreaValidationEnabled= */ false,
            /* forceUpdate= */ false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    return applicant;
  }

  @Test
  public void getPersonalInfo_applicantWithEmailAndName() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.setUserName("Hello World");
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder()
                    .setEmail(ImmutableSet.of("test@example.com"))
                    .setName("World, Hello")
                    .build()));
  }

  @Test
  public void getPersonalInfo_applicantWithEmailNoName() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder().setEmail(ImmutableSet.of("test@example.com")).build()));
  }

  @Test
  public void getPersonalInfo_applicantWithThreeNames() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setUserName("First Middle Last");
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder()
                    .setEmail(ImmutableSet.of("test@example.com"))
                    .setName("Last, First")
                    .build()));
  }

  @Test
  public void getPersonalInfo_applicantWithManyNames() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setUserName("First Second Third Fourth Fifth");
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder()
                    .setEmail(ImmutableSet.of("test@example.com"))
                    .setName("First Second Third Fourth Fifth")
                    .build()));
  }

  @Test
  public void getPersonalInfo_applicantWithMultipleDifferentEmails() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setEmailAddress("me@example.com");
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder()
                    .setEmail(ImmutableSet.of("test@example.com", "me@example.com"))
                    .build()));
  }

  @Test
  public void getPersonalInfo_applicantWithRepeatEmails() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setEmailAddress("test@example.com");
    AccountModel account = resourceCreator.insertAccountWithEmail("test@example.com");
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofLoggedInUser(
                Representation.builder().setEmail(ImmutableSet.of("test@example.com")).build()));
  }

  @Test
  public void getPersonalInfo_emailIsSetForGuestUser() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.setEmailAddress("test@example.com");
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofGuestUser(
                Representation.builder().setEmail(ImmutableSet.of("test@example.com")).build()));
  }

  @Test
  public void getPersonalInfo_emailIsSetForTiClient() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccount();
    TrustedIntermediaryGroupModel group = resourceCreator.insertTrustedIntermediaryGroup();
    account.setManagedByGroup(group);
    applicant.setAccount(account);
    applicant.setEmailAddress("ticlient@example.com");
    applicant.save();
    account.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(
            ApplicantPersonalInfo.ofTiPartiallyCreated(
                Representation.builder()
                    .setEmail(ImmutableSet.of("ticlient@example.com"))
                    .build()));
  }

  @Test
  public void getPersonalInfo_applicantNoAuthorityId_isGuest() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccount();
    applicant.setAccount(account);
    applicant.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(ApplicantPersonalInfo.ofGuestUser(Representation.builder().build()));
  }

  @Test
  public void getPersonalInfo_applicantNoAuthorityIdIsManaged_isTiPartiallyCreated() {
    ApplicantModel applicant = resourceCreator.insertApplicant();
    AccountModel account = resourceCreator.insertAccount();
    TrustedIntermediaryGroupModel group = resourceCreator.insertTrustedIntermediaryGroup();
    account.setManagedByGroup(group);
    applicant.setAccount(account);
    applicant.save();
    account.save();

    assertThat(subject.getPersonalInfo(applicant.id).toCompletableFuture().join())
        .isEqualTo(ApplicantPersonalInfo.ofTiPartiallyCreated(Representation.builder().build()));
  }

  @Test
  public void getPersonalInfo_invalidApplicantId_defaultsToGuest() {
    assertThat(subject.getPersonalInfo(9999L).toCompletableFuture().join())
        .isEqualTo(ApplicantPersonalInfo.ofGuestUser(Representation.builder().build()));
  }

  private ApplicantModel createTestApplicant() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();
    return applicant;
  }

  @Test
  public void relevantProgramsForApplicant() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel preScreenerForm =
        ProgramBuilder.newActivePreScreenerForm("pre_screener_form")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForDraft =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newActiveProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForUnapplied =
        ProgramBuilder.newActiveProgram("program_for_unapplied").withBlock().build();

    applicationRepository
        .createOrUpdateDraft(applicant.id, preScreenerForm.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraft.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    sqlStatementsSinceLastCount();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    // Guards against query count regressions on the applicant program index.
    assertThat(sqlStatementsSinceLastCount()).isEqualTo(SqlCounts.withOnlyReads(37));

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(programForDraft.id);
    assertThat(
            result.inProgress().stream()
                .map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmitted.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    // programDefinition is the program created during test set up.
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programForUnapplied.id, programDefinition.id());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty());
    assertThat(result.preScreenerForm().isPresent()).isTrue();
    assertThat(result.preScreenerForm().get().program().id()).isEqualTo(preScreenerForm.id);
    assertThat(result.allPrograms())
        .containsExactlyInAnyOrder(
            result.preScreenerForm().get(),
            result.inProgress().get(0),
            result.submitted().get(0),
            result.unapplied().get(0),
            result.unapplied().get(1));
    assertThat(result.inProgressIncludingPreScreener().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(preScreenerForm.id, programForDraft.id);
  }

  @Test
  public void relevantProgramsWithoutApplicant() {
    // Note that setup() creates a test-program program in addition to these.
    ProgramModel preScreenerForm =
        ProgramBuilder.newActivePreScreenerForm("pre_screener_form")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel program1 =
        ProgramBuilder.newActiveProgram("program_one")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel program2 =
        ProgramBuilder.newActiveProgram("program_two")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel program3 = ProgramBuilder.newActiveProgram("program_three").withBlock().build();

    ApplicantService.ApplicationPrograms result =
        subject.relevantProgramsWithoutApplicant(fakeRequest()).toCompletableFuture().join();

    assertThat(result.inProgress().size()).isEqualTo(0);
    assertThat(result.submitted().size()).isEqualTo(0);
    assertThat(result.unapplied().size()).isEqualTo(4);
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(program1.id, program2.id, program3.id, programDefinition.id());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    assertThat(result.preScreenerForm().isPresent()).isTrue();
    assertThat(result.preScreenerForm().get().program().id()).isEqualTo(preScreenerForm.id);
    assertThat(result.allPrograms().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(
            preScreenerForm.id, program1.id, program2.id, program3.id, programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_noPreScreenerForm() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel programForDraft =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newActiveProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForUnapplied =
        ProgramBuilder.newActiveProgram("program_for_unapplied").withBlock().build();

    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraft.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(programForDraft.id);
    assertThat(
            result.inProgress().stream()
                .map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmitted.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programForUnapplied.id, programDefinition.id());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty());
    assertThat(result.preScreenerForm().isPresent()).isFalse();
    assertThat(result.allPrograms())
        .containsExactlyInAnyOrder(
            result.inProgress().get(0),
            result.submitted().get(0),
            result.unapplied().get(0),
            result.unapplied().get(1));
  }

  @Test
  public void relevantProgramsForApplicant_preScreenerFormHasCorrectLifecycleStage() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel preScreenerForm =
        ProgramBuilder.newActivePreScreenerForm("pre_screener_form")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    // No CIF application started.
    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted()).isEmpty();
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programDefinition.id());
    assertThat(result.preScreenerForm().isPresent()).isTrue();
    assertThat(result.preScreenerForm().get().program().id()).isEqualTo(preScreenerForm.id);
    assertThat(result.preScreenerForm().get().latestApplicationLifecycleStage().isPresent())
        .isFalse();

    // CIF application in progress.
    applicationRepository
        .createOrUpdateDraft(applicant.id, preScreenerForm.id)
        .toCompletableFuture()
        .join();
    result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted()).isEmpty();
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programDefinition.id());
    assertThat(result.preScreenerForm().isPresent()).isTrue();
    assertThat(result.preScreenerForm().get().program().id()).isEqualTo(preScreenerForm.id);
    assertThat(result.preScreenerForm().get().latestApplicationLifecycleStage().isPresent())
        .isTrue();
    assertThat(result.preScreenerForm().get().latestApplicationLifecycleStage().get())
        .isEqualTo(LifecycleStage.DRAFT);

    // CIF application submitted.
    applicationRepository
        .submitApplication(
            applicant.id,
            preScreenerForm.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(preScreenerForm.id);
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_setsEligibility() {
    ApplicantModel applicant = createTestApplicant();
    EligibilityDefinition eligibilityDef = createEligibilityDefinition(questionDefinition);
    ProgramModel programForDraft =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .withEligibilityDefinition(eligibilityDef)
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newDraftProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForUnapplied =
        ProgramBuilder.newDraftProgram("program_for_unapplied").withBlock().build();
    versionRepository.publishNewSynchronizedVersion();

    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraft.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(programForDraft.id);
    assertThat(result.inProgress().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactly(Optional.of(true));
    assertThat(
            result.inProgress().stream()
                .map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmitted.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programForUnapplied.id, programDefinition.id());
    assertThat(result.unapplied().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactly(Optional.empty(), Optional.empty());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty());
  }

  @Test
  public void relevantProgramsForApplicant_setsEligibilityOnMultipleApps() {
    ApplicantModel applicant = createTestApplicant();
    EligibilityDefinition eligibilityDef = createEligibilityDefinition(questionDefinition);
    ProgramModel programForDraft =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .withEligibilityDefinition(eligibilityDef)
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newDraftProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForUnapplied =
        ProgramBuilder.newDraftProgram("program_for_unapplied")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .withEligibilityDefinition(eligibilityDef)
            .build();
    versionRepository.publishNewSynchronizedVersion();

    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraft.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(programForDraft.id);
    assertThat(result.inProgress().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactly(Optional.of(true));
    assertThat(
            result.inProgress().stream()
                .map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactly(Optional.empty());
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmitted.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty());
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(programForUnapplied.id, programDefinition.id());
    assertThat(result.unapplied().stream().map(ApplicantProgramData::isProgramMaybeEligible))
        .containsExactlyInAnyOrder(Optional.of(true), Optional.empty());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty());
  }

  @Test
  public void relevantProgramsForApplicant_externalProgram() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel externalProgram =
        ProgramBuilder.newActiveProgram(
                "External Program",
                "External Program",
                "",
                DisplayMode.PUBLIC,
                ProgramType.EXTERNAL)
            .build();

    // External program is included in 'unapplied' list
    ApplicantService.ApplicationPrograms resultWithFeature =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    assertThat(resultWithFeature.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(externalProgram.id, programDefinition.id());
  }

  @Test
  public void unappliedAndPotentiallyEligible_returnsProgramsTheApplicantCanApplyTo() {
    ApplicantModel applicant = createTestApplicant();
    EligibilityDefinition eligibilityDef = createEligibilityDefinition(questionDefinition);
    ProgramModel programForSubmitted =
        ProgramBuilder.newDraftProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .build();
    ProgramModel programForEligible =
        ProgramBuilder.newDraftProgram("program_for_eligible")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .build();
    ProgramModel programForIneligible =
        ProgramBuilder.newDraftProgram("program_for_ineligible")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .withEligibilityDefinition(eligibilityDef)
            .build();

    versionRepository.publishNewSynchronizedVersion();

    ProgramBuilder.newDraftProgram("program_for_draft")
        .withBlock()
        .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
        .build();

    // Applicant's answer is ineligible.
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Ineligible answer")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "irrelevant answer")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programForSubmitted.id,
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    // Only the eligible program is returned. Draft program, submitted program and ineligible
    // program are not included.
    assertThat(
            result.unappliedAndPotentiallyEligible().stream().map(ApplicantProgramData::programId))
        .containsExactlyInAnyOrder(programForEligible.id, programDefinition.id());

    // Applicant's answer gets changed to an eligible answer.
    updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "eligible name")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programForSubmitted.id,
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    ApplicantService.ApplicationPrograms secondResult =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    // The previously inelgible program is now included.
    assertThat(
            secondResult.unappliedAndPotentiallyEligible().stream()
                .map(ApplicantProgramData::programId))
        .containsExactlyInAnyOrder(
            programForEligible.id, programForIneligible.id, programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_otherApplicant() {
    ApplicantModel primaryApplicant = createTestApplicant();
    ApplicantModel otherApplicant = createTestApplicant();
    ProgramModel programForDraft =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newActiveProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    ProgramModel programForUnapplied =
        ProgramBuilder.newActiveProgram("program_for_unapplied").withBlock().build();

    applicationRepository
        .createOrUpdateDraft(primaryApplicant.id, programForDraft.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            primaryApplicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(
                otherApplicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted()).isEmpty();
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactlyInAnyOrder(
            programForDraft.id,
            programForUnapplied.id,
            programForSubmitted.id,
            programDefinition.id());
    assertThat(
            result.unapplied().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
  }

  @Test
  public void relevantProgramsForApplicant_withNewerProgramVersion() {
    ApplicantModel applicant = createTestApplicant();

    // Create a draft based on the original version of a program.
    ProgramModel originalProgramForDraft =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    applicationRepository
        .createOrUpdateDraft(applicant.id, originalProgramForDraft.id)
        .toCompletableFuture()
        .join();

    // Submit an application based on the original version of a program.
    ProgramModel originalProgramForSubmit =
        ProgramBuilder.newActiveProgram("program_for_submit")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    applicationRepository
        .submitApplication(
            applicant.id,
            originalProgramForSubmit.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    // Create new program versions.
    ProgramBuilder.newDraftProgram("program_for_draft")
        .withBlock()
        .withRequiredQuestion(testQuestionBank.nameApplicantName())
        .build();
    ProgramModel updatedProgramForSubmit =
        ProgramBuilder.newDraftProgram("program_for_submit")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.currentApplicationProgramId()))
        .containsExactly(originalProgramForDraft.id);
    // Submitted programs always use the most recent version of the program.
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(updatedProgramForSubmit.id);
    // As part of test setup, a "test program" is initialized.
    // When calling publish, this will become active. This provides
    // confidence that the draft version created above is actually published.
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_hiddenFromIndex() {
    // This ensures that the applicant can always see that draft
    // applications for a given program, even if a newer version of the
    // program is hidden from the index.

    ApplicantModel applicant = createTestApplicant();

    // Create a submitted application based on the original version of a program.
    ProgramModel originalProgramForDraftApp =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel originalProgramForSubmittedApp =
        ProgramBuilder.newActiveProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    applicationRepository
        .createOrUpdateDraft(applicant.id, originalProgramForDraftApp.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            originalProgramForSubmittedApp.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    // Create a new program version.
    ProgramModel updatedProgramForDraftApp =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForDraftApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.HIDDEN_IN_INDEX)
        .build()
        .toProgram()
        .update();
    ProgramModel updatedProgramForSubmittedApp =
        ProgramBuilder.newDraftProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForSubmittedApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.HIDDEN_IN_INDEX)
        .build()
        .toProgram()
        .update();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.currentApplicationProgramId()))
        .containsExactly(originalProgramForDraftApp.id);
    // TODO(#3477): Determine if already submitted applications for hidden
    // programs should show in the index, similar to draft applications.
    assertThat(result.submitted()).isEmpty();
    // As part of test setup, a "test program" is initialized.
    // When calling publish, this will become active. This provides
    // confidence that the draft version created above is actually published.
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_tiOnly() {
    ApplicantModel applicant = createTestApplicant();
    ApplicantModel ti = resourceCreator.insertApplicant();
    AccountModel tiAccount = resourceCreator.insertAccount();
    TrustedIntermediaryGroupModel tiGroup =
        new TrustedIntermediaryGroupModel("Super Cool CBO", "Description");
    tiGroup.save();
    tiAccount.setMemberOfGroup(tiGroup);
    tiAccount.save();
    ti.setAccount(tiAccount);
    ti.save();

    // Create a submitted application based on the original version of a program.
    ProgramModel originalProgramForDraftApp =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel originalProgramForSubmittedApp =
        ProgramBuilder.newActiveProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    applicationRepository
        .createOrUpdateDraft(applicant.id, originalProgramForDraftApp.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            originalProgramForSubmittedApp.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    // Create a new program version.
    ProgramModel updatedProgramForDraftApp =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForDraftApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.TI_ONLY)
        .build()
        .toProgram()
        .update();
    ProgramModel updatedProgramForSubmittedApp =
        ProgramBuilder.newDraftProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForSubmittedApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.TI_ONLY)
        .build()
        .toProgram()
        .update();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantService.ApplicationPrograms applicantResult =
        subject
            .relevantProgramsForApplicant(applicant.id, applicantProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    ApplicantService.ApplicationPrograms tiResult =
        subject
            .relevantProgramsForApplicant(ti.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(applicantResult.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(updatedProgramForDraftApp.id);
    // TODO(#3477): Determine if already submitted applications for hidden
    // programs should show in the index, similar to draft applications.
    assertThat(applicantResult.submitted()).isEmpty();
    // As part of test setup, a "test program" is initialized.
    // When calling publish, this will become active. This provides
    // confidence that the draft version created above is actually published.
    // Additionally, this ensures the applicant can not see the TI-only programs.
    assertThat(applicantResult.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());

    assertThat(tiResult.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(
            programDefinition.id(), updatedProgramForDraftApp.id, updatedProgramForSubmittedApp.id);
  }

  @Test
  public void relevantProgramsForApplicant_In_SelectTi_Mode() {
    ApplicantModel applicant = createTestApplicant();
    CiviFormProfile tiProfile =
        profileFactory.wrapProfileData(profileFactory.createFakeTrustedIntermediary());

    // Create a submitted application based on the original version of a program.
    ProgramModel originalProgramForDraftApp =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel originalProgramForSubmittedApp =
        ProgramBuilder.newActiveProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    applicationRepository
        .createOrUpdateDraft(applicant.id, originalProgramForDraftApp.id)
        .toCompletableFuture()
        .join();
    applicationRepository
        .submitApplication(
            applicant.id,
            originalProgramForSubmittedApp.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    HashSet<Long> tiAcls = new HashSet<>();
    tiAcls.add(tiProfile.getAccount().join().getMemberOfGroup().get().id);
    // Create a new program version.
    ProgramModel updatedProgramForDraftApp =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForDraftApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.SELECT_TI)
        .setAcls(new ProgramAcls(tiAcls))
        .build()
        .toProgram()
        .update();
    ProgramModel updatedProgramForSubmittedApp =
        ProgramBuilder.newDraftProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    updatedProgramForSubmittedApp.getProgramDefinition().toBuilder()
        .setDisplayMode(DisplayMode.SELECT_TI)
        .setAcls(new ProgramAcls(tiAcls))
        .build()
        .toProgram()
        .update();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantService.ApplicationPrograms applicantResult =
        subject
            .relevantProgramsForApplicant(applicant.id, applicantProfile, fakeRequest())
            .toCompletableFuture()
            .join();
    ApplicantService.ApplicationPrograms tiResult =
        subject
            .relevantProgramsForApplicant(
                tiProfile.getApplicant().join().id, tiProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(applicantResult.inProgress().stream().map(p -> p.currentApplicationProgramId()))
        .containsExactly(originalProgramForDraftApp.id);
    // TODO(#3477): Determine if already submitted applications for hidden
    // programs should show in the index, similar to draft applications.
    assertThat(applicantResult.submitted()).isEmpty();
    // As part of test setup, a "test program" is initialized.
    // When calling publish, this will become active. This provides
    // confidence that the draft version created above is actually published.
    // Additionally, this ensures the applicant can not see the SELECT_TI programs.
    assertThat(applicantResult.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());

    assertThat(tiResult.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(
            programDefinition.id(), updatedProgramForDraftApp.id, updatedProgramForSubmittedApp.id);
  }

  @Test
  public void relevantProgramsForApplicant_submittedTimestamp() {
    // Creates an app + draft app for a program as well as
    // an application for another program and ensures that
    // the submitted timestamp is present.
    ApplicantModel applicant = createTestApplicant();

    // Create a submitted application based on the original version of a program.
    ProgramModel programForDraftApp =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel programForSubmittedApp =
        ProgramBuilder.newActiveProgram("program_for_application")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    Optional<ApplicationModel> firstApp =
        applicationRepository
            .submitApplication(
                applicant.id,
                programForDraftApp.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join();
    Instant firstAppSubmitTime = firstApp.orElseThrow().getSubmitTime();
    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraftApp.id)
        .toCompletableFuture()
        .join();
    Optional<ApplicationModel> secondApp =
        applicationRepository
            .submitApplication(
                applicant.id,
                programForSubmittedApp.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join();
    Instant secondAppSubmitTime = secondApp.orElseThrow().getSubmitTime();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(programForDraftApp.id);

    assertThat(
            result.inProgress().stream().map(ApplicantProgramData::latestSubmittedApplicationTime))
        .isNotEmpty();

    assertThat(
            result.inProgress().stream()
                .map(x -> x.latestSubmittedApplicationTime().get().truncatedTo(ChronoUnit.SECONDS)))
        .containsExactly(firstAppSubmitTime.truncatedTo(ChronoUnit.SECONDS));

    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmittedApp.id);

    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationTime))
        .isNotEmpty();

    assertThat(
            result.submitted().stream()
                .map(x -> x.latestSubmittedApplicationTime().get().truncatedTo(ChronoUnit.SECONDS)))
        .containsExactly(secondAppSubmitTime.truncatedTo(ChronoUnit.SECONDS));

    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_multipleActiveAndDraftApplications() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel programForDraft =
        ProgramBuilder.newActiveProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    ProgramModel programForSubmitted =
        ProgramBuilder.newActiveProgram("program_for_submitted")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();

    // Create multiple submitted applications and ensure the most recently submitted
    // version's timestamp is chosen.
    ApplicationModel firstSubmitted =
        applicationRepository
            .submitApplication(
                applicant.id,
                programForSubmitted.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join()
            .get();

    // Update application for the second submission to avoid duplicate exception
    applicant.getApplicantData().putString(Path.create("text"), "text");
    applicant.save();
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmitted.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();
    // We want to ensure ordering is occurring by submit time, NOT by application ID.
    // Simulate a bad state where the first submission (lower database ID) has a later
    // submit time.
    firstSubmitted.refresh();
    Instant submittedLater = Instant.now().plusSeconds(60 * 60);
    // We have to reset the lifecycle stage since submitting another application will mark
    // the previous as obsolete.
    firstSubmitted
        .setLifecycleStage(LifecycleStage.ACTIVE)
        .setSubmitTimeForTest(submittedLater)
        .save();

    // We submit the application since the system should prevent multiple drafts from
    // being created. Below, we'll manually set the lifecycle stage to DRAFT. This simulates
    // a bad state where we have multiple draft apps and the lower database ID has a later
    // creation time.
    ApplicationModel firstDraft =
        applicationRepository
            .submitApplication(
                applicant.id,
                programForDraft.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join()
            .get();
    ProgramModel updatedProgramForDraft =
        ProgramBuilder.newDraftProgram("program_for_draft")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();
    versionRepository.publishNewSynchronizedVersion();
    applicationRepository
        .createOrUpdateDraft(applicant.id, updatedProgramForDraft.id)
        .toCompletableFuture()
        .join();
    Instant draftLater = Instant.now().plusSeconds(60 * 60);
    firstDraft.refresh();
    firstDraft.setLifecycleStage(LifecycleStage.DRAFT).setCreateTimeForTest(draftLater).save();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(programForSubmitted.id);

    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationTime))
        .isNotEmpty();

    assertThat(
            result.submitted().stream()
                .map(x -> x.latestSubmittedApplicationTime().get().truncatedTo(ChronoUnit.SECONDS)))
        .containsExactly(submittedLater.truncatedTo(ChronoUnit.SECONDS));

    assertThat(result.inProgress().stream().map(p -> p.program().id()))
        .containsExactly(updatedProgramForDraft.id);
    // As part of test setup, a "test program" is initialized.
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_withApplicationStatus() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel program =
        ProgramBuilder.newActiveProgram("program")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(
            ImmutableList.of(APPROVED_STATUS, FIRST_STEP_STATUS, SECOND_STEP_STATUS)));

    AccountModel adminAccount = resourceCreator.insertAccountWithEmail("admin@example.com");
    ApplicationModel submittedApplication =
        applicationRepository
            .submitApplication(
                applicant.id,
                program.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join()
            .get();

    // Exercise the application through a few statuses, some multiple times
    Instant now = Instant.now();
    addStatusEvent(
        submittedApplication, FIRST_STEP_STATUS, adminAccount, now.minus(15, ChronoUnit.MINUTES));
    addStatusEvent(
        submittedApplication, APPROVED_STATUS, adminAccount, now.minus(10, ChronoUnit.MINUTES));
    addStatusEvent(
        submittedApplication, SECOND_STEP_STATUS, adminAccount, now.minus(5, ChronoUnit.MINUTES));
    addStatusEvent(
        submittedApplication, APPROVED_STATUS, adminAccount, now.minus(1, ChronoUnit.MINUTES));

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted().stream().map(p -> p.program().id())).containsExactly(program.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.of(APPROVED_STATUS));
    // assert updated time is that of the most recent APPROVED status
    assertThat(
            result.submitted().stream()
                .map(
                    apd ->
                        apd.latestSubmittedApplicationStatusTime()
                            .get()
                            .truncatedTo(ChronoUnit.MILLIS)))
        .containsExactly(now.minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));

    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void relevantProgramsForApplicant_withApplicationStatusAndOlderProgramVersion() {
    ApplicantModel applicant = createTestApplicant();
    ProgramModel originalProgram =
        ProgramBuilder.newObsoleteProgram("program")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    repo.createOrUpdateStatusDefinitions(
        originalProgram.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));
    originalProgram.getVersions().stream()
        .findAny()
        .orElseThrow()
        .addQuestion(testQuestionBank.textApplicantFavoriteColor())
        .save();

    AccountModel adminAccount = resourceCreator.insertAccountWithEmail("admin@example.com");
    ApplicationModel submittedApplication =
        applicationRepository
            .submitApplication(
                applicant.id,
                originalProgram.id,
                Optional.empty(),
                EligibilityDetermination.NOT_COMPUTED,
                /* scores= */ Optional.empty())
            .toCompletableFuture()
            .join()
            .get();
    addStatusEvent(submittedApplication, APPROVED_STATUS, adminAccount);

    // Publish a new program that has an updated set of status configurations that doesn't include
    // the application's status. The displayed status definition configuration should be pulled
    // from the program version associated with the application.
    StatusDefinitions.Status updatedStatus =
        APPROVED_STATUS.toBuilder()
            .setLocalizedStatusText(LocalizedStrings.withDefaultValue("Updated email content"))
            .build();
    assertThat(updatedStatus).isNotEqualTo(APPROVED_STATUS);
    ProgramModel updatedProgram =
        ProgramBuilder.newActiveProgram("program")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.textApplicantFavoriteColor())
            .build();
    repo.createOrUpdateStatusDefinitions(
        updatedProgram.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(updatedStatus)));
    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(result.inProgress()).isEmpty();
    assertThat(result.submitted().stream().map(p -> p.program().id()))
        .containsExactly(updatedProgram.id);
    assertThat(
            result.submitted().stream().map(ApplicantProgramData::latestSubmittedApplicationStatus))
        .containsExactly(Optional.of(updatedStatus));
    assertThat(result.unapplied().stream().map(p -> p.program().id()))
        .containsExactly(programDefinition.id());
  }

  @Test
  public void maybeEligibleProgramsForApplicant_includesPartiallyEligiblePrograms() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up question eligibility
    NameQuestionDefinition eligibleQuestion =
        createNameQuestion("question_with_matching_eligibility");
    NameQuestionDefinition unansweredQuestion = createNameQuestion("unanswered_question");
    EligibilityDefinition eligibleQuestionEligibilityDefinition =
        createEligibilityDefinition(eligibleQuestion, "Taylor");
    EligibilityDefinition unansweredQuestionEligibilityDefinition =
        createEligibilityDefinition(unansweredQuestion, "Sza");

    // Setup program for answering questions (not necessarily a pre-screener program)
    ProgramModel programForAnsweringQuestions =
        ProgramBuilder.newDraftProgram("other program")
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .build();

    // Set up program for draft application.
    ProgramModel programForDraftApp =
        ProgramBuilder.newDraftProgram("program_for_draft_app")
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .withEligibilityDefinition(eligibleQuestionEligibilityDefinition)
            .withBlock()
            .withRequiredQuestionDefinition(unansweredQuestion)
            .withEligibilityDefinition(unansweredQuestionEligibilityDefinition)
            .build();

    // Set up program for submitted application.
    ProgramModel programForSubmittedApp =
        ProgramBuilder.newDraftProgram("program_for_submitted_app")
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .withEligibilityDefinition(eligibleQuestionEligibilityDefinition)
            .withBlock()
            .withRequiredQuestionDefinition(unansweredQuestion)
            .withEligibilityDefinition(unansweredQuestionEligibilityDefinition)
            .build();

    // Set up unapplied program.
    ProgramModel programForUnappliedApp =
        ProgramBuilder.newDraftProgram("program_for_unapplied_app")
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .withEligibilityDefinition(eligibleQuestionEligibilityDefinition)
            .withBlock()
            .withRequiredQuestionDefinition(unansweredQuestion)
            .withEligibilityDefinition(unansweredQuestionEligibilityDefinition)
            .build();

    versionRepository.publishNewSynchronizedVersion();

    // Answer questions.
    answerNameQuestion(
        eligibleQuestion,
        "Taylor",
        "Allison",
        "Swift",
        "I",
        programForAnsweringQuestions
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .orElseThrow()
            .id(),
        applicant.id,
        programForAnsweringQuestions.id);

    // Start a draft application.
    applicationRepository
        .createOrUpdateDraft(applicant.id, programForDraftApp.id)
        .toCompletableFuture()
        .join();

    // Submit an application.
    applicationRepository
        .submitApplication(
            applicant.id,
            programForSubmittedApp.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    // Asset results contained expected program IDs
    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());

    assertThat(matchingProgramIds).contains(programForDraftApp.id);
    assertThat(matchingProgramIds).contains(programForUnappliedApp.id);
    assertThat(matchingProgramIds).contains(programForSubmittedApp.id);
  }

  @Test
  public void maybeEligibleProgramsForApplicant_doesNotIncludeIneligiblePrograms() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up program and questions
    NameQuestionDefinition eligibleQuestion =
        createNameQuestion("question_with_matching_eligibility");
    NameQuestionDefinition ineligibleQuestion =
        createNameQuestion("question_with_non_matching_eligibility");
    EligibilityDefinition eligibleQuestionEligibilityDefinition =
        createEligibilityDefinition(eligibleQuestion, "Taylor");
    EligibilityDefinition ineligibleQuestionEligibilityDefinition =
        createEligibilityDefinition(ineligibleQuestion, "Sza");
    var programWithEligibleAndIneligibleAnswers =
        ProgramBuilder.newDraftProgram("program_with_eligible_and_ineligible_answers")
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .withEligibilityDefinition(eligibleQuestionEligibilityDefinition)
            .withBlock()
            .withRequiredQuestionDefinition(ineligibleQuestion)
            .withEligibilityDefinition(ineligibleQuestionEligibilityDefinition)
            .build();
    versionRepository.publishNewSynchronizedVersion();

    // Fill out application
    answerNameQuestion(
        eligibleQuestion,
        "Taylor",
        "Allison",
        "Swift",
        "I",
        programWithEligibleAndIneligibleAnswers
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .orElseThrow()
            .id(),
        applicant.id,
        programWithEligibleAndIneligibleAnswers.id);
    answerNameQuestion(
        ineligibleQuestion,
        "Solána",
        "Imani",
        "Rowe",
        "Jr.",
        programWithEligibleAndIneligibleAnswers
            .getProgramDefinition()
            .getBlockDefinitionByIndex(1)
            .orElseThrow()
            .id(),
        applicant.id,
        programWithEligibleAndIneligibleAnswers.id);

    // We need at least one application for the ApplicantService to bother filling eligibility
    // statuses. It doesn't have to be the same one we're filling out.
    applicationRepository
        .createOrUpdateDraft(applicant.id, ProgramBuilder.newActiveProgram("throwaway").build().id)
        .toCompletableFuture()
        .join();

    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());
    assertThat(matchingProgramIds).doesNotContain(programWithEligibleAndIneligibleAnswers.id);
  }

  @Test
  public void maybeEligibleProgramsForApplicant_doesNotIncludeIneligibleSubmittedApplications() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up program and questions
    NameQuestionDefinition eligibleQuestion =
        createNameQuestion("question_with_matching_eligibility");
    NameQuestionDefinition ineligibleQuestion =
        createNameQuestion("question_with_non_matching_eligibility");
    EligibilityDefinition eligibleQuestionEligibilityDefinition =
        createEligibilityDefinition(eligibleQuestion, "Taylor");
    EligibilityDefinition ineligibleQuestionEligibilityDefinition =
        createEligibilityDefinition(ineligibleQuestion, "Sza");
    var programWithEligibleAndIneligibleAnswers =
        ProgramBuilder.newDraftProgram(
                ProgramDefinition.builder()
                    .setId(new Random().nextLong())
                    .setAdminName("name")
                    .setAdminDescription("desc")
                    .setExternalLink("https://usa.gov")
                    .setDisplayMode(DisplayMode.PUBLIC)
                    .setProgramType(ProgramType.DEFAULT)
                    .setEligibilityIsGating(false)
                    .setLoginOnly(false)
                    .setAcls(new ProgramAcls())
                    .setCategories(ImmutableList.of())
                    .setApplicationSteps(
                        ImmutableList.of(new ApplicationStep("title", "description")))
                    .setBridgeDefinitions(ImmutableMap.of())
                    .build())
            .withBlock()
            .withRequiredQuestionDefinition(eligibleQuestion)
            .withEligibilityDefinition(eligibleQuestionEligibilityDefinition)
            .withBlock()
            .withRequiredQuestionDefinition(ineligibleQuestion)
            .withEligibilityDefinition(ineligibleQuestionEligibilityDefinition)
            .build();
    programWithEligibleAndIneligibleAnswers.save();
    versionRepository.publishNewSynchronizedVersion();

    // Fill out application
    answerNameQuestion(
        eligibleQuestion,
        "Taylor",
        "Allison",
        "Swift",
        "I",
        programWithEligibleAndIneligibleAnswers
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .orElseThrow()
            .id(),
        applicant.id,
        programWithEligibleAndIneligibleAnswers.id);
    answerNameQuestion(
        ineligibleQuestion,
        "Solána",
        "Imani",
        "Rowe",
        "Jr.",
        programWithEligibleAndIneligibleAnswers
            .getProgramDefinition()
            .getBlockDefinitionByIndex(1)
            .orElseThrow()
            .id(),
        applicant.id,
        programWithEligibleAndIneligibleAnswers.id);

    applicationRepository
        .submitApplication(
            applicant.id,
            programWithEligibleAndIneligibleAnswers.id,
            Optional.empty(),
            EligibilityDetermination.NOT_COMPUTED,
            /* scores= */ Optional.empty())
        .toCompletableFuture()
        .join();

    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());
    assertThat(matchingProgramIds).doesNotContain(programWithEligibleAndIneligibleAnswers.id);
  }

  @Test
  public void maybeEligibleProgramsForApplicant_doesNotIncludePreScreener() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up pre-screener form
    NameQuestionDefinition question = createNameQuestion("question");
    ProgramModel preScreenerForm =
        ProgramBuilder.newDraftProgram(
                ProgramDefinition.builder()
                    .setId(new Random().nextLong())
                    .setAdminName("pre_screener_form")
                    .setAdminDescription("pre_screener_form")
                    .setExternalLink("https://usa.gov")
                    .setDisplayMode(DisplayMode.PUBLIC)
                    .setProgramType(ProgramType.PRE_SCREENER_FORM)
                    .setEligibilityIsGating(false)
                    .setLoginOnly(false)
                    .setAcls(new ProgramAcls())
                    .setCategories(ImmutableList.of())
                    .setApplicationSteps(
                        ImmutableList.of(new ApplicationStep("title", "description")))
                    .setBridgeDefinitions(ImmutableMap.of())
                    .build())
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();
    versionRepository.publishNewSynchronizedVersion();

    answerNameQuestion(
        question,
        "Taylor",
        "Allison",
        "Swift",
        "I",
        preScreenerForm.getProgramDefinition().getBlockDefinitionByIndex(0).orElseThrow().id(),
        applicant.id,
        preScreenerForm.id);

    // We need at least one application for the ApplicantService to bother filling eligibility
    // statuses. It doesn't have to be the same one we're filling out.
    applicationRepository
        .createOrUpdateDraft(applicant.id, ProgramBuilder.newActiveProgram("throwaway").build().id)
        .toCompletableFuture()
        .join();

    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());
    assertThat(matchingProgramIds).doesNotContain(preScreenerForm.id);
  }

  @Test
  public void maybeEligibleProgramsForApplicant_includesProgramsWithoutEligibilityConditions() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up program and answer question
    NameQuestionDefinition question = createNameQuestion("question");
    ProgramModel testProgramWithNoEligibilityConditions =
        ProgramBuilder.newDraftProgram("test_program_with_no_eligibility_conditions")
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .build();
    versionRepository.publishNewSynchronizedVersion();

    answerNameQuestion(
        question,
        "Taylor",
        "Allison",
        "Swift",
        "I",
        testProgramWithNoEligibilityConditions
            .getProgramDefinition()
            .getBlockDefinitionByIndex(0)
            .orElseThrow()
            .id(),
        applicant.id,
        testProgramWithNoEligibilityConditions.id);

    // We need at least one application for the ApplicantService to bother filling eligibility
    // statuses. It doesn't have to be the same one we're filling out.
    applicationRepository
        .createOrUpdateDraft(applicant.id, ProgramBuilder.newActiveProgram("throwaway").build().id)
        .toCompletableFuture()
        .join();

    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());
    assertThat(matchingProgramIds).contains(testProgramWithNoEligibilityConditions.id);
  }

  @Test
  public void maybeEligibleProgramsForApplicant_includesProgramsWithNoAnsweredQuestions() {
    // Set up applicant
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Set up program and don't answer question
    NameQuestionDefinition question = createNameQuestion("question");
    EligibilityDefinition questionEligibilityDefinition =
        createEligibilityDefinition(question, "Taylor");
    ProgramModel testProgramWithNoEligibilityConditions =
        ProgramBuilder.newDraftProgram("test_program_with_no_eligibility_conditions")
            .withBlock()
            .withRequiredQuestionDefinition(question)
            .withEligibilityDefinition(questionEligibilityDefinition)
            .build();

    // We need at least one application for the ApplicantService to bother filling eligibility
    // statuses. It doesn't have to be the same one we're filling out.
    applicationRepository
        .createOrUpdateDraft(applicant.id, ProgramBuilder.newActiveProgram("throwaway").build().id)
        .toCompletableFuture()
        .join();

    // Publish version and fetch results
    versionRepository.publishNewSynchronizedVersion();
    var result =
        subject
            .maybeEligibleProgramsForApplicant(
                applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    var matchingProgramIds =
        result.stream().map(pd -> pd.program().id()).collect(ImmutableList.toImmutableList());
    assertThat(matchingProgramIds).contains(testProgramWithNoEligibilityConditions.id);
  }

  private void addStatusEvent(
      ApplicationModel application, StatusDefinitions.Status status, AccountModel actorAccount) {
    applicationEventRepository
        .insertStatusEvent(
            application,
            Optional.of(actorAccount),
            StatusEvent.builder().setStatusText(status.statusText()).setEmailSent(false).build())
        .toCompletableFuture()
        .join();
    application.refresh();
  }

  private void addStatusEvent(
      ApplicationModel application,
      StatusDefinitions.Status status,
      AccountModel actorAccount,
      Instant createTime) {
    addStatusEvent(application, status, actorAccount);

    ApplicationEventModel mostRecentEvent =
        DB.getDefault()
            .find(ApplicationEventModel.class)
            .orderBy("create_time desc")
            .setMaxRows(1)
            .findOne();
    mostRecentEvent.setCreateTimeForTest(createTime).save();
  }

  private void answerNameQuestion(
      NameQuestionDefinition questionDefinition,
      String firstName,
      String middleName,
      String lastName,
      String nameSuffix,
      Long blockId,
      long applicantId,
      long programId) {
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), firstName)
            .put(questionPath.join(Scalar.MIDDLE_NAME).toString(), middleName)
            .put(questionPath.join(Scalar.LAST_NAME).toString(), lastName)
            .put(questionPath.join(Scalar.NAME_SUFFIX).toString(), nameSuffix)
            .build();
    subject
        .stageAndUpdateIfValid(
            applicantId,
            programId,
            Long.toString(blockId),
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
  }

  private NameQuestionDefinition createNameQuestion(String name) {
    return (NameQuestionDefinition)
        questionService
            .create(
                new NameQuestionDefinition(
                    QuestionDefinitionConfig.builder()
                        .setName(name)
                        .setDescription("description")
                        .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                        .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                        .build()))
            .getResult();
  }

  private NameQuestionDefinition createPaiNameQuestion(String name) {
    return (NameQuestionDefinition)
        questionService
            .create(
                new NameQuestionDefinition(
                    QuestionDefinitionConfig.builder()
                        .setName(name)
                        .setDescription("description")
                        .setQuestionText(LocalizedStrings.of(Locale.US, "question?"))
                        .setQuestionHelpText(LocalizedStrings.of(Locale.US, "help text"))
                        .setPrimaryApplicantInfoTags(
                            ImmutableSet.of(PrimaryApplicantInfoTag.APPLICANT_NAME))
                        .build()))
            .getResult();
  }

  private ApplicantModel createApplicantWithPrimaryApplicantInfo(
      String firstName, String lastName) {
    ApplicantModel applicant = createTestApplicant();
    applicant.setFirstName(firstName).setLastName(lastName).save();
    return accountRepository.lookupApplicantSync(applicant.id).get();
  }

  private Optional<Boolean> unappliedEligibility(
      ApplicantService.ApplicationPrograms result, long programId) {
    return result.unapplied().stream()
        .filter(programData -> programData.program().id() == programId)
        .findFirst()
        .orElseThrow()
        .isProgramMaybeEligible();
  }

  private void createQuestions() {
    questionDefinition = createNameQuestion("name");
  }

  private void createProgram() {
    createProgram(questionDefinition);
  }

  private void createProgram(QuestionDefinition... questions) {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.copyOf(questions))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();
  }

  private void createProgramWithStatusDefinitions(StatusDefinitions statuses) {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(questionDefinition))
            .buildDefinition();
    repo.createOrUpdateStatusDefinitions(programDefinition.adminName(), statuses);
    versionRepository.publishNewSynchronizedVersion();
  }

  private void createProgramWithOptionalQuestion(QuestionDefinition question) {
    programDefinition =
        ProgramBuilder.newDraftProgram("test program", "desc")
            .withBlock()
            .withOptionalQuestion(question)
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();
  }

  /**
   * @param question Question to use for eligibility definition
   * @param eligibleFirstName Value to use as the eligible answer
   * @return An eligibility definition with a {@link NameQuestionDefinition} and an eligibility
   *     condition requiring the question's {@code Scalar.FIRST_NAME} be the provided value.
   */
  private EligibilityDefinition createEligibilityDefinition(
      NameQuestionDefinition question, String eligibleFirstName) {
    return EligibilityDefinition.builder()
        .setPredicate(
            PredicateDefinition.create(
                PredicateExpressionNode.create(
                    LeafOperationExpressionNode.create(
                        question.getId(),
                        Scalar.FIRST_NAME,
                        Operator.EQUAL_TO,
                        PredicateValue.of(eligibleFirstName))),
                PredicateAction.ELIGIBLE_BLOCK))
        .build();
  }

  /**
   * @param question Question to use for the eligibility definition
   * @return An eligibility definition with a {@link NameQuestionDefinition} and an eligibility
   *     condition requiring the question's {@code Scalar.FIRST_NAME} be "eligible name".
   */
  private EligibilityDefinition createEligibilityDefinition(NameQuestionDefinition question) {
    return createEligibilityDefinition(question, "eligible name");
  }

  /**
   * Makes a program with a {@link NameQuestionDefinition} and an eligibility condition that the
   * question's {@code Scalar.FIRST_NAME} be "eligible name"
   */
  private void createProgramWithEligibility(NameQuestionDefinition question) {
    EligibilityDefinition eligibilityDef =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            question.getId(),
                            Scalar.FIRST_NAME,
                            Operator.EQUAL_TO,
                            PredicateValue.of("eligible name"))),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    programDefinition =
        ProgramBuilder.newActiveProgram("test program", "desc")
            .withBlock()
            .withRequiredQuestionDefinitions(ImmutableList.of(question))
            .withEligibilityDefinition(eligibilityDef)
            .buildDefinition();
  }

  private Messages getMessages(Locale locale) {
    return messagesApi.preferred(ImmutableSet.of(Lang.forCode(locale.toLanguageTag())));
  }

  @Test
  public void getCorrectedAddress_whenSuccessfullyApplyingACorrectedAddress()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException,
          ExecutionException,
          InterruptedException {
    // Arrange
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newDraftProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();
    QuestionDefinition questionDefinition = blockDefinition.getQuestionDefinition(0);

    programService.setProgramQuestionDefinitionAddressCorrectionEnabled(
        program.id,
        blockDefinition.id(),
        questionDefinition.getId(),
        /* addressCorrectionEnabled= */ true);

    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(questionDefinition, applicant, applicantData, Optional.empty());
    AddressQuestion addressQuestion = applicantQuestion.createAddressQuestion();

    AddressSuggestion addressSuggestion1 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("123 Some St")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(100)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(1.0)
                    .setLongitude(1.1)
                    .setWellKnownId(2)
                    .build())
            .setSingleLineAddress("123 Some St Seattle, WA 99999")
            .build();

    AddressSuggestion addressSuggestion2 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("456 Any Ave")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(90)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(3.0)
                    .setLongitude(3.1)
                    .setWellKnownId(4)
                    .build())
            .setSingleLineAddress("456 Any Ave Seattle, WA 99999")
            .build();

    ImmutableList<AddressSuggestion> addressSuggestionList =
        ImmutableList.of(addressSuggestion1, addressSuggestion2);
    Address address = addressSuggestion1.getAddress();
    AddressLocation addressLocation = addressSuggestion1.getLocation();

    // Act
    ImmutableMap<String, String> correctedAddress =
        subject
            .getCorrectedAddress(
                applicant.id,
                program.id,
                String.valueOf(blockDefinition.id()),
                Optional.of(addressSuggestion1.getSingleLineAddress()),
                addressSuggestionList)
            .toCompletableFuture()
            .get();

    // Assert
    assertThat(correctedAddress.get(addressQuestion.getStreetPath().toString()))
        .isEqualTo(address.getStreet());
    assertThat(correctedAddress.get(addressQuestion.getLine2Path().toString()))
        .isEqualTo(address.getLine2());
    assertThat(correctedAddress.get(addressQuestion.getCityPath().toString()))
        .isEqualTo(address.getCity());
    assertThat(correctedAddress.get(addressQuestion.getStatePath().toString()))
        .isEqualTo(address.getState());
    assertThat(correctedAddress.get(addressQuestion.getZipPath().toString()))
        .isEqualTo(address.getZip());
    assertThat(correctedAddress.get(addressQuestion.getLatitudePath().toString()))
        .isEqualTo(Double.toString(addressLocation.getLatitude()));
    assertThat(correctedAddress.get(addressQuestion.getLongitudePath().toString()))
        .isEqualTo(Double.toString(addressLocation.getLongitude()));
    assertThat(correctedAddress.get(addressQuestion.getWellKnownIdPath().toString()))
        .isEqualTo(Integer.toString(addressLocation.getWellKnownId()));
    assertThat(correctedAddress.get(addressQuestion.getCorrectedPath().toString()))
        .isEqualTo(CorrectedAddressState.CORRECTED.getSerializationFormat());
  }

  @Test
  public void getCorrectedAddress_whenUserChooseToKeepTheAddressOriginallyEntered()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException,
          ExecutionException,
          InterruptedException {
    // Arrange
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newDraftProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();
    QuestionDefinition questionDefinition = blockDefinition.getQuestionDefinition(0);

    programService.setProgramQuestionDefinitionAddressCorrectionEnabled(
        program.id,
        blockDefinition.id(),
        questionDefinition.getId(),
        /* addressCorrectionEnabled= */ true);

    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(questionDefinition, applicant, applicantData, Optional.empty());
    AddressQuestion addressQuestion = applicantQuestion.createAddressQuestion();

    AddressSuggestion addressSuggestion1 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("123 Some St")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(100)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(1.0)
                    .setLongitude(1.1)
                    .setWellKnownId(2)
                    .build())
            .setSingleLineAddress("123 Some St Seattle, WA 99999")
            .build();

    AddressSuggestion addressSuggestion2 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("456 Any Ave")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(90)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(3.0)
                    .setLongitude(3.1)
                    .setWellKnownId(4)
                    .build())
            .setSingleLineAddress("456 Any Ave Seattle, WA 99999")
            .build();

    ImmutableList<AddressSuggestion> addressSuggestionList =
        ImmutableList.of(addressSuggestion1, addressSuggestion2);

    // Act
    ImmutableMap<String, String> correctedAddress =
        subject
            .getCorrectedAddress(
                applicant.id,
                program.id,
                String.valueOf(blockDefinition.id()),
                Optional.of(AddressCorrectionBlockView.USER_KEEPING_ADDRESS_VALUE),
                addressSuggestionList)
            .toCompletableFuture()
            .get();

    // Assert
    assertThat(correctedAddress.get(addressQuestion.getCorrectedPath().toString()))
        .isEqualTo(CorrectedAddressState.AS_ENTERED_BY_USER.getSerializationFormat());
  }

  @Test
  public void getCorrectedAddress_whenExternalCorrectionFails()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException,
          ExecutionException,
          InterruptedException {
    // Arrange
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newDraftProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();
    QuestionDefinition questionDefinition = blockDefinition.getQuestionDefinition(0);

    programService.setProgramQuestionDefinitionAddressCorrectionEnabled(
        program.id,
        blockDefinition.id(),
        questionDefinition.getId(),
        /* addressCorrectionEnabled= */ true);

    ApplicantQuestion applicantQuestion =
        new ApplicantQuestion(questionDefinition, applicant, applicantData, Optional.empty());
    AddressQuestion addressQuestion = applicantQuestion.createAddressQuestion();

    AddressSuggestion addressSuggestion1 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("123 Some St")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(100)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(1.0)
                    .setLongitude(1.1)
                    .setWellKnownId(2)
                    .build())
            .setSingleLineAddress("123 Some St Seattle, WA 99999")
            .build();

    AddressSuggestion addressSuggestion2 =
        AddressSuggestion.builder()
            .setAddress(
                Address.builder()
                    .setStreet("456 Any Ave")
                    .setLine2("")
                    .setCity("Seattle")
                    .setState("WA")
                    .setZip("99999")
                    .build())
            .setScore(90)
            .setLocation(
                AddressLocation.builder()
                    .setLatitude(3.0)
                    .setLongitude(3.1)
                    .setWellKnownId(4)
                    .build())
            .setSingleLineAddress("456 Any Ave Seattle, WA 99999")
            .build();

    ImmutableList<AddressSuggestion> addressSuggestionList =
        ImmutableList.of(addressSuggestion1, addressSuggestion2);

    // Act - Tests with invalid value
    ImmutableMap<String, String> correctedAddress =
        subject
            .getCorrectedAddress(
                applicant.id,
                program.id,
                String.valueOf(blockDefinition.id()),
                Optional.of("asdf"),
                addressSuggestionList)
            .toCompletableFuture()
            .get();

    // Assert
    assertThat(correctedAddress.get(addressQuestion.getCorrectedPath().toString()))
        .isEqualTo(CorrectedAddressState.FAILED.getSerializationFormat());

    // Act - Tests with null
    ImmutableMap<String, String> correctedAddressWithNull =
        subject
            .getCorrectedAddress(
                applicant.id,
                program.id,
                String.valueOf(blockDefinition.id()),
                Optional.ofNullable(null),
                addressSuggestionList)
            .toCompletableFuture()
            .get();

    // Assert
    assertThat(correctedAddressWithNull.get(addressQuestion.getCorrectedPath().toString()))
        .isEqualTo(CorrectedAddressState.FAILED.getSerializationFormat());
  }

  @Test
  public void getFirstAddressCorrectionEnabledApplicantQuestion_isSuccessful()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException {
    // Arrange
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newDraftProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();
    QuestionDefinition questionDefinition = blockDefinition.getQuestionDefinition(0);

    programService.setProgramQuestionDefinitionAddressCorrectionEnabled(
        program.id,
        blockDefinition.id(),
        questionDefinition.getId(),
        /* addressCorrectionEnabled= */ true);

    programDefinition = programService.getFullProgramDefinition(program.id);
    blockDefinition = programDefinition.getBlockDefinition(blockDefinition.id());

    Block block =
        new Block(
            String.valueOf(blockDefinition.id()),
            blockDefinition,
            applicant,
            applicantData,
            Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);

    // Act
    ApplicantQuestion applicantQuestionNew =
        subject.getFirstAddressCorrectionEnabledApplicantQuestion(block);

    // Assert
    assertThat(applicantQuestionNew.isAddressCorrectionEnabled()).isTrue();
  }

  @Test
  public void getFirstAddressCorrectionEnabledApplicantQuestion_fails() {
    // Arrange
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newActiveProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();

    Block block =
        new Block(
            String.valueOf(blockDefinition.id()),
            blockDefinition,
            applicant,
            applicantData,
            Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);

    // Act & Assert
    assertThatExceptionOfType(RuntimeException.class)
        .isThrownBy(() -> subject.getFirstAddressCorrectionEnabledApplicantQuestion(block))
        .withMessageContaining(
            "Expected to find an address with address correction enabled in block");
  }

  /* Creates a program with an address question with address correction enabled,
   * creates an applicant, creates a block with the given address, then returns
   * the block for use in getAddressSuggestionGroup.
   */
  public Block createProgramAndBlockWithAddress(String address)
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    ApplicantData applicantData =
        accountRepository.lookupApplicantSync(applicant.id).get().getApplicantData();
    QuestionModel question = testQuestionBank.addressApplicantAddress();

    ProgramModel program =
        ProgramBuilder.newDraftProgram("program")
            .withBlock()
            .withRequiredQuestion(question)
            .build();
    repo.createOrUpdateStatusDefinitions(
        program.getProgramDefinition().adminName(),
        new StatusDefinitions(ImmutableList.of(APPROVED_STATUS)));

    BlockDefinition blockDefinition =
        program.getProgramDefinition().blockDefinitions().stream().findFirst().get();
    QuestionDefinition questionDefinition = blockDefinition.getQuestionDefinition(0);

    programService.setProgramQuestionDefinitionAddressCorrectionEnabled(
        program.id,
        blockDefinition.id(),
        questionDefinition.getId(),
        /* addressCorrectionEnabled= */ true);

    programDefinition = programService.getFullProgramDefinition(program.id);
    blockDefinition = programDefinition.getBlockDefinition(blockDefinition.id());

    Block block =
        new Block(
            String.valueOf(blockDefinition.id()),
            blockDefinition,
            applicant,
            applicantData,
            Optional.empty(),
            /* enumeratorImprovementsEnabled= */ false);

    // update address so values aren't empty
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(Path.create("applicant.applicant_address").join(Scalar.STREET).toString(), address)
            .put(Path.create("applicant.applicant_address").join(Scalar.CITY).toString(), "City")
            .put(Path.create("applicant.applicant_address").join(Scalar.STATE).toString(), "State")
            .put(Path.create("applicant.applicant_address").join(Scalar.ZIP).toString(), "55555")
            .build();

    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            block.getId(),
            updates,
            true,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();

    ApplicantModel applicantAfter = accountRepository.lookupApplicantSync(applicant.id).get();
    ApplicantData applicantDataAfter = applicantAfter.getApplicantData();

    return new Block(
        String.valueOf(blockDefinition.id()),
        blockDefinition,
        applicantAfter,
        applicantDataAfter,
        Optional.empty(),
        /* enumeratorImprovementsEnabled= */ false);
  }

  @Test
  public void getAddressSuggestionGroup_isSuccessful()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException {
    Block block = createProgramAndBlockWithAddress("Legit Address");
    AddressSuggestionGroup addressSuggestionGroup =
        subject.getAddressSuggestionGroup(block).toCompletableFuture().join();
    assertThat(addressSuggestionGroup.getAddressSuggestions().size()).isEqualTo(4);
  }

  @Test
  public void getAddressSuggestionGroup_noSuggestions()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException {
    Block block = createProgramAndBlockWithAddress("Bogus Address");
    AddressSuggestionGroup addressSuggestionGroup =
        subject.getAddressSuggestionGroup(block).toCompletableFuture().join();
    assertThat(addressSuggestionGroup.getAddressSuggestions().size()).isEqualTo(0);
  }

  @Test
  public void getAddressSuggestionGroup_errorFromService()
      throws ProgramBlockDefinitionNotFoundException,
          ProgramNotFoundException,
          ProgramQuestionDefinitionNotFoundException,
          ProgramQuestionDefinitionInvalidException {
    Block block = createProgramAndBlockWithAddress("Error Address");
    AddressSuggestionGroup addressSuggestionGroup =
        subject.getAddressSuggestionGroup(block).toCompletableFuture().join();
    assertThat(addressSuggestionGroup.getAddressSuggestions().size()).isEqualTo(0);
  }

  @Test
  public void getApplicantMayBeEligibleStatus() {
    programDefinition =
        createProgramWithNongatingEligibility(
            questionService, versionRepository, questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Applicant's answer is ineligible.
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Ineligible answer")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "irrelevant answer")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    applicant = accountRepository.lookupApplicantSync(applicant.id).get();

    assertThat(subject.getApplicantMayBeEligibleStatus(applicant, programDefinition).get())
        .isFalse();

    // Applicant' answer gets changed to an eligible answer.
    questionPath = ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "eligible name")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    applicant = accountRepository.lookupApplicantSync(applicant.id).get();

    assertThat(subject.getApplicantMayBeEligibleStatus(applicant, programDefinition).get())
        .isTrue();
  }

  @Test
  public void getApplicantMayBeEligibleStatus_usesPrimaryApplicantInfoName() {
    NameQuestionDefinition paiNameQuestion = createPaiNameQuestion("pai_name");
    ProgramDefinition paiProgram =
        ProgramBuilder.newDraftProgram("pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(paiNameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(paiNameQuestion, "Taylor"))
            .buildDefinition();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Jordan", "Lee");

    assertThat(subject.getApplicantMayBeEligibleStatus(applicant, paiProgram).get()).isFalse();

    applicant.setFirstName("Taylor").save();
    applicant = accountRepository.lookupApplicantSync(applicant.id).get();
    assertThat(subject.getApplicantMayBeEligibleStatus(applicant, paiProgram).get()).isTrue();
  }

  @Test
  public void
      relevantProgramsForApplicant_setsEligibilityFromPrimaryApplicantInfoWithoutApplications() {
    NameQuestionDefinition paiNameQuestion = createPaiNameQuestion("pai_name");
    ProgramModel paiProgram =
        ProgramBuilder.newDraftProgram("pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(paiNameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(paiNameQuestion, "Taylor"))
            .build();
    QuestionModel numberQuestion = testQuestionBank.numberApplicantJugglingNumber();
    EligibilityDefinition numberEligibility =
        EligibilityDefinition.builder()
            .setPredicate(
                PredicateDefinition.create(
                    PredicateExpressionNode.create(
                        LeafOperationExpressionNode.create(
                            numberQuestion.id,
                            Scalar.NUMBER,
                            Operator.EQUAL_TO,
                            PredicateValue.of(5L))),
                    PredicateAction.ELIGIBLE_BLOCK))
            .build();
    ProgramModel numberProgram =
        ProgramBuilder.newDraftProgram("number eligibility program")
            .withBlock()
            .withRequiredQuestion(numberQuestion)
            .withEligibilityDefinition(numberEligibility)
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Jordan", "Lee");

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(unappliedEligibility(result, paiProgram.id)).contains(false);
    assertThat(unappliedEligibility(result, numberProgram.id)).isEmpty();
  }

  @Test
  public void
      relevantProgramsForApplicant_setsEligibleTagFromPrimaryApplicantInfoWithoutApplications() {
    NameQuestionDefinition paiNameQuestion = createPaiNameQuestion("pai_name");
    ProgramModel paiProgram =
        ProgramBuilder.newDraftProgram("pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(paiNameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(paiNameQuestion, "Taylor"))
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Taylor", "Lee");

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(unappliedEligibility(result, paiProgram.id)).contains(true);
  }

  @Test
  public void
      relevantProgramsForApplicant_primaryApplicantInfoDoesNotSetEligibilityForNonPaiQuestion() {
    NameQuestionDefinition nameQuestion = createNameQuestion("non_pai_name");
    ProgramModel program =
        ProgramBuilder.newDraftProgram("non pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(nameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(nameQuestion, "Taylor"))
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Jordan", "Lee");

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(unappliedEligibility(result, program.id)).isEmpty();
  }

  @Test
  public void relevantProgramsForApplicant_applicantDataOverridesPrimaryApplicantInfo() {
    NameQuestionDefinition paiNameQuestion = createPaiNameQuestion("pai_name");
    ProgramModel paiProgram =
        ProgramBuilder.newDraftProgram("pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(paiNameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(paiNameQuestion, "Taylor"))
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Jordan", "Lee");
    Path questionPath = ApplicantData.APPLICANT_PATH.join(paiNameQuestion.getQuestionPathSegment());
    applicant.getApplicantData().putString(questionPath.join(Scalar.FIRST_NAME), "Taylor");
    applicant.getApplicantData().putString(questionPath.join(Scalar.LAST_NAME), "Lee");
    applicant.save();
    applicant = accountRepository.lookupApplicantSync(applicant.id).get();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(unappliedEligibility(result, paiProgram.id)).contains(true);
  }

  @Test
  public void
      relevantProgramsForApplicant_setsEligibilityFromPrimaryApplicantInfoWhenOtherApplicationExists() {
    NameQuestionDefinition paiNameQuestion = createPaiNameQuestion("pai_name");
    ProgramModel paiProgram =
        ProgramBuilder.newDraftProgram("pai eligibility program")
            .withBlock()
            .withRequiredQuestionDefinition(paiNameQuestion)
            .withEligibilityDefinition(createEligibilityDefinition(paiNameQuestion, "Taylor"))
            .build();
    versionRepository.publishNewSynchronizedVersion();

    ApplicantModel applicant = createApplicantWithPrimaryApplicantInfo("Jordan", "Lee");
    applicationRepository
        .createOrUpdateDraft(applicant.id, ProgramBuilder.newActiveProgram("throwaway").build().id)
        .toCompletableFuture()
        .join();

    ApplicantService.ApplicationPrograms result =
        subject
            .relevantProgramsForApplicant(applicant.id, trustedIntermediaryProfile, fakeRequest())
            .toCompletableFuture()
            .join();

    assertThat(unappliedEligibility(result, paiProgram.id)).contains(false);
  }

  @Test
  public void getApplicationEligibilityStatus() {
    programDefinition =
        createProgramWithNongatingEligibility(
            questionService, versionRepository, questionDefinition);
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Application is submitted with an ineligible answer.
    Path questionPath =
        ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    ImmutableMap<String, String> updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "Ineligible answer")
            .put(questionPath.join(Scalar.LAST_NAME).toString(), "irrelevant answer")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    Request request = fakeRequest();

    ApplicationModel ineligibleApplication =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    // Application is re-submitted with eligible answers.
    questionPath = ApplicantData.APPLICANT_PATH.join(questionDefinition.getQuestionPathSegment());
    updates =
        ImmutableMap.<String, String>builder()
            .put(questionPath.join(Scalar.FIRST_NAME).toString(), "eligible name")
            .build();
    subject
        .stageAndUpdateIfValid(
            applicant.id,
            programDefinition.id(),
            "1",
            updates,
            false,
            false,
            /* apiBridgeEnabled= */ false,
            /* enumeratorImprovementsEnabled= */ false)
        .toCompletableFuture()
        .join();
    ApplicationModel eligibleApplication =
        subject
            .submitApplication(
                applicant.id,
                programDefinition.id(),
                trustedIntermediaryProfile,
                request,
                /* answerOptionScoringEnabled= */ false)
            .toCompletableFuture()
            .join();

    // First application still evaluates to ineligible.
    assertThat(
            subject.getApplicationEligibilityStatus(ineligibleApplication, programDefinition).get())
        .isFalse();
    assertThat(ineligibleApplication.getEligibilityDetermination())
        .isEqualTo(EligibilityDetermination.INELIGIBLE);
    // Re-submission evaluates to eligible.
    assertThat(
            subject.getApplicationEligibilityStatus(eligibleApplication, programDefinition).get())
        .isTrue();
    assertThat(eligibleApplication.getEligibilityDetermination())
        .isEqualTo(EligibilityDetermination.ELIGIBLE);
  }

  @Test
  public void getLatestProgramId() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    ProgramModel activeProgram =
        ProgramBuilder.newActiveProgram("program-a", "desc")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();

    // Start a draft application for the program
    applicationRepository
        .createOrUpdateDraft(applicant.id, activeProgram.id)
        .toCompletableFuture()
        .join();
    Optional<Long> result =
        subject
            .getLatestProgramId(activeProgram.getSlug(), applicant.id)
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(activeProgram.id);

    // Submit the application for the program
    applicationRepository
        .submitApplication(
            applicant, activeProgram, Optional.empty(), EligibilityDetermination.NOT_COMPUTED)
        .toCompletableFuture()
        .join();
    result =
        subject
            .getLatestProgramId(activeProgram.getSlug(), applicant.id)
            .toCompletableFuture()
            .join();
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(activeProgram.id);
  }

  @Test
  public void getLatestProgramId_whenProgramVersionChanges() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    // Create initial active program version
    ProgramModel originalProgram = ProgramBuilder.newActiveProgram("program a", "desc").build();

    // Start a draft application for the original program
    applicationRepository
        .createOrUpdateDraft(applicant.id, originalProgram.id)
        .toCompletableFuture()
        .join();

    // Create a new draft version of the program
    ProgramBuilder.newDraftProgram("program a", "desc").build();

    // Publish the new version, making it active
    versionRepository.publishNewSynchronizedVersion();

    // Get the latest draft application for "program a"
    Optional<Long> result =
        subject
            .getLatestProgramId(originalProgram.getSlug(), applicant.id)
            .toCompletableFuture()
            .join();

    // Verify the draft application is still associated with the original program version
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(originalProgram.id);
  }

  @Test
  public void getLatestProgramId_whenNoApplication() {
    ApplicantModel applicant = subject.createApplicant().toCompletableFuture().join();
    applicant.setAccount(resourceCreator.insertAccount());
    applicant.save();

    ProgramModel program =
        ProgramBuilder.newActiveProgram("program", "desc")
            .withBlock()
            .withRequiredQuestion(testQuestionBank.nameApplicantName())
            .build();

    Optional<Long> result =
        subject.getLatestProgramId(program.getSlug(), applicant.id).toCompletableFuture().join();

    assertThat(result).isEmpty();
  }
}
