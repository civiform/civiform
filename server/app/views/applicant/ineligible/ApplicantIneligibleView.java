package views.applicant.ineligible;

import static com.google.common.base.Preconditions.checkNotNull;

import auth.CiviFormProfile;
import com.google.auto.value.AutoValue;
import com.google.inject.Inject;
import controllers.LanguageUtils;
import controllers.applicant.ApplicantRoutes;
import controllers.applicant.EligibilityAlertSettingsCalculator;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import modules.ThymeleafModule;
import org.thymeleaf.TemplateEngine;
import org.unbescape.html.HtmlEscape;
import play.i18n.Messages;
import play.mvc.Http.Request;
import services.AlertSettings;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.MessageKey;
import services.applicant.ApplicantPersonalInfo;
import services.applicant.ReadOnlyApplicantProgramService;
import services.program.BlockDefinition;
import services.program.ProgramDefinition;
import services.settings.SettingsManifest;
import views.applicant.ApplicantBaseView;

public final class ApplicantIneligibleView extends ApplicantBaseView {
  private final EligibilityAlertSettingsCalculator eligibilityAlertSettingsCalculator;

  @Inject
  ApplicantIneligibleView(
      TemplateEngine templateEngine,
      ThymeleafModule.PlayThymeleafContextFactory playThymeleafContextFactory,
      BundledAssetsFinder bundledAssetsFinder,
      ApplicantRoutes applicantRoutes,
      SettingsManifest settingsManifest,
      LanguageUtils languageUtils,
      DeploymentType deploymentType,
      Clock clock,
      EligibilityAlertSettingsCalculator eligibilityAlertSettingsCalculator) {
    super(
        templateEngine,
        playThymeleafContextFactory,
        bundledAssetsFinder,
        applicantRoutes,
        settingsManifest,
        languageUtils,
        deploymentType,
        clock);
    this.eligibilityAlertSettingsCalculator = checkNotNull(eligibilityAlertSettingsCalculator);
  }

  public String render(Params params) {
    ThymeleafModule.PlayThymeleafContext context =
        createThymeleafContext(
            params.request(),
            Optional.of(params.applicantId()),
            Optional.of(params.profile()),
            params.applicantPersonalInfo(),
            params.messages());

    context.setVariable(
        "pageTitle", params.messages().at(MessageKey.TITLE_INELIGIBLE.getKeyName()));

    ProgramDefinition program = params.programDefinition();

    Optional<BlockDefinition> block = params.blockDefinition();

    Locale userLocale = params.messages().lang().toLocale();
    String localizedProgramName = program.localizedName().getOrDefault(userLocale);
    context.setVariable("programName", localizedProgramName);
    context.setVariable(
        "programShortDescription",
        HtmlEscape.escapeHtml4Xml(program.localizedShortDescription().getOrDefault(userLocale)));

    String localizedEligibilityMsg = "";
    if (!block.isEmpty()) {
      BlockDefinition blockDefinition = block.orElseThrow();
      localizedEligibilityMsg =
          blockDefinition
              .localizedEligibilityMessage()
              .filter(localizedStrings -> !localizedStrings.getDefault().isBlank())
              .flatMap(localizedStrings -> localizedStrings.maybeGet(userLocale))
              .orElse("");
    }

    AlertSettings eligibilityAlertSettings =
        eligibilityAlertSettingsCalculator.calculate(
            params.request(),
            params.profile().isTrustedIntermediary(),
            !params.roApplicantProgramService().isApplicationNotEligible(),
            true,
            program.id(),
            localizedEligibilityMsg,
            params.roApplicantProgramService().getIneligibleQuestions());
    context.setVariable("eligibilityAlertSettings", eligibilityAlertSettings);

    // Manually construct a hyperlink with a runtime href and localized string. The hyperlink will
    // be inserted into another localized string in the Thymeleaf template.
    String linkHref =
        applicantRoutes.show(params.profile(), params.applicantId(), program.slug()).url();
    String linkText =
        params.messages().at(MessageKey.LINK_PROGRAM_DETAILS.getKeyName()).toLowerCase(Locale.ROOT);
    String linkHtml =
        "<a href=\"" + linkHref + "\" target=\"_blank\" class=\"usa-link\">" + linkText + "</a>";
    context.setVariable("programLinkHtml", linkHtml);

    String applyHref = applicantRoutes.index(params.profile(), params.applicantId()).url();
    context.setVariable("applyHref", applyHref);

    final String goBackHref;
    if (settingsManifest.getProgramSlugUrlsEnabled(params.request())) {
      goBackHref =
          applicantRoutes.review(params.profile(), params.applicantId(), program.slug()).url();
    } else {
      goBackHref =
          applicantRoutes.review(params.profile(), params.applicantId(), program.id()).url();
    }
    context.setVariable("goBackHref", goBackHref);

    return templateEngine.process("applicant/ineligible/ApplicantIneligibleTemplate", context);
  }

  @AutoValue
  public abstract static class Params {

    public static Builder builder() {
      return new AutoValue_ApplicantIneligibleView_Params.Builder();
    }

    abstract Request request();

    abstract CiviFormProfile profile();

    abstract long applicantId();

    abstract ApplicantPersonalInfo applicantPersonalInfo();

    abstract ProgramDefinition programDefinition();

    abstract Optional<BlockDefinition> blockDefinition();

    abstract ReadOnlyApplicantProgramService roApplicantProgramService();

    abstract Messages messages();

    @AutoValue.Builder
    public abstract static class Builder {

      public abstract Builder setRequest(Request request);

      public abstract Builder setProfile(CiviFormProfile profile);

      public abstract Builder setApplicantId(long applicantId);

      public abstract Builder setApplicantPersonalInfo(ApplicantPersonalInfo applicantPersonalInfo);

      public abstract Builder setProgramDefinition(ProgramDefinition programDefinition);

      public abstract Builder setBlockDefinition(Optional<BlockDefinition> blockDefinition);

      public abstract Builder setRoApplicantProgramService(
          ReadOnlyApplicantProgramService rOnlyApplicantProgramService);

      public abstract Builder setMessages(Messages messages);

      public abstract Params build();
    }
  }
}
