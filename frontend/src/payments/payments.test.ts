import { describe, expect, it } from 'vitest'
import { aPayment, declinedCard } from '../test/samples'
import { cardText, inOrder, latestFailure } from './payments'

describe('the order of payments', () => {
  it('goes by when they ended, newest first, with the open one on top', () => {
    const paid = aPayment({ id: 21, status: 'SUCCEEDED', completedAt: '2026-12-26T18:03:00.500Z' })
    const open = aPayment({ id: 30 })

    // The page was opened first, then a card was declined on it, then it was paid.
    expect(inOrder([declinedCard, paid]).map((payment) => payment.id)).toEqual([21, 22])
    expect(inOrder([paid, declinedCard, open]).map((payment) => payment.id)).toEqual([30, 21, 22])
  })
})

describe('the latest failure', () => {
  it('is the reason of the newest try', () => {
    expect(latestFailure([declinedCard, aPayment()])).toBe('Your card was declined.')
  })

  it('is gone once there is a newer try', () => {
    expect(latestFailure([aPayment({ id: 23 }), declinedCard])).toBeNull()
    expect(latestFailure([])).toBeNull()
  })
})

describe('the card', () => {
  it('is shown with brand and last 4 digits only', () => {
    expect(cardText(declinedCard)).toBe('Visa ending in 0002')
    expect(cardText(aPayment())).toBeNull()
  })
})
