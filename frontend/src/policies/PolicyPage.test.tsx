import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { browser } from '../api/leave'
import { apiError, broker, fakeApi, hang, html, json, networkError, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import {
  activePolicy,
  aDocument,
  declinedCard,
  payingPolicy,
  signed,
  summaryOf,
  unpaidPolicy,
  unsignedPolicy,
  withdrawnAfterSigning,
  withdrawnPolicy,
} from '../test/samples'

const ME = 'GET /api/auth/me'
const LIST = 'GET /api/policies'
const POLICY = 'GET /api/policies/1'
const WITHDRAW = 'POST /api/policies/1/withdraw'
const PAPER = 'POST /api/documents/11/paper-signature'
const REFRESH = 'POST /api/documents/11/refresh-signature'
const SIGN = 'POST /api/documents/11/sign'
const PAY = 'POST /api/policies/1/payments'

const button = (name: string | RegExp) => screen.getByRole<HTMLButtonElement>('button', { name })
const press = (name: string | RegExp) => fireEvent.click(button(name))
const dialog = () => within(screen.getByRole('dialog'))
const nextStep = (name: string) => screen.findByRole('heading', { name })

function openAs(user: typeof broker, routes: Record<string, Answer[]>) {
  const api = fakeApi({ [ME]: [json(200, user)], ...routes })
  return { api, ...renderApp('/policies/1') }
}

describe('what a policy shows', () => {
  it('has status, coverages, amount due with formulas, documents and details', async () => {
    openAs(broker, { [POLICY]: [json(200, unpaidPolicy)] })

    expect(await screen.findByRole('heading', { name: 'Policy GL-100001', level: 1 })).toBeTruthy()
    expect(screen.getByText('Waiting for payment')).toBeTruthy()
    const due = screen.getByRole('table', { name: 'Amount due' })
    expect(within(due).getAllByRole('row').map((row) => row.textContent)).toEqual([
      'ChargeAmount',
      'General liability$7,300.00 x 365 / 365 days = $7,300.00Charged on Dec 26, 2026$7,300.00',
      'Hired and non-owned auto$1,825.00 x 365 / 365 days = $1,825.00Charged on Dec 26, 2026$1,825.00',
      'Total due$9,125.00',
    ])
    expect(screen.getByRole('region', { name: 'Coverage' }).textContent).toContain('The premium is the yearly price')
    expect(screen.getByRole('region', { name: 'Documents' }).textContent).toContain('Signed in DocuSign, Dec 26, 2026')
    const details = screen.getByRole('region', { name: 'Details' }).textContent
    expect(details).toContain('Dec 26, 2026 to Dec 26, 2027')
    expect(details).toContain('$1,000,000')
    expect(details).toContain('$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00')
  })

  it.each([
    ['unsigned', unsignedPolicy, 'Total per year$9,125.00'],
    ['unpaid', unpaidPolicy, 'Total per year$9,125.00'],
    ['active', activePolicy, 'Total per year$9,125.00'],
    ['withdrawn', withdrawnPolicy, 'Total per yearWithout withdrawn coverage$0.00'],
  ])('shows the total per year of a policy that is %s', async (_name, policy, total) => {
    openAs(broker, { [POLICY]: [json(200, policy)] })

    const coverage = await screen.findByRole('table', { name: 'Coverage' })
    expect(within(coverage).getAllByRole('row').at(-1)?.textContent).toBe(total)
  })

  it('never shows a reversal like a charge, and explains lines that add up to zero', async () => {
    openAs(broker, { [POLICY]: [json(200, withdrawnAfterSigning)] })

    const due = await screen.findByRole('table', { name: 'Amount due' })
    expect(within(due).getAllByRole('row').map((row) => row.textContent)).toEqual([
      'ChargeAmount',
      'General liability$7,300.00 x 365 / 365 days = $7,300.00Charged on Dec 26, 2026$7,300.00',
      'Hired and non-owned auto$1,825.00 x 365 / 365 days = $1,825.00Charged on Dec 26, 2026$1,825.00',
      'Reversal: General liabilityTakes back: $7,300.00 x 365 / 365 days = $7,300.00Reversed on Dec 26, 2026-$7,300.00',
      'Reversal: Hired and non-owned autoTakes back: $1,825.00 x 365 / 365 days = $1,825.00' +
        'Reversed on Dec 26, 2026-$1,825.00',
      'Total due$0.00',
    ])
    expect(screen.getByRole('region', { name: 'Amount due' }).textContent).toContain(
      'Nothing is due. A charge is never deleted. It is taken back with a second line, and together they are zero.',
    )
    // What was signed stays signed.
    expect(screen.getByRole('region', { name: 'Documents' }).textContent).toContain('Signed in DocuSign, Dec 26, 2026')
  })

  it('names a corrected charge', async () => {
    const [charge] = unpaidPolicy.openLines
    const rebill = { ...charge!, id: 60, type: 'REBILL' }
    openAs(broker, { [POLICY]: [json(200, { ...unpaidPolicy, openLines: [rebill] })] })

    const due = await screen.findByRole('table', { name: 'Amount due' })
    expect(within(due).getAllByRole('row')[1]?.textContent).toBe(
      'Corrected charge: General liability$7,300.00 x 365 / 365 days = $7,300.00Charged on Dec 26, 2026$7,300.00',
    )
    expect(screen.queryByText(/Nothing is due/)).toBeNull()
  })

  it.each([
    ['broker', broker],
    ['policyholder', policyholder],
  ])('still shows the amount as due to the %s while a payment is under way', async (_name, user) => {
    openAs(user, { [POLICY]: [json(200, payingPolicy)] })
    await screen.findByRole('heading', { name: 'Payments' })

    expect(screen.getAllByText('Amount due')).toHaveLength(2)
    expect(screen.getByRole('region', { name: 'Amount due' }).textContent).toBe(
      'Amount due$9,125.00 is still unpaid. A payment was started and is not complete yet.',
    )
  })

  it('lists every payment with its status, card and reason', async () => {
    openAs(broker, { [POLICY]: [json(200, { ...activePolicy, payments: [declinedCard, ...activePolicy.payments] })] })

    const payments = await screen.findByRole('table', { name: 'Payments' })
    const rows = within(payments).getAllByRole('row').map((row) => row.textContent?.replace(/\s/g, ' '))
    expect(rows).toEqual([
      'PaymentAmount',
      'SuccessfulDec 26, 2026, 10:03 AM PTVisa ending in 4242$9,125.00',
      'FailedDec 26, 2026, 10:02 AM PTVisa ending in 0002Your card was declined.$9,125.00',
    ])
  })

  it('marks a paper signature as simulated', async () => {
    const onPaper = aDocument({ status: 'SIGNED', method: 'PAPER', signedAt: '2026-12-26T18:00:00Z' })
    openAs(broker, { [POLICY]: [json(200, { ...unpaidPolicy, documents: [onPaper] })] })

    expect(await screen.findByText(/^Signed on paper \(simulated\)/)).toBeTruthy()
  })

  it('shows a document in a frame that cannot run scripts', async () => {
    const content = '<h1>Policy</h1><script>alert(1)</script>'
    openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy)],
      'GET /api/policies/1/documents': [json(200, [{ ...signed, content }])],
    })
    await nextStep('Pay to make your policy active')

    press('Read General liability policy GL-100001')

    const frame = await screen.findByTitle<HTMLIFrameElement>('General liability policy GL-100001')
    expect(frame.getAttribute('sandbox')).toBe('')
    expect(frame.getAttribute('srcdoc')).toBe(content)
    fireEvent.click(dialog().getByRole('button', { name: 'Close' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('says so when the policy is not there or belongs to someone else', async () => {
    openAs(policyholder, { [POLICY]: [apiError(404, 'NOT_FOUND', 'We could not find this.')] })

    expect(await screen.findByRole('heading', { name: 'Policy not found' })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Go to the start page' })).toBeTruthy()
  })

  it.each(['abc', '0', '..%2Fauth%2Flogout%3F'])('sends no request for the address /policies/%s', async (id) => {
    const api = fakeApi({ [ME]: [json(200, broker)] })
    renderApp(`/policies/${id}`)

    expect(await screen.findByRole('heading', { name: 'Policy not found' })).toBeTruthy()
    expect(api.calls.map((call) => call.path)).toEqual(['/api/auth/me'])
  })
})

describe('the broker', () => {
  it('sees who has to act next, and never sign or pay', async () => {
    openAs(broker, { [POLICY]: [json(200, unsignedPolicy)] })

    await nextStep('Waiting for the customer to sign')
    expect(screen.getByText(/logs in with owner@maplestreet.example and the shared demo password/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Sign in|Pay/ })).toBeNull()
  })

  it.each([
    ['active', activePolicy],
    ['withdrawn', withdrawnPolicy],
  ])('has no actions left on a policy that is %s', async (_name, policy) => {
    openAs(broker, { [POLICY]: [json(200, policy)] })
    await screen.findByRole('heading', { name: 'Coverage' })

    const names = screen.getAllByRole('button').map((one) => one.textContent)
    expect(names).toEqual(['Log out', 'Read General liability policy GL-100001'])
  })

  it('withdraws a policy with a reason, and the page and the list show it without a reload', async () => {
    const { api } = openAs(broker, {
      [POLICY]: [json(200, unpaidPolicy), json(200, withdrawnPolicy)],
      [LIST]: [json(200, [summaryOf(withdrawnPolicy)])],
      [WITHDRAW]: [json(200, withdrawnPolicy)],
    })
    await nextStep('Waiting for the customer to pay')

    press('Withdraw policy')
    fireEvent.change(dialog().getByLabelText('Reason'), { target: { value: 'Wrong start date.' } })
    fireEvent.click(dialog().getByRole('button', { name: 'Withdraw policy' }))

    const heading = await nextStep('This policy was withdrawn')
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    // The button that opened the dialog is gone, so the focus goes to the new state.
    await waitFor(() => expect(document.activeElement).toBe(heading))
    const sent = api.calls.find((call) => call.path.endsWith('/withdraw'))
    expect(sent?.body).toEqual({ version: 2, reason: 'Wrong start date.' })
    expect(sent?.idempotencyKey).toMatch(/^[0-9a-f-]{36}$/)

    fireEvent.click(screen.getByRole('link', { name: 'All policies' }))
    expect(await screen.findByRole('table', { name: 'Policies' })).toBeTruthy()
    expect(screen.getByText('Withdrawn')).toBeTruthy()
  })

  it('shows a missing reason at the input', async () => {
    const fields = { reason: 'Enter a reason.' }
    openAs(broker, {
      [POLICY]: [json(200, unpaidPolicy)],
      [WITHDRAW]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', fields)],
    })
    await nextStep('Waiting for the customer to pay')

    press('Withdraw policy')
    fireEvent.click(dialog().getByRole('button', { name: 'Withdraw policy' }))

    await screen.findByText('Enter a reason.')
    const input = dialog().getByLabelText('Reason')
    expect(input.getAttribute('aria-invalid')).toBe('true')
    expect(input.getAttribute('aria-describedby')).toContain('reason-error')
    expect(document.activeElement).toBe(input)
  })

  it('offers to reload when the policy changed, and then shows the new state', async () => {
    const changed = 'This policy changed since you opened it. Please reload.'
    const { api } = openAs(broker, {
      [POLICY]: [json(200, unpaidPolicy), json(200, payingPolicy)],
      [WITHDRAW]: [apiError(409, 'POLICY_CHANGED', changed)],
    })
    await nextStep('Waiting for the customer to pay')

    press('Withdraw policy')
    fireEvent.click(dialog().getByRole('button', { name: 'Withdraw policy' }))
    expect((await dialog().findByRole('alert')).textContent).toContain(changed)
    expect(api.count(POLICY)).toBe(1)
    press('Reload')

    expect(await screen.findByText(/has started a payment of \$9,125.00 and has not finished it/)).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('explains that a customer who has just paid cannot be withdrawn', async () => {
    const paid = 'The customer has just paid. The policy is active and can no longer be withdrawn.'
    openAs(broker, {
      [POLICY]: [json(200, payingPolicy), json(200, activePolicy)],
      [WITHDRAW]: [apiError(409, 'POLICY_ALREADY_PAID', paid)],
    })
    await nextStep('Waiting for the customer to pay')

    press('Withdraw policy')
    fireEvent.click(dialog().getByRole('button', { name: 'Withdraw policy' }))

    expect((await dialog().findByRole('alert')).textContent).toBe(paid)
    // The page behind the dialog is up to date, and there is nothing left to confirm.
    await waitFor(() => expect(dialog().queryByRole('button', { name: 'Withdraw policy' })).toBeNull())
    fireEvent.click(dialog().getByRole('button', { name: 'Close' }))
    expect(await nextStep('This policy is active')).toBeTruthy()
  })

  it('repeats a withdrawal with the same key after no answer, and with a new one after an answer', async () => {
    const stripe = 'Stripe did not answer. Nothing was changed. Please try again.'
    const { api } = openAs(broker, {
      [POLICY]: [json(200, payingPolicy)],
      [WITHDRAW]: [networkError, apiError(502, 'STRIPE_UNAVAILABLE', stripe), json(200, withdrawnPolicy)],
    })
    await nextStep('Waiting for the customer to pay')

    press('Withdraw policy')
    fireEvent.change(dialog().getByLabelText('Reason'), { target: { value: 'Not needed.' } })
    fireEvent.click(dialog().getByRole('button', { name: 'Withdraw policy' }))
    expect((await dialog().findByRole('alert')).textContent).toContain('It will not happen twice.')
    press('Try again')
    expect(await dialog().findByText(stripe)).toBeTruthy()
    press('Try again')
    await waitFor(() => expect(api.count(WITHDRAW)).toBe(3))

    const [first, second, third] = api.calls.filter((call) => call.path.endsWith('/withdraw')).map((call) => call.idempotencyKey)
    expect(second).toBe(first)
    expect(third).not.toBe(first)
  })

  it('records a paper signature', async () => {
    const { api } = openAs(broker, {
      [POLICY]: [json(200, unsignedPolicy), json(200, unpaidPolicy)],
      [PAPER]: [json(200, unpaidPolicy)],
    })
    await nextStep('Waiting for the customer to sign')

    press('Record a paper signature')
    expect(screen.getByRole('dialog', { name: 'Record a paper signature (simulated)' })).toBeTruthy()
    fireEvent.change(dialog().getByLabelText('Reason'), { target: { value: 'Signed at our office.' } })
    press('Record signature')

    expect(await nextStep('Waiting for the customer to pay')).toBeTruthy()
    const sent = api.calls.find((call) => call.path.endsWith('/paper-signature'))
    expect(sent).toMatchObject({ body: { version: 1, reason: 'Signed at our office.' } })
    expect(sent?.idempotencyKey).toBeTruthy()
  })

  it.each([
    ['PENDING', unsignedPolicy, 'The document is not signed yet.'],
    ['SIGNED', unpaidPolicy, 'The document is signed.'],
    [
      'DECLINED',
      { ...unsignedPolicy, documents: [aDocument({ status: 'DECLINED' })] },
      'The customer declined to sign.',
    ],
  ])('refreshes the signature and says how it stands: %s', async (status, after, message) => {
    openAs(broker, {
      [POLICY]: [json(200, unsignedPolicy), json(200, after)],
      [REFRESH]: [json(200, { status, policyId: 1, policyStatus: after.status })],
    })
    await nextStep('Waiting for the customer to sign')

    press('Refresh signature')

    const answer = await screen.findByRole('alert')
    expect(answer.textContent).toBe(message)
    expect(document.activeElement).toBe(answer)
  })
})

describe('the policyholder', () => {
  it('never sees what only a broker can do', async () => {
    openAs(policyholder, { [POLICY]: [json(200, unsignedPolicy)] })
    await nextStep('Read and sign your policy')

    expect(screen.queryByRole('button', { name: /Withdraw|paper|Refresh/ })).toBeNull()
    expect(screen.queryByRole('link', { name: /New policy|All policies/ })).toBeNull()
  })

  it('has no page for new policies', async () => {
    fakeApi({ [ME]: [json(200, policyholder)] })
    renderApp('/policies/new')

    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeTruthy()
  })

  it('goes to DocuSign to sign, and cannot press twice', async () => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    const url = 'https://demo.docusign.net/Signing/?t=1'
    const { api } = openAs(policyholder, { [POLICY]: [json(200, unsignedPolicy)], [SIGN]: [json(200, { status: 'PENDING', url })] })
    await nextStep('Read and sign your policy')

    const sign = button('Sign in DocuSign')
    fireEvent.click(sign)
    fireEvent.click(sign)

    await waitFor(() => expect(goTo).toHaveBeenCalledExactlyOnceWith(url))
    expect(api.count(SIGN)).toBe(1)
    // Still busy, because the browser takes a moment to leave.
    expect(sign.disabled).toBe(true)
    expect(screen.getByText('Opening DocuSign. This can take a few seconds.')).toBeTruthy()
  })

  it('goes on to paying when DocuSign already has the signature', async () => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    openAs(policyholder, {
      [POLICY]: [json(200, unsignedPolicy), json(200, unpaidPolicy)],
      [SIGN]: [json(200, { status: 'SIGNED', url: null })],
    })
    await nextStep('Read and sign your policy')

    press('Sign in DocuSign')

    const message = await screen.findByRole('alert')
    expect(message.textContent).toBe('You already signed this. Next, pay for your policy.')
    expect(document.activeElement).toBe(message)
    expect(button('Pay $9,125.00').disabled).toBe(false)
    expect(screen.queryByRole('button', { name: 'Sign in DocuSign' })).toBeNull()
    expect(goTo).not.toHaveBeenCalled()
  })

  it('is not told to pay when it was all done in another tab', async () => {
    openAs(policyholder, {
      [POLICY]: [json(200, unsignedPolicy), json(200, activePolicy)],
      [SIGN]: [json(200, { status: 'SIGNED', url: null })],
    })
    await nextStep('Read and sign your policy')

    press('Sign in DocuSign')

    await nextStep('You are covered')
    expect(screen.queryByText(/Next, pay for your policy/)).toBeNull()
  })

  it('can press again after coming back with the Back button', async () => {
    vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    const url = 'https://checkout.stripe.com/c/pay/1'
    openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy), json(200, payingPolicy)],
      [PAY]: [json(201, { id: 21, url })],
    })
    await nextStep('Pay to make your policy active')
    press('Pay $9,125.00')
    await waitFor(() => expect(browser.goTo).toHaveBeenCalled())

    fireEvent(window, Object.assign(new Event('pageshow'), { persisted: true }))

    await screen.findByRole('heading', { name: 'Finish your payment' })
    expect(button('Continue paying').disabled).toBe(false)
  })

  it('goes to Stripe to pay, with a key', async () => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    const url = 'https://checkout.stripe.com/c/pay/cs_test_1#abc'
    const { api } = openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy)],
      [PAY]: [json(201, { id: 21, url })],
    })
    await nextStep('Pay to make your policy active')

    press('Pay $9,125.00')

    await waitFor(() => expect(goTo).toHaveBeenCalledExactlyOnceWith(url))
    const sent = api.calls.find((call) => call.path.endsWith('/payments'))
    expect(sent?.body).toBeUndefined()
    expect(sent?.idempotencyKey).toBeTruthy()
  })

  it.each(['javascript:alert(1)', 'http://checkout.stripe.com/', 'data:text/html,hi'])(
    'does not follow %s',
    async (url) => {
      const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})
      openAs(policyholder, { [POLICY]: [json(200, unpaidPolicy)], [PAY]: [json(201, { id: 21, url })] })
      await nextStep('Pay to make your policy active')

      press('Pay $9,125.00')

      expect((await screen.findByRole('alert')).textContent).toContain('was not opened')
      expect(goTo).not.toHaveBeenCalled()
      expect(button('Pay $9,125.00').disabled).toBe(false)
    },
  )

  it('sees why Stripe or DocuSign did not work, and can try again', async () => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    const message = 'DocuSign did not answer. Nothing was changed. Please try again.'
    const url = 'https://demo.docusign.net/Signing/?t=2'
    openAs(policyholder, {
      [POLICY]: [json(200, unsignedPolicy)],
      [SIGN]: [apiError(502, 'DOCUSIGN_UNAVAILABLE', message), json(200, { status: 'PENDING', url })],
    })
    await nextStep('Read and sign your policy')

    press('Sign in DocuSign')
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toContain(message)
    expect(document.activeElement).toBe(alert)
    // A real answer, so nobody is told that the server is starting.
    expect(screen.queryByText(/Starting the demo server/)).toBeNull()
    press('Try again')

    await waitFor(() => expect(goTo).toHaveBeenCalledWith(url))
  })

  it('keeps the key when a payment is repeated after no answer', async () => {
    vi.spyOn(browser, 'goTo').mockImplementation(() => {})
    const { api } = openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy)],
      [PAY]: [html(502), json(201, { id: 21, url: 'https://checkout.stripe.com/c/pay/1' })],
    })
    await nextStep('Pay to make your policy active')

    press('Pay $9,125.00')
    await screen.findByRole('alert')
    press('Try again')
    await waitFor(() => expect(browser.goTo).toHaveBeenCalled())

    const keys = api.calls.filter((call) => call.path.endsWith('/payments')).map((call) => call.idempotencyKey)
    expect(keys).toHaveLength(2)
    expect(keys[1]).toBe(keys[0])
  })

  it('sees why the last card did not work', async () => {
    openAs(policyholder, { [POLICY]: [json(200, { ...payingPolicy, payments: [declinedCard, ...payingPolicy.payments] })] })

    await nextStep('Finish your payment')
    expect(screen.getByRole('alert').textContent).toBe('Your last try did not go through. Your card was declined.')
    expect(button('Continue paying')).toBeTruthy()
  })

  it('sees one message, not two, when Stripe did not answer', async () => {
    const message = 'Stripe did not answer. Nothing was changed. Please try again.'
    const failed = { ...declinedCard, cardBrand: null, cardLast4: null, reason: 'Stripe did not answer.' }
    const { api } = openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy), json(200, { ...unpaidPolicy, payments: [failed] })],
      [PAY]: [apiError(502, 'STRIPE_UNAVAILABLE', message)],
    })
    await nextStep('Pay to make your policy active')

    press('Pay $9,125.00')

    // The page also asks for the policy again, because the failed try is now part of it.
    expect(await screen.findByText('Failed')).toBeTruthy()
    expect(api.count(POLICY)).toBe(2)
    expect(screen.getAllByRole('alert').map((one) => one.textContent)).toEqual([`${message}Try again`])
  })

  it('can start again after declining to sign', async () => {
    const declined = { ...unsignedPolicy, documents: [aDocument({ status: 'DECLINED' })] }
    openAs(policyholder, { [POLICY]: [json(200, declined)] })

    await nextStep('Start again if you change your mind')
    expect(button('Sign in DocuSign')).toBeTruthy()
  })

  it('gets the new state when the page was out of date', async () => {
    const message = 'There is nothing to pay on this policy.'
    openAs(policyholder, {
      [POLICY]: [json(200, unpaidPolicy), json(200, activePolicy)],
      [PAY]: [apiError(409, 'NOT_POSSIBLE_NOW', message)],
    })
    await nextStep('Pay to make your policy active')

    button('Pay $9,125.00').focus()
    press('Pay $9,125.00')

    const heading = await nextStep('You are covered')
    await waitFor(() => expect(document.activeElement).toBe(heading))
  })
})

it('keeps the policy on screen while it is checked again', async () => {
  openAs(broker, { [POLICY]: [json(200, unsignedPolicy), hang], [REFRESH]: [hang] })
  await nextStep('Waiting for the customer to sign')

  press('Refresh signature')

  await waitFor(() => expect(button('Refresh signature').disabled).toBe(true))
  expect(screen.getByRole('heading', { name: 'Policy GL-100001' })).toBeTruthy()
})
