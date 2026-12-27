import { broker, expect, issuePolicy, newCustomer, test } from './support'

// Deletes everything, so it is a project of its own that runs after all other tests. See playwright.config.ts.

const DEMO_CUSTOMERS = [
  'Corner Flowers',
  'Harbor Books',
  'Juniper Cafe',
  'Maple Street Diner',
  'Rosewood Bakery',
  'Sunny Side Bakery',
]

test('the broker resets the demo, and only the six demo customers are left', async ({ openAs }) => {
  test.setTimeout(180_000)
  const page = await openAs(broker)
  const number = await issuePolicy(page, newCustomer('Added By Someone'))
  await page.getByRole('link', { name: 'All policies' }).click()
  const table = page.getByRole('table', { name: 'Policies' })
  await expect(table.getByRole('link', { name: number })).toBeVisible()

  await page.getByRole('button', { name: 'Reset demo data' }).click()
  const dialog = page.getByRole('dialog', { name: 'Reset demo data' })
  await dialog.getByRole('button', { name: 'Delete and reset' }).click()
  await expect(dialog).toBeHidden({ timeout: 100_000 })

  await expect(page.getByText(/^The demo data was reset/)).toBeVisible()
  const customers = await table.locator('tbody td:nth-child(2)').allInnerTexts()
  expect(customers.sort()).toEqual(DEMO_CUSTOMERS)
})
