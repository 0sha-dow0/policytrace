/**
 * The id in a page address, or null if it is not one. Nothing else may end up in an API path: a crafted
 * link like /documents/..%2F..%2Fauth%2Flogout%3F/signed could otherwise send a request somewhere else.
 */
export function recordId(param: string | undefined): number | null {
  return param && /^[1-9]\d{0,14}$/.test(param) ? Number(param) : null
}
