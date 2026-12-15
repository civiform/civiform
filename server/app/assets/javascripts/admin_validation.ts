/** The validation controller provides basic client-side validation of admin form fields. */
class AdminValidationController {
  constructor() {
    document
      .getElementById('question-form')
      ?.addEventListener('submit', (event) => {
        const fields = document.querySelectorAll<HTMLInputElement>(
          '#multi-option-container .cf-multi-option-admin-input input, #multi-option-container .cf-multi-option-input input',
        )
        fields.forEach((field) => {
          // Only new admin IDs must follow the current naming rules.
          const valid =
            field.name === 'newOptionAdminNames[]'
              ? /^[0-9a-z_-]+$/.test(field.value)
              : field.value !== ''
          this.updateFieldErrorState(field, valid)
          if (!valid) event.preventDefault()
        })
      })
  }

  private updateFieldErrorState(field: HTMLInputElement, valid: boolean) {
    const group = field.closest('.usa-form-group')
    const error = group?.querySelector<HTMLElement>('.usa-error-message')
    if (!error) return

    error.hidden = valid
    group?.classList.toggle('usa-form-group--error', !valid)
    if (valid) {
      field.removeAttribute('aria-invalid')
      field.removeAttribute('aria-describedby')
    } else {
      field.setAttribute('aria-invalid', 'true')
      field.setAttribute('aria-describedby', error.id)
    }
  }
}

export function init() {
  new AdminValidationController()
}
