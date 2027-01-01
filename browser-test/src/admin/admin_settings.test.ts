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

  test('Lists overridden settings and links to them', async ({
    page,
    adminSettings,
  }) => {
    const overriddenRow = page.getByTestId('overridden-THEME_COLOR_PRIMARY')
    const settingContainer = page.locator('#setting-THEME_COLOR_PRIMARY')

    await adminSettings.gotoAdminSettings()

    await test.step('overridden setting is listed with its values', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY', '#01587d')
      await adminSettings.saveChanges()

      await expect(overriddenRow).toContainText('#01587d')
      await expect(overriddenRow).toContainText('(empty)')
      await expect(page.getByTestId('default-THEME_COLOR_PRIMARY')).toHaveText(
        'Default: (empty)',
      )
    })

    await test.step('setting name links to the setting, clear of the header', async () => {
      await overriddenRow
        .getByRole('link', {name: 'THEME_COLOR_PRIMARY'})
        .click()
      await expect(settingContainer).toBeInViewport()

      // The legacy admin header is fixed, so the jump has to stop short of it:
      // the setting's name must be the topmost element, not the header.
      await expect(async () => {
        const nameIsUncovered = await settingContainer.evaluate((container) => {
          const name = container.querySelector('.text-bold')!
          const rect = name.getBoundingClientRect()
          const topmost = document.elementFromPoint(
            rect.left + 1,
            rect.top + rect.height / 2,
          )
          return topmost !== null && name.contains(topmost)
        })
        expect(nameIsUncovered).toBe(true)
      }).toPass()
    })

    await test.step('side nav links to the overridden section', async () => {
      await page
        .getByRole('navigation', {name: 'Settings sections'})
        .getByRole('link', {name: 'Overridden Settings'})
        .click()
      await expect(page.locator('h2#overridden-settings')).toBeInViewport()
    })

    await test.step('reverting the setting removes it from the list', async () => {
      await adminSettings.setStringSetting('THEME_COLOR_PRIMARY', '')
      await adminSettings.saveChanges()

      await expect(overriddenRow).toBeHidden()
      await expect(page.getByTestId('default-THEME_COLOR_PRIMARY')).toBeHidden()
    })
  })

  test('Header wraps at narrow width', async ({page, adminSettings}) => {
    await page.setViewportSize({width: 768, height: 720})
    await adminSettings.gotoAdminSettings()

    const navBar = page.getByRole('navigation', {name: 'Primary navigation'})
    await validateScreenshot(navBar, 'admin-settings-header-narrow')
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
