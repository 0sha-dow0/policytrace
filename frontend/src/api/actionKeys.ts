import { ApiError, apiPost } from './http'

/** Keys of actions that were sent and have no real answer yet. */
const waiting = new Map<string, string>()

/**
 * Sends an action that must never happen twice. Every action gets its own random key. When no answer
 * arrives, nobody knows if it happened, so the same action sent again keeps its key and the server
 * gives the first answer. After any real answer, also an error, the next one gets a new key.
 */
export async function postOnceOnly<T>(path: string, body?: unknown): Promise<T> {
  const action = JSON.stringify([path, body])
  const key = waiting.get(action) ?? crypto.randomUUID()
  waiting.set(action, key)
  try {
    const answer = await apiPost<T>(path, body, { 'Idempotency-Key': key })
    waiting.delete(action)
    return answer
  } catch (error) {
    if (error instanceof ApiError) {
      waiting.delete(action)
    }
    throw error
  }
}
