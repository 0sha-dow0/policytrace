import { ServerAsleepError } from './http'

const ASK_EVERY_MS = 3_000
const GIVE_UP_AFTER_MS = 3 * 60_000

/**
 * Repeats a harmless request until the server gives a real answer, which may be an API error.
 * A new attempt starts every 3 seconds even if earlier ones hang, and the first real answer wins.
 */
export function untilAwake<T>(ask: (signal: AbortSignal) => Promise<T>, signal: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const attempts = new AbortController()

    const attempt = () => {
      ask(attempts.signal).then(
        (answer) => stop(() => resolve(answer)),
        (error: unknown) => {
          if (!(error instanceof ServerAsleepError)) {
            stop(() => reject(error))
          }
        },
      )
    }

    const stop = (settle: () => void) => {
      clearInterval(repeat)
      clearTimeout(giveUp)
      settle()
      attempts.abort()
    }

    const repeat = setInterval(attempt, ASK_EVERY_MS)
    const giveUp = setTimeout(() => stop(() => reject(new ServerAsleepError())), GIVE_UP_AFTER_MS)
    signal.addEventListener('abort', () => stop(() => reject(signal.reason)), { once: true })
    attempt()
  })
}
