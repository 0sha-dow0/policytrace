import type { FullConfig } from '@playwright/test'

const ASK_EVERY_MS = 3_000
const GIVE_UP_AFTER_MS = 3 * 60_000

/** Waits once, before all tests, for a live server that may be asleep. */
export default async function wakeServer(config: FullConfig) {
  const site = config.projects[0]?.use.baseURL
  const address = new URL('/api/auth/me', site)
  const giveUpAt = Date.now() + GIVE_UP_AFTER_MS

  while (!(await answersWithJson(address))) {
    if (Date.now() > giveUpAt) {
      throw new Error(`No answer from the API at ${address} after 3 minutes. Are the site and the backend running?`)
    }
    await new Promise((resolve) => setTimeout(resolve, ASK_EVERY_MS))
  }
}

async function answersWithJson(address: URL): Promise<boolean> {
  try {
    const response = await fetch(address, { signal: AbortSignal.timeout(15_000) })
    await response.json()
    return true
  } catch {
    return false
  }
}
