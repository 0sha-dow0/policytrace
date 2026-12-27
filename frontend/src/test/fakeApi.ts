import { vi } from 'vitest'
import type { User } from '../api/auth'

export const broker: User = {
  id: 1,
  email: 'broker@policytrace.example',
  role: 'BROKER',
  customerId: null,
  customerName: null,
  demoMode: true,
}

export const policyholder: User = {
  id: 2,
  email: 'owner@rosewoodbakery.example',
  role: 'POLICYHOLDER',
  customerId: 1,
  customerName: 'Rosewood Bakery',
  demoMode: true,
}

export type Call = { method: string; path: string; csrf: string | null; body: unknown; idempotencyKey?: string }

/** One prepared answer: a response, a network error, or a request that never ends. */
export type Answer = (call: Call, signal: AbortSignal) => Response | Promise<Response>

export const json =
  (status: number, body: unknown): Answer =>
  () =>
    Response.json(body, { status })

export const apiError = (status: number, code: string, message: string, fields: Record<string, string> = {}) =>
  json(status, { code, message, fields })

export const noContent: Answer = () => new Response(null, { status: 204 })

export const html =
  (status: number): Answer =>
  () =>
    new Response('<!doctype html><title>Starting</title>', { status, headers: { 'Content-Type': 'text/html' } })

export const networkError: Answer = () => Promise.reject(new TypeError('Failed to fetch'))

export const hang: Answer = (_call, signal) =>
  new Promise((_resolve, reject) => {
    signal.addEventListener('abort', () => reject(signal.reason))
  })

export const loggedOut = apiError(401, 'UNAUTHENTICATED', 'Please log in.')

/** For tests about something else: some start page after login, and a policy without charges or history. */
const DEFAULT_ROUTES: Record<string, Answer[]> = {
  'GET /api/policies': [json(200, [])],
  'GET /api/policies/1/statement': [json(200, { lines: [], balance: '0.00' })],
  'GET /api/policies/1/history': [json(200, [])],
}

/**
 * Replaces fetch. Each route is a list of answers used in order, and the last one repeats.
 * Like the real API, every answer sets the CSRF cookie unless `setsCookie` is off.
 */
export function fakeApi(routes: Record<string, Answer[]>, { setsCookie = true } = {}) {
  const calls: Call[] = []

  vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
    const headers = new Headers(init.headers)
    const call: Call = {
      method: init.method ?? 'GET',
      path: url,
      csrf: headers.get('X-XSRF-TOKEN'),
      body: typeof init.body === 'string' ? JSON.parse(init.body) : undefined,
      idempotencyKey: headers.get('Idempotency-Key') ?? undefined,
    }
    calls.push(call)
    const route = `${call.method} ${call.path}`
    const answers = routes[route] ?? DEFAULT_ROUTES[route]
    if (!answers?.[0]) {
      throw new Error(`No fake answer for ${route}`)
    }
    const answer = answers.length > 1 ? answers.shift()! : answers[0]
    const response = await answer(call, init.signal!)
    if (setsCookie) {
      document.cookie = 'XSRF-TOKEN=token-1; path=/'
    }
    return response
  })

  return {
    calls,
    count: (route: string) => calls.filter((call) => `${call.method} ${call.path}` === route).length,
  }
}
