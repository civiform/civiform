import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest'
import {default as uswdsFileInput} from '@uswds/uswds/js/usa-file-input'
import {resetUswdsFileInput} from '@/file_upload_util'

// These tests use the real USWDS file input, not a mock, because what they check is how its
// listeners and elements behave across resets.

const htmxProcess = vi.fn()

function setUp(): HTMLElement {
  document.body.innerHTML = `
    <div id="container">
      <input id="file" class="usa-file-input" type="file" name="file" accept=".pdf"
             hx-post="/upload" hx-trigger="change" />
    </div>`
  const container = document.getElementById('container') as HTMLElement
  // Stands in for the setup that happens when the page loads.
  uswdsFileInput.on(container)
  return container
}

function getInput(container: HTMLElement): HTMLInputElement {
  return container.querySelector('input[type=file]') as HTMLInputElement
}

// USWDS reads the file to build its preview, and finishes that after the change event. Its callback
// throws if the preview is gone by then, so wait for every read to end.
async function chooseFile(input: HTMLInputElement, name: string) {
  const file = new File(['%PDF-1.4'], name, {type: 'application/pdf'})
  Object.defineProperty(input, 'files', {value: [file], configurable: true})

  const readFile = vi.spyOn(FileReader.prototype, 'readAsDataURL')
  input.dispatchEvent(new Event('change', {bubbles: true}))
  const readers = [...readFile.mock.contexts] as FileReader[]
  readFile.mockRestore()

  expect(readers).not.toHaveLength(0)
  await Promise.all(
    readers.map(
      (reader) =>
        new Promise((resolve) => reader.addEventListener('loadend', resolve)),
    ),
  )
}

function headingCount(): number {
  return document.querySelectorAll('.usa-file-input__preview-heading').length
}

describe('resetUswdsFileInput', () => {
  beforeEach(() => {
    htmxProcess.mockClear()
  })

  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('shows one "Selected file" heading however many times it has been reset', async () => {
    const container = setUp()
    await chooseFile(getInput(container), 'a.pdf')
    expect(headingCount()).toBe(1)

    for (let reset = 1; reset <= 5; reset++) {
      resetUswdsFileInput(container, htmxProcess)
      expect(headingCount()).toBe(0)

      await chooseFile(getInput(container), 'a.pdf')
      expect(headingCount()).toBe(1)
    }
    expect(container.querySelectorAll('input[type=file]')).toHaveLength(1)
  })

  it('returns the instructions to the drop zone', async () => {
    const container = setUp()
    await chooseFile(getInput(container), 'a.pdf')
    const instructions = () =>
      container.querySelector('.usa-file-input__instructions') as HTMLElement
    expect(instructions().hasAttribute('hidden')).toBe(true)

    resetUswdsFileInput(container, htmxProcess)

    expect(instructions().hasAttribute('hidden')).toBe(false)
  })

  it('tells htmx about the new input and keeps its attributes', () => {
    const container = setUp()
    const oldInput = getInput(container)

    const newInput = resetUswdsFileInput(container, htmxProcess)

    expect(newInput).not.toBe(oldInput)
    expect(getInput(container)).toBe(newInput)
    expect(htmxProcess).toHaveBeenCalledWith(newInput)
    expect(newInput?.getAttribute('hx-post')).toBe('/upload')
    expect(newInput?.getAttribute('accept')).toBe('.pdf')
  })

  it('does not copy the classes htmx uses while it works with an element', () => {
    const container = setUp()
    getInput(container).classList.add('htmx-request', 'htmx-settling')

    const newInput = resetUswdsFileInput(container, htmxProcess)

    expect(newInput?.classList).not.toContain('htmx-request')
    expect(newInput?.classList).not.toContain('htmx-settling')
  })

  it('keeps focus on the input if it had focus', () => {
    const container = setUp()
    getInput(container).focus()

    const newInput = resetUswdsFileInput(container, htmxProcess)

    expect(document.activeElement).toBe(newInput)
  })

  it('does not take focus if the input did not have it', () => {
    const container = setUp()

    const newInput = resetUswdsFileInput(container, htmxProcess)

    expect(document.activeElement).not.toBe(newInput)
  })

  it('keeps the same input when an upload may still be running', async () => {
    const container = setUp()
    const oldInput = getInput(container)
    await chooseFile(oldInput, 'a.pdf')

    const sameInput = resetUswdsFileInput(container)

    expect(sameInput).toBe(oldInput)
    expect(htmxProcess).not.toHaveBeenCalled()
    expect(headingCount()).toBe(0)
  })

  it('sets USWDS up again even if telling htmx about the new input fails', async () => {
    const container = setUp()
    const failing = vi.fn(() => {
      throw new Error('htmx failed')
    })

    expect(() => resetUswdsFileInput(container, failing)).toThrow('htmx failed')

    await chooseFile(getInput(container), 'a.pdf')
    expect(headingCount()).toBe(1)
  })

  it('returns null when the question has no file input', () => {
    document.body.innerHTML = '<div id="container"></div>'

    expect(
      resetUswdsFileInput(document.getElementById('container') as HTMLElement),
    ).toBeNull()
  })
})
