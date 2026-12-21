/** The preview controller is responsible for updating question preview text in the question builder. */
import {
  YesNoOptionAdminId,
  YesNoOptionValue,
} from '@/admin_yes_no_question_option'
import {
  assertNotNull,
  formatText,
  formatTextHtml,
  setElementHidden,
} from '@/util'
import DOMPurify from 'dompurify'

// This doesn't include all the possible question types, just the ones we need to
// handle specially in the preview controller.
export enum QuestionType {
  MAP = 'Map',
  YES_NO = 'Yes/No',
  RADIO_BUTTON = 'Radio Button',
  CHECKBOX = 'Checkbox',
  DROPDOWN = 'Dropdown',
}

export default class PreviewController {
  private static readonly QUESTION_TEXT_INPUT_ID = 'question-text-textarea'
  private static readonly QUESTION_HELP_TEXT_INPUT_ID =
    'question-help-text-textarea'
  private static readonly QUESTION_ENUMERATOR_INPUT_ID =
    'question-enumerator-select'
  private static readonly QUESTION_ENTITY_TYPE_INPUT_ID =
    'enumerator-question-entity-type-input'
  private static readonly QUESTION_SETTINGS_ID = 'question-settings'
  private static readonly QUESTION_ENTITY_TYPE_BUTTON_ID =
    'enumerator-field-add-button'
  private static readonly REPEATED_QUESTION_INFORMATION_ID =
    'repeated-question-information'
  private static readonly SAMPLE_QUESTION_ID = 'sample-question'

  private static readonly QUESTION_TEXT_SELECTOR = '.cf-applicant-question-text'
  private static readonly QUESTION_HELP_TEXT_SELECTOR =
    '.cf-applicant-question-help-text'
  private static readonly QUESTION_IMAGE_DESCRIPTION_INPUT_ID =
    'questionImageDescription'
  private static readonly QUESTION_IMAGE_SELECTOR = '.cf-question-image'
  private static readonly QUESTION_ENTITY_NAME_INPUT_SELECTOR =
    '.cf-entity-name-input'
  private static readonly QUESTION_ENTITY_DELETE_BUTTON_SELECTOR =
    '.cf-enumerator-delete-button'
  private static readonly QUESTION_MULTI_OPTION_SELECTOR =
    '.cf-multi-option-question-option'
  private static readonly QUESTION_MULTI_OPTION_INPUT_FIELD_SELECTOR =
    '.cf-multi-option-input'
  private static readonly QUESTION_MULTI_OPTION_VALUE_CLASS =
    'cf-multi-option-value'
  private static readonly QUESTION_MAP_FILTER_DISPLAY_NAME_INPUT_SELECTOR =
    '.cf-display-name-input'
  private static readonly QUESTION_MAP_FILTER_FIELDSET_SELECTOR =
    '.cf-map-question-filter-fieldset'
  private static readonly QUESTION_MAP_FILTER_SELECTOR =
    '.cf-map-question-filter'
  private static readonly QUESTION_MAP_FILTERS_CONTAINER_SELECTOR =
    '.cf-map-question-filters-container'

  // These are defined in {@link ApplicantQuestionRendererFactory}.
  private static readonly DEFAULT_QUESTION_TEXT = 'Sample question text'
  private static readonly DEFAULT_ENTITY_TYPE = 'Sample repeated entity type'
  private static readonly DEFAULT_OPTION_TEXT = 'Sample question option'

  // This regex is used to match $this and $this.parent (etc) strings so we can
  // highlight them in the question preview.
  private static readonly THIS_REGEX = /(\$this(?:\.parent)*)/g

  constructor() {
    PreviewController.updateListeners()
  }

  /** Safe to call multiple times */
  public static updateListeners() {
    const textInput = document.getElementById(
      PreviewController.QUESTION_TEXT_INPUT_ID,
    ) as HTMLInputElement | null
    if (textInput) {
      textInput.addEventListener(
        'input',
        () => {
          PreviewController.updateFromNewQuestionText(textInput.value)
        },
        false,
      )
      PreviewController.updateFromNewQuestionText(textInput.value)
    }
    const helpTextInput = document.getElementById(
      PreviewController.QUESTION_HELP_TEXT_INPUT_ID,
    ) as HTMLInputElement | null
    if (helpTextInput) {
      helpTextInput.addEventListener(
        'input',
        () => {
          PreviewController.updateFromNewQuestionHelpText(helpTextInput.value)
        },
        false,
      )
      PreviewController.updateFromNewQuestionHelpText(helpTextInput.value)
    }
    const enumeratorSelector = document.getElementById(
      PreviewController.QUESTION_ENUMERATOR_INPUT_ID,
    ) as HTMLInputElement | null
    if (enumeratorSelector) {
      enumeratorSelector.addEventListener(
        'input',
        () => {
          PreviewController.updateFromNewEnumeratorSelector(
            enumeratorSelector.value,
          )
        },
        false,
      )
      PreviewController.updateFromNewEnumeratorSelector(
        enumeratorSelector.value,
      )
    }
    const entityTypeInput = document.getElementById(
      PreviewController.QUESTION_ENTITY_TYPE_INPUT_ID,
    ) as HTMLInputElement | null
    if (entityTypeInput) {
      entityTypeInput.addEventListener(
        'input',
        () => {
          PreviewController.updateFromNewEntityType(entityTypeInput.value)
        },
        false,
      )
      PreviewController.updateFromNewEntityType(entityTypeInput.value)
    }

    const imageDescriptionInput = document.getElementById(
      PreviewController.QUESTION_IMAGE_DESCRIPTION_INPUT_ID,
    ) as HTMLInputElement | null
    if (imageDescriptionInput) {
      imageDescriptionInput.addEventListener('input', () => {
        const text = imageDescriptionInput.value.trim()
        const imageElement = document.querySelector<HTMLImageElement>(
          PreviewController.QUESTION_IMAGE_SELECTOR,
        )
        if (imageElement) {
          imageElement.alt = text
        }
      })
    }

    const questionSettings = document.getElementById(
      PreviewController.QUESTION_SETTINGS_ID,
    )
    const questionPreviewContainer = document.getElementById(
      PreviewController.SAMPLE_QUESTION_ID,
    )

    if (questionSettings && questionPreviewContainer) {
      switch (window.app?.data?.questionType) {
        case QuestionType.YES_NO: {
          PreviewController.addYesNoCheckboxListeners()
          break
        }
        case QuestionType.MAP: {
          PreviewController.addFilterObservers({
            questionSettings,
            questionPreviewContainer,
          })
          break
        }
        case QuestionType.RADIO_BUTTON:
        case QuestionType.CHECKBOX:
        case QuestionType.DROPDOWN:
          PreviewController.addOptionObservers({
            questionSettings,
            questionPreviewContainer,
          })
          break
      }
    }
  }

  private static addOptionObservers({
    questionSettings,
    questionPreviewContainer,
  }: {
    questionSettings: HTMLElement
    questionPreviewContainer: HTMLElement
  }) {
    const firstPreviewOption = questionPreviewContainer.querySelector(
      PreviewController.QUESTION_MULTI_OPTION_SELECTOR,
    )
    if (!firstPreviewOption) {
      return
    }
    // In some cases, the element containing options is distinct from the question settings
    // element. (e.g. <select><option>option1</option><option>option2</option></select>).
    const previewQuestionOptionContainer = firstPreviewOption.parentElement
    if (!previewQuestionOptionContainer) {
      return
    }
    // The option shown at page load is stored for easier cloning when updating based on the
    // configured questions.
    const previewOptionTemplate = firstPreviewOption.cloneNode(
      true,
    ) as HTMLElement

    const syncOptionsToPreview = () => {
      PreviewController.updateOptionsList({
        questionSettings,
        previewOptionTemplate,
        previewQuestionOptionContainer,
      })
    }

    // Update existing options based on user input
    const options = Array.from(
      questionSettings.querySelectorAll('[name="options[]"]'),
    )
    options.forEach((inputOption) => {
      inputOption.addEventListener('input', syncOptionsToPreview)
    })

    // When the user clicks "Add answer option", add an event listener to the new option
    const mutationObserver = new MutationObserver(
      (records: MutationRecord[]) => {
        syncOptionsToPreview()
        for (const record of records) {
          for (const newNode of Array.from(record.addedNodes)) {
            const newInputs = Array.from(
              (<Element>newNode).querySelectorAll('input'),
            )
            newInputs.forEach((newInput) => {
              newInput.addEventListener('input', syncOptionsToPreview)
            })
          }
        }
      },
    )
    mutationObserver.observe(questionSettings, {
      childList: true,
      subtree: true,
      characterDataOldValue: true,
    })
    syncOptionsToPreview()
  }

  private static addFilterObservers({
    questionSettings,
    questionPreviewContainer,
  }: {
    questionSettings: HTMLElement
    questionPreviewContainer: HTMLElement
  }) {
    let currentFilterCount = PreviewController.getFilterCount(questionSettings)

    const syncFiltersToPreview = () => {
      PreviewController.updateFiltersList({
        questionSettings,
        questionPreviewContainer,
      })

      // Check if filter count has changed and reattach listeners if needed
      const newFilterCount = PreviewController.getFilterCount(questionSettings)
      const filterContainer = questionPreviewContainer.querySelector(
        PreviewController.QUESTION_MAP_FILTERS_CONTAINER_SELECTOR,
      )
      if (filterContainer) {
        setElementHidden(filterContainer, newFilterCount === 0)

        if (newFilterCount === 0) {
          filterContainer.setAttribute('aria-hidden', 'true')
        } else {
          filterContainer.removeAttribute('aria-hidden')
        }
      }

      if (newFilterCount !== currentFilterCount) {
        currentFilterCount = newFilterCount
        attachFilterListeners()
      }
    }

    const attachFilterListeners = () => {
      const filterInputs =
        PreviewController.getFilterDisplayNames(questionSettings)
      filterInputs.forEach((input) => {
        input.removeEventListener('input', syncFiltersToPreview)
        input.addEventListener('input', syncFiltersToPreview)
      })
    }

    attachFilterListeners()

    const mutationObserver = new MutationObserver(() => {
      syncFiltersToPreview()
    })

    mutationObserver.observe(questionSettings, {
      childList: true,
      subtree: true,
    })

    syncFiltersToPreview()
  }

  private static addYesNoCheckboxListeners() {
    const notSureCheckbox = document.getElementById(
      YesNoOptionAdminId.NOT_SURE,
    ) as HTMLInputElement
    const maybeCheckbox = document.getElementById(
      YesNoOptionAdminId.MAYBE,
    ) as HTMLInputElement

    if (!notSureCheckbox || !maybeCheckbox) {
      return
    }

    const toggleVisibility = () => {
      const previewContainer = document.getElementById('sample-question')
      if (!previewContainer) return

      const options = previewContainer.querySelectorAll(
        '.cf-multi-option-question-option',
      )

      options.forEach((option) => {
        const radioInput = option.querySelector(
          'input[type="radio"]',
        ) as HTMLInputElement
        if (!radioInput) return

        if (radioInput.value === YesNoOptionValue.NOT_SURE) {
          ;(option as HTMLElement).style.display = notSureCheckbox.checked
            ? ''
            : 'none'
        } else if (radioInput.value === YesNoOptionValue.MAYBE) {
          ;(option as HTMLElement).style.display = maybeCheckbox.checked
            ? ''
            : 'none'
        }
      })
    }

    notSureCheckbox.addEventListener('change', toggleVisibility)
    maybeCheckbox.addEventListener('change', toggleVisibility)

    toggleVisibility()
  }

  private static updateOptionsList({
    questionSettings,
    previewQuestionOptionContainer,
    previewOptionTemplate,
  }: {
    questionSettings: HTMLElement
    previewQuestionOptionContainer: HTMLElement
    previewOptionTemplate: HTMLElement
  }) {
    // Gets the input elements from the Question Settings section
    // And maps to an array of just the values from the inputs
    const configuredOptions = Array.from(
      questionSettings.querySelectorAll(
        `${PreviewController.QUESTION_MULTI_OPTION_SELECTOR} ${PreviewController.QUESTION_MULTI_OPTION_INPUT_FIELD_SELECTOR} input`,
      ),
    ).map((el) => {
      return (el as HTMLInputElement).value
    })
    if (configuredOptions.length === 0) {
      configuredOptions.push(PreviewController.DEFAULT_OPTION_TEXT)
    }

    // Reset the option list in the preview.
    Array.from(
      previewQuestionOptionContainer.querySelectorAll(
        PreviewController.QUESTION_MULTI_OPTION_SELECTOR,
      ),
    ).forEach((previewOption) => {
      previewOption.remove()
    })

    configuredOptions.forEach((configuredOption, index) => {
      const newPreviewOption = previewOptionTemplate.cloneNode(
        true,
      ) as HTMLElement
      // Set the underlying value. In some cases, the container element for an option is the same
      // as the element containing the element value (e.g. <option>Value</option>).
      const optionText = newPreviewOption.classList.contains(
        PreviewController.QUESTION_MULTI_OPTION_VALUE_CLASS,
      )
        ? newPreviewOption
        : assertNotNull(
            newPreviewOption.querySelector<HTMLElement>(
              `.${PreviewController.QUESTION_MULTI_OPTION_VALUE_CLASS}`,
            ),
          )

      // Objects in javascript are passed by value so editing optionText.innerHTML
      // modifies newPreviewOption
      optionText.innerHTML = DOMPurify.sanitize(formatText(configuredOption), {
        ADD_ATTR: ['target'],
      })

      // A cloned option keeps the template's input id and label for attribute.
      // Assign this option a unique id and point its label at that id, so the
      // label is associated with this option's input. Dropdown options have no
      // input or label, so they skip this step.
      const optionInput =
        newPreviewOption.querySelector<HTMLInputElement>('input')
      const optionLabel = newPreviewOption.querySelector('label')
      if (optionInput && optionLabel) {
        const uniqueId = `preview-multi-option-${index}`
        optionInput.id = uniqueId
        optionLabel.htmlFor = uniqueId
      }

      previewQuestionOptionContainer.appendChild(newPreviewOption)
    })
  }

  private static createFilterElement(
    displayName: string,
    index: number,
  ): HTMLElement {
    const filterId = `filter${index + 1}-preview`

    const filterDiv = document.createElement('div')
    filterDiv.className = 'grid-col flex-align-self-end cf-map-question-filter'

    const label = document.createElement('label')
    label.className = 'usa-label margin-top-1'
    label.textContent = displayName
    label.setAttribute('for', filterId)

    const select = document.createElement('select')
    select.className = 'usa-select'
    select.id = filterId

    const option = document.createElement('option')
    option.value = ''
    option.textContent = 'Select an option'
    select.appendChild(option)

    filterDiv.appendChild(label)
    filterDiv.appendChild(select)

    return filterDiv
  }

  private static updateFiltersList({
    questionSettings,
    questionPreviewContainer,
  }: {
    questionSettings: HTMLElement
    questionPreviewContainer: HTMLElement
  }) {
    const configuredFilters = PreviewController.getFilterDisplayNames(
      questionSettings,
    ).map((element) => {
      return (element as HTMLInputElement).value || 'Sample Display Name'
    })

    const mapFilterContainer = questionPreviewContainer.querySelector(
      PreviewController.QUESTION_MAP_FILTER_FIELDSET_SELECTOR,
    )
    if (!mapFilterContainer) {
      return
    }

    const existingPreviewFilters = Array.from(
      mapFilterContainer.querySelectorAll(
        PreviewController.QUESTION_MAP_FILTER_SELECTOR,
      ),
    )

    existingPreviewFilters.forEach((div) => div.remove())

    configuredFilters.forEach((displayName, index) => {
      const newFilter = PreviewController.createFilterElement(
        displayName,
        index,
      )
      mapFilterContainer.appendChild(newFilter)
    })
  }

  private static updateFromNewQuestionText(text: string) {
    text = text || PreviewController.DEFAULT_QUESTION_TEXT
    if (text.length > 0) {
      const contentElement = formatTextHtml(text)
      const paragraph = contentElement.querySelector('p')
      if (paragraph) {
        paragraph.classList.add('text-break-all')
      }

      const contentParent = document.querySelector(
        PreviewController.QUESTION_TEXT_SELECTOR,
      )
      if (contentParent) {
        contentParent.innerHTML = ''
        contentParent.appendChild(contentElement)
      }
    } else {
      PreviewController.setTextAndHighlightEnumeratorReferences(
        PreviewController.QUESTION_TEXT_SELECTOR,
        text,
      )
    }
  }

  private static updateFromNewQuestionHelpText(helpText: string) {
    if (helpText.length > 0) {
      const contentElement = formatTextHtml(helpText)
      const contentParent = document.querySelector(
        PreviewController.QUESTION_HELP_TEXT_SELECTOR,
      )
      if (contentParent) {
        contentParent.innerHTML = ''
        contentParent.appendChild(contentElement)
      }
    } else {
      PreviewController.setTextAndHighlightEnumeratorReferences(
        PreviewController.QUESTION_HELP_TEXT_SELECTOR,
        helpText,
      )
    }
  }

  private static updateFromNewEnumeratorSelector(
    enumeratorSelectorValue: string,
  ) {
    const repeatedQuestionInformation = assertNotNull(
      document.getElementById(
        PreviewController.REPEATED_QUESTION_INFORMATION_ID,
      ),
    )
    setElementHidden(
      repeatedQuestionInformation,
      enumeratorSelectorValue === '',
    )
  }

  private static updateFromNewEntityType(entityType: string) {
    entityType = entityType || PreviewController.DEFAULT_ENTITY_TYPE
    // Legacy free-text rows label their input inside .cf-entity-name-input; initial-question rows
    // use .cf-entity-index-label.
    PreviewController.setAllMatchingElements(
      `${PreviewController.QUESTION_ENTITY_NAME_INPUT_SELECTOR} label, .cf-entity-index-label`,
      entityType + ' name',
    )
    PreviewController.setTextContent(
      `#${PreviewController.QUESTION_ENTITY_TYPE_BUTTON_ID}`,
      'Add ' + entityType,
    )
    PreviewController.setAllMatchingElements(
      PreviewController.QUESTION_ENTITY_DELETE_BUTTON_SELECTOR,
      'Remove ' + entityType,
    )
  }

  /**
   * Sets the child nodes of the selected div as text or span nodes.
   * This will highlight text matching PreviewController.THIS_REGEX
   * in span nodes.
   *
   * This will only work when the selected div is only supposed to contain
   * text and has no other child nodes.
   *
   * @param {string} selector The query selector used to find the preview div
   * @param {string} text The text to parse for $this and $this.parent (etc) strings.
   */
  private static setTextAndHighlightEnumeratorReferences(
    selector: string,
    text: string,
  ) {
    if (document.querySelector(selector) === null) {
      return
    }
    const previewDiv = assertNotNull(document.querySelector(selector))
    const pieces = text.split(PreviewController.THIS_REGEX)

    previewDiv.innerHTML = ''
    pieces.forEach((piece) => {
      if (piece.match(PreviewController.THIS_REGEX)) {
        const thisSpan = document.createElement('span')
        thisSpan.classList.add('bg-warning-light')
        thisSpan.textContent = piece
        previewDiv.appendChild(thisSpan)
      } else {
        previewDiv.appendChild(document.createTextNode(piece))
      }
    })
  }

  private static setTextContent(selector: string, text: string) {
    const previewDiv = document.querySelector(selector)
    if (previewDiv) {
      previewDiv.textContent = text
    }
  }

  private static setAllMatchingElements(selector: string, text: string) {
    const matchingElements = document.querySelectorAll(selector)
    Array.from(matchingElements).forEach(function (matchingElement, index) {
      ;(<HTMLElement>matchingElement).textContent =
        text + ' #' + (index + 1).toString()
    })
  }

  private static getFilterCount = (questionSettings: HTMLElement) => {
    return questionSettings.querySelectorAll('.filter-input').length
  }

  private static getFilterDisplayNames = (questionSettings: HTMLElement) => {
    return Array.from(
      questionSettings.querySelectorAll(
        PreviewController.QUESTION_MAP_FILTER_DISPLAY_NAME_INPUT_SELECTOR,
      ),
    )
  }
}

export function init() {
  new PreviewController()
}
