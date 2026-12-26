import { beforeEach, describe, expect, it } from 'vitest'
import { apiError, fakeApi, html, json, networkError } from '../test/fakeApi'
import { postOnceOnly } from './actionKeys'

const ISSUE = 'POST /api/policies'
const body = { customerId: 1 }
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=abc; path=/'
})

const keysOf = (api: ReturnType<typeof fakeApi>) => api.calls.map((call) => call.idempotencyKey)

describe('the key of an action', () => {
  it('is random and new for each action that got an answer', async () => {
    const api = fakeApi({ [ISSUE]: [json(201, { id: 1 })] })

    await postOnceOnly('/policies', body)
    await postOnceOnly('/policies', body)

    const [first, second] = keysOf(api)
    expect(first).toMatch(UUID)
    expect(second).toMatch(UUID)
    expect(second).not.toBe(first)
  })

  it.each([
    ['a network problem', networkError],
    ['a sleeping server', html(502)],
  ])('stays the same when the action is repeated after %s', async (_name, noAnswer) => {
    const api = fakeApi({ [ISSUE]: [noAnswer, noAnswer, json(201, { id: 1 })] })

    await postOnceOnly('/policies', body).catch(() => {})
    await postOnceOnly('/policies', body).catch(() => {})
    await postOnceOnly('/policies', body)
    await postOnceOnly('/policies', body)

    const [first, second, third, fourth] = keysOf(api)
    expect(second).toBe(first)
    expect(third).toBe(first)
    expect(fourth).not.toBe(first)
  })

  it.each([
    ['a refused request', apiError(409, 'POLICY_CHANGED', 'This policy changed.')],
    ['a 502 written by the API', apiError(502, 'STRIPE_UNAVAILABLE', 'Stripe did not answer.')],
  ])('is new after %s, which is a real answer', async (_name, answer) => {
    const api = fakeApi({ [ISSUE]: [answer] })

    await postOnceOnly('/policies', body).catch(() => {})
    await postOnceOnly('/policies', body).catch(() => {})

    const [first, second] = keysOf(api)
    expect(second).not.toBe(first)
  })

  it('is new when the person changes something, because that is another action', async () => {
    const api = fakeApi({ [ISSUE]: [networkError] })

    await postOnceOnly('/policies', { customerId: 11 }).catch(() => {})
    await postOnceOnly('/policies', { customerId: 12 }).catch(() => {})

    const [first, second] = keysOf(api)
    expect(second).not.toBe(first)
  })

  it('stays the same when only the security token had to be renewed', async () => {
    const refused = apiError(403, 'CSRF_TOKEN_INVALID', 'Your security token is missing or expired.')
    const api = fakeApi({ [ISSUE]: [refused, json(201, { id: 1 })], 'GET /api/auth/me': [json(200, {})] })

    await postOnceOnly('/policies', { customerId: 21 })

    const sent = api.calls.filter((call) => call.method === 'POST').map((call) => call.idempotencyKey)
    expect(sent).toHaveLength(2)
    expect(sent[1]).toBe(sent[0])
  })
})
