import { useEffect, useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { apiPost } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import type { AddOn } from './coverages'
import type { CoverageCode } from './policies'

export type Limit = 'ONE_MILLION' | 'TWO_MILLION'

/** What a price depends on, and all that is needed to issue a policy. */
export type Terms = { customerId: number; limit: Limit; startDate: string; addOns: AddOn[] }

export type Quote = {
  startDate: string
  endDate: string
  termDays: number
  limitAmount: string
  basePriceFormula: string
  coverages: { code: CoverageCode; name: string; annualPrice: string; charge: string; formula: string }[]
  total: string
}

export type LivePrice =
  | { state: 'incomplete' }
  /** `lastPrice` belongs to the terms before the latest change. */
  | { state: 'updating'; lastPrice?: Quote }
  | { state: 'ready'; price: Quote }
  | { state: 'failed'; error: Error; tryAgain: () => void }

const SETTLE_MS = 400

/**
 * The price for the terms on screen, asked for once the broker pauses. Each answer is stored under the
 * terms it was asked for, so a slow answer to an earlier question can never show up as the current price.
 */
export function useLivePrice(terms: Terms | null): LivePrice {
  const wanted = terms && JSON.stringify(terms)
  const asked = useSettled(wanted, SETTLE_MS)
  const { data, error, isPlaceholderData, refetch } = useQuery({
    queryKey: ['quote', asked],
    queryFn: ({ signal }) => untilAwake(() => apiPost<Quote>('/quotes', JSON.parse(asked!)), signal),
    enabled: asked !== null,
    placeholderData: keepPreviousData,
    refetchOnWindowFocus: false,
  })

  if (wanted === null) {
    return { state: 'incomplete' }
  }
  if (asked !== wanted) {
    return { state: 'updating', lastPrice: data }
  }
  if (error) {
    return { state: 'failed', error, tryAgain: () => void refetch() }
  }
  if (!data || isPlaceholderData) {
    return { state: 'updating', lastPrice: data }
  }
  return { state: 'ready', price: data }
}

/** The value once it has not changed for a moment. */
function useSettled<T>(value: T, delayMs: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), delayMs)
    return () => clearTimeout(timer)
  }, [value, delayMs])
  return settled
}
