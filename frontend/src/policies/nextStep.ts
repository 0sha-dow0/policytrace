import type { Role } from '../api/auth'
import { waitsForSignature, type PolicyDocument } from '../documents/documents'
import { formatDate, today } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import { hasFailedPart, openRefund, type Refund } from '../refunds/refunds'
import type { Policy } from './policies'
import { startsLater } from './status'

export type NextStep = {
  title: string
  text: string
  /** True when the person who is looking has to do something. */
  yourTurn: boolean
  action?: Action
  /** For someone who has to sign, but owes something as well. */
  alsoPay?: PayAction
}

type PayAction = { type: 'pay' } | { type: 'continue-paying' }

/** Signing and paying are only for the policyholder. The broker never does that for a customer. */
export type Action = PayAction | { type: 'sign'; documentId: number } | { type: 'refund'; refundId: number; label: string }

/** What the person who is looking at a policy should know or do first. */
export function nextStep(policy: Policy, role: Role): NextStep {
  return role === 'BROKER' ? forBroker(policy) : forPolicyholder(policy)
}

/** A payment page is open at Stripe. */
export function isPaying({ payments }: Policy): boolean {
  return payments.some((payment) => payment.status === 'PENDING')
}

/** Paying never has to wait for the signature of another coverage. */
function payAction(policy: Policy): PayAction | undefined {
  if (isPaying(policy)) {
    return { type: 'continue-paying' }
  }
  return isZero(policy.account.amountDue) || policy.account.tooSmallToPay ? undefined : { type: 'pay' }
}

function payTitle({ openLines }: Policy): string {
  const corrected = openLines.some((line) => line.type === 'REBILL')
  const added = openLines.some((line) => line.type === 'ENDORSEMENT')
  return corrected && added ? 'Pay what is due' : corrected ? 'Pay the difference' : 'Pay for your added coverage'
}

function forPolicyholder(policy: Policy): NextStep {
  const { status, account } = policy
  const toSign = policy.documents.find(waitsForSignature)
  if (toSign) {
    const declined = toSign.signature?.status === 'DECLINED'
    const action = { type: 'sign', documentId: toSign.id } as const
    const alsoPay = payAction(policy)
    if (declined) {
      return {
        yourTurn: true,
        action,
        alsoPay,
        title: 'Start again if you change your mind',
        text: 'You declined to sign in DocuSign. When you start again, you get a new copy of the document.',
      }
    }
    return status === 'AWAITING_SIGNATURE'
      ? {
          yourTurn: true,
          action,
          title: 'Read and sign your policy',
          text: 'You sign on a test site of DocuSign and come back here to pay. Nothing is charged before you sign.',
        }
      : {
          yourTurn: true,
          action,
          alsoPay,
          title: alsoPay ? 'Sign your added coverage, and pay what is due' : 'Read and sign your added coverage',
          text:
            `${toSign.coverageName ?? 'New coverage'} is ready to sign on a test site of DocuSign. ` +
            'Nothing is charged for it before you sign.' +
            (alsoPay ? ' The amount due is for something else, and you can pay it right away.' : ''),
        }
  }
  if (isPaying(policy)) {
    return {
      yourTurn: true,
      action: { type: 'continue-paying' },
      title: 'Finish your payment',
      text:
        status === 'AWAITING_PAYMENT'
          ? 'Your payment page at Stripe is still open. The policy becomes active once you have paid.'
          : 'Your payment page at Stripe is still open. The amount is due until you have paid.',
    }
  }
  if (status === 'AWAITING_PAYMENT') {
    return {
      yourTurn: true,
      action: { type: 'pay' },
      title: 'Pay to make your policy active',
      text: 'Your policy is signed. You pay the yearly price once, on a test page of Stripe.',
    }
  }
  if (account.tooSmallToPay) {
    return tooSmallStep(policy)
  }
  if (!isZero(account.amountDue)) {
    return {
      yourTurn: true,
      action: { type: 'pay' },
      title: status === 'CANCELLED' ? 'Pay what is still open' : payTitle(policy),
      text:
        status === 'CANCELLED'
          ? 'The credit for the unused days did not cover everything. You pay on a test page of Stripe.'
          : 'You pay once, on a test page of Stripe. Your policy stays active.',
    }
  }
  const refund = openRefund(policy) ?? failedRefund(policy)
  if (refund) {
    return refundStep(refund, true)
  }
  if (!isZero(account.credit)) {
    return {
      yourTurn: false,
      title: 'You have a credit',
      text: 'It lowers your next bill by itself. You do not need to do anything.',
    }
  }
  if (status === 'ACTIVE') {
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
  const { status, account } = policy
  const { businessName, contactEmail } = policy.customer
  const toSign = policy.documents.find(waitsForSignature)
  if (toSign) {
    return forBrokerWhileUnsigned(policy, toSign)
  }
  if (isPaying(policy)) {
    return {
      yourTurn: false,
      title: 'Waiting for the customer to pay',
      text:
        `${businessName} has started a payment of ${formatMoney(account.inProgress)} and has not finished it.` +
        (status === 'AWAITING_PAYMENT' ? ' The policy becomes active once it is paid.' : ''),
    }
  }
  if (status === 'AWAITING_PAYMENT') {
    return {
      yourTurn: false,
      title: 'Waiting for the customer to pay',
      text: `The policy is signed. It becomes active once ${businessName} has paid.`,
    }
  }
  if (account.tooSmallToPay) {
    return tooSmallStep(policy)
  }
  if (!isZero(account.amountDue)) {
    return {
      yourTurn: false,
      title: 'Waiting for the customer to pay',
      text:
        `${businessName} logs in with ${contactEmail} and pays on their own page.` +
        (status === 'ACTIVE' ? ' The policy stays active.' : ''),
    }
  }
  const refund = openRefund(policy) ?? failedRefund(policy)
  if (refund) {
    return refundStep(refund, false)
  }
  if (!isZero(account.credit)) {
    return {
      yourTurn: false,
      title: 'The customer has a credit',
      text: 'It lowers the next bill by itself. You can also refund it to a card.',
    }
  }
  if (status === 'ACTIVE') {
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

function forBrokerWhileUnsigned({ status, customer }: Policy, { signature, coverageName }: PolicyDocument): NextStep {
  const isPolicy = status === 'AWAITING_SIGNATURE'
  if (signature?.status === 'DECLINED') {
    return {
      yourTurn: false,
      title: 'The customer declined to sign',
      text:
        `${customer.businessName} can start again from their own page. ` +
        `You can also record a paper signature or withdraw the ${isPolicy ? 'policy' : 'coverage'}.`,
    }
  }
  return {
    yourTurn: false,
    title: isPolicy ? 'Waiting for the customer to sign' : 'Waiting for the customer to sign the added coverage',
    text:
      `${customer.businessName} logs in with ${customer.contactEmail} and the shared demo password, then signs ` +
      `${isPolicy ? '' : `for ${coverageName ?? 'the added coverage'} `}in DocuSign. Nothing is charged before that.`,
  }
}

/** Only the latest one, and only while there is still a credit. A later charge can have used it up. */
function failedRefund({ refunds: [latest], account }: Policy): Refund | undefined {
  return latest?.status === 'FAILED' && !isZero(account.credit) ? latest : undefined
}

function refundStep(refund: Refund, isPolicyholder: boolean): NextStep {
  const amount = formatMoney(refund.amount)
  const link = (label: string) => ({ type: 'refund', refundId: refund.id, label }) as const
  if (refund.status === 'WAITING_FOR_CARD') {
    return isPolicyholder
      ? {
          yourTurn: true,
          action: link('Choose a card'),
          title: 'Choose the card for your refund',
          text: `${amount} goes back to a card that you paid with.`,
        }
      : {
          yourTurn: false,
          title: 'Waiting for the customer to choose a card',
          text: `${amount} goes back to a card that they paid with. They choose it on their own page.`,
        }
  }
  if (hasFailedPart(refund)) {
    return {
      yourTurn: true,
      action: link('See the refund'),
      title: refund.status === 'FAILED' ? 'The refund did not go through' : 'A part of the refund did not go through',
      text: 'It can be sent again. What was refunded stays refunded.',
    }
  }
  return {
    yourTurn: false,
    action: link('See the refund'),
    title: 'The refund is on its way',
    text: `Stripe is sending ${amount} back.`,
  }
}

/** A cancelled policy has no next payment. */
function tooSmallStep({ status, account }: Policy): NextStep {
  const amount = formatMoney(account.amountDue)
  return status === 'CANCELLED'
    ? {
        yourTurn: false,
        title: 'This policy was cancelled',
        text: `${amount} due. This is too small to pay by card, so there is nothing you need to do.`,
      }
    : {
        yourTurn: false,
        title: 'Nothing to pay right now',
        text: `${amount} due, too small to pay by card. It is added to your next payment.`,
      }
}

function coveredFrom({ startDate, endDate }: Policy): string {
  return `The coverage starts on ${formatDate(startDate)} and ends on ${formatDate(endDate)}.`
}

/** Who asked, from when and why. */
export function cancellationText({ cancellation, customer }: Policy, role: Role): string | null {
  if (!cancellation) {
    return null
  }
  const { cancelledBy, cancelledOn, reason } = cancellation
  const who = cancelledBy === 'INSURER' ? 'The insurer' : role === 'BROKER' ? customer.businessName : 'You'
  const stops = cancelledOn > today() ? 'ends' : 'ended'
  return `${who} asked to cancel this policy. The coverage ${stops} on ${formatDate(cancelledOn)}. Reason: ${reason}`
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
  const [refund] = policy.refunds
  return {
    yourTurn: false,
    title: 'This policy was cancelled',
    text:
      refund?.status === 'SUCCEEDED'
        ? `${formatMoney(refund.amount)} was refunded. Nothing is open.`
        : 'Nothing is due, and nothing goes back.',
  }
}
