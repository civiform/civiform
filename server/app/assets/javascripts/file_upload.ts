import {
  focusFileStatusAfterSwap,
  hideError,
  isFileTooLarge,
  showError,
  canUploadMoreFiles,
  maybeHideFileLimitError,
  hasUploadInProgress,
  markUploadFinished,
  markUploadStarted,
  maybeShowFileLimitError,
  resetUswdsFileInput,
  syncServerErrorState,
} from '@/file_upload_util'
import {HtmxAfterRequestEvent} from '@/types/htmx'
import htmx from 'htmx.org'

// Shows the question's "Uploading…" badge on the question container during upload
const CF_FILE_UPLOADING_CLASS = 'cf-file-uploading'
// Disables nav and all .cf-disable-when-uploading elements
const CF_FILE_UPLOAD_IN_PROGRESS_CLASS = 'cf-file-upload-in-progress'
const CF_FILE_UPLOAD_CONTAINER_SELECTOR = '[data-cf-file-upload-container]'
const FILE_UPLOAD_HTMX_FAILURE = '[data-fileupload-error="request-failed"]'
const FILE_LIMIT_REACHED_ERROR_SELECTOR =
  '[data-fileupload-error="file-limit-reached"]'
const FILE_INPUT_SELECTOR = 'input[type=file]'
// How long an upload can go without sending a byte or getting a response before we give up on it.
// htmx has no request timeout by default and a plain timeout would also cut off a slow but working
// upload of a large file, so this is a limit on silence, not on the total time.
export const UPLOAD_STALL_TIMEOUT_MS = 60_000

// Track the number of file uploads in progress to prevent navigating away
let fileUploadsInProgress = 0

export const init = () => {
  if (!document.querySelector(CF_FILE_UPLOAD_CONTAINER_SELECTOR)) {
    return
  }

  window.addEventListener('beforeunload', (e: BeforeUnloadEvent) => {
    if (fileUploadsInProgress > 0) {
      e.preventDefault()
      // Deprecated in favor of preventDefault() but included for legacy browser support
      e.returnValue = true
    }
  })

  // htmx adds every field of the enclosing form to a non-GET request, so with more than one
  // file upload question on a screen each request would carry every question's file and the
  // server would handle the first one. Send only the file chosen in the question that triggered
  // the request.
  document.body.addEventListener('htmx:configRequest', (event) => {
    const fileInput = event.detail.elt
    if (!isCfFileUploadInput(fileInput)) {
      return
    }

    const formData = event.detail.formData
    formData.delete(fileInput.name)
    for (const file of Array.from(fileInput.files ?? [])) {
      formData.append(fileInput.name, file)
    }
  })

  document.body.addEventListener('htmx:beforeRequest', (event) => {
    const fileInput = event.detail.elt
    if (!isCfFileUploadInput(fileInput)) {
      return
    }
    const fileUploadContainer = fileInput.closest(
      CF_FILE_UPLOAD_CONTAINER_SELECTOR,
    )

    // We validate both on the beforeRequest and onchange so that we block the request
    // to the server if the client invalidates the upload
    if (!validateFileUploadQuestion(fileInput)) {
      maybeShowFileLimitError(
        fileUploadContainer as HTMLElement,
        fileInput,
        fileUploadContainer?.querySelector<HTMLElement>(
          FILE_LIMIT_REACHED_ERROR_SELECTOR,
        ) as HTMLElement,
        replacementInputProcessor(fileUploadContainer as HTMLElement),
      )
      event.preventDefault()
      return
    }

    if (fileUploadContainer) {
      hideError(
        fileUploadContainer.querySelector<HTMLElement>(
          FILE_UPLOAD_HTMX_FAILURE,
        ),
        fileInput,
      )
      fileUploadContainer.classList.add(CF_FILE_UPLOADING_CLASS)
    }

    watchForStalledUpload(event.detail.xhr)
    if (fileUploadContainer) {
      markUploadStarted(fileUploadContainer as HTMLElement)
    }
    fileUploadsInProgress++
    document.body.classList.add(CF_FILE_UPLOAD_IN_PROGRESS_CLASS)
    toggleDisabledState()
  })

  document.body.addEventListener('htmx:afterRequest', (event) => {
    if (!isCfFileUploadInput(event.detail.elt)) {
      return
    }

    const fileUploadContainer = event.detail.elt.closest(
      CF_FILE_UPLOAD_CONTAINER_SELECTOR,
    )

    if (fileUploadContainer) {
      markUploadFinished(fileUploadContainer as HTMLElement)
    }
    fileUploadsInProgress--
    if (fileUploadsInProgress <= 0) {
      fileUploadsInProgress = 0
      document.body.classList.remove(CF_FILE_UPLOAD_IN_PROGRESS_CLASS)
    }
    if (fileUploadContainer) {
      fileUploadContainer.classList.remove(CF_FILE_UPLOADING_CLASS)
    }
    toggleDisabledState()
    if (event.detail.successful) {
      if (fileUploadContainer) {
        hideError(
          fileUploadContainer.querySelector<HTMLElement>(
            FILE_UPLOAD_HTMX_FAILURE,
          ),
          event.detail.elt,
        )
      }
      resetFileInput(event)
    } else if (fileUploadContainer && !event.detail.successful) {
      showError(
        fileUploadContainer.querySelector<HTMLElement>(
          FILE_UPLOAD_HTMX_FAILURE,
        ),
        event.detail.elt,
      )
    }
  })

  document.body.addEventListener('htmx:afterSwap', (event) => {
    toggleDisabledState()
    const fileUploadContainer = event.detail.elt.closest(
      CF_FILE_UPLOAD_CONTAINER_SELECTOR,
    ) as HTMLElement

    if (fileUploadContainer) {
      const fileInput = fileUploadContainer.querySelector<HTMLInputElement>(
        FILE_INPUT_SELECTOR,
      ) as HTMLInputElement
      const fileLimitReachedErrorContainer =
        fileUploadContainer.querySelector<HTMLElement>(
          FILE_LIMIT_REACHED_ERROR_SELECTOR,
        ) as HTMLElement

      maybeHideFileLimitError(
        fileUploadContainer,
        fileInput,
        fileLimitReachedErrorContainer,
      )
      syncServerErrorState(fileUploadContainer, fileInput)
      focusFileStatusAfterSwap(fileUploadContainer, fileInput)
    }
  })

  document.body.addEventListener('change', (event) => {
    if (isCfFileUploadInput(event.target)) {
      validateFileUploadQuestion(event.target)
    }
  })
}

/**
 * Validates the file upload question, showing an error if no file has been uploaded
 * and hiding the error otherwise.
 *
 * @returns true if a file was uploaded and false otherwise.
 */
const validateFileUploadQuestion = (fileInput: HTMLInputElement): boolean => {
  if (!fileInput || fileInput.type !== 'file') return false
  const fileUploadContainer = fileInput.closest(
    CF_FILE_UPLOAD_CONTAINER_SELECTOR,
  ) as HTMLElement
  if (!fileUploadContainer) return false

  const isFileUploaded = fileInput.value !== ''
  const canUploadMore = canUploadMoreFiles(fileUploadContainer)
  const fileNotSelectedErrorDiv =
    fileUploadContainer.querySelector<HTMLElement>(
      '[data-fileupload-error="required"]',
    )
  if (!isFileUploaded && canUploadMore) {
    showError(fileNotSelectedErrorDiv, fileInput)
  } else {
    hideError(fileNotSelectedErrorDiv, fileInput)
  }

  const isFileTooLargeResult = isFileTooLarge(fileInput)
  const fileTooLargeErrorDiv = fileUploadContainer.querySelector<HTMLElement>(
    '[data-fileupload-error="too-large"]',
  )

  if (isFileTooLargeResult) {
    showError(fileTooLargeErrorDiv, fileInput)
  } else {
    hideError(fileTooLargeErrorDiv, fileInput)
  }

  const isValid = isFileUploaded && !isFileTooLargeResult && canUploadMore
  if (isValid) {
    fileUploadContainer
      .querySelectorAll<HTMLElement>('.cf-question-error-message')
      .forEach((el) => (el.hidden = true))
    hideError(
      fileUploadContainer.querySelector<HTMLElement>(FILE_UPLOAD_HTMX_FAILURE),
      fileInput,
    )
  }
  // A valid file upload question is one that has an uploaded file that isn't too large.
  return isValid
}

/**
 * Starts watching an upload, and aborts it later if nothing moves for UPLOAD_STALL_TIMEOUT_MS.
 * Nothing is aborted when this is called. The abort ends the htmx request with a failure, so the
 * "couldn't upload your file" error shows and the screen's buttons come back, the same as for any
 * other failed upload.
 */
const watchForStalledUpload = (xhr: XMLHttpRequest) => {
  let timer: ReturnType<typeof setTimeout>
  const restartTimer = () => {
    clearTimeout(timer)
    timer = setTimeout(() => xhr.abort(), UPLOAD_STALL_TIMEOUT_MS)
  }
  restartTimer()
  xhr.upload.addEventListener('progress', restartTimer)
  xhr.addEventListener('loadend', () => clearTimeout(timer))
}

const isCfFileUploadInput = (
  elt: EventTarget | null,
): elt is HTMLInputElement =>
  elt instanceof HTMLInputElement && elt.type === 'file'

const toggleDisabledState = () => {
  const elements = document.querySelectorAll('.cf-disable-when-uploading')
  elements.forEach((element) => {
    if (fileUploadsInProgress > 0) {
      element.setAttribute('disabled', '')
      element.setAttribute('aria-disabled', 'true')
    } else {
      element.removeAttribute('disabled')
      element.removeAttribute('aria-disabled')
    }
  })
}

const resetFileInput = (event: HtmxAfterRequestEvent) => {
  const fileUploadContainer = event.detail.elt.closest(
    CF_FILE_UPLOAD_CONTAINER_SELECTOR,
  ) as HTMLElement
  if (!fileUploadContainer) return

  resetUswdsFileInput(
    fileUploadContainer,
    replacementInputProcessor(fileUploadContainer),
  )
}

/**
 * What to do with an input that replaces the file input, or nothing while an upload from this
 * question may still be running. Uploads in other questions don't matter, because they don't use
 * this input. See resetUswdsFileInput.
 */
const replacementInputProcessor = (fileUploadContainer: HTMLElement) =>
  hasUploadInProgress(fileUploadContainer)
    ? undefined
    : (input: HTMLInputElement) => htmx.process(input)
