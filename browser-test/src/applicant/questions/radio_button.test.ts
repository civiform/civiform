import {Page} from '@playwright/test'
import {test, expect} from '../../support/civiform_fixtures'
import {
  AdminPrograms,
  loginAsAdmin,
  logout,
  validateAccessibility,
  validateScreenshot,
  selectApplicantLanguage,
} from '../../support'
import {SAMPLE_QUESTIONS, Seeding} from '../../support/seeding'

test.describe('Radio button question for applicant flow', () => {
  test.describe('single radio button question', () => {
    const programName = 'Test program for single radio button'

    test.beforeEach(async ({page, adminPrograms, seeding}) => {
      await setUpForSingleQuestion(programName, page, seeding, adminPrograms)
    })

    test('validate screenshot', async ({page, applicantQuestions}) => {
      await applicantQuestions.applyProgram(programName)

      await test.step('Screenshot without errors', async () => {
        await validateScreenshot(
          page.getByTestId('questionRoot'),
          'radio-button',
          {fullPage: false},
        )
      })

      await test.step('Screenshot with errors', async () => {
        await applicantQuestions.clickContinue()
        await validateScreenshot(
          page.getByTestId('questionRoot'),
          'radio-button-errors',
          {fullPage: false},
        )
      })
    })

    test('has no accessiblity violations', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await validateAccessibility(page)
    })

    test('renders correctly right to left', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await selectApplicantLanguage(page, 'ar')
      await validateScreenshot(
        page.getByTestId('questionRoot'),
        'radio-options-right-to-left',
        {fullPage: false, mobileScreenshot: true},
      )
    })

    test('Updates options in preview', async ({page, adminQuestions}) => {
      await loginAsAdmin(page)

      await adminQuestions.createRadioButtonQuestion(
        {
          questionName: 'not-used-in-test',
          questionText: 'Sample question text',
          helpText: 'Sample question help text',
          options: [
            {adminName: 'red_admin', text: 'red'},
            {adminName: 'green_admin', text: 'green'},
            {adminName: 'orange_admin', text: 'orange'},
            {adminName: 'blue_admin', text: 'blue'},
          ],
        },
        /* clickSubmit= */ false,
      )

      // Verify question preview has the default values.
      await adminQuestions.expectCommonPreviewValues({
        questionText: 'Sample question text',
        questionHelpText: 'Sample question help text',
      })
      await adminQuestions.expectPreviewOptions([
        'red',
        'green',
        'orange',
        'blue',
      ])

      // Click the green option label and confirm that radio is selected.
      const previewRadios = page.locator('#sample-question input[type="radio"]')
      await page
        .locator('#sample-question .cf-multi-option-question-option')
        .nth(1)
        .locator('label')
        .click()
      await expect(previewRadios.nth(1)).toBeChecked()
      await expect(previewRadios.nth(0)).not.toBeChecked()

      // Empty options renders default text.
      await adminQuestions.createRadioButtonQuestion(
        {
          questionName: '',
          questionText: 'Sample question text',
          helpText: 'Sample question help text',
          options: [],
        },
        /* clickSubmit= */ false,
      )
      await adminQuestions.expectPreviewOptions(['Sample question option'])
    })

    test('with selection submits successfully', async ({
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerRadioButtonQuestion('Summer')
      await applicantQuestions.clickContinue()

      await applicantQuestions.expectReviewPage()
    })

    test('with empty selection does not submit', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      // Click next without inputting anything
      await applicantQuestions.clickContinue()

      const radioButtonId = '.cf-question-radio'
      expect(await page.innerText(radioButtonId)).toContain(
        'This question is required.',
      )
      expect(await page.innerHTML(radioButtonId)).toContain('autofocus')
    })

    test('markdown applied to options shows in preview', async ({
      page,
      adminQuestions,
    }) => {
      await loginAsAdmin(page)
      await adminQuestions.createRadioButtonQuestion(
        {
          questionName: 'markdown-options-test',
          questionText: 'Sample question text',
          helpText: 'Sample question help text',
          options: [
            {adminName: 'red_markdown_admin', text: '_red_'},
            {adminName: 'green_markdown_admin', text: '__green__'},
            {
              adminName: 'orange_markdown_admin',
              text: '[orange](https://www.orange.com)',
            },
            {adminName: 'blue_markdown_admin', text: 'https://www.blue.com'},
          ],
        },
        /* clickSubmit= */ false,
      )

      await adminQuestions.expectPreviewOptionsWithMarkdown([
        '<p><em>red</em></p>\n',
        '<p><strong>green</strong></p>\n',
        '<p><a class="text-blue-600 hover:text-blue-500 underline" target="_blank" href="https://www.orange.com">orange</a></p>\n',
        '<p><a class="text-blue-600 hover:text-blue-500 underline" target="_blank" href="https://www.blue.com">https://www.blue.com</a></p>\n',
      ])
      await validateScreenshot(
        page.getByTestId('questionRoot'),
        'radio-button-options-with-markdown',
        {fullPage: false},
      )
    })

    test('options with long text render correctly', async ({
      page,
      adminQuestions,
      adminPrograms,
      applicantQuestions,
    }) => {
      const longTextProgramName = 'Long text program name'
      await loginAsAdmin(page)
      await adminQuestions.createRadioButtonQuestion(
        {
          questionName: 'long-option-test',
          questionText: 'Sample question text',
          helpText: 'Sample question help text',
          options: [
            {adminName: 'short_text', text: 'short'},
            {
              adminName: 'long_text',
              text: 'Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla pariatur. Excepteur sint occaecat cupidatat non proident, sunt in culpa qui officia deserunt mollit anim id est laborum.',
            },
          ],
        },
        /* clickSubmit= */ false,
      )
      await validateScreenshot(
        page.getByTestId('questionRoot'),
        'radio-options-long-text-preview',
        {fullPage: false},
      )
      await adminQuestions.clickSubmitButtonAndNavigate('Create')
      await adminPrograms.addAndPublishProgramWithQuestions(
        ['long-option-test'],
        longTextProgramName,
      )
      await logout(page)

      await applicantQuestions.applyProgram(longTextProgramName)
      await validateScreenshot(
        page.getByTestId('questionRoot'),
        'radio-options-long-text-applicant',
        {fullPage: false},
      )
    })
  })

  test.describe('multiple radio button questions', () => {
    const programName = 'Test program for multiple radio button qs'

    test.beforeEach(async ({page, adminQuestions, adminPrograms, seeding}) => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      await adminQuestions.addRadioButtonQuestion({
        questionName: 'fave-vacation-q',
        options: [
          {adminName: 'beach_admin', text: 'beach'},
          {adminName: 'mountains_admin', text: 'mountains'},
          {adminName: 'city_admin', text: 'city'},
          {adminName: 'cruise_admin', text: 'cruise'},
        ],
      })

      await adminPrograms.addProgram(programName)
      await adminPrograms.editProgramBlockWithOptional(
        programName,
        'Optional question block',
        [SAMPLE_QUESTIONS.radioButton],
        'fave-vacation-q', // optional
      )
      await adminPrograms.publishAllDrafts()

      await logout(page)
    })

    test('with both selections submits successfully', async ({
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerRadioButtonQuestion('Summer')
      await applicantQuestions.answerRadioButtonQuestion('mountains')
      await applicantQuestions.clickContinue()

      await applicantQuestions.expectReviewPage()
    })

    test('with unanswered optional question submits successfully', async ({
      applicantQuestions,
    }) => {
      // Only answer second question. First is optional.
      await applicantQuestions.applyProgram(programName)
      await applicantQuestions.answerRadioButtonQuestion('Summer')
      await applicantQuestions.clickContinue()

      await applicantQuestions.expectReviewPage()
    })

    test('has no accessiblity violations', async ({
      page,
      applicantQuestions,
    }) => {
      await applicantQuestions.applyProgram(programName)

      await validateAccessibility(page)
    })
  })

  test('formats markdown option answers on the review page', async ({
    page,
    adminQuestions,
    adminPrograms,
    applicantQuestions,
  }) => {
    const programName = 'Radio markdown review program'
    const radioQuestionText = 'Radio markdown review question'
    const textQuestionText = 'Plain text review question'
    const plainTextAnswer = 'see <em>raw</em> and *stars*'

    await loginAsAdmin(page)
    await adminQuestions.createRadioButtonQuestion({
      questionName: 'radio-markdown-review-q',
      questionText: radioQuestionText,
      options: [
        {adminName: 'red_markdown_admin', text: '_red_'},
        {adminName: 'green_markdown_admin', text: '__green__'},
        {
          adminName: 'orange_markdown_admin',
          text: '[orange](https://www.orange.com)',
        },
      ],
    })
    await adminQuestions.addTextQuestion({
      questionName: 'radio-markdown-review-text-q',
      questionText: textQuestionText,
    })
    await adminPrograms.addAndPublishProgramWithQuestions(
      ['radio-markdown-review-q', 'radio-markdown-review-text-q'],
      programName,
    )
    await logout(page)

    await applicantQuestions.applyProgram(programName)
    await page
      .locator('.cf-question-radio .cf-multi-option-question-option', {
        has: page.getByRole('link', {name: /orange/}),
      })
      .locator('label')
      .click({position: {x: 8, y: 8}})
    await applicantQuestions.answerTextQuestion(plainTextAnswer)
    await applicantQuestions.clickContinue()
    await applicantQuestions.expectReviewPage()

    const radioAnswer = page.locator('.cf-applicant-summary-row', {
      has: page.getByText(radioQuestionText),
    })
    const radioHtml = await radioAnswer.locator('.summary-answer').innerHTML()
    expect(radioHtml).toContain('href="https://www.orange.com"')
    expect(radioHtml).toContain('>orange</a>')
    expect(radioHtml).not.toContain('[orange](https://www.orange.com)')
    expect(radioHtml).not.toContain('_red_')

    const textAnswer = page.locator('.cf-applicant-summary-row', {
      has: page.getByText(textQuestionText),
    })
    await expect(textAnswer.locator('.summary-answer')).toHaveText(
      plainTextAnswer,
    )
    expect(await textAnswer.locator('.summary-answer').innerHTML()).toContain(
      '&lt;em&gt;raw&lt;/em&gt;',
    )
  })

  async function setUpForSingleQuestion(
    programName: string,
    page: Page,
    seeding: Seeding,
    adminPrograms: AdminPrograms,
  ) {
    // As admin, create program with radio button question.
    await seeding.seedQuestions()
    await loginAsAdmin(page)

    await adminPrograms.addAndPublishProgramWithQuestions(
      [SAMPLE_QUESTIONS.radioButton],
      programName,
    )

    await logout(page)
  }
})
