import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

const liveDemo = 'https://finguard-demo.onrender.com'

test('public FinGuard demo signs up, signs in and shows the exact synthetic ledger balance', async ({ page, request }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'One synthetic account per browser verification run')
  test.setTimeout(420_000)
  const email = 'live-smoke-' + randomUUID() + '@example.test'
  const password = 'Synthetic demo ' + randomUUID()
  let registered = false
  let accessToken: string | undefined

  const waitForPost = (path: string) => page.waitForResponse(response =>
    new URL(response.url()).pathname === path && response.request().method() === 'POST',
  )

  await test.step('Wait for the free Render service to wake', async () => {
    await expect.poll(async () => {
      try {
        const response = await request.get(liveDemo + '/api/v1/health/ready', { timeout: 8_000 })
        return response.status()
      } catch {
        return 0
      }
    }, { timeout: 240_000, intervals: [5_000] }).toBe(200)
  })

  try {
    await test.step('Sign up and sign in through the public website', async () => {
      await page.goto(liveDemo + '/register')
      await page.getByLabel('Display name').fill('Synthetic Demo Smoke Test')
      await page.getByLabel('Email').fill(email)
      await page.getByLabel('Password', { exact: true }).fill(password)
      await page.getByLabel('Confirm password').fill(password)
      const registration = waitForPost('/api/v1/auth/register')
      await page.getByRole('button', { name: 'Create an account' }).click()
      const registeredStatus = (await registration).status()
      registered = registeredStatus === 201
      expect(registeredStatus).toBe(201)
      await expect(page).toHaveURL(/\/login$/)
      await page.getByLabel('Email').fill(email)
      await page.getByLabel('Password').fill(password)
      const login = waitForPost('/api/v1/auth/login')
      await page.getByRole('button', { name: 'Sign in' }).click()
      const response = await login
      expect(response.status()).toBe(200)
      accessToken = (await response.json()).accessToken
      expect(Boolean(accessToken)).toBe(true)
      await expect(page.getByRole('heading', { name: 'Financial overview' })).toBeVisible({ timeout: 15_000 })
    })

    await test.step('Create a zero-opening-balance INR account', async () => {
      await page.goto(liveDemo + '/accounts')
      await page.getByRole('button', { name: 'Add account' }).click({ timeout: 15_000 })
      await page.getByLabel('Account name').fill('Synthetic demo wallet')
      await page.getByLabel('Opening amount').fill('0.00')
      await page.getByLabel('Opening date').fill('2025-01-01')
      const created = waitForPost('/api/v1/accounts')
      await page.getByRole('button', { name: 'Create account' }).click()
      expect((await created).status()).toBe(201)
      await expect(page.getByRole('heading', { name: 'Synthetic demo wallet' })).toBeVisible()
    })

    await test.step('Record INR 1,000.00 income and INR 249.75 expense in the browser', async () => {
      await page.goto(liveDemo + '/transactions')
      for (const entry of [
        { direction: 'INCOME', amount: '1000.00', merchant: 'Synthetic income' },
        { direction: 'EXPENSE', amount: '249.75', merchant: 'Synthetic expense' },
      ]) {
        await page.getByRole('button', { name: 'Add transaction' }).click({ timeout: 15_000 })
        await page.getByRole('combobox', { name: 'Account', exact: true }).selectOption({ label: 'Synthetic demo wallet · INR' })
        await page.getByRole('combobox', { name: 'Direction', exact: true }).selectOption(entry.direction)
        await page.getByLabel('Merchant or description').fill(entry.merchant)
        await page.getByLabel('Amount', { exact: true }).fill(entry.amount)
        await page.getByLabel('Posting date').fill('2025-03-08')
        const created = waitForPost('/api/v1/transactions')
        await page.getByRole('button', { name: 'Create transaction' }).click()
        expect((await created).status()).toBe(201)
        await expect(page.getByRole('table', { name: 'Transactions' }).getByText(entry.merchant, { exact: true })).toBeVisible()
      }
    })

    await test.step('Verify the dashboard account balance is INR 750.25', async () => {
      await page.goto(liveDemo + '/dashboard')
      await expect(page.getByRole('heading', { name: 'Financial overview' })).toBeVisible({ timeout: 15_000 })
      await page.getByLabel('From date').fill('2025-03-01')
      await page.getByLabel('Through date').fill('2025-03-31')
      await page.getByRole('button', { name: 'Apply filters' }).click()
      const balance = page.locator('.analytics-lines li').filter({ hasText: 'Synthetic demo wallet' })
      await expect(balance.getByText('INR 750.25', { exact: true })).toBeVisible({ timeout: 15_000 })
      const recent = page.getByRole('table', { name: 'Recent transactions' })
      await expect(recent.getByRole('rowheader', { name: /Synthetic income/ })).toBeVisible()
      await expect(recent.getByRole('rowheader', { name: /Synthetic expense/ })).toBeVisible()
    })
  } finally {
    if (registered) {
      await test.step('Remove the synthetic test account and its ledger', async () => {
        if (!accessToken) {
          const login = await request.post(liveDemo + '/api/v1/auth/login', {
            data: { email, password }, headers: { Origin: liveDemo },
          })
          expect(login.status()).toBe(200)
          accessToken = (await login.json()).accessToken
        }
        const deleted = await request.delete(liveDemo + '/api/v1/users/me', {
          headers: { Authorization: 'Bearer ' + accessToken }, data: { password },
        })
        expect(deleted.status()).toBe(204)
      })
    }
  }
})
