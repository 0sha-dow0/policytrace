import { queryOptions } from '@tanstack/react-query'
import { postOnceOnly } from '../api/actionKeys'
import { apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import { cardText } from '../payments/payments'
import type { Policy } from '../policies/policies'

export type RefundStatus = 'WAITING_FOR_CARD' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'CLOSED'

export type RefundPart = {
  cardBrand: string
  cardLast4: string
  amount: string
  status: 'PROCESSING' | 'SUCCEEDED' | 'FAILED'
  reason: string | null
}

export type Refund = {
  id: number
  policyId: number
  amount: string
  status: RefundStatus
  createdAt: string
  completedAt: string | null
  /** Empty until a card is chosen. */
  parts: RefundPart[]
  /** Made while the demo data was loaded. Only on the policy page. */
  demo?: boolean
}

export type RefundCard = {
  /** Made by the server for this choice. It says nothing about the card. */
  cardId: string
  brand: string
  last4: string
  canTake: string
  possible: boolean
  /** Why this card cannot take the refund. */
  reason: string | null
}

export type RefundCards = {
  refundId: number
  amount: string
  cards: RefundCard[]
  /** How the amount is divided. Null unless no single card can take all of it. */
  split: { brand: string; last4: string; amount: string }[] | null
}

export type CardChoice = { cardId: string } | { split: true }

export const refundStatusWords: Record<RefundStatus, string> = {
  WAITING_FOR_CARD: 'Waiting for a card',
  PROCESSING: 'On its way',
  SUCCEEDED: 'Refunded',
  FAILED: 'Failed',
  CLOSED: 'Replaced',
}

export const partStatusWords: Record<RefundPart['status'], string> = {
  PROCESSING: 'On its way',
  SUCCEEDED: 'Refunded',
  FAILED: 'Failed',
}

const WHILE_SENDING_MS = 3_000
const WHILE_WAITING_MS = 15_000

/** While money is on its way, the server asks Stripe before it answers. */
export function refundQuery(id: number) {
  return queryOptions({
    queryKey: ['refunds', id],
    queryFn: ({ signal }) => untilAwake((attempt) => apiGet<Refund>(`/refunds/${id}`, attempt), signal),
    staleTime: 0,
    refetchInterval: ({ state }) => {
      const { status, parts } = state.data ?? {}
      if (parts?.some((part) => part.status === 'PROCESSING')) {
        return WHILE_SENDING_MS
      }
      return status === 'WAITING_FOR_CARD' || status === 'PROCESSING' ? WHILE_WAITING_MS : false
    },
  })
}

export function refundCardsQuery(id: number) {
  return queryOptions({
    queryKey: ['refunds', id, 'cards'],
    queryFn: ({ signal }) => untilAwake((attempt) => apiGet<RefundCards>(`/refunds/${id}/cards`, attempt), signal),
    staleTime: 0,
  })
}

export function confirmRefund(id: number, choice: CardChoice): Promise<Refund> {
  return postOnceOnly(`/refunds/${id}/confirm`, choice)
}

/** Sends only what failed. What succeeded is never sent again. */
export function retryRefund(id: number): Promise<Refund> {
  return postOnceOnly(`/refunds/${id}/retry`)
}

/** The refund that is not finished, if there is one. A policy has at most one at a time. */
export function openRefund({ refunds }: Policy): Refund | undefined {
  return refunds.find(({ status }) => status === 'WAITING_FOR_CARD' || status === 'PROCESSING')
}

export function hasFailedPart({ parts }: Refund): boolean {
  return parts.some((part) => part.status === 'FAILED')
}

export function cardName({ brand, last4 }: { brand: string; last4: string }): string {
  return cardText({ cardBrand: brand, cardLast4: last4 }) ?? 'Card'
}
