package controllers.ti;

import static play.mvc.Results.forbidden;
import static play.mvc.Results.notFound;
import static play.mvc.Results.ok;
import static play.mvc.Results.redirect;
import static play.mvc.Results.unauthorized;

import auth.Authorizers;
import auth.CiviFormProfile;
import auth.ProfileUtils;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import controllers.BadRequestException;
import controllers.FlashKey;
import forms.TiClientInfoForm;
import java.util.Optional;
import javax.inject.Inject;
import mapping.trustedintermediary.TrustedIntermediaryAccountSettingsPageMapper;
import mapping.trustedintermediary.TrustedIntermediaryAddClientPageMapper;
import mapping.trustedintermediary.TrustedIntermediaryClientListPageMapper;
import mapping.trustedintermediary.TrustedIntermediaryEditClientPageMapper;
import models.AccountModel;
import models.TrustedIntermediaryGroupModel;
import org.pac4j.play.java.Secure;
import play.data.Form;
import play.data.FormFactory;
import play.i18n.MessagesApi;
import play.mvc.Http;
import play.mvc.Result;
import repository.AccountRepository;
import repository.ApplicationRepository;
import repository.SearchParameters;
import services.DateConverter;
import services.applicant.exception.ApplicantNotFoundException;
import services.pagination.PaginationInfo;
import services.program.ProgramService;
import services.settings.SettingsManifest;
import services.ti.AddNewApplicantReturnObject;
import services.ti.TrustedIntermediarySearchResult;
import services.ti.TrustedIntermediaryService;
import views.trustedintermediary.TrustedIntermediaryAccountSettingsPageView;
import views.trustedintermediary.TrustedIntermediaryAccountSettingsPageViewModel;
import views.trustedintermediary.TrustedIntermediaryAddClientPageView;
import views.trustedintermediary.TrustedIntermediaryAddClientPageViewModel;
import views.trustedintermediary.TrustedIntermediaryClientListPageView;
import views.trustedintermediary.TrustedIntermediaryClientListPageViewModel;
import views.trustedintermediary.TrustedIntermediaryEditClientPageView;
import views.trustedintermediary.TrustedIntermediaryEditClientPageViewModel;

/**
 * Controller for handling methods for an trusted intermediary managing their clients and applying
 * to programs on behalf of them.
 */
public final class TrustedIntermediaryController {

  private static final int PAGE_SIZE = 10;
  private final ProfileUtils profileUtils;
  private final AccountRepository accountRepository;
  private final ApplicationRepository applicationRepository;
  private final MessagesApi messagesApi;
  private final FormFactory formFactory;
  private final TrustedIntermediaryService tiService;
  private final SettingsManifest settingsManifest;
  private final TrustedIntermediaryClientListPageView tiClientListPageView;
  private final TrustedIntermediaryAccountSettingsPageView tiAccountSettingsPageView;
  private final TrustedIntermediaryAddClientPageView tiAddClientPageView;
  private final TrustedIntermediaryEditClientPageView tiEditClientPageView;
  private final ProgramService programService;
  private final DateConverter dateConverter;

  @Inject
  public TrustedIntermediaryController(
      ProfileUtils profileUtils,
      AccountRepository accountRepository,
      ApplicationRepository applicationRepository,
      FormFactory formFactory,
      MessagesApi messagesApi,
      TrustedIntermediaryService tiService,
      SettingsManifest settingsManifest,
      TrustedIntermediaryClientListPageView tiClientListPageView,
      TrustedIntermediaryAccountSettingsPageView tiAccountSettingsPageView,
      TrustedIntermediaryAddClientPageView tiAddClientPageView,
      TrustedIntermediaryEditClientPageView tiEditClientPageView,
      ProgramService programService,
      DateConverter dateConverter) {
    this.profileUtils = Preconditions.checkNotNull(profileUtils);
    this.accountRepository = Preconditions.checkNotNull(accountRepository);
    this.applicationRepository = Preconditions.checkNotNull(applicationRepository);
    this.formFactory = Preconditions.checkNotNull(formFactory);
    this.messagesApi = Preconditions.checkNotNull(messagesApi);
    this.tiService = Preconditions.checkNotNull(tiService);
    this.settingsManifest = Preconditions.checkNotNull(settingsManifest);
    this.tiClientListPageView = Preconditions.checkNotNull(tiClientListPageView);
    this.tiAccountSettingsPageView = Preconditions.checkNotNull(tiAccountSettingsPageView);
    this.tiAddClientPageView = Preconditions.checkNotNull(tiAddClientPageView);
    this.tiEditClientPageView = Preconditions.checkNotNull(tiEditClientPageView);
    this.programService = Preconditions.checkNotNull(programService);
    this.dateConverter = Preconditions.checkNotNull(dateConverter);
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result dashboard(
      Http.Request request,
      Optional<String> nameQuery,
      Optional<String> dayQuery,
      Optional<String> monthQuery,
      Optional<String> yearQuery,
      Optional<Integer> page) {
    if (page.isEmpty()) {
      return redirect(
          routes.TrustedIntermediaryController.dashboard(
              nameQuery, dayQuery, monthQuery, yearQuery, Optional.of(1)));
    }
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);
    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);
    if (trustedIntermediaryGroup.isEmpty()) {
      return notFound();
    }
    SearchParameters searchParameters =
        SearchParameters.builder()
            .setNameQuery(nameQuery)
            .setDayQuery(dayQuery)
            .setMonthQuery(monthQuery)
            .setYearQuery(yearQuery)
            .build();
    TrustedIntermediarySearchResult trustedIntermediarySearchResult =
        tiService.getManagedAccounts(searchParameters, trustedIntermediaryGroup.get());
    if (!trustedIntermediarySearchResult.isSuccessful()) {
      throw new BadRequestException(trustedIntermediarySearchResult.errorMessage().get());
    }
    PaginationInfo<AccountModel> pageInfo =
        PaginationInfo.paginate(trustedIntermediarySearchResult.accounts(), PAGE_SIZE, page.get());

    ImmutableSet<Long> applicantIds =
        pageInfo.getPageItems().stream()
            .flatMap(account -> account.representativeApplicant().stream())
            .map(applicant -> applicant.id)
            .collect(ImmutableSet.toImmutableSet());
    ImmutableListMultimap<Long, Long> activeProgramIdsByApplicant =
        applicationRepository.getActiveApplicationProgramIdsByApplicant(applicantIds);
    ImmutableMap<Long, String> programNamesById =
        programService.getDefaultLocalizedProgramNames(activeProgramIdsByApplicant.values());

    TrustedIntermediaryClientListPageViewModel model =
        new TrustedIntermediaryClientListPageMapper()
            .map(
                trustedIntermediaryGroup.get(),
                pageInfo.getPageItems(),
                pageInfo.getPageCount(),
                pageInfo.getPage(),
                searchParameters,
                settingsManifest.getBaseUrl().orElse(""),
                activeProgramIdsByApplicant,
                programNamesById,
                dateConverter,
                request.flash().get(FlashKey.ERROR));
    return ok(tiClientListPageView.render(request, model)).as(Http.MimeTypes.HTML);
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result accountSettings(Http.Request request) {
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);
    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);

    if (trustedIntermediaryGroup.isEmpty()) {
      return notFound();
    }

    TrustedIntermediaryAccountSettingsPageViewModel model =
        new TrustedIntermediaryAccountSettingsPageMapper()
            .map(
                trustedIntermediaryGroup.get(),
                settingsManifest.getBaseUrl().orElse(""),
                request.flash().get(FlashKey.ERROR));
    return ok(tiAccountSettingsPageView.render(request, model)).as(Http.MimeTypes.HTML);
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result showAddClientForm(Long id, Http.Request request) {
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);
    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);
    if (trustedIntermediaryGroup.isEmpty()) {
      return notFound();
    }
    if (!trustedIntermediaryGroup.get().id.equals(id)) {
      return unauthorized();
    }

    return renderAddClientPage(
        request,
        trustedIntermediaryGroup.get(),
        /* submittedForm= */ Optional.empty(),
        /* newClientApplicantId= */ Optional.empty());
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result showEditClientForm(Long accountId, Http.Request request) {
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);
    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);
    if (trustedIntermediaryGroup.isEmpty()) {
      return notFound();
    }
    boolean isManagedAccount =
        trustedIntermediaryGroup.get().getManagedAccounts().stream()
            .anyMatch(account -> account.id.equals(accountId));
    if (!isManagedAccount) {
      return forbidden();
    }

    return renderEditClientPage(
        request, trustedIntermediaryGroup.get(), accountId, /* submittedForm= */ Optional.empty());
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result addClient(Long id, Http.Request request) {
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);
    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);
    if (trustedIntermediaryGroup.isEmpty()) {
      return notFound();
    }
    if (!trustedIntermediaryGroup.get().id.equals(id)) {
      return unauthorized();
    }
    AddNewApplicantReturnObject addNewApplicantReturnObject =
        tiService.addNewClient(
            formFactory.form(TiClientInfoForm.class).bindFromRequest(request),
            trustedIntermediaryGroup.get(),
            messagesApi.preferred(request));
    Form<TiClientInfoForm> form = addNewApplicantReturnObject.getForm();

    return renderAddClientPage(
        request,
        trustedIntermediaryGroup.get(),
        Optional.of(form),
        Optional.ofNullable(addNewApplicantReturnObject.getApplicantId()));
  }

  @Secure(authorizers = Authorizers.Labels.TI)
  public Result editClient(Long id, Http.Request request) throws ApplicantNotFoundException {
    CiviFormProfile civiformProfile = profileUtils.currentUserProfile(request);

    Optional<TrustedIntermediaryGroupModel> trustedIntermediaryGroup =
        accountRepository.getTrustedIntermediaryGroup(civiformProfile);
    if (trustedIntermediaryGroup.isEmpty()) {
      return unauthorized();
    }
    Form<TiClientInfoForm> form = formFactory.form(TiClientInfoForm.class).bindFromRequest(request);
    form =
        tiService.updateClientInfo(
            form, trustedIntermediaryGroup.get(), id, messagesApi.preferred(request));

    return renderEditClientPage(request, trustedIntermediaryGroup.get(), id, Optional.of(form));
  }

  /** Renders the Thymeleaf add client page, on first show and after a submission. */
  private Result renderAddClientPage(
      Http.Request request,
      TrustedIntermediaryGroupModel tiGroup,
      Optional<Form<TiClientInfoForm>> submittedForm,
      Optional<Long> newClientApplicantId) {
    TrustedIntermediaryAddClientPageViewModel model =
        new TrustedIntermediaryAddClientPageMapper()
            .map(
                tiGroup,
                submittedForm,
                newClientApplicantId,
                settingsManifest.getNameSuffixDropdownEnabled(request),
                settingsManifest.getBaseUrl().orElse(""),
                dateConverter,
                messagesApi.preferred(request));

    return ok(tiAddClientPageView.render(request, model)).as(Http.MimeTypes.HTML);
  }

  /** Renders the Thymeleaf edit client page, on first show and after a submission. */
  private Result renderEditClientPage(
      Http.Request request,
      TrustedIntermediaryGroupModel tiGroup,
      Long accountId,
      Optional<Form<TiClientInfoForm>> submittedForm) {
    AccountModel account = accountRepository.lookupAccount(accountId).get();

    TrustedIntermediaryEditClientPageViewModel model =
        new TrustedIntermediaryEditClientPageMapper()
            .map(
                tiGroup,
                account,
                submittedForm,
                settingsManifest.getNameSuffixDropdownEnabled(request),
                settingsManifest.getBaseUrl().orElse(""),
                dateConverter,
                messagesApi.preferred(request));

    return ok(tiEditClientPageView.render(request, model)).as(Http.MimeTypes.HTML);
  }
}
