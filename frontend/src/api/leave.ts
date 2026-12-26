/** The one place that sends the browser to another site. An object, so tests can stand in for the browser. */
export const browser = {
  goTo(address: string) {
    window.location.assign(address)
  },
}

export class UnsafeAddressError extends Error {
  constructor() {
    super('The address to continue at looks wrong, so it was not opened. Please try again.')
    this.name = 'UnsafeAddressError'
  }
}

const THIS_COMPUTER = ['localhost', '127.0.0.1', '[::1]']

/** Opens DocuSign or Stripe. Only https, or http on this computer for local tests. Never "javascript:". */
export function leaveFor(address: string): void {
  if (!isSafeAddress(address)) {
    throw new UnsafeAddressError()
  }
  browser.goTo(address)
}

export function isSafeAddress(address: string): boolean {
  if (!URL.canParse(address)) {
    return false
  }
  const { protocol, hostname } = new URL(address)
  return protocol === 'https:' || (protocol === 'http:' && THIS_COMPUTER.includes(hostname))
}
