import {beforeEach, describe, expect, it} from 'vitest'
import {
  hasUploadInProgress,
  markUploadFinished,
  markUploadStarted,
} from '@/file_upload_util'

describe('uploads in progress for each question', () => {
  let first: HTMLElement
  let second: HTMLElement

  beforeEach(() => {
    first = document.createElement('div')
    second = document.createElement('div')
  })

  it('has none before an upload starts', () => {
    expect(hasUploadInProgress(first)).toBe(false)
  })

  it('has one from when an upload starts until it finishes', () => {
    markUploadStarted(first)
    expect(hasUploadInProgress(first)).toBe(true)

    markUploadFinished(first)
    expect(hasUploadInProgress(first)).toBe(false)
  })

  it("does not count another question's upload", () => {
    markUploadStarted(first)

    expect(hasUploadInProgress(second)).toBe(false)
  })

  it('keeps a question busy until all of its uploads finish', () => {
    markUploadStarted(first)
    markUploadStarted(first)

    markUploadFinished(first)
    expect(hasUploadInProgress(first)).toBe(true)

    markUploadFinished(first)
    expect(hasUploadInProgress(first)).toBe(false)
  })

  it("finishing the other question's upload leaves this one busy", () => {
    markUploadStarted(first)
    markUploadStarted(second)

    markUploadFinished(second)

    expect(hasUploadInProgress(first)).toBe(true)
    expect(hasUploadInProgress(second)).toBe(false)
  })

  it('does not go below none when a finish has no start', () => {
    markUploadFinished(first)
    markUploadStarted(first)

    expect(hasUploadInProgress(first)).toBe(true)
  })
})
