import AxeBuilder from '@axe-core/playwright'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { expect, test, type APIRequestContext, type Page } from '@playwright/test'

const password = 'Phase 13 browser fixture 48'

async function register(request: APIRequestContext, origin: string) {
  const email = `phase13-browser-${randomUUID()}@example.test`
  const result = await request.post('/api/v1/auth/register', {
    headers: { Origin: origin }, data: { email, password, displayName: 'Phase 13 browser fixture' },
  })
  expect(result.status()).toBe(201)
  return { email, id: (await result.json()).id as string }
}

async function signIn(page: Page, path: string, email: string) {
  await page.goto(path)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(new RegExp(path + '$'))
}

test('notification inbox receives a live budget crossing and persists read state and preference', async ({ page, request, baseURL }) => {
  const origin = new URL(baseURL!).origin
  const { email } = await register(request, origin)
  const login = await request.post('/api/v1/auth/login', {
    headers: { Origin: origin }, data: { email, password },
  })
  const headers = { Origin: origin, Authorization: 'Bearer ' + (await login.json()).accessToken }
  const wallet = await request.post('/api/v1/accounts', { headers,
    data: { name: 'Inbox wallet', currency: 'INR', type: 'CHECKING', openingDate: '2024-01-01', openingAmount: '0.00' },
  })
  expect(wallet.status()).toBe(201)
  const budget = await request.post('/api/v1/budgets', { headers,
    data: { month: '2024-03', currency: 'INR', amount: '100.00', threshold: 80 },
  })
  expect(budget.status()).toBe(201)

  await signIn(page, '/notifications', email)
  await expect(page.getByText('Live · 0 unread')).toBeVisible()
  const expense = await request.post('/api/v1/transactions', {
    headers: { ...headers, 'Idempotency-Key': randomUUID() },
    data: { accountId: (await wallet.json()).id, postedOn: '2024-03-05', amount: '80.00', direction: 'EXPENSE', merchant: 'Inbox test' },
  })
  expect(expense.status()).toBe(201)
  await expect(page.getByText('Budget threshold reached')).toBeVisible()
  await expect(page.getByText('Live · 1 unread')).toBeVisible()
  await page.getByRole('button', { name: 'Mark read', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Mark unread' })).toBeVisible()
  await page.getByLabel('Unread only').check()
  await expect(page.getByText('No notifications to show.')).toBeVisible()
  const budgetPreference = page.getByRole('checkbox', { name: 'Budget crossings' })
  await budgetPreference.click()
  await expect(budgetPreference).not.toBeChecked()
  await expect(budgetPreference).toBeEnabled()
  await page.reload()
  await expect(page.getByRole('button', { name: 'Mark unread' })).toBeVisible()
  await expect(page.getByRole('checkbox', { name: 'Budget crossings' })).not.toBeChecked()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})

test('administrator reviews health and audits a reasoned suspension and reactivation', async ({ page, request, baseURL }) => {
  const origin = new URL(baseURL!).origin
  const { email } = await register(request, origin)
  const target = await register(request, origin)
  execFileSync(fileURLToPath(new URL('../../scripts/grant-admin.sh', import.meta.url)), [email], { stdio: 'pipe' })

  await signIn(page, '/admin', email)
  await expect(page.getByRole('heading', { name: 'Service health' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Aggregate statistics' })).toBeVisible()
  await page.getByLabel('Filter by account ID').fill(target.id)
  await page.getByRole('button', { name: 'Find users' }).click()
  const row = page.getByRole('table', { name: 'Redacted users' }).getByRole('row').filter({ hasText: target.id })
  await row.getByRole('button', { name: 'Suspend' }).click()
  await expect(page.getByRole('button', { name: 'Confirm suspension' })).toBeDisabled()
  await page.getByLabel('Reason').fill('Browser suspension fixture')
  await page.getByRole('button', { name: 'Confirm suspension' }).click()
  await expect(page.getByRole('table', { name: 'Audit history' })).toContainText('Browser suspension fixture')
  await expect(row).toContainText('Suspended')
  const denied = await request.post('/api/v1/auth/login', {
    headers: { Origin: origin }, data: { email: target.email, password },
  })
  expect(denied.status()).toBe(401)
  await row.getByRole('button', { name: 'Reactivate' }).click()
  await page.getByLabel('Reason').fill('Browser reactivation fixture')
  await page.getByRole('button', { name: 'Confirm reactivation' }).click()
  await expect(page.getByRole('table', { name: 'Audit history' })).toContainText('Browser reactivation fixture')
  await expect(row).toContainText('Active')
  const accessibility = await new AxeBuilder({ page }).include('main')
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  expect(accessibility.violations.map(({ id, nodes }) => ({ id, targets: nodes.map(node => node.target) }))).toEqual([])
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})
