import {expect, test} from '../support/civiform_fixtures'
import {
  enableFeatureFlag,
  loginAsAdmin,
  validateAccessibility,
  validateScreenshot,
} from '../support'
import {ProgramLifecycle, ProgramVisibility} from '../support/admin_programs'
import {SAMPLE_QUESTIONS, SAMPLE_QUESTION_TEXT} from '../support/seeding'

test.describe('program migration', () => {
  // These values should be kept in sync with USWDS Alert style classes in views/style/BaseStyles.java.
  const ALERT_WARNING = 'usa-alert--warning'
  const ALERT_ERROR = 'usa-alert--error'
  const ALERT_SUCCESS = 'usa-alert--success'

  test.beforeEach(async ({page}) => {
    // The import page always renders with Thymeleaf; the export page is still behind this flag.
    await enableFeatureFlag(
      page,
      'ADMIN_UI_MIGRATION_J2HTML_TO_THYMELEAF_SC_ENABLED',
    )
  })

  test('export a program', async ({
    page,
    adminPrograms,
    adminProgramMigration,
    adminQuestions,
    seeding,
  }) => {
    const programName = 'Program 1'
    const dateQuestionText = SAMPLE_QUESTION_TEXT.date
    const emailQuestionText = SAMPLE_QUESTION_TEXT.email
    const phoneQuestionText = SAMPLE_QUESTION_TEXT.phone
    const idQuestionText = 'What is your id number?'
    // Each of these characters is 9 bytes when URL encoded. Together the two
    // descriptions make the download form larger than Play's 100KB default limit,
    // while each one still fits in its own form.
    const longText = '語'.repeat(9000)
    const block1Description = `Birthday block ${longText}`
    const block2Description = `Key information block ${longText}`

    await test.step('add draft program', async () => {
      await seeding.seedQuestions()
      await loginAsAdmin(page)

      await adminQuestions.addIdQuestion({
        questionName: 'id-q',
        questionText: idQuestionText,
        minNum: 1,
        maxNum: 5,
      })

      await adminPrograms.addProgram(programName)
      await adminPrograms.editProgramBlock(programName, block1Description, [
        SAMPLE_QUESTIONS.date,
        'id-q',
      ])
      await adminPrograms.addProgramBlockUsingSpec(programName, {
        description: block2Description,
        questions: [
          {name: SAMPLE_QUESTIONS.email, isOptional: false},
          {name: SAMPLE_QUESTIONS.phone, isOptional: true},
        ],
      })
    })

    await test.step('load export page', async () => {
      await adminPrograms.goToExportProgramPage(
        programName,
        ProgramLifecycle.DRAFT,
      )

      const jsonPreview = await adminProgramMigration.expectJsonPreview()
      expect(jsonPreview).toContain(programName)
      expect(jsonPreview).toContain(block1Description)
      expect(jsonPreview).toContain(block2Description)
      expect(jsonPreview).toContain(dateQuestionText)
      expect(jsonPreview).toContain(emailQuestionText)
      expect(jsonPreview).toContain(phoneQuestionText)
      expect(jsonPreview).toContain(idQuestionText)
      expect(jsonPreview).toContain('validationPredicates')
      expect(jsonPreview).toContain('"type" : "id"')
      expect(jsonPreview).toContain('"minLength" : 1')
      expect(jsonPreview).toContain('"maxLength" : 5')
    })

    await test.step('download json for program 2', async () => {
      const downloadedProgram = await adminProgramMigration.downloadJson()
      expect(encodeURIComponent(downloadedProgram).length).toBeGreaterThan(
        100 * 1024,
      )
      expect(downloadedProgram).toContain(programName)
      expect(downloadedProgram).toContain(block1Description)
      expect(downloadedProgram).toContain(block2Description)
      expect(downloadedProgram).toContain(dateQuestionText)
      expect(downloadedProgram).toContain(emailQuestionText)
      expect(downloadedProgram).toContain(phoneQuestionText)
      expect(downloadedProgram).toContain(idQuestionText)
      expect(downloadedProgram).toContain('validationPredicates')
      expect(downloadedProgram).toContain('"type" : "id"')
      expect(downloadedProgram).toContain('"minLength" : 1')
      expect(downloadedProgram).toContain('"maxLength" : 5')
    })

    await test.step('click back button to return to programs index page', async () => {
      await adminProgramMigration.clickBackButton()
      await adminPrograms.expectAdminProgramsPage()
    })

    // TODO(#7582): Add a test to test that clicking the "Copy JSON" button works
  })

  test('import errors', async ({
    page,
    adminPrograms,
    adminProgramMigration,
    adminTiGroups,
    seeding,
  }) => {
    test.slow()

    await test.step('load import page', async () => {
      await loginAsAdmin(page)
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
    })

    await test.step('malformed: missing "', async () => {
      await adminProgramMigration.submitProgramJson(
        '{"adminName: "mismatched-double-quote"}',
      )
      const alert = await adminProgramMigration.expectAlert(
        'Error processing JSON',
        ALERT_ERROR,
      )
      await expect(alert).toContainText('JSON is incorrectly formatted')
      await expect(page.getByRole('button', {name: 'Try again'})).toBeVisible()
    })

    await test.step('malformed: not matching {}', async () => {
      await adminProgramMigration.clickButton('Try again')
      await adminProgramMigration.submitProgramJson(
        '{"adminName": "mismatched-brackets"',
      )
      await adminProgramMigration.expectAlert(
        'Error processing JSON',
        ALERT_ERROR,
      )
    })

    await test.step('malformed: missing ,', async () => {
      await adminProgramMigration.clickButton('Try again')
      await adminProgramMigration.submitProgramJson(
        '{"adminName": "missing-comma" "adminDescription": "missing-comma-description"}',
      )
      await adminProgramMigration.expectAlert('Error processing JSON')
    })

    await test.step('malformed: missing program field', async () => {
      await adminProgramMigration.clickButton('Try again')
      // The JSON itself is correctly formatted but it should have a top-level "program" field
      await adminProgramMigration.submitProgramJson(
        '{"adminName": "missing-program-field", "adminDescription": "missing-field-description"}',
      )
      await adminProgramMigration.expectAlert(
        'Error processing JSON',
        ALERT_ERROR,
      )
    })

    await test.step('malformed: missing required program info', async () => {
      await adminProgramMigration.clickButton('Try again')
      // The JSON itself is correctly formatted but it doesn't have all the fields
      // that we need to build a ProgramDefinition
      await adminProgramMigration.submitProgramJson(
        '{"program": {"adminName": "missing-fields", "adminDescription": "missing-fields-description"}}',
      )
      const alert = await adminProgramMigration.expectAlert(
        'Error processing JSON',
        ALERT_ERROR,
      )
      await expect(alert).toContainText('JSON is incorrectly formatted')
      await expect(alert).toContainText('Missing required properties')
      await expect(page.getByRole('button', {name: 'Try again'})).toBeVisible()
    })

    await seeding.seedProgramsAndCategories()
    await page.goto('/')
    await adminPrograms.goToExportProgramPage(
      'Comprehensive Sample Program',
      ProgramLifecycle.DRAFT,
    )
    const downloadedComprehensiveProgram =
      await adminProgramMigration.downloadJson()

    await test.step('error: program already exists', async () => {
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
      await adminProgramMigration.submitProgramJson(
        downloadedComprehensiveProgram,
      )
      const alert = await adminProgramMigration.expectAlert(
        'This program already exists in our system.',
        ALERT_ERROR,
      )
      await expect(alert).toContainText(
        'Please check your file and and try again.',
      )
      await expect(page.getByRole('button', {name: 'Try again'})).toBeVisible()
    })

    await test.step('error: invalid program slug', async () => {
      // this tests that we will catch errors that bubble up from programService.validateProgramDataForCreate
      // there are other errors that might bubble up (such as a blank program name) but we don't need to test them all
      await adminProgramMigration.clickButton('Try again')
      // replace the program slug with an invalid slug to trigger an error
      const comprehensiveProgramBadName =
        downloadedComprehensiveProgram.replace(
          'comprehensive-sample-program',
          'comprehensive-sample-program ##4L!',
        )
      await adminProgramMigration.submitProgramJson(comprehensiveProgramBadName)
      await adminProgramMigration.expectAlert(
        'One or more program errors occured:',
        ALERT_ERROR,
      )
      await adminProgramMigration.expectAlert(
        'A program slug may only contain lowercase letters, numbers, and dashes.',
        ALERT_ERROR,
      )
    })

    await test.step('error: invalid question admin name', async () => {
      // this tests that we will catch errors that bubble up from the questionDefinition.validate
      // there are other errors that might bubble up (such as a blank question text) but we don't need to test them all
      await adminProgramMigration.clickButton('Try again')
      // set the program admin name back to a valid admin name
      const comprehensiveProgramBadQuestionName = downloadedComprehensiveProgram
        .replace(
          'comprehensive-sample-program',
          'comprehensive-sample-program-new',
        )
        // replace the question admin name with a blank string to trigger an error
        .replace('Sample Address Question', '')
        // replace one of the multi-option question admin names with an invalid admin name
        // we should not be validating multi-option question admin names as a part of program migration
        .replace('chocolate', 'Chocolate ice cream')

      await adminProgramMigration.submitProgramJson(
        comprehensiveProgramBadQuestionName,
      )
      const alert = await adminProgramMigration.expectAlert(
        'One or more question errors occured:',
        ALERT_ERROR,
      )
      await expect(alert).toContainText(
        'Administrative identifier cannot be blank.',
      )
      await expect(alert).not.toContainText(
        'Multi-option admin names can only contain lowercase letters, numbers, underscores, and dashes',
      )
    })

    await test.step('error: SELECT_TI visibility not allowed', async () => {
      await adminTiGroups.gotoAdminTIPage()
      await adminTiGroups.fillInGroupBasics('groupOne', 'groupOne description')
      await adminTiGroups.editGroup('groupOne')
      await adminTiGroups.addGroupMember('groupOne@bar.com')
      await adminPrograms.addProgram('New Program', {
        visibility: ProgramVisibility.SELECT_TI,
        selectedTI: 'groupOne',
      })
      await adminPrograms.gotoAdminProgramsPage()
      await adminPrograms.goToExportProgramPage('New Program', 'DRAFT')
      let downloadedProgram = await adminProgramMigration.downloadJson()
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
      // replace admin name to avoid collision
      downloadedProgram = downloadedProgram.replace(
        'new-program',
        'new-new-program',
      )
      await adminProgramMigration.submitProgramJson(downloadedProgram)
      await adminProgramMigration.expectAlert(
        "Display mode 'SELECT_TI' is not allowed.",
      )
    })

    await test.step('error: question in program not defined in questions', async () => {
      await adminProgramMigration.clickButton('Try again')
      // set the program admin name to a valid admin name
      const comprehensiveProgramQuestionNotDefined =
        downloadedComprehensiveProgram
          .replace(
            'comprehensive-sample-program',
            'comprehensive-sample-program-new',
          )
          // replace the first occurrence of a question ID with a different one, so it doesn't match the question definition's ID
          .replace(/"id" : [0-9]+,[\s]+"optional"/m, '"id" : 9999, "optional"')

      await adminProgramMigration.submitProgramJson(
        comprehensiveProgramQuestionNotDefined,
      )

      const alert = await adminProgramMigration.expectAlert(
        'One or more question errors occured:',
        ALERT_ERROR,
      )
      await expect(alert).toContainText('Question ID 9999 is not defined.')
      await expect(alert).not.toContainText(
        'Administrative identifier cannot be blank.',
      )
    })

    await test.step('error: overwriting question with existing drafts', async () => {
      await adminProgramMigration.clickButton('Try again')
      // set the program admin name to a valid admin name
      const comprehensiveProgramQuestionNotDefined =
        downloadedComprehensiveProgram.replace(
          'comprehensive-sample-program',
          'comprehensive-sample-program-new',
        )
      await adminProgramMigration.submitProgramJson(
        comprehensiveProgramQuestionNotDefined,
      )
      await adminProgramMigration.selectToplevelOverwriteExisting()

      await adminProgramMigration.clickButtonWithSpinner('Save')

      const alert = await adminProgramMigration.expectAlert(
        'Error saving program',
        ALERT_ERROR,
      )
      await expect(alert).toContainText(
        'Overwriting question definitions is only supported when there are no existing drafts. Please publish all drafts and try again.',
      )
    })
  })

  test('export then import', async ({
    page,
    adminPrograms,
    adminProgramMigration,
    seeding,
  }) => {
    await test.step('seed programs', async () => {
      await seeding.seedProgramsAndCategories()
      await page.goto('/')
      await loginAsAdmin(page)
    })

    let downloadedComprehensiveProgram: string

    await test.step('export comprehensive program', async () => {
      await adminPrograms.goToExportProgramPage(
        'Comprehensive Sample Program',
        ProgramLifecycle.DRAFT,
      )
      downloadedComprehensiveProgram =
        await adminProgramMigration.downloadJson()
      expect(downloadedComprehensiveProgram).toContain(
        'comprehensive-sample-program',
      )
    })

    await test.step('edit the comprehensive program JSON', () => {
      // Replace the admin name so you don't get an error
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'comprehensive-sample-program',
        'comprehensive-sample-program-new',
      )
      // Replace the program title so we can validate the new one shows up
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'Comprehensive Sample Program',
        'Comprehensive Sample Program New',
      )
      // Replace one admin name of a question so we can see the "New Question" badge
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'Sample Checkbox',
        'Sample Checkbox-new',
      )
      // Replace the question text of a question so we can overwrite its existing definition
      // or check that reusing the existing definition did not update its definition
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'How many pets do you have?',
        'How many LARGE pets do you have?',
      )
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'What is your favorite color?',
        'What is your LEAST favorite color?',
      )
    })

    await test.step('import comprehensive program', async () => {
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
      await adminProgramMigration.submitProgramJson(
        downloadedComprehensiveProgram,
      )
    })

    await test.step('check imported comprehensive program', async () => {
      // Assert the title and admin name are shown
      await expect(
        page.getByRole('heading', {
          name: 'Comprehensive Sample Program',
        }),
      ).toBeVisible()
      await expect(
        page.getByRole('heading', {
          name: 'Admin name: comprehensive-sample-program-new',
        }),
      ).toBeVisible()

      // Assert all the blocks are shown
      await expect(page.getByRole('heading', {name: 'Screen 1'})).toBeVisible()
      await expect(page.getByRole('heading', {name: 'Screen 2'})).toBeVisible()
      // 'exact: true' distinguishes this heading from the 'repeated screen for enumerator' heading
      await expect(
        page.getByRole('heading', {name: 'enumerator', exact: true}),
      ).toBeVisible()
      await expect(
        page.getByRole('heading', {name: 'repeated screen for enumerator'}),
      ).toBeVisible()
      // 'exact: true' distinguishes this heading from the 'repeated screen for list set' heading
      await expect(
        page.getByRole('heading', {name: 'list set', exact: true}),
      ).toBeVisible()
      await expect(
        page.getByRole('heading', {name: 'repeated screen for list set'}),
      ).toBeVisible()
      await expect(page.getByRole('heading', {name: 'Screen 3'})).toBeVisible()
      await expect(
        page.getByRole('heading', {name: 'Screen with Predicate'}),
      ).toBeVisible()
      await expect(
        page.getByRole('heading', {name: 'file upload'}),
      ).toBeVisible()

      // Assert the warning about duplicate question names is shown
      await adminProgramMigration.expectAlert(
        'This program will add 1 new question to the question bank and contains 19 duplicate questions that must be resolved.',
        ALERT_WARNING,
      )

      // Assert all the questions are shown
      const allQuestions = page.getByTestId('question-div')
      await expect(allQuestions).toHaveCount(20)
      // Check that all the expected fields are shown (on at least one question)
      const addressQuestion = page.getByTestId(
        'question-admin-name-Sample Address Question',
      )
      // Duplicate badge
      await expect(addressQuestion).toContainText('Duplicate Question')
      // Question text & help text
      await expect(addressQuestion).toContainText('What is your address?')
      await expect(addressQuestion).toContainText('help text')
      // admin name (should be the same as the imported admin name)
      await expect(addressQuestion).toContainText(
        'Admin ID: Sample Address Question',
      )

      // Check another question for multi-select and "New Question" badge
      const checkboxQuestion = page.getByTestId(
        'question-admin-name-Sample Checkbox-new Question',
      )
      // Question options (for multi-select question)
      await expect(checkboxQuestion).toContainText('Toaster')
      await expect(checkboxQuestion).toContainText('Pepper Grinder')
      await expect(checkboxQuestion).toContainText('Garlic Press')
      // Badges
      await expect(checkboxQuestion).toContainText('New Question')

      // Check that the universal badge is shown (on at least one question)
      await adminPrograms.expectQuestionCardUniversalBadgeState(
        'Sample Date Question',
        true,
      )
      // The default option is "reuse", but we test the top-level selector changes all questions to "overwrite"
      await adminProgramMigration.selectToplevelOverwriteExisting()
      await adminProgramMigration.expectAllQuestionsHaveDuplicateHandlingOption(
        adminProgramMigration.OVERWRITE_EXISTING,
      )
      // Select "reuse" and "duplicate" on a few questions to validate the UI, also resetting the top-level selector
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          ['Sample Address Question', adminProgramMigration.USE_EXISTING],
          ['Sample Number Question', adminProgramMigration.USE_EXISTING],
          ['Sample Currency Question', adminProgramMigration.CREATE_DUPLICATE],
          ['Sample Email Question', adminProgramMigration.CREATE_DUPLICATE],
        ]),
      )
      await adminProgramMigration.expectOptionSelected(
        page.getByTestId('toplevel-duplicate-handling'),
        'Decide for each duplicate question individually',
      )

      // Check that the UI looks the same
      await validateScreenshot(page.locator('main'), 'import-page-with-data')
    })

    await test.step('delete the program and start over without saving', async () => {
      await adminProgramMigration.clickButton('Delete and start over')
      await adminProgramMigration.expectImportPage()
      await expect(page.getByRole('textbox')).toHaveValue('')
    })

    await test.step('submit the comprehensive sample program JSON', async () => {
      // Publish all drafts so we can overwrite questions without an error
      await adminPrograms.publishAllDrafts()
      await adminProgramMigration.goToImportPage()
      await adminProgramMigration.submitProgramJson(
        downloadedComprehensiveProgram,
      )
      await adminProgramMigration.expectAlert(
        'This program will add 1 new question to the question bank and contains 19 duplicate questions that must be resolved.',
        ALERT_WARNING,
      )
    })

    await test.step('save the comprehensive sample program', async () => {
      // Select "overwrite" and "duplicate" on a few questions to validate the backend behavior
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          // Has the same definition - basically just won't create a duplicate
          ['Sample Address Question', adminProgramMigration.OVERWRITE_EXISTING],
          // Changes the question text
          ['Sample Number Question', adminProgramMigration.OVERWRITE_EXISTING],
          ['Sample Currency Question', adminProgramMigration.CREATE_DUPLICATE],
          ['Sample Email Question', adminProgramMigration.CREATE_DUPLICATE],
        ]),
      )
      await adminProgramMigration.clickButtonWithSpinner('Save')
      const alert = await adminProgramMigration.expectAlert(
        'Your program has been successfully imported',
        ALERT_SUCCESS,
      )
      await expect(alert).toContainText(
        'comprehensive-sample-program-new and its questions have been imported to your program dashboard.',
      )
      await expect(
        page.getByRole('button', {name: 'View program'}),
      ).toBeVisible()
      await expect(
        page.getByRole('button', {name: 'Import another program'}),
      ).toBeVisible()
    })

    await test.step('confirm info on program edit page', async () => {
      await adminProgramMigration.clickButton('View program')
      await expect(page.locator('#program-title')).toContainText(
        'Comprehensive Sample Program New',
      )
      await expect(page.locator('#header_edit_button')).toBeVisible()
      await page.getByText('Screen 1').click()
      // We overwrote this definition, so we shouldn't see a duplicate name
      await expect(
        page.getByTestId('question-admin-name-Sample Address Question'),
      ).toContainText('Sample Address Question')
      await expect(
        page.getByTestId('question-admin-name-Sample Address Question'),
      ).not.toContainText('Sample Address Question - copy')
      // We created duplicates, so we should see the de-duped/suffixed name
      await expect(
        page.getByTestId('question-admin-name-Sample Currency Question - copy'),
      ).toContainText('Sample Currency Question - copy')
      await page.getByText('Screen 2').click()
      await expect(
        page.getByTestId('question-admin-name-Sample Email Question - copy'),
      ).toContainText('Sample Email Question - copy')
      // We overwrote this definition, so we should see the updated question text
      await expect(
        page.getByTestId('question-admin-name-Sample Number Question'),
      ).toContainText('How many LARGE pets do you have?')
      // We reused the existing definition, so we shouldn't see this text update
      await expect(
        page.getByTestId('question-admin-name-Sample Text Question'),
      ).toContainText('What is your favorite color?')
      await expect(
        page.getByTestId('question-admin-name-Sample Text Question'),
      ).not.toContainText('What is your LEAST favorite color?')
    })

    await test.step('publish all programs', async () => {
      // Check that other program is in DRAFT
      await adminPrograms.gotoAdminProgramsPage()
      await adminPrograms.expectDraftProgram('Comprehensive Sample Program')

      // Confirm that we are able to publish all drafts
      await adminPrograms.publishAllDrafts()
      await adminPrograms.expectAdminProgramsPage()
      await adminPrograms.expectDoesNotHaveDraftProgram(
        'Comprehensive Sample Program',
      )
      await adminPrograms.expectActiveProgram('Comprehensive Sample Program')
      await adminPrograms.expectDoesNotHaveDraftProgram(
        'Comprehensive Sample Program New',
      )
      await adminPrograms.expectActiveProgram(
        'Comprehensive Sample Program New',
      )
    })
  })

  test('Importing with duplicate enumerators and repeated questions', async ({
    page,
    adminPrograms,
    adminProgramMigration,
    seeding,
  }) => {
    await test.step('seed programs', async () => {
      await seeding.seedProgramsAndCategories()
      await page.goto('/')
      await loginAsAdmin(page)
    })

    let downloadedComprehensiveProgram: string

    await test.step('export comprehensive program', async () => {
      await adminPrograms.goToExportProgramPage(
        'Comprehensive Sample Program',
        ProgramLifecycle.DRAFT,
      )
      downloadedComprehensiveProgram =
        await adminProgramMigration.downloadJson()
      expect(downloadedComprehensiveProgram).toContain(
        'comprehensive-sample-program',
      )
    })

    await test.step('edit the comprehensive program JSON', () => {
      // Replace the admin name so you don't get an error
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'comprehensive-sample-program',
        'comprehensive-sample-program-new',
      )
      // Replace the program title so we can validate the new one shows up
      downloadedComprehensiveProgram = downloadedComprehensiveProgram.replace(
        'Comprehensive Sample Program',
        'Comprehensive Sample Program New',
      )
    })

    await test.step('import comprehensive program', async () => {
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
      await adminProgramMigration.submitProgramJson(
        downloadedComprehensiveProgram,
      )
    })

    await test.step('check imported comprehensive program', async () => {
      // Assert the title and admin name are shown
      await expect(
        page.getByRole('heading', {
          name: 'Comprehensive Sample Program New',
        }),
      ).toBeVisible()
      await expect(
        page.getByRole('heading', {
          name: 'Admin name: comprehensive-sample-program-new',
        }),
      ).toBeVisible()

      // Assert the warning about duplicate question names is shown
      await adminProgramMigration.expectAlert(
        'This program contains 20 duplicate questions that must be resolved.',
        ALERT_WARNING,
      )

      const enumAlert = page.getByRole('alert').filter({
        hasText:
          "Duplicate repeated questions of this enumerator will also be set to 'Create a new duplicate question.'",
      })
      const repeatedAlert = page.getByRole('alert').filter({
        hasText:
          "Some options are disabled because the associated enumerator is set to 'Create a new duplicate question.'",
      })
      // When all questions are on the default "use existing" option, we can still select any option for repeated questions
      await expect(enumAlert).toBeHidden()
      await expect(repeatedAlert).toBeHidden()
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          // Just confirm that we are able to click this option
          [
            'Sample Enumerated Date Question',
            adminProgramMigration.OVERWRITE_EXISTING,
          ],
        ]),
      )
      // Set the enumerator to "Create a new duplicate" to see how it affects its repeated question(s)
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          [
            'Sample Enumerator Question',
            adminProgramMigration.CREATE_DUPLICATE,
          ],
        ]),
      )
      // Now we see some alerts and cannot adjust the repeated question handling
      await expect(enumAlert).toBeVisible()
      await expect(repeatedAlert).toBeVisible()
      await adminProgramMigration.expectOptionSelected(
        page.getByTestId('question-admin-name-Sample Enumerated Date Question'),
        'Create a new duplicate question',
      )
      await adminProgramMigration.expectOptionsDisabledForQuestion(
        new Map([
          // We should no longer be able to select this
          [
            'Sample Enumerated Date Question',
            adminProgramMigration.OVERWRITE_EXISTING,
          ],
          [
            'Sample Enumerated Date Question',
            adminProgramMigration.USE_EXISTING,
          ],
        ]),
      )
      // The alerts should be rendered within their respective question cards
      await expect(
        page
          .getByTestId('question-admin-name-Sample Enumerator Question')
          .getByRole('alert')
          .filter({hasText: 'Duplicate repeated questions of this enumerator'}),
      ).toBeVisible()
      await expect(
        page
          .getByTestId('question-admin-name-Sample Enumerated Date Question')
          .getByRole('alert')
          .filter({hasText: 'Some options are disabled'}),
      ).toBeVisible()
      await adminProgramMigration.expectOptionSelected(
        page.getByTestId('question-admin-name-Sample Enumerator Question'),
        'Create a new duplicate question',
      )
      // Set the enumerator to something else to "unlock" the repeated Qs
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          ['Sample Enumerator Question', adminProgramMigration.USE_EXISTING],
        ]),
      )
      await expect(enumAlert).toBeHidden()
      await expect(repeatedAlert).toBeHidden()
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([
          // Just confirm that we are able to click this option
          [
            'Sample Enumerated Date Question',
            adminProgramMigration.OVERWRITE_EXISTING,
          ],
        ]),
      )
    })
  })

  test('importing a program with a question image warns in preview and preserves image on overwrite', async ({
    page,
    adminPrograms,
    adminProgramMigration,
    adminQuestions,
    adminQuestionImage,
  }) => {
    const programName = 'Image Source Program'
    const questionName = 'static-image-q'
    const altText = 'Sample diagram alt text'
    let importedProgramJson: string

    await test.step('create and publish a program with a question image', async () => {
      await loginAsAdmin(page)
      await enableFeatureFlag(page, 'IMAGES_IN_QUESTION_FEATURE_ENABLED')

      await adminQuestions.addStaticQuestion({
        questionName,
        questionText: 'Original static text',
      })
      await adminQuestions.gotoQuestionEditPage(questionName)
      await adminQuestionImage.setImageDescription(altText)
      await adminQuestionImage.uploadImageFile(
        'src/assets/program-summary-image-wide.png',
      )
      await adminQuestionImage.submitUpdate()
      await adminQuestions.expectAdminQuestionsPageWithUpdateSuccessToast()

      await adminPrograms.addProgram(programName)
      await adminPrograms.editProgramBlock(programName, 'Image block', [
        questionName,
      ])
      await adminPrograms.publishAllDrafts()
    })

    await test.step('export program and edit JSON for import', async () => {
      await adminPrograms.goToExportProgramPage(
        programName,
        ProgramLifecycle.ACTIVE,
      )
      const exportedJson = await adminProgramMigration.downloadJson()
      importedProgramJson = exportedJson
        .replace('image-source-program', 'image-imported-program')
        .replace(programName, 'Image Imported Program')
        .replace('Original static text', 'Updated static text')
    })

    await test.step('preview imported program and verify image warnings', async () => {
      await adminPrograms.gotoAdminProgramsPage()
      await adminProgramMigration.goToImportPage()
      await adminProgramMigration.submitProgramJson(importedProgramJson)

      await adminProgramMigration.expectAlert(
        'Question images are not included in program exports. Overwriting an existing question keeps its current image; new or duplicated questions keep their image alt text and will need their images uploaded manually.',
        ALERT_WARNING,
      )

      const questionCard = page.getByTestId(
        `question-admin-name-${questionName}`,
      )
      await expect(questionCard).toContainText(
        'Question images are not included in program exports. Overwriting this question will keep its existing image; creating a new duplicate will not include the image.',
      )
      await expect(questionCard.getByRole('alert')).toHaveCount(0)

      // Scope accessibility checks to the preview alerts and question card to avoid
      // pre-existing heading-order violations on /admin/import (h2 -> h4).
      await validateAccessibility(page, '#program-data > .usa-alert')
      await validateAccessibility(
        page,
        `[data-testid="question-admin-name-${questionName}"]`,
      )
    })

    await test.step('overwrite existing image question and save', async () => {
      await adminProgramMigration.selectDuplicateHandlingForQuestions(
        new Map([[questionName, adminProgramMigration.OVERWRITE_EXISTING]]),
      )
      await adminProgramMigration.clickButtonWithSpinner('Save')
      await adminProgramMigration.expectAlert(
        'Your program has been successfully imported',
        ALERT_SUCCESS,
      )
    })

    await test.step('verify overwritten draft question keeps its image and alt text', async () => {
      await adminQuestions.gotoQuestionEditPage(questionName)
      await expect(
        page.getByRole('textbox', {
          name: 'Question text displayed to the applicant',
        }),
      ).toHaveValue(/Updated static text/)
      await adminQuestionImage.expectHasExistingImageAlert()
      await adminQuestionImage.expectExistingImageFileName(
        'program-summary-image-wide.png',
      )
      await adminQuestionImage.expectDescription(altText)
      await adminQuestionImage.expectPreviewImageWithAltText(altText)
    })
  })
})
