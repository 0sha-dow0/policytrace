import type { CancelledBy, CoverageCode } from '../policies/policies'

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
  /** What was open before the correction, below zero for a credit. With the three below it adds up to `After`. */
  openBefore: string
  difference: string
  /** Signed as they change what is due. Only for cancelled policies. */
  cancellationCreditChange: string
  cancellationFeeChange: string
  /** What the customer will read. */
  sentence: string
  /** Only for corrections of the price: where the new yearly price comes from. */
  basePriceFormula: string | null
}

export type CancellationPreview = {
  cancelledOn: string
  cancelledBy: CancelledBy
  credits: { coverageName: string; amount: string; formula: string }[]
  fee: { amount: string; formula: string } | null
  /** What was still open before cancelling. */
  unpaid: string
  result: 'REFUND' | 'DUE' | 'NOTHING'
  amount: string
}
