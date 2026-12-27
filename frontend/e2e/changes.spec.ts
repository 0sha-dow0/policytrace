import type { Page } from '@playwright/test'
import { formatDate, shiftDate, today } from '../src/format/dates'
import { broker, expect, issuePolicy, newCustomer, pressOnFakePage, test, type Person } from './support'

// These tests need the test version of the backend, which has fake DocuSign and Stripe pages.

const HIRED_AUTO = 'Hired and non-owned auto'

/** A shop with $1,000,000.00 in sales pays $3,650.00 a year for the main cover. */
const TERMS = { businessType: 'Shop', annualSales: '1000000' }

/** An open page looks for changes by someone else every 15 seconds. */
const WITHOUT_RELOAD = { timeout: 30_000 }

async function signAndPay(page: Page, amount: string, button: 'Pay' | 'Pay with Mastercard') {
  await page.goto('/')
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('heading', { name: 'The document is signed' })).toBeVisible()
  await pay(page, amount, button)
}

async function pay(page: Page, amount: string, button: 'Pay' | 'Pay with Mastercard') {
  await page.getByRole('button', { name: `Pay ${amount}` }).click()
  await pressOnFakePage(page, 'stripe', button)
  await expect(page.getByRole('heading', { name: 'Payment received' })).toBeVisible()
}

async function addHiredAuto(page: Page, effectiveDate: string, charge: string) {
  await page.getByRole('button', { name: 'Add coverage' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel(HIRED_AUTO).check()
  await dialog.getByLabel('Start date').fill(effectiveDate)
  await expect(dialog.getByRole('table', { name: 'What changes' })).toContainText(charge)
  await dialog.getByRole('button', { name: 'Add coverage' }).click()
  await expect(page.getByRole('heading', { name: 'Waiting for the customer to sign the added coverage' })).toBeVisible()
}

/** A policy that is signed and paid with Visa, and added coverage that is signed and paid with Mastercard. */
async function paidWithTwoCards(
  openAs: (person: Person) => Promise<Page>,
  { startDate, addedFrom, charge }: { startDate: string; addedFrom: string; charge: string },
) {
  const customer = newCustomer('Harbor Books')
  const brokerPage = await openAs(broker)
  await issuePolicy(brokerPage, customer, { ...TERMS, startDate })
  const page = await openAs(customer)
  await signAndPay(page, '$3,650.00', 'Pay')
  await expect(brokerPage.getByRole('heading', { name: 'This policy is active' })).toBeVisible(WITHOUT_RELOAD)
  await addHiredAuto(brokerPage, addedFrom, charge)
  await signAndPay(page, charge, 'Pay with Mastercard')
  // Back on the policy page, which stays open from here on.
  await page.goto(new URL(brokerPage.url()).pathname)
  await expect(brokerPage.getByRole('heading', { name: 'This policy is active' })).toBeVisible(WITHOUT_RELOAD)
  return { page, brokerPage }
}

test('debrief: added coverage is corrected twice, by one week each, and the customer pays both differences', async ({
  openAs,
}) => {
  test.slow()
  // 165 days into the policy, so 200 of 365 days are left today. Correct as long as no Feb 29 is in between.
  const startDate = shiftDate(today(), { days: -165 })
  const wrongDate = today()
  const rightDate = shiftDate(wrongDate, { days: -7 })
  const { page, brokerPage } = await paidWithTwoCards(openAs, { startDate, addedFrom: wrongDate, charge: '$1,000.00' })

  await brokerPage.getByRole('button', { name: `Correct date of ${HIRED_AUTO}` }).click()
  const dialog = brokerPage.getByRole('dialog')
  await expect(dialog.getByLabel('Right start date')).toBeFocused()
  await dialog.getByLabel('Right start date').fill(rightDate)
  await dialog.getByLabel('Reason').fill('The car was rented a week earlier.')
  const preview = dialog.getByRole('table', { name: 'What changes' })
  await expect(preview).toContainText('$1,825.00 x 200 / 365 days = $1,000.00')
  await expect(preview).toContainText('$1,825.00 x 207 / 365 days = $1,035.00')
  await expect(preview.getByRole('row', { name: /^Difference/ })).toContainText('$35.00')
  await dialog.getByRole('button', { name: 'Correct date' }).click()

  // Both see it. The page of the customer was open the whole time and is not reloaded.
  for (const person of [brokerPage, page]) {
    await expect(person.getByText(`started ${formatDate(rightDate)}, not ${formatDate(wrongDate)}`)).toBeVisible(WITHOUT_RELOAD)
    await expect(person.getByText('Amount due', { exact: true }).locator('..')).toContainText('$35.00')
    const statement = person.getByRole('table', { name: 'Statement' })
    const row = (name: string) => statement.getByRole('row').filter({ hasText: `${name}: ${HIRED_AUTO}` })
    await expect(row('Original charge')).toContainText('$1,000.00')
    await expect(row('Reversal of the charge')).toContainText('-$1,000.00')
    await expect(row('Corrected charge')).toContainText('$1,035.00')
    await expect(statement.getByRole('row', { name: /^Still to pay/ })).toContainText('$35.00')
  }

  // Another week earlier, before the customer has paid. The new sentence alone would not explain $70.00.
  await brokerPage.getByRole('button', { name: `Correct date of ${HIRED_AUTO}` }).click()
  await dialog.getByLabel('Right start date').fill(shiftDate(rightDate, { days: -7 }))
  await dialog.getByLabel('Reason').fill('It was two weeks.')
  const openAfterwards = dialog.getByRole('table', { name: 'What is open afterwards' })
  await expect(openAfterwards.getByRole('row', { name: /^Open before this correction/ })).toContainText('$35.00')
  await expect(openAfterwards.getByRole('row', { name: /^This correction/ })).toContainText('$35.00')
  await expect(dialog.getByText('Due afterwards', { exact: true }).locator('..')).toContainText('$70.00')
  await dialog.getByRole('button', { name: 'Correct date' }).click()

  for (const person of [brokerPage, page]) {
    await expect(person.getByText('Amount due', { exact: true }).locator('..')).toContainText('$70.00', WITHOUT_RELOAD)
    await expect(person.getByRole('list', { name: 'What is open' }).getByRole('listitem')).toHaveText([
      `Reversal of the charge: ${HIRED_AUTO}-$1,000.00`,
      `Corrected charge: ${HIRED_AUTO}$1,035.00`,
      `Reversal of the charge: ${HIRED_AUTO}-$1,035.00`,
      `Corrected charge: ${HIRED_AUTO}$1,070.00`,
    ])
  }

  await pay(page, '$70.00', 'Pay')
  await page.getByRole('link', { name: /^See policy/ }).click()
  await expect(
    page.getByRole('table', { name: 'Statement' }).getByRole('row', { name: /^Nothing is due/ }),
  ).toContainText('$0.00')
})

test('a cancelled policy is refunded to the card that the customer chooses', async ({ openAs }) => {
  test.slow()
  const startDate = shiftDate(today(), { days: -273 })
  const { page, brokerPage } = await paidWithTwoCards(openAs, {
    startDate,
    addedFrom: startDate,
    charge: '$1,825.00',
  })

  // 273 days into the policy, so 92 of 365 days are not used.
  await brokerPage.getByRole('button', { name: 'Cancel policy' }).click()
  const dialog = brokerPage.getByRole('dialog')
  await dialog.getByLabel('The customer').check()
  await dialog.getByLabel('Cancelled from').fill(today())
  await dialog.getByLabel('Reason').fill('Business closed.')
  const preview = dialog.getByRole('table', { name: 'What changes' })
  await expect(preview).toContainText('$3,650.00 x 92 / 365 days = $920.00')
  await expect(preview).toContainText('$1,825.00 x 92 / 365 days = $460.00')
  await expect(preview).toContainText('$138.00')
  await expect(dialog.getByText('Goes back to the customer', { exact: true }).locator('..')).toContainText('$1,242.00')
  await dialog.getByRole('button', { name: 'Cancel policy' }).click()
  await expect(brokerPage.getByRole('heading', { name: 'Waiting for the customer to choose a card' })).toBeVisible()
  await expect(brokerPage.getByText('Cancelled', { exact: true })).toBeVisible()

  await expect(page.getByText(/^You asked to cancel this policy\..*Reason: Business closed\.$/)).toBeVisible(WITHOUT_RELOAD)
  await page.getByRole('link', { name: 'Choose a card' }).click()
  await expect(page.getByLabel(/Visa ending in 4242/)).toBeEnabled()
  await page.getByLabel(/Mastercard ending in 4444/).check()
  await page.getByRole('button', { name: 'Refund $1,242.00' }).click()
  await expect(page.getByRole('heading', { name: 'The refund is complete' })).toBeVisible()
  await expect(page.getByRole('table', { name: 'Where it goes' })).toContainText('Mastercard ending in 4444')

  await page.getByRole('link', { name: 'Go to the policy' }).click()
  for (const person of [page, brokerPage]) {
    const statement = person.getByRole('table', { name: 'Statement' })
    await expect(statement.getByRole('row').filter({ hasText: 'Early cancellation fee' })).toContainText('$138.00')
    await expect(statement.getByRole('row').filter({ hasText: 'Refund, Mastercard' })).toContainText(
      '$1,242.00',
      WITHOUT_RELOAD,
    )
    await expect(statement.getByRole('row', { name: /^Nothing is due/ })).toContainText('$0.00')
  }
})
