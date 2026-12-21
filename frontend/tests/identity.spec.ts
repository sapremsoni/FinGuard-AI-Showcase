import { followNavigation, openNavigation } from './navigation'
import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

test('signs in, restores a protected session, edits and deletes the account', async ({ page }) => {
  const email = `browser-${randomUUID()}@example.test`
  const password = 'browser test password 92'

  await page.goto('/profile')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByRole('link', { name: 'Create an account' }).click()
  await page.getByLabel('Display name').fill('Browser Test')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByLabel('Confirm password').fill(password)
  await page.getByRole('button', { name: 'Create an account' }).click()
  await expect(page).toHaveURL(/\/login$/)

  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Your profile' })).toBeVisible()
  await page.reload()
  await expect(page.getByLabel('Email')).toHaveValue(email)

  await page.getByLabel('Display name').fill('Updated Browser Profile')
  await page.getByRole('button', { name: 'Save profile' }).click()
  await expect(page.getByRole('status')).toHaveText('Profile saved.')
  const downloaded = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Export my data' }).click()
  expect((await downloaded).suggestedFilename()).toBe('finguard-export.json')

  await page.goto('/admin')
  await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible()
  await followNavigation(page, 'Security')
  await expect(page.getByText('This session', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'Delete my account' }).click()
  await page.getByLabel('Confirm with your password').fill(password)
  const deletion = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/users/me') && response.request().method() === 'DELETE',
  )
  await page.getByRole('button', { name: 'Permanently delete account' }).click()
  expect((await deletion).status()).toBe(204)
  await expect(page).toHaveURL(/\/login$/)
  await page.goto('/profile')
  await expect(page).toHaveURL(/\/login$/)
})

test('delivers and completes a password reset in the browser', async ({ page, request, baseURL }) => {
  const email = `reset-${randomUUID()}@example.test`
  const oldPassword = 'browser original password 88'
  const newPassword = 'browser updated password 64'
  const origin = new URL(baseURL!).origin
  const mailpit = process.env.FINGUARD_MAILPIT_URL ?? 'http://127.0.0.1:8025'
  const created = await request.post('/api/v1/auth/register', {
    data: { email, displayName: 'Reset Test', password: oldPassword }, headers: { Origin: origin },
  })
  expect(created.status()).toBe(201)

  await page.goto('/reset-password')
  await page.getByLabel('Email').fill(email)
  await page.getByRole('button', { name: 'Send reset link' }).click()
  await expect(page.getByRole('status')).toContainText('If an account uses this email')
  let messageId = ''
  await expect.poll(async () => {
    const response = await request.get(`${mailpit}/api/v1/search`, { params: { query: `to:${email}` } })
    const data = await response.json()
    messageId = data.messages[0]?.ID ?? ''
    return messageId.length
  }).toBeGreaterThan(0)
  const message = await request.get(`${mailpit}/api/v1/message/${messageId}`)
  const { Text: body } = await message.json()
  const link = /\/reset-password#token=[A-Za-z0-9_-]{43}/.exec(body)?.[0]
  expect(link).toBeDefined()
  await page.goto(link!)
  await expect.poll(() => new URL(page.url()).hash.length).toBe(0)
  await page.getByLabel('New password', { exact: true }).fill(newPassword)
  await page.getByLabel('Confirm password').fill(newPassword)
  await page.getByRole('button', { name: 'Save password' }).click()
  await expect(page.getByRole('status')).toContainText('Password changed.')

  await page.getByRole('link', { name: 'Back to sign in' }).click()
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(newPassword)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Your profile' })).toBeVisible()
  await openNavigation(page)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL(/\/login$/)
  await page.goto('/profile')
  await expect(page).toHaveURL(/\/login$/)
  const cleanup = await request.post('/api/v1/auth/login', {
    data: { email, password: newPassword }, headers: { Origin: origin },
  })
  const { accessToken } = await cleanup.json()
  const removed = await request.delete('/api/v1/users/me', {
    data: { password: newPassword }, headers: { Authorization: `Bearer ${accessToken}` },
  })
  expect(removed.status()).toBe(204)
})
