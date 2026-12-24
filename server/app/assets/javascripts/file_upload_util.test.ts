import {afterEach, beforeEach, describe, it, expect, vi} from 'vitest'
import {
  focusFileStatusAfterSwap,
  getUniqueName,
  syncServerErrorState,
} from '@/file_upload_util'

vi.mock('@uswds/uswds/js/usa-file-input', () => ({
  default: {on: vi.fn(), off: vi.fn()},
}))

describe('getUniqueName', () => {
  it('finds a unique name', () => {
    const existingNames = ['file.txt', 'file-2.txt']
    expect(getUniqueName('file.txt', existingNames)).toEqual('file-3.txt')
  })

  it('returns same name if it is already unique', () => {
    const existingNames = ['file.txt', 'file-1.txt']
    expect(getUniqueName('unique.txt', existingNames)).toEqual('unique.txt')
  })

  it('works on name without a file extension', () => {
    const existingNames = ['file']
    expect(getUniqueName('file', existingNames)).toEqual('file-2')
  })

  it('works on name with multiple file extensions ', () => {
    const existingNames = ['file.txt.jpg']
    expect(getUniqueName('file.txt.jpg', existingNames)).toEqual(
      'file.txt-2.jpg',
    )
  })

  it('works on name with digits in the middle ', () => {
    const existingNames = ['file-2-test-4.png']
    expect(getUniqueName('file-2-test-4.png', existingNames)).toEqual(
      'file-2-test-5.png',
    )
  })

  it('works on name with - and no number ', () => {
    const existingNames = ['file-test.png']
    expect(getUniqueName('file-test.png', existingNames)).toEqual(
      'file-test-2.png',
    )
  })

  it('increments existing number if uploading file with a suffix', () => {
    const existingNames = ['file.txt', 'file-4.txt']
    expect(getUniqueName('file-4.txt', existingNames)).toEqual('file-5.txt')
  })

  it('works on name without a file extension, but with an existing number ', () => {
    const existingNames = ['file', 'file-4']
    expect(getUniqueName('file-4', existingNames)).toEqual('file-5')
  })

  it('returns same name if array is empty', () => {
    expect(getUniqueName('unique.txt', [])).toEqual('unique.txt')
  })
})

describe('syncServerErrorState', () => {
  let container: HTMLElement
  let input: HTMLInputElement

  const setUp = (
    serverErrorMessage: string | null,
    clientErrorStyle: 'hidden' | 'shown' | 'hidden-by-style' = 'hidden',
    describedBy = 'question-hint',
  ) => {
    const clientErrorAttrs = {
      hidden: 'hidden',
      shown: '',
      'hidden-by-style': 'style="display: none"',
    }[clientErrorStyle]
    document.body.innerHTML = `
      <div id="question" class="cf-question-fileupload cf-question-field-with-error">
        <input type="file" aria-invalid="true" aria-describedby="${describedBy}" />
        <div id="cf-fileupload-validation-errors-1">
          ${serverErrorMessage ? `<div class="cf-question-error-message">${serverErrorMessage}</div>` : ''}
        </div>
        <div data-fileupload-error="too-large" ${clientErrorAttrs}>Too large</div>
      </div>`
    container = document.getElementById('question') as HTMLElement
    input = container.querySelector('input') as HTMLInputElement
  }

  beforeEach(() => {
    document.body.innerHTML = ''
  })

  it('removes the error class and aria-invalid once the server errors are gone', () => {
    setUp(null)

    syncServerErrorState(container, input)

    expect(container.classList).not.toContain('cf-question-field-with-error')
    expect(input.hasAttribute('aria-invalid')).toBe(false)
  })

  it('keeps the error class and aria-invalid while a server error is shown', () => {
    setUp('This question is required')

    syncServerErrorState(container, input)

    expect(container.classList).toContain('cf-question-field-with-error')
    expect(input.getAttribute('aria-invalid')).toBe('true')
  })

  it('adds the error class when a server error appears on a question without one', () => {
    setUp('This question is required')
    container.classList.remove('cf-question-field-with-error')
    input.removeAttribute('aria-invalid')

    syncServerErrorState(container, input)

    expect(container.classList).toContain('cf-question-field-with-error')
    expect(input.getAttribute('aria-invalid')).toBe('true')
  })

  it('leaves the input marked invalid while a browser error alert is showing', () => {
    setUp(null, 'shown')

    syncServerErrorState(container, input)

    expect(container.classList).not.toContain('cf-question-field-with-error')
    expect(input.getAttribute('aria-invalid')).toBe('true')
  })

  it('treats a browser error alert hidden with display none as hidden', () => {
    setUp(null, 'hidden-by-style')

    syncServerErrorState(container, input)

    expect(input.hasAttribute('aria-invalid')).toBe(false)
  })

  it('adds the server errors to aria-describedby when an error appears', () => {
    setUp('This question is required')

    syncServerErrorState(container, input)

    expect(input.getAttribute('aria-describedby')).toBe(
      'cf-fileupload-validation-errors-1 question-hint',
    )
  })

  it('does not repeat the server errors in aria-describedby', () => {
    setUp(
      'This question is required',
      'hidden',
      'cf-fileupload-validation-errors-1 question-hint',
    )

    syncServerErrorState(container, input)

    expect(input.getAttribute('aria-describedby')).toBe(
      'cf-fileupload-validation-errors-1 question-hint',
    )
  })

  it('removes the server errors from aria-describedby once they are gone', () => {
    setUp(null, 'hidden', 'cf-fileupload-validation-errors-1 question-hint')

    syncServerErrorState(container, input)

    expect(input.getAttribute('aria-describedby')).toBe('question-hint')
  })
})

describe('focusFileStatusAfterSwap', () => {
  let container: HTMLElement
  let input: HTMLInputElement

  const setUp = (withStatus: boolean) => {
    document.body.innerHTML = `
      <div id="question">
        <button id="other">Other</button>
        <input type="file" />
        ${withStatus ? '<span id="cf-fileupload-sr-status-1" tabindex="-1">1 file uploaded</span>' : ''}
      </div>
      <input id="another-question" type="text" />`
    container = document.getElementById('question') as HTMLElement
    input = container.querySelector('input') as HTMLInputElement
    document.getElementById('other')?.focus()
  }

  beforeEach(() => {
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('focuses the file status after the delay', () => {
    setUp(true)

    focusFileStatusAfterSwap(container, input, 300)

    expect(document.activeElement).not.toBe(
      document.getElementById('cf-fileupload-sr-status-1'),
    )
    vi.advanceTimersByTime(300)
    expect(document.activeElement).toBe(
      document.getElementById('cf-fileupload-sr-status-1'),
    )
  })

  it('focuses the file input when there is no file status', () => {
    setUp(false)

    focusFileStatusAfterSwap(container, input, 300)
    vi.advanceTimersByTime(300)

    expect(document.activeElement).toBe(input)
  })

  it('focuses the file status when nothing on the page has focus', () => {
    setUp(true)
    document.getElementById('other')?.remove()
    expect(document.activeElement).toBe(document.body)

    focusFileStatusAfterSwap(container, input, 300)
    vi.advanceTimersByTime(300)

    expect(document.activeElement).toBe(
      document.getElementById('cf-fileupload-sr-status-1'),
    )
  })

  it('leaves focus alone when it is in another question', () => {
    setUp(true)
    const anotherQuestion = document.getElementById('another-question')

    focusFileStatusAfterSwap(container, input, 300)
    anotherQuestion?.focus()
    vi.advanceTimersByTime(300)

    expect(document.activeElement).toBe(anotherQuestion)
  })

  it('does nothing if the file input has left the page', () => {
    setUp(false)

    focusFileStatusAfterSwap(container, input, 300)
    input.remove()
    vi.advanceTimersByTime(300)

    expect(document.activeElement).toBe(document.getElementById('other'))
  })
})
