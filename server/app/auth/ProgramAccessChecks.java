package auth;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.base.Strings;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import javax.inject.Inject;
import models.AccountModel;
import models.ApplicantModel;
import models.DisplayMode;
import play.libs.typedmap.TypedKey;
import play.mvc.Http;
import repository.AccountRepository;
import repository.ApplicationRepository;
import repository.ProgramRepository;
import repository.VersionRepository;
import services.program.ProgramDefinition;

/**
 * Checks whether the signed in user may use an applicant program page. Used by the applicant
 * controllers and by the actions that must run before a request body is parsed.
 *
 * <p>Failures complete exceptionally with a {@link SecurityException}.
 *
 * <p>An action that already loaded the program's active version can put it on the request under
 * {@link #ACTIVE_PROGRAM_DEFINITION}, which saves the check from loading it again.
 */
public final class ProgramAccessChecks {

  /**
   * The active version of the program a request is about. The check uses it only when its id is the
   * program being checked.
   */
  public static final TypedKey<ProgramDefinition> ACTIVE_PROGRAM_DEFINITION =
      TypedKey.create("activeProgramDefinition");

  /** What a check allows the signed in user to do with the program. */
  public enum Access {
    /** May view the program's pages and start, edit and submit an application. */
    FULL,
    /** May only view an application they already have. */
    VIEW_ONLY
  }

  private record ProgramAndDraftState(
      boolean isDraft, Optional<ProgramDefinition> programDefinition) {}

  private final ProfileUtils profileUtils;
  private final ProgramRepository programRepository;
  private final VersionRepository versionRepository;
  private final ApplicationRepository applicationRepository;
  private final AccountRepository accountRepository;

  @Inject
  public ProgramAccessChecks(
      ProfileUtils profileUtils,
      ProgramRepository programRepository,
      VersionRepository versionRepository,
      ApplicationRepository applicationRepository,
      AccountRepository accountRepository) {
    this.profileUtils = checkNotNull(profileUtils);
    this.programRepository = checkNotNull(programRepository);
    this.versionRepository = checkNotNull(versionRepository);
    this.applicationRepository = checkNotNull(applicationRepository);
    this.accountRepository = checkNotNull(accountRepository);
  }

  /**
   * Checks that the profile in {@code request} may access the program for the applicant in the
   * route.
   *
   * <ul>
   *   <li>Draft programs are limited to CiviForm admins.
   *   <li>TI-only programs are limited to trusted intermediaries, CiviForm admins and the program's
   *       admins.
   *   <li>Select-TI programs are limited to intermediaries in the program's TI groups, CiviForm
   *       admins and the program's admins.
   *   <li>Disabled programs are limited to CiviForm admins and the program's admins.
   *   <li>Guests can't change applications to programs that require an account.
   * </ul>
   *
   * @param applicantId the applicant the request acts for. For a trusted intermediary this is the
   *     client, not the intermediary's own applicant.
   */
  public CompletionStage<Void> checkProgramAuthorization(
      Http.Request request, long applicantId, long programId) {
    return checkProgramAuthorization(request, Optional.of(applicantId), programId);
  }

  /**
   * Same as {@link #checkProgramAuthorization(Http.Request, long, long)}, for pages that only show
   * an application. An applicant who already has a draft or submitted application to a TI-only or
   * select-TI program may still view it, so the program list's link to it keeps working, but gets
   * {@link Access#VIEW_ONLY}. Disabled programs stay limited to admins.
   */
  public CompletionStage<Access> checkProgramViewAuthorization(
      Http.Request request, long applicantId, long programId) {
    return check(
        request, Optional.of(applicantId), programId, /* allowViewOfOwnApplication= */ true);
  }

  /**
   * Same as {@link #checkProgramAuthorization(Http.Request, long, long)}, for routes that don't
   * carry an applicant id. The applicant is then the one signed in.
   */
  public CompletionStage<Void> checkProgramAuthorization(
      Http.Request request, Optional<Long> optionalApplicantId, long programId) {
    return check(request, optionalApplicantId, programId, /* allowViewOfOwnApplication= */ false)
        .thenApply(access -> null);
  }

  private CompletionStage<Access> check(
      Http.Request request,
      Optional<Long> optionalApplicantId,
      long programId,
      boolean allowViewOfOwnApplication) {
    Optional<ProgramDefinition> optionalKnownActive =
        request
            .attrs()
            .getOptional(ACTIVE_PROGRAM_DEFINITION)
            .filter(programDefinition -> programDefinition.id() == programId);
    CompletionStage<Optional<ProgramDefinition>> requestedDefinition =
        optionalKnownActive.isPresent()
            ? CompletableFuture.completedFuture(optionalKnownActive)
            : programRepository
                .lookupProgram(programId)
                .thenApply(
                    optionalProgram ->
                        optionalProgram.map(programRepository::getShallowProgramDefinition));
    return versionRepository
        .isDraftProgramAsync(programId)
        .thenCombine(requestedDefinition, ProgramAndDraftState::new)
        .thenCompose(
            programAndDraftState -> {
              CiviFormProfile profile = profileUtils.currentUserProfile(request);
              if (programAndDraftState.isDraft() && !profile.isCiviFormAdmin()) {
                return CompletableFuture.<Access>failedFuture(new SecurityException());
              }
              return programAndDraftState
                  .programDefinition()
                  .map(
                      requestedProgram ->
                          (optionalKnownActive.isPresent()
                                  ? CompletableFuture.completedFuture(requestedProgram)
                                  : activeOrRequestedDefinition(requestedProgram))
                              .thenCompose(
                                  programDefinition ->
                                      checkDisplayModeAndSignIn(
                                          request,
                                          profile,
                                          optionalApplicantId.or(
                                              () -> profileUtils.getApplicantId(request)),
                                          programDefinition,
                                          allowViewOfOwnApplication)))
                  .orElseGet(() -> CompletableFuture.completedFuture(Access.FULL));
            });
  }

  // Each published edit and unpublished draft of a program is its own record, and an older
  // version's id still opens the program's pages, so the display mode comes from the active
  // version, not the requested record. Returns the requested definition when it is the active one,
  // which saves a read, or when the program has no active version.
  private CompletionStage<ProgramDefinition> activeOrRequestedDefinition(
      ProgramDefinition requestedDefinition) {
    Optional<Long> optionalActiveProgramId =
        programRepository.getMostRecentActiveProgramId(requestedDefinition.id());
    if (optionalActiveProgramId.isEmpty()
        || optionalActiveProgramId.get() == requestedDefinition.id()) {
      return CompletableFuture.completedFuture(requestedDefinition);
    }
    return programRepository
        .lookupProgram(optionalActiveProgramId.get())
        .thenApply(
            optionalProgram ->
                optionalProgram
                    .map(programRepository::getShallowProgramDefinition)
                    .orElse(requestedDefinition));
  }

  private CompletionStage<Access> checkDisplayModeAndSignIn(
      Http.Request request,
      CiviFormProfile profile,
      Optional<Long> optionalApplicantId,
      ProgramDefinition programDefinition,
      boolean allowViewOfOwnApplication) {
    CompletionStage<Access> displayModeAccess =
        checkDisplayMode(
            request, profile, optionalApplicantId, programDefinition, allowViewOfOwnApplication);
    if (!requiresSignIn(request, profile, programDefinition)) {
      return displayModeAccess;
    }
    if (optionalApplicantId.isEmpty()) {
      return CompletableFuture.failedFuture(new SecurityException());
    }
    return displayModeAccess.thenCompose(
        access ->
            isSignedIn(optionalApplicantId.get())
                .thenCompose(
                    signedIn ->
                        signedIn
                            ? CompletableFuture.completedFuture(access)
                            : CompletableFuture.failedFuture(new SecurityException())));
  }

  // A guest can't change an application to a program that requires an account, even one they
  // started earlier. Pages are still served, since they show guests a sign-in prompt in place of
  // the form. Trusted intermediaries act for clients who may not have signed in themselves, and
  // CiviForm admins pass every program check.
  private static boolean requiresSignIn(
      Http.Request request, CiviFormProfile profile, ProgramDefinition programDefinition) {
    return programDefinition.loginOnly()
        && !isPageRequest(request)
        && !profile.isTrustedIntermediary()
        && !profile.isCiviFormAdmin();
  }

  private static boolean isPageRequest(Http.Request request) {
    return request.method().equals("GET") || request.method().equals("HEAD");
  }

  // Signed in means the account has an authority ID, or a TI created it for a client, as the page
  // decides what to show.
  private CompletionStage<Boolean> isSignedIn(long applicantId) {
    return accountRepository
        .lookupApplicant(applicantId)
        .thenApply(
            optionalApplicant ->
                optionalApplicant
                    .map(ApplicantModel::getAccount)
                    .filter(ProgramAccessChecks::isNotGuest)
                    .isPresent());
  }

  private static boolean isNotGuest(AccountModel account) {
    return !Strings.isNullOrEmpty(account.getAuthorityId())
        || account.getManagedByGroup().isPresent();
  }

  private CompletionStage<Access> checkDisplayMode(
      Http.Request request,
      CiviFormProfile profile,
      Optional<Long> optionalApplicantId,
      ProgramDefinition programDefinition,
      boolean allowViewOfOwnApplication) {
    if (profile.isCiviFormAdmin() || isVisibleToProfile(profile, programDefinition)) {
      return CompletableFuture.completedFuture(Access.FULL);
    }
    CompletionStage<Boolean> hasViewableApplication =
        allowViewOfOwnApplication && isTiRestricted(programDefinition)
            ? optionalApplicantId
                .map(
                    applicantId ->
                        applicationRepository.hasApplicationForProgramAsync(
                            applicantId, programDefinition.adminName()))
                .orElseGet(() -> CompletableFuture.completedFuture(false))
            : CompletableFuture.completedFuture(false);
    return hasViewableApplication.thenCompose(
        hasApplication ->
            hasApplication
                ? CompletableFuture.completedFuture(Access.VIEW_ONLY)
                : checkProgramAdminOfProgram(request, profile, programDefinition));
  }

  /** Whether the program's display mode lets {@code profile} use the program. */
  private static boolean isVisibleToProfile(
      CiviFormProfile profile, ProgramDefinition programDefinition) {
    return switch (programDefinition.displayMode()) {
      case TI_ONLY -> profile.isTrustedIntermediary();
      case SELECT_TI -> programDefinition.acls().hasProgramViewPermission(profile);
      case DISABLED -> false;
      case PUBLIC, HIDDEN_IN_INDEX -> true;
    };
  }

  // The program list shows every program the applicant has an application for, whatever its
  // display mode. For a TI-only or select-TI program the applicant can't otherwise use, an
  // existing application stays viewable but can't be edited or submitted, and they can't start a
  // new one. Disabled programs don't get this.
  private static boolean isTiRestricted(ProgramDefinition programDefinition) {
    return programDefinition.displayMode() == DisplayMode.TI_ONLY
        || programDefinition.displayMode() == DisplayMode.SELECT_TI;
  }

  private static CompletionStage<Access> checkProgramAdminOfProgram(
      Http.Request request, CiviFormProfile profile, ProgramDefinition programDefinition) {
    if (!profile.isProgramAdmin()) {
      return CompletableFuture.failedFuture(new SecurityException());
    }
    return profile
        .checkProgramAuthorization(programDefinition.adminName(), request)
        .thenApply(v -> Access.FULL);
  }
}
