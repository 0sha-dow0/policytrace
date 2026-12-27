import { expect, test as base, type BrowserContext, type Locator, type Page } from '@playwright/test'

export { expect }

/**
 * A failed `expect` carries a text copy of the page, with the value of password inputs in it.
 * It is dropped here, before Playwright writes it to a file.
 */
export const test = base.extend<{ dropPageCopies: void; openAs: (person: Person) => Promise<Page> }>({
  /** Logs someone in on a computer of their own, so several people can work side by side. */
  openAs: async ({ browser }, use) => {
    const computers: BrowserContext[] = []
    await use(async (person) => {
      const computer = await browser.newContext()
      computers.push(computer)
      const page = await computer.newPage()
      await page.goto('/login')
      await logIn(page, person)
      await expect(page.getByRole('heading', { name: person.heading, level: 1 })).toBeVisible()
      return page
    })
    await Promise.all(computers.map((computer) => computer.close()))
  },
  dropPageCopies: [
    async ({}, use, testInfo) => {
      await use()
      for (const error of testInfo.errors) {
        delete (error as { errorContext?: string }).errorContext
      }
    },
    { auto: true },
  ],
})

export type Person = {
  role: string
  heading: string
  email: string
  passwordVariable: string
}

export const broker: Person = {
  role: 'Broker',
  heading: 'Policies',
  email: 'broker@policytrace.example',
  passwordVariable: 'DEMO_BROKER_PASSWORD',
}

export const policyholder: Person = {
  role: 'Policyholder',
  heading: 'Rosewood Bakery',
  email: 'owner@rosewoodbakery.example',
  passwordVariable: 'DEMO_POLICYHOLDER_PASSWORD',
}

export async function logIn(page: Page, person: Person) {
  const password = process.env[person.passwordVariable]
  if (!password) {
    throw new Error(`Set ${person.passwordVariable} before running the browser tests.`)
  }
  await submitLogin(page, person.email, password)
}

export async function submitLogin(page: Page, email: string, password: string) {
  await page.getByLabel('Email').fill(email)
  await typeSecret(page.getByLabel('Password'), password)
  await page.getByRole('button', { name: 'Log in' }).click()
}

/** Not `fill()`, because Playwright repeats its value in step titles and error messages. */
async function typeSecret(input: Locator, secret: string) {
  await input.evaluate((element: HTMLInputElement, value) => {
    element.focus()
    element.select()
    element.setRangeText(value)
    element.dispatchEvent(new Event('input', { bubbles: true }))
  }, secret)
}

/** A policyholder of our own, so tests that run at the same time never touch the same customer. */
export function newCustomer(name: string): Person {
  const unique = `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`
  return { ...policyholder, heading: name, email: `owner-${unique}@maplestreet.example` }
}

type Terms = { addOns?: string[]; businessType?: string; annualSales?: string; startDate?: string }

/** The broker creates the customer and a policy in one go. Ends on the policy page and returns the number. */
export async function issuePolicy(page: Page, customer: Person, terms: Terms = {}): Promise<string> {
  const { addOns = [], businessType = 'Restaurant', annualSales = '500000', startDate } = terms
  await page.getByRole('link', { name: 'New policy' }).click()
  await expect(page.getByRole('heading', { name: 'New policy' })).toBeVisible()

  // Without any customer yet, the form is already open.
  const businessName = page.getByLabel('Business name')
  const createNew = page.getByRole('button', { name: 'Create a new customer' })
  await expect(businessName.or(createNew)).toBeVisible()
  if (await createNew.isVisible()) {
    await createNew.click()
  }
  await businessName.fill(customer.heading)
  await page.getByLabel(businessType).check()
  await page.getByLabel('Yearly sales').fill(annualSales)
  await page.getByLabel('Contact email').fill(customer.email)
  await page.getByRole('button', { name: 'Create customer' }).click()
  await expect(page.getByRole('combobox', { name: 'Customer' })).toHaveValue(customer.heading)

  if (startDate) {
    await page.getByLabel('Start date').fill(startDate)
  }
  for (const addOn of addOns) {
    await page.getByRole('checkbox', { name: addOn }).check()
  }
  const issue = page.getByRole('button', { name: 'Issue policy' })
  await expect(issue).toBeEnabled()
  await issue.click()

  const heading = page.getByRole('heading', { name: /^Policy GL-\d+$/ })
  await expect(heading).toBeVisible()
  return (await heading.innerText()).replace('Policy ', '')
}

/** One of the buttons on the fake DocuSign and Stripe pages, which only exist in the test version. */
export async function pressOnFakePage(page: Page, service: 'docusign' | 'stripe', button: string) {
  await expect(page).toHaveURL(new RegExp(`/api/fake/${service}/`))
  await page.getByRole('button', { name: button, exact: true }).click()
}
