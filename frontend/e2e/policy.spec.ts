import { broker, expect, issuePolicy, newCustomer, pressOnFakePage, test } from './support'

// These tests need the test version of the backend, which has fake DocuSign and Stripe pages.

test('a policy is issued, signed and paid after one declined card, and both people see it active', async ({
  openAs,
}) => {
  const customer = newCustomer('Maple Street Diner')
  const brokerPage = await openAs(broker)
  const number = await issuePolicy(brokerPage, customer, { addOns: ['Hired and non-owned auto'] })
  await expect(brokerPage.getByText('Waiting for signature', { exact: true })).toBeVisible()
  await expect(brokerPage.getByText('$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00')).toBeVisible()

  const page = await openAs(customer)
  await expect(page.getByRole('heading', { name: 'Read and sign your policy' })).toBeVisible()
  await page.getByRole('button', { name: 'Read the document' }).click()
  const document = page.getByRole('dialog').frameLocator('iframe')
  await expect(document.getByText(customer.heading).first()).toBeVisible()
  await page.getByRole('button', { name: 'Close' }).click()

  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('heading', { name: 'The document is signed' })).toBeVisible()

  await page.getByRole('button', { name: 'Pay $9,125.00' }).click()
  await pressOnFakePage(page, 'stripe', 'Decline card')
  await page.waitForLoadState()
  await pressOnFakePage(page, 'stripe', 'Go back')
  await expect(page.getByRole('heading', { name: 'The payment did not go through' })).toBeVisible()

  // The broker sees how the payment stands, but cannot pay. In the list, the money is still due.
  await brokerPage.goto(new URL(page.url()).pathname)
  await expect(brokerPage.getByRole('heading', { name: 'The customer has not finished paying' })).toBeVisible()
  await expect(brokerPage.getByRole('button', { name: /Pay|paying/ })).toBeHidden()
  await brokerPage.goto('/')
  const row = brokerPage.getByRole('row').filter({ hasText: number })
  await expect(row).toContainText('$9,125.00')
  await row.getByRole('link', { name: number }).click()
  await expect(brokerPage.getByRole('heading', { name: 'Waiting for the customer to pay' })).toBeVisible()

  await page.getByRole('button', { name: 'Continue paying' }).click()
  await pressOnFakePage(page, 'stripe', 'Pay')
  await expect(page.getByRole('heading', { name: 'Payment received' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'You are covered' })).toBeVisible()

  await page.getByRole('link', { name: 'PolicyTrace, start page' }).click()
  await expect(page.getByRole('heading', { name: customer.heading })).toBeVisible()
  await expect(page.getByText('Active', { exact: true }).first()).toBeVisible()

  // The broker's page was open the whole time. The list asks again by itself.
  await brokerPage.getByRole('link', { name: 'All policies' }).click()
  await expect(row).toContainText('Active')
  await expect(row).toContainText('$0.00')
  await row.getByRole('link', { name: number }).click()
  const payments = brokerPage.getByRole('table', { name: 'Payments' })
  await expect(payments.getByText('Successful')).toBeVisible()
  await expect(payments.getByText('Failed')).toBeVisible()
  await expect(brokerPage.getByRole('button', { name: 'Withdraw policy' })).toBeHidden()
})

test('someone who does not sign right away can do it later from the start page', async ({ openAs }) => {
  const customer = newCustomer('Harbor Books')
  await issuePolicy(await openAs(broker), customer)

  const page = await openAs(customer)
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Finish later')
  await expect(page.getByRole('heading', { name: 'The document is not signed yet' })).toBeVisible()
  await expect(page.getByRole('button', { name: /^Pay/ })).toBeHidden()

  await page.goto('/')
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('button', { name: 'Pay $7,300.00' })).toBeVisible()
})

test('someone who signed but never came back goes on to paying', async ({ openAs }) => {
  const customer = newCustomer('Harbor Books')
  await issuePolicy(await openAs(broker), customer)

  const page = await openAs(customer)
  await expect(page.getByText('Total per year').first()).toBeVisible()
  // As if the tab was closed right after signing: the app never hears about it.
  await page.route('**/api/documents/*/refresh-signature', (route) => route.abort())
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('heading', { name: 'We could not check the signature' })).toBeVisible()
  await page.unroute('**/api/documents/*/refresh-signature')

  await page.goto('/')
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await expect(page.getByText('You already signed this. Next, pay for your policy.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Pay $7,300.00' })).toBeVisible()
})

test('someone who declined to sign can start again', async ({ openAs }) => {
  const customer = newCustomer('Corner Shop')
  await issuePolicy(await openAs(broker), customer)

  const page = await openAs(customer)
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Decline')
  await expect(page.getByRole('heading', { name: 'Signing was declined' })).toBeVisible()

  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('heading', { name: 'The document is signed' })).toBeVisible()
})

test('the broker records a paper signature, then withdraws the policy', async ({ openAs }) => {
  const customer = newCustomer('Green Door Cafe')
  const page = await openAs(broker)
  const number = await issuePolicy(page, customer)

  await page.getByRole('button', { name: 'Record a paper signature' }).click()
  await page.getByLabel('Reason').fill('Signed at our office.')
  await page.getByRole('button', { name: 'Record signature' }).click()
  await expect(page.getByRole('heading', { name: 'Waiting for the customer to pay' })).toBeVisible()
  await expect(page.getByText(/Signed on paper \(simulated\)/)).toBeVisible()

  const customerPage = await openAs(customer)
  await expect(customerPage.getByRole('button', { name: 'Pay $7,300.00' })).toBeVisible()
  await expect(customerPage.getByRole('button', { name: /Withdraw|paper|Refresh/ })).toBeHidden()

  // A server that is further away. While the dialog waits, it moves the focus to its own frame, and the new
  // heading must still get it in the end.
  await page.route('**/api/policies/*/withdraw', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 200))
    await route.continue()
  })
  await page.getByRole('button', { name: 'Withdraw policy' }).click()
  await page.getByLabel('Reason').fill('Wrong start date.')
  await page.getByRole('dialog').getByRole('button', { name: 'Withdraw policy' }).click()
  await expect(page.getByRole('heading', { name: 'This policy was withdrawn' })).toBeFocused()
  await expect(page.getByText(/Signed on paper \(simulated\)/)).toBeVisible()
  const reversal = page.getByRole('table', { name: 'Statement' }).getByRole('row').filter({ hasText: 'Reversal' })
  await expect(reversal).toContainText('Reversal of the charge: General liability')
  await expect(reversal).toContainText('$7,300.00 x 365 / 365 days = $7,300.00')
  await expect(reversal).toContainText('Takes back the charge of')
  await expect(reversal).toContainText('-$7,300.00')
  await page.getByRole('link', { name: 'All policies' }).click()
  await expect(page.getByRole('row').filter({ hasText: number })).toContainText('Withdrawn')

  // The customer still has the old page open and tries to pay.
  await customerPage.getByRole('button', { name: 'Pay $7,300.00' }).click()
  await expect(customerPage.getByRole('heading', { name: 'This policy was withdrawn' })).toBeVisible()
})

test('a policyholder cannot open the policy of someone else', async ({ openAs }) => {
  const page = await openAs(broker)
  await issuePolicy(page, newCustomer('Maple Street Diner'))
  const address = new URL(page.url()).pathname

  const other = newCustomer('Harbor Books')
  await page.getByRole('link', { name: 'All policies' }).click()
  await issuePolicy(page, other)
  const otherPage = await openAs(other)
  await otherPage.goto(address)

  await expect(otherPage.getByRole('heading', { name: 'Policy not found' })).toBeVisible()
})

test('the pages of a policyholder with something to do fit a phone', async ({ openAs }) => {
  const customer = newCustomer('Maple Street Diner')
  await issuePolicy(await openAs(broker), customer, {
    addOns: ['Hired and non-owned auto', 'Liquor liability'],
  })
  const page = await openAs(customer)
  await page.setViewportSize({ width: 360, height: 740 })
  const fits = async () => {
    const tooWide = () =>
      page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
    await expect.poll(tooWide).toBe(0)
  }

  await expect(page.getByRole('button', { name: 'Sign in DocuSign' })).toBeVisible()
  await fits()
  await page.getByRole('link', { name: 'See all charges, payments and documents' }).click()
  await expect(page.getByRole('heading', { name: 'Details' })).toBeVisible()
  await fits()
  await page.getByRole('button', { name: 'Sign in DocuSign' }).click()
  await pressOnFakePage(page, 'docusign', 'Sign')
  await expect(page.getByRole('button', { name: 'Pay $10,325.00' })).toBeVisible()
  await fits()
})
