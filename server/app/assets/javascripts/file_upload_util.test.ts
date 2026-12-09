import {afterEach, beforeEach, describe, it, expect, vi} from 'vitest'
import {focusFileStatusAfterSwap, getUniqueName} from '@/file_upload_util'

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

describe('focusFileStatusAfterSwap', () => {
  let container: HTMLElement
  let input: HTMLInputElement

  const setUp = (withStatus: boolean) => {
    document.body.innerHTML = `
      <div id="question">
        <button id="other">Other</button>
        <input type="file" />
        ${withStatus ? '<span id="cf-fileupload-sr-status-1" tabindex="-1">1 file already uploaded.</span>' : ''}
      </div>`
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

  it('does nothing if the file input has left the page', () => {
    setUp(false)

    focusFileStatusAfterSwap(container, input, 300)
    input.remove()
    vi.advanceTimersByTime(300)

    expect(document.activeElement).toBe(document.getElementById('other'))
  })
})
