import AxeBuilder from '@axe-core/playwright'
import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('shows exact ledger analytics, charts, account scope and an empty date range', async ({ page, request, baseURL }) => {
  const email = `dashboard-${randomUUID()}@example.test`
  const password = 'browser dashboard password 62'
  const origin = new URL(baseURL!).origin
  const registration = await request.post('/api/v1/auth/register', {
    data: { email, password, displayName: 'Dashboard browser fixture' }, headers: { Origin: origin },
  })
  expect(registration.status()).toBe(201)
  const login = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  expect(login.status()).toBe(200)
  const { accessToken } = await login.json()
  const headers = { Authorization: `Bearer ${accessToken}` }
  const account = await request.post('/api/v1/accounts', {
    headers, data: { name: 'Dashboard wallet', type: 'CHECKING', currency: 'INR', openingAmount: '10.00', openingDate: '2025-01-01' },
  })
  const reserve = await request.post('/api/v1/accounts', {
    headers, data: { name: 'Dashboard reserve', type: 'SAVINGS', currency: 'INR', openingAmount: '50.00', openingDate: '2025-01-01' },
  })
  expect(account.status()).toBe(201)
  expect(reserve.status()).toBe(201)
  const first = await account.json()
  const second = await reserve.json()
  for (const [accountId, merchant, direction, amount] of [
    [first.id, 'Fixture salary', 'INCOME', '100.00'],
    [first.id, 'Fixture coffee', 'EXPENSE', '10.25'],
    [second.id, 'Fixture train', 'EXPENSE', '5.50'],
  ]) {
    const result = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId, merchant, direction, amount, postedOn: '2025-03-08' },
    })
    expect(result.status()).toBe(201)
  }

  await page.goto('/dashboard')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Financial overview' })).toBeVisible()

  await page.getByLabel('From date').fill('2025-03-01')
  await page.getByLabel('Through date').fill('2025-03-31')
  await page.getByRole('button', { name: 'Apply filters' }).click()
  const metric = (name: string) => page.locator('.analytics-metric').filter({ hasText: name })
  await expect(metric('Total income')).toContainText('INR 100.00')
  await expect(metric('Total expenses')).toContainText('INR 15.75')
  await expect(metric('Net savings')).toContainText('INR 84.25')
  await expect(page.locator('.analytics-chart svg.recharts-surface').first()).toBeVisible()
  await expect(page.locator('.analytics-donut svg.recharts-surface').first()).toBeVisible()
  await page.getByText('Monthly totals', { exact: true }).click()
  await expect(page.getByRole('table', { name: 'Monthly income and expenses' })).toContainText('INR 15.75')
  const accessibility = await new AxeBuilder({ page }).include('.analytics-page')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  expect(accessibility.violations.map(({ id, nodes }) => ({ id, targets: nodes.map(node => node.target) }))).toEqual([])
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  const recent = page.getByRole('table', { name: 'Recent transactions' })
  await expect(recent.getByRole('rowheader', { name: /Fixture train/ })).toBeVisible()

  await page.getByRole('combobox', { name: 'Account', exact: true }).selectOption({ label: 'Dashboard wallet' })
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await expect(metric('Total expenses')).toContainText('INR 10.25')
  await expect(recent.getByRole('rowheader', { name: /Fixture train/ })).toHaveCount(0)
  await expect(page.getByText('INR 99.75', { exact: true })).toBeVisible()

  await page.getByLabel('From date').fill('2025-09-01')
  await page.getByLabel('Through date').fill('2025-09-30')
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await expect(page.getByText('No transactions in this period.', { exact: true })).toBeVisible()
  await expect(metric('Total income')).toContainText('INR 0.00')

  const deleted = await request.delete('/api/v1/users/me', { headers, data: { password } })
  expect(deleted.status()).toBe(204)
})
