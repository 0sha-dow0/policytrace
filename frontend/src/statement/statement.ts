import type { Topic } from '../explain/explanations'
import { isNegative } from '../format/money'
import type { OpenLine, Policy } from '../policies/policies'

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
  stripeId: string | null
  /** Moved while the demo data was loaded. Then the date here is part of the story, not Stripe's. */
  demo: boolean
}

export type StatementLine = EntryLine | MoneyLine

/** Oldest first. */
export type Statement = { lines: StatementLine[]; balance: string }

export const CANCELLATION_FEE = 'Early cancellation fee'

/** The first words of a line. They have to tell a stranger what it is. */
export function entryKind({ type, amount }: { type: EntryType; amount: string }, wasReversed = false): string {
  switch (type) {
    case 'PREMIUM':
    case 'ENDORSEMENT':
      return wasReversed ? 'Original charge' : 'Charge'
    case 'REVERSAL':
      // Its amount is the opposite of what it takes back.
      return isNegative(amount) ? 'Reversal of the charge' : 'Reversal of the credit'
    case 'REBILL':
      return 'Corrected charge'
    case 'CANCELLATION_CREDIT':
      return 'Credit for unused days'
    case 'EARLY_CANCELLATION_FEE':
      return CANCELLATION_FEE
  }
}

export function isCharge(type: EntryType | null): boolean {
  return type === 'PREMIUM' || type === 'ENDORSEMENT' || type === 'REBILL'
}

/** What to open for a line of the statement. */
export function lineTopic(line: StatementLine, wasReversed = false): Topic {
  const title =
    line.kind === 'ENTRY' ? entryKind(line, wasReversed) : line.kind === 'PAYMENT' ? 'Payment' : 'Refund'
  return { subject: { kind: line.kind, id: line.id }, title, amount: line.amount }
}

/** One of the entries that make up an amount. */
export type Part = Pick<OpenLine, 'id' | 'type' | 'coverageName' | 'amount' | 'recordedOn'>

function asPart({ id, type, title, amount, date }: EntryLine): Part {
  return { id, type, coverageName: title, amount, recordedOn: date }
}

/** Only the early cancellation fee belongs to no coverage. */
export function partName(part: Part): string {
  const kind = entryKind(part)
  return part.type === 'EARLY_CANCELLATION_FEE' ? kind : `${kind}: ${part.coverageName ?? CANCELLATION_FEE}`
}

export function partTopic(part: Part): Topic {
  return { subject: { kind: 'ENTRY', id: part.id }, title: entryKind(part), amount: part.amount }
}

function entriesOf({ lines }: Statement): EntryLine[] {
  return lines.filter((line) => line.kind === 'ENTRY')
}

/** What a payment or refund under way has set aside: not settled yet, but no longer open either. */
export function partsUnderWay({ openLines }: Policy, statement: Statement): Part[] {
  const open = openLines.map((line) => line.id)
  return entriesOf(statement)
    .filter((entry) => !entry.settledBy && !open.includes(entry.id))
    .map(asPart)
}

export function partsSettledBy(statement: Statement, kind: 'PAYMENT' | 'REFUND', id: number): Part[] {
  return entriesOf(statement)
    .filter(({ settledBy }) => settledBy?.kind === kind && settledBy.id === id)
    .map(asPart)
}

/** A correction takes the wrong charge back, then charges the right amount for the same coverage. */
export function correctionOf(statement: Statement, entryId: number) {
  const entries = entriesOf(statement)
  const rightChargeFor = (wrong: EntryLine) => {
    const reversal = entries.findIndex((entry) => entry.reversesId === wrong.id)
    return isCharge(wrong.type) && reversal >= 0
      ? entries.slice(reversal).find((entry) => entry.type === 'REBILL' && entry.title === wrong.title)
      : undefined
  }
  const entry = entries.find(({ id }) => id === entryId)
  return {
    replaces: entries.find((wrong) => rightChargeFor(wrong)?.id === entryId),
    replacedBy: entry && rightChargeFor(entry),
  }
}
