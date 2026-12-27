import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { today } from '../format/dates'
import { apiError, broker, fakeApi, json, networkError, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { diner, quote, unsignedPolicy } from '../test/samples'
import type { Quote } from './quotes'

const ME = 'GET /api/auth/me'
const CUSTOMERS = 'GET /api/customers'
const CREATE = 'POST /api/customers'
const QUOTE = 'POST /api/quotes'
const ISSUE = 'POST /api/policies'

const issueButton = () => screen.getByRole<HTMLButtonElement>('button', { name: 'Issue policy' })
const pricePanel = () => screen.getByRole('region', { name: 'Price' })
const change = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))

async function openPage(routes: Record<string, Answer[]>) {
  const api = fakeApi({
    [ME]: [json(200, broker)],
    [CUSTOMERS]: [json(200, [diner])],
    [QUOTE]: [json(200, quote)],
    ...routes,
  })
  const app = renderApp('/policies/new')
  await screen.findByRole('heading', { name: 'New policy' })
  return { api, ...app }
}

async function chooseCustomer() {
  const input = await screen.findByRole('combobox', { name: 'Customer' })
  fireEvent.change(input, { target: { value: 'maple' } })
  fireEvent.click(await screen.findByRole('option', { name: /Maple Street Diner/ }))
}

describe('a new policy for a customer who is already there', () => {
  it('shows the price with its formula, sends what is on screen, and opens the policy', async () => {
    const { api, router } = await openPage({
      [ISSUE]: [json(201, unsignedPolicy)],
      'GET /api/policies/1': [json(200, unsignedPolicy)],
    })
    expect(pricePanel().textContent).toContain('Choose a customer to see the price.')
    expect(issueButton().disabled).toBe(true)

    await chooseCustomer()
    fireEvent.click(screen.getByLabelText('$2,000,000'))
    fireEvent.click(screen.getByRole('checkbox', { name: /Liquor liability/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /Hired and non-owned auto/ }))
    await waitFor(() => expect(issueButton().disabled).toBe(false))

    expect(pricePanel().textContent).toContain('$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00')
    expect(pricePanel().textContent).toContain('$7,300.00 x 365 / 365 days = $7,300.00')
    expect(within(pricePanel()).getByText('Total for the year: $7,300.00')).toBeTruthy()

    const issue = issueButton()
    fireEvent.click(issue)
    fireEvent.click(issue)

    expect(await screen.findByRole('heading', { name: 'Policy GL-100001' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/policies/1')
    const addOns = ['HIRED_AUTO', 'LIQUOR_LIABILITY']
    const terms = { customerId: 2, limit: 'TWO_MILLION', startDate: today(), addOns }
    expect(api.calls.findLast((call) => call.path === '/api/quotes')?.body).toEqual(terms)
    const sent = api.calls.filter((call) => call.path === '/api/policies' && call.method === 'POST')
    expect(sent).toHaveLength(1)
    expect(sent[0]?.body).toEqual(terms)
    expect(sent[0]?.idempotencyKey).toBeTruthy()
  })

  it('keeps the key when issuing is repeated after no answer, and uses a new one for other terms', async () => {
    const { api } = await openPage({ [ISSUE]: [networkError] })
    await chooseCustomer()
    await waitFor(() => expect(issueButton().disabled).toBe(false))

    press('Issue policy')
    expect((await screen.findByRole('alert')).textContent).toContain('It will not happen twice.')
    press('Try again')
    await waitFor(() => expect(api.count(ISSUE)).toBe(2))
    await screen.findByRole('alert')

    fireEvent.click(screen.getByLabelText('$2,000,000'))
    // The message was about the earlier terms.
    expect(screen.queryByRole('alert')).toBeNull()
    await waitFor(() => expect(issueButton().disabled).toBe(false))
    press('Issue policy')
    await waitFor(() => expect(api.count(ISSUE)).toBe(3))

    const [first, second, third] = api.calls
      .filter((call) => call.path === '/api/policies' && call.method === 'POST')
      .map((call) => call.idempotencyKey)
    expect(second).toBe(first)
    expect(third).not.toBe(first)
  })

  it('shows what the server refuses at the right input', async () => {
    const message = 'The start date can be at most 90 days ahead.'
    await openPage({
      [QUOTE]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', { startDate: message })],
    })
    await chooseCustomer()

    await screen.findByText(message)
    const input = screen.getByLabelText('Start date')
    expect(input.getAttribute('aria-invalid')).toBe('true')
    expect(document.getElementById('startDate-error')?.textContent).toBe(message)
    expect(pricePanel().textContent).toContain('There is no price yet. Please fix the marked field first.')
    expect(issueButton().disabled).toBe(true)
  })

  it('shows sales that are too low to price at the customer', async () => {
    const message = 'These sales are too low to price.'
    await openPage({
      [QUOTE]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', { customerId: message })],
    })
    await chooseCustomer()

    await screen.findByText(message)
    expect(screen.getByRole('combobox', { name: 'Customer' }).getAttribute('aria-invalid')).toBe('true')
  })

  it('limits the date input to what the server allows', async () => {
    vi.useFakeTimers({ now: new Date('2026-12-26T20:00:00Z'), toFake: ['Date'] })
    await openPage({})

    const input = screen.getByLabelText<HTMLInputElement>('Start date')
    expect(input.value).toBe('2026-12-26')
    expect(input.min).toBe('2025-12-27')
    expect(input.max).toBe('2027-03-26')
    change('Start date', '')
    await chooseCustomer()
    expect(pricePanel().textContent).toContain('Enter a start date to see the price.')
  })
})

describe('the live price', () => {
  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))
  const priced = (total: string): Quote => ({ ...quote, total })
  const total = () => pricePanel().querySelector('[role=status]')?.textContent
  const showsTotal = (amount: string) => waitFor(() => expect(total()).toBe(`Total for the year: ${amount}`))

  /** A quote whose answer the test sends when it wants to. */
  function heldQuotes() {
    const answers: ((response: Response) => void)[] = []
    const held: Answer = () => new Promise((resolve) => answers.push(resolve))
    return { held, answers }
  }

  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
  })

  it('waits until the broker pauses', async () => {
    const { api } = await openPage({})
    await chooseCustomer()
    await pass(500)
    expect(api.count(QUOTE)).toBe(1)

    change('Start date', '2027-01-01')
    await pass(200)
    change('Start date', '2027-01-15')
    await pass(200)
    change('Start date', '2027-01-20')
    await pass(500)

    expect(api.count(QUOTE)).toBe(2)
    expect(api.calls.at(-1)?.body).toMatchObject({ startDate: '2027-01-20' })
  })

  it('never shows a late answer to an earlier question', async () => {
    const { held, answers } = heldQuotes()
    await openPage({ [QUOTE]: [json(200, priced('100.00')), held] })
    await chooseCustomer()
    await showsTotal('$100.00')

    fireEvent.click(screen.getByLabelText('$2,000,000'))
    await pass(500)
    change('Start date', '2027-01-20')
    await pass(500)
    expect(answers).toHaveLength(2)

    // The second answer arrives first, and the first one after that.
    answers[1]!(Response.json(priced('300.00')))
    await showsTotal('$300.00')
    answers[0]!(Response.json(priced('200.00')))
    await pass(1_000)

    expect(total()).toBe('Total for the year: $300.00')
    expect(pricePanel().textContent).not.toContain('$200.00')
  })

  it('keeps the last price on screen, marked as being updated, and does not let anyone issue it', async () => {
    const { held, answers } = heldQuotes()
    await openPage({ [QUOTE]: [json(200, priced('100.00')), held] })
    await chooseCustomer()
    await showsTotal('$100.00')
    expect(issueButton().disabled).toBe(false)

    fireEvent.click(screen.getByLabelText('$2,000,000'))

    const isMarked = () => {
      expect(total()).toBe('Updating the price')
      expect(within(pricePanel()).getByText('Updating')).toBeTruthy()
      expect(pricePanel().textContent).toContain('$100.00')
      expect(pricePanel().querySelector('[aria-busy=true]')).toBeTruthy()
      expect(issueButton().disabled).toBe(true)
    }
    isMarked()
    await pass(500)
    isMarked()
    answers[0]!(Response.json(priced('300.00')))

    await showsTotal('$300.00')
    expect(pricePanel().textContent).not.toContain('$100.00')
    expect(issueButton().disabled).toBe(false)
  })

  it('takes the price away when the new terms have none', async () => {
    const refused = apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', { startDate: 'Too early.' })
    await openPage({ [QUOTE]: [json(200, priced('100.00')), refused, json(200, priced('100.00'))] })
    await chooseCustomer()
    await showsTotal('$100.00')

    change('Start date', '2020-01-01')
    expect(await screen.findByText('Too early.')).toBeTruthy()
    expect(pricePanel().textContent).not.toContain('$100.00')

    // The error belongs to the old date and leaves as soon as the date changes.
    change('Start date', '2027-01-20')
    expect(screen.queryByText('Too early.')).toBeNull()
    await showsTotal('$100.00')
  })

  it('offers to try again when the price cannot be asked', async () => {
    const broken = apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side. Please try again.')
    await openPage({ [QUOTE]: [broken, json(200, quote)] })
    await chooseCustomer()

    const alert = await within(pricePanel()).findByRole('alert')
    expect(alert.textContent).toContain('Something went wrong on our side.')
    press('Try again')

    await showsTotal('$7,300.00')
  })
})

describe('creating a customer on the way', () => {
  function fillIn({ sales = '500,000', email = 'owner@maplestreet.example' } = {}) {
    change('Business name', 'Maple Street Diner')
    fireEvent.click(screen.getByLabelText('Restaurant'))
    change('Yearly sales', sales)
    change('Contact email', email)
  }

  it('starts with the form when there is no customer, then continues with the new one', async () => {
    const { api } = await openPage({ [CUSTOMERS]: [json(200, []), json(200, [diner])], [CREATE]: [json(201, diner)] })
    await screen.findByRole('form', { name: 'New customer' })
    expect(screen.queryByRole('button', { name: 'Choose an existing customer' })).toBeNull()

    fillIn()
    press('Create customer')

    const picker = await screen.findByRole<HTMLInputElement>('combobox', { name: 'Customer' })
    expect(picker.value).toBe('Maple Street Diner')
    expect(document.activeElement).toBe(picker)
    expect(screen.getByRole('alert').textContent).toBe(
      'Maple Street Diner is created. They log in with owner@maplestreet.example and the shared demo password.',
    )
    expect(api.calls.find((call) => call.method === 'POST')?.body).toEqual({
      businessName: 'Maple Street Diner',
      businessType: 'RESTAURANT',
      annualSales: '500000.00',
      contactEmail: 'owner@maplestreet.example',
    })
    await waitFor(() => expect(issueButton().disabled).toBe(false))
  })

  it('shows at the email that it already has a login', async () => {
    const taken = 'This email already has a login.'
    await openPage({ [CREATE]: [apiError(409, 'EMAIL_TAKEN', taken, { contactEmail: taken })] })
    fireEvent.click(await screen.findByRole('button', { name: 'Create a new customer' }))

    fillIn()
    press('Create customer')

    await screen.findByText(taken)
    await waitFor(() => expect(document.activeElement).toBe(screen.getByLabelText('Contact email')))
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.getByLabelText<HTMLInputElement>('Business name').value).toBe('Maple Street Diner')
  })

  it('explains sales that are not an amount, without asking the server', async () => {
    const { api } = await openPage({})
    fireEvent.click(await screen.findByRole('button', { name: 'Create a new customer' }))

    fillIn({ sales: 'half a million' })
    press('Create customer')

    expect(await screen.findByText('Enter an amount in dollars, for example 500,000.')).toBeTruthy()
    expect(document.activeElement).toBe(screen.getByLabelText('Yearly sales'))
    expect(api.count(CREATE)).toBe(0)
  })

  it('explains an email that is too long instead of cutting it off', async () => {
    const { api } = await openPage({ [CREATE]: [json(201, diner)] })
    fireEvent.click(await screen.findByRole('button', { name: 'Create a new customer' }))
    const longest = `${'a'.repeat(100 - '@maple.example'.length)}@maple.example`

    fillIn({ email: `a${longest}` })
    press('Create customer')

    expect(await screen.findByText('Use at most 100 characters.')).toBeTruthy()
    expect(document.activeElement).toBe(screen.getByLabelText('Contact email'))
    expect(api.count(CREATE)).toBe(0)

    change('Contact email', ` ${longest} `)
    press('Create customer')
    await waitFor(() => expect(api.count(CREATE)).toBe(1))
    expect(api.calls.find((call) => call.path === '/api/customers' && call.method === 'POST')?.body).toMatchObject({
      contactEmail: longest,
    })
  })

  it('tidies up the sales when leaving the input', async () => {
    await openPage({})
    fireEvent.click(await screen.findByRole('button', { name: 'Create a new customer' }))

    change('Yearly sales', '$500000')
    fireEvent.blur(screen.getByLabelText('Yearly sales'))

    expect(screen.getByLabelText<HTMLInputElement>('Yearly sales').value).toBe('500,000.00')
  })

  it('goes back to the list of customers', async () => {
    await openPage({})
    fireEvent.click(await screen.findByRole('button', { name: 'Create a new customer' }))
    expect(screen.queryByRole('combobox', { name: 'Customer' })).toBeNull()

    press('Choose an existing customer')

    expect(document.activeElement).toBe(screen.getByRole('combobox', { name: 'Customer' }))
  })
})
