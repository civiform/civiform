import {expect, it, vi} from 'vitest'
import {init} from '@/admin_application_view'

it('only requests an email when the notify checkbox is present and checked', () => {
  document.body.innerHTML = `
    <form class="cf-program-admin-status-update-form">
      <input type="hidden" name="programId" value="1" />
      <input type="hidden" name="applicationId" value="2" />
      <input type="hidden" name="currentStatus" value="" />
      <input type="hidden" name="newStatus" value="Approved" />
      <input type="checkbox" name="sendEmail" value="on" checked />
    </form>`
  init()
  const post = vi
    .spyOn(window.parent, 'postMessage')
    .mockImplementation(() => {})
  const form = document.querySelector('form')!
  const notify = form.querySelector<HTMLInputElement>('[name="sendEmail"]')!
  const submit = () =>
    form.dispatchEvent(new Event('submit', {cancelable: true}))
  try {
    submit()
    notify.checked = false
    submit()
    notify.remove()
    submit()
    expect(post.mock.calls).toMatchObject([
      [{data: {sendEmail: 'on'}}, window.location.origin],
      [{data: {sendEmail: ''}}, window.location.origin],
      [{data: {sendEmail: ''}}, window.location.origin],
    ])
  } finally {
    post.mockRestore()
  }
})
