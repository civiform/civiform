import {Page} from '@playwright/test'
import {test, expect} from './civiform_fixtures'
import {waitForHtmxReady} from './wait'

/*
 * Helpers for creating enumerator (list set) questions from the program block
 * edit page with enumerator_improvements_enabled on.
 */

// Adds a new repeated set via the program block edit page. This creates
// a parent enumerator block (Screen 2) plus a repeated child block (Screen 3)
// and lands on the parent enumerator block.
export async function addRepeatedSetBlocks(page: Page) {
  await page.getByRole('button', {name: 'Add list set screen'}).click()
}

export async function fillEnumeratorQuestionForm(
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

export async function submitEnumeratorQuestionForm(page: Page) {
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
export async function fillAndSubmitEnumeratorQuestionForm(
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
export async function pickQuestionFromBank(page: Page, adminId: string) {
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
