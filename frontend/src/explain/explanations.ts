import { queryOptions } from '@tanstack/react-query'
import { apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import type { Change } from '../components/Changed'
import type { EntryType, StatementLine } from '../statement/statement'

/** Another entry that this one belongs to. */
type EntryLink = { id: number; title: string; amount: string; recordedOn: string }

export type Explanation = {
  id: number
  type: EntryType
  title: string
  amount: string
  /** One plain sentence for the customer. */
  words: string
  formula: string
  /** The result before it was rounded to the cent. */
  unrounded: string
  /** How the yearly price was calculated at that time. Only for the main coverage. */
  priceFormula?: string | null
  /** What a correction changed. */
  changes?: Change[]
  effectiveDate: string | null
  recordedOn: string
  recordedAt: string
  who: string
  why: string | null
  reverses: EntryLink | null
  reversedBy: EntryLink | null
  settledBy: {
    kind: 'PAYMENT' | 'REFUND'
    id: number
    label: string
    date: string
    amount: string
    stripeId: string | null
    demo: boolean
  } | null
}

/** What an amount stands for, so the panel knows what to explain. */
export type Subject =
  /** A line of the statement. */
  | { kind: StatementLine['kind']; id: number }
  | { kind: 'YEARLY_PRICE'; coverageId: number }
  | { kind: 'YEARLY_TOTAL' }
  /** The amount due or the credit of a policy. */
  | { kind: 'OPEN' }
  /** After one line of the statement, or after all of them. */
  | { kind: 'BALANCE'; after: Pick<StatementLine, 'kind' | 'id'> | null }

/** One amount to explain. The title names it for people, such as "Corrected charge". */
export type Topic = { subject: Subject; title: string; amount: string }

export function explanationQuery(entryId: number) {
  return queryOptions({
    queryKey: ['policies', 'explanation', entryId],
    queryFn: ({ signal }) =>
      untilAwake((attempt) => apiGet<Explanation>(`/ledger-entries/${entryId}/explanation`, attempt), signal),
    staleTime: 0,
  })
}
