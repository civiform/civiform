import {ElementHandle, Frame, Page, Locator} from '@playwright/test'
import {expect} from './civiform_fixtures'

/**
 * Civiform attaches JS event handlers after pages load, so after any action
 * that loads a new page, browser tests should call this function to wait
 * for pages to be fully operational and ready to test.
 */
export const waitForPageJsLoad = async (page: Page | Frame | null) => {
  if (page == null) {
    throw new Error('waitForPageJsLoad received null!')
  }

  await page.waitForLoadState('load')

  // Wait for main.ts and modal.ts to signal that they're done initializing
  await page.waitForSelector('body[data-load-main="true"]')
  await page.waitForSelector('body[data-load-modal="true"]')
}

// modal.ts hides modals with the USWDS display-none class; legacy markup may
// still start out with the Tailwind hidden class.
const VISIBLE_MODAL = ':not(.hidden):not(.display-none)'

/**
 * Click on the button to trigger a modal.ts dialog and wait for it to appear.
 * @param modalId ID of the modal dialog without the leading #
 */
export const clickAndWaitForModal = async (page: Page, modalId: string) => {
  await page.click(`#${modalId}-button`)
  await page.waitForSelector(`#${modalId}${VISIBLE_MODAL}`)
}

/**
 * Waits for any modal to be displayed.
 * @deprecated prefer using {@link waitForAnyModalLocator} instead.
 */
export const waitForAnyModal = async (
  page: Page | Frame,
): Promise<ElementHandle<HTMLElement>> => {
  return (await page.waitForSelector(
    `.cf-modal${VISIBLE_MODAL}`,
  )) as unknown as ElementHandle<HTMLElement>
}

/**
 * Waits for any modal to be displayed.
 */
export const waitForAnyModalLocator = async (
  page: Page | Frame,
): Promise<Locator> => {
  const modal = page.locator(`.cf-modal${VISIBLE_MODAL}`).first()
  await modal.waitFor()
  return modal
}

/**
 * Dismisses an open modal.
 */
export const dismissModal = async (page: Page | Frame) => {
  await page.click(`.cf-modal${VISIBLE_MODAL} .cf-modal-close`)
}

/**
 * Waits for HTMX calls to be completed.
 *
 * The CSS classes in the locator are added automatically by HTMX when it beings running an action. This
 * list may not be exhaustive.
 *
 * @param timeout How long to wait, in milliseconds. Defaults to the expect timeout. Pass a longer
 *     value for requests that are slow by design, such as uploading a very large file.
 */
export const waitForHtmxReady = async (page: Page, timeout?: number) => {
  await expect(
    page.locator('.htmx-request, .htmx-settling, .htmx-swapping, .htmx-added'),
  ).toHaveCount(0, {timeout})
}
