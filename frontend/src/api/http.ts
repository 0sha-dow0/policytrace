/** The API answered, and the answer is an error. `message` and `fields` are written for people. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fields: Record<string, string>

  constructor(status: number, code: string, message: string, fields: Record<string, string> = {}) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fields = fields
  }
}

/** No real answer: a network error, a proxy error, or an HTML page. The free server is waking up. */
export class ServerAsleepError extends Error {
  constructor() {
    super('The server did not answer.')
    this.name = 'ServerAsleepError'
  }
}

// Shorter for GET, because those are repeated. Longer for POST, because those never are,
// and a request held by the host while the server wakes can still succeed.
const GET_TIME_LIMIT_MS = 15_000
const POST_TIME_LIMIT_MS = 90_000

const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'

export function apiGet<T>(path: string, signal?: AbortSignal, timeLimitMs = GET_TIME_LIMIT_MS): Promise<T> {
  return send<T>(path, { method: 'GET' }, timeLimitMs, signal)
}

export async function apiPost<T>(path: string, body?: unknown, extraHeaders?: Record<string, string>): Promise<T> {
  if (!readCookie(CSRF_COOKIE)) {
    await renewCsrfCookie()
  }
  try {
    return await postOnce<T>(path, body, extraHeaders)
  } catch (error) {
    if (!(error instanceof ApiError && error.code === 'CSRF_TOKEN_INVALID')) {
      throw error
    }
  }
  await renewCsrfCookie()
  return postOnce<T>(path, body, extraHeaders)
}

function postOnce<T>(path: string, body: unknown, extraHeaders?: Record<string, string>): Promise<T> {
  const headers: Record<string, string> = { ...extraHeaders, [CSRF_HEADER]: readCookie(CSRF_COOKIE) ?? '' }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  return send<T>(path, { method: 'POST', headers, body: JSON.stringify(body) }, POST_TIME_LIMIT_MS)
}

/** Every API answer sets the cookie, including the 401 for someone who is not logged in. */
async function renewCsrfCookie(): Promise<void> {
  try {
    await apiGet('/auth/me')
  } catch (error) {
    if (!(error instanceof ApiError)) {
      throw error
    }
  }
}

function readCookie(name: string): string | undefined {
  const prefix = `${name}=`
  const pair = document.cookie.split('; ').find((cookie) => cookie.startsWith(prefix))
  return pair ? decodeURIComponent(pair.slice(prefix.length)) : undefined
}

async function send<T>(path: string, init: RequestInit, timeLimitMs: number, signal?: AbortSignal): Promise<T> {
  const timeLimit = new AbortController()
  const timer = setTimeout(() => timeLimit.abort(), timeLimitMs)

  let response: Response
  let body: unknown
  try {
    response = await fetch(`/api${path}`, {
      ...init,
      headers: { Accept: 'application/json', ...init.headers },
      cache: 'no-store',
      signal: signal ? AbortSignal.any([signal, timeLimit.signal]) : timeLimit.signal,
    })
    if (response.status === 204) {
      return undefined as T
    }
    body = await response.json()
  } catch (error) {
    if (signal?.aborted) {
      throw error
    }
    throw new ServerAsleepError()
  } finally {
    clearTimeout(timer)
  }

  if (response.ok) {
    return body as T
  }
  if (!isErrorBody(body)) {
    throw new ServerAsleepError()
  }
  throw new ApiError(response.status, body.code, body.message, body.fields)
}

function isErrorBody(body: unknown): body is { code: string; message: string; fields?: Record<string, string> } {
  return (
    typeof body === 'object' &&
    body !== null &&
    'code' in body &&
    typeof body.code === 'string' &&
    'message' in body &&
    typeof body.message === 'string'
  )
}
