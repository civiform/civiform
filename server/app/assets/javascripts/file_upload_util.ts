import {assertNotNull} from '@/util'
import {default as uswdsFileInput} from '@uswds/uswds/js/usa-file-input'

/** @fileoverview Collection of utility functions for working with file upload.
 * Can be used for both the admin UI and applicant UI.
 */

// This should be kept in sync with views/fileupload/FileUploadViewStrategy.FILE_LIMIT_ATTR.
const MAX_FILE_SIZE_MB_ATTR = 'data-file-limit-mb'
const CAN_UPLOAD_FILE_ATTR = 'data-can-upload-file'
// The class the server puts on a file upload question when the page loads with validation errors.
// This should be kept in sync with the class added in questiontypes/FileUploadQuestionFragment.html.
const QUESTION_ERROR_CLASS = 'cf-question-field-with-error'
// The element the server swaps its validation error messages into, and the messages inside it.
const SERVER_ERRORS_SELECTOR = '[id^="cf-fileupload-validation-errors-"]'
const SERVER_ERROR_MESSAGE_SELECTOR = `${SERVER_ERRORS_SELECTOR} .cf-question-error-message`
// The error alerts that file_upload.ts shows and hides in the browser.
const CLIENT_ERROR_SELECTOR = '[data-fileupload-error]'
// The text the server renders above the file list with the number of files uploaded.
const FILE_STATUS_SELECTOR = '[id^="cf-fileupload-sr-status-"]'
// How long to wait before moving focus, so the page title that screen readers read when the file
// dialog closes finishes first.
const FOCUS_DELAY_MS = 300

// Matches a file name with a number "-<number>" at the end. For example "file-2.png"
// Groups are: [1] The file name [2] The "-<number>" [3] - The file type, if it exists (e.g. .png), null otherwise.
const FILE_NAME_DIGIT_SUFFIX_REGEX = /(.*)(-\d*)(\..*)?$/
// Matches a file name with a file type at the end.
// Groups are [1] The file name [2] The file type.
const FILE_NAME_REGEX = /(.*)(\..*)$/

/**
 * Returns true if the file currently uploaded to `inputElement` is too large
 * and false otherwise. This will also return false if there is no file uploaded to
 * the `inputElement`.
 *
 * @param inputElement the HTMLInputElement that contains the file. Requirements:
 *   - Must be `type="file"`.
 *   - Must have an attribute with key `MAX_FILE_SIZE_MB_ATTR`. The attribute's
 *     value must be a number representing the max size in megabytes allowed by this
 *     input element.
 *
 * Note that this will only check the first file uploaded to the input element
 * because CiviForm currently only supports uploading a single file at a time.
 */
export function isFileTooLarge(inputElement: HTMLInputElement): boolean {
  if (inputElement.value == '') {
    return false
  }
  const files = inputElement.files
  if (files == null) {
    return false
  }

  const file = assertNotNull(files)[0]
  const maxFileSizeMb = parseInt(
    assertNotNull(inputElement.getAttribute(MAX_FILE_SIZE_MB_ATTR)),
  )
  // file.size is in bytes, so we need to convert the megabytes to bytes to have
  // an accurate comparison.
  const maxFileSizeBytes = maxFileSizeMb * 1024 * 1024

  return file.size > maxFileSizeBytes
}

/**
 * Returns false if the maximum number of files has been reached, true otherwise.
 * @param fileUploadContainer the container that holds the file upload elements.
 */
export function canUploadMoreFiles(fileUploadContainer: Element): boolean {
  const fileList = fileUploadContainer.querySelector(
    `[${CAN_UPLOAD_FILE_ATTR}]`,
  )
  if (!fileList) {
    return true
  }
  return fileList.getAttribute(CAN_UPLOAD_FILE_ATTR) === 'true'
}

/**
 * Returns a unique name.
 *
 * Note: This is only exported so we can test it. It should be considered private.
 *
 * @param name The name of the file which must be unique.
 * @param existingNames Array of existing names.
 * @returns unique name, based on the input name, which doesn't match any of the existing names. It does
 * this by appending a "-2", before the file type, or if a number already exists, a -"n+1".
 */
export const getUniqueName = (name: string, existingNames: string[]) => {
  while (existingNames.includes(name)) {
    const fileNameWithDigitSuffixMatch = name.match(
      FILE_NAME_DIGIT_SUFFIX_REGEX,
    )
    let numberToAppend = 2
    if (fileNameWithDigitSuffixMatch) {
      // File name already has a digit suffix. Increment that instead.
      numberToAppend =
        parseInt(fileNameWithDigitSuffixMatch[2].substring(1)) + 1
      // Put number before the file type ('.png') suffix if the file type is present ([3] is not null)
      name =
        fileNameWithDigitSuffixMatch[1] +
        '-' +
        numberToAppend +
        (fileNameWithDigitSuffixMatch[3] ?? '')
    } else {
      const fileNameWithoutDigitMatch = name.match(FILE_NAME_REGEX)
      if (fileNameWithoutDigitMatch) {
        // Put number before the file type ('.png').
        name =
          fileNameWithoutDigitMatch[1] +
          '-' +
          numberToAppend +
          fileNameWithoutDigitMatch[2]
      } else {
        // Otherwise, just add it to the end.
        name += '-' + numberToAppend
      }
    }
  }

  return name
}

/** Shows the error in the specified `errorDiv`. */
export const showError = (
  errorDiv: HTMLElement | null,
  fileInput: HTMLInputElement,
) => {
  if (errorDiv == null) {
    return
  }

  errorDiv.removeAttribute('hidden')
  errorDiv.style.display = 'block'
  fileInput.setAttribute('aria-invalid', 'true')

  const errorId = errorDiv.getAttribute('id')
  if (!errorId) {
    return
  }

  const ariaDescribedBy = fileInput.getAttribute('aria-describedby') ?? ''
  if (!ariaDescribedBy.includes(errorId)) {
    fileInput.setAttribute('aria-describedby', `${errorId} ${ariaDescribedBy}`)
  }
}

/** Hides the error in the specified `errorDiv`. */
export const hideError = (
  errorDiv: HTMLElement | null,
  fileInput: HTMLInputElement,
) => {
  if (errorDiv == null) {
    return
  }

  errorDiv.style.display = 'none'
  fileInput.removeAttribute('aria-invalid')

  const errorId = errorDiv.getAttribute('id')
  if (!errorId) {
    return
  }

  const ariaDescribedBy = fileInput.getAttribute('aria-describedby') ?? ''
  if (ariaDescribedBy.includes(errorId)) {
    const ariaDescribedByWithoutError = ariaDescribedBy.replace(errorId, '')
    fileInput.setAttribute('aria-describedby', ariaDescribedByWithoutError)
  }
}

// The number of uploads running for each file upload question, so that one question's upload is
// not mistaken for another's.
const uploadsInProgressByQuestion = new WeakMap<HTMLElement, number>()

export const markUploadStarted = (fileUploadContainer: HTMLElement) => {
  uploadsInProgressByQuestion.set(
    fileUploadContainer,
    (uploadsInProgressByQuestion.get(fileUploadContainer) ?? 0) + 1,
  )
}

export const markUploadFinished = (fileUploadContainer: HTMLElement) => {
  uploadsInProgressByQuestion.set(
    fileUploadContainer,
    Math.max(
      (uploadsInProgressByQuestion.get(fileUploadContainer) ?? 0) - 1,
      0,
    ),
  )
}

export const hasUploadInProgress = (fileUploadContainer: HTMLElement) =>
  (uploadsInProgressByQuestion.get(fileUploadContainer) ?? 0) > 0

// Classes htmx puts on an element while it is working with it. A copy of the element must not keep
// them, because nothing would remove them.
const HTMX_WORKING_CLASSES = [
  'htmx-request',
  'htmx-added',
  'htmx-settling',
  'htmx-swapping',
]

/**
 * Clears the file the USWDS file input shows and puts it back in its starting state, and returns
 * the input, which may be a new element.
 *
 * USWDS adds a change listener to the input each time it sets the input up, and its teardown does
 * not remove it. Setting the input up again only with off() and on() leaves every earlier listener
 * on the input, and each one adds its own "Selected file" heading when a file is chosen, so the
 * number of headings grows with every reset. Replacing the input with a copy drops all of its
 * listeners.
 *
 * @param processReplacementInput tells htmx about the copy so that choosing a file still starts an
 *   upload. The input is only replaced when this is given. Leave it out while an upload from this
 *   input may still be running: that upload's events refer to the old input, and a replaced input
 *   is no longer on the page for them to find the question from, so the earlier listeners are kept
 *   instead.
 */
export const resetUswdsFileInput = (
  fileUploadContainer: HTMLElement,
  processReplacementInput?: (input: HTMLInputElement) => void,
): HTMLInputElement | null => {
  const fileInput =
    fileUploadContainer.querySelector<HTMLInputElement>('input[type=file]')
  if (fileInput == null) {
    return null
  }

  // Taking the USWDS setup apart moves the input in the page, which takes focus away from it.
  const hadFocus = document.activeElement === fileInput
  fileInput.value = ''
  uswdsFileInput.off(fileUploadContainer)

  let resetInput = fileInput
  try {
    if (processReplacementInput != null) {
      resetInput = fileInput.cloneNode(true) as HTMLInputElement
      resetInput.classList.remove(...HTMX_WORKING_CLASSES)
      fileInput.replaceWith(resetInput)
      processReplacementInput(resetInput)
    }
  } finally {
    // The input must always be set up again, or the question is left without its drop zone.
    uswdsFileInput.on(fileUploadContainer)
  }
  if (hadFocus) {
    resetInput.focus()
  }
  return resetInput
}

export const maybeShowFileLimitError = (
  fileUploadContainer: HTMLElement,
  fileInput: HTMLInputElement,
  errorMessageContainer: HTMLElement,
  processReplacementInput?: (input: HTMLInputElement) => void,
) => {
  const canUploadMore = canUploadMoreFiles(fileUploadContainer)
  if (canUploadMore) {
    return
  }

  if (!errorMessageContainer.checkVisibility()) {
    showError(errorMessageContainer, fileInput)
  }

  const resetFileInput = resetUswdsFileInput(
    fileUploadContainer,
    processReplacementInput,
  )

  if (document.activeElement !== resetFileInput) {
    resetFileInput?.focus()
  }
}

export const maybeHideFileLimitError = (
  fileUploadContainer: HTMLElement,
  fileInput: HTMLInputElement,
  errorMessageContainer: HTMLElement,
) => {
  const canUploadMore = canUploadMoreFiles(fileUploadContainer)
  if (canUploadMore) {
    hideError(errorMessageContainer, fileInput)
  }
}

/**
 * Makes a question's error styling match the validation errors currently on the page.
 *
 * The server adds the error class, aria-invalid and the aria-describedby reference to its error
 * messages when it renders the page, and only if there are errors then. An upload or removal later
 * swaps the error messages in or out without touching any of them, so without this an answered
 * question keeps its red bar and stays marked invalid until the page is reloaded, and an error that
 * appears later isn't part of the input's description.
 */
export const syncServerErrorState = (
  fileUploadContainer: HTMLElement,
  fileInput: HTMLInputElement,
) => {
  const hasServerErrors =
    fileUploadContainer.querySelector(SERVER_ERROR_MESSAGE_SELECTOR) != null
  fileUploadContainer.classList.toggle(QUESTION_ERROR_CLASS, hasServerErrors)

  const serverErrorsId = fileUploadContainer
    .querySelector(SERVER_ERRORS_SELECTOR)
    ?.getAttribute('id')
  if (serverErrorsId) {
    const describedBy = (fileInput.getAttribute('aria-describedby') ?? '')
      .split(/\s+/)
      .filter((id) => id !== '' && id !== serverErrorsId)
    if (hasServerErrors) {
      describedBy.unshift(serverErrorsId)
    }
    fileInput.setAttribute('aria-describedby', describedBy.join(' '))
  }

  if (hasServerErrors) {
    fileInput.setAttribute('aria-invalid', 'true')
    return
  }

  // Leave the question marked invalid if one of the browser's own error alerts is still showing.
  const hasVisibleClientError = Array.from(
    fileUploadContainer.querySelectorAll<HTMLElement>(CLIENT_ERROR_SELECTOR),
  ).some(
    (errorDiv) =>
      !errorDiv.hasAttribute('hidden') && errorDiv.style.display !== 'none',
  )
  if (!hasVisibleClientError) {
    fileInput.removeAttribute('aria-invalid')
  }
}

/**
 * Moves focus to the file count after an upload or removal so screen readers read how many files
 * are uploaded and sighted keyboard users see where focus went. With no files uploaded there is no
 * count, so focus goes to the file input.
 *
 * Focus stays where it is if the applicant has moved on to something outside this question, such as
 * typing in another question while a large file uploads.
 */
export const focusFileStatusAfterSwap = (
  fileUploadContainer: HTMLElement,
  fileInput: HTMLInputElement,
  delayMs = FOCUS_DELAY_MS,
) => {
  setTimeout(() => {
    const status =
      fileUploadContainer.querySelector<HTMLElement>(FILE_STATUS_SELECTOR)
    const target = status ?? fileInput
    // Removing a file also removes its focused button, which leaves focus on an ancestor of the
    // question such as <body>. That does not count as moving on.
    const active = document.activeElement
    const hasMovedOn =
      active != null &&
      !fileUploadContainer.contains(active) &&
      !active.contains(fileUploadContainer)
    if (target.isConnected && !hasMovedOn) {
      target.focus()
    }
  }, delayMs)
}
