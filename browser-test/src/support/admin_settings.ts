import {expect} from './civiform_fixtures'
import {Page} from '@playwright/test'
import {BASE_URL} from './config'
import {waitForPageJsLoad} from './wait'

export class AdminSettings {
  public page!: Page

  constructor(page: Page) {
    this.page = page
  }

  async gotoAdminSettings() {
    await this.page.goto(BASE_URL + `/admin/settings`)
    await waitForPageJsLoad(this.page)
    await expect(
      this.page.getByRole('heading', {name: 'Settings', exact: true}),
    ).toBeVisible()
  }

  async enableSetting(settingName: string) {
    await this.page
      .locator(`[data-testid="enable-${settingName}"] + label`)
      .click()
  }

  async disableSetting(settingName: string) {
    await this.page
      .locator(`[data-testid="disable-${settingName}"] + label`)
      .click()
  }

  async expectEnabled(settingName: string) {
    await expect(this.page.getByTestId(`enable-${settingName}`)).toBeChecked()
  }

  async expectDisabled(settingName: string) {
    await expect(this.page.getByTestId(`disable-${settingName}`)).toBeChecked()
  }

  async setStringSetting(settingName: string, value: string) {
    await this.page
      .getByTestId(`string-${settingName}`)
      .locator('input')
      .fill(value)
  }

  async expectStringSetting(settingName: string, value: string) {
    await expect(
      this.page.getByTestId(`string-${settingName}`).locator('input'),
    ).toHaveValue(value)
  }

  async setEnumSetting(settingName: string, value: string) {
    await this.page
      .getByTestId(`enum-${settingName}`)
      .locator('select')
      .selectOption(value)
  }

  async saveChanges(expectUpdated = true, expectError = false) {
    await this.page.click('button:text("Save changes")')

    const toastContainer = this.page.locator('#toast-container')

    if (expectUpdated) {
      await expect(toastContainer).toContainText('Settings updated')
    } else if (expectError) {
      await expect(toastContainer).toContainText(
        "Error: That update didn't look quite right. Please fix the errors in the form and try saving again.",
      )
    } else {
      await expect(toastContainer).toContainText('No changes to save')
    }
  }

  async expectColorContrastErrorVisible() {
    await expect(
      this.page.getByText(
        "This color doesn't have enough contrast to be legible with white text.",
      ),
    ).toBeVisible()
  }
}
