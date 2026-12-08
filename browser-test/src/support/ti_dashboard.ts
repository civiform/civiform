import {expect} from './civiform_fixtures'
import {Page} from '@playwright/test'
import {waitForPageJsLoad} from './wait'

/*
 * This class is to test Civiform in the TI path
 * It implements functionality to create a new client,Test if the given client is present/not present in the dashboard
 * It can also update a Client's Data of Birth to a new one
 * It also have a ClientInformation Interface to easily store clients
 * It requires the tests to be logged as a TI
 */
export class TIDashboard {
  public page!: Page

  constructor(page: Page) {
    this.page = page
  }

  async gotoTIDashboardPage(page: Page, fromApplicantHomepage?: boolean) {
    if (fromApplicantHomepage) {
      await page.getByRole('link', {name: 'Select a new client'}).click()
    } else {
      await page.click('text="View and add clients"')
    }
    await waitForPageJsLoad(this.page)
  }

  async goToAccountSettingsPage(page: Page) {
    await page.getByRole('link', {name: 'Account settings'}).click()
    await waitForPageJsLoad(this.page)
  }

  async goToProgramsPageForCurrentClient() {
    await this.page.click('text="CiviForm"')
    await waitForPageJsLoad(this.page)
  }

  async createClient(client: ClientInformation) {
    await this.page.getByRole('link', {name: 'Add new client'}).click()
    await waitForPageJsLoad(this.page)
    await this.page.fill('#email-input', client.emailAddress)
    await this.page.fill('#first-name-input', client.firstName)
    await this.page.fill('#middle-name-input', client.middleName)
    await this.page.fill('#last-name-input', client.lastName)
    if (client.nameSuffix != undefined) {
      await this.page.selectOption(
        '#name-suffix-select',
        client.nameSuffix.toString(),
      )
    }
    await this.fillDateOfBirth(client.dobDate)
    if (client.notes != undefined) {
      await this.page.fill('#ti-note-input', client.notes)
    }
    if (client.phoneNumber != undefined) {
      await this.page.fill('#phone-number-input', client.phoneNumber)
    }

    await this.page.getByRole('button', {name: 'Save'}).click()
    await waitForPageJsLoad(this.page)
    await this.gotoTIDashboardPage(this.page)
  }

  async createMultipleClients(nameBase: string, copies: number) {
    await this.page.getByRole('link', {name: 'Add new client'}).click()
    await waitForPageJsLoad(this.page)
    const addNewClientUrl = this.page.url()

    for (let i = 1; i <= copies; i++) {
      await this.page.goto(addNewClientUrl)
      await waitForPageJsLoad(this.page)
      await this.page.fill('#email-input', nameBase + i + '@test.com')
      await this.page.fill('#first-name-input', nameBase + i)
      await this.page.fill('#last-name-input', 'last')
      await this.fillDateOfBirth('2021-05-10')
      await this.page.getByRole('button', {name: 'Save'}).click()
      await waitForPageJsLoad(this.page)
    }
    await this.gotoTIDashboardPage(this.page)
  }

  async updateClientEmailAddress(client: ClientInformation, newEmail: string) {
    await this.page
      .getByRole('listitem')
      .filter({hasText: client.emailAddress})
      .getByText('Edit')
      .click()
    await waitForPageJsLoad(this.page)
    await this.expectEditHeadingToBeVisible()

    await this.page.fill('#email-input', newEmail)
    await this.page.click('text="Save"')
    await waitForPageJsLoad(this.page)
  }

  async updateClientTiNoteAndPhone(
    client: ClientInformation,
    tiNote: string,
    phone: string,
  ) {
    await this.page
      .getByRole('listitem')
      .filter({hasText: client.emailAddress})
      .getByText('Edit')
      .click()
    await waitForPageJsLoad(this.page)
    await this.expectEditHeadingToBeVisible()

    await this.page.fill('#phone-number-input', phone)
    await this.page.fill('#ti-note-input', tiNote)
    await this.page.click('text="Save"')
    await waitForPageJsLoad(this.page)
  }

  async updateClientDateOfBirth(client: ClientInformation, newDobDate: string) {
    await this.page
      .getByRole('listitem')
      .filter({hasText: client.emailAddress})
      .getByText('Edit')
      .click()
    await waitForPageJsLoad(this.page)
    await this.expectEditHeadingToBeVisible()

    // The success alert should not be present before the form is submitted
    await this.expectSuccessAlertNotPresent()

    await this.fillDateOfBirth(newDobDate)
    await this.page.click('text="Save"')
    await this.expectSuccessAlertOnUpdate()
  }

  /** Fills the memorable-date DOB fields from an ISO yyyy-MM-dd string. */
  async fillDateOfBirth(isoDate: string) {
    const [year, month, day] = isoDate.split('-')
    await this.page.selectOption('#date-of-birth-month', String(Number(month)))
    await this.page.fill('#date-of-birth-day', String(Number(day)))
    await this.page.fill('#date-of-birth-year', year)
  }

  async expectSuccessAlertNotPresent() {
    const editElement = await this.page.innerHTML('main')
    expect(editElement).not.toContain('.usa-alert--success')
  }

  async expectEditFormContainsTiNoteAndPhone(client: ClientInformation) {
    await this.page
      .getByRole('listitem')
      .filter({hasText: client.emailAddress})
      .getByText('Edit')
      .click()
    await waitForPageJsLoad(this.page)
    await this.expectEditHeadingToBeVisible()
    expect(await this.page.textContent('html')).toContain(client.notes)
  }

  async expectDashboardClientContainsTiNoteAndFormattedPhone(
    client: ClientInformation,
    phone: string,
  ) {
    const cardContainer = this.page.locator(
      `.usa-card__container:has-text("${client.lastName}, ${client.firstName}")`,
    )
    const cardText = await cardContainer.innerText()
    expect(cardText).toContain(client.notes)
    expect(cardText).toContain(phone) // This should be in (xxx) xxx-xxxx format.
  }

  async expectDashboardContainClient(client: ClientInformation) {
    const cardContainer = this.page.locator(
      `.usa-card__container:has-text("${client.lastName}, ${client.firstName}")`,
    )
    const cardText = await cardContainer.innerText()
    expect(cardText).toContain(client.emailAddress)
    expect(cardText).toContain(client.dobDate)
  }

  async expectDashboardNotContainClient(client: ClientInformation) {
    const tableInnerText = await this.page.innerText('.usa-card-group')
    expect(tableInnerText).not.toContain(client.emailAddress)
    expect(tableInnerText).not.toContain(client.firstName)
    expect(tableInnerText).not.toContain(client.lastName)
  }

  async expectClientContainsNumberOfApplications(num: string) {
    const cardContainer = this.page.locator('.usa-card__body')
    const cardText = await cardContainer.innerText()
    expect(cardText).toContain(
      `${num} application${num == '1' ? '' : 's'} submitted`,
    )
  }

  async expectClientContainsProgramNames(programs: string[]) {
    await expect(this.page.locator('#card_applications')).toHaveText(
      programs.join(', '),
    )
  }

  async searchByDateOfBirth(dobDay: string, dobMonth: string, dobYear: string) {
    await this.page.fill('label:has-text("Day")', dobDay)
    await this.page.selectOption('#date-of-birth-month', dobMonth)
    await this.page.fill('label:has-text("Year")', dobYear)
    await this.page.click('button:text("Search")')
  }

  async searchByNameAndDateOfBirth(
    name: string,
    dobDay: string,
    dobMonth: string,
    dobYear: string,
  ) {
    await this.page.fill('label:has-text("Search by name(s)")', name)
    await this.page.fill('label:has-text("Day")', dobDay)
    await this.page.selectOption('#date-of-birth-month', dobMonth)
    await this.page.fill('label:has-text("Year")', dobYear)
    await this.page.click('button:text("Search")')
  }

  async clickOnViewApplications() {
    await this.page
      .locator('.usa-card__container a:text("View applications")')
      .click()
    await waitForPageJsLoad(this.page)
  }

  async expectEditHeadingToBeVisible() {
    await expect(
      this.page.getByRole('heading', {name: 'Edit Client'}),
    ).toBeVisible()
  }

  async expectSearchHeadingToBeVisible() {
    await expect(this.page.getByRole('heading', {name: 'Search'})).toBeVisible()
  }

  async expectSuccessToast(successToastMessage: string) {
    await expect(
      this.page.locator('#toast-container .bg-cf-toast-success'),
    ).toContainText(successToastMessage)
  }

  async expectSuccessAlertOnUpdate() {
    const alertContainer = await this.page.innerHTML('.usa-alert--success')

    expect(alertContainer).toContain(
      'Client info has been successfully updated.',
    )
  }
  async expectSuccessAlertOnAddNewClient() {
    const alertContainer = await this.page.innerHTML('.usa-alert--success')

    expect(alertContainer).toContain('New client successfully created.')
  }

  async expectIneligiblePage() {
    expect(await this.page.innerText('h2')).toContain(
      'your client may not qualify',
    )
  }

  async expectPageNumberButton(pageNum: string) {
    expect(await this.page.innerHTML('.usa-pagination__list')).toContain(
      `aria-label="Page${pageNum}"`,
    )
  }

  async expectPageNumberButtonNotPresent(pageNum: string) {
    expect(await this.page.innerHTML('.usa-pagination__list')).not.toContain(
      `aria-label="Page${pageNum}"`,
    )
  }

  async expectDateSearchError() {
    const errorDiv = await this.page.innerHTML('#date-of-birth-search-error')
    expect(errorDiv).toContain('Error:')
  }

  async expectApplyingForBannerNotPresent() {
    const tiBanner = this.page.getByRole('banner').locator('.ti-banner')
    await expect(tiBanner).toBeHidden()
  }

  async expectRedDateFieldOutline(
    missingMonth: boolean,
    missingDay: boolean,
    missingYear: boolean,
  ) {
    if (missingMonth) {
      await expect(this.page.locator('#date-of-birth-month')).toContainClass(
        'usa-input--error',
      )
    }
    if (missingDay) {
      await expect(this.page.locator('#date-of-birth-day')).toContainClass(
        'usa-input--error',
      )
    }
    if (missingYear) {
      await expect(this.page.locator('#date-of-birth-year')).toContainClass(
        'usa-input--error',
      )
    }
  }

  async createClientAndApply(client: ClientInformation) {
    await this.gotoTIDashboardPage(this.page)
    await this.createClient(client)
    await this.clickOnViewApplications()
  }
}

/*
 * This class helps to test the TrustesIntermediary dashboard changes
 * We should be logged as a TI to use this class
 */
export interface ClientInformation {
  emailAddress: string
  firstName: string
  middleName: string
  lastName: string
  nameSuffix?: string
  dobDate: string
  phoneNumber?: string
  notes?: string
}
