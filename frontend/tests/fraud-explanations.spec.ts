import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('reviews signed fraud explanations and records feedback with and without an alert', async ({ page, request, baseURL }) => {
  const email = `explanations-${randomUUID()}@example.test`
  const password = 'explanation browser fixture password 48'
  const origin = new URL(baseURL!).origin
  const registration = await request.post('/api/v1/auth/register', {
    data: { email, password, displayName: 'Explanation browser fixture' }, headers: { Origin: origin },
  })
  expect(registration.status()).toBe(201)
  const session = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  const { accessToken } = await session.json()
  const headers = { Origin: origin, Authorization: `Bearer ${accessToken}` }
  const account = await request.post('/api/v1/accounts', { headers, data: {
    name: 'Explanation wallet', currency: 'INR', type: 'CHECKING', openingDate: '2025-01-01', openingAmount: '0.00',
  } })
  expect(account.status()).toBe(201)
  const { id: accountId } = await account.json()
  let suspiciousId = ''
  for (const day of [1, 2, 3, 4]) {
    const result = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId, postedOn: `2025-02-0${day}`, direction: 'EXPENSE',
        amount: day === 4 ? '3000.00' : '300.00', merchant: `Explanation purchase ${day}` },
    })
    expect(result.status()).toBe(201)
    if (day === 4) suspiciousId = (await result.json()).id
  }

  await page.goto('/fraud')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/fraud$/)
  const flagged = page.getByRole('article').filter({ hasText: 'Explanation purchase 4' })
  const chart = flagged.getByRole('list', { name: 'Supervised risk score feature contributions' })
  await expect(async () => {
    await flagged.getByRole('button', { name: 'Explanation and feedback' }).click()
    try {
      await expect(chart).toBeVisible({ timeout: 1200 })
    } catch (error) {
      await flagged.getByRole('button', { name: 'Hide explanation history' }).click()
      throw error
    }
  }).toPass({ timeout: 10000 })
  await expect(chart).toContainText(/[+-]\d/)
  expect(await chart.locator('.fraud-bar').evaluateAll(bars =>
    bars.some(bar => bar.getBoundingClientRect().width > 0))).toBe(true)
  await expect(flagged.getByRole('list', { name: 'Isolation Forest anomaly score feature contributions' })).toBeVisible()
  await expect(flagged.getByText('Explanation version exact-shap-v1')).toBeVisible()
  await flagged.getByRole('combobox', { name: 'Your feedback' }).selectOption('FALSE_POSITIVE')
  await flagged.getByRole('button', { name: 'Save feedback' }).click()
  await expect(flagged.getByRole('status')).toContainText('Feedback recorded · False positive')

  const sparse = page.getByRole('article').filter({ hasText: 'Explanation purchase 1' })
  await sparse.getByRole('button', { name: 'Explanation and feedback' }).click()
  await expect(sparse.getByText('Explanation unavailable.')).toBeVisible()
  await sparse.getByRole('combobox', { name: 'Your feedback' }).selectOption('MISSED_FRAUD')
  await sparse.getByRole('button', { name: 'Save feedback' }).click()
  await expect(sparse.getByRole('status')).toContainText('Feedback recorded · Missed fraud')

  const edited = await request.patch(`/api/v1/transactions/${suspiciousId}`, {
    headers: { ...headers, 'If-Match': '"0"' },
    data: { accountId, postedOn: '2025-02-04', direction: 'EXPENSE', amount: '310.00', merchant: 'Explanation purchase 4' },
  })
  expect(edited.status()).toBe(200)
  await page.getByRole('button', { name: 'Refresh assessments' }).click()
  await flagged.getByRole('button', { name: 'Explanation and feedback' }).click()
  await expect(flagged.getByRole('heading', { name: 'Revision 1 · Current' })).toBeVisible()
  await expect(flagged.getByRole('heading', { name: 'Revision 0', exact: true })).toBeVisible()
  await expect(flagged.getByText(/Feedback recorded · False positive/)).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})
