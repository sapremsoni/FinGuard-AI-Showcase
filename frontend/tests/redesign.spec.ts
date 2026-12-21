import AxeBuilder from '@axe-core/playwright'
import { randomUUID } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'

const routes = [
  ['/dashboard', 'Financial overview'], ['/accounts', 'Financial accounts'],
  ['/categories', 'Categories'], ['/transactions', 'Transactions'],
  ['/imports', 'Statement imports'], ['/documents', 'Documents'],
  ['/budgets', 'Budgets'], ['/savings-goals', 'Savings goals'],
  ['/subscriptions', 'Recurring payments'], ['/simulator', 'Virtual banking simulator'],
  ['/fraud', 'Fraud monitoring'], ['/forecasts', 'Financial forecasting'],
  ['/assistant', 'Financial assistant'], ['/notifications', 'Notifications'],
  ['/profile', 'Your profile'], ['/security', 'Security'], ['/admin', 'Access denied'],
] as const

async function checkPage(page: Page, heading: string) {
  await expect(page.getByRole('heading', { level: 1, name: heading, exact: true })).toBeVisible()
  await expect(page.getByRole('main')).toHaveCount(1)
  await expect.poll(() => page.evaluate(() =>
    document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  expect(result.violations.map(({ id, nodes }) => ({ id, targets: nodes.map(node => node.target) })), heading).toEqual([])
}

test('public routes honor system and explicit theme, keyboard focus and reduced motion', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark', reducedMotion: 'reduce' })
  if (test.info().project.name === 'mobile') await page.setViewportSize({ width: 320, height: 720 })
  await page.goto('/')
  await expect(page.locator('html')).toHaveCSS('color-scheme', 'dark')
  await expect(page.getByRole('status')).toHaveText('All services operational')
  await page.keyboard.press('Tab')
  const skip = page.getByRole('link', { name: 'Skip to content' })
  await expect(skip).toBeFocused()
  await expect(skip).toHaveCSS('outline-width', '3px')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('main')).toBeFocused()
  expect(await page.evaluate(() => matchMedia('(prefers-reduced-motion: reduce)').matches)).toBe(true)
  await checkPage(page, 'System status')

  await page.getByLabel('Theme').selectOption('light')
  await page.reload()
  await expect(page.locator('html')).toHaveCSS('color-scheme', 'light')
  await checkPage(page, 'System status')
  if (test.info().project.name === 'mobile') await page.getByLabel('Theme').selectOption('dark')
  for (const [path, heading] of [
    ['/login', 'Sign in'], ['/register', 'Create an account'], ['/reset-password', 'Reset password'],
  ]) {
    await page.goto(path)
    await checkPage(page, heading)
  }
  expect((await page.goto('/unknown-page'))?.status()).toBe(404)
  await page.goto('/accounts')
  await expect(page).toHaveURL(/\/login$/)
})

test('protected routes fit the viewport and meet automated accessibility checks', async ({ page, request, baseURL, isMobile }) => {
  test.setTimeout(120_000)
  const credentials = { email: `redesign-${randomUUID()}@example.test`, password: 'Synthetic redesign fixture 24' }
  const registration = await request.post('/api/v1/auth/register', {
    headers: { Origin: baseURL! }, data: { ...credentials, displayName: 'Redesign fixture' },
  })
  expect(registration.status()).toBe(201)
  await page.goto('/dashboard')
  await page.getByLabel('Email').fill(credentials.email)
  await page.getByLabel('Password').fill(credentials.password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/dashboard$/)

  const menu = page.getByRole('button', { name: 'Menu', exact: true })
  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  if (isMobile) {
    await expect(menu).toHaveAttribute('aria-expanded', 'false')
    await menu.focus()
    await page.keyboard.press('Enter')
    await expect(menu).toHaveAttribute('aria-expanded', 'true')
    await page.keyboard.press('Tab')
    await expect(nav.getByRole('link', { name: 'Overview' })).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(menu).toBeFocused()
    await expect(menu).toHaveAttribute('aria-expanded', 'false')
    await page.keyboard.press('Enter')
  }
  await expect(nav.getByRole('link', { name: 'Overview' })).toHaveAttribute('aria-current', 'page')
  await expect(nav.getByRole('link', { name: 'Administration' })).toHaveCount(0)
  await page.getByLabel('Theme').selectOption(isMobile ? 'dark' : 'light')
  await checkPage(page, 'Financial overview')
  await nav.getByRole('link', { name: 'Accounts', exact: true }).click()
  await expect(page.getByRole('main')).toBeFocused()
  if (isMobile) await expect(menu).toHaveAttribute('aria-expanded', 'false')

  for (const [path, heading] of routes) {
    await page.goto(path)
    await checkPage(page, heading)
  }
  let releaseAccounts!: () => void
  const waitForAccounts = new Promise<void>(resolve => { releaseAccounts = resolve })
  await page.route('**/api/v1/accounts?includeArchived=true', async route => {
    await waitForAccounts
    await route.fulfill({ status: 503, json: { detail: 'Accounts are temporarily unavailable.' } })
  }, { times: 1 })
  await page.goto('/accounts')
  try {
    await expect(page.getByRole('status')).toHaveText('Loading accounts…')
  } finally {
    releaseAccounts()
  }
  await expect(page.getByRole('alert')).toHaveText('Accounts are temporarily unavailable.')
  await checkPage(page, 'Financial accounts')
  await page.getByRole('button', { name: 'Try again' }).click()
  await expect(page.getByText('Create an account to start recording transactions.')).toBeVisible()

  await page.goto('/analytics')
  await expect(page).toHaveURL(/\/dashboard$/)
  for (const path of ['/imports', '/documents']) {
    const response = await page.goto(`${path}/${randomUUID()}`)
    expect(response?.ok()).toBe(true)
    await expect(page.getByRole('alert')).toBeVisible()
  }
})
