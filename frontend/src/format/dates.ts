/** The app's calendar. "Today" is the date in US Pacific time, for everyone, as on the server. */
const BUSINESS_ZONE = 'America/Los_Angeles'

const calendarDate = new Intl.DateTimeFormat('en-US', { timeZone: 'UTC', dateStyle: 'medium' })
const clockTime = new Intl.DateTimeFormat('en-US', {
  timeZone: BUSINESS_ZONE,
  dateStyle: 'medium',
  timeStyle: 'short',
})
const businessDay = new Intl.DateTimeFormat('en-US', {
  timeZone: BUSINESS_ZONE,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

/** A calendar date like "2026-12-26" becomes "Dec 26, 2026", whatever time zone the browser is in. */
export function formatDate(date: string): string {
  const time = startOfDay(date)
  return Number.isNaN(time) ? date : calendarDate.format(time)
}

/** A moment like "2026-12-26T18:00:00Z" becomes "Dec 26, 2026, 10:00 AM PT". */
export function formatTime(instant: string): string {
  const time = Date.parse(instant)
  return Number.isNaN(time) ? instant : `${clockTime.format(time)} PT`
}

export function today(): string {
  const parts = Object.fromEntries(businessDay.formatToParts(new Date()).map((part) => [part.type, part.value]))
  return `${parts.year}-${parts.month}-${parts.day}`
}

/** Moves a calendar date. Only for limits of a date input, never for amounts. */
export function shiftDate(date: string, by: { years?: number; days?: number }): string {
  const moved = new Date(startOfDay(date))
  moved.setUTCFullYear(moved.getUTCFullYear() + (by.years ?? 0))
  moved.setUTCDate(moved.getUTCDate() + (by.days ?? 0))
  return moved.toISOString().slice(0, 10)
}

// Counted in UTC, which has no daylight saving time, so a day is never lost or gained.
function startOfDay(date: string): number {
  return Date.parse(`${date}T00:00:00Z`)
}
