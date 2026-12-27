import type { AddOn } from './coverages'
import type { CoverageCode } from './policies'

export type Limit = 'ONE_MILLION' | 'TWO_MILLION'

export const limits: { value: Limit; label: string }[] = [
  { value: 'ONE_MILLION', label: '$1,000,000' },
  { value: 'TWO_MILLION', label: '$2,000,000' },
]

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
