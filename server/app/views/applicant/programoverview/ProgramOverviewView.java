package views.applicant.programoverview;

import auth.CiviFormProfile;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.inject.Inject;
import controllers.LanguageUtils;
import controllers.applicant.ApplicantRoutes;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import models.LifecycleStage;
import modules.ThymeleafModule;
import org.thymeleaf.TemplateEngine;
import org.unbescape.html.HtmlEscape;
import play.i18n.Messages;
import play.mvc.Http;
import services.AlertSettings;
import services.AlertType;
import services.BundledAssetsFinder;
import services.DeploymentType;
import services.MessageKey;
import services.applicant.ApplicantPersonalInfo;
import services.applicant.ApplicantService;
import services.program.ProgramDefinition;
import services.settings.SettingsManifest;
import views.applicant.ApplicantBaseView;
import views.applicant.programindex.ProgramCardsSectionParamsFactory;
import views.components.TextFormatter;

/**
 * Renders the program overview page for applicants, which describes the program to the applicant
 * before they start an application.
 */
public final class ProgramOverviewView extends ApplicantBaseView {

  @Inject
  ProgramOverviewView(
      TemplateEngine templateEngine,
      ThymeleafModule.PlayThymeleafContextFactory playThymeleafContextFactory,
      BundledAssetsFinder bundledAssetsFinder,
      ApplicantRoutes applicantRoutes,
      SettingsManifest settingsManifest,
      LanguageUtils languageUtils,
      DeploymentType deploymentType,
      Clock clock) {
    super(
        templateEngine,
        playThymeleafContextFactory,
        bundledAssetsFinder,
        applicantRoutes,
        settingsManifest,
        languageUtils,
        deploymentType,
        clock);
  }

  public String render(
      Messages messages,
      Http.Request request,
      Long applicantId,
      ApplicantPersonalInfo personalInfo,
      CiviFormProfile profile,
      ProgramDefinition programDefinition,
      Optional<ApplicantService.ApplicantProgramData> optionalProgramData) {

    ThymeleafModule.PlayThymeleafContext context =
        createThymeleafContext(
            request, Optional.of(applicantId), Optional.of(profile), personalInfo, messages);

    Locale preferredLocale = messages.lang().toLocale();

    context.setVariable(
        "pageTitle",
        messages.at(
            MessageKey.TITLE_PROGRAM_OVERVIEW.getKeyName(),
            programDefinition.localizedName().getOrDefault(preferredLocale)));

    String localizedProgramName = programDefinition.localizedName().getOrDefault(preferredLocale);
    context.setVariable("programName", localizedProgramName);

    String localizedProgramDescription =
        getProgramDescription(programDefinition, preferredLocale, messages);
    context.setVariable("programDescription", localizedProgramDescription);

    ImmutableMap<String, String> applicationStepsMap =
        getStepsMap(programDefinition, preferredLocale, messages);
    context.setVariable("applicationSteps", applicationStepsMap.entrySet());

    // We only want to show the eligibility alert for unstarted programs.
    boolean showEligibilityAlert =
        optionalProgramData.isPresent()
            && ProgramCardsSectionParamsFactory.shouldShowEligibilityTag(optionalProgramData.get());

    boolean hasStartedOrSubmittedApplication =
        optionalProgramData
            .flatMap(ApplicantService.ApplicantProgramData::latestApplicationLifecycleStage)
            .map(
                stage ->
                    stage.equals(LifecycleStage.DRAFT) || stage.equals(LifecycleStage.ACTIVE))
            .orElse(false);
    context.setVariable("hasStartedOrSubmittedApplication", hasStartedOrSubmittedApplication);

    if (showEligibilityAlert) {
      boolean isTrustedIntermediary = profile.isTrustedIntermediary();
      boolean isEligible = optionalProgramData.get().isProgramMaybeEligible().get();
      context.setVariable(
          "eligibilityAlertSettings",
          createEligibilityAlertSettings(messages, isTrustedIntermediary, isEligible));
      context.setVariable(
          "nonEligibilityAlertSettings",
          createEligibilityAlertSettings(messages, isTrustedIntermediary, isEligible));
      context.setVariable("isEligible", isEligible);
    }

    context.setVariable("showEligibilityAlert", showEligibilityAlert);
    context.setVariable("loginOnly", programDefinition.loginOnly());

    // This works for logged-in and logged-out applicants
    String actionUrl = applicantRoutes.edit(profile, applicantId, programDefinition.id()).url();
    if (settingsManifest.getProgramSlugUrlsEnabled(request)) {
      actionUrl = applicantRoutes.edit(profile, applicantId, programDefinition.slug()).url();
    }
    context.setVariable("actionUrl", actionUrl);
    context.setVariable("goBackToAdminUrl", getGoBackToAdminUrl(programDefinition));

    return templateEngine.process("applicant/programoverview/ProgramOverviewTemplate", context);
  }

  private String getProgramDescription(
      ProgramDefinition programDefinition, Locale preferredLocale, Messages messages) {
    String localizedProgramDescription =
        programDefinition.localizedDescription().getOrDefault(preferredLocale);

    if (!localizedProgramDescription.isEmpty()) {
      return TextFormatter.formatTextToSanitizedHTML(
          localizedProgramDescription,
          /* preserveEmptyLines= */ true,
          /* addRequiredIndicator= */ false,
          messages.at(MessageKey.LINK_OPENS_NEW_TAB_SR.getKeyName()));
    }

    // The long description is sanitized above. The short description is plain text, so escape it.
    return HtmlEscape.escapeHtml4Xml(
        programDefinition.localizedShortDescription().getOrDefault(preferredLocale));
  }

  private AlertSettings createEligibilityAlertSettings(
      Messages messages, boolean isTrustedIntermediary, boolean isEligible) {
    final String alertText;
    final AlertType alertType;

    if (isEligible) {
      alertText =
          isTrustedIntermediary
              ? messages.at(MessageKey.ALERT_CLIENT_LIKELY_ELIGIBLE.getKeyName())
              : messages.at(MessageKey.ALERT_LIKELY_ELIGIBLE.getKeyName());
      alertType = AlertType.INFO;
    } else {
      alertText =
          isTrustedIntermediary
              ? messages.at(MessageKey.ALERT_CLIENT_LIKELY_INELIGIBLE.getKeyName())
              : messages.at(MessageKey.ALERT_LIKELY_INELIGIBLE.getKeyName());
      alertType = AlertType.WARNING;
    }

    return new AlertSettings(
        /* show= */ true,
        /* title= */ Optional.empty(),
        alertText,
        alertType,
        ImmutableList.of(),
        /* isSlim= */ true);
  }

  private ImmutableMap<String, String> getStepsMap(
      ProgramDefinition programDefinition, Locale preferredLocale, Messages messages) {
    ImmutableMap.Builder<String, String> applicationStepsBuilder = ImmutableMap.builder();
    programDefinition
        .applicationSteps()
        .forEach(
            (step) -> {
              applicationStepsBuilder.put(
                  step.getTitle().getOrDefault(preferredLocale),
                  TextFormatter.formatTextToSanitizedHTML(
                      step.getDescription().getOrDefault(preferredLocale),
                      /* preserveEmptyLines= */ true,
                      /* addRequiredIndicator= */ false,
                      messages
                          .at(MessageKey.LINK_OPENS_NEW_TAB_SR.getKeyName())
                          .toLowerCase(Locale.ROOT)));
            });
    return applicationStepsBuilder.build();
  }

  private String getGoBackToAdminUrl(ProgramDefinition programDefinition) {
    return controllers.admin.routes.AdminProgramPreviewController.back(programDefinition.id())
        .url();
  }
}
