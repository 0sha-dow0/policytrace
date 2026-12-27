import { shiftDate, today } from '../src/format/dates'
import { broker, expect, issuePolicy, newCustomer, pressOnFakePage, test } from './support'

// These tests need the test version of the backend, with its demo data and fake Stripe pages.

const HIRED_AUTO = 'Hired and non-owned auto'

test('the corrected charge of Rosewood Bakery leads to the original charge and its payment', async ({ openAs }) => {
  const page = await openAs(broker)
  await page.getByRole('row').filter({ hasText: 'Rosewood Bakery' }).getByRole('link').click()
  const statement = page.getByRole('table', { name: 'Statement' })
  await expect(statement).toBeVisible()

  // An earlier run may have corrected it already. The reset at the very end puts it back.
  const corrected = statement.getByRole('button', { name: /^Explain \$[\d,.]+, corrected charge$/ })
  if (!(await corrected.isVisible())) {
    await page.getByRole('button', { name: `Correct date of ${HIRED_AUTO}` }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Right start date').fill(shiftDate(today(), { days: -28 }))
    await dialog.getByLabel('Reason').fill('The car was rented a week earlier.')
    await dialog.getByRole('button', { name: 'Correct date' }).click()
    await expect(dialog).toBeHidden()
  }

  await corrected.click()
  const panel = page.getByRole('dialog')
  await expect(panel.getByRole('heading', { name: new RegExp(`^Corrected charge.*${HIRED_AUTO}`) })).toBeFocused()
  await expect(panel.getByText(/\/ 36[56] days/)).toBeVisible()
  await expect(panel.getByText('The car was rented a week earlier.')).toBeVisible()

  await panel.getByRole('button', { name: /^Original charge, / }).click()
  await panel.getByRole('button', { name: /^Payment, / }).click()
  await expect(panel.getByText('Mastercard ending in 4444')).toBeVisible()
  await expect(panel.getByText('Demo payment')).toBeVisible()

  await page.keyboard.press('Escape')
  await expect(panel).toBeHidden()
  await expect(corrected).toBeFocused()
})

test('the integration log shows what Stripe said about a payment', async ({ openAs }) => {
  const customer = newCustomer('Harbor Books')
  const brokerPage = await openAs(broker)
  await issuePolicy(brokerPage, customer)
  const page = await openAs(customer)
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await page.getByRole('button', { name: 'Pay $7,300.00' }).click()
  await pressOnFakePage(page, 'stripe', 'Pay')
  await expect(page.getByRole('heading', { name: 'Payment received' })).toBeVisible()

  const paymentId = new URL(page.url()).pathname.split('/').at(-1)
  await brokerPage.getByRole('link', { name: 'Integration log' }).click()
  const messages = brokerPage
    .getByRole('table', { name: 'Integration log' })
    .getByRole('row')
    .filter({ hasText: 'service:stripe' })
  await expect(messages.filter({ hasText: new RegExp(`cs_test_\\w+_${paymentId}(?!\\d)`) }).first()).toContainText('Sent')
  await expect(messages.filter({ hasText: 'Received' }).first()).toBeVisible()
})
