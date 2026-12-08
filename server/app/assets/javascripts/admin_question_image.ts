import {default as uswdsFileInput} from '@uswds/uswds/js/usa-file-input'
import {hideError, isFileTooLarge, showError} from '@/file_upload_util'
import {setElementHidden} from '@/util'

const FILE_INPUT_ID = 'question-image-input'
const FILE_TOO_LARGE_MESSAGE_ATTR = 'data-file-too-large-message'
const UPLOAD_ERRORS_ID = 'question-image-file-input-errors'
const ALT_INPUT_ID = 'questionImageDescription'
const ALT_ERROR_ID = 'error-message-questionImageDescription'
const DELETE_BUTTON_ID = 'delete-question-image-button'
const EXISTING_ALERT_ID = 'existing-image-alert'

export function init() {
  const fileInput = document.getElementById(
    FILE_INPUT_ID,
  ) as HTMLInputElement | null
  const altInput = document.getElementById(
    ALT_INPUT_ID,
  ) as HTMLInputElement | null

  if (!fileInput || !altInput) return

  const errorSpan = document.getElementById(ALT_ERROR_ID)

  const deleteButton = document.getElementById(DELETE_BUTTON_ID)
  const existingAlert = document.getElementById(EXISTING_ALERT_ID)
  const formGroup = altInput.closest('.usa-form-group')
  const form = altInput.closest('form')
  let errorAnnouncementTimerId: number | null = null

  const clearUploadError = () => {
    if (errorAnnouncementTimerId !== null) {
      window.clearTimeout(errorAnnouncementTimerId)
      errorAnnouncementTimerId = null
    }
    const uploadErrors = document.getElementById(UPLOAD_ERRORS_ID)
    if (uploadErrors) {
      uploadErrors.replaceChildren()
    }
  }

  const showUploadError = (message: string) => {
    const uploadErrors = document.getElementById(UPLOAD_ERRORS_ID)
    if (!uploadErrors) return

    if (errorAnnouncementTimerId !== null) {
      window.clearTimeout(errorAnnouncementTimerId)
      errorAnnouncementTimerId = null
    }

    const renderError = () => {
      const errorDiv = document.createElement('div')
      errorDiv.className = 'usa-error-message'
      errorDiv.textContent = message
      uploadErrors.replaceChildren(errorDiv)
    }

    if (uploadErrors.textContent?.trim()) {
      // Clear first and re-insert after a short delay so screen readers
      // re-announce the live region when a second oversized file is selected.
      uploadErrors.replaceChildren()
      errorAnnouncementTimerId = window.setTimeout(() => {
        errorAnnouncementTimerId = null
        renderError()
      }, 50)
    } else {
      renderError()
    }
  }

  // Combines dropzone lock/unlock, required state, visual USWDS error toggle, and preview sync
  const syncAndValidate = (): boolean => {
    const hasAltText = altInput.value.trim().length > 0
    const hasImage =
      fileInput.getAttribute('data-has-existing-image') === 'true' ||
      fileInput.value !== ''

    // 1. File dropzone is enabled only when alt-text is present
    if (hasAltText) {
      uswdsFileInput.enable(fileInput)
    } else {
      uswdsFileInput.disable(fileInput)
    }

    // 2. Alt-text is required if an image is present
    altInput.required = hasImage
    const isValid = !hasImage || hasAltText

    if (isValid) {
      hideError(errorSpan, altInput)
      formGroup?.classList.remove('usa-form-group--error')
    } else {
      showError(errorSpan, altInput)
      formGroup?.classList.add('usa-form-group--error')
    }
    return isValid
  }

  // Resets the UI when an image is deleted
  const resetImageState = () => {
    altInput.value = ''
    fileInput.value = ''
    fileInput.setAttribute('data-has-existing-image', 'false')

    if (deleteButton) {
      setElementHidden(deleteButton, true)
    }
    if (existingAlert) {
      setElementHidden(existingAlert, true)
    }

    // Clean up previews and restore USWDS instructions
    const dropzone =
      fileInput.closest('.usa-file-input') ||
      fileInput.closest('.usa-form-group')
    if (dropzone) {
      dropzone
        .querySelectorAll(
          '.usa-file-input__preview, .usa-file-input__preview-heading, .usa-file-input__accepted-files-message',
        )
        .forEach((el) => el.remove())

      const instructions = dropzone.querySelector(
        '.usa-file-input__instructions',
      )
      if (instructions) {
        instructions.removeAttribute('hidden')
      }

      const target = dropzone.querySelector('.usa-file-input__target')
      if (target) {
        target.classList.remove('has-invalid-file')
      }
    }
    fileInput.setAttribute('aria-label', 'Drag file here or choose from folder')
    fileInput.removeAttribute('aria-invalid')
    clearUploadError()

    syncAndValidate()
  }

  // Event Listeners
  altInput.addEventListener('input', syncAndValidate)

  form?.addEventListener('submit', (e) => {
    if (!syncAndValidate()) {
      e.preventDefault()
      altInput.focus()
    }
  })

  // Checks the size in the capture phase, before USWDS builds a preview or htmx sends the
  // upload, so an oversized file is never shown as selected and never uploaded. The error
  // goes in the element the server's errors replace, so the next upload response clears it.
  document.body.addEventListener(
    'change',
    (event) => {
      const input = event.target as HTMLInputElement
      if (input.id !== FILE_INPUT_ID) {
        return
      }
      if (!isFileTooLarge(input)) {
        input.removeAttribute('aria-invalid')
        if (errorAnnouncementTimerId !== null) {
          window.clearTimeout(errorAnnouncementTimerId)
          errorAnnouncementTimerId = null
        }
        return
      }
      event.stopImmediatePropagation()
      input.value = ''
      input.setAttribute('aria-invalid', 'true')
      showUploadError(input.getAttribute(FILE_TOO_LARGE_MESSAGE_ATTR) ?? '')
      syncAndValidate()
    },
    {capture: true},
  )

  document.body.addEventListener('htmx:afterRequest', (event) => {
    const target = event.detail.elt
    const status = event.detail.xhr.status

    if (target.id === DELETE_BUTTON_ID && status === 200) {
      resetImageState()
    } else if (target.id === FILE_INPUT_ID && status === 200) {
      fileInput.setAttribute('data-has-existing-image', 'true')
      if (deleteButton) {
        setElementHidden(deleteButton, false)
      }
      syncAndValidate()
    }
  })

  // Initial state check
  syncAndValidate()
}
