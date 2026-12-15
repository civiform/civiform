import {expect, it} from 'vitest'
import {init} from '@/admin_validation'
import {MultiOptionQuestion} from '@/multi_option_question'

it('keeps labels and errors local to each new answer option', () => {
  document.body.innerHTML = `
    <form id="question-form">
      <div id="multi-option-container"></div>
      <button id="add-new-option" type="button">Add</button>
    </form>
    <template id="multi-option-question-answer-template">
      <div class="cf-multi-option-question-option">
        <div class="cf-multi-option-admin-input">
          <div class="usa-form-group">
            <label for="admin-id">Admin ID</label>
            <span id="error-message-admin-id" class="usa-error-message" hidden>Invalid ID</span>
            <input id="admin-id" name="newOptionAdminNames[]" />
          </div>
        </div>
      </div>
    </template>`
  new MultiOptionQuestion().init()
  init()
  const add = document.querySelector('button')!
  add.click()
  add.click()

  const form = document.querySelector('form')!
  const submit = () =>
    form.dispatchEvent(new Event('submit', {cancelable: true}))
  const [first, second] = form.querySelectorAll('input')
  expect(first.id).not.toBe(second.id)
  expect(first.labels?.[0].control).toBe(first)
  expect(second.labels?.[0].control).toBe(second)

  first.value = 'valid_id'
  second.value = 'Invalid ID'
  expect(submit()).toBe(false)
  const [firstError, secondError] =
    form.querySelectorAll<HTMLElement>('.usa-error-message')
  expect(firstError.hidden).toBe(true)
  expect(secondError.hidden).toBe(false)
  expect(
    document.getElementById(second.getAttribute('aria-describedby')!),
  ).toBe(secondError)

  second.value = 'fixed-id'
  expect(submit()).toBe(true)
  expect(secondError.hidden).toBe(true)
  expect(second.hasAttribute('aria-invalid')).toBe(false)
})
