import type { Role } from '../api/auth'
import { waitsForSignature } from '../documents/documents'
import { formatDate } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import type { Policy } from './policies'
import { startsLater } from './status'

export type NextStep = {
  title: string
  text: string
  /** True when the person who is looking has to do something. */
  yourTurn: boolean
  /** Only for the policyholder. The broker never signs or pays for a customer. */
  action?: { type: 'sign'; documentId: number } | { type: 'pay' } | { type: 'continue-paying' }
}

/** What the person who is looking at a policy should know or do first. */
export function nextStep(policy: Policy, role: Role): NextStep {
  return role === 'BROKER' ? forBroker(policy) : forPolicyholder(policy)
}

function forPolicyholder(policy: Policy): NextStep {
  const toSign = policy.documents.find(waitsForSignature)
  if (policy.status === 'AWAITING_SIGNATURE' && toSign) {
    const declined = toSign.signature?.status === 'DECLINED'
    return {
      yourTurn: true,
      action: { type: 'sign', documentId: toSign.id },
      title: declined ? 'Start again if you change your mind' : 'Read and sign your policy',
      text: declined
        ? 'You declined to sign in DocuSign. When you start again, you get a new copy of the document.'
        : 'You sign on a test site of DocuSign and come back here to pay. Nothing is charged before you sign.',
    }
  }
  if (!isZero(policy.account.inProgress)) {
    return {
      yourTurn: true,
      action: { type: 'continue-paying' },
      title: 'Finish your payment',
      text: 'Your payment page at Stripe is still open. The policy becomes active once you have paid.',
    }
  }
  if (policy.status === 'AWAITING_PAYMENT') {
    return {
      yourTurn: true,
      action: { type: 'pay' },
      title: 'Pay to make your policy active',
      text: 'Your policy is signed. You pay the yearly price once, on a test page of Stripe.',
    }
  }
  if (policy.status === 'ACTIVE') {
    return startsLater(policy)
      ? { yourTurn: false, title: 'You are all set', text: `Signed and paid. ${coveredFrom(policy)}` }
      : {
          yourTurn: false,
          title: 'You are covered',
          text: `Signed and paid. Your coverage ends on ${formatDate(policy.endDate)}.`,
        }
  }
  return finished(policy)
}

function forBroker(policy: Policy): NextStep {
  const { businessName, contactEmail } = policy.customer
  if (policy.status === 'AWAITING_SIGNATURE') {
    return policy.documents.some((document) => document.signature?.status === 'DECLINED')
      ? {
          yourTurn: false,
          title: 'The customer declined to sign',
          text:
            `${businessName} can start again from their own page. ` +
            'You can also record a paper signature or withdraw the policy.',
        }
      : {
          yourTurn: false,
          title: 'Waiting for the customer to sign',
          text:
            `${businessName} logs in with ${contactEmail} and the shared demo password, then signs in DocuSign. ` +
            'Nothing is charged before that.',
        }
  }
  if (!isZero(policy.account.inProgress)) {
    return {
      yourTurn: false,
      title: 'Waiting for the customer to pay',
      text:
        `${businessName} has started a payment of ${formatMoney(policy.account.inProgress)} and has not finished it. ` +
        'The policy becomes active once it is paid.',
    }
  }
  if (policy.status === 'AWAITING_PAYMENT') {
    return {
      yourTurn: false,
      title: 'Waiting for the customer to pay',
      text: `The policy is signed. It becomes active once ${businessName} has paid.`,
    }
  }
  if (policy.status === 'ACTIVE') {
    return {
      yourTurn: false,
      title: startsLater(policy) ? 'Ready to start' : 'This policy is active',
      text: startsLater(policy)
        ? `Signed and paid. ${coveredFrom(policy)}`
        : `Signed and paid. The coverage ends on ${formatDate(policy.endDate)}.`,
    }
  }
  return finished(policy)
}

function coveredFrom({ startDate, endDate }: Policy): string {
  return `The coverage starts on ${formatDate(startDate)} and ends on ${formatDate(endDate)}.`
}

function finished(policy: Policy): NextStep {
  if (policy.status === 'WITHDRAWN') {
    return {
      yourTurn: false,
      title: 'This policy was withdrawn',
      text: 'It never became active. There is nothing to sign or pay.',
    }
  }
  if (policy.status === 'EXPIRED') {
    return {
      yourTurn: false,
      title: 'This policy has ended',
      text: `It ran from ${formatDate(policy.startDate)} to ${formatDate(policy.endDate)}.`,
    }
  }
  return { yourTurn: false, title: 'This policy was cancelled', text: 'It no longer covers anything.' }
}
