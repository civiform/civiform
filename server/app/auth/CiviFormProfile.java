package auth;

import static java.util.Comparator.comparing;
import static java.util.concurrent.CompletableFuture.completedFuture;
import static java.util.concurrent.CompletableFuture.supplyAsync;

import auth.controllers.MissingOptionalException;
import com.google.common.base.Preconditions;
import jakarta.persistence.EntityNotFoundException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import models.AccountModel;
import models.ApplicantModel;
import play.libs.concurrent.ClassLoaderExecutionContext;
import play.mvc.Http.Request;
import repository.AccountRepository;
import repository.DatabaseExecutionContext;
import services.settings.SettingsManifest;

/**
 * This is a "pure" wrapper of CiviFormProfileData. Since CiviFormProfileData is the serialized data
 * about a profile, this class should not store any data that should be serialized. It should
 * contain only server-local information, like execution contexts, database connections, etc.
 */
@SuppressWarnings("FinalOrAbstractClass")
public class CiviFormProfile {
  private final DatabaseExecutionContext dbContext;
  private final ClassLoaderExecutionContext classLoaderExecutionContext;
  private final CiviFormProfileData profileData;
  private final SettingsManifest settingsManifest;
  private final AccountRepository accountRepository;

  public CiviFormProfile(
      DatabaseExecutionContext dbContext,
      ClassLoaderExecutionContext classLoaderExecutionContext,
      CiviFormProfileData profileData,
      SettingsManifest settingsManifest,
      AccountRepository accountRepository) {
    this.dbContext = Preconditions.checkNotNull(dbContext);
    this.classLoaderExecutionContext = Preconditions.checkNotNull(classLoaderExecutionContext);
    this.profileData = Preconditions.checkNotNull(profileData);
    this.settingsManifest = Preconditions.checkNotNull(settingsManifest);
    this.accountRepository = Preconditions.checkNotNull(accountRepository);
  }

  /**
   * Get the {@link ApplicantModel} for the Applicant ID stored in the profileData or fallback to
   * the oldest Applicant associated with the profile.
   */
  public CompletableFuture<ApplicantModel> getApplicant() {
    if (profileData.containsAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME)) {
      long applicantId =
          profileData.getAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME, Long.class);
      return accountRepository
          .lookupApplicant(applicantId)
          .thenApply(
              optionalApplicant -> {
                return optionalApplicant.orElseThrow(
                    () -> new MissingOptionalException(ApplicantModel.class));
              })
          .toCompletableFuture();
    }

    // If the applicant id has not yet been stored in the profile, then get it from the account,
    // which requires an extra db fetch.
    return this.getAccount()
        .thenApplyAsync(
            (account) ->
                getOldestApplicantForAccount(account)
                    .orElseThrow(() -> new MissingOptionalException(ApplicantModel.class)),
            classLoaderExecutionContext.current());
  }

  /**
   * Synchronously gets the {@link ApplicantModel} for the Applicant ID stored in the profileData or
   * fallback to the oldest Applicant associated with the profile.
   */
  public ApplicantModel getApplicantSync() {
    if (profileData.containsAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME)) {
      long applicantId =
          profileData.getAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME, Long.class);
      return accountRepository
          .lookupApplicantSync(applicantId)
          .orElseThrow(() -> new MissingOptionalException(ApplicantModel.class));
    }

    AccountModel account = this.getAccountSync();
    return getOldestApplicantForAccount(account)
        .orElseThrow(() -> new MissingOptionalException(ApplicantModel.class));
  }

  private Optional<ApplicantModel> getOldestApplicantForAccount(AccountModel account) {
    // Accounts (should) correspond to a single applicant, but they don't in particular for guests
    // merged into logged in accounts.
    return account.getApplicants().stream().min(comparing(ApplicantModel::getWhenCreated));
  }

  /** Look up the {@link AccountModel} associated with the profile from database. */
  public CompletableFuture<AccountModel> getAccount() {
    return supplyAsync(() -> getAccountSync(), dbContext);
  }

  /** Synchronously looks up the {@link AccountModel} associated with the profile from database. */
  public AccountModel getAccountSync() {
    AccountModel account = new AccountModel();
    account.id = Long.valueOf(this.profileData.getId());
    try {
      account.refresh();
    } catch (EntityNotFoundException e) {
      throw new AccountNonexistentException(e.getMessage());
    }
    return account;
  }

  /**
   * Get the client name associated with the profile.
   *
   * <p>This is the class name of pac4j client used to create this profile.
   */
  public String getClientName() {
    return profileData.getClientName();
  }

  /**
   * Get the roles associated with the profile.
   *
   * <p>The roles are decided on sign-in and not persisted in database.
   */
  public Set<String> getRoles() {
    return profileData.getRoles();
  }

  /** Returns true if the profile has TI role. */
  public boolean isTrustedIntermediary() {
    return getRoles().contains(Role.ROLE_TI.toString());
  }

  /** Returns true if the profile has CiviForm Admin role. */
  public boolean isCiviFormAdmin() {
    return profileData.getRoles().contains(Role.ROLE_CIVIFORM_ADMIN.toString());
  }

  /** Returns true if the profile has Program Admin role. */
  public boolean isProgramAdmin() {
    return this.getRoles().contains(Role.ROLE_PROGRAM_ADMIN.toString());
  }

  /** Returns true if the profile has the Program Admin role AND NOT the CiviForm admin role. */
  public boolean isOnlyProgramAdmin() {
    return isProgramAdmin() && !isCiviFormAdmin();
  }

  /** Returns the account ID associated with the profile. */
  public String getId() {
    return profileData.getId();
  }

  /**
   * Sets the authority id for the associated {@link AccountModel} if none is set.
   *
   * <p>If an id is already present this may only be called with the same exact ID.
   *
   * @param authorityId ID that uniquely identifies the user of the Account.
   * @return the future of the database operation.
   */
  public CompletableFuture<Void> setAuthorityId(String authorityId) {
    return this.getAccount()
        .thenApplyAsync(
            a -> {
              Optional<String> existingAuthorityId = Optional.ofNullable(a.getAuthorityId());
              // The authority id can never change once set.
              if (existingAuthorityId.isPresent()
                  && !existingAuthorityId.get().equals(authorityId)) {
                throw new ProfileMergeConflictException(
                    String.format(
                        "Profile already contains an authority ID: %s - which is different from the"
                            + " new authority ID address %s. If the 'iss' values of the authority"
                            + " ID are different it is likely that the email address was used to"
                            + " create an account using one authentication system (applicant/admin)"
                            + " and the new authority was created in the other (applicant/admin)."
                            + " See https://docs.civiform.us/it-manual/sre-playbook/troubleshooting-production#errors-related-to-authority-id",
                        existingAuthorityId, authorityId));
              }
              a.setAuthorityId(authorityId);
              a.save();
              return null;
            },
            dbContext);
  }

  /**
   * Synchronously sets the authority id for the associated {@link AccountModel} if none is set.
   *
   * <p>If an id is already present this may only be called with the same exact ID.
   *
   * @param authorityId ID that uniquely identifies the user of the Account.
   * @throws ProfileMergeConflictException if the account already has a different authority id
   */
  public void setAuthorityIdSync(String authorityId) {
    AccountModel account = getAccountSync();
    Optional<String> existingAuthorityId = Optional.ofNullable(account.getAuthorityId());

    // The authority id can never change once set.
    if (existingAuthorityId.isPresent() && !existingAuthorityId.get().equals(authorityId)) {
      throw new ProfileMergeConflictException(
          String.format(
              "Profile already contains an authority ID: %s - which is different from the new"
                  + " authority ID address %s. If the 'iss' values of the authority ID are"
                  + " different it is likely that the email address was used to create an account"
                  + " using one authentication system (applicant/admin) and the new authority was"
                  + " created in the other (applicant/admin). See"
                  + " https://docs.civiform.us/it-manual/sre-playbook/troubleshooting-production#errors-related-to-authority-id",
              existingAuthorityId, authorityId));
    }

    account.setAuthorityId(authorityId);
    account.save();
  }

  /**
   * Set email address for the associated {@link AccountModel} if none is set.
   *
   * <p>If email address is present and different from the address to be set, a
   * `CompletionException` is thrown caused by a `ProfileMergeConflictException`.
   *
   * @param emailAddress email address to be set for the account
   * @return the future of the database operation
   */
  public CompletableFuture<Void> setEmailAddress(String emailAddress) {
    return this.getAccount()
        .thenApplyAsync(
            a -> {
              String existingEmail = a.getEmailAddress();

              if (existingEmail != null && !existingEmail.equals(emailAddress)) {
                throw new ProfileMergeConflictException(
                    String.format(
                        "Profile already contains an email address: %s - which is different from"
                            + " the new email address %s.",
                        existingEmail, emailAddress));
              }

              a.setEmailAddress(emailAddress);
              a.save();
              profileData.setEmail(emailAddress);

              return null;
            },
            dbContext);
  }

  /**
   * Synchronously sets the email address for the associated {@link AccountModel} if none is set.
   *
   * @param emailAddress email address to be set for the account
   * @throws ProfileMergeConflictException if the account already has a different email address
   */
  public void setEmailAddressSync(String emailAddress) {
    AccountModel account = getAccountSync();
    String existingEmail = account.getEmailAddress();

    if (existingEmail != null && !existingEmail.equals(emailAddress)) {
      throw new ProfileMergeConflictException(
          String.format(
              "Profile already contains an email address: %s - which is different from"
                  + " the new email address %s.",
              existingEmail, emailAddress));
    }

    account.setEmailAddress(emailAddress);
    account.save();
    profileData.setEmail(emailAddress);
  }

  /** Returns the authority id from the {@link AccountModel} associated with the profile. */
  public CompletableFuture<String> getAuthorityId() {
    return this.getAccount()
        .thenApplyAsync(AccountModel::getAuthorityId, classLoaderExecutionContext.current());
  }

  /**
   * Synchronously returns the authority id from the {@link AccountModel} associated with the
   * profile.
   *
   * <p>This value could be null.
   */
  public String getAuthorityIdSync() {
    return getAccountSync().getAuthorityId();
  }

  /**
   * Get the email address from the session's {@link CiviFormProfileData} if present, otherwise get
   * it from the {@link AccountModel} associated with the profile.
   *
   * <p>This value could be null.
   *
   * @return the future of the address to be retrieved.
   */
  public CompletableFuture<String> getEmailAddress() {
    // Email address should be present in the profile for authenticated users
    if (profileData.hasCanonicalEmail()) {
      return completedFuture(profileData.getEmail());
    }

    // If it's not present i.e. if user is a guest, fall back to the address in the database
    return this.getAccount()
        .thenApplyAsync(AccountModel::getEmailAddress, classLoaderExecutionContext.current());
  }

  /**
   * Synchronously gets the email address from the session's {@link CiviFormProfileData} if present,
   * otherwise gets it from the {@link AccountModel} associated with the profile.
   *
   * <p>This value could be null.
   */
  public String getEmailAddressSync() {
    // Email address should be present in the profile for authenticated users
    if (profileData.hasCanonicalEmail()) {
      return profileData.getEmail();
    }

    // If it's not present i.e. if user is a guest, fall back to the address in the database
    return getAccountSync().getEmailAddress();
  }

  /** Get the profile data. */
  public CiviFormProfileData getProfileData() {
    return this.profileData;
  }

  /**
   * Check if the profile is authorized to access the applicant's data.
   *
   * <p>If the check does not pass, a `CompletionException` is thrown caused by a
   * `SecurityException`.
   *
   * @param applicantId id of the applicant whose data is requested to be accessed
   * @return the future of the check
   */
  public CompletableFuture<Void> checkAuthorization(long applicantId) {
    return getAccount()
        .thenComposeAsync(
            currentUserAccount -> {
              // 1. SELF CHECK: If the current user owns this applicant profile, authorize
              // immediately.
              if (currentUserAccount.ownedApplicantIds().contains(applicantId)) {
                return completedFuture(null);
              }

              // 2. TI CHECK: If current user's TI group matches the applicant account's managed-by
              // group.
              return accountRepository
                  .lookupApplicant(applicantId)
                  .thenApplyAsync(
                      maybeApplicant -> {
                        Optional<Long> userTiGroupId =
                            currentUserAccount.getMemberOfGroup().map(group -> group.id);

                        Optional<Long> applicantManagedByGroupId =
                            maybeApplicant
                                .map(ApplicantModel::getAccount)
                                .flatMap(AccountModel::getManagedByGroup)
                                .map(group -> group.id);

                        if (userTiGroupId.isPresent()
                            && applicantManagedByGroupId.isPresent()
                            && userTiGroupId.equals(applicantManagedByGroupId)) {
                          return null; // Authorized
                        }

                        throw new SecurityException(
                            String.format(
                                "Account %s is not authorized to access applicant %d",
                                getId(), applicantId));
                      },
                      classLoaderExecutionContext.current());
            },
            classLoaderExecutionContext.current());
  }

  /**
   * Synchronously checks if the profile is authorized to access the applicant's data.
   *
   * @param applicantId id of the applicant whose data is requested to be accessed
   * @throws SecurityException if the profile is not authorized
   */
  public void checkAuthorizationSync(long applicantId) {
    AccountModel currentUserAccount = getAccountSync();

    // 1. SELF CHECK: If the current user owns this applicant profile, authorize immediately.
    if (currentUserAccount.ownedApplicantIds().contains(applicantId)) {
      return;
    }

    // 2. TI CHECK: If current user's TI group matches the applicant account's managed-by group.
    Optional<ApplicantModel> maybeApplicant = accountRepository.lookupApplicantSync(applicantId);
    Optional<Long> userTiGroupId = currentUserAccount.getMemberOfGroup().map(group -> group.id);

    Optional<Long> applicantManagedByGroupId =
        maybeApplicant
            .map(ApplicantModel::getAccount)
            .flatMap(AccountModel::getManagedByGroup)
            .map(group -> group.id);

    if (userTiGroupId.isPresent()
        && applicantManagedByGroupId.isPresent()
        && userTiGroupId.equals(applicantManagedByGroupId)) {
      return; // Authorized
    }

    throw new SecurityException(
        String.format("Account %s is not authorized to access applicant %d", getId(), applicantId));
  }

  /**
   * Check if the profile is authorized to access all applications of the program.
   *
   * <p>If the check does not pass, a `CompletionException` is thrown caused by a
   * `SecurityException`.
   *
   * @param programName name of the program whose data is requested to be accessed
   * @return the future of the check
   */
  public CompletableFuture<Void> checkProgramAuthorization(String programName, Request request) {
    return this.getAccount()
        .thenApply(
            account -> {
              if (account.getGlobalAdmin()
                  && settingsManifest.getAllowCiviformAdminAccessPrograms(request)) {
                return null;
              }
              if (account.getAdministeredProgramNames().stream()
                  .anyMatch(program -> program.equals(programName))) {
                return null;
              }
              throw new SecurityException(
                  String.format(
                      "Account %s is not authorized to access program %s.", getId(), programName));
            });
  }

  /**
   * Synchronously checks if the profile is authorized to access all applications of the program.
   *
   * @param programName name of the program whose data is requested to be accessed
   * @throws SecurityException if the profile is not authorized
   */
  public void checkProgramAuthorizationSync(String programName, Request request) {
    AccountModel account = getAccountSync();

    if (account.getGlobalAdmin() && settingsManifest.getAllowCiviformAdminAccessPrograms(request)) {
      return;
    }

    if (account.getAdministeredProgramNames().stream()
        .anyMatch(program -> program.equals(programName))) {
      return;
    }

    throw new SecurityException(
        String.format("Account %s is not authorized to access program %s.", getId(), programName));
  }

  /**
   * Stores applicant id in user profile.
   *
   * <p>This allows us to know the applicant id instead of having to specify it in the URL path, or
   * looking up the account each time and finding the corresponding applicant id.
   */
  void storeApplicantIdInProfile(Long applicantId) {
    if (!profileData.containsAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME)) {
      profileData.addAttribute(ProfileFactory.APPLICANT_ID_ATTRIBUTE_NAME, applicantId);
    }
  }

  /**
   * Stores applicant id corresponding to this account in user profile.
   *
   * <p>This allows us to know the applicant id instead of having to specify it in the URL path, or
   * looking up the account each time and finding the corresponding applicant id.
   */
  void storeApplicantIdInProfile(AccountModel account) {
    Long applicantId =
        getOldestApplicantForAccount(account)
            .orElseThrow(() -> new MissingOptionalException(ApplicantModel.class))
            .id;
    storeApplicantIdInProfile(applicantId);
  }
}
