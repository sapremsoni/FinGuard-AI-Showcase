import { followNavigation } from './navigation'
import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('creates a budget, allocates income, and confirms a recurring payment', async ({ page, request, baseURL }) => {
  const email = `plans-${randomUUID()}@example.test`
  const password = 'browser planning password 58'
  const origin = new URL(baseURL!).origin
  const registered = await request.post('/api/v1/auth/register', {
    headers: { Origin: origin }, data: { email, password, displayName: 'Planning browser fixture' },
  })
  expect(registered.status()).toBe(201)
  const login = await request.post('/api/v1/auth/login', { headers: { Origin: origin }, data: { email, password } })
  const { accessToken } = await login.json()
  const headers = { Authorization: `Bearer ${accessToken}` }
  const opened = await request.post('/api/v1/accounts', { headers, data: {
    name: 'Planning wallet', type: 'CHECKING', currency: 'INR', openingDate: '2025-01-01', openingAmount: '0',
  } })
  expect(opened.status()).toBe(201)
  const account = await opened.json()
  const now = new Date()
  const fixtureDate = (days: number) => {
    const day = new Date(now)
    day.setUTCDate(day.getUTCDate() - days)
    return day.toISOString().slice(0, 10)
  }
  for (const [merchant, date, direction, amount] of [
    ['Planning wages', fixtureDate(1), 'INCOME', '200.00'],
    ['Planning stream', fixtureDate(1), 'EXPENSE', '40.00'],
    ['Planning stream', fixtureDate(8), 'EXPENSE', '40.00'],
    ['Planning stream', fixtureDate(15), 'EXPENSE', '40.00'],
    ['Fresh groceries', fixtureDate(0), 'EXPENSE', '100.00'],
  ]) {
    const response = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId: account.id, merchant, direction, amount, postedOn: date },
    })
    expect(response.status()).toBe(201)
  }

  await page.goto('/budgets')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('button', { name: 'Add budget' }).click()
  await page.getByLabel('Spending limit').fill('90.00')
  await page.getByRole('button', { name: 'Save budget' }).click()
  await expect(page.locator('.planning-card .badge')).toHaveText('Overspent')

  await followNavigation(page, 'Savings')
  await page.getByRole('button', { name: 'Add savings goal' }).click()
  await page.getByLabel('Goal name').fill('Emergency fund')
  await page.getByLabel('Target amount').fill('100.00')
  await page.getByRole('button', { name: 'Save goal' }).click()
  await page.getByRole('button', { name: 'Manage allocations' }).click()
  await page.getByRole('combobox', { name: 'Income transaction' }).selectOption({ index: 1 })
  await page.getByLabel('Allocation amount').fill('35.50')
  await page.getByRole('button', { name: 'Allocate income' }).click()
  await expect(page.getByText('Saved INR 35.50 of INR 100.00')).toBeVisible()

  await followNavigation(page, 'Recurring')
  await expect(page.getByRole('heading', { name: 'Planning stream' })).toBeVisible()
  await page.getByRole('button', { name: 'Review payment' }).click()
  await page.getByRole('button', { name: 'Save review' }).click()
  await expect(page.locator('.planning-card .badge')).toHaveText('confirmed')
  await followNavigation(page, 'Overview')
  await expect(page.getByRole('heading', { name: 'Budget progress' }).locator('..').locator('..').locator('..'))
    .toContainText('Overspent')
  await expect(page.getByRole('heading', { name: 'Upcoming recurring payments' })).toBeVisible()
  await expect(page.getByText('Planning stream', { exact: false }).first()).toBeVisible()

  const deleted = await request.delete('/api/v1/users/me', { headers, data: { password } })
  expect(deleted.status()).toBe(204)
})
