import type { Location } from 'react-router'

/** Router state for the login page, so it can send people back to the page they asked for. */
export type LoginState = { from?: string }

export function loginStateFor(location: Location): LoginState {
  return { from: `${location.pathname}${location.search}${location.hash}` }
}

/** The address to open after login. Anything that is not a plain path on this site becomes the start page. */
export function returnPath(state: unknown): string {
  const from = (state as LoginState | null)?.from
  if (typeof from !== 'string' || !from.startsWith('/') || !URL.canParse(from, window.location.origin)) {
    return '/'
  }
  // The browser reads "//host" and "/\host" as another site, so compare what it would really open.
  const url = new URL(from, window.location.origin)
  if (url.origin !== window.location.origin || url.pathname.startsWith('//') || url.pathname === '/login') {
    return '/'
  }
  return `${url.pathname}${url.search}${url.hash}`
}
