import { fireEvent, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, loggedOut, networkError, policyholder, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { activePolicy, aDocument, unpaidPolicy, unsignedPolicy, withdrawnAfterSigning, withdrawnPolicy } from '../test/samples'
import type { Policy } from '../policies/policies'

const ME = 'GET /api/auth/me'
const POLICY = 'GET /api/policies/1'
const CHECK = 'POST /api/documents/11/refresh-signature'
const LOGIN = 'POST /api/auth/login'

const title = (name: string) => screen.findByRole('heading', { name, level: 1 })
const answer = (status: string, policy: Policy) => json(200, { status, policyId: 1, policyStatus: policy.status })

function comeBack(routes: Record<string, Answer[]>, user = policyholder) {
  const api = fakeApi({ [ME]: [json(200, user)], ...routes })
  return { api, ...renderApp('/documents/11/signed') }
}

describe('coming back from DocuSign', () => {
  it('asks the server once, and leads to paying when the document is signed', async () => {
    const { api } = comeBack({ [CHECK]: [answer('SIGNED', unpaidPolicy)], [POLICY]: [json(200, unpaidPolicy)] })

    await title('The document is signed')
    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
    expect(api.count(CHECK)).toBe(1)
  })

  it('offers to sign or to check again when DocuSign has no signature yet', async () => {
    comeBack({
      [CHECK]: [answer('PENDING', unsignedPolicy), answer('SIGNED', unpaidPolicy)],
      [POLICY]: [json(200, unsignedPolicy), json(200, unpaidPolicy)],
    })

    await title('The document is not signed yet')
    expect(await screen.findByRole('button', { name: 'Sign in DocuSign' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'I signed, check again' }))

    await title('The document is signed')
    expect(await screen.findByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
  })

  it('changes to the signed result when the sign button finds the signature', async () => {
    comeBack({
      [CHECK]: [answer('PENDING', unsignedPolicy), answer('SIGNED', unpaidPolicy)],
      [POLICY]: [json(200, unsignedPolicy), json(200, unpaidPolicy)],
      'POST /api/documents/11/sign': [json(200, { status: 'SIGNED', url: null })],
    })
    await title('The document is not signed yet')

    fireEvent.click(await screen.findByRole('button', { name: 'Sign in DocuSign' }))

    await title('The document is signed')
    expect(await screen.findByText('You already signed this. Next, pay for your policy.')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Pay $9,125.00' })).toBeTruthy()
  })

  it('lets someone who declined start again', async () => {
    const declined = { ...unsignedPolicy, documents: [aDocument({ status: 'DECLINED' })] }
    comeBack({ [CHECK]: [answer('DECLINED', declined)], [POLICY]: [json(200, declined)] })

    await title('Signing was declined')
    expect(await screen.findByRole('heading', { name: 'Start again if you change your mind' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign in DocuSign' })).toBeTruthy()
  })

  it('says so when the policy was withdrawn in the meantime', async () => {
    comeBack({ [CHECK]: [answer('CLOSED', withdrawnPolicy)], [POLICY]: [json(200, withdrawnPolicy)] })

    await title('This document needs no signature any more')
    expect(await screen.findByRole('heading', { name: 'This policy was withdrawn' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Sign in DocuSign' })).toBeNull()
  })

  it('does not ask for money again when the policy is already paid', async () => {
    comeBack({ [CHECK]: [answer('SIGNED', activePolicy)], [POLICY]: [json(200, activePolicy)] })

    expect(await screen.findByRole('heading', { name: 'You are covered' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay/ })).toBeNull()
  })

  it.each([
    [
      'DocuSign does not answer',
      apiError(502, 'DOCUSIGN_UNAVAILABLE', 'DocuSign did not answer. Nothing was changed. Please try again.'),
      'DocuSign did not answer.',
    ],
    ['the server does not answer', networkError, 'Check your connection'],
  ])('offers to try again when %s', async (_name, failure, message) => {
    comeBack({ [CHECK]: [failure, answer('SIGNED', unpaidPolicy)], [POLICY]: [json(200, unpaidPolicy)] })

    await title('We could not check the signature')
    expect(screen.getByRole('alert').textContent).toContain(message)
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

    await title('The document is signed')
  })

  it.each([
    ['/documents/11/signed', apiError(404, 'NOT_FOUND', 'We could not find this.')],
    ['/documents/..%2F..%2Fauth%2Flogout%3F/signed', undefined],
  ])('shows nothing of a document that is not theirs: %s', async (address, refused) => {
    const api = fakeApi({ [ME]: [json(200, policyholder)], ...(refused && { [CHECK]: [refused] }) })
    renderApp(address)

    await title('Document not found')
    expect(api.calls.filter((call) => call.method === 'POST')).toHaveLength(refused ? 1 : 0)
  })

  it('continues here after a login when the session ended meanwhile', async () => {
    fakeApi({
      [ME]: [loggedOut],
      [LOGIN]: [json(200, policyholder)],
      [CHECK]: [answer('SIGNED', unpaidPolicy)],
      [POLICY]: [json(200, unpaidPolicy)],
    })
    renderApp('/documents/11/signed')
    await title('Log in')

    fireEvent.submit(screen.getByRole('form', { name: 'Log in' }))

    await title('The document is signed')
  })

  it('does not tell a broker to sign when nobody has signed yet', async () => {
    comeBack({ [CHECK]: [answer('PENDING', unsignedPolicy)], [POLICY]: [json(200, unsignedPolicy)] }, broker)

    await title('The document is not signed yet')
    expect(await screen.findByRole('button', { name: 'Check again' })).toBeTruthy()
    expect(document.body.textContent).not.toMatch(/You can sign|I signed/)
  })

  it('keeps the signature of a policy that was withdrawn', async () => {
    comeBack({ [CHECK]: [answer('SIGNED', withdrawnAfterSigning)], [POLICY]: [json(200, withdrawnAfterSigning)] })

    await title('The document is signed')
    expect(await screen.findByRole('heading', { name: 'This policy was withdrawn' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay|Sign/ })).toBeNull()
  })

  it('never offers a broker to sign or pay', async () => {
    comeBack({ [CHECK]: [answer('SIGNED', unpaidPolicy)], [POLICY]: [json(200, unpaidPolicy)] }, broker)

    expect(await screen.findByRole('heading', { name: 'Waiting for the customer to pay' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Pay|Sign/ })).toBeNull()
  })
})
