import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { PolicyStatus } from './policies'
import { statusWord } from './status'

describe('status words', () => {
  beforeEach(() => {
    vi.useFakeTimers({ now: new Date('2026-12-26T20:00:00Z') })
  })

  it.each<[PolicyStatus, string]>([
    ['AWAITING_SIGNATURE', 'Waiting for signature'],
    ['AWAITING_PAYMENT', 'Waiting for payment'],
    ['ACTIVE', 'Active'],
    ['EXPIRED', 'Expired'],
    ['WITHDRAWN', 'Withdrawn'],
    ['CANCELLED', 'Cancelled'],
  ])('%s is "%s"', (status, word) => {
    expect(statusWord({ status, startDate: '2026-12-26' })).toBe(word)
  })

  it('says when an active policy starts, as long as that day is ahead', () => {
    expect(statusWord({ status: 'ACTIVE', startDate: '2026-12-27' })).toBe('Starts on Dec 27, 2026')
    expect(statusWord({ status: 'AWAITING_PAYMENT', startDate: '2026-12-27' })).toBe('Waiting for payment')
  })
})
