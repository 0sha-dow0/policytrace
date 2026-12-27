export type EntryType =
  | 'PREMIUM'
  | 'ENDORSEMENT'
  | 'REVERSAL'
  | 'REBILL'
  | 'CANCELLATION_CREDIT'
  | 'EARLY_CANCELLATION_FEE'

type Line = {
  /** Unique together with `kind`. */
  id: number
  date: string
  title: string
  amount: string
  settledBy: { kind: 'PAYMENT' | 'REFUND'; id: number } | null
  reason: string | null
  /** What the customer owes after this line. Below zero is a credit. */
  balance: string
}

export type EntryLine = Line & {
  kind: 'ENTRY'
  type: EntryType
  effectiveDate: string | null
  formula: string
  /** The entry that this one takes back. */
  reversesId: number | null
}

export type MoneyLine = Line & {
  kind: 'PAYMENT' | 'REFUND'
  type: null
  effectiveDate: null
  formula: null
  reversesId: null
}

export type StatementLine = EntryLine | MoneyLine

/** Oldest first. */
export type Statement = { lines: StatementLine[]; balance: string }

/** The first words of a line. They have to tell a stranger what it is. */
export function entryKind(type: EntryType, wasReversed = false): string {
  switch (type) {
    case 'PREMIUM':
    case 'ENDORSEMENT':
      return wasReversed ? 'Original charge' : 'Charge'
    case 'REVERSAL':
      return 'Reversal'
    case 'REBILL':
      return 'Corrected charge'
    case 'CANCELLATION_CREDIT':
      return 'Credit for unused days'
    case 'EARLY_CANCELLATION_FEE':
      return 'Early cancellation fee'
  }
}
