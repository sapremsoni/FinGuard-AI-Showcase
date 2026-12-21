import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('runs a synthetic transfer and shows declined scenarios in history', async ({ page, request, baseURL }) => {
  const email = `simulator-${randomUUID()}@example.test`
  const password = 'browser simulator password 58'
  const registered = await request.post('/api/v1/auth/register', {
    headers: { Origin: new URL(baseURL!).origin }, data: { email, password, displayName: 'Simulator fixture' },
  })
  expect(registered.status()).toBe(201)
  await page.goto('/simulator')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Virtual banking simulator' })).toBeVisible()

  for (const name of ['Practice wallet', 'Practice savings']) {
    await page.getByLabel('Account name').fill(name)
    await page.getByRole('button', { name: 'Create virtual account' }).click()
    await expect(page.getByLabel('Virtual balances')).toContainText(`${name} · INR 0.00`)
  }
  await page.getByLabel('Amount', { exact: true }).fill('100.00')
  await page.getByRole('button', { name: 'Run simulation' }).click()
  await expect(page.getByLabel('Virtual balances')).toContainText('Practice wallet · INR 100.00')

  await page.getByLabel('Transaction type').selectOption('TRANSFER')
  await page.getByLabel('Destination account').selectOption({ label: 'Practice savings' })
  await page.getByLabel('Amount', { exact: true }).fill('30.25')
  await page.getByRole('button', { name: 'Run simulation' }).click()
  await expect(page.getByLabel('Virtual balances')).toContainText('Practice savings · INR 30.25')
  await expect(page.getByLabel('Virtual balances')).toContainText('Practice wallet · INR 69.75')

  await page.getByLabel('Transaction type').selectOption('SUSPICIOUS_SPIKE')
  await page.getByRole('button', { name: 'Run simulation' }).click()
  const row = page.getByRole('row').filter({ hasText: 'Suspicious high-value UPI payment' })
  await expect(row).toContainText('Declined · Insufficient funds')
  await expect(page.getByText('Ledger checks passed')).toBeVisible()
  await expect(page.getByLabel('Virtual balances')).toContainText('Practice wallet · INR 69.75')
})
