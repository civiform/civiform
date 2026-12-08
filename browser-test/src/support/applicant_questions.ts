import {Buffer} from 'buffer'
import {expect} from './civiform_fixtures'
import {Page, Locator} from '@playwright/test'
import {readFileSync, writeFileSync, unlinkSync} from 'fs'
import {
  waitForAnyModalLocator,
  waitForPageJsLoad,
  waitForHtmxReady,
} from './wait'
import {BASE_URL} from './config'
import {
  ApplicantProgramList,
  CardSectionName,
} from '../support/applicant_program_list'
import {ApplicantProgramOverview} from './applicant_program_overview'

/** PDF bytes that pass server-side type sniffing (see FileTypeValidation). */
function bufferForApplicantFileUpload(text: string, fileName: string): Buffer {
  const extension = fileName.split('.').pop()?.toLowerCase() ?? ''
  if (extension === 'pdf') {
    if (text.startsWith('%PDF')) {
      return Buffer.from(text)
    }
    return Buffer.from(
      '%PDF-1.4\n' +
        '1 0 obj\n' +
        '<< /Type /Catalog >>\n' +
        'endobj\n' +
        'trailer\n' +
        '<<>>\n' +
        '%%EOF\n' +
        text,
    )
  }
  return Buffer.from(text)
}

export class ApplicantQuestions {
  public page!: Page
  private applicantProgramList: ApplicantProgramList
  private applicantProgramOverview: ApplicantProgramOverview

  constructor(page: Page) {
    this.page = page
    this.applicantProgramList = new ApplicantProgramList(page)
    this.applicantProgramOverview = new ApplicantProgramOverview(page)
  }

  async answerAddressQuestion(
    street: string,
    line2: string,
    city: string,
    state: string,
    zip: string,
    index = 0,
  ) {
    await this.page.fill(`.cf-address-street-1 input >> nth=${index}`, street)
    await this.page.fill(`.cf-address-street-2 input >> nth=${index}`, line2)
    await this.page.fill(`.cf-address-city input >> nth=${index}`, city)
    await this.page.selectOption(`.cf-address-state select >> nth=${index}`, {
      value: state,
    })

    await this.page.fill(`.cf-address-zip input >> nth=${index}`, zip)
  }

  async checkAddressQuestionValue(
    street: string,
    line2: string,
    city: string,
    state: string,
    zip: string,
  ) {
    // Verify elements are present
    await this.page.waitForSelector('.cf-address-street-1 input')
    await this.page.waitForSelector('.cf-address-street-2 input')
    await this.page.waitForSelector('.cf-address-city input')
    await this.page.waitForSelector('.cf-address-zip input')

    // Check values are equal to expected
    await this.validateInputValue(street, '.cf-address-street-1 input')
    await this.validateInputValue(line2, '.cf-address-street-2 input')
    await this.validateInputValue(city, '.cf-address-city input')
    await this.validateDropdownValue(state, '.cf-address-state')
    await this.validateInputValue(zip, '.cf-address-zip input')
  }

  async answerNameQuestion(
    firstName: string,
    lastName: string,
    middleName = '',
    nameSuffix = '',
    index = 0,
  ) {
    await this.page.fill(`.cf-name-first input >> nth=${index}`, firstName)
    await this.page.fill(`.cf-name-middle input >> nth=${index}`, middleName)
    await this.page.fill(`.cf-name-last input >> nth=${index}`, lastName)
    if (nameSuffix.length != 0) {
      await this.answerDropdownQuestion(nameSuffix)
    }
  }

  async checkNameQuestionValue(
    firstName: string,
    lastName: string,
    middleName = '',
  ) {
    // Verify elements are present
    await this.page.waitForSelector('.cf-name-first input')
    await this.page.waitForSelector('.cf-name-middle input')
    await this.page.waitForSelector('.cf-name-last input')

    // Check values are equal to expected
    await this.validateInputValue(firstName, '.cf-name-first input')
    await this.validateInputValue(middleName, '.cf-name-middle input')
    await this.validateInputValue(lastName, '.cf-name-last input')
  }

  async answerCheckboxQuestion(options: Array<string>) {
    for (const option of options) {
      await this.page.check(`label:has-text("${option}")`)
    }
  }

  async answerCurrencyQuestion(currency: string, index = 0) {
    await this.page.fill(`input[currency] >> nth=${index}`, currency)
  }

  /**
   * @deprecated To be removed when client side file upload end of life
   */
  async answerFileUploadQuestionLegacy(text: string, fileName = 'file.txt') {
    await this.page.setInputFiles('input[type=file]', {
      name: fileName,
      mimeType: 'image/png',
      buffer: Buffer.from(text),
    })
  }

  async answerFileUploadQuestion(text: string, fileName = 'file.pdf') {
    const mimeTypeByExtension: Record<string, string> = {
      png: 'image/png',
      jpg: 'image/jpeg',
      jpeg: 'image/jpeg',
      gif: 'image/gif',
      pdf: 'application/pdf',
      bmp: 'image/bmp',
      webp: 'image/webp',
      tiff: 'image/tiff',
    }
    const extension = fileName.split('.').pop()?.toLowerCase() ?? ''
    const mimeType =
      mimeTypeByExtension[extension] ?? 'application/octet-stream'

    await this.page.setInputFiles('input[type=file]', {
      name: fileName,
      mimeType,
      buffer: bufferForApplicantFileUpload(text, fileName),
    })
    await waitForHtmxReady(this.page)
    await this.waitBetweenFileUploads()
  }

  private async waitBetweenFileUploads() {
    // Uploads in quick succession fail against AWS in the probers, so space them out.
    // There is no page state to wait on here, only time. See #13179.

    // eslint-disable-next-line playwright/no-wait-for-timeout
    await this.page.waitForTimeout(1000)
  }

  async answerFileUploadQuestionFromAssets(fileName: string) {
    await this.page.setInputFiles('input[type=file]', 'src/assets/' + fileName)
    await waitForHtmxReady(this.page)
    await this.waitBetweenFileUploads()
  }

  /**
   * Uploads a PDF-named file whose contents are plain text, which the server rejects because the
   * contents don't match the file type.
   */
  async answerFileUploadQuestionWithMismatchedContent(
    fileName = 'not-really-a-pdf.pdf',
  ) {
    await this.page.setInputFiles('input[type=file]', {
      name: fileName,
      mimeType: 'application/pdf',
      buffer: Buffer.from('This is plain text, not a PDF.'),
    })
    await waitForHtmxReady(this.page)
  }

  /** Creates a file with the given size in MB and uploads it to the file upload question. */
  async answerFileUploadQuestionWithMbSize(mbSize: number) {
    const filePath = 'file-size-' + mbSize + '-mb.pdf'
    const header = '%PDF-1.4\n'
    writeFileSync(
      filePath,
      header + 'C'.repeat(mbSize * 1024 * 1024 - header.length),
    )
    await this.page.setInputFiles('input[type=file]', filePath)
    // The browser reads the file from disk when it uploads it, which can be
    // after this method returns (the upload may still be in flight, or start
    // on a later form submit). Keep the file until the page closes.
    this.page.once('close', () => {
      try {
        unlinkSync(filePath)
      } catch {
        // Already removed by an earlier call with the same size.
      }
    })
    // Sending a file this large can take longer than the default wait on a slow runner.
    await waitForHtmxReady(this.page, 30_000)
  }

  async answerIdQuestion(id: string, index = 0) {
    await this.page.fill(`input[type="text"] >> nth=${index}`, id)
  }

  async answerRadioButtonQuestion(checked: string) {
    await this.page.check(`text=${checked}`)
  }

  async answerYesNoQuestion(checked: string, order = 0) {
    await this.page.getByText(checked, {exact: true}).nth(order).check()
  }

  async answerDropdownQuestion(selected: string, index = 0) {
    await this.page.selectOption(
      `.cf-dropdown-question select >> nth=${index}`,
      {
        label: selected,
      },
    )
  }

  async answerPhoneQuestion(phone: string, index = 0) {
    await this.page.fill(`.cf-question-phone input >> nth=${index}`, phone)
  }

  async answerNumberQuestion(number: string, index = 0) {
    await this.page.fill(`input[type="number"] >> nth=${index}`, number)
  }

  async checkNumberQuestionValue(number: string) {
    await this.validateInputTypePresent('number')
    await this.validateInputValue(number)
  }

  async answerDateQuestion(date: string, index = 0) {
    await this.page.fill(`input[type="date"] >> nth=${index}`, date)
  }

  async checkDateQuestionValue(date: string) {
    await this.validateInputTypePresent('date')
    await this.validateInputValue(date)
  }

  async answerMemorableDateQuestion(
    year: string,
    month: string,
    day: string,
    index = 0,
  ) {
    await this.page.fill(`.cf-date-year input >> nth=${index}`, year)

    // Empty string means "delete this answer". The dropdown default is "Select"
    if (month == '') {
      month = 'Select'
    }

    await this.page.selectOption(`.cf-date-month select >> nth=${index}`, {
      label: month,
    })
    await this.page.fill(`.cf-date-day input >> nth=${index}`, day)
  }

  async checkMemorableDateQuestionValue(
    year: string,
    month: string,
    day: string,
    index = 0,
  ) {
    const yearValue = await this.page
      .locator(`.cf-date-year input >> nth=${index}`)
      .inputValue()
    expect(this.trimLeadingZeros(yearValue)).toBe(year)

    const monthValue = await this.page
      .locator(`.cf-date-month select >> nth=${index}`)
      .inputValue()
    expect(this.trimLeadingZeros(monthValue)).toBe(month)

    const dayValue = await this.page
      .locator(`.cf-date-day input >> nth=${index}`)
      .inputValue()
    expect(this.trimLeadingZeros(dayValue)).toBe(day)
  }

  trimLeadingZeros(str: string): string {
    return str.replace(/^0+/, '')
  }

  async answerTextQuestion(text: string, index = 0) {
    await this.page.fill(`input[type="text"] >> nth=${index}`, text)
  }

  async answerEmailQuestion(email: string, index = 0) {
    await this.page.fill(`input[type="email"] >> nth=${index}`, email)
  }

  async checkEmailQuestionValue(email: string) {
    await this.validateInputTypePresent('email')
    await this.validateInputValue(email)
  }

  async addEnumeratorAnswer(entityName: string) {
    await this.page.click('button:has-text("Add entity")')
    // TODO(leonwong): may need to specify row index to wait for newly added row.
    await this.page
      .locator(
        '#enumerator-fields .cf-enumerator-field input[data-entity-input]:visible',
      )
      .last()
      .fill(entityName)
  }

  async editEnumeratorAnswer(
    existingEntityName: string,
    newEntityName: string,
  ) {
    await this.page
      .locator(
        `#enumerator-fields .cf-enumerator-field input[value="${existingEntityName}"]`,
      )
      .fill(newEntityName)
  }

  async checkEnumeratorAnswerValue(entityName: string, index: number) {
    await this.page
      .locator(`#enumerator-fields .cf-enumerator-field >> nth=${index}`)
      .getByText(entityName)
      .isVisible()
  }

  /** On the review page, click "Answer" on a previously unanswered question. */
  async answerQuestionFromReviewPage(questionText: string) {
    await this.page.click(
      `.cf-applicant-summary-row:has(div:has-text("${questionText}")) a:has-text("Answer")`,
    )
    await waitForPageJsLoad(this.page)
  }

  async expectQuestionOnReviewPage(questionText: string) {
    await expect(this.page.getByText(questionText)).toBeVisible()
  }

  /** On the review page, click "Edit" to change an answer to a previously answered question. */
  async editQuestionFromReviewPage(questionText: string) {
    const locator = this.page.locator(
      `.block-summary:has(div:has-text("${questionText}")) a:has-text("Edit")`,
    )
    await locator.click()
    await waitForPageJsLoad(this.page)
  }

  async validateInputTypePresent(type: string) {
    await this.page.waitForSelector(`input[type="${type}"]`)
  }

  async validateDropdownValue(value: string, dropdownId: string) {
    expect(await this.page.innerText(dropdownId)).toContain(value)
  }

  async validateInputValue(value: string, element = 'input') {
    await this.page.waitForSelector(`${element}[value="${value}"]`)
  }

  async applyProgram(
    programName: string,
    showProgramOverviewPage = true,
    translatedOverviewTitle?: string,
    translatedLinkText?: string,
  ) {
    await this.clickApplyProgramButton(programName)

    // Clicking on "Apply" navigates to the program overview page if it's the applicant's first time applying.
    // If the applicant has already submitted an application, it will take them to the review page.
    // If the applicant has a partially completed application, it will take them to the page with the first unanswered question.
    if (showProgramOverviewPage) {
      await this.applicantProgramOverview.startApplicationFromProgramOverviewPage(
        programName,
        translatedOverviewTitle,
        translatedLinkText,
      )
    }

    await waitForPageJsLoad(this.page)
  }

  async clickApplyProgramButton(programName: string) {
    await this.page
      .locator('.cf-application-card')
      .filter({hasText: programName})
      .locator('.cf-apply-button')
      .click()

    // If we are as a guest, we will get a prompt to log in before continuing to the
    // application. Bypass this to continue as a guest.
    const loginPromptButton = this.page
      .locator('[id^="bypass-login-prompt-button-"]')
      .and(this.page.locator(':visible'))

    if ((await loginPromptButton.count()) > 0) {
      await loginPromptButton.click()
    }

    await waitForPageJsLoad(this.page)
  }

  async clickBreadcrumbHomeLink() {
    await this.page.getByRole('link', {name: 'Home'}).click()
    await waitForPageJsLoad(this.page)
  }

  async clickBreadcrumbProgramLink(programName: string) {
    await this.page.getByRole('link', {name: `${programName}`}).click()
    await waitForPageJsLoad(this.page)
  }

  async clickApplyToAnotherProgramButton() {
    await this.page.click('text="Apply to another program"')
    await waitForPageJsLoad(this.page)
  }

  async clickApplyToProgramsButton() {
    await this.page.click('text="Apply to programs"')
    await waitForPageJsLoad(this.page)
  }

  async clickBack() {
    await this.page.click('text="Back"')
    await waitForPageJsLoad(this.page)
  }

  async clickBackToHomepageButton() {
    await this.page.click('text="Back to homepage"')
    await waitForPageJsLoad(this.page)
  }

  /**
   * @deprecated
   */
  async expectProgramPublic(programName: string, description: string) {
    const tableInnerText = await this.page.innerText('main')

    expect(tableInnerText).toContain(programName)
    expect(tableInnerText).toContain(description)
  }

  async expectProgramHidden(programName: string) {
    const tableInnerText = await this.page.innerText('main')

    expect(tableInnerText).not.toContain(programName)
  }

  async gotoApplicantHomePage() {
    await this.page.goto(BASE_URL)
    await waitForPageJsLoad(this.page)
  }

  async seeEligibilityTag(programName: string, isEligible: boolean) {
    const cardLocator = this.page.locator('.cf-application-card', {
      has: this.page.locator(`:text("${programName}")`),
    })
    const tag = isEligible ? '.cf-eligible-tag' : '.cf-not-eligible-tag'
    await expect(cardLocator.locator(tag)).toHaveCount(1)
  }

  async seeNoEligibilityTags(programName: string) {
    const cardLocator = this.page.locator('.cf-application-card', {
      has: this.page.locator(`:text("${programName}")`),
    })
    await expect(cardLocator.locator('.cf-eligible-tag')).toHaveCount(0)
    await expect(cardLocator.locator('.cf-not-eligible-tag')).toHaveCount(0)
  }

  async expectPrograms({
    wantNotStartedPrograms,
    wantInProgressOrSubmittedPrograms,
  }: {
    wantNotStartedPrograms: string[]
    wantInProgressOrSubmittedPrograms: string[]
  }) {
    await this.expectProgramsinCorrectSections(
      {
        expectedProgramsInMyApplicationsSection:
          wantInProgressOrSubmittedPrograms,
        expectedProgramsInProgramsAndServicesSection: wantNotStartedPrograms,
        expectedProgramsInRecommendedSection: [],
        expectedProgramsInOtherProgramsSection: [],
      },
      /* filtersOn= */ false,
    )
  }

  async filterProgramsAndExpectInCorrectSections(
    {
      filterCategory,
      expectedProgramsInMyApplicationsSection,
      expectedProgramsInProgramsAndServicesSection,
      expectedProgramsInRecommendedSection,
      expectedProgramsInOtherProgramsSection,
    }: {
      filterCategory: string
      expectedProgramsInMyApplicationsSection: string[]
      expectedProgramsInProgramsAndServicesSection: string[]
      expectedProgramsInRecommendedSection: string[]
      expectedProgramsInOtherProgramsSection: string[]
    },
    /* Toggle whether filters have been selected */ filtersOn = false,
  ) {
    await this.filterProgramsByCategory(filterCategory)

    // Check the program count in the section headings
    await expect(
      this.page.getByRole('heading', {
        name: `Programs based on your selections (${expectedProgramsInRecommendedSection.length})`,
      }),
    ).toBeVisible()
    await expect(
      this.page.getByRole('heading', {
        name: `Other programs and services (${expectedProgramsInOtherProgramsSection.length})`,
      }),
    ).toBeVisible()

    await this.expectProgramsinCorrectSections(
      {
        expectedProgramsInMyApplicationsSection,
        expectedProgramsInProgramsAndServicesSection,
        expectedProgramsInRecommendedSection,
        expectedProgramsInOtherProgramsSection,
      },
      filtersOn,
    )
  }

  async expectProgramsinCorrectSections(
    {
      expectedProgramsInMyApplicationsSection,
      expectedProgramsInProgramsAndServicesSection,
      expectedProgramsInRecommendedSection,
      expectedProgramsInOtherProgramsSection,
    }: {
      expectedProgramsInMyApplicationsSection: string[]
      expectedProgramsInProgramsAndServicesSection: string[]
      expectedProgramsInRecommendedSection: string[]
      expectedProgramsInOtherProgramsSection: string[]
    },
    /* Toggle whether filters have been selected */ filtersOn = false,
  ) {
    const gotMyApplicationsProgramNames = await this.programNamesForSection(
      CardSectionName.MyApplications,
    )

    let gotRecommendedProgramNames
    let gotOtherProgramNames
    let gotProgramsAndServicesNames

    if (filtersOn) {
      const recommendedSectionLocator = this.page.locator(
        '.cf-application-program-section',
        {has: this.page.locator(':text("Programs based on your selections")')},
      )
      gotRecommendedProgramNames = await this.findProgramsWithSectionLocator(
        recommendedSectionLocator,
      )
      gotRecommendedProgramNames.sort()

      const otherSectionLocator = this.page.locator(
        '.cf-application-program-section',
        {has: this.page.locator(':text("Other programs and services")')},
      )
      gotOtherProgramNames =
        await this.findProgramsWithSectionLocator(otherSectionLocator)
      gotOtherProgramNames.sort()
    } else {
      gotProgramsAndServicesNames = await this.programNamesForSection(
        CardSectionName.ProgramsAndServices,
      )
      gotProgramsAndServicesNames.sort()
    }

    // Sort results before comparing since we don't care about order.
    expectedProgramsInMyApplicationsSection.sort()
    expectedProgramsInProgramsAndServicesSection.sort()
    expectedProgramsInRecommendedSection.sort()
    expectedProgramsInOtherProgramsSection.sort()
    gotMyApplicationsProgramNames.sort()

    expect(gotMyApplicationsProgramNames).toEqual(
      expectedProgramsInMyApplicationsSection,
    )

    if (filtersOn) {
      expect(gotRecommendedProgramNames).toEqual(
        expectedProgramsInRecommendedSection,
      )
      expect(gotOtherProgramNames).toEqual(
        expectedProgramsInOtherProgramsSection,
      )
    } else {
      expect(gotProgramsAndServicesNames).toEqual(
        expectedProgramsInProgramsAndServicesSection,
      )
    }
  }

  async expectPreScreenerForm(preScreenerFormName: string) {
    const sectionLocator = this.page.locator('[aria-label="Get Started"]')

    const programTitlesLocator = sectionLocator.locator(
      '.cf-application-card-title',
    )

    await expect(programTitlesLocator).toHaveText(preScreenerFormName)
  }

  private programNamesForSection(
    sectionName: CardSectionName,
  ): Promise<string[]> {
    const sectionLocator =
      this.applicantProgramList.getCardSectionLocator(sectionName)
    return this.findProgramsWithSectionLocator(sectionLocator)
  }

  private findProgramsWithSectionLocator(sectionLocator: Locator) {
    const programTitlesLocator = sectionLocator.locator(
      '.cf-application-card .cf-application-card-title',
    )
    return programTitlesLocator.allTextContents()
  }

  async clickNext() {
    await this.page.click('text="Save and next"')
    await waitForPageJsLoad(this.page)
  }

  async clickContinue() {
    await this.page.click('text="Continue"')
    await waitForPageJsLoad(this.page)
  }

  async clickContinueEditing() {
    await this.page.click('text="Continue editing"')
    await waitForPageJsLoad(this.page)
  }

  async clickExitApplication() {
    await this.page.click('text="Exit application"')
    await waitForPageJsLoad(this.page)
  }

  async clickPrevious() {
    await this.page.click('text="Previous"')
    await waitForPageJsLoad(this.page)
  }

  /**
   * @deprecated
   */
  async clickSkip() {
    await this.page.click('text="Skip"')
    await waitForPageJsLoad(this.page)
  }

  async clickReview() {
    const reviewButton = 'text="Review and submit"'
    await this.page.click(reviewButton)
    await waitForPageJsLoad(this.page)
  }

  async clickSubmit() {
    await this.page.click('text="Submit"')
    await waitForPageJsLoad(this.page)
  }

  async clickSubmitApplication() {
    await this.page.click('text="Submit application"')
    await waitForPageJsLoad(this.page)
  }

  async expectSubmitApplicationButton() {
    await expect(
      this.page.getByRole('button', {name: 'Submit application'}),
    ).toBeVisible()
  }

  async clickDownload() {
    const downloadButton = 'text="Download your application"'
    const [downloadEvent] = await Promise.all([
      this.page.waitForEvent('download'),
      this.page.click(downloadButton),
    ])
    const path = await downloadEvent.path()
    if (!path) {
      throw new Error('Download failed: File path is null.')
    }

    const fileContent = readFileSync(path, 'utf8')
    if (fileContent.length === 0) {
      throw new Error('Download failed: File content is empty.')
    }

    await waitForPageJsLoad(this.page)
  }

  async clickConfirmAddress() {
    await this.page.getByRole('button', {name: 'Confirm address'}).click()
    await waitForPageJsLoad(this.page)
  }

  async clickEdit() {
    await this.page.click('text="Edit"')
    await waitForPageJsLoad(this.page)
  }

  async clickGoBackAndEdit() {
    await this.page.getByRole('button', {name: 'Go back and edit'}).click()
    await waitForPageJsLoad(this.page)
  }

  async clickEditMyResponses() {
    await this.page.getByRole('button', {name: 'Edit my responses'}).click()
    await waitForPageJsLoad(this.page)
  }

  /**
   * Remove the enumerator answer specified by entityName.
   * Note: only works if the value is in the DOM, i.e. was set at page load. Does not work if the
   * value has been filled after the page loaded. Explanation: https://stackoverflow.com/q/10645552
   */
  async deleteEnumeratorEntity(entityName: string) {
    this.page.once('dialog', async (dialog) => {
      await dialog.accept()
    })
    await this.page
      .locator(`.cf-enumerator-field:has(input[value="${entityName}"])`)
      .getByRole('button')
      .click()
  }

  /** Remove the enumerator entity at entityIndex (1-based) */
  async deleteEnumeratorEntityByIndex(entityIndex: number) {
    this.page.once('dialog', async (dialog) => {
      await dialog.accept()
    })
    await this.page
      .locator(
        `#enumerator-fields .cf-enumerator-field .cf-enumerator-delete-button >> nth=${entityIndex}`,
      )
      .click()
  }

  // The helpers below drive an enumerator whose list set has an initial question. Each entity is
  // a row labeled "{entityType} #N" (N is 1-based, as shown in the UI). The first row is also
  // labeled by the enumerator question text, so lookups match the row label as a substring.

  /** Clicks "Add {entityType}" and waits for the new initial-question row to render. */
  async clickAddInitialQuestionEntity(entityType: string) {
    await this.page
      .locator('#cf-block-form')
      .getByRole('button', {name: `Add ${entityType}`})
      .click()
    await waitForHtmxReady(this.page)
  }

  /** Adds a row for a single-input text initial question and fills it with `value`. */
  async addTextInitialQuestionEntity(entityType: string, value: string) {
    const rowNumber = (await this.countInitialQuestionEntities(entityType)) + 1
    await this.clickAddInitialQuestionEntity(entityType)
    await this.page
      .locator('#cf-block-form')
      .getByRole('textbox', {name: `${entityType} #${rowNumber}`})
      .fill(value)
  }

  /** Adds a row for a name initial question and fills its first and last name. */
  async addNameInitialQuestionEntity(
    entityType: string,
    firstName: string,
    lastName: string,
  ) {
    const rowNumber = (await this.countInitialQuestionEntities(entityType)) + 1
    await this.clickAddInitialQuestionEntity(entityType)
    const row = this.nameInitialQuestionEntityRow(entityType, rowNumber)
    await row.getByRole('textbox', {name: 'First name'}).fill(firstName)
    await row.getByRole('textbox', {name: 'Last name'}).fill(lastName)
  }

  /** Adds a row for a radio button initial question and selects `option` in it. */
  async addRadioButtonInitialQuestionEntity(
    entityType: string,
    option: string,
  ) {
    await this.clickAddInitialQuestionEntity(entityType)
    await this.page
      .locator('#cf-block-form')
      .getByText(option, {exact: true})
      .last()
      .click()
  }

  /**
   * Removes the initial-question row with an input whose value attribute is `entityText`, and
   * accepts the confirmation dialog.
   * Note: like deleteEnumeratorEntity, this only works for rows saved before the page loaded, since
   * typing does not update the value attribute. Use removeInitialQuestionEntityByIndex for rows
   * that text can't single out: blank rows, duplicate rows, rows added since the page loaded, and
   * radio button rows (whose inputs carry every option's value).
   */
  async removeInitialQuestionEntity(entityText: string) {
    this.page.once('dialog', (dialog) => void dialog.accept())
    await this.page
      .locator(
        `#cf-block-form .cf-enumerator-field:has(input[value="${entityText}"])`,
      )
      .getByRole('button', {name: /^Remove /})
      .click()
  }

  /**
   * Removes the initial-question row numbered `entityIndex` (1-based, as in its "Remove
   * {entityType} #N" button) and accepts the confirmation dialog. Works for both saved rows and
   * rows added since the page loaded. The entity type isn't needed since a list set screen shows a
   * single list set.
   */
  async removeInitialQuestionEntityByIndex(entityIndex: number) {
    this.page.once('dialog', (dialog) => void dialog.accept())
    await this.page
      .locator('#cf-block-form')
      .getByRole('button', {name: new RegExp(`^Remove .+ #${entityIndex}$`)})
      .click()
  }

  /**
   * Removes the name initial-question row whose first and last name match, and accepts the
   * confirmation dialog.
   * Note: like deleteEnumeratorEntity, this only works for rows saved before the page loaded, since
   * it matches the inputs' value attributes, which typing does not update.
   */
  async removeNameInitialQuestionEntity(firstName: string, lastName: string) {
    this.page.once('dialog', (dialog) => void dialog.accept())
    await this.page
      .locator(
        `#cf-block-form .cf-enumerator-field:has(input[value="${firstName}"]):has(input[value="${lastName}"])`,
      )
      .getByRole('button', {name: /^Remove /})
      .click()
  }

  // A name initial-question row is a group labeled "{entityType} #{rowNumber}".
  private nameInitialQuestionEntityRow(entityType: string, rowNumber: number) {
    return this.page
      .locator('#cf-block-form')
      .getByRole('group', {name: `${entityType} #${rowNumber}`})
  }

  private async countInitialQuestionEntities(entityType: string) {
    return this.page
      .locator('#cf-block-form')
      .getByRole('button', {name: `Remove ${entityType} #`})
      .count()
  }

  /**
   * On the review page, users can download already-uploaded files;
   * this method downloads one of them and returns the file content.
   *
   * The anchor text for the download link is the name
   * of the file.
   */
  async downloadSingleQuestionFromReviewPage(
    downloadText = 'click to download',
  ) {
    // Assert that we're on the review page.
    await expect(this.page.getByText('Review and submit')).toBeVisible()

    const [downloadEvent] = await Promise.all([
      this.page.waitForEvent('download'),
      this.page.click(`a:has-text("${downloadText}")`),
    ])
    const path = await downloadEvent.path()
    if (path === null) {
      throw new Error('download failed')
    }
    return readFileSync(path, 'utf8')
  }

  /**
   * On the upload page, users can download already-uploaded files;
   * this method downloads the one specified by the user returns the file content.
   * @deprecated To be removed when client side file upload end of life
   */
  async downloadFileFromUploadPageLegacy(fileName: string) {
    const [downloadEvent] = await Promise.all([
      this.page.waitForEvent('download'),
      this.page.getByText(fileName).click(),
    ])
    const path = await downloadEvent.path()
    if (path === null) {
      throw new Error('download failed')
    }
    return readFileSync(path, 'utf8')
  }

  async downloadFileFromUploadPage(fileName: string) {
    const fileLink = this.page.getByRole('link', {name: fileName, exact: true})
    try {
      const [downloadEvent] = await Promise.all([
        this.page.waitForEvent('download', {timeout: 5000}),
        fileLink.click(),
      ])
      const path = await downloadEvent.path()
      if (path === null) {
        throw new Error('download failed')
      }
      return readFileSync(path, 'utf8')
    } catch {
      // Some browsers render file links inline and do not emit a download event.
      const href = await fileLink.getAttribute('href')
      if (!href) {
        throw new Error(`download link for ${fileName} has no href`)
      }
      const fileUrl = new URL(href, this.page.url()).toString()
      const response = await this.page.request.get(fileUrl)
      if (!response.ok()) {
        throw new Error(`failed to fetch file content: ${response.status()}`)
      }
      const body = await response.body()
      return body.toString('utf8')
    }
  }

  async downloadFileFromReviewPage(fileName: string) {
    await expect(
      this.page.getByRole('heading', {name: 'Program application summary'}),
    ).toBeVisible()

    const [downloadEvent] = await Promise.all([
      this.page.waitForEvent('download'),
      this.page.getByText(fileName).click(),
    ])
    const path = await downloadEvent.path()
    if (path === null) {
      throw new Error('download failed')
    }
    return readFileSync(path, 'utf8')
  }

  async returnToProgramsFromSubmissionPage() {
    // Assert that we're on the submission page.
    await this.expectConfirmationPage()
    await this.clickBackToHomepageButton()

    // If we are a guest, we will get a prompt to log in before going back to the
    // programs page. Bypass this to continue as a guest.
    const pageContent = await this.page.textContent('html')
    if (pageContent!.includes('Continue without an account')) {
      await this.page.click('text="Continue without an account"')
    }

    // Ensure that we redirected to the programs list page.
    await this.expectProgramsPage()
  }

  // Expect the program index (home) page
  async expectProgramsPage() {
    await waitForPageJsLoad(this.page)
    await expect(this.page).toHaveURL(/\/programs$/)
  }

  async expectReviewPage() {
    await expect(
      this.page.locator('[data-testid="programSummary"]'),
    ).toBeAttached()
  }

  async expectConfirmationPage() {
    await expect(this.page.getByText('Your application details')).toBeVisible()
  }

  async expectPreScreenerReviewPage() {
    expect(await this.page.innerText('h2')).toContain(
      'Benefits pre-screener summary',
    )
  }

  async expectPreScreenerConfirmationPage(
    wantUpsell: boolean,
    wantTrustedIntermediary: boolean,
    wantEligiblePrograms: string[],
  ) {
    if (wantTrustedIntermediary) {
      await expect(
        this.page.getByRole('heading', {
          name: 'Programs your client may qualify for',
        }),
      ).toBeVisible()
    } else {
      await expect(
        this.page.getByRole('heading', {name: 'Programs you may qualify for'}),
      ).toBeVisible()
    }

    const createAccountHeading = this.page.getByRole('heading', {
      name: 'To access your application later, create an account',
    })
    if (wantUpsell) {
      await expect(createAccountHeading).toBeVisible()
    } else {
      await expect(createAccountHeading).toBeHidden()
    }

    const programLocator = this.page.locator(
      '.cf-applicant-cif-eligible-program-name',
    )

    if (wantEligiblePrograms.length == 0) {
      await expect(programLocator).toHaveCount(0)
    } else {
      await expect(programLocator).toHaveCount(wantEligiblePrograms.length)
      const allProgramTitles = await programLocator.allTextContents()
      expect(allProgramTitles.sort()).toEqual(wantEligiblePrograms.sort())
    }
  }

  async expectIneligiblePage() {
    await expect(this.page).toHaveTitle('Ineligible for program')

    await expect(
      this.page
        .getByText('You may not be eligible for this program')
        .and(this.page.getByRole('heading')),
    ).toBeVisible()

    await expect(this.page.getByText('Apply to another program')).toBeVisible()
    await expect(this.page.getByText('Edit my responses')).toBeVisible()
  }

  async expectFrenchIneligiblePage() {
    await expect(this.page).toHaveTitle('Pas éligible au programme')

    await expect(
      this.page
        .getByText("Vous n'êtes peut-être pas éligible à ce programme")
        .and(this.page.getByRole('heading')),
    ).toBeVisible()

    await expect(
      this.page.getByText("S'inscrire à un autre programme"),
    ).toBeVisible()
    await expect(this.page.getByText('Modifier mes réponses')).toBeVisible()
  }

  async clickGoBackAndEditOnIneligiblePage() {
    await this.page
      .getByRole('button', {
        name: 'Edit my responses',
      })
      .click()
    await waitForPageJsLoad(this.page)
  }

  async expectDuplicatesPage() {
    expect(await this.page.innerText('h2')).toContain(
      'There are no changes to save',
    )
  }

  async expectIneligibleQuestion(questionText: string) {
    await expect(
      this.page
        .getByRole('alert')
        .getByRole('listitem')
        .getByText(questionText),
    ).toHaveCount(1)
  }

  async expectIneligibleQuestionsCount(number: number) {
    await expect(
      this.page.getByRole('alert').getByRole('listitem'),
    ).toHaveCount(number)
  }

  async expectQuestionIsNotEligible(questionText: string) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator).toHaveCount(1)
    await expect(
      questionLocator.locator('.cf-applicant-not-eligible-text'),
    ).toHaveCount(1)
  }

  async expectQuestionHasNoEligibilityIndicator(questionText: string) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator).toHaveCount(1)
    await expect(
      questionLocator.locator('.cf-applicant-not-eligible-text'),
    ).toHaveCount(0)
  }

  async expectVerifyAddressPage(hasAddressSuggestions: boolean) {
    await expect(
      this.page.getByRole('heading', {name: 'Confirm your address'}),
    ).toBeVisible()

    // Note: If there's only one suggestion, the heading will be "Suggested address"
    // not "Suggested addresses". But, our browser setup always returns multiple
    // suggestions so we can safely assert the heading is always "Suggested addresses".
    await expect(
      this.page.getByRole('heading', {name: 'Suggested addresses'}),
    ).toBeVisible({visible: hasAddressSuggestions})
  }

  async expectFrenchVerifyAddressPage(hasAddressSuggestions: boolean) {
    await expect(
      this.page.getByRole('heading', {name: 'Confirmez votre adresse'}),
    ).toBeVisible()

    await expect(
      this.page.getByRole('heading', {name: 'Adresses suggérées'}),
    ).toBeVisible({visible: hasAddressSuggestions})
  }

  async expectAddressPage() {
    expect(await this.page.innerText('legend')).toContain('With Correction')
  }

  async selectAddressSuggestion(addressName: string) {
    await this.page.click(`label:has-text("${addressName}")`)
  }

  async expectQuestionAnsweredOnReviewPage(
    questionText: string,
    answerText: string,
  ) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator).toHaveCount(1)
    const summaryRowText = await questionLocator.innerText()
    expect(summaryRowText.includes(answerText)).toBeTruthy()
  }

  async expectQuestionExistsOnReviewPage(questionText: string) {
    await expect(
      this.page.getByRole('listitem').getByText(questionText),
    ).toBeVisible()
  }

  async expectQuestionDoesNotExistOnReviewPage(questionText: string) {
    await expect(
      this.page.getByRole('listitem').getByText(questionText),
    ).toBeHidden()
  }

  async submitFromReviewPage() {
    // Assert that we're on the review page.
    await this.expectReviewPage()

    // Click on submit button.
    await this.clickSubmitApplication()
  }

  async downloadFromConfirmationPage(): Promise<void> {
    // Assert that we're on the confirmation page.
    await this.expectConfirmationPage()
    // Click on the download button
    await this.clickDownload()
  }

  async validateHeader(lang: string) {
    await expect(this.page.locator('html')).toHaveAttribute('lang', lang)
    expect(await this.page.innerHTML('head')).toContain(
      '<meta name="viewport" content="width=device-width, initial-scale=1">',
    )
  }

  async validateQuestionIsOnPage(questionText: string) {
    await expect(
      this.page
        .locator('.cf-applicant-question-text')
        .filter({hasText: questionText}),
    ).toBeVisible()
  }

  async validatePreviouslyAnsweredText(questionText: string) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator.locator('.summary-answer')).toBeVisible()
  }

  async validateNoPreviouslyAnsweredText(questionText: string) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator.locator('.summary-answer')).toHaveText('-')
  }

  async validateNoPreviouslyAnsweredTextFileUpload(questionText: string) {
    const questionLocator = this.page.locator('.cf-applicant-summary-row', {
      has: this.page.locator(`:text("${questionText}")`),
    })
    await expect(questionLocator.locator('.summary-answer')).toHaveText(
      '-- NO FILE SELECTED --',
    )
  }

  async seeStaticQuestion(questionText: string) {
    expect(await this.page.textContent('html')).toContain(questionText)
  }

  async expectRequiredQuestionError(questionLocator: string) {
    expect(await this.page.innerText(questionLocator)).toContain(
      'This question is required',
    )
  }
  async expectErrorOnReviewModal() {
    const modalTitle = 'Some answers on this page need to be fixed'
    const modalContent =
      'This page of your application either has some errors or some fields were left blank. If you continue to the review page, none of the information entered on this page will be saved until the errors are corrected.'
    const modalContinueButton = 'Go to the review page without saving'
    const modalFixButton = 'Stay here and fix your answers'

    const modal = this.page.getByRole('dialog')
    await expect(modal.getByText(modalTitle)).toBeVisible()
    await expect(modal.getByText(modalContent)).toBeVisible()
    await expect(
      modal.getByRole('button').getByText(modalContinueButton),
    ).toBeVisible()
    await expect(
      modal.getByRole('button').getByText(modalFixButton),
    ).toBeVisible()
  }

  async clickReviewWithoutSaving() {
    const buttonText = 'Go to the review page without saving'
    await this.page.click(`button:has-text("${buttonText}")`)
  }

  async expectErrorOnPreviousModal() {
    const modalTitle = 'Some answers on this page need to be fixed'
    const modalContent =
      'This page of your application either has some errors or some fields were left blank. If you continue to the previous page, none of the information entered on this page will be saved until the errors are corrected.'
    const modalContinueButton = 'Go to the previous page without saving'
    const modalFixButton = 'Stay here and fix your answers'

    const modal = this.page.getByRole('dialog')
    await expect(modal.getByText(modalTitle)).toBeVisible()
    await expect(modal.getByText(modalContent)).toBeVisible()
    await expect(
      modal.getByRole('button').getByText(modalContinueButton),
    ).toBeVisible()
    await expect(
      modal.getByRole('button').getByText(modalFixButton),
    ).toBeVisible()
  }

  async clickPreviousWithoutSaving() {
    const buttonText = 'Go to the previous page without saving'
    await this.page.click(`button:has-text("${buttonText}")`)
  }

  async clickStayAndFixAnswers() {
    const buttonText = 'Stay here and fix your answers'
    await this.page.click(`button:has-text("${buttonText}")`)
  }

  async completeApplicationWithPaiQuestions(
    programName: string,
    firstName: string,
    middleName: string,
    lastName: string,
    email: string,
    phone: string,
  ) {
    await this.applyProgram(programName)
    await this.answerNameQuestion(firstName, lastName, middleName)
    await this.answerEmailQuestion(email)
    await this.answerPhoneQuestion(phone)
    await this.clickContinue()
    await this.submitFromReviewPage()
    await this.page.getByRole('button', {name: 'End your session'}).click()
  }

  async expectMayBeEligibileAlertToBeVisible() {
    await expect(
      this.page.getByRole('heading', {name: 'may be eligible'}),
    ).toBeVisible()
    await expect(
      this.page.getByRole('heading', {name: 'may not be eligible'}),
    ).not.toBeAttached()
  }

  async expectMayBeEligibileAlertToBeHidden() {
    await expect(
      this.page.getByRole('heading', {name: 'may be eligible'}),
    ).not.toBeAttached()
  }

  async expectIneligibleQuestionInReviewPageAlert(questionText: string) {
    await expect(
      this.page
        .getByRole('heading', {name: 'may not be eligible'})
        .locator('..')
        .getByRole('listitem')
        .filter({hasText: questionText}),
    ).toBeAttached()
  }

  async expectMayNotBeEligibileAlertToBeVisible() {
    await expect(
      this.page.getByRole('heading', {name: 'may not be eligible'}),
    ).toBeVisible()
    await expect(
      this.page.getByRole('heading', {name: 'may be eligible'}),
    ).not.toBeAttached()
  }

  async expectMayNotBeEligibleAlertToBeHidden() {
    await expect(
      this.page.getByRole('heading', {name: 'may not be eligible'}),
    ).not.toBeAttached()
  }

  async expectTitle(page: Page, title: string) {
    await expect(page).toHaveTitle(title)
  }

  async filterProgramsByCategory(category: string) {
    await this.page
      .locator('#ns-category-filter-form')
      .getByText(category)
      .check()
    await this.page
      .getByRole('button', {name: 'Apply selections', exact: true})
      .click()
    await waitForHtmxReady(this.page)
  }

  // On the application summary page, find the block with the given name
  // and click "Edit"
  async editBlock(blockName: string) {
    await this.page
      .locator(
        '.block-summary:has-text("' +
          blockName +
          '") >> .summary-edit-button:has-text("Edit")',
      )
      .click()
  }

  async continueToApplicationFromLoginPromptModal() {
    await this.page.getByRole('link', {name: 'Continue to application'}).click()
  }

  async expectLoginModal() {
    const modal = await waitForAnyModalLocator(this.page)
    await expect(modal).toContainText('Sign in')
  }
}
