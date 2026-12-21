import { followNavigation } from './navigation'
import { randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { expect, test } from '@playwright/test'

const fixture = (name: string) => fileURLToPath(new URL(`../../tests/fixtures/${name}`, import.meta.url))

test('previews selected statement rows and reviews a real document extraction', async ({ page, request, baseURL }) => {
  const email = `statements-ui-${randomUUID()}@example.test`
  const password = 'browser statements password 61'
  const origin = new URL(baseURL!).origin
  const signedUp = await request.post('/api/v1/auth/register', {
    data: { email, password, displayName: 'Statement Browser Test' }, headers: { Origin: origin },
  })
  expect(signedUp.status()).toBe(201)
  const login = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  expect(login.status()).toBe(200)
  const { accessToken } = await login.json()
  const privateHeaders = { Authorization: `Bearer ${accessToken}` }
  const account = await request.post('/api/v1/accounts', {
    headers: privateHeaders,
    data: { name: 'Statement wallet', type: 'CHECKING', currency: 'INR', openingAmount: '25.00', openingDate: '2025-01-01' },
  })
  expect(account.status()).toBe(201)

  await page.goto('/imports')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('combobox', { name: 'Destination account' }).selectOption({ label: 'Statement wallet · INR' })
  await page.getByLabel('Statement file').setInputFiles(fixture('synthetic-statement.csv'))
  await page.getByRole('button', { name: 'Prepare preview' }).click()
  await expect(page.getByRole('heading', { name: 'Statement preview' })).toBeVisible()
  const rows = page.getByRole('table', { name: 'Statement rows' })
  await expect(rows.getByRole('row').filter({ hasText: 'Synthetic Coffee shop' })).toContainText('Food & groceries')
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download error report' }).click()
  const report = JSON.parse(await readFile((await (await download).path())!, 'utf8'))
  expect(report.rows).toHaveLength(3)

  await page.getByRole('checkbox', { name: 'Include row 3' }).uncheck()
  await page.getByRole('button', { name: 'Confirm 1 selected' }).click()
  await expect(page.getByRole('status')).toContainText('Import complete.')
  await page.getByRole('link', { name: 'View transactions' }).click()
  const ledger = page.getByRole('table', { name: 'Transactions' })
  await expect(ledger.getByText('Synthetic Coffee shop')).toBeVisible()
  await expect(ledger.getByText('Synthetic Payroll')).toHaveCount(0)

  await followNavigation(page, 'Documents')
  await page.getByLabel('Document file').setInputFiles(fixture('synthetic-invoice.pdf'))
  await page.getByRole('button', { name: 'Extract document' }).click()
  await expect(page.getByRole('heading', { name: 'Document extraction' })).toBeVisible()
  await expect(page.getByText('Classification matched the heading.', { exact: false })).toBeVisible()
  await page.getByText('View extracted text').click()
  await expect(page.locator('pre')).toContainText('SYNTHETIC-48')
  await page.getByRole('button', { name: 'Correct extraction' }).click()
  await page.getByLabel('Total', { exact: true }).fill('INR 17.50')
  await page.getByRole('button', { name: 'Save corrections' }).click()
  await expect(page.getByText('Corrected by you', { exact: true })).toBeVisible()
  page.once('dialog', dialog => dialog.accept())
  await page.getByRole('button', { name: 'Delete document' }).click()
  await expect(page).toHaveURL(/\/documents$/)
  await expect(page.getByText('Your extracted documents will appear here.')).toBeVisible()

  const deleted = await request.delete('/api/v1/users/me', { headers: privateHeaders, data: { password } })
  expect(deleted.status()).toBe(204)
})
