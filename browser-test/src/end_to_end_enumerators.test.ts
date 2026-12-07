import {test, expect} from './support/civiform_fixtures'
import {
  ApplicantQuestions,
  disableFeatureFlag,
  enableFeatureFlag,
  loginAsAdmin,
  logout,
  validateAccessibility,
  validateScreenshot,
  validateToastMessage,
  waitForPageJsLoad,
} from './support'
import {Locator, Page} from '@playwright/test'
import {waitForHtmxReady} from './support/wait'
import {SAMPLE_QUESTIONS} from './support/seeding'

test.describe('End to end enumerator test with enumerators feature flag on', () => {
  test.beforeEach(async ({page, seeding}) => {
    await enableFeatureFlag(page, 'enumerator_improvements_enabled')
    await seeding.seedQuestions()
  })

  test.describe('Admin', () => {
    test.beforeEach(async ({page, adminPrograms, adminQuestions}) => {
      await loginAsAdmin(page)

      await test.step('Create enumerator question', async () => {
        // Pre-create an enumerator in a program we won't use.
        await adminPrograms.addProgram('Enumerator seeding program')
        await adminPrograms.gotoEditDraftProgramPage(
          'Enumerator seeding program',
        )
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'household member',
          questionText: 'Household members',
          adminId: 'enumerator-ete-householdmembers',
          maxEntities: 4,
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
      })

      await test.step('Create questions', async () => {
        await adminQuestions.addNameQuestion({
          questionName: 'enumerator-ete-repeated-name',
          description: 'desc',
          questionText: 'Name for $this',
          helpText: 'full name for $this',
          enumeratorName: 'enumerator-ete-householdmembers',
        })
        await adminQuestions.addNumberQuestion({
          questionName: 'income-non-repeated-question',
          description: 'desc',
          questionText: 'Your monthly income',
          helpText: 'Monthly income',
        })
      })

      await adminPrograms.addProgram('Enumerator test program')

      await test.step('Go to the program block edit page', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
      })
    })

    test('the question edit page preview shows the initial question and adds a row', async ({
      page,
      adminQuestions,
    }) => {
      await adminQuestions.gotoAdminQuestionsPage()
      await adminQuestions.gotoQuestionEditPage(
        'enumerator-ete-householdmembers',
      )
      const preview = page.locator('#sample-question')
      // The initial question in this test is a number question.
      const initialQuestionInputs = preview.getByRole('spinbutton')

      const addButton = preview.getByRole('button', {
        name: 'Add household member',
      })

      await test.step('The preview starts with no rows, like a new application', async () => {
        await expect(initialQuestionInputs).toHaveCount(0)
      })

      await test.step('Clicking Add adds the first row', async () => {
        await addButton.click()
        await expect(initialQuestionInputs).toHaveCount(1)
        await expect(
          preview.getByText('household member name #1'),
        ).toBeVisible()
      })

      await test.step('Clicking Add again adds another row', async () => {
        await initialQuestionInputs.first().fill('3')
        await addButton.click()
        await expect(initialQuestionInputs).toHaveCount(2)
        await expect(
          preview.getByText('household member name #2'),
        ).toBeVisible()
        await validateAccessibility(page, '#sample-question')
      })
    })

    test('the question edit page preview keeps the legacy input when the feature flag is off', async ({
      page,
      adminQuestions,
    }) => {
      await disableFeatureFlag(page, 'enumerator_improvements_enabled')
      await adminQuestions.gotoAdminQuestionsPage()
      await adminQuestions.gotoQuestionEditPage(
        'enumerator-ete-householdmembers',
      )
      const preview = page.locator('#sample-question')
      await expect(preview).toBeVisible()

      // The initial question's input isn't shown, and Add is the legacy script button, not an
      // HTMX request to the server.
      await expect(preview.getByRole('spinbutton')).toHaveCount(0)
      await expect(
        preview.getByRole('button', {name: 'Add household member'}),
      ).not.toHaveAttribute('hx-post', /.*/)
    })

    test('can add an enumerator block and a repeated block to a program at once from the program block edit page', async ({
      page,
      adminPrograms,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      let initialBlockCount: number
      const screenLinks = page.getByRole('link', {name: /Screen /})

      await test.step('Record how many blocks are present in the block order panel', async () => {
        initialBlockCount = await screenLinks.count()
      })

      await test.step('Click "Add list set screen" button', async () => {
        await page.getByRole('button', {name: 'Add list set screen'}).click()
      })

      await test.step('Validate that two new blocks appear in the block order panel', async () => {
        await expect(screenLinks).toHaveCount(initialBlockCount + 2)
      })

      await test.step('Validate that the current block is the newly-created enumerator block', async () => {
        await expectCurrentBlockTitle(
          /* isRepeatedBlock= */ false,
          blockPanel,
          /* expectedScreenNumber= */ 2,
        )
      })

      await test.step('Validate that the enumerator block says repeated set', async () => {
        const enumeratorBlockLink = page
          .getByRole('link', {name: /Screen /})
          .nth(initialBlockCount) // zero-indexed

        await expect(enumeratorBlockLink.getByText('List set')).toBeVisible()
      })

      await test.step('Validate that "Repeated set creation method" radio buttons are visible', async () => {
        await expect(
          blockPanel.getByRole('group', {name: 'List set creation method'}),
        ).toBeVisible()
        await expect(
          blockPanel.getByRole('radio', {name: 'Create new'}),
        ).toBeVisible()
        await expect(
          blockPanel.getByRole('radio', {name: 'Choose existing'}),
        ).toBeVisible()
      })

      await test.step('Validate the "Create new repeated set" text is visible', async () => {
        await expect(blockPanel.getByText('Create new list set')).toBeVisible()
      })

      await test.step('Validate that "Create repeated set" button is visible', async () => {
        await expect(
          blockPanel.getByRole('button', {name: 'Create list set'}),
        ).toBeVisible()
      })

      await test.step('Validate that questions section is not visible', async () => {
        await expect(blockPanel.locator('#questions-section')).toBeHidden()
      })

      await test.step('Take a screenshot of the block panel', async () => {
        const fullBlockPanel = page.getByTestId('block-panel')
        await validateScreenshot(fullBlockPanel, 'enumerator-block-panel', {
          fullPage: false,
        })
      })

      await test.step('Validate that leaving and returning to the program edit page lands on the enumerator screen', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
        await expectCurrentBlockTitle(
          /* isRepeatedBlock= */ false,
          blockPanel,
          /* expectedScreenNumber= */ 2,
        )
      })
    })

    test('can add an existing enumerator question without an initial question to an enumerator block and backfill its initial question', async ({
      page,
      adminQuestions,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const questionBankSidebar = page.getByRole('form', {
        name: 'Add a question',
      })
      const listSetBankSidebar = page.getByRole('form', {
        name: 'Add a list set',
      })

      const backfillCard = blockPanel.locator('#backfill-initial-question-card')
      const addInitialQuestionButton = backfillCard.getByRole('button', {
        name: 'Add initial question',
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Click the "Choose existing" radio button', async () => {
        // Unfortunately, we have to click the label to select the radio button, because
        // USWDS places the radio button itself outside the viewport.
        await blockPanel.getByTestId('choose-existing-radio-label').click()
      })

      await test.step('Click the "Add list set" button', async () => {
        await blockPanel
          .getByRole('button', {name: 'Add list set', exact: true})
          .click()
      })

      await test.step('Validate that the question bank sidebar only shows enumerator questions', async () => {
        await expect(
          listSetBankSidebar.getByText('enumerator-ete-householdmembers'),
        ).toBeVisible()
        await expect(
          listSetBankSidebar.getByText('Sample Enumerator Question'),
        ).toBeVisible()
        await expect(
          listSetBankSidebar.getByText('enumerator-ete-repeated-name'),
        ).toBeHidden()
      })

      await test.step('Validate that the question bank sidebar does not show the "Create new question" button', async () => {
        await expect(
          listSetBankSidebar.getByText(
            "Not finding a question you're looking for in this list?",
          ),
        ).toBeHidden()
        await expect(
          listSetBankSidebar.getByRole('button', {
            name: 'Create new question',
          }),
        ).toBeHidden()
      })

      await test.step('Add a question to the block and validate question card is visible', async () => {
        await pickQuestionFromBank(page, 'Sample Enumerator Question')

        const enumeratorQuestionCard = blockPanel.getByTestId(
          'question-admin-name-Sample Enumerator Question',
        )

        await expect(enumeratorQuestionCard).toBeVisible()

        await expect(listSetBankSidebar).toBeHidden()
      })

      await test.step('Validate that focus is sent to the repeated set question section heading', async () => {
        await expect(
          blockPanel.getByRole('heading', {name: 'List set', exact: true}),
        ).toBeFocused()
      })

      await test.step('Validate that the card offering to add an initial question is shown', async () => {
        await expect(backfillCard).toBeVisible()
        await expect(
          backfillCard.locator('#backfill-initial-question-label'),
        ).toContainText('Initial question')
        await expect(addInitialQuestionButton).toBeVisible()
      })

      await test.step('Validate accessibility of the card', async () => {
        // Scoped to the card: the rest of this page has existing violations.
        await validateAccessibility(page, '#backfill-initial-question-card')
      })

      await test.step('Open the question bank from the card and see only valid initial question types', async () => {
        await addInitialQuestionButton.click()
        await expect(questionBankSidebar).toBeVisible()
        await expect(
          questionBankSidebar
            .locator('.cf-question-bank-element')
            .filter({hasText: 'income-non-repeated-question'}),
        ).toBeVisible()
        await expect(
          questionBankSidebar
            .locator('.cf-question-bank-element')
            .filter({hasText: SAMPLE_QUESTIONS.checkbox}),
        ).toBeHidden()
      })

      await test.step('Pick a question and see it staged on the card', async () => {
        await pickQuestionFromBank(page, 'income-non-repeated-question')
        await expect(questionBankSidebar).toBeHidden()
        await expect(
          backfillCard.getByTestId(
            'question-admin-name-income-non-repeated-question',
          ),
        ).toBeVisible()
      })

      await test.step('Remove the staged question and see the empty card again', async () => {
        await removeInitialQuestion(page, 'income-non-repeated-question')
        await expectAddQuestionButton(page, 'income-non-repeated-question')
      })

      await test.step('Pick again and reload to confirm nothing was saved', async () => {
        await addInitialQuestionButton.click()
        await pickQuestionFromBank(page, 'income-non-repeated-question')
        await page.reload()
        await waitForPageJsLoad(page)
        await expect(addInitialQuestionButton).toBeVisible()
      })

      await test.step('Create a new question from the bank and see it staged on the card', async () => {
        await addInitialQuestionButton.click()
        await expect(questionBankSidebar).toBeVisible()
        await questionBankSidebar
          .getByRole('button', {name: 'Create new question'})
          .click()
        await page.getByRole('link', {name: 'Name', exact: true}).click()
        await adminQuestions.fillInQuestionBasics({
          questionName: 'backfill-new-initial-name',
          description: 'description',
          questionText: 'What is the household member name?',
          helpText: '',
        })
        await adminQuestions.clickSubmitButtonAndNavigate('Create')
        await waitForPageJsLoad(page)

        await expect(
          backfillCard.getByTestId(
            'question-admin-name-backfill-new-initial-name',
          ),
        ).toBeVisible()
        await expect(questionBankSidebar).toBeHidden()
      })

      await test.step('Leave the screen and come back, and see that the staged question was not attached', async () => {
        // The staged question is carried in the URL, so going to another screen drops it.
        await page.getByRole('link', {name: 'Screen 3'}).click()
        await waitForPageJsLoad(page)
        await page.getByRole('link', {name: 'Screen 2'}).click()
        await waitForPageJsLoad(page)
        await expect(addInitialQuestionButton).toBeVisible()
      })

      await test.step('Turn the feature flag off and validate that the card is hidden', async () => {
        await disableFeatureFlag(page, 'enumerator_improvements_enabled')
        await page.reload()
        await waitForPageJsLoad(page)

        await expect(
          blockPanel.getByTestId(
            'question-admin-name-Sample Enumerator Question',
          ),
        ).toBeVisible()
        await expect(backfillCard).toBeHidden()
      })
    })

    test('can save an initial question picked for an existing enumerator question and warns how many other programs also get it', async ({
      page,
      adminPrograms,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const backfillCard = blockPanel.locator('#backfill-initial-question-card')

      await test.step('Add an existing enumerator question that has no initial question', async () => {
        await addRepeatedSetBlocks(page)
        await blockPanel.getByTestId('choose-existing-radio-label').click()
        await blockPanel
          .getByRole('button', {name: 'Add list set', exact: true})
          .click()
        await pickQuestionFromBank(page, 'Sample Enumerator Question')
        await expect(
          blockPanel.getByTestId(
            'question-admin-name-Sample Enumerator Question',
          ),
        ).toBeVisible()
      })

      await test.step('Pick an initial question and see the warning and the Save button', async () => {
        await backfillCard
          .getByRole('button', {name: 'Add initial question'})
          .click()
        await pickQuestionFromBank(page, 'income-non-repeated-question')
        await expect(
          backfillCard.getByText(
            'You will not be able to remove the initial question after you save it.',
          ),
        ).toBeVisible()
        await expect(
          backfillCard.getByText('This will also update'),
        ).toBeHidden()
        await expect(
          backfillCard.getByRole('button', {name: 'Save initial question'}),
        ).toBeVisible()
      })

      await test.step('Use the same enumerator question in a second program', async () => {
        await adminPrograms.addProgram('Other enumerator program')
        await adminPrograms.gotoEditDraftProgramPage('Other enumerator program')
        await addRepeatedSetBlocks(page)
        await blockPanel.getByTestId('choose-existing-radio-label').click()
        await blockPanel
          .getByRole('button', {name: 'Add list set', exact: true})
          .click()
        await pickQuestionFromBank(page, 'Sample Enumerator Question')
        await expect(
          blockPanel.getByTestId(
            'question-admin-name-Sample Enumerator Question',
          ),
        ).toBeVisible()
      })

      await test.step('Back in the first program, pick an initial question again and see how many other programs it reaches', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
        await page.getByRole('link', {name: 'Screen 2'}).click()
        await waitForPageJsLoad(page)
        await backfillCard
          .getByRole('button', {name: 'Add initial question'})
          .click()
        await pickQuestionFromBank(page, 'income-non-repeated-question')
        await expect(
          backfillCard.getByText(
            'This will also update 1 program that uses this list set.',
          ),
        ).toBeVisible()
      })

      await test.step('Save and see the initial question attached to the screen', async () => {
        await backfillCard
          .getByRole('button', {name: 'Save initial question'})
          .click()
        await waitForPageJsLoad(page)
        await expect(backfillCard).toBeHidden()
      })

      // The initial question is the copy of the question that was picked.
      await expectInitialQuestionInEditForm(
        page,
        'Sample Enumerator Question',
        'income-non-repeated-question (Sample Enumerator Question)',
      )
    })

    test.describe('Initial question', () => {
      test('can select an existing question as the initial question on a new enumerator and then remove it', async ({
        page,
        adminPrograms,
        adminQuestions,
      }) => {
        const blockPanel = page.getByTestId('block-panel-edit')
        const questionBankSidebar = page.getByRole('form', {
          name: 'Add a question',
        })
        const initialQuestionSlot = blockPanel.locator('#initial-question-slot')

        await test.step('Seed a checkbox question to verify it is filtered out of the bank', async () => {
          await adminQuestions.addCheckboxQuestion({
            questionName: 'checkbox-invalid-question',
            options: [
              {adminName: 'op1_admin', text: 'op1'},
              {adminName: 'op2_admin', text: 'op2'},
            ],
          })
          await adminPrograms.gotoEditDraftProgramPage(
            'Enumerator test program',
          )
        })

        await test.step('Add a new repeated set', async () => {
          await addRepeatedSetBlocks(page)
        })

        await test.step('Open the question bank by clicking the "Add initial question" button', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
          await expect(questionBankSidebar).toBeVisible()
        })

        await test.step('Close the question bank with the X button', async () => {
          await adminPrograms.closeQuestionBank()
          await expect(questionBankSidebar).toBeHidden()
        })

        await test.step('Re-open the question bank to continue', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
          await expect(questionBankSidebar).toBeVisible()
        })

        await test.step('Close the question bank by clicking the glasspane', async () => {
          // The question bank panel occupies the right half, so click the left edge to land on the glasspane
          // rather than the panel.
          await page
            .locator('.cf-question-bank-glasspane')
            .click({position: {x: 10, y: 10}})
          await expect(questionBankSidebar).toBeHidden()
        })

        await test.step('Re-open the question bank again to continue', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
          await expect(questionBankSidebar).toBeVisible()
        })

        await test.step('Validate the bank shows valid types and hides invalid ones', async () => {
          await expect(
            questionBankSidebar.getByText('income-non-repeated-question'),
          ).toBeVisible()
          await expect(
            questionBankSidebar.getByText('enumerator-ete-householdmembers'),
          ).toBeHidden()
          await expect(
            questionBankSidebar.getByText('checkbox-invalid-question'),
          ).toBeHidden()
        })

        await pickQuestionFromBank(page, 'income-non-repeated-question')

        await test.step('Validate the bank closes and the slot shows the card with the selected question', async () => {
          await expect(questionBankSidebar).toBeHidden()

          const initialQuestionCard = initialQuestionSlot.getByTestId(
            'question-admin-name-income-non-repeated-question',
          )

          await expect(initialQuestionCard).toBeVisible()
          await expect(
            initialQuestionCard
              .getByTestId('question-div')
              .getByText('Your monthly income'),
          ).toBeVisible()
          await expect(
            initialQuestionCard.getByText(
              'Admin ID: income-non-repeated-question',
            ),
          ).toBeVisible()
        })

        await test.step('Validate focus moves to the "Remove" button on the initial question card', async () => {
          await expect(
            initialQuestionSlot.getByRole('button', {
              name: 'Remove the income-non-repeated-question initial question',
            }),
          ).toBeFocused()
        })

        await removeInitialQuestion(page, 'income-non-repeated-question')
        await expectAddQuestionButton(page, 'income-non-repeated-question')

        await test.step('Validate focus moves to the "Add initial question" button', async () => {
          await expect(
            initialQuestionSlot.getByRole('button', {
              name: 'Add initial question',
            }),
          ).toBeFocused()
        })
      })

      test('shows only valid question types in the "Create new question" dropdown for an initial question', async ({
        page,
      }) => {
        const blockPanel = page.getByTestId('block-panel-edit')
        const questionBankSidebar = page.getByRole('form', {
          name: 'Add a question',
        })
        const initialQuestionSlot = blockPanel.locator('#initial-question-slot')

        await test.step('Add a new repeated set', async () => {
          await addRepeatedSetBlocks(page)
        })

        await test.step('Open the question bank', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
        })

        await test.step('Open the "Create new question" dropdown', async () => {
          await questionBankSidebar
            .getByRole('button', {name: 'Create new question'})
            .click()
        })

        const dropdownLocator = page.getByTestId(
          'create-question-button-dropdown',
        )

        await test.step('Validate only valid types appear', async () => {
          const validInitialQuestionTypes = [
            'Address',
            'Currency',
            'Date',
            'Dropdown',
            'Email',
            'ID',
            'Name',
            'Number',
            'Phone Number',
            'Radio Button',
            'Text',
          ]
          for (const questionType of validInitialQuestionTypes) {
            await expect(
              dropdownLocator.getByText(questionType, {exact: true}),
            ).toBeVisible()
          }

          const invalidInitialQuestionTypes = [
            'Checkbox',
            'Enumerator',
            'File Upload',
            'Static Text',
            'Yes/No',
          ]
          for (const questionType of invalidInitialQuestionTypes) {
            await expect(
              dropdownLocator.getByText(questionType, {exact: true}),
            ).not.toBeAttached()
          }
        })
      })

      test('creates the enumerator and attaches a copy of the selected initial question when the form is submitted', async ({
        page,
        adminQuestions,
      }) => {
        const blockPanel = page.getByTestId('block-panel-edit')
        const initialQuestionSlot = blockPanel.locator('#initial-question-slot')

        await addRepeatedSetBlocks(page)

        await test.step('Open the question bank via the initial-question slot', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
        })

        await pickQuestionFromBank(page, 'income-non-repeated-question')

        await fillAndSubmitEnumeratorQuestionForm(page)

        const enumeratorQuestionCard = blockPanel
          .getByTestId('question-div')
          .getByText('List the names of your pets.')

        await test.step('Validate that focus is sent to the repeated set question section heading', async () => {
          await expect(
            blockPanel.getByRole('heading', {name: 'List set', exact: true}),
          ).toBeFocused()
        })

        await test.step('Verify the enumerator question card is shown', async () => {
          await expect(enumeratorQuestionCard).toBeVisible()
        })

        await expectRepeatedSetReorderButtonsHidden(page)

        await test.step('Take a screenshot of the list set section', async () => {
          // Clear the heading's focus outline so this matches the general screenshot.
          await blockPanel
            .getByRole('heading', {name: 'List set', exact: true})
            .blur()
          await validateScreenshot(
            page.locator('#repeated-set-question-section'),
            'enumerator-list-set-section',
            {fullPage: false},
          )
        })

        // The initial question is the newly-created copy (list set name suffix).
        await expectInitialQuestionInEditForm(
          page,
          'pet enumerator',
          'income-non-repeated-question (pet enumerator)',
        )

        await test.step('Click "Continue to child screen" and verify we landed on the child screen', async () => {
          await blockPanel
            .getByRole('link', {name: 'Continue to child screen'})
            .click()
          await expectCurrentBlockTitle(
            /* isRepeatedBlock= */ true,
            blockPanel,
            /* expectedScreenNumber= */ 3,
          )
        })

        await test.step('Return to the enumerator screen and make sure the enumerator question is still visible', async () => {
          await page.getByRole('link', {name: 'Screen 2'}).click()
          await expectCurrentBlockTitle(
            /* isRepeatedBlock= */ false,
            blockPanel,
            /* expectedScreenNumber= */ 2,
          )
          await expect(enumeratorQuestionCard).toBeVisible()
        })

        await expectRepeatedSetReorderButtonsHidden(page)

        await test.step('Take a screenshot of the list set section after a full page load', async () => {
          await validateScreenshot(
            page.locator('#repeated-set-question-section'),
            'enumerator-list-set-section',
            {fullPage: false},
          )
        })

        await test.step('Verify both the enumerator and the copied initial question appear on the Questions list page', async () => {
          await page.getByRole('link', {name: 'Questions'}).click()
          await expect(
            page.getByRole('heading', {name: 'All questions'}),
          ).toBeVisible()
          await expect(page.getByText('Admin ID: pet enumerator')).toBeVisible()
          await expect(
            page.getByText(
              'Admin ID: income-non-repeated-question (pet enumerator)',
            ),
          ).toBeVisible()
        })

        await test.step('Click Edit on the copied initial question and verify its associated list set is set to the new enumerator', async () => {
          await adminQuestions.gotoQuestionEditPage(
            'income-non-repeated-question (pet enumerator)',
          )
          await expect(
            page.getByLabel('Associated list set').locator('option[selected]'),
          ).toHaveText('pet enumerator')
        })
      })

      test('creates the enumerator and links the newly-created initial question in place when the form is submitted', async ({
        page,
        adminQuestions,
      }) => {
        const blockPanel = page.getByTestId('block-panel-edit')
        const questionBankSidebar = page.getByRole('form', {
          name: 'Add a question',
        })
        const initialQuestionSlot = blockPanel.locator('#initial-question-slot')
        const newQuestionAdminId = 'household-member-name'
        const newQuestionText = 'What is the household member name?'

        // Run the question-creation form on the Thymeleaf-migrated path so this covers the disabled
        // enumerator select plus its hidden-field value submission in QuestionFormPage.html.
        await enableFeatureFlag(
          page,
          'ADMIN_UI_MIGRATION_J2HTML_TO_THYMELEAF_SC_ENABLED',
        )

        await addRepeatedSetBlocks(page)

        await test.step('Fill out the enumerator form fields before leaving to create the initial question', async () => {
          await fillEnumeratorQuestionForm(page)
        })

        await test.step('Open the question bank by clicking the "Add initial question" button', async () => {
          await initialQuestionSlot
            .getByRole('button', {name: 'Add initial question'})
            .click()
          await expect(questionBankSidebar).toBeVisible()
        })

        await test.step('Click "Create new question" and pick the Name question type', async () => {
          await questionBankSidebar
            .getByRole('button', {name: 'Create new question'})
            .click()
          await page.getByRole('link', {name: 'Name', exact: true}).click()
        })

        await test.step('Verify the "Associated list set" dropdown is disabled', async () => {
          await expect(page.getByLabel('Associated list set')).toBeDisabled()
        })

        await test.step('Fill out the new question form and submit it', async () => {
          await adminQuestions.fillInQuestionBasics({
            questionName: newQuestionAdminId,
            description: 'description',
            questionText: newQuestionText,
            helpText: '',
          })
          await adminQuestions.clickSubmitButtonAndNavigate('Create')
        })

        await test.step('Verify the enumerator form fields are restored from session storage on return', async () => {
          await expect(
            blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
          ).toHaveValue('Pets')
          await expect(
            blockPanel.getByRole('textbox', {name: 'Prompt text'}),
          ).toHaveValue('List the names of your pets.')
          await expect(
            blockPanel.getByRole('textbox', {name: 'List set admin ID'}),
          ).toHaveValue('pet enumerator')
          await expect(
            blockPanel.getByRole('textbox', {name: 'Hint text'}),
          ).toHaveValue('Hint')
        })

        await test.step('Validate the bank is closed and the slot shows the card with the new question', async () => {
          await expect(questionBankSidebar).toBeHidden()

          const initialQuestionCard = initialQuestionSlot.getByTestId(
            `question-admin-name-${newQuestionAdminId}`,
          )

          await expect(initialQuestionCard).toBeVisible()
          await expect(
            initialQuestionCard
              .getByTestId('question-div')
              .getByText(newQuestionText),
          ).toBeVisible()
          await expect(
            initialQuestionCard.getByText(`Admin ID: ${newQuestionAdminId}`),
          ).toBeVisible()
        })

        await test.step('Validate focus is on the "Remove" button on the new initial question card', async () => {
          await expect(
            initialQuestionSlot.getByRole('button', {
              name: `Remove the ${newQuestionAdminId} initial question`,
            }),
          ).toBeFocused()
        })

        await fillAndSubmitEnumeratorQuestionForm(page)

        await test.step('Verify the enumerator question card is shown', async () => {
          await expect(
            blockPanel
              .getByTestId('question-div')
              .getByText('List the names of your pets.'),
          ).toBeVisible()
        })

        // The initial question is the newly-created question with no copy suffix.
        await expectInitialQuestionInEditForm(
          page,
          'pet enumerator',
          newQuestionAdminId,
        )

        await test.step('Verify the newly-created initial question appears on the Questions List page (updated in place, no copy)', async () => {
          await page.getByRole('link', {name: 'Questions'}).click()
          await expect(
            page.getByRole('heading', {name: 'All questions'}),
          ).toBeVisible()
          await expect(
            page.getByText(`Admin ID: ${newQuestionAdminId}`),
          ).toBeVisible()
          await expect(
            page.getByText(`Admin ID: ${newQuestionAdminId} (pet enumerator)`),
          ).toBeHidden()
        })

        await test.step('Click Edit on the newly-created initial question and verify its associated list set is set to the new enumerator', async () => {
          await adminQuestions.gotoQuestionEditPage(newQuestionAdminId)
          await expect(
            page.getByLabel('Associated list set').locator('option[selected]'),
          ).toHaveText('pet enumerator')
        })
      })
    })

    test('reuses an enumerator with initial question and attaches the initial question', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const initialQuestionSlot = blockPanel.locator('#initial-question-slot')
      const listSetBankSidebar = page.getByRole('form', {
        name: 'Add a list set',
      })

      await addRepeatedSetBlocks(page)

      await test.step('create an enumerator with initial question', async () => {
        await initialQuestionSlot
          .getByRole('button', {name: 'Add initial question'})
          .click()

        await pickQuestionFromBank(page, 'income-non-repeated-question')

        await fillAndSubmitEnumeratorQuestionForm(page)
      })

      await test.step('Remove the enumerator question', async () => {
        await blockPanel
          .getByTestId('question-admin-name-pet enumerator')
          .getByRole('button', {name: 'Remove'})
          .click()

        // Deleting the enumerator also removes its paired initial question,
        // leaving the block empty.
        await expect(
          blockPanel.getByTestId('question-admin-name-pet enumerator'),
        ).toBeHidden()
        await expect(
          blockPanel.getByTestId('repeated-set-initial-question'),
        ).toBeHidden()
      })

      await test.step('Open the question bank via the "Choose existing" flow', async () => {
        // Unfortunately, we have to click the label to select the radio button, because
        // USWDS places the radio button itself outside the viewport.
        await blockPanel.getByTestId('choose-existing-radio-label').click()
      })

      await test.step('Click the "Add list set" button', async () => {
        await blockPanel
          .getByRole('button', {name: 'Add list set', exact: true})
          .click()
        await expect(listSetBankSidebar).toBeVisible()
      })

      await test.step('Add the existing enumerator question back to the block', async () => {
        await pickQuestionFromBank(page, 'pet enumerator')
        await expect(
          blockPanel.getByTestId('question-admin-name-pet enumerator'),
        ).toBeVisible()
      })

      // The initial question is added back along with the enumerator.
      await expectInitialQuestionInEditForm(
        page,
        'pet enumerator',
        'income-non-repeated-question (pet enumerator)',
      )

      await test.step('Verify the card offering to add an initial question is not shown', async () => {
        await expect(
          blockPanel.locator('#backfill-initial-question-card'),
        ).toBeHidden()
      })
    })

    test('hides the initial question when the feature flag is turned off and can still apply', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const initialQuestionSlot = blockPanel.locator('#initial-question-slot')
      const enumeratorQuestionCard = blockPanel.getByTestId(
        'question-admin-name-pet enumerator',
      )
      // A name question reports a required error for any blank value, unlike a number question, so
      // the legacy entity added below only gets through if the initial question is ignored.
      const initialQuestionAdminId = `${SAMPLE_QUESTIONS.name} (pet enumerator)`

      await addRepeatedSetBlocks(page)

      await test.step('Create an enumerator with an initial question', async () => {
        await initialQuestionSlot
          .getByRole('button', {name: 'Add initial question'})
          .click()
        await pickQuestionFromBank(page, SAMPLE_QUESTIONS.name)
        await fillAndSubmitEnumeratorQuestionForm(page)
      })

      await expectInitialQuestionInEditForm(
        page,
        'pet enumerator',
        initialQuestionAdminId,
      )

      await test.step('Turn the feature flag off and verify only the enumerator card is shown', async () => {
        await disableFeatureFlag(page, 'enumerator_improvements_enabled')
        await page.reload()
        await waitForPageJsLoad(page)

        await expect(enumeratorQuestionCard).toBeVisible()
        await expect(
          blockPanel.getByTestId(
            `question-admin-name-${initialQuestionAdminId}`,
          ),
        ).toBeHidden()
      })

      await test.step('Turn the feature flag back on and verify the initial question is preserved', async () => {
        await enableFeatureFlag(page, 'enumerator_improvements_enabled')
        await page.reload()
        await waitForPageJsLoad(page)

        await expect(enumeratorQuestionCard).toBeVisible()
        await expectInitialQuestionInEditForm(
          page,
          'pet enumerator',
          initialQuestionAdminId,
        )
      })

      await test.step('Turn the feature flag off again and publish the program', async () => {
        await disableFeatureFlag(page, 'enumerator_improvements_enabled')
        await adminPrograms.publishProgram('Enumerator test program')
        await logout(page)
      })

      await test.step('Apply to the program as an applicant and submit', async () => {
        await applicantQuestions.applyProgram('Enumerator test program')
        await addRepeatedEntity(page, 'Pets', 'Bugs')
        await applicantQuestions.clickContinue()
        await applicantQuestions.submitFromReviewPage()
        await applicantQuestions.expectConfirmationPage()
      })
    })

    test('auto-fills and preserves editable repeated set suggestions', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const listedEntityInput = blockPanel.getByRole('textbox', {
        name: 'What is being listed?',
      })
      const adminIdInput = blockPanel.getByRole('textbox', {
        name: 'List set admin ID',
      })
      const questionTextInput = blockPanel.getByRole('textbox', {
        name: 'Prompt text',
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Auto-fill admin id and question text from listed entity', async () => {
        // Adding extra spaces to test normalization of the listed entity input.
        await listedEntityInput.fill('household     member')

        await expect(adminIdInput).toHaveValue('household member list set')
        await expect(questionTextInput).toHaveValue(
          'Please add each household member.',
        )
      })

      await test.step('Preserve manual edits for suggested fields', async () => {
        await adminIdInput.fill('custom list set id')

        await questionTextInput.fill('Custom list set prompt')

        await listedEntityInput.fill('income source')

        await expect(adminIdInput).toHaveValue('custom list set id')
        await expect(questionTextInput).toHaveValue('Custom list set prompt')
      })

      await test.step('Resume auto-fill after clearing manual field', async () => {
        await questionTextInput.fill('')

        await listedEntityInput.fill('household item')

        await expect(questionTextInput).toHaveValue(
          'Please add each household item.',
        )
      })
    })

    test('error validation prevents user from submitting an invalid enumerator question form', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const questionBankSidebar = page.getByRole('form', {
        name: 'Add a question',
      })
      const initialQuestionSlot = blockPanel.locator('#initial-question-slot')

      await addRepeatedSetBlocks(page)

      await test.step('Submit the new enumerator question form without filling out all the required fields or selecting an initial question', async () => {
        await blockPanel
          .getByRole('textbox', {name: 'What is being listed?'})
          .fill('Pets')
        await blockPanel.getByRole('textbox', {name: 'Prompt text'}).fill('')
        await blockPanel
          .getByRole('textbox', {name: 'List set admin ID'})
          .fill('')

        await blockPanel.getByRole('button', {name: 'Create list set'}).click()
        await waitForHtmxReady(page)
      })

      await test.step('Validate the error alert lists all missing fields', async () => {
        const errorAlert = blockPanel.getByRole('alert').filter({
          hasText:
            'Error: Enter prompt text. Enter list set admin ID. Please add an initial question.',
        })
        await expect(errorAlert).toBeVisible()
      })

      await test.step('Validate that the form is still visible and "What is being listed?" is retained', async () => {
        await expect(
          blockPanel.locator('#new-enumerator-question-form'),
        ).toBeVisible()
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toHaveValue('Pets')
      })

      await test.step('Select an initial question so we can verify it survives the next error re-render', async () => {
        await initialQuestionSlot
          .getByRole('button', {name: 'Add initial question'})
          .click()
        await expect(questionBankSidebar).toBeVisible()
        await pickQuestionFromBank(page, 'income-non-repeated-question')
        await expect(
          initialQuestionSlot.getByTestId(
            'question-admin-name-income-non-repeated-question',
          ),
        ).toBeVisible()
      })

      await test.step('Re-submit without filling in the missing required fields', async () => {
        await blockPanel.getByRole('button', {name: 'Create list set'}).click()
        await waitForHtmxReady(page)
      })

      await test.step('Validate previous input is retained on the second error re-render', async () => {
        await expect(
          blockPanel.locator('#new-enumerator-question-form'),
        ).toBeVisible()
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toHaveValue('Pets')
        await expect(
          initialQuestionSlot.getByTestId(
            'question-admin-name-income-non-repeated-question',
          ),
        ).toBeVisible()
      })

      await fillAndSubmitEnumeratorQuestionForm(page)

      await test.step('Validate that the new question card is now visible on the enumerator block', async () => {
        const enumeratorQuestionCard = blockPanel
          .getByTestId('question-div')
          .getByText('List the names of your pets.')
        await expect(enumeratorQuestionCard).toBeVisible()
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Submit the new enumerator question form with a duplicate admin ID', async () => {
        await fillAndSubmitEnumeratorQuestionForm(page, {
          adminId: 'pet enumerator',
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
      })

      await test.step('Verify that an error alert is shown with the duplicate admin ID message', async () => {
        const errorAlert = blockPanel.getByRole('alert').filter({
          hasText:
            "Administrative identifier 'pet enumerator' generates " +
            "JSON path 'pet_enumerator' which would conflict with " +
            "the existing question with admin ID 'pet enumerator'.",
        })
        await expect(errorAlert).toBeVisible()
      })

      await test.step('Verify that focus is on the first input field of the enumerator form', async () => {
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toBeFocused()
      })
    })

    test('can use the "Add child screen" button to add repeated screens', async ({
      page,
      adminPrograms,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const addChildScreenButton = blockPanel.getByRole('button', {
        name: 'Add child screen',
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await navigateToRepeatedScreen(page, /* screenNumber= */ 3)

      await test.step('Verify that the "Add child screen" button is not present on the repeated screen', async () => {
        await expect(addChildScreenButton).toBeHidden()
      })

      await test.step('Select the repeated set block from the block order panel', async () => {
        await page.getByRole('link', {name: 'Screen 2'}).click()
      })

      await test.step('Verify that the "Add child screen" button is not present on the enumerator screen', async () => {
        await expect(addChildScreenButton).toBeHidden()
      })

      await fillAndSubmitEnumeratorQuestionForm(page, {
        initialQuestion: SAMPLE_QUESTIONS.number,
      })

      await test.step('Verify that the "Add child screen" button is now present and click the button', async () => {
        await addChildScreenButton.click()
      })

      await test.step('Go to the program block edit page', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
      })

      await test.step('Verify that we can add a repeated screen from another repeated screen', async () => {
        await navigateToRepeatedScreen(page, /* screenNumber= */ 4)
        await addChildScreenButton.click()
        await expectCurrentBlockTitle(
          /* isRepeatedBlock= */ true,
          blockPanel,
          /* expectedScreenNumber= */ 5,
        )
      })
    })

    test('initial question is not available for eligibility conditions but is for visibility conditions', async ({
      page,
      adminPrograms,
      adminPredicates,
    }) => {
      await test.step('Add a list set with a number initial question', async () => {
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
      })

      await test.step('The list set screen has no questions for an eligibility condition', async () => {
        await adminPrograms.goToEditBlockEligibilityPredicatePage(
          'Enumerator test program',
          'Screen 2',
        )
        await expect(
          page.getByText(
            'There are no available questions on this screen with which to set an eligibility condition.',
          ),
        ).toBeVisible()
        await adminPredicates.expectNoAddConditionButton()
        await expect(page.locator('#submit-predicate')).toBeDisabled()
      })

      await test.step('The repeated screen can use the initial question for a visibility condition', async () => {
        await adminPrograms.goToEditBlockVisibilityPredicatePage(
          'Enumerator test program',
          'Screen 3',
        )
        await expect(
          page.getByText(
            'There are no available questions on preceding screens with which to set a visibility condition for this screen.',
          ),
        ).toBeHidden()
        await adminPredicates.expectAddConditionButton()
      })
    })

    test('"Add nested list set" button appears only on parent enumerator and direct repeated screens', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const addNestedRepeatedSetButton = blockPanel.getByRole('button', {
        name: 'Add nested list set',
      })

      await test.step('Add a new repeated set and verify nested button is hidden before parent enumerator question is saved', async () => {
        await addRepeatedSetBlocks(page)
        await expect(addNestedRepeatedSetButton).toBeHidden()
      })

      await test.step('Save parent enumerator question and verify nested button appears on parent enumerator', async () => {
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
        await expect(addNestedRepeatedSetButton).toBeVisible()
      })

      await test.step('Add a repeated screen and verify nested button appears on direct repeated screen', async () => {
        await blockPanel.getByRole('button', {name: 'Add child screen'}).click()
        await navigateToRepeatedScreen(page, /* screenNumber= */ 4)
        await expect(addNestedRepeatedSetButton).toBeVisible()
      })

      await test.step('Create nested repeated set and verify nested button is hidden on nested blocks', async () => {
        await addNestedRepeatedSetButton.click()

        await navigateToRepeatedScreen(page, /* screenNumber= */ 5)
        await expect(addNestedRepeatedSetButton).toBeHidden()

        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Jobs',
          questionText: 'List jobs for $this',
          adminId: 'jobs enumerator',
          initialQuestion: SAMPLE_QUESTIONS.number,
        })

        await navigateToRepeatedScreen(page, /* screenNumber= */ 6)
        await expect(addNestedRepeatedSetButton).toBeHidden()
      })

      await test.step('Verify the alignment of the arrow icons in the block order panel', async () => {
        await validateScreenshot(
          page.getByTestId('block-panel'),
          'block-order-panel-with-child-enumerator',
          {
            fullPage: false,
          },
        )
      })
    })

    test('enumerator question and enumerator block cannot be deleted once the child repeated screen has a question', async ({
      page,
      adminQuestions,
      adminPrograms,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const deleteScreenButton = blockPanel.getByRole('button', {
        name: 'Delete screen',
      })
      const enumeratorQuestionCard = blockPanel.getByTestId(
        'question-admin-name-pet enumerator',
      )
      const removeQuestionButton = enumeratorQuestionCard.getByRole('button', {
        name: 'Remove',
      })

      await test.step('Add a new repeated set and save the enumerator question on the parent block', async () => {
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
      })

      await test.step('Before the repeated screen has a question: delete-screen and remove-question are enabled', async () => {
        await expect(deleteScreenButton).toBeEnabled()
        await expect(removeQuestionButton).toBeEnabled()
      })

      await test.step('Create a repeated text question for the pet enumerator and add it to the repeated screen', async () => {
        await adminQuestions.addTextQuestion({
          questionName: 'pets-repeated-name',
          questionText: 'Name for $this',
          enumeratorName: 'pet enumerator',
        })
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await adminPrograms.addQuestionFromQuestionBank('pets-repeated-name')
      })

      await test.step('Navigate back to the parent enumerator screen', async () => {
        await page.getByRole('link', {name: 'Screen 2'}).click()
      })

      await test.step('After the repeated screen has a question: both delete-screen and remove-question are disabled', async () => {
        await expect(deleteScreenButton).toBeDisabled()
        await expect(removeQuestionButton).toBeDisabled()
      })
    })

    test('deleting the enumerator block clears its auto-saved form input', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Fill out the enumerator form (auto-save captures the values)', async () => {
        await fillEnumeratorQuestionForm(page)
      })

      await test.step('Ensure form input is auto-saved by switching blocks and returning', async () => {
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        // Return to enumerator screen
        await page.getByRole('link', {name: 'Screen 2'}).click()
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toHaveValue('Pets')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Prompt text'}),
        ).toHaveValue('List the names of your pets.')
        await expect(
          blockPanel.getByRole('textbox', {name: 'List set admin ID'}),
        ).toHaveValue('pet enumerator')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Hint text'}),
        ).toHaveValue('Hint')
      })

      await test.step('Delete the block', async () => {
        await page.getByRole('button', {name: 'Delete screen'}).click()
        await page.locator('#delete-block-button').click()
      })

      await test.step('Add another repeated set (block id is reused)', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Verify the enumerator form fields are empty — storage was cleared on delete', async () => {
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Prompt text'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'List set admin ID'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Hint text'}),
        ).toHaveValue('')
      })
    })

    test('successful "Create list set" submit clears the auto-saved enumerator form input', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')

      await addRepeatedSetBlocks(page)

      await fillAndSubmitEnumeratorQuestionForm(page, {
        initialQuestion: SAMPLE_QUESTIONS.number,
      })

      await test.step('Remove the enumerator question so the setup form re-appears', async () => {
        await blockPanel
          .getByTestId('question-admin-name-pet enumerator')
          .getByRole('button', {name: 'Remove'})
          .click()
      })

      await test.step('Verify the enumerator form fields are empty — storage was cleared on submit', async () => {
        await expect(
          blockPanel.getByRole('textbox', {name: 'What is being listed?'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Prompt text'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'List set admin ID'}),
        ).toHaveValue('')
        await expect(
          blockPanel.getByRole('textbox', {name: 'Hint text'}),
        ).toHaveValue('')
      })
    })

    test('repeated screen add-question button is disabled until enumerator question is saved', async ({
      page,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const questionsSection = blockPanel.locator('#questions-section')
      const addQuestionButton = blockPanel.getByRole('button', {
        name: 'Add question',
      })
      const repeatedSetAlert = blockPanel.getByText(
        'Add a list set before you add repeated questions. Go to the previous screen to add one.',
      )

      await test.step('Add a new repeated set and go to the repeated screen', async () => {
        await addRepeatedSetBlocks(page)
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await expectCurrentBlockTitle(
          /* isRepeatedBlock= */ true,
          blockPanel,
          /* expectedScreenNumber= */ 3,
        )
      })

      await test.step('Verify repeated questions section content before enumerator question is saved', async () => {
        await expect(
          questionsSection.getByText('Repeated questions', {exact: true}),
        ).toBeVisible()
        await expect(
          questionsSection.getByText(
            'Add questions you want applicants to answer about each item or person they list.',
          ),
        ).toBeVisible()
        await expect(
          questionsSection.getByText(
            'If you choose an existing question from the question bank, the system saves a copy for this list set. The original stays unchanged.',
          ),
        ).toBeVisible()

        await validateScreenshot(
          questionsSection,
          'repeated-questions-section-before-save',
          {
            fullPage: false,
          },
        )
      })

      await test.step('Verify add-question is disabled and alert is visible before enumerator question is saved', async () => {
        await expect(addQuestionButton).toBeDisabled()
        await expect(repeatedSetAlert).toBeVisible()
      })

      await test.step('Follow the alert link and save an enumerator question on the parent repeated set screen', async () => {
        await repeatedSetAlert
          .getByRole('link', {name: 'previous screen'})
          .click()
        await expectCurrentBlockTitle(
          /* isRepeatedBlock= */ false,
          blockPanel,
          /* expectedScreenNumber= */ 2,
        )
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
      })

      await test.step('Return to repeated screen and verify Add question is enabled and alert is hidden', async () => {
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await expect(addQuestionButton).toBeEnabled()
        await expect(repeatedSetAlert).toBeHidden()
      })

      await test.step('Verify the repeated questions heading names the listed item', async () => {
        await expect(
          questionsSection.getByText('Repeated questions about each Pets', {
            exact: true,
          }),
        ).toBeVisible()
      })
    })

    test('can add repeated questions to repeated screens', async ({
      page,
      adminPrograms,
      adminQuestions,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')
      const addChildScreenButton = blockPanel.getByRole('button', {
        name: 'Add child screen',
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await fillAndSubmitEnumeratorQuestionForm(page, {
        initialQuestion: SAMPLE_QUESTIONS.number,
      })

      await test.step('Add a repeated question associated with this enumerator', async () => {
        await adminQuestions.addTextQuestion({
          questionName: 'enumerator-pets-repeated-colors',
          description: 'desc',
          questionText: "What is $this's favorite color?",
          helpText: 'Favorite color for $this',
          enumeratorName: 'pet enumerator',
        })

        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
      })

      await test.step('Verify that the "Add child screen" button is now present and click the button', async () => {
        await expect(addChildScreenButton).toBeVisible()
        await addChildScreenButton.click()
      })

      await test.step('Click on the new repeated screen in the block order panel', async () => {
        await navigateToRepeatedScreen(page, /* screenNumber= */ 4)
      })

      await test.step('Verify that the question bank has all non-repeated questions', async () => {
        await page.getByRole('button', {name: 'Add question'}).click()
        await expect(
          page.getByText('Admin ID: income-non-repeated-question'),
        ).toBeVisible()
      })

      await test.step('Verify that the repeated question associated with this enumerator is in the previously-used section', async () => {
        const previouslyUsedSection = page.locator(
          '#question-bank-previously-used',
        )

        await expect(
          page.getByRole('heading', {
            name: 'Previously used for this list set',
          }),
        ).toBeVisible()
        await expect(
          page.getByText(
            'Questions that belong to another list set are unavailable.',
          ),
        ).toBeVisible()
        await expect(
          previouslyUsedSection.getByText(
            'Admin ID: enumerator-pets-repeated-colors',
          ),
        ).toBeVisible()
        await validateScreenshot(
          previouslyUsedSection,
          'question-bank-previously-used-section',
          {
            fullPage: false,
          },
        )
        await expect(
          page
            .locator('#question-bank-nonuniversal')
            .getByText('Admin ID: enumerator-pets-repeated-colors'),
        ).toBeHidden()
      })

      await test.step('Verify that the question bank does not have repeated questions that are associated with other enumerators', async () => {
        await expect(
          page.getByText('Admin ID: enumerator-ete-repeated-name'),
        ).toBeHidden()
        await adminPrograms.closeQuestionBank()
      })

      await test.step('Add the previously-used repeated question and verify the previously-used section no longer appears', async () => {
        await adminPrograms.addQuestionFromQuestionBank(
          'enumerator-pets-repeated-colors',
        )

        await page.getByRole('button', {name: 'Add question'}).click()
        await expect(
          page.locator('#question-bank-previously-used'),
        ).toBeHidden()
        await page.getByRole('button', {name: 'Close'}).click()
      })

      await test.step('Verify that creating a repeated question pre-selects the enumerator question.', async () => {
        await test.step('Add a new text question to the screen', async () => {
          await page.getByRole('button', {name: 'Add question'}).click()
          await page.getByRole('button', {name: 'Create new question'}).click()
          await page.getByRole('link', {name: 'Text', exact: true}).click()
        })

        await expect(page.getByLabel('Associated list set')).toBeDisabled()

        await expect(
          page.getByLabel('Associated list set').locator('option[selected]'),
        ).toHaveText('pet enumerator')
      })

      await test.step('Verify that adding a non-repeated question creates a copy that is associated with the enumerator', async () => {
        await test.step('Go to the block edit page', async () => {
          await adminPrograms.gotoEditDraftProgramPage(
            'Enumerator test program',
          )
          await navigateToRepeatedScreen(page, /* screenNumber= */ 4)
        })

        await test.step('Add a non-repeated question to the repeated screen', async () => {
          await adminPrograms.addQuestionFromQuestionBank(
            'income-non-repeated-question',
          )
        })

        await test.step('Verify that a copy of the question is added to the screen', async () => {
          await navigateToRepeatedScreen(page, /* screenNumber= */ 4)
          await expect(
            page.getByText(
              'Admin ID: income-non-repeated-question (pet enumerator)',
            ),
          ).toBeVisible()
        })
      })
    })

    test('Enumerator screen name modal shows description', async ({
      page,
      adminPrograms,
    }) => {
      await test.step('Go to the program block edit page', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
        await waitForPageJsLoad(page)
      })

      await navigateToRepeatedScreen(page, /* screenNumber= */ 3)

      await test.step('Open the screen editing modal', async () => {
        await page
          .getByRole('button', {name: 'Edit screen name and description'})
          .click()
      })

      await test.step('Verify the screen name description is shown', async () => {
        await expect(
          page.getByText(
            'Applicants will see the listed entity they answered from the initial question as' +
              ' part of the screen name.',
            {exact: false},
          ),
        ).toBeVisible()
      })
    })

    test('Radio button swaps repeated set creation method', async ({
      page,
      adminPrograms,
    }) => {
      await test.step('Go to the program block edit page', async () => {
        await adminPrograms.gotoEditDraftProgramPage('Enumerator test program')
      })

      await test.step('Add a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
      })

      await test.step('Check that Create New is preselected and create new partial view is visible', async () => {
        const createNewButton = page.getByRole('radio', {
          name: 'Create new',
        })

        const newEnumeratorQuestionForm = page.getByRole('form', {
          name: 'Create new list set',
        })
        const newEnumeratorQuestionFormButton = page.getByRole('button', {
          name: 'Create list set',
        })
        await expect(createNewButton).toBeChecked()
        await expect(newEnumeratorQuestionFormButton).toBeVisible()
        await expect(
          newEnumeratorQuestionForm.getByRole('button', {
            name: 'Add initial question',
          }),
        ).toBeVisible()
      })

      await test.step('swap to choose existing and check existing partial view is visible', async () => {
        const chooseExistingButton = page.getByRole('radio', {
          name: 'Choose existing',
        })

        await chooseExistingButton.scrollIntoViewIfNeeded()
        await expect(chooseExistingButton).toBeVisible()

        // Uswds styling makes the label the clickable portion, trying to check the input will not work.
        const chooseExistingLabel = page.getByTestId(
          'choose-existing-radio-label',
        )
        await chooseExistingLabel.check()

        const addListSetButton = page.getByRole('button', {
          name: 'Add list set',
          exact: true,
        })
        await expect(chooseExistingButton).toBeChecked()
        await expect(addListSetButton).toBeVisible()
      })
    })

    test('disables enumerator dropdown when creating question from non-repeating screen', async ({
      page,
    }) => {
      await test.step('Click on the first (non-repeating) screen', async () => {
        await page.getByRole('link', {name: 'Screen 1'}).click()
      })

      await test.step('Add a new text question to the screen', async () => {
        await page.getByRole('button', {name: 'Add a question'}).click()
        await page.getByRole('button', {name: 'Create new question'}).click()
        await page.getByRole('link', {name: 'Text', exact: true}).click()
      })

      await test.step('Verify that the "Associated list set" dropdown is disabled', async () => {
        await expect(page.getByLabel('Associated list set')).toBeDisabled()
      })
    })

    test('creating a new version of an active enumerator cascades linked repeated questions to draft', async ({
      page,
      adminQuestions,
      adminPrograms,
    }) => {
      const blockPanel = page.getByTestId('block-panel-edit')

      await test.step('Add the existing enumerator question to a new repeated set', async () => {
        await addRepeatedSetBlocks(page)
        await blockPanel.getByTestId('choose-existing-radio-label').click()
        await blockPanel
          .getByRole('button', {name: 'Add list set', exact: true})
          .click()
        await pickQuestionFromBank(page, 'enumerator-ete-householdmembers')
      })

      await test.step('Add the existing repeated name question to the repeated screen', async () => {
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await adminPrograms.addQuestionFromQuestionBank(
          'enumerator-ete-repeated-name',
        )
      })

      await test.step('Publish the program so both questions become active', async () => {
        await adminPrograms.publishProgram('Enumerator test program')
        await adminQuestions.expectActiveQuestionExist(
          'enumerator-ete-householdmembers',
        )
        await adminQuestions.expectActiveQuestionExist(
          'enumerator-ete-repeated-name',
        )
      })

      await test.step('Create a new version of the enumerator question', async () => {
        await adminQuestions.createNewVersion('enumerator-ete-householdmembers')
      })

      await test.step('Linked repeated question cascades to draft', async () => {
        await adminQuestions.expectDraftQuestionExist(
          'enumerator-ete-repeated-name',
        )
      })

      await test.step('Unlinked question remains active', async () => {
        await adminQuestions.expectActiveQuestionExist(
          'income-non-repeated-question',
        )
      })
    })
  })

  test.describe('Applicant', () => {
    test('renders, adds, and removes repeated entities on the enumerator screen with a name initial question, and renders a child question that omits $this', async ({
      page,
      adminPrograms,
      adminQuestions,
      applicantQuestions,
    }) => {
      const nameProgramName = 'Enumerator name initial question program'
      const repeatedQuestionName = 'enumerator-ete-pets-age-no-this'

      await test.step('Publish a program whose enumerator has a name initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(nameProgramName)
        await adminPrograms.gotoEditDraftProgramPage(nameProgramName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          questionText: 'List the names of your pets.',
          hintText: 'List all of your pets by name.',
          initialQuestion: SAMPLE_QUESTIONS.name,
        })
        // A repeated child question whose text omits "$this".
        await adminQuestions.addNumberQuestion({
          questionName: repeatedQuestionName,
          description: 'desc',
          questionText: 'Age',
          helpText: 'Age',
          enumeratorName: 'pet enumerator',
        })
        await adminPrograms.gotoEditDraftProgramPage(nameProgramName)
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await adminPrograms.addQuestionFromQuestionBank(repeatedQuestionName)
        await adminPrograms.publishProgram(nameProgramName)
        await logout(page)
      })

      await test.step('Apply to the program', async () => {
        await applicantQuestions.applyProgram(nameProgramName)
      })

      const blockForm = page.locator('#cf-block-form')
      const addButton = blockForm.getByRole('button', {name: 'Add Pets'})

      await test.step("Verify the initial question's own question text is not shown", async () => {
        await expect(page.getByText('What is your name?')).toBeHidden()
      })

      await test.step('Verify no entity rows are shown to start, then add the first', async () => {
        await expect(
          blockForm.getByRole('textbox', {name: 'First name'}),
        ).toHaveCount(0)
        await addButton.click()
        await waitForHtmxReady(page)
      })

      // A multi-input initial question renders each entity row as a role="group".
      // The first entity's group is labeled by the enumerator question text plus the
      // entity label, and described by the enumerator help text.
      const firstEntity = blockForm.getByRole('group', {
        name: 'List the names of your pets. Pets #1',
        exact: true,
      })

      await test.step('Verify the name fields render, grouped and labeled for the first entity', async () => {
        await expect(firstEntity).toBeVisible()
        await expect(firstEntity).toHaveAccessibleDescription(
          'List all of your pets by name.',
        )
        await expect(
          firstEntity.getByRole('textbox', {name: 'First name'}),
        ).toBeVisible()
        // Exactly one First name field renders: the initial question is shown only in the entity
        // row, not also as a standalone question.
        await expect(
          blockForm.getByRole('textbox', {name: 'First name'}),
        ).toHaveCount(1)
        await expect(
          firstEntity.getByRole('textbox', {name: 'Last name'}),
        ).toBeVisible()
      })

      await test.step('Verify the form is accessible', async () => {
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Fill the first entity and add a second entity', async () => {
        await firstEntity.getByRole('textbox', {name: 'First name'}).fill('Rex')
        await firstEntity.getByRole('textbox', {name: 'Last name'}).fill('Woof')
        await addButton.click()
        await waitForHtmxReady(page)
        // The added entity is not first, so its group is labeled only by its own entity label.
        await expect(
          blockForm.getByRole('group', {name: 'Pets #2', exact: true}),
        ).toBeVisible()
      })

      await test.step('Take a screenshot of the enumerator form', async () => {
        await validateScreenshot(blockForm, 'enumerator-name-initial-question')
      })

      await test.step('Remove the first entity', async () => {
        page.once('dialog', (dialog) => dialog.accept())
        await blockForm.getByRole('button', {name: 'Remove Pets #1'}).click()
      })

      await test.step('Verify the promoted entity takes over the enumerator title and help text', async () => {
        // The remaining entity is re-indexed back to #1.
        await expect(
          blockForm.getByRole('group', {name: 'Pets #2', exact: true}),
        ).toBeHidden()
        const promotedEntity = blockForm.getByRole('group', {
          name: 'List the names of your pets. Pets #1',
          exact: true,
        })
        await expect(promotedEntity).toBeVisible()
        await expect(promotedEntity).toHaveAccessibleDescription(
          'List all of your pets by name.',
        )
        // The promoted entity is the originally-empty second entity, not the removed (filled)
        // first one, so its inputs are blank.
        await expect(
          promotedEntity.getByRole('textbox', {name: 'First name'}),
        ).toHaveValue('')
        await expect(
          promotedEntity.getByRole('textbox', {name: 'Last name'}),
        ).toHaveValue('')
      })

      await test.step('Continue to the child screen and verify the question that omits $this renders', async () => {
        // firstEntity now resolves to the promoted (remaining) entity.
        await firstEntity
          .getByRole('textbox', {name: 'First name'})
          .fill('Sarah')
        await firstEntity
          .getByRole('textbox', {name: 'Last name'})
          .fill('Brown')
        await applicantQuestions.clickContinue()
        await applicantQuestions.validateQuestionIsOnPage('Age')
      })
    })

    test('adds and removes entities on a single-input initial question', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator number initial question program'

      await test.step('Publish a program whose enumerator has a number initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      await test.step('Apply to the program', async () => {
        await applicantQuestions.applyProgram(programName)
      })

      const blockForm = page.locator('#cf-block-form')
      const addButton = blockForm.getByRole('button', {name: 'Add Pets'})
      // The first entity's input is labeled by the enumerator question text plus the entity label.
      const firstEntityInput = blockForm.getByRole('spinbutton', {
        name: 'List the names of your pets. Pets #1',
      })

      await test.step('Verify no entity rows are shown to start', async () => {
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(0)
        // With no rows yet, the add button is enabled so the applicant can add the first entity.
        await expect(addButton).toBeEnabled()
      })

      await test.step('Add the first entity', async () => {
        await addButton.click()
        await waitForHtmxReady(page)
        // The HTMX-added first row is labeled by the enumerator question text plus the entity
        // label, confirming it takes over the enumerator title/help as the first entity.
        await expect(firstEntityInput).toBeVisible()
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(1)
      })

      await test.step('Verify the add button is disabled while the last row is empty', async () => {
        await expect(addButton).toBeDisabled()
      })

      await test.step('Fill the first entity and add a second entity', async () => {
        await firstEntityInput.fill('1')
        await expect(addButton).toBeEnabled()
        await addButton.click()
        await waitForHtmxReady(page)
      })

      await test.step('Verify a second entity row is shown', async () => {
        // The added entity is not first, so its input is labeled only by its own entity label.
        await expect(
          blockForm.getByRole('spinbutton', {name: 'Pets #2'}),
        ).toBeVisible()
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(2)
      })

      await test.step('Fill the second entity and add a third', async () => {
        await blockForm.getByRole('spinbutton', {name: 'Pets #2'}).fill('2')
        await addButton.click()
        await waitForHtmxReady(page)
        await blockForm.getByRole('spinbutton', {name: 'Pets #3'}).fill('3')
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(3)
        // Multiple entity rows must not introduce accessibility violations (e.g. duplicate ids).
        await validateAccessibility(page)
      })

      await test.step('Remove the middle entity', async () => {
        page.once('dialog', (dialog) => dialog.accept())
        await blockForm.getByRole('button', {name: 'Remove Pets #2'}).click()
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(2)
        // The surviving third entity is relabeled to #2.
        await expect(
          blockForm.getByRole('spinbutton', {name: 'Pets #2'}),
        ).toHaveValue('3')
        // Re-indexing the remaining rows after removal must stay accessible.
        await validateAccessibility(page)
      })

      await test.step('Add another entity and verify no entity index is reused', async () => {
        await expect(addButton).toBeEnabled()
        await addButton.click()
        await waitForHtmxReady(page)
        await expect(blockForm.getByRole('spinbutton')).toHaveCount(3)

        // Each row must POST a distinct, contiguous entity index.
        const names = await blockForm
          .getByRole('spinbutton')
          .evaluateAll((inputs) =>
            inputs.map((input) => (input as HTMLInputElement).name),
          )
        expect(new Set(names).size).toBe(names.length)
        const entityIndices = names
          .map((name) => {
            const brackets = [...name.matchAll(/\[(\d+)\]/g)]
            return Number(brackets[brackets.length - 1][1])
          })
          .sort((a, b) => a - b)
        expect(entityIndices).toEqual([0, 1, 2])
      })
    })

    test('applies visibility conditions to repeated screens and non-repeated ones.', async ({
      page,
      adminPrograms,
      adminQuestions,
      adminPredicates,
      applicantQuestions,
    }) => {
      // This is an exhaustive test for visibility based on initial question, repeated questions and access to them outside of the repeated set.
      // Initial question visibility program
      //
      // +-- Screen 1   REGULAR
      // |       question:  initial-question-screen-one (text)
      // |       no condition
      // |
      // +-- Screen 2   LIST SET "Pets"
      // |   |   questions: pet enumerator
      // |   |              initial question "Sample Number Question (pet enumerator)" (number)
      // |   |
      // |   +-- Screen 3   REPEATED (per pet)
      // |   |       question:  initial-question-repeated (text)
      // |   |       shown if:  initial question > 5                [works per pet]
      // |   |
      // |   +-- Screen 4   REPEATED (per pet)
      // |   |       question:  initial-question-repeated-number (number)
      // |   |       no condition
      // |   |
      // |   +-- Screen 5   REPEATED (per pet)
      // |           question:  initial-question-repeated-follow-up (text)
      // |           shown if:  Screen 4 number > 5                 [works per pet]
      // |
      // +-- Screen 6   REGULAR (after the list set)
      //         question:  initial-question-regular (text)
      //         shown if:  initial question > 5                    [BUG: always skipped]
      //
      // Applicant flow (initial question: Pet #1 = 10, Pet #2 = 1)
      //
      //   Screen 1:  answer the regular question
      //   Screen 2:  add Pet #1 = 10, Pet #2 = 1
      //   Pet #1:    Screen 3 shown   -> Screen 4 = 1   -> Screen 5 skipped
      //   Pet #2:    Screen 3 skipped -> Screen 4 = 10  -> Screen 5 shown
      //   Screen 6:  skipped (bug)
      //   Review:    Screen 3 x1, Screen 4 x2, Screen 5 x1, Screen 6 x0

      const programName = 'Initial question visibility program'
      const repeatedQuestionText = 'Repeated question shown for big numbers'
      const repeatedNumberQuestionText = 'Repeated number question'
      const followUpQuestionText = 'Follow-up shown for big repeated numbers'
      const regularQuestionText = 'Regular question after the list set'
      const screenOneQuestionText = 'Regular question before the list set'
      // Picking an existing question as the initial question saves a copy named after the list
      // set.
      const initialQuestionAdminName = `${SAMPLE_QUESTIONS.number} (pet enumerator)`
      const overFivePredicate = (questionName: string) => ({
        questionName,
        action: 'shown if',
        scalar: 'number',
        operator: 'is greater than',
        value: '5',
      })
      const addChildScreenButton = page
        .getByTestId('block-panel-edit')
        .getByRole('button', {name: 'Add child screen'})

      await test.step('Create a list set with a number initial question and the repeated and regular questions', async () => {
        await loginAsAdmin(page)
        await adminQuestions.addTextQuestion({
          questionName: 'initial-question-screen-one',
          questionText: screenOneQuestionText,
        })
        await adminPrograms.addProgram(programName)
        await adminPrograms.editProgramBlock(programName, 'screen one', [
          'initial-question-screen-one',
        ])
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.number,
        })
        // Now that the enumerator is made, make repeated questions.
        await adminQuestions.addTextQuestion({
          questionName: 'initial-question-repeated',
          questionText: repeatedQuestionText,
          enumeratorName: 'pet enumerator',
        })
        await adminQuestions.addNumberQuestion({
          questionName: 'initial-question-repeated-number',
          questionText: repeatedNumberQuestionText,
          enumeratorName: 'pet enumerator',
        })
        await adminQuestions.addTextQuestion({
          questionName: 'initial-question-repeated-follow-up',
          questionText: followUpQuestionText,
          enumeratorName: 'pet enumerator',
        })
        await adminQuestions.addTextQuestion({
          questionName: 'initial-question-regular',
          questionText: regularQuestionText,
        })
      })

      await test.step('Show repeated Screen 3 only when the initial question is over 5', async () => {
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
        await adminPrograms.addQuestionFromQuestionBank(
          'initial-question-repeated',
        )
        await adminPrograms.goToEditBlockVisibilityPredicatePage(
          programName,
          'Screen 3',
        )
        await adminPredicates.addPredicates(
          overFivePredicate(initialQuestionAdminName),
        )
      })

      await test.step('Add repeated Screen 4 with a number question, and repeated Screen 5 shown only when that number is over 5', async () => {
        for (const screenNumber of [4, 5]) {
          await adminPrograms.gotoEditDraftProgramPage(programName)
          await page.getByRole('link', {name: 'Screen 2'}).click()
          await addChildScreenButton.click()
          await adminPrograms.gotoEditDraftProgramPage(programName)
          await navigateToRepeatedScreen(page, screenNumber)
          await adminPrograms.addQuestionFromQuestionBank(
            screenNumber === 4
              ? 'initial-question-repeated-number'
              : 'initial-question-repeated-follow-up',
          )
        }
        await adminPrograms.goToEditBlockVisibilityPredicatePage(
          programName,
          'Screen 5',
        )
        await adminPredicates.addPredicates(
          overFivePredicate('initial-question-repeated-number'),
        )
      })

      await test.step('Add regular Screen 6 after the list set, shown only when the initial question is over 5', async () => {
        await adminPrograms.addProgramBlockUsingSpec(programName, {
          questions: [{name: 'initial-question-regular'}],
        })
        await adminPrograms.goToEditBlockVisibilityPredicatePage(
          programName,
          'Screen 6',
        )
        // TODO(#14624): This should not be able to use the list set questions but it can.
        await adminPredicates.addPredicates(
          overFivePredicate(initialQuestionAdminName),
        )
      })

      await test.step('Each screen offers the questions in its scope for visibility conditions', async () => {
        // Screen 2 has no saved condition, so add one to see its options.
        await adminPrograms.goToEditBlockVisibilityPredicatePage(
          programName,
          'Screen 2',
        )
        await adminPredicates.clickAddConditionButton()
        await adminPredicates.expectAvailableQuestions(
          /* conditionId= */ 1,
          /* subconditionId= */ 1,
          ['initial-question-screen-one'],
        )

        const expectedQuestionsByScreen: Array<[string, string[]]> = [
          // Screen 1's question and the list set screen's initial question. The enumerator
          // question can't be used.
          [
            'Screen 3',
            ['initial-question-screen-one', initialQuestionAdminName],
          ],
          // Also the repeated questions on the earlier repeated screens.
          [
            'Screen 5',
            [
              'initial-question-screen-one',
              initialQuestionAdminName,
              'initial-question-repeated',
              'initial-question-repeated-number',
            ],
          ],
          // TODO(#14624): A screen after the list set should not be offered the list set's
          // questions, but it inherits the scope of the repeated screen before it.
          [
            'Screen 6',
            [
              'initial-question-screen-one',
              initialQuestionAdminName,
              'initial-question-repeated',
              'initial-question-repeated-number',
              'initial-question-repeated-follow-up',
            ],
          ],
        ]
        for (const [screenName, questionNames] of expectedQuestionsByScreen) {
          await adminPrograms.goToEditBlockVisibilityPredicatePage(
            programName,
            screenName,
          )
          await adminPredicates.expectAvailableQuestions(
            /* conditionId= */ 1,
            /* subconditionId= */ 1,
            questionNames,
          )
        }
      })

      await test.step('Each screen offers only its own questions for eligibility conditions', async () => {
        // The list set screen's only usable question is the initial question, which can't be used
        // for eligibility. The enumerator question can't be used either.
        await adminPrograms.goToEditBlockEligibilityPredicatePage(
          programName,
          'Screen 2',
        )
        await expect(
          page.getByText(
            'There are no available questions on this screen with which to set an eligibility condition.',
          ),
        ).toBeVisible()
        await adminPredicates.expectNoAddConditionButton()

        const expectedQuestionsByScreen: Array<[string, string[]]> = [
          ['Screen 1', ['initial-question-screen-one']],
          ['Screen 3', ['initial-question-repeated']],
          ['Screen 4', ['initial-question-repeated-number']],
          ['Screen 5', ['initial-question-repeated-follow-up']],
          ['Screen 6', ['initial-question-regular']],
        ]
        for (const [screenName, questionNames] of expectedQuestionsByScreen) {
          await adminPrograms.goToEditBlockEligibilityPredicatePage(
            programName,
            screenName,
          )
          await adminPredicates.clickAddConditionButton()
          await adminPredicates.expectAvailableQuestions(
            /* conditionId= */ 1,
            /* subconditionId= */ 1,
            questionNames,
          )
        }
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      const addButton = blockForm.getByRole('button', {name: 'Add Pets'})

      await test.step('Add one entity whose initial question is over 5 and one under', async () => {
        await applicantQuestions.applyProgram(programName)
        await applicantQuestions.answerTextQuestion('screen one')
        await applicantQuestions.clickContinue()
        await addButton.click()
        await waitForHtmxReady(page)
        await blockForm.getByRole('spinbutton', {name: 'Pets #1'}).fill('10')
        await addButton.click()
        await waitForHtmxReady(page)
        await blockForm.getByRole('spinbutton', {name: 'Pets #2'}).fill('1')
        await applicantQuestions.clickContinue()
      })

      await test.step('First entity: Screen 3 is shown, and Screen 5 is skipped for a repeated number under 5', async () => {
        await applicantQuestions.validateQuestionIsOnPage(repeatedQuestionText)
        await applicantQuestions.answerTextQuestion('first')
        await applicantQuestions.clickContinue()
        await applicantQuestions.validateQuestionIsOnPage(
          repeatedNumberQuestionText,
        )
        await applicantQuestions.answerNumberQuestion('1')
        await applicantQuestions.clickContinue()
      })

      await test.step('Second entity: Screen 3 is skipped, and Screen 5 is shown for a repeated number over 5', async () => {
        await applicantQuestions.validateQuestionIsOnPage(
          repeatedNumberQuestionText,
        )
        await applicantQuestions.answerNumberQuestion('10')
        await applicantQuestions.clickContinue()
        await applicantQuestions.validateQuestionIsOnPage(followUpQuestionText)
        await applicantQuestions.answerTextQuestion('second')
        await applicantQuestions.clickContinue()
      })

      await test.step('Each conditional repeated screen appears once, and the regular screen is skipped', async () => {
        await applicantQuestions.expectReviewPage()
        await expect(page.getByText(repeatedQuestionText)).toHaveCount(1)
        await expect(page.getByText(repeatedNumberQuestionText)).toHaveCount(2)
        await expect(page.getByText(followUpQuestionText)).toHaveCount(1)
        // TODO(#14624): The regular screen after the list set should not be able to use list set questions for visibility. It can though and as such the evaluation is not as desired. There is a value that should show the screen but it is not shown.
        await expect(page.getByText(regularQuestionText)).toHaveCount(0)
      })
    })

    test.describe('with a nested Pets and Jobs list set', () => {
      const programName = 'Enumerator nested list set program'
      const repeatedQuestionName = 'enumerator-ete-pets-age'
      const nestedRepeatedQuestionName = 'enumerator-ete-jobs-income'

      test.beforeEach(async ({page, adminPrograms, adminQuestions}) => {
        await test.step('Publish a program whose Pets enumerator has a name initial question and a repeated question that uses $this, and a nested Jobs enumerator with a text initial question', async () => {
          await loginAsAdmin(page)
          await adminPrograms.addProgram(programName)
          await adminPrograms.gotoEditDraftProgramPage(programName)
          await addRepeatedSetBlocks(page)
          await fillAndSubmitEnumeratorQuestionForm(page, {
            questionText: 'List the names of your pets.',
            maxEntities: 4,
            initialQuestion: SAMPLE_QUESTIONS.name,
          })
          await adminQuestions.addNumberQuestion({
            questionName: repeatedQuestionName,
            description: 'desc',
            questionText: 'Age for $this',
            helpText: 'Age of $this',
            enumeratorName: 'pet enumerator',
          })
          await adminPrograms.gotoEditDraftProgramPage(programName)
          await navigateToRepeatedScreen(page, /* screenNumber= */ 3)
          await adminPrograms.addQuestionFromQuestionBank(repeatedQuestionName)

          // Add a nested enumerator.
          await page
            .getByTestId('block-panel-edit')
            .getByRole('button', {name: 'Add nested list set'})
            .click()
          await fillAndSubmitEnumeratorQuestionForm(page, {
            listedEntity: 'Jobs',
            questionText: 'List jobs for $this',
            adminId: 'jobs enumerator',
            initialQuestion: SAMPLE_QUESTIONS.text,
          })
          await adminQuestions.addNumberQuestion({
            questionName: nestedRepeatedQuestionName,
            description: 'desc',
            questionText: "Income for $this.parent's job at $this",
            helpText: 'Monthly income at $this',
            enumeratorName: 'jobs enumerator',
          })
          await adminPrograms.gotoEditDraftProgramPage(programName)
          await navigateToRepeatedScreen(page, /* screenNumber= */ 5)
          await adminPrograms.addQuestionFromQuestionBank(
            nestedRepeatedQuestionName,
          )
          await adminPrograms.publishProgram(programName)
          await logout(page)
        })
      })

      test('derives the listed entity name from the name initial question and uses it in $this text, the repeated and nested-repeated screen names, and the review summary', async ({
        page,
        applicantQuestions,
      }) => {
        await test.step('Answer the name initial question for one entity and continue', async () => {
          await applicantQuestions.applyProgram(programName)
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Sarah',
            'Brown',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step('The repeated question substitutes $this with the derived entity name', async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            'Age for Sarah Brown',
          )
          await applicantQuestions.answerNumberQuestion('5')
          await applicantQuestions.clickContinue()
        })

        await test.step('Answer the text initial question for one nested entity and continue', async () => {
          await applicantQuestions.addTextInitialQuestionEntity(
            'Jobs',
            'Mechanic',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step('The nested repeated question substitutes $this and $this.parent with the derived entity names', async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            "Income for Sarah Brown's job at Mechanic",
          )
          await applicantQuestions.answerNumberQuestion('100')
          await applicantQuestions.clickContinue()
        })

        await test.step('The review page names the repeated screens and lists the entity by the derived name', async () => {
          await applicantQuestions.expectReviewPage()
          await expect(page.getByText('Sarah Brown - Screen 3')).toBeVisible()
          await expect(
            page.getByText('Sarah Brown - Mechanic - Screen 5'),
          ).toBeVisible()
          await applicantQuestions.expectQuestionAnsweredOnReviewPage(
            'List the names of your pets.',
            'Sarah Brown',
          )
        })
      })

      test('fills, validates, and edits nested enumerator entries via the review page', async ({
        page,
        applicantQuestions,
      }) => {
        const applicationSummary = page.getByRole('list', {
          name: 'Program application summary',
        })

        await test.step('Add two pets', async () => {
          await applicantQuestions.applyProgram(programName)
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Bugs',
            'Bunny',
          )
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Daffy',
            'Duck',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer Bugs Bunny's age", async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            'Age for Bugs Bunny',
          )
          await applicantQuestions.answerNumberQuestion('17')
          await applicantQuestions.clickContinue()
        })

        await test.step('Add one job for Bugs Bunny', async () => {
          await applicantQuestions.addTextInitialQuestionEntity(
            'Jobs',
            'Cartoon Character',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer income for Bugs Bunny's Cartoon Character job", async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            "Income for Bugs Bunny's job at Cartoon Character",
          )
          await applicantQuestions.answerNumberQuestion('100')
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer Daffy Duck's age", async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            'Age for Daffy Duck',
          )
          await applicantQuestions.answerNumberQuestion('29')
          await applicantQuestions.clickContinue()
        })

        await test.step('Continuing with a blank job row shows the required error', async () => {
          await applicantQuestions.clickAddInitialQuestionEntity('Jobs')
          await applicantQuestions.clickContinue()
          await expect(
            page.getByText('Error: This question is required.'),
          ).toBeVisible()
        })

        await test.step('Replacing the blank row with two Banker rows shows the duplicate error', async () => {
          await applicantQuestions.removeInitialQuestionEntityByIndex(1)
          await applicantQuestions.addTextInitialQuestionEntity(
            'Jobs',
            'Banker',
          )
          await applicantQuestions.addTextInitialQuestionEntity(
            'Jobs',
            'Banker',
          )
          await applicantQuestions.clickContinue()
          await expect(
            page.getByText(
              'Error: An identical entry already exists. Please enter a unique entry.',
            ),
          ).toBeVisible()
        })

        await test.step('Remove the duplicate Banker and add Painter', async () => {
          await applicantQuestions.removeInitialQuestionEntityByIndex(2)
          await applicantQuestions.addTextInitialQuestionEntity(
            'Jobs',
            'Painter',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer incomes for Daffy Duck's two jobs", async () => {
          await applicantQuestions.validateQuestionIsOnPage(
            "Income for Daffy Duck's job at Banker",
          )
          await applicantQuestions.answerNumberQuestion('31')
          await applicantQuestions.clickContinue()
          await applicantQuestions.validateQuestionIsOnPage(
            "Income for Daffy Duck's job at Painter",
          )
          await applicantQuestions.answerNumberQuestion('12')
          await applicantQuestions.clickContinue()
        })

        await test.step('Review page contains all entered values', async () => {
          await applicantQuestions.expectReviewPage()
          await expect(applicationSummary).toContainText('Bugs Bunny')
          await expect(applicationSummary).toContainText('17')
          await expect(applicationSummary).toContainText('Cartoon Character')
          await expect(applicationSummary).toContainText('100')
          await expect(applicationSummary).toContainText('Daffy Duck')
          await expect(applicationSummary).toContainText('29')
          await expect(applicationSummary).toContainText('Banker')
          await expect(applicationSummary).toContainText('Painter')
          await expect(applicationSummary).toContainText('31')
          await expect(applicationSummary).toContainText('12')
        })

        await test.step('Edit the Pets enumerator from review and remove Bugs Bunny', async () => {
          await applicantQuestions.editQuestionFromReviewPage(
            'List the names of your pets',
          )
          await applicantQuestions.removeNameInitialQuestionEntity(
            'Bugs',
            'Bunny',
          )
          await applicantQuestions.clickContinue()
        })

        await test.step('Bugs Bunny and its descendants are gone from the review page', async () => {
          await applicantQuestions.expectReviewPage()
          await expect(applicationSummary).not.toContainText('Bugs Bunny')
          await expect(applicationSummary).not.toContainText('17')
          await expect(applicationSummary).not.toContainText(
            'Cartoon Character',
          )
          await expect(applicationSummary).not.toContainText('100')
          await expect(applicationSummary).toContainText('Daffy Duck')
        })

        await test.step('Edit the Pets enumerator from review and add Tweety Bird', async () => {
          await applicantQuestions.editQuestionFromReviewPage(
            'List the names of your pets',
          )
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Tweety',
            'Bird',
          )
          await applicantQuestions.clickContinue()
          await applicantQuestions.validateQuestionIsOnPage(
            'Age for Tweety Bird',
          )
          await applicantQuestions.answerNumberQuestion('46')
          await applicantQuestions.clickContinue()
          await applicantQuestions.clickReview()
        })

        await test.step("Review contains Tweety Bird and Daffy Duck's data, not Bugs Bunny's", async () => {
          await expect(applicationSummary).toContainText('Tweety Bird')
          await expect(applicationSummary).toContainText('46')
          await expect(applicationSummary).toContainText('Daffy Duck')
          await expect(applicationSummary).toContainText('29')
          await expect(applicationSummary).toContainText('Banker')
          await expect(applicationSummary).toContainText('Painter')
          await expect(applicationSummary).toContainText('31')
          await expect(applicationSummary).toContainText('12')
          await expect(applicationSummary).not.toContainText('Bugs Bunny')
          await expect(applicationSummary).not.toContainText('17')
          await expect(applicationSummary).not.toContainText(
            'Cartoon Character',
          )
          await expect(applicationSummary).not.toContainText('100')
        })
      })

      test('enables and disables the add button for the maximum count and incomplete rows, across navigation', async ({
        page,
        applicantQuestions,
      }) => {
        const blockForm = page.locator('#cf-block-form')
        const addPetsButton = blockForm.getByRole('button', {name: 'Add Pets'})

        await applicantQuestions.applyProgram(programName)

        await test.step('Add button is disabled when the maximum number of entities is entered', async () => {
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Bugs',
            'Bunny',
          )
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Daffy',
            'Duck',
          )
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Donald',
            'Duck',
          )
          await expect(addPetsButton).toBeEnabled()
          await applicantQuestions.addNameInitialQuestionEntity(
            'Pets',
            'Tweety',
            'Bird',
          )
          await expect(addPetsButton).toBeDisabled()
        })

        await test.step('Add button is still disabled after navigating away and back', async () => {
          await applicantQuestions.clickContinue()
          await applicantQuestions.clickBack()
          await expect(addPetsButton).toBeDisabled()
        })

        await test.step('Add button is enabled when below the maximum', async () => {
          await applicantQuestions.removeNameInitialQuestionEntity(
            'Tweety',
            'Bird',
          )
          await expect(addPetsButton).toBeEnabled()
        })

        await test.step('Add button is disabled while the new last row is blank', async () => {
          await applicantQuestions.clickAddInitialQuestionEntity('Pets')
          await expect(addPetsButton).toBeDisabled()
        })

        await test.step('Add button is re-enabled when the blank row is removed', async () => {
          await applicantQuestions.removeInitialQuestionEntityByIndex(4)
          await expect(addPetsButton).toBeEnabled()
        })

        await test.step('Add button is still enabled after navigating away and back', async () => {
          await applicantQuestions.clickContinue()
          await applicantQuestions.clickBack()
          await expect(addPetsButton).toBeEnabled()
        })

        const bugsFirstName = blockForm
          .getByRole('group', {name: 'Pets #1'})
          .getByRole('textbox', {name: 'First name'})

        await test.step('Add button is disabled when an existing entity is blanked out', async () => {
          await expect(bugsFirstName).toHaveValue('Bugs')
          await bugsFirstName.fill('')
          await expect(addPetsButton).toBeDisabled()
        })

        await test.step('Add button is still disabled after trying to save with an empty entity', async () => {
          await applicantQuestions.clickContinue()
          await expect(
            blockForm.getByText('Error: Enter the first name for Pets #1.'),
          ).toBeVisible()
          await expect(addPetsButton).toBeDisabled()
        })
      })
    })

    test('keeps a blank radio button or date row on the screen with its error after continue', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator blank radio and date rows program'

      await test.step('Publish a program with a radio button list set and a date list set', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Seasons',
          questionText: 'List your seasons.',
          adminId: 'seasons list set',
          initialQuestion: SAMPLE_QUESTIONS.radioButton,
        })
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Dates',
          questionText: 'List your dates.',
          adminId: 'dates list set',
          initialQuestion: SAMPLE_QUESTIONS.date,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      const requiredError = blockForm.getByText(
        'Error: This question is required.',
      )

      await test.step('Add a season, leave it blank and continue', async () => {
        await applicantQuestions.applyProgram(programName)
        await blockForm.getByRole('button', {name: 'Add Seasons'}).click()
        await waitForHtmxReady(page)
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the blank radio button row stays with its error and focus', async () => {
        // An unselected radio group submits no value, so without the row's marker the entity
        // wasn't saved and the row disappeared.
        await expect(requiredError).toBeVisible()
        await expect(
          blockForm.getByRole('radio', {name: 'Winter (will hide next block)'}),
        ).toBeFocused()
        // The row's hidden marker is named entity_row, since the server ignores its value and
        // derives the entity name from the answer.
        await expect(
          blockForm.locator('input[type="hidden"][name$=".entity_row"]'),
        ).toHaveCount(1)
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Verify Add stays disabled until a radio option is selected', async () => {
        // A radio input's value is its option value whether or not it is selected, so the blank row
        // used to count as answered and the applicant could stack up blank rows.
        const addSeasons = blockForm.getByRole('button', {name: 'Add Seasons'})
        await expect(addSeasons).toBeDisabled()
        await blockForm.getByText('Spring').click()
        await expect(addSeasons).toBeEnabled()
      })

      await test.step('Add a second blank season and verify Add is disabled again', async () => {
        const addSeasons = blockForm.getByRole('button', {name: 'Add Seasons'})
        await addSeasons.click()
        await waitForHtmxReady(page)
        await expect(addSeasons).toBeDisabled()
        page.once('dialog', (dialog) => void dialog.accept())
        await blockForm.getByRole('button', {name: 'Remove Seasons #2'}).click()
      })

      await test.step('Continue to the dates list set', async () => {
        await applicantQuestions.clickContinue()
        await blockForm.getByRole('button', {name: 'Add Dates'}).click()
        await waitForHtmxReady(page)
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the blank date row stays with its error and focus', async () => {
        await expect(requiredError).toBeVisible()
        await expect(
          blockForm.getByRole('combobox', {name: /Month/}),
        ).toBeFocused()
      })

      await test.step('Fill in the date and continue to the review page', async () => {
        await blockForm
          .getByRole('combobox', {name: /Month/})
          .selectOption({index: 2})
        await blockForm.getByRole('textbox', {name: /Day/}).fill('12')
        await blockForm.getByRole('textbox', {name: /Year/}).fill('2000')
        await applicantQuestions.clickContinue()
        await expect(page).toHaveURL(/\/review/)
      })
    })

    test('keeps saved rows at their positions when one is removed and labels a row added afterward', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator remove saved row program'

      await test.step('Publish a program with a radio button list set', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Seasons',
          questionText: 'List your seasons.',
          adminId: 'seasons list set',
          initialQuestion: SAMPLE_QUESTIONS.radioButton,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      // The sample radio button question's Winter and Fall options carry a hide-next-block suffix.
      const WINTER = 'Winter (will hide next block)'
      const FALL = 'Fall (will hide next block)'
      const blockForm = page.locator('#cf-block-form')
      const addSeasons = blockForm.getByRole('button', {name: 'Add Seasons'})
      const addSeason = (option: string) =>
        applicantQuestions.addRadioButtonInitialQuestionEntity(
          'Seasons',
          option,
        )
      const removeSeason = (number: number) =>
        applicantQuestions.removeInitialQuestionEntityByIndex(number)
      const expectSeasons = (options: string[]) =>
        expectSelectedRadioOptions(page, options)
      const saveAndReopen = () =>
        saveAndReopenListPage(page, applicantQuestions)

      await test.step('Save three seasons and reopen the list page', async () => {
        await applicantQuestions.applyProgram(programName)
        await addSeason('Spring')
        await addSeason('Summer')
        await addSeason(FALL)
        await saveAndReopen()
        await expectSeasons(['Spring', 'Summer', FALL])
      })

      await test.step('Remove the first saved season and verify the others are kept', async () => {
        // The rows after a removed saved row used to be submitted one position too low, so the
        // server deleted the wrong row and the page showed a duplicate entry error.
        await removeSeason(1)
        await applicantQuestions.clickContinue()
        await expect(page).toHaveURL(/\/review/)
        await applicantQuestions.clickEdit()
        await expectSeasons(['Summer', FALL])
      })

      await test.step('Remove the first saved season and change the one that remains', async () => {
        // An edit to a row after a removed saved row used to be deleted with it, so the old
        // answer stayed.
        await removeSeason(1)
        await blockForm
          .getByText(WINTER, {exact: true})
          .locator('visible=true')
          .click()
        await saveAndReopen()
        await expectSeasons([WINTER])
      })

      await test.step('Save two more seasons and reopen the list page', async () => {
        await addSeason('Spring')
        await addSeason('Summer')
        await saveAndReopen()
        await expectSeasons([WINTER, 'Spring', 'Summer'])
      })

      await test.step('Remove the first season and verify a row added afterward is labeled by its visible position', async () => {
        await removeSeason(1)
        await addSeasons.click()
        await waitForHtmxReady(page)
        await expect(
          blockForm.getByRole('button', {name: 'Remove Seasons #3'}),
        ).toBeVisible()
        await expect(
          blockForm.getByRole('button', {name: 'Remove Seasons #4'}),
        ).toHaveCount(0)
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Remove every season and verify the first row added afterward keeps the question title', async () => {
        await removeSeason(3)
        await removeSeason(2)
        await removeSeason(1)
        await addSeasons.click()
        await waitForHtmxReady(page)
        await expect(
          blockForm.getByRole('group', {name: 'List your seasons. Seasons #1'}),
        ).toBeVisible()
        await expect(
          blockForm.getByRole('button', {name: 'Remove Seasons #1'}),
        ).toBeVisible()
      })
    })

    test('validates the initial question on continue in the same way as a standalone question', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator name initial question validation program'

      await test.step('Publish a program whose enumerator has a name initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          questionText: 'List the names of your pets.',
          listedEntity: 'Pet',
          initialQuestion: SAMPLE_QUESTIONS.name,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      const firstName = blockForm.getByRole('textbox', {name: 'First name'})
      const lastName = blockForm.getByRole('textbox', {name: 'Last name'})

      await test.step('Add an entity and continue with all fields empty', async () => {
        await applicantQuestions.applyProgram(programName)
        await blockForm.getByRole('button', {name: 'Add Pet'}).click()
        await waitForHtmxReady(page)
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the empty entry shows a single top-level required error and outlines both fields', async () => {
        // Like a standalone required name left blank: one group-level message, both fields outlined,
        // and no per-field messages.
        await expect(
          page.getByText('Error: This question is required.'),
        ).toBeVisible()
        await expect(
          page.getByText('Error: Enter the last name for Pet #1.'),
        ).toBeHidden()
        await expect(firstName).toHaveClass(/usa-input--error/)
        await expect(lastName).toHaveClass(/usa-input--error/)
      })

      await test.step('Fill only the first name and continue', async () => {
        await firstName.fill('Sarah')
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify a field-specific error attaches to the missing last name only', async () => {
        await expect(
          page.getByText('Error: Enter the last name for Pet #1.'),
        ).toBeVisible()
        await expect(
          page.getByText('Error: This question is required.'),
        ).toBeHidden()
        await expect(lastName).toHaveClass(/usa-input--error/)
        await expect(firstName).not.toHaveClass(/usa-input--error/)
        await validateAccessibility(page, '#question-fragment')
      })

      await test.step('Fill the last name and continue to leave the block without errors', async () => {
        await lastName.fill('Brown')
        await applicantQuestions.clickContinue()
        await expect(
          page.getByText('Error: This question is required.'),
        ).toBeHidden()
        await expect(
          blockForm.getByRole('textbox', {name: 'First name'}),
        ).toBeHidden()
      })
    })

    test('moves focus to the Add button or the first row and describes a list-level error on continue', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator list-level error focus program'

      await test.step('Publish a program whose list set needs at least two items', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          questionText: 'List the names of your pets.',
          hintText: 'Pets help text',
          minEntities: 2,
          initialQuestion: SAMPLE_QUESTIONS.text,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      // With no rows the Add button is labelled by the question title too; with rows it isn't.
      const addButtonWithQuestion = blockForm.getByRole('button', {
        name: 'List the names of your pets. Add Pets',
      })
      const addButton = blockForm.getByRole('button', {
        name: 'Add Pets',
        exact: true,
      })

      await test.step('Continue without adding any items', async () => {
        await applicantQuestions.applyProgram(programName)
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the Add button has focus and its description starts with both errors', async () => {
        // With no items and a minimum of 2, the list shows two errors. Both are read, before the
        // help text.
        await expect(
          blockForm.getByText('Error: This question is required.'),
        ).toBeVisible()
        await expect(
          blockForm.getByText('Error: Please enter at least 2 values.'),
        ).toBeVisible()
        await expect(addButtonWithQuestion).toBeFocused()
        await expect(addButtonWithQuestion).toHaveAccessibleDescription(
          /^(?=.*Error: This question is required\.)(?=.*Error: Please enter at least 2 values\.)Error: .*Pets help text$/,
        )
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Add one item and verify the Add button no longer repeats the question', async () => {
        // The first row now carries the question title, help text and error, so the button
        // doesn't repeat them.
        await addButtonWithQuestion.click()
        await waitForHtmxReady(page)
        await expect(addButton).not.toHaveAttribute('aria-labelledby')
        await expect(addButton).not.toHaveAttribute('aria-describedby')
        await blockForm.getByRole('textbox').first().fill('Spot')
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the first row has focus and its description starts with the error', async () => {
        const firstRowInput = blockForm.getByRole('textbox').first()
        await expect(
          blockForm.getByText('Error: Please enter at least 2 values.'),
        ).toBeVisible()
        await expect(firstRowInput).toBeFocused()
        await expect(firstRowInput).toHaveAccessibleDescription(
          /^Error: Please enter at least 2 values\..*Pets help text/,
        )
        await expect(addButton).not.toHaveAttribute('aria-labelledby')
        await expect(addButton).not.toHaveAttribute('aria-describedby')
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Remove the item and verify the Add button carries the question again', async () => {
        page.once('dialog', (dialog) => void dialog.accept())
        await blockForm.getByRole('button', {name: 'Remove Pets #1'}).click()
        await expect(addButtonWithQuestion).toBeFocused()
        await expect(addButtonWithQuestion).toHaveAccessibleDescription(
          /^Error: Please enter at least 2 values\..*Pets help text$/,
        )
      })
    })

    test('reads the field error first on a single-input row on continue and after a row is removed', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator single-input field error program'

      await test.step('Publish a program whose list set has a phone initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Phone number',
          questionText: 'List the phone numbers where we can reach you.',
          hintText: 'Include mobile, home, and work numbers.',
          initialQuestion: SAMPLE_QUESTIONS.phone,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      const addButton = blockForm.getByRole('button', {
        name: 'Add Phone number',
      })
      // The first row is labelled by the question title plus its entity label.
      const firstRowInput = blockForm.getByRole('textbox', {
        name: 'List the phone numbers where we can reach you. Phone number #1',
      })
      const secondRowInput = blockForm.getByRole('textbox', {
        name: 'Phone number #2',
        exact: true,
      })

      await test.step('Add two rows with invalid phone numbers and continue', async () => {
        await applicantQuestions.applyProgram(programName)
        await addButton.click()
        await waitForHtmxReady(page)
        await firstRowInput.fill('1234567890')
        await addButton.click()
        await waitForHtmxReady(page)
        await secondRowInput.fill('5553231234')
        await applicantQuestions.clickContinue()
      })

      await test.step('Verify the first row has focus and its description starts with its error', async () => {
        await expect(
          blockForm.getByText('Error: This phone number is invalid'),
        ).toHaveCount(2)
        await expect(firstRowInput).toBeFocused()
        await expect(firstRowInput).toHaveAccessibleDescription(
          /^Error: This phone number is invalid.*Include mobile, home, and work numbers\.$/,
        )
        await expect(secondRowInput).toHaveAccessibleDescription(
          'Error: This phone number is invalid',
        )
        await validateAccessibility(page, '#cf-block-form')
      })

      await test.step('Remove the first row and verify the remaining row still reads its error first', async () => {
        page.once('dialog', (dialog) => void dialog.accept())
        await blockForm
          .getByRole('button', {name: 'Remove Phone number #1'})
          .click()
        await expect(blockForm.getByRole('textbox')).toHaveCount(1)
        // The remaining row is now first, so it takes over the question title and help text and
        // keeps its own error ahead of them.
        await expect(firstRowInput).toHaveValue(/555/)
        await expect(firstRowInput).toHaveAccessibleDescription(
          /^Error: This phone number is invalid.*Include mobile, home, and work numbers\.$/,
        )
        await validateAccessibility(page, '#cf-block-form')
      })
    })

    test('moves focus to the first input of a grouped row and reads the list-level error first on continue', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator grouped row error focus program'

      await test.step('Publish a program whose list set has a name initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Household members',
          questionText: 'List the people in your household.',
          hintText: 'Include yourself.',
          initialQuestion: SAMPLE_QUESTIONS.name,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      const blockForm = page.locator('#cf-block-form')
      const addButton = blockForm.getByRole('button', {
        name: 'Add Household members',
      })

      await test.step('Add the same name twice and continue', async () => {
        await applicantQuestions.applyProgram(programName)
        for (const row of [0, 1]) {
          await addButton.click()
          await waitForHtmxReady(page)
          await blockForm
            .getByRole('textbox', {name: 'First name'})
            .nth(row)
            .fill('Sarah')
          await blockForm
            .getByRole('textbox', {name: 'Last name'})
            .nth(row)
            .fill('Brown')
        }
        await applicantQuestions.clickContinue()
      })

      await test.step("Verify the first row's first name has focus and its description starts with the error", async () => {
        // The error is on the input, not only on the row's group, because VoiceOver reads a
        // group's description last.
        const firstName = blockForm
          .getByRole('textbox', {name: 'First name'})
          .first()
        await expect(
          blockForm.getByText(
            'Error: An identical entry already exists. Please enter a unique entry.',
          ),
        ).toBeVisible()
        await expect(firstName).toBeFocused()
        await expect(firstName).toHaveAccessibleDescription(
          /^Error: An identical entry already exists\. Please enter a unique entry\./,
        )
        await validateAccessibility(page, '#cf-block-form')
      })
    })

    test('saves a date initial question and names the entity', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator date initial question program'

      await test.step('Publish a program whose enumerator has a date initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          listedEntity: 'Appointment',
          questionText: 'List the dates of your appointments.',
          adminId: 'appointments enumerator',
          initialQuestion: SAMPLE_QUESTIONS.date,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      await test.step('Answer the date initial question for one entity via month/day/year', async () => {
        await applicantQuestions.applyProgram(programName)
        const blockForm = page.locator('#cf-block-form')
        await blockForm.getByRole('button', {name: 'Add Appointment'}).click()
        await waitForHtmxReady(page)
        await applicantQuestions.answerMemorableDateQuestion(
          '2020',
          '01 - January',
          '15',
        )
      })

      await test.step('The entity is named by the formatted date on the review page', async () => {
        // Regression for the memorable-date fields being dropped for an initial question (which
        // left the entity unnamed and failed enumerator validation).
        await applicantQuestions.clickReview()
        await applicantQuestions.expectReviewPage()
        await applicantQuestions.expectQuestionAnsweredOnReviewPage(
          'List the dates of your appointments.',
          '01/15/2020',
        )
      })
    })

    test('blocks submit after the feature flag is turned on until the initial question is answered for entities entered with the flag off', async ({
      page,
      adminPrograms,
      applicantQuestions,
    }) => {
      const programName = 'Enumerator flag turned on before submit program'
      const blockForm = page.locator('#cf-block-form')

      await test.step('Publish a program whose enumerator has a name initial question', async () => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)
        await addRepeatedSetBlocks(page)
        await fillAndSubmitEnumeratorQuestionForm(page, {
          initialQuestion: SAMPLE_QUESTIONS.name,
        })
        await adminPrograms.publishProgram(programName)
        await logout(page)
      })

      await test.step('Turn the feature flag off and answer with the legacy input', async () => {
        await disableFeatureFlag(page, 'enumerator_improvements_enabled')
        await applicantQuestions.applyProgram(programName)
        await addRepeatedEntity(page, 'Pets', 'Bugs')
        await applicantQuestions.clickContinue()
        await applicantQuestions.expectReviewPage()
      })

      await test.step('Turn the feature flag on and verify submit is blocked', async () => {
        await enableFeatureFlag(page, 'enumerator_improvements_enabled')
        // The review page was rendered with the flag off, so it still offers to submit.
        await applicantQuestions.submitFromReviewPage()
        await validateToastMessage(
          page,
          "Error: There's been an update to the application",
        )
        await applicantQuestions.expectReviewPage()
      })

      await test.step('Continue the application and verify it returns to the enumerator screen', async () => {
        await applicantQuestions.gotoApplicantHomePage()
        await applicantQuestions.applyProgram(
          programName,
          /* showProgramOverviewPage= */ false,
        )
        // The initial question is now displayed and needs an answer.
        await expect(
          blockForm.getByRole('textbox', {name: 'First name'}),
        ).toHaveCount(1)
        await expect(
          blockForm.getByRole('textbox', {name: 'First name'}),
        ).toHaveValue('')
      })

      await test.step('Answer the initial question and submit', async () => {
        await blockForm.getByRole('textbox', {name: 'First name'}).fill('Bugs')
        await blockForm.getByRole('textbox', {name: 'Last name'}).fill('Bunny')
        await applicantQuestions.clickContinue()
        await applicantQuestions.submitFromReviewPage()
        await applicantQuestions.expectConfirmationPage()
      })
    })

    // TODO(#14327): The legacy applicant flow below drives the enumerator via the
    // entity-name input and submits the block, which fails path validation now that
    // the enumerator has an initial question. Re-enable this block once the
    // applicant-side flow supports submitting enumerators with an initial question.
    test.describe.skip('legacy flow', () => {
      const programName = 'Enumerator test program'
      const repeatedQuestionName = 'enumerator-ete-repeated-name'
      const nestedRepeatedQuestionName = 'enumerator-ete-repeated-jobs-income'

      test.beforeEach(async ({page, adminPrograms, adminQuestions}) => {
        await loginAsAdmin(page)
        await adminPrograms.addProgram(programName)
        await adminPrograms.gotoEditDraftProgramPage(programName)

        await test.step('Add a new repeated set', async () => {
          await addRepeatedSetBlocks(page)
        })

        await fillAndSubmitEnumeratorQuestionForm(page, {
          maxEntities: 4,
          initialQuestion: SAMPLE_QUESTIONS.number,
        })

        await adminQuestions.addNameQuestion({
          questionName: repeatedQuestionName,
          description: 'desc',
          questionText: 'Name for $this',
          helpText: 'full name for $this',
          enumeratorName: 'pet enumerator',
        })

        await adminPrograms.gotoEditDraftProgramPage(programName)

        await navigateToRepeatedScreen(page, /* screenNumber= */ 3)

        await test.step('Add repeated name question to the repeated screen', async () => {
          await adminPrograms.addQuestionFromQuestionBank(repeatedQuestionName)
        })

        await test.step('Create nested repeated set from repeated screen', async () => {
          const blockPanel = page.getByTestId('block-panel-edit')
          await blockPanel
            .getByRole('button', {name: 'Add nested list set'})
            .click()

          await fillAndSubmitEnumeratorQuestionForm(page, {
            listedEntity: 'Jobs',
            questionText: 'List jobs for $this',
            adminId: 'jobs enumerator',
            initialQuestion: SAMPLE_QUESTIONS.number,
          })
        })

        await test.step('Add nested repeated number question (income) under jobs', async () => {
          await adminQuestions.addNumberQuestion({
            questionName: nestedRepeatedQuestionName,
            description: 'desc',
            questionText: "Income for $this.parent's job at $this",
            helpText: 'Monthly income at $this',
            enumeratorName: 'jobs enumerator',
          })

          await adminPrograms.gotoEditDraftProgramPage(programName)
          await navigateToRepeatedScreen(page, /* screenNumber= */ 5)
          await adminPrograms.addQuestionFromQuestionBank(
            nestedRepeatedQuestionName,
          )
        })

        await test.step('Publish the program', async () => {
          await adminPrograms.publishProgram(programName)
        })

        await logout(page)
      })

      test('applicant can navigate to previous blocks', async ({
        page,
        applicantQuestions,
      }) => {
        await applicantQuestions.applyProgram(programName)

        await test.step('Add two pets and continue', async () => {
          await addRepeatedEntity(page, 'Pets', 'Bugs')
          await addRepeatedEntity(page, 'Pets', 'Daffy')
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer Bugs's name and continue", async () => {
          await applicantQuestions.answerNameQuestion('Bugs', 'Bunny')
          await applicantQuestions.clickContinue()
        })

        await test.step('Add a job for Bugs and continue', async () => {
          await addRepeatedEntity(page, 'Jobs', 'Cartoon Character')
          await applicantQuestions.clickContinue()
        })

        await test.step("Answer income for Bugs's job and continue", async () => {
          await applicantQuestions.answerNumberQuestion('100')
          await applicantQuestions.clickContinue()
        })

        await test.step('Click back: income question retains its value', async () => {
          await applicantQuestions.clickBack()
          await applicantQuestions.checkNumberQuestionValue('100')
        })

        await test.step('Click back: Jobs enumerator retains its entry', async () => {
          await applicantQuestions.clickBack()
          await expect(entityNameInput(page, 'Jobs', 1)).toHaveValue(
            'Cartoon Character',
          )
        })

        await test.step("Click back: Bugs's name question retains its value", async () => {
          await applicantQuestions.clickBack()
          await applicantQuestions.checkNameQuestionValue('Bugs', 'Bunny')
        })

        await test.step('Click back: Pets enumerator retains its entries', async () => {
          await applicantQuestions.clickBack()
          await expect(entityNameInput(page, 'Pets', 1)).toHaveValue('Bugs')
          await expect(entityNameInput(page, 'Pets', 2)).toHaveValue('Daffy')
        })
      })
    })
  })

  // Returns the textbox locator for the applicant-facing enumerator entity
  // input at the given 1-based index, keyed off the entity-type label (e.g.
  // "Pets name #1").
  function entityNameInput(page: Page, entityType: string, index: number) {
    return page.getByRole('textbox', {name: `${entityType} name #${index}`})
  }

  // Flag-on equivalent of applicantQuestions.addEnumeratorAnswer. Clicks the
  // "Add {entityType}" button, then fills the freshly-cloned input via
  // entityNameInput (auto-computing its 1-based index from the count of
  // currently visible entity inputs).
  async function addRepeatedEntity(
    page: Page,
    entityType: string,
    entityName: string,
  ) {
    // Substring name match excludes the hidden template (whose label is just
    // "{entityType} name", with no "#N" suffix).
    const visibleInputs = page.getByRole('textbox', {
      name: `${entityType} name #`,
    })
    const newIndex = (await visibleInputs.count()) + 1
    await page.getByRole('button', {name: `Add ${entityType}`}).click()
    await entityNameInput(page, entityType, newIndex).fill(entityName)
  }

  // Checks that exactly these radio options are selected across the visible rows.
  async function expectSelectedRadioOptions(page: Page, options: string[]) {
    const blockForm = page.locator('#cf-block-form')
    await expect(blockForm.getByRole('radio', {checked: true})).toHaveCount(
      options.length,
    )
    for (const option of options) {
      await expect(
        blockForm.getByRole('radio', {name: option, checked: true}),
      ).toHaveCount(1)
    }
  }

  // Saves the list page, which is the program's only screen, and opens it again from review.
  async function saveAndReopenListPage(
    page: Page,
    applicantQuestions: ApplicantQuestions,
  ) {
    await applicantQuestions.clickContinue()
    await expect(page).toHaveURL(/\/review/)
    await applicantQuestions.clickEdit()
  }

  // Adds a new repeated set via the program block edit page. This creates
  // a parent enumerator block (Screen 2) plus a repeated child block (Screen 3)
  // and lands on the parent enumerator block.
  async function addRepeatedSetBlocks(page: Page) {
    await page.getByRole('button', {name: 'Add list set screen'}).click()
  }

  async function fillEnumeratorQuestionForm(
    page: Page,
    options?: {
      listedEntity?: string
      questionText?: string
      adminId?: string
      hintText?: string
      minEntities?: number
      maxEntities?: number
      initialQuestion?: string
    },
  ) {
    const blockPanel = page.getByTestId('block-panel-edit')
    const {
      listedEntity = 'Pets',
      questionText = 'List the names of your pets.',
      adminId = 'pet enumerator',
      hintText = 'Hint',
      minEntities,
      maxEntities,
      initialQuestion,
    } = options ?? {}

    await test.step('Fill out the new enumerator question form', async () => {
      const listedEntityInput = blockPanel.getByRole('textbox', {
        name: 'What is being listed?',
      })
      await expect(listedEntityInput).toHaveAttribute('aria-required', 'true')
      await listedEntityInput.fill(listedEntity)

      const questionTextInput = blockPanel.getByRole('textbox', {
        name: 'Prompt text',
      })
      await expect(questionTextInput).toHaveAttribute('aria-required', 'true')
      await questionTextInput.fill(questionText)

      const adminIdInput = blockPanel.getByRole('textbox', {
        name: 'List set admin ID',
      })
      await expect(adminIdInput).toHaveAttribute('aria-required', 'true')
      await adminIdInput.fill(adminId)

      await blockPanel.getByRole('textbox', {name: 'Hint text'}).fill(hintText)

      if (minEntities != null) {
        await blockPanel
          .getByRole('spinbutton', {name: 'Minimum list count'})
          .fill(String(minEntities))
      }

      if (maxEntities != null) {
        await blockPanel
          .getByRole('spinbutton', {name: 'Maximum list count'})
          .fill(String(maxEntities))
      }
    })

    if (initialQuestion != null) {
      await test.step(`Select "${initialQuestion}" as the initial question`, async () => {
        const initialQuestionSlot = blockPanel.locator('#initial-question-slot')
        const questionBankSidebar = page.getByRole('form', {
          name: 'Add a question',
        })
        await initialQuestionSlot
          .getByRole('button', {name: 'Add initial question'})
          .click()
        await expect(questionBankSidebar).toBeVisible()
        await pickQuestionFromBank(page, initialQuestion)
      })
    }
  }

  async function submitEnumeratorQuestionForm(page: Page) {
    const blockPanel = page.getByTestId('block-panel-edit')

    await test.step('Submit the new enumerator question form', async () => {
      await blockPanel.getByRole('button', {name: 'Create list set'}).click()
      await waitForHtmxReady(page)
    })
  }

  /**
   * Fills out the new enumerator question form and submits it. Thin wrapper around
   * {@link fillEnumeratorQuestionForm} + {@link submitEnumeratorQuestionForm}; tests that need to
   * do something between filling and submitting (e.g. selecting an initial question) should call
   * the two halves directly instead.
   */
  async function fillAndSubmitEnumeratorQuestionForm(
    page: Page,
    options?: {
      listedEntity?: string
      questionText?: string
      adminId?: string
      hintText?: string
      minEntities?: number
      maxEntities?: number
      initialQuestion?: string
    },
  ) {
    await fillEnumeratorQuestionForm(page, options)
    await submitEnumeratorQuestionForm(page)
  }

  /**
   * Clicks "Add" next to the question row in the open question bank whose admin id matches
   * `adminId`, then waits for HTMX to settle. Assumes the bank is already open. Used both
   * for picking an enumerator question (Choose-existing flow) and for picking an initial question.
   */
  async function pickQuestionFromBank(page: Page, adminId: string) {
    const questionBankSidebar = page.getByRole('form', {
      name: /^Add a (question|list set)$/,
    })

    await test.step(`Click "Add" next to "${adminId}" in the question bank`, async () => {
      await questionBankSidebar
        .locator('.cf-question-bank-element')
        .filter({hasText: adminId})
        .getByRole('button', {name: 'Add'})
        .click()
      await waitForHtmxReady(page)
    })
  }

  /**
   * Clicks "Edit" on the `enumeratorAdminId` enumerator question card, verifies the question edit
   * form shows the "What is being listed?" field with its description and the initial question's admin id,
   * then returns to the program block edit page.
   */
  async function expectInitialQuestionInEditForm(
    page: Page,
    enumeratorAdminId: string,
    initialQuestionAdminId: string,
  ) {
    await test.step(`Click "Edit" on the "${enumeratorAdminId}" enumerator question card`, async () => {
      await page
        .getByTestId('block-panel-edit')
        .getByTestId(`question-admin-name-${enumeratorAdminId}`)
        .getByRole('link', {name: 'Edit'})
        .click()
      await waitForPageJsLoad(page)
    })

    await test.step('Verify the "What is being listed?" field and its description', async () => {
      const listedEntityInput = page.getByRole('textbox', {
        name: 'What is being listed?',
      })
      await expect(listedEntityInput).toBeVisible()
      await expect(listedEntityInput).toHaveAccessibleDescription(
        'Enter the items or people an applicant lists out, such as "household member" or "income source."',
      )
    })

    await test.step(`Verify the initial question admin id is "${initialQuestionAdminId}"`, async () => {
      await expect(
        page.getByRole('heading', {name: 'Initial question', level: 3}),
      ).toBeVisible()
      await expect(
        page.getByText(`Admin id: ${initialQuestionAdminId}`, {exact: true}),
      ).toBeVisible()
      await expect(
        page.getByText(
          'Applicants use this question to add each item or person to the list set.',
        ),
      ).toBeVisible()
    })

    await test.step('Go back to the program block edit page', async () => {
      await page.goBack()
      await waitForPageJsLoad(page)
    })
  }

  /**
   * Clicks the Remove button on the initial question card for `questionAdminId`.
   */
  async function removeInitialQuestion(page: Page, questionAdminId: string) {
    const initialQuestionSlot = page
      .getByTestId('block-panel-edit')
      .locator('#initial-question-slot')

    await test.step(`Click "Remove" on the "${questionAdminId}" initial question card`, async () => {
      await initialQuestionSlot
        .getByRole('button', {
          name: `Remove the ${questionAdminId} initial question`,
        })
        .click()
      await waitForHtmxReady(page)
    })
  }

  /**
   * Verifies that the initial question slot reverts to the empty "Add initial question" state.
   */
  async function expectAddQuestionButton(page: Page, questionAdminId: string) {
    const initialQuestionSlot = page
      .getByTestId('block-panel-edit')
      .locator('#initial-question-slot')

    await test.step('Validate the initial question slot reverts to the empty "Add initial question" state', async () => {
      await expect(
        initialQuestionSlot.getByTestId(
          `question-admin-name-${questionAdminId}`,
        ),
      ).toBeHidden()
      await expect(
        initialQuestionSlot.getByRole('button', {name: 'Add initial question'}),
      ).toBeVisible()
    })
  }

  /**
   * Verifies the repeated set question list has one set of reorder buttons and they are hidden.
   */
  async function expectRepeatedSetReorderButtonsHidden(page: Page) {
    const repeatedSetPanel = page.locator('#repeated-set-question-section')

    await test.step('Validate the repeated set hides its move up and move down buttons', async () => {
      const moveUpButton = repeatedSetPanel.getByLabel('move up')
      const moveDownButton = repeatedSetPanel.getByLabel('move down')
      await expect(moveUpButton).toHaveCount(1)
      await expect(moveUpButton).toBeHidden()
      await expect(moveDownButton).toHaveCount(1)
      await expect(moveDownButton).toBeHidden()
    })
  }

  async function expectCurrentBlockTitle(
    isRepeatedBlock: boolean,
    blockPanel: Locator,
    expectedScreenNumber: number,
  ) {
    await expect(
      blockPanel.getByText(`Screen ${expectedScreenNumber}`, {
        exact: true,
      }),
    ).toBeVisible()
  }

  async function navigateToRepeatedScreen(page: Page, screenNumber: number) {
    await test.step('Navigate to repeated screen', async () => {
      await page
        .getByRole('link', {
          name: `Screen ${screenNumber}`,
        })
        .click()
    })
  }
})
