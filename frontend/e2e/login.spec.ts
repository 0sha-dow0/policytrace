import { broker, expect, logIn, policyholder, submitLogin, test } from './support'

for (const person of [broker, policyholder]) {
  test(`${person.role} logs in, stays signed in after a reload, and logs out`, async ({ page }) => {
    const heading = page.getByRole('heading', { name: person.heading, level: 1 })

    await page.goto('/')
    await expect(page).toHaveURL('/login')
    await logIn(page, person)

    await expect(heading).toBeVisible()
    await expect(page).toHaveURL('/')
    await expect(page.getByText(person.role, { exact: true })).toBeVisible()
    await expect(page.getByText(`Signed in as ${person.email}`)).toBeVisible()

    await page.reload()
    await expect(heading).toBeVisible()

    await page.getByRole('button', { name: 'Log out' }).click()
    await expect(page.getByText('You are logged out.')).toBeVisible()

    await page.goto('/')
    await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
    await expect(heading).toBeHidden()
  })
}

test('one person logs in after another in the same browser', async ({ page }) => {
  await page.goto('/')
  await logIn(page, broker)
  await expect(page.getByRole('heading', { name: broker.heading })).toBeVisible()
  await page.getByRole('button', { name: 'Log out' }).click()

  await logIn(page, policyholder)

  await expect(page.getByRole('heading', { name: policyholder.heading })).toBeVisible()
  await expect(page.getByText(broker.email)).toBeHidden()
})

test('a wrong password shows the error', async ({ page }) => {
  await page.goto('/login')
  await submitLogin(page, broker.email, 'not-the-password')

  await expect(page.getByRole('alert')).toHaveText('Email or password is incorrect.')
  await expect(page.getByLabel('Password')).toBeFocused()
  await expect(page).toHaveURL('/login')
})

test('an empty form shows an error at each field', async ({ page }) => {
  await page.goto('/login')
  await submitLogin(page, '', '')

  await expect(page.getByLabel('Email')).toHaveAccessibleDescription('Enter your email.')
  await expect(page.getByLabel('Password')).toHaveAccessibleDescription('Enter your password.')
  await expect(page.getByLabel('Email')).toBeFocused()
})

test('the policyholder pages fit a phone', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  const sidewaysScroll = () =>
    page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

  await page.goto('/login')
  await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
  expect(await sidewaysScroll()).toBe(0)

  await logIn(page, policyholder)
  await expect(page.getByRole('heading', { name: policyholder.heading })).toBeVisible()
  expect(await sidewaysScroll()).toBe(0)
})

test('a sleeping server is explained, and the page continues once it answers', async ({ page }) => {
  let asleep = true
  await page.route('**/api/auth/me', (route) =>
    asleep ? route.fulfill({ contentType: 'text/html', body: '<p>Starting</p>' }) : route.continue(),
  )

  await page.goto('/')
  await expect(page.getByText('Starting the demo server, this can take about a minute.')).toBeVisible()

  asleep = false
  await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
})
