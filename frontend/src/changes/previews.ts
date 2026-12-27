import type { BusinessType } from '../customers/customers'
import type { CancelledBy, CoverageCode } from '../policies/policies'
import type { Limit } from '../policies/quotes'

export type NewCoverage = { code: CoverageCode | null; effectiveDate: string }

export type PriceInputs = { annualSales: string; businessType: BusinessType; limit: Limit }

export type CancellationTerms = { cancelledOn: string; cancelledBy: CancelledBy }

/** What is open after the change, with everything that was open before. One of the two is zero. */
type After = { amountDueAfter: string; creditAfter: string }

export type AddedCoveragePreview = After & {
  code: CoverageCode
  name: string
  annualPrice: string
  effectiveDate: string
  charge: string
  formula: string
}

export type CorrectionPreview = After & {
  coverageName: string
  oldCharge: string
  oldFormula: string
  newCharge: string
  newFormula: string
  difference: string
  /** What the customer will read. */
  sentence: string
  /** Only for corrections of the price: where the new yearly price comes from. */
  basePriceFormula: string | null
}

export type CancellationPreview = CancellationTerms & {
  credits: { coverageName: string; amount: string; formula: string }[]
  fee: { amount: string; formula: string } | null
  /** What was still open before cancelling. */
  unpaid: string
  result: 'REFUND' | 'DUE' | 'NOTHING'
  amount: string
}
