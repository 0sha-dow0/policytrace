import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { formatDate, formatTime, shiftDate, today } from './dates'

describe.each(['Pacific/Kiritimati', 'Pacific/Pago_Pago', 'America/Los_Angeles', 'Europe/Paris'])(
  'in a browser in %s',
  (zone) => {
    beforeEach(() => {
      vi.stubEnv('TZ', zone)
      expect(Intl.DateTimeFormat().resolvedOptions().timeZone).toBe(zone)
    })
    afterEach(() => {
      vi.unstubAllEnvs()
    })

    it('shows calendar dates without moving them by a day', () => {
      expect(formatDate('2026-12-26')).toBe('Dec 26, 2026')
      expect(formatDate('2027-01-01')).toBe('Jan 1, 2027')
      expect(formatDate('2028-02-29')).toBe('Feb 29, 2028')
    })

    it('takes today from US Pacific time', () => {
      vi.useFakeTimers({ now: new Date('2026-12-27T07:59:00Z') })
      expect(today()).toBe('2026-12-26')
      vi.setSystemTime(new Date('2026-12-27T08:00:00Z'))
      expect(today()).toBe('2026-12-27')
    })
  },
)

describe('formatTime', () => {
  it('shows a moment in US Pacific time and says so', () => {
    expect(formatTime('2026-12-26T18:00:00Z').replace(/\s/g, ' ')).toBe('Dec 26, 2026, 10:00 AM PT')
    expect(formatTime('2026-07-01T06:30:00.123Z').replace(/\s/g, ' ')).toBe('Jun 30, 2026, 11:30 PM PT')
  })
})

describe('shiftDate', () => {
  it.each([
    ['2026-12-26', { days: 90 }, '2027-03-26'],
    ['2026-12-26', { years: -1, days: 1 }, '2025-12-27'],
    ['2026-03-07', { days: 2 }, '2026-03-09'],
    ['2028-02-29', { years: -1 }, '2027-03-01'],
  ])('%s moved by %j is %s', (date, by, moved) => {
    expect(shiftDate(date, by)).toBe(moved)
  })
})

it('shows an unexpected value as it is', () => {
  expect(formatDate('soon')).toBe('soon')
  expect(formatTime('soon')).toBe('soon')
})
