import { test as base, type Locator, type Page } from '@playwright/test'

export { expect } from '@playwright/test'

/**
 * A failed `expect` carries a text copy of the page, with the value of password inputs in it.
 * It is dropped here, before Playwright writes it to a file.
 */
export const test = base.extend<{ dropPageCopies: void }>({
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
  heading: 'Broker workspace',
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
