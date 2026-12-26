import { formatDate, today } from '../format/dates'
import type { PolicyStatus } from './policies'

type Dated = { status: PolicyStatus; startDate: string }

const WORDS: Record<PolicyStatus, string> = {
  AWAITING_SIGNATURE: 'Waiting for signature',
  AWAITING_PAYMENT: 'Waiting for payment',
  ACTIVE: 'Active',
  EXPIRED: 'Expired',
  WITHDRAWN: 'Withdrawn',
  CANCELLED: 'Cancelled',
}

/** Signed and paid, but the first day is still ahead. */
export function startsLater({ status, startDate }: Dated): boolean {
  return status === 'ACTIVE' && startDate > today()
}

export function statusWord(policy: Dated): string {
  return startsLater(policy) ? `Starts on ${formatDate(policy.startDate)}` : WORDS[policy.status]
}
