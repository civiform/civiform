import {test, expect} from '../support/civiform_fixtures'
import {disableFeatureFlag, loginAsAdmin, validateScreenshot} from '../support'

test.describe('Managing system-wide settings', () => {
  test.beforeEach(async ({page}) => {
    await loginAsAdmin(page)
    await disableFeatureFlag(page, 'allow_civiform_admin_access_programs')
  })

  test('Navigates to a section via anchor link', async ({
    page,
    adminSettings,
  }) => {
    await adminSettings.gotoAdminSettings()
    await page.locator('a:has-text("Branding")').click()
    await expect(page.locator('h2#branding')).toBeInViewport()
  })

  test('Header collapses into a menu at narrow width', async ({
    page,
    adminSettings,
  }) => {
    await page.setViewportSize({width: 768, height: 720})
    await adminSettings.gotoAdminSettings()

    const navBar = page.getByRole('navigation', {name: 'Primary navigation'})
    const menuButton = page.getByRole('button', {name: 'Menu'})

    await test.step('Nav is hidden behind the menu button', async () => {
      await expect(navBar).toBeHidden()
      await expect(menuButton).toBeVisible()
      await validateScreenshot(
        page.locator('header.cf-admin-header'),
        'admin-settings-header-narrow',
      )
    })

    await test.step('Menu button opens the nav drawer', async () => {
      await menuButton.click()
      await expect(navBar).toBeVisible()
      await validateScreenshot(page, 'admin-settings-header-narrow-menu-open')
    })

    await test.step('Close button hides the nav drawer', async () => {
      await navBar.getByRole('button', {name: 'Close navigation menu'}).click()
      await expect(navBar).toBeHidden()
    })
  })

  test('Updates settings on save', async ({adminSettings}) => {
    await adminSettings.gotoAdminSettings()

    await test.step('button check', async () => {
      await adminSettings.enableSetting('ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS')
      await adminSettings.saveChanges()
      await adminSettings.expectEnabled('ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS')

      await adminSettings.disableSetting('ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS')
      await adminSettings.saveChanges()
      await adminSettings.expectDisabled('ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS')

      await adminSettings.disableSetting('ALLOW_CIVIFORM_ADMIN_ACCESS_PROGRAMS')
      await adminSettings.saveChanges(/* expectUpdated= */ false)
    })
  })

  test('Validates theme settings', async ({adminSettings}) => {
    await adminSettings.gotoAdminSettings()

    await test.step('contrast ratio not met on primary color', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY', '#19baff')
      await adminSettings.saveChanges(
        /* expectUpdated= */ false,
        /* expectError= */ true,
      )
      await adminSettings.expectColorContrastErrorVisible()
    })

    await test.step('contrast ratio met on primary color', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY', '#01587d')
      await adminSettings.saveChanges(/* expectUpdated= */ true)
    })

    await test.step('contrast ratio not met on primary dark color', async () => {
      await adminSettings.setStringSetting(
        'THEME_COLOR_PRIMARY_DARK',
        '#19baff',
      )
      await adminSettings.saveChanges(
        /* expectUpdated= */ false,
        /* expectError= */ true,
      )
      await adminSettings.expectColorContrastErrorVisible()
    })

    await test.step('contrast ratio met on primary dark color', async () => {
      await adminSettings.setStringSetting(
        'THEME_COLOR_PRIMARY_DARK',
        '#01587d',
      )
      await adminSettings.saveChanges(/* expectUpdated= */ true)
    })

    await test.step('computes validation on 3-digit hex code', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY_DARK', '#EEE')
      await adminSettings.saveChanges(
        /* expectUpdated= */ false,
        /* expectError= */ true,
      )
    })

    await test.step('can remove settings', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY', '')
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY_DARK', '')
      await adminSettings.saveChanges(
        /* expectUpdated= */ true,
        /* expectError= */ false,
      )
    })
  })
})
