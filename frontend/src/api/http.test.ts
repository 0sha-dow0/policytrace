import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiError, fakeApi, hang, html, json, loggedOut, networkError, noContent, type Answer } from '../test/fakeApi'
import { ApiError, apiGet, apiPost, ServerAsleepError } from './http'

const ME = 'GET /api/auth/me'
const LOGOUT = 'POST /api/auth/logout'
const csrfRefused = apiError(403, 'CSRF_TOKEN_INVALID', 'Your security token is missing or expired.')

function setCookie(value: string) {
  document.cookie = `XSRF-TOKEN=${value}; path=/`
}

describe('CSRF', () => {
  it('sends the cookie value back in the header', async () => {
    setCookie('abc')
    const api = fakeApi({ [LOGOUT]: [noContent] })

    await apiPost('/auth/logout')

    expect(api.calls).toEqual([{ method: 'POST', path: '/api/auth/logout', csrf: 'abc', body: undefined }])
  })

  it('reads the cookie right before each POST, not once', async () => {
    const api = fakeApi({ [LOGOUT]: [noContent] }, { setsCookie: false })

    setCookie('first')
    await apiPost('/auth/logout')
    setCookie('second')
    await apiPost('/auth/logout')

    expect(api.calls.map((call) => call.csrf)).toEqual(['first', 'second'])
  })

  it('asks who is signed in first when the cookie is missing', async () => {
    const api = fakeApi({ [ME]: [loggedOut], [LOGOUT]: [noContent] })

    await apiPost('/auth/logout')

    expect(api.calls.map((call) => `${call.method} ${call.path}`)).toEqual([ME, LOGOUT])
    expect(api.calls[1]?.csrf).toBe('token-1')
  })

  it('renews the cookie and tries once more when the token is refused', async () => {
    setCookie('old')
    const renewCookie: Answer = (call, signal) => {
      setCookie('new')
      return loggedOut(call, signal)
    }
    const api = fakeApi({ [ME]: [renewCookie], [LOGOUT]: [csrfRefused, noContent] }, { setsCookie: false })

    await apiPost('/auth/logout')

    expect(api.calls.map((call) => call.csrf)).toEqual(['old', null, 'new'])
  })

  it('never tries a third time', async () => {
    setCookie('old')
    const api = fakeApi({ [ME]: [loggedOut], [LOGOUT]: [csrfRefused] })

    await expect(apiPost('/auth/logout')).rejects.toMatchObject({ code: 'CSRF_TOKEN_INVALID' })

    expect(api.count(LOGOUT)).toBe(2)
  })

  it('does not repeat a POST for any other error', async () => {
    setCookie('abc')
    const api = fakeApi({ [LOGOUT]: [apiError(403, 'FORBIDDEN', 'You do not have access to this.')] })

    await expect(apiPost('/auth/logout')).rejects.toMatchObject({ code: 'FORBIDDEN' })

    expect(api.count(LOGOUT)).toBe(1)
  })
})

describe('answers', () => {
  it('turns an API error into its code, message and fields', async () => {
    const fields = { email: 'Enter a valid email.' }
    fakeApi({ [ME]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', fields)] })

    const error = await apiGet('/auth/me').catch((reason: unknown) => reason)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({
      status: 400,
      code: 'VALIDATION_FAILED',
      message: 'Please fix the highlighted fields.',
      fields,
    })
  })

  it.each([
    ['an HTML page with status 200', html(200)],
    ['an HTML page with status 503', html(503)],
    ['an empty 502', () => new Response('', { status: 502 })],
    ['JSON that is not from the API', json(504, { error: 'gateway timeout' })],
    ['a network error', networkError],
  ])('treats %s as a sleeping server', async (_name, answer) => {
    fakeApi({ [ME]: [answer] })

    await expect(apiGet('/auth/me')).rejects.toBeInstanceOf(ServerAsleepError)
  })
})

describe('requests that hang', () => {
  afterEach(() => vi.useRealTimers())

  it('gives up on a POST after 90 seconds without repeating it', async () => {
    vi.useFakeTimers()
    setCookie('abc')
    const api = fakeApi({ [LOGOUT]: [hang] })

    const result = expect(apiPost('/auth/logout')).rejects.toBeInstanceOf(ServerAsleepError)
    await vi.advanceTimersByTimeAsync(90_000)
    await result

    expect(api.count(LOGOUT)).toBe(1)
  })
})
