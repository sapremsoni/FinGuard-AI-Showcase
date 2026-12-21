import type { Page } from '@playwright/test'

export async function openNavigation(page: Page) {
  const menu = page.getByRole('button', { name: 'Menu', exact: true })
  if (await menu.isVisible() && await menu.getAttribute('aria-expanded') === 'false') {
    await menu.click()
  }
}

export async function followNavigation(page: Page, name: string) {
  await openNavigation(page)
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name, exact: true }).click()
}
