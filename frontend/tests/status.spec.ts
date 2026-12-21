import { expect, test } from '@playwright/test'

test('shows database and internal ML connectivity through the Java API', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'System status' })).toBeVisible()
  await expect(page.getByRole('status')).toHaveText('All services operational')
  await expect(page.getByRole('listitem').filter({ hasText: 'Database' })).toContainText('Ready')
  await expect(page.getByRole('listitem').filter({ hasText: 'ML service' })).toContainText('Ready')

  const requested = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/health/ready') && response.ok(),
  )
  await page.getByRole('button', { name: 'Run check' }).click()
  const response = await requested
  expect(await response.json()).toEqual({ status: 'ready', database: 'ready', ml: 'ready' })
  await expect(page.getByRole('status')).toHaveText('All services operational')
})
