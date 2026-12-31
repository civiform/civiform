import {Page, expect} from '@playwright/test'

/**
 * Test support class for interacting with the applicant program overview page
 * @class
 * @param {Page} page the Playwright page object in which to operate against
 */
export class ApplicantProgramOverview {
  public page!: Page

  constructor(page: Page) {
    this.page = page
  }

  async startApplicationFromProgramOverviewPage(
    programName: string,
    translatedOverviewTitle?: string,
    translatedLinkText?: string,
  ): Promise<void> {
    await this.expectProgramOverviewPage(programName, translatedOverviewTitle)
    const targetName =
      translatedLinkText ||
      /^(Start application|Start application as a guest|Continue application)$/
    await this.page.getByRole('link', {name: targetName}).first().click()
  }

  async expectProgramOverviewPage(
    programName: string,
    translatedOverviewTitle?: string,
  ): Promise<void> {
    expect(await this.page.title()).toContain(
      translatedOverviewTitle || 'Program Overview',
    )
    // If the page is translated, we don't need to check that every heading is translated
    if (!translatedOverviewTitle) {
      await expect(
        this.page.getByRole('heading', {
          name: `Apply for ${programName} program`,
        }),
      ).toBeVisible()
    }
  }

  async startApplicationFromTranslatedProgramOverviewPage(
    pageTitle: string,
    header: string,
    buttonText: string,
  ): Promise<void> {
    await this.expectTranslatedProgramOverviewPage(pageTitle, header)
    await this.page.getByRole('link', {name: buttonText}).first().click()
  }

  async expectTranslatedProgramOverviewPage(pageTitle: string, header: string) {
    expect(await this.page.title()).toContain(pageTitle)
    await expect(
      this.page.getByRole('heading', {
        name: header,
      }),
    ).toBeVisible()
  }

  async expectFirstPageOfApplication(): Promise<void> {
    expect(await this.page.title()).toBe('test — 1 of 2')
    await expect(this.page.getByText('Screen 1')).toBeVisible()
  }

  async expectYouAreEligibleAlert(): Promise<void> {
    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'You are likely eligible'}),
    ).toBeVisible()

    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'You may not be eligible'}),
    ).toBeHidden()
  }

  async expectYouMayNotBeEligibleAlert(): Promise<void> {
    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'You may not be eligible'}),
    ).toBeVisible()

    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'You are likely eligible'}),
    ).toBeHidden()
  }

  async expectNoEligibilityAlerts(): Promise<void> {
    await expect(
      this.page.getByTestId('eligibility-alert').getByRole('alert'),
    ).toBeHidden()
  }

  async expectClientMayNotBeEligibleAlert(): Promise<void> {
    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'Your client may not be eligible'}),
    ).toBeVisible()

    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'Your client is likely eligible'}),
    ).toBeHidden()
  }

  async expectClientIsEligibleAlert(): Promise<void> {
    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'Your client is likely eligible'}),
    ).toBeVisible()

    await expect(
      this.page
        .getByTestId('eligibility-alert')
        .getByRole('alert')
        .filter({hasText: 'Your client may not be eligible'}),
    ).toBeHidden()
  }
}
