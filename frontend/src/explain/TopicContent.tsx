import { useLayoutEffect, useRef, type ReactNode } from 'react'
import Box from '@mui/material/Box'
import MuiLink from '@mui/material/Link'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { AmountTable, type AmountLine } from '../components/AmountTable'
import { Changed } from '../components/Changed'
import { Fact, Facts } from '../components/Facts'
import { Formula } from '../components/Formula'
import { QueryContent } from '../components/QueryContent'
import { businessTypeName } from '../customers/customers'
import { formatDate, formatTime } from '../format/dates'
import { formatLimit, formatMoney, isNegative, isZero } from '../format/money'
import { DemoTag } from '../payments/DemoTag'
import { cardText, paymentStatusWords, type PaymentStatus } from '../payments/payments'
import { yearlyPrice } from '../policies/CoverageSection'
import { isPaying } from '../policies/nextStep'
import { statementQuery, type Policy } from '../policies/policies'
import { partStatusWords, refundStatusWords, type RefundStatus } from '../refunds/refunds'
import {
  correctionOf,
  entryKind,
  lineTopic,
  partName,
  partsSettledBy,
  partsUnderWay,
  partTopic,
  type Part,
  type StatementLine,
} from '../statement/statement'
import { amountStyle } from '../theme'
import { useExplain } from './ExplainContext'
import { explanationQuery, type Explanation, type Subject, type Topic } from './explanations'

const BASE_PRICE = 'Yearly sales, divided by 1,000, times the rate for this kind of business, times a factor for the limit.'

const GONE = 'This is not here any more. Please close this and reload the page.'

type Props = { topic: Topic; policy: Policy; titleId: string }

/** The explanation of one amount. All of its numbers come from the server. */
export function TopicContent({ topic, policy, titleId }: Props) {
  const { subject } = topic
  const page = { topic, titleId }
  switch (subject.kind) {
    case 'ENTRY':
      return <Entry {...page} policy={policy} id={subject.id} />
    case 'PAYMENT':
      return <Payment {...page} policy={policy} id={subject.id} />
    case 'REFUND':
      return <Refund {...page} policy={policy} id={subject.id} />
    case 'YEARLY_PRICE':
      return <YearlyPrice {...page} policy={policy} coverageId={subject.coverageId} />
    case 'YEARLY_TOTAL':
      return <YearlyTotal {...page} policy={policy} />
    case 'OPEN':
      return <Open {...page} policy={policy} />
    case 'BALANCE':
      return <Balance {...page} policy={policy} after={subject.after} />
  }
}

type PageProps = { topic: Topic; titleId: string; policy: Policy }

type LayoutProps = {
  titleId: string
  title: string
  /** One plain sentence. */
  words?: string
  /** The formula, or the amount when there is none. */
  result?: ReactNode
  children?: ReactNode
}

function Layout({ titleId, title, words, result, children }: LayoutProps) {
  const heading = useRef<HTMLHeadingElement>(null)
  // Also after moving on or back inside the panel, where the link that was pressed is gone.
  useLayoutEffect(() => heading.current?.focus({ preventScroll: true }), [])
  return (
    <Box sx={{ display: 'grid', gap: 2.5 }}>
      <Typography variant="h2" id={titleId} ref={heading} tabIndex={-1} sx={{ fontSize: '1.375rem', outline: 'none' }}>
        {title}
      </Typography>
      {words && <Typography sx={{ overflowWrap: 'anywhere' }}>{words}</Typography>}
      {result && (
        <Typography component="div" sx={{ ...amountStyle, fontSize: '1.5rem', fontWeight: 700, lineHeight: 1.35 }}>
          {result}
        </Typography>
      )}
      {children}
    </Box>
  )
}

function Entry({ topic, titleId, policy, id }: PageProps & { id: number }) {
  const explanation = useQuery(explanationQuery(id))
  const { data } = explanation
  return (
    <Layout
      titleId={titleId}
      title={data?.title ?? topic.title}
      words={data?.words}
      result={data && <Formula>{data.formula}</Formula>}
    >
      {data?.priceFormula && (
        <div>
          <Typography sx={amountStyle}>
            Yearly price: <Formula>{data.priceFormula}</Formula>
          </Typography>
          <Typography variant="body2" color="textSecondary">
            {BASE_PRICE}
          </Typography>
        </div>
      )}
      <QueryContent query={explanation}>{(data) => <EntryFacts entry={data} policy={policy} />}</QueryContent>
    </Layout>
  )
}

function EntryFacts({ entry, policy }: { entry: Explanation; policy: Policy }) {
  const statement = useQuery(statementQuery(policy.id)).data
  const { replaces, replacedBy } = statement ? correctionOf(statement, entry.id) : {}
  const { reverses, reversedBy, settledBy, effectiveDate, changes = [] } = entry
  return (
    <Facts>
      <Fact
        name="Amount"
        value={formatMoney(entry.amount)}
        hint={wasRounded(entry.unrounded) && `Rounded once, to the cent, from ${entry.unrounded}.`}
      />
      {effectiveDate && (
        <Fact name="Effective date" value={formatDate(effectiveDate)} hint="The first day that it counts for." />
      )}
      <Fact name="Recorded date" value={formatDate(entry.recordedOn)} hint="The day it was entered here." />
      {entry.who && <Fact name="Who" value={entry.who} />}
      {entry.why && <Fact name="Why" value={entry.why} />}
      {changes.length > 0 && (
        <Fact name="What changed" value={changes.map((change, index) => <Changed key={index} {...change} />)} />
      )}
      {reverses && <Fact name="Takes back" value={<EntryLink entry={reverses} />} />}
      {reversedBy && <Fact name="Taken back by" value={<EntryLink entry={reversedBy} />} />}
      {replaces && (
        <Fact name="Replaces" value={<TopicLink topic={lineTopic(replaces, true)} hint={formatDate(replaces.date)} />} />
      )}
      {replacedBy && (
        <Fact name="Replaced by" value={<TopicLink topic={lineTopic(replacedBy)} hint={formatDate(replacedBy.date)} />} />
      )}
      <Fact
        name="Settled by"
        value={
          settledBy ? (
            <TopicLink
              topic={{
                subject: { kind: settledBy.kind, id: settledBy.id },
                title: settledBy.kind === 'PAYMENT' ? 'Payment' : 'Refund',
                amount: settledBy.amount,
              }}
              hint={`${settledBy.label}, ${formatDate(settledBy.date)}`}
            />
          ) : (
            'Nothing yet'
          )
        }
      />
    </Facts>
  )
}

function wasRounded(unrounded: string): boolean {
  return /\.\d{2}\d*[1-9]/.test(unrounded)
}

function EntryLink({ entry }: { entry: { id: number; title: string; amount: string; recordedOn: string } }) {
  const { id, title, amount, recordedOn } = entry
  return <TopicLink topic={{ subject: { kind: 'ENTRY', id }, title, amount }} hint={formatDate(recordedOn)} />
}

/** Moves on to another amount inside the panel. */
function TopicLink({ topic, hint }: { topic: Topic; hint: string }) {
  const explain = useExplain()
  return (
    <>
      <MuiLink
        component="button"
        type="button"
        onClick={(event) => explain(topic, event.currentTarget)}
        sx={{ fontSize: 'inherit', textAlign: 'left', py: 0.25, verticalAlign: 'baseline' }}
      >
        {topic.title}, {formatMoney(topic.amount)}
      </MuiLink>
      <Typography variant="body2" color="textSecondary">
        {hint}
      </Typography>
    </>
  )
}

/** The entries behind an amount. The sum is the amount as the server gave it, below zero for a credit. */
function Parts({ title, parts, sum }: { title: string; parts: Part[]; sum: string }) {
  if (parts.length === 0) {
    return null
  }
  return (
    <Lines
      title={title}
      lines={parts.map((part) => ({
        key: part.id,
        label: partName(part),
        details: formatDate(part.recordedOn),
        amount: part.amount,
        topic: partTopic(part),
      }))}
      sum={sum}
    />
  )
}

function Lines({ title, lines, sum }: { title: string; lines: AmountLine[]; sum: string }) {
  return (
    <div>
      <Typography id="explain-lines" sx={{ fontWeight: 600, mb: 0.5 }}>
        {title}
      </Typography>
      <AmountTable
        labelledBy="explain-lines"
        headings={['Line', 'Amount']}
        lines={lines}
        total={{ label: 'Together', details: isNegative(sum) ? 'Below zero is a credit.' : undefined, amount: sum }}
      />
    </div>
  )
}

const PAYMENT_WORDS: Record<Exclude<PaymentStatus, 'SUCCEEDED'>, string> = {
  PENDING: 'This payment was started and is not complete yet.',
  FAILED: 'This payment did not go through. No money was taken.',
  CLOSED: 'This payment page was closed. No money was taken.',
}

function Payment({ topic, titleId, policy, id }: PageProps & { id: number }) {
  const statement = useQuery(statementQuery(policy.id))
  const payment = policy.payments.find((one) => one.id === id)
  if (!payment) {
    return <Layout titleId={titleId} title={topic.title} words={GONE} />
  }
  const { amount, status, createdAt, completedAt, reason, demo } = payment
  const card = cardText(payment)
  // Paid twice or too late: the money arrived and was sent back. Only the server knows why.
  const sentBack = status === 'CLOSED' && card !== null && reason !== null
  const words =
    status === 'SUCCEEDED'
      ? `${formatMoney(amount)} was paid by card. Stripe confirmed it.`
      : sentBack
        ? reason
        : PAYMENT_WORDS[status]
  return (
    <Layout titleId={titleId} title={topic.title} words={words} result={formatMoney(amount)}>
      <QueryContent query={statement}>
        {(statement) => (
          <Box sx={{ display: 'grid', gap: 3 }}>
            <Facts>
              <Fact name="Status" value={paymentStatusWords[status]} hint={!sentBack && reason} />
              {card && <Fact name="Card" value={card} />}
              <Fact
                name={completedAt ? 'Date' : 'Started'}
                value={formatTime(completedAt ?? createdAt)}
                hint={demo && <DemoTag kind="payment" />}
              />
              <StripeId line={statement.lines.find((line) => line.kind === 'PAYMENT' && line.id === id)} />
            </Facts>
            <Parts
              title={status === 'PENDING' ? 'What it will settle' : 'What it settled'}
              parts={
                status === 'PENDING' ? partsUnderWay(policy, statement) : partsSettledBy(statement, 'PAYMENT', id)
              }
              sum={amount}
            />
          </Box>
        )}
      </QueryContent>
    </Layout>
  )
}

const REFUND_WORDS: Record<RefundStatus, string> = {
  WAITING_FOR_CARD: 'This money goes back once the customer has chosen a card.',
  PROCESSING: 'This money is on its way back to the customer.',
  SUCCEEDED: 'This money went back to the customer. Stripe confirmed it.',
  FAILED: 'This refund did not go through. It can be sent again.',
  CLOSED: 'The amount changed before this refund was sent, so it was replaced.',
}

function Refund({ topic, titleId, policy, id }: PageProps & { id: number }) {
  const statement = useQuery(statementQuery(policy.id))
  const refund = policy.refunds.find((one) => one.id === id)
  if (!refund) {
    return <Layout titleId={titleId} title={topic.title} words={GONE} />
  }
  const { amount, status, createdAt, completedAt, parts, demo } = refund
  const underWay = status === 'WAITING_FOR_CARD' || status === 'PROCESSING'
  return (
    <Layout titleId={titleId} title={topic.title} words={REFUND_WORDS[status]} result={formatMoney(amount)}>
      <QueryContent query={statement}>
        {(statement) => (
          <Box sx={{ display: 'grid', gap: 3 }}>
            <Facts>
              <Fact name="Status" value={refundStatusWords[status]} />
              {parts.map((part, index) => (
                <Fact
                  key={index}
                  name="Card"
                  value={`${formatMoney(part.amount)} to ${cardText(part)}`}
                  hint={part.reason ?? partStatusWords[part.status]}
                />
              ))}
              <Fact
                name={completedAt ? 'Date' : 'Started'}
                value={formatTime(completedAt ?? createdAt)}
                hint={demo && <DemoTag kind="refund" />}
              />
              <StripeId line={statement.lines.find((line) => line.kind === 'REFUND' && line.id === id)} />
            </Facts>
            <Parts
              title={underWay ? 'What it will settle' : 'What it settled'}
              parts={underWay ? partsUnderWay(policy, statement) : partsSettledBy(statement, 'REFUND', id)}
              sum={`-${amount}`}
            />
          </Box>
        )}
      </QueryContent>
    </Layout>
  )
}

function YearlyPrice({ topic, titleId, policy, coverageId }: PageProps & { coverageId: number }) {
  const coverage = policy.coverages.find((one) => one.id === coverageId)
  const isMain = coverage?.code === 'GENERAL_LIABILITY'
  const { annualSales, businessType } = policy.pricedWith
  return (
    <Layout
      titleId={titleId}
      title={topic.title}
      words={isMain ? BASE_PRICE : 'This coverage has one fixed price for a year. It is the same for every business.'}
      result={isMain ? <Formula>{policy.basePriceFormula}</Formula> : formatMoney(topic.amount)}
    >
      <Facts>
        {isMain && (
          <>
            <Fact name="Yearly sales" value={formatMoney(annualSales)} />
            <Fact name="Kind of business" value={businessTypeName(businessType)} />
            <Fact name="Coverage limit" value={formatLimit(policy.limitAmount)} />
          </>
        )}
        <Fact
          name="What is charged"
          value="Only the days that are covered"
          hint="Each charge on the statement shows how many days it is for."
        />
      </Facts>
    </Layout>
  )
}

function YearlyTotal({ topic, titleId, policy }: PageProps) {
  const counted = policy.coverages.filter((coverage) => coverage.status !== 'WITHDRAWN')
  return (
    <Layout
      titleId={titleId}
      title={topic.title}
      words="The yearly prices of all coverages, added together. Withdrawn coverage does not count."
      result={formatMoney(topic.amount)}
    >
      {counted.length > 0 && (
        <Lines
          title="What it is made of"
          lines={counted.map((coverage) => ({ key: coverage.id, label: coverage.name, ...yearlyPrice(coverage) }))}
          sum={topic.amount}
        />
      )}
    </Layout>
  )
}

/** The amount due or the credit. A payment under way has set its lines aside, and then only the statement has them. */
function Open({ topic, titleId, policy }: PageProps) {
  const statement = useQuery(statementQuery(policy.id))
  const { amountDue, credit, inProgress } = policy.account
  const paying = isPaying(policy) && isZero(amountDue)
  const isCredit = !paying && !isZero(credit)
  const amount = paying ? inProgress : isCredit ? credit : amountDue
  return (
    <Layout
      titleId={titleId}
      title={topic.title}
      words={
        isCredit
          ? 'These lines are not settled yet. Together they are below zero, so it is a credit for the customer.'
          : 'These lines are not paid yet. Together they are the amount due.'
      }
      result={formatMoney(amount)}
    >
      <QueryContent query={statement}>
        {(statement) => (
          <Parts
            title="What it is made of"
            parts={paying ? partsUnderWay(policy, statement) : policy.openLines}
            sum={isCredit ? `-${amount}` : amount}
          />
        )}
      </QueryContent>
    </Layout>
  )
}

type BalanceProps = PageProps & { after: Extract<Subject, { kind: 'BALANCE' }>['after'] }

function Balance({ topic, titleId, policy, after }: BalanceProps) {
  const statement = useQuery(statementQuery(policy.id))
  return (
    <Layout
      titleId={titleId}
      title={after ? topic.title : 'Balance'}
      words={
        (after ? 'Every line of the statement up to this one, added together.' : 'Every line of the statement, added together.') +
        ' Above zero is still to pay. Below zero is a credit.'
      }
      result={formatMoney(topic.amount)}
    >
      <QueryContent query={statement}>
        {({ lines }) => {
          const last = after ? lines.findIndex(({ kind, id }) => kind === after.kind && id === after.id) : lines.length
          return (
            <Lines
              title="What it is made of"
              lines={lines.slice(0, last + 1).map((line) => ({
                key: `${line.kind}-${line.id}`,
                label: line.kind === 'ENTRY' && line.type !== 'EARLY_CANCELLATION_FEE' ? `${entryKind(line)}: ${line.title}` : line.title,
                details: formatDate(line.date),
                amount: line.amount,
                topic: lineTopic(line),
              }))}
              sum={topic.amount}
            />
          )
        }}
      </QueryContent>
    </Layout>
  )
}

function StripeId({ line }: { line: StatementLine | undefined }) {
  return line?.kind !== 'ENTRY' && line?.stripeId ? <Fact name="Id at Stripe" value={<code>{line.stripeId}</code>} /> : null
}
