import { followNavigation } from './navigation'
import { readFile } from 'node:fs/promises'
import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('records and revises an expense, reconciles the balance and keeps history', async ({ page, request, baseURL }) => {
  const email = `ledger-ui-${randomUUID()}@example.test`
  const password = 'browser ledger password 51'
  const origin = new URL(baseURL!).origin
  const registration = await request.post('/api/v1/auth/register', {
    data: { email, displayName: 'Ledger Browser Test', password },
    headers: { Origin: origin },
  })
  expect(registration.status()).toBe(201)

  await page.goto('/accounts')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Financial accounts' })).toBeVisible()

  await page.getByRole('button', { name: 'Add account' }).click()
  await page.getByLabel('Account name').fill('Travel wallet')
  await page.getByLabel('Opening amount').fill('25.00')
  await page.getByLabel('Opening date').fill('2025-01-01')
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByText('INR 25.00', { exact: true })).toBeVisible()

  await followNavigation(page, 'Categories')
  await page.getByRole('button', { name: 'Add category' }).click()
  await page.getByLabel('Category name').fill('Coffee stops')
  await page.getByRole('combobox', { name: 'Scope', exact: true }).selectOption('EXPENSE')
  await page.getByRole('button', { name: 'Create category' }).click()
  await expect(page.getByText('Coffee stops', { exact: true })).toBeVisible()

  await followNavigation(page, 'Transactions')
  await page.getByRole('button', { name: 'Add transaction' }).click()
  await page.getByRole('combobox', { name: 'Account', exact: true }).selectOption({ label: 'Travel wallet · INR' })
  await page.getByLabel('Merchant or description').fill('Station coffee')
  await page.getByLabel('Amount', { exact: true }).fill('0.10')
  await page.getByLabel('Posting date').fill('2025-03-10')
  await page.getByRole('combobox', { name: 'Category', exact: true }).selectOption({ label: 'Coffee stops' })
  await page.getByRole('button', { name: 'Create transaction' }).click()
  const table = page.getByRole('table', { name: 'Transactions' })
  await expect(table.getByText('INR 0.10', { exact: false })).toBeVisible()

  await page.getByRole('button', { name: 'Edit Station coffee' }).click()
  await page.getByLabel('Amount', { exact: true }).fill('0.15')
  await page.getByRole('button', { name: 'Save transaction' }).click()
  await expect(table.getByText('INR 0.15', { exact: false })).toBeVisible()
  await followNavigation(page, 'Accounts')
  await expect(page.getByText('INR 24.85', { exact: true })).toBeVisible()

  await page.getByRole('link', { name: 'View transactions' }).click()
  await page.getByLabel('Search', { exact: true }).fill('station')
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await expect(table.getByText('Station coffee', { exact: true })).toBeVisible()
  page.once('dialog', dialog => dialog.accept())
  await page.getByRole('button', { name: 'Delete Station coffee' }).click()
  await expect(page.getByText('No transactions match these filters.')).toBeVisible()
  await page.getByLabel('Include deleted').check()
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await page.getByRole('button', { name: 'History for Station coffee' }).click()
  await expect(page.getByText('deleted · Revision 2')).toBeVisible()
  await expect(page.getByText('created · Revision 0')).toBeVisible()
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Export data' }).click()
  const path = await (await download).path()
  const exported = JSON.parse(await readFile(path!, 'utf8'))
  expect(exported.financial.accounts[0].balance).toBe('25.00')
  expect(exported.financial.transactions[0].deleted).toBe(true)
  expect(exported.financial.history).toHaveLength(3)

  const login = await request.post('/api/v1/auth/login', { data: { email, password }, headers: { Origin: origin } })
  const { accessToken } = await login.json()
  const deleted = await request.delete('/api/v1/users/me', {
    data: { password }, headers: { Authorization: `Bearer ${accessToken}` },
  })
  expect(deleted.status()).toBe(204)
})
