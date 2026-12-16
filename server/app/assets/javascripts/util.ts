import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

/** @fileoverview Collection of generic util functions used throughout the
 * codebase.
 */

/**
 * Adds event listener to all elements on a page that match given selector.
 * This function doesn't handle elements added dynamically after the function
 * was invoked.
 *
 * @param selector CSS selector that will be used to retrieve list of elements.
 * @param event Browser event. For example 'click'
 * @param listener Listener that will be registered on all matching elements.
 */
export function addEventListenerToElements<K extends keyof HTMLElementEventMap>(
  selector: string,
  event: K,
  listener: (ev: HTMLElementEventMap[K]) => void,
) {
  Array.from(document.querySelectorAll<HTMLElement>(selector)).forEach((el) =>
    el.addEventListener(event, listener),
  )
}

/**
 * Asserts that passed value is not null. This method is used when working with
 * various APIs that often return nullable values and often developers know
 * that value is not-null. For example using document.querySelector on elements
 * that 100% should be there. This function helps to assert that value is not
 * null or fail quickly if those expectations are false.
 *
 * See TypeScript best practices for recommendations for when to use
 * assertNotNull vs non-null operator `!`:
 * https://github.com/civiform/civiform/wiki/Development-standards#assertnotnull-vs-non-null-expression
 *
 * @param value
 * @param extraInfo Additional info to add to the error if provided value is
 *     null. In most cases it's not needed as stack trace is enough to identify
 *     the location of the error.
 */
export function assertNotNull<T>(
  value: T | null | undefined,
  extraInfo = '',
): T {
  if (value == null) {
    const extra = extraInfo !== '' ? `Extra info: ${extraInfo}` : ''
    throw new Error(`Provided value is ${String(value)}. ${extra}`)
  }
  return value
}

/**
 * Shows or hides an element with the USWDS `display-none` class.
 *
 * Hiding also adds the legacy Tailwind `hidden` class and showing removes it, so the
 * same code works on pages that still load Tailwind. There, Tailwind loads after
 * USWDS and a Tailwind display class such as `flex` would override `display-none`.
 * The `hidden` class has no styles on USWDS-only pages. Drop it once Tailwind is gone.
 */
export function setElementHidden(element: Element, hidden: boolean) {
  element.classList.toggle('display-none', hidden)
  element.classList.toggle('hidden', hidden)
}

/** Toggles {@link setElementHidden}. Returns true if the element is now hidden. */
export function toggleElementHidden(element: Element): boolean {
  const hidden = !isElementHidden(element)
  setElementHidden(element, hidden)
  return hidden
}

/** True if the element carries the USWDS `display-none` or legacy Tailwind `hidden` class. */
export function isElementHidden(element: Element): boolean {
  return (
    element.classList.contains('display-none') ||
    element.classList.contains('hidden')
  )
}

// Setup for formatText function
const parser = new DOMParser()
const md = new MarkdownIt({
  html: true,
  linkify: true,
  breaks: true,
})
// linkify-it v6 (via markdown-it v15) disabled fuzzyLink by default. Re-enable it
// so bare domains like www.example.com keep auto-linking in admin-authored text.
md.linkify.set({fuzzyLink: true})

/**
 * Parses text with markdown into HTML with some additional styles applied
 *
 * @param {string} text The text to parse into HTML.
 */
export function formatTextHtml(text: string): DocumentFragment {
  const parsedHtml = formatText(text)
  const html = parser.parseFromString(parsedHtml, 'text/html')

  const fragment = document.createDocumentFragment()
  fragment.append(...html.body.childNodes)
  return fragment
}

export function formatText(text: string): string {
  // Preserve line breaks before parsing the text
  const textArray = text.split('\n')
  for (let i = 0; i < textArray.length; i++) {
    if (!textArray[i]) {
      textArray[i] = '\n'
    }
  }
  // the non-breaking space character (&nbsp;) is required for the markdown parser to respect blank lines
  text = textArray.join('&nbsp;\n')

  let parsedHtml = md.render(text)
  // Format lists
  parsedHtml = parsedHtml.split('<ul>').join('<ul class="usa-list margin-r-4">')
  parsedHtml = parsedHtml.split('<ol>').join('<ol class="usa-list margin-r-4">')
  // Format links
  parsedHtml = parsedHtml
    .split('href')
    .join(
      'class="text-blue-600 hover:text-blue-500 underline" target="_blank" href',
    )
  // Change h1 to h2 (per accessibility standards, there should only ever be one H1 per page)
  parsedHtml = parsedHtml.split('<h1>').join('<h2>')
  parsedHtml = parsedHtml.split('</h1>').join('</h2>')
  return DOMPurify.sanitize(parsedHtml, {ADD_ATTR: ['target']})
}
