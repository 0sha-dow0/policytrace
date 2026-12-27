/**
 * Amounts arrive as strings like "9125.00" and stay strings. Nothing here turns one into a number,
 * and nothing in the browser adds amounts up. Totals come from the server.
 */
const AMOUNT = /^(-?)(\d+)\.(\d{2})$/

/** "9125.00" becomes "$9,125.00". */
export function formatMoney(amount: string): string {
  const [, sign, dollars, cents] = AMOUNT.exec(amount) ?? []
  return dollars === undefined ? amount : `${sign}$${groupThousands(dollars)}.${cents}`
}

/** For limits, which are always whole dollars: "1000000.00" becomes "$1,000,000". */
export function formatLimit(amount: string): string {
  return formatMoney(amount).replace(/\.00$/, '')
}

export function isZero(amount: string): boolean {
  return /^-?0+(\.0+)?$/.test(amount)
}

export function isNegative(amount: string): boolean {
  return amount.startsWith('-')
}

/** What people type, such as "$500,000", as the API wants it: "500000.00". Null when it is not an amount. */
export function parseMoneyInput(typed: string): string | null {
  const plain = typed.replace(/[\s,]/g, '').replace(/^\$/, '')
  const [, dollars, cents = ''] = /^(\d+)(?:\.(\d{0,2}))?$/.exec(plain) ?? []
  return dollars === undefined ? null : `${dollars.replace(/^0+(?=\d)/, '')}.${cents.padEnd(2, '0')}`
}

function groupThousands(digits: string): string {
  return digits.replace(/\B(?=(\d{3})+$)/g, ',')
}
