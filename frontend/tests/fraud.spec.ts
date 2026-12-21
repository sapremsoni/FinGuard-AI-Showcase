import { followNavigation } from './navigation'
import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('fraud monitoring follows a transaction and keeps simulations separate', async ({ page, request, baseURL }) => {
  const email = `fraud-ui-${randomUUID()}@example.test`
  const password = 'browser fraud fixture password 81'
  const origin = new URL(baseURL!).origin
  const identity = { email, password, displayName: 'Fraud browser fixture' }
  const registered = await request.post('/api/v1/auth/register', { data: identity, headers: { Origin: origin } })
  expect(registered.status()).toBe(201)
  const login = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  const { accessToken } = await login.json()
  const headers = { Origin: origin, Authorization: `Bearer ${accessToken}` }
  const accountResponse = await request.post('/api/v1/accounts', { headers, data: {
    name: 'Review wallet', currency: 'INR', type: 'CHECKING', openingDate: '2025-01-01', openingAmount: '0.00',
  } })
  expect(accountResponse.status()).toBe(201)
  const { id: accountId } = await accountResponse.json()
  for (const day of [1, 2, 3]) {
    const result = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId, postedOn: `2025-02-0${day}`, direction: 'EXPENSE', amount: '300.00', merchant: `History ${day}` },
    })
    expect(result.status()).toBe(201)
  }

  await page.goto('/transactions')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('button', { name: 'Add transaction' }).click()
  await page.getByRole('combobox', { name: 'Account', exact: true }).selectOption({ label: 'Review wallet · INR' })
  await page.getByLabel('Merchant or description').fill('Unusual purchase')
  await page.getByLabel('Amount', { exact: true }).fill('3000.00')
  await page.getByLabel('Posting date').fill('2025-02-04')
  await page.getByRole('button', { name: 'Create transaction' }).click()
  await expect(page.getByRole('table', { name: 'Transactions' })).toContainText('Unusual purchase')

  await followNavigation(page, 'Fraud monitoring')
  await expect(page.getByText('Real-world accuracy is unverified.', { exact: false })).toBeVisible()
  const item = page.getByRole('article').filter({ hasText: 'Unusual purchase' })
  await expect(async () => {
    await page.getByRole('button', { name: 'Refresh assessments' }).click()
    await expect(item).toContainText('Review suggested', { timeout: 1200 })
  }).toPass({ timeout: 10000 })
  await expect(item).toContainText('Synthetic models and rules')
  await expect(item).toContainText('five times the account')
  await expect(page.getByRole('article').filter({ hasText: 'History 1' })).toContainText('Unable to evaluate')
  await page.getByRole('combobox', { name: 'Activity', exact: true }).selectOption('SIMULATION')
  await expect(page.getByText('No assessments for this activity.')).toBeVisible()
  await expect(item).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})
