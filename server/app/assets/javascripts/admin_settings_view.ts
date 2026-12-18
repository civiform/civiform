import {addEventListenerToElements, assertNotNull} from '@/util'

/** Supports the CiviForm Admin system-wide settings page. */
class AdminSettingsController {
  private static SETTINGS_SIDE_NAV_ID = 'admin-settings-side-nav'

  constructor() {
    const sideNavEl = document.getElementById(
      AdminSettingsController.SETTINGS_SIDE_NAV_ID,
    )

    if (sideNavEl == null) {
      return
    }

    // Side nav links jump to a section; links in the "Overridden Settings"
    // section jump to a single setting.
    addEventListenerToElements(
      '#admin-settings-side-nav a, a.cf-admin-settings-jump-link',
      'click',
      (event: Event) => this.handleNavItemClicked(event),
    )
  }

  handleNavItemClicked(event: Event) {
    event.preventDefault()

    const link = event.target as HTMLAnchorElement
    const href = assertNotNull(link.href.split('#').pop())

    const targetSectionHeader = assertNotNull(
      document.getElementById(href),
      `No section header found with ID ${href}`,
    )
    const targetScrollHeight =
      window.pageYOffset +
      targetSectionHeader.getBoundingClientRect().top -
      this.getNavBottom()
    window.scrollTo(window.pageXOffset, targetScrollHeight)
  }

  getNavBottom(): number {
    return assertNotNull(document.querySelector('nav')).getBoundingClientRect()
      .bottom
  }
}

export function init() {
  new AdminSettingsController()
}
