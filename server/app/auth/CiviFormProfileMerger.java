package auth;

import auth.controllers.MissingOptionalException;
import java.util.Optional;
import java.util.function.Function;
import javax.inject.Provider;
import models.AccountModel;
import models.ApplicantModel;
import org.pac4j.core.profile.UserProfile;
import repository.AccountRepository;
import repository.CiviFormAccountMerger;
import repository.StoredFileRepository;
import repository.TransactionManager;

/** Helper class for common {@code UserProfile} merging logic. */
public final class CiviFormProfileMerger {

  private final ProfileFactory profileFactory;
  private final Provider<AccountRepository> applicantRepositoryProvider;
  private final CiviFormAccountMerger accountMerger;
  private final TransactionManager transactionManager;

  public CiviFormProfileMerger(
      ProfileFactory profileFactory,
      Provider<AccountRepository> applicantRepositoryProvider,
      Provider<StoredFileRepository> storedFileRepositoryProvider) {
    this.profileFactory = profileFactory;
    this.applicantRepositoryProvider = applicantRepositoryProvider;
    this.accountMerger = new CiviFormAccountMerger(storedFileRepositoryProvider);
    this.transactionManager = new TransactionManager();
  }

  /**
   * Performs a three-way merge between an existing applicant in the database, a guest profile in
   * session storage, and data the caller has.
   *
   * <p>The database and guest profile merging are done by this method, and the result is passed to
   * {@code mergeFunction} to merge with data the caller has such as an authentication provider
   * profile. This method accepts that as a callback so it can run all the merging in a single
   * transaction.
   *
   * <p>If a concurrent transaction conflicts with this one the merge is tried a second time, so
   * {@code mergeFunction} may run twice. It must do its database work on the calling thread. Work
   * on other threads isn't part of the transaction, and can deadlock waiting on rows it has locked.
   *
   * @param optionalApplicantInDatabase a potentially existing applicant in the database
   * @param optionalGuestProfile a guest profile from the browser session
   * @param mergeFunction a function that merges an external profile into a Civiform profile, or
   *     provides one if it doesn't exist
   * @param newMergeStage the launch stage of the new merge logic.
   */
  public Optional<UserProfile> mergeProfiles(
      Optional<ApplicantModel> optionalApplicantInDatabase,
      Optional<CiviFormProfile> optionalGuestProfile,
      Function<Optional<CiviFormProfile>, UserProfile> mergeFunction,
      NewGuestMergeLaunchStage newMergeStage) {
    return transactionManager.executeWithRetry(
        () -> {
          // Load the applicant again for each attempt. If an attempt is rolled back, the models it
          // saved still look saved, so saving them again would do nothing.
          Optional<ApplicantModel> optionalCurrentApplicant =
              optionalApplicantInDatabase.map(
                  applicant ->
                      applicantRepositoryProvider
                          .get()
                          .lookupApplicantSync(applicant.id)
                          .orElseThrow(() -> new MissingOptionalException(ApplicantModel.class)));

          // Merge the applicant with the guest profile.
          Optional<CiviFormProfile> optionalApplicantProfile =
              mergeApplicantAndGuestProfile(
                  optionalCurrentApplicant, optionalGuestProfile, newMergeStage);

          // Let the caller finish the merge process. The merge
          // function will handle the profile missing as
          // appropriate.
          return Optional.of(mergeFunction.apply(optionalApplicantProfile));
        });
  }

  private Optional<CiviFormProfile> mergeApplicantAndGuestProfile(
      Optional<ApplicantModel> optionalApplicantInDatabase,
      Optional<CiviFormProfile> optionalGuestProfile,
      NewGuestMergeLaunchStage newMergeStage) {
    // This method makes some subjective decisions around the guest
    // profile's data which is informed by an applicant being present or not.

    boolean useApplicantModel = optionalApplicantInDatabase.isPresent();
    // If there's no applicant, retain whatever guest data there is, if any.
    // This represents the user logging in for the first time.
    if (!useApplicantModel) {
      return optionalGuestProfile;
    }

    // If there is an applicant, only retain guest information if it has
    // applications. We won't retain question answers, etc if there are none.
    // This represents a guest logging in to an existing civiform user, and
    // we only want to retain their data if they took an affirmative action
    // as the guest to submit data.
    boolean useGuestProfile =
        optionalGuestProfile.isPresent()
            && !optionalGuestProfile.get().getApplicantSync().getApplications().isEmpty();

    if (!useGuestProfile) {
      // Easy merge case - we have an existing applicant, but no guest profile (or a guest profile
      // with no applications). This will be the most common.
      return Optional.of(profileFactory.wrap(optionalApplicantInDatabase.get()));
    }
    // Merge the two applicants.
    return Optional.of(
        mergeApplicantAndGuestProfile(
            optionalApplicantInDatabase.get(), optionalGuestProfile.get(), newMergeStage));
  }

  private CiviFormProfile mergeApplicantAndGuestProfile(
      ApplicantModel applicantInDatabase,
      CiviFormProfile sessionGuestProfile,
      NewGuestMergeLaunchStage newMergeStage) {
    // Merge guest applicant data with already existing account in database.
    // TODO(#11304#issuecomment-3233634460): this merges the older account
    // into the newer which is incorrect.
    ApplicantModel guestApplicant = sessionGuestProfile.getApplicantSync();
    AccountModel existingAccount = applicantInDatabase.getAccount();

    if (newMergeStage.equals(NewGuestMergeLaunchStage.ENABLED)
        || newMergeStage.equals(NewGuestMergeLaunchStage.DRY_RUN)) {
      // Run the new merge code, it will update the database if the launch is
      // enabled, and log the dry run otherwise.
      accountMerger.mergeApplicants(
          /* civiformUser= */ applicantInDatabase, /* guestUser= */ guestApplicant, newMergeStage);
    }

    // If the new merge launch is enabled, then the above merge updated the
    // database, and we want to use the mergeTo applicant.
    // Note: post launch this method doesn't need to return anything as the
    // caller can know that the applicant it passed in will be updated.
    if (newMergeStage.equals(NewGuestMergeLaunchStage.ENABLED)) {
      return profileFactory.wrap(applicantInDatabase);
    }

    // The current pre-existing behavior.
    ApplicantModel mergedApplicant =
        applicantRepositoryProvider
            .get()
            .mergeApplicantsOlderIntoNewer(guestApplicant, applicantInDatabase, existingAccount);
    return profileFactory.wrap(mergedApplicant);
  }
}
