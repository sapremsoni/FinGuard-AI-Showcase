import { execFile } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'
import { expect, test } from '@playwright/test'

const exec = promisify(execFile)
const root = fileURLToPath(new URL('../..', import.meta.url))

async function compose(...args: string[]) {
  await exec('docker', ['compose', ...args], { cwd: root, timeout: 120_000 })
}

const isolatedStacks = {
  'finguard-phase15': { enabled: process.env.FINGUARD_PHASE15_LIFECYCLE, port: 3115 },
  'finguard-phase16': { enabled: process.env.FINGUARD_PHASE16_LIFECYCLE, port: 3116 },
  'finguard-phase17': { enabled: process.env.FINGUARD_PHASE17_LIFECYCLE, port: 3117 },
}
const stack = isolatedStacks[process.env.COMPOSE_PROJECT_NAME as keyof typeof isolatedStacks]

test.describe('Isolated stack lifecycle', () => {
  test.skip(stack?.enabled !== 'true', 'Requires an explicitly enabled isolated functional Compose project')
  test.describe.configure({ mode: 'serial', timeout: 180_000 })

  test('retains a ledger row and a signed-in session across a stack restart', async ({ page, request, baseURL }) => {
    expect(baseURL).toBe(`http://127.0.0.1:${stack.port}`)
    const email = `phase15-browser-${randomUUID()}@example.test`
    const password = 'Synthetic browser restart fixture 57'
    const credentials = { email, password }
    const origin = { Origin: baseURL! }
    const registration = await request.post('/api/v1/auth/register', {
      headers: origin, data: { ...credentials, displayName: 'Synthetic restart browser' },
    })
    expect(registration.status()).toBe(201)
    const signedIn = await request.post('/api/v1/auth/login', { headers: origin, data: credentials })
    expect(signedIn.ok()).toBe(true)
    const headers = { ...origin, Authorization: `Bearer ${(await signedIn.json()).accessToken}` }
    const account = await request.post('/api/v1/accounts', {
      headers, data: { name: 'Synthetic restart wallet', currency: 'USD', type: 'CHECKING',
        openingDate: '2024-01-01', openingAmount: '0.00' },
    })
    expect(account.status()).toBe(201)
    const entry = await request.post('/api/v1/transactions', {
      headers: { ...headers, 'Idempotency-Key': randomUUID() },
      data: { accountId: (await account.json()).id, postedOn: '2024-04-08',
        amount: '42.19', direction: 'EXPENSE', merchant: 'Synthetic retained row' },
    })
    expect(entry.status()).toBe(201)

    await page.goto('/transactions')
    await page.getByLabel('Email').fill(email)
    await page.getByLabel('Password').fill(password)
    await page.getByRole('button', { name: 'Sign in' }).click()
    const row = page.getByRole('row').filter({ hasText: 'Synthetic retained row' })
    await expect(row).toContainText('USD 42.19')
    try {
      await compose('stop')
    } finally {
      await compose('up', '-d', '--no-build', '--wait')
    }
    await page.reload()
    await expect(row).toContainText('USD 42.19')
    await expect(page).toHaveURL(/\/transactions$/)
  })

  test('shows ML and database outage states and recovers', async ({ page, baseURL }) => {
    expect(baseURL).toBe(`http://127.0.0.1:${stack.port}`)
    await page.goto('/')
    const status = page.getByRole('status')
    const button = page.getByRole('button', { name: 'Run check' })
    await expect(status).toHaveText('All services operational')
    for (const [service, label, degraded] of [
      ['ml', 'ML service', 'Operating with limited availability'],
      ['postgres', 'Database', 'Platform unavailable'],
    ]) {
      try {
        await compose('stop', service)
        await expect(async () => {
          await button.click()
          await expect(status).toHaveText(degraded, { timeout: 3000 })
        }).toPass({ timeout: 25_000 })
        await expect(page.getByRole('listitem').filter({ hasText: label })).toContainText('Unavailable')
      } finally {
        await compose('start', service)
      }
      await expect(async () => {
        await button.click()
        await expect(status).toHaveText('All services operational', { timeout: 3000 })
      }).toPass({ timeout: 25_000 })
    }
  })
})
