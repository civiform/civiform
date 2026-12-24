import {test} from '../support/civiform_fixtures'
import {enableFeatureFlag, loginAsAdmin, validateScreenshot} from '../support'

test.describe('view program references from question view', () => {
  test.beforeEach(async ({page}) => {
    await enableFeatureFlag(
      page,
      'ADMIN_UI_MIGRATION_J2HTML_TO_THYMELEAF_SC_ENABLED',
    )
  })

  test('shows no results for an unreferenced question', async ({
    page,
    adminQuestions,
  }) => {
    await loginAsAdmin(page)
    const questionName = 'unreferenced-q'
    await adminQuestions.addAddressQuestion({questionName})
    await adminQuestions.expectQuestionProgramReferencesText({
      questionName,
      expectedProgramReferencesText: 'Used in 0 programs',
    })
  })

  test('shows results for referencing programs', async ({
    page,
    adminQuestions,
    adminPrograms,
  }) => {
    const firstProgramName = 'First program'
    const secondProgramName = 'Second program'
    const questionName = 'question-references-q'

    await loginAsAdmin(page)
    await adminQuestions.addAddressQuestion({questionName})

    await test.step(`Create two programs and add ${questionName}`, async () => {
      // Add a reference to the question in the second block. We'll later assert
      // that the links in the modal takes us to the correct block.
      await adminPrograms.addProgram(firstProgramName)
      await adminPrograms.addProgramBlockUsingSpec(firstProgramName, {
        description: 'first block',
        questions: [],
      })
      await adminPrograms.addProgramBlockUsingSpec(firstProgramName, {
        description: 'second block',
        questions: [
          {
            name: questionName,
            isOptional: false,
          },
        ],
      })

      await adminPrograms.addProgram(secondProgramName)
      await adminPrograms.addProgramBlockUsingSpec(secondProgramName, {
        description: 'first block',
        questions: [
          {
            name: questionName,
            isOptional: false,
          },
        ],
      })
    })

    await test.step('Verify draft question and publish', async () => {
      await adminQuestions.gotoAdminQuestionsPage()
      await adminQuestions.expectQuestionProgramReferencesText({
        questionName,
        expectedProgramReferencesText: 'Added to 2 programs in use.',
      })

      await adminPrograms.publishAllDrafts()
    })

    await test.step('Add a reference from a new program in the draft version', async () => {
      const thirdProgramName = 'Third program'
      await adminPrograms.addProgram(thirdProgramName)
      await adminPrograms.addProgramBlockUsingSpec(thirdProgramName, {
        description: 'first block',
        questions: [
          {
            name: questionName,
            isOptional: false,
          },
        ],
      })
    })

    await test.step('Remove question from an existing published program', async () => {
      await adminPrograms.createNewVersion(secondProgramName)
      await adminPrograms.removeQuestionFromProgram(
        secondProgramName,
        'Screen 2',
        [questionName],
      )
    })

    await test.step('Verify question and program', async () => {
      await adminQuestions.gotoAdminQuestionsPage()
      await validateScreenshot(page, 'question-used-in-programs')

      await adminQuestions.expectQuestionProgramReferencesText({
        questionName,
        expectedProgramReferencesText:
          'Used in 1 program.\n\nAdded to 1 program in use.\n\nRemoved from 1 program.',
      })

      await adminQuestions.expectProgramReferencesModalContains({
        questionName,
        expectedUsedProgramReferences: ['First program'],
        expectedAddedProgramReferences: ['Third program'],
        expectedRemovedProgramReferences: ['Second program'],
      })

      await adminQuestions.clickOnProgramReferencesModal(questionName)
      await validateScreenshot(page, 'question-program-modal')
    })
  })

  test('shows results for referencing disabled programs listed separately from other programs', async ({
    page,
    adminQuestions,
    adminPrograms,
  }) => {
    const programName = 'Program name'
    const disabledProgramName = 'Disabled program name'
    const questionName = 'question-references-q'

    await loginAsAdmin(page)
    await adminQuestions.addAddressQuestion({questionName})

    await test.step(`Create two programs and add ${questionName}`, async () => {
      await adminPrograms.addProgram(programName)
      await adminPrograms.addProgramBlockUsingSpec(programName, {
        description: 'block',
        questions: [
          {
            name: questionName,
            isOptional: false,
          },
        ],
      })

      await adminPrograms.addDisabledProgram(disabledProgramName)
      await adminPrograms.addProgramBlockUsingSpec(
        disabledProgramName,
        {
          description: 'first block',
          questions: [
            {
              name: questionName,
              isOptional: false,
            },
          ],
        },
        /* isProgramDisabled = */ true,
      )
    })

    await test.step(`Verify question and program`, async () => {
      await adminQuestions.gotoAdminQuestionsPage()
      await validateScreenshot(page, 'question-used-in-disabled-programs')
      await adminQuestions.expectQuestionProgramReferencesText({
        questionName,
        expectedProgramReferencesText:
          'Added to 1 program in use.\n\nAdded to 1 disabled program.',
      })
    })

    await test.step('Publish both programs', async () => {
      await adminPrograms.publishAllDrafts()
    })

    await test.step('Verify the published disabled program is still listed separately', async () => {
      await adminQuestions.expectQuestionProgramReferencesText({
        questionName,
        expectedProgramReferencesText:
          'Used in 1 program.\n\nUsed in 1 disabled program.',
      })

      await adminQuestions.expectProgramReferencesModalContains({
        questionName,
        expectedUsedProgramReferences: [programName],
        expectedAddedProgramReferences: [],
        expectedRemovedProgramReferences: [],
        expectedDisabledProgramReferences: [disabledProgramName],
      })
    })
  })
})
