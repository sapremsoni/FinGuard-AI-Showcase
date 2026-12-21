import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('forecasts with a chart, ranges, accuracy and an insufficient-history state', async ({ page, request, baseURL }) => {
  const email = `forecast-${randomUUID()}@example.test`
  const password = 'forecast browser fixture password 48'
  const origin = new URL(baseURL!).origin
  const registration = await request.post('/api/v1/auth/register', {
    data: { email, password, displayName: 'Forecast browser fixture' }, headers: { Origin: origin },
  })
  expect(registration.status()).toBe(201)
  const session = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  const { accessToken } = await session.json()
  const headers = { Origin: origin, Authorization: `Bearer ${accessToken}` }
  const account = await request.post('/api/v1/accounts', { headers, data: {
    name: 'Forecast wallet', currency: 'INR', type: 'CHECKING', openingDate: '2024-01-01', openingAmount: '0.00',
  } })
  expect(account.status()).toBe(201)
  const { id: accountId } = await account.json()

  await page.goto('/forecasts')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/forecasts$/)
  await page.getByLabel('First forecast month').fill('2025-01')
  await page.getByRole('button', { name: 'Generate forecast' }).click()
  await expect(page.getByText('Insufficient history', { exact: true })).toBeVisible()

  for (let month = 1; month <= 12; month++) {
    const result = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId, postedOn: `2024-${String(month).padStart(2, '0')}-05`, direction: 'EXPENSE',
        amount: '100.00', merchant: 'Monthly charge' },
    })
    expect(result.status()).toBe(201)
  }
  await page.getByRole('button', { name: 'Generate forecast' }).click()
  await expect(page.getByRole('img', { name: 'Monthly spending actuals and forecast ranges in INR' })).toBeVisible()
  await expect(page.getByRole('table', { name: 'Forecasts in INR' })).toContainText('100.00–100.00')
  await page.getByText('Historical accuracy', { exact: true }).click()
  await expect(page.getByText('5/5 (100.0%)')).toBeVisible()
  await expect(page.getByText('Monthly charge', { exact: true })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})
