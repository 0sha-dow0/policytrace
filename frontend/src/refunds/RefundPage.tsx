import { useEffect, useState } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import FormControl from '@mui/material/FormControl'
import FormControlLabel from '@mui/material/FormControlLabel'
import FormLabel from '@mui/material/FormLabel'
import MuiLink from '@mui/material/Link'
import Radio from '@mui/material/Radio'
import RadioGroup from '@mui/material/RadioGroup'
import Typography from '@mui/material/Typography'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { ApiError } from '../api/http'
import { recordId } from '../api/recordId'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { AmountTable } from '../components/AmountTable'
import { NotFoundMessage } from '../components/NotFoundMessage'
import { QueryContent } from '../components/QueryContent'
import { ResultPage } from '../components/ResultPage'
import { RetryAlert } from '../components/RetryAlert'
import { Section } from '../components/Section'
import { ExplainArea } from '../explain/ExplainArea'
import { formatMoney, isZero } from '../format/money'
import { cardText } from '../payments/payments'
import { CorrectionSummary, useOpenCorrection } from '../policies/CorrectionSummary'
import { policyQuery, refreshPolicies, type Policy } from '../policies/policies'
import { useUser } from '../session/UserContext'
import {
  cardName,
  confirmRefund,
  hasFailedPart,
  openRefund,
  partStatusWords,
  refundCardsQuery,
  refundQuery,
  retryRefund,
  type CardChoice,
  type Refund,
  type RefundCards,
} from './refunds'

/** Where the policyholder chooses a card, and where both see what became of the refund. */
export function RefundPage() {
  const id = recordId(useParams().id)
  return id === null ? <NotFoundPageContent /> : <RefundById key={id} refundId={id} />
}

function RefundById({ refundId }: { refundId: number }) {
  const client = useQueryClient()
  const isBroker = useUser().role === 'BROKER'
  const query = useQuery(refundQuery(refundId))
  const refund = query.data
  const status = refund?.status

  useEffect(() => {
    if (status) {
      void refreshPolicies(client)
    }
  }, [client, status])

  if (query.error instanceof ApiError && query.error.status === 404) {
    return <NotFoundPageContent />
  }
  if (!refund) {
    return query.error ? (
      <ResultPage
        title="We could not check the refund"
        more={<RetryAlert error={query.error} onTryAgain={() => void query.refetch()} />}
      >
        Nothing is lost.
      </ResultPage>
    ) : (
      <ResultPage title="Checking the refund">Asking how the refund stands.</ResultPage>
    )
  }
  if (status === 'WAITING_FOR_CARD' && !isBroker) {
    return (
      <ResultPage
        title="Choose the card for your refund"
        more={
          <>
            <RefundReason refund={refund} />
            <ChooseCard refund={refund} />
            <PolicyLink refund={refund} />
          </>
        }
      >
        {formatMoney(refund.amount)} goes back to a card that you paid with.
      </ResultPage>
    )
  }
  return <RefundResult refund={refund} />
}

/** Why there is a refund, if the page before this one has already loaded it for the same refund. */
function RefundReason({ refund }: { refund: Refund }) {
  const { data: policy } = useQuery({ ...policyQuery(refund.policyId), enabled: false })
  return policy && openRefund(policy)?.id === refund.id ? <KnownReason policy={policy} refund={refund} /> : null
}

function KnownReason({ policy, refund }: { policy: Policy; refund: Refund }) {
  const correction = useOpenCorrection(policy, refund.amount, { ask: false })
  return (
    correction && (
      <ExplainArea policy={policy}>
        <CorrectionSummary {...correction} />
      </ExplainArea>
    )
  )
}

function ChooseCard({ refund }: { refund: Refund }) {
  const cards = useQuery(refundCardsQuery(refund.id))
  return (
    <Box sx={{ width: '100%', maxWidth: 560 }}>
      <QueryContent query={cards}>{(cards) => <CardForm refund={refund} choices={cards} />}</QueryContent>
    </Box>
  )
}

function CardForm({ refund, choices: { cards, split, amount } }: { refund: Refund; choices: RefundCards }) {
  const possible = cards.filter((card) => card.possible)
  const [picked, setPicked] = useState<string | null>(null)
  const chosen = possible.length === 1 ? possible[0] : possible.find((card) => card.cardId === picked)
  const choice: CardChoice | null = split ? { split: true } : chosen ? { cardId: chosen.cardId } : null
  const confirm = useRefundAction((choice: CardChoice) => confirmRefund(refund.id, choice), refund)
  const send = () => choice && confirm.start(choice)

  return (
    <Box
      component="form"
      onSubmit={(event) => {
        event.preventDefault()
        send()
      }}
      sx={{ display: 'grid', gap: 3, justifyItems: 'start' }}
    >
      <FormControl disabled={confirm.isPending}>
        <FormLabel id="cards">{split ? 'Your cards' : 'Card'}</FormLabel>
        <RadioGroup
          aria-labelledby="cards"
          name="card"
          value={chosen?.cardId ?? ''}
          onChange={(_event, cardId) => setPicked(cardId)}
          sx={{ gap: 1 }}
        >
          {cards.map((card) => (
            <FormControlLabel
              key={card.cardId}
              value={card.cardId}
              disabled={!card.possible || confirm.isPending}
              control={<Radio />}
              sx={{ alignItems: 'flex-start', '& .MuiRadio-root': { mt: '-9px' } }}
              label={
                <>
                  {cardName(card)}
                  <Typography variant="body2" color={card.possible ? 'textSecondary' : undefined}>
                    {card.reason ?? `Can take back up to ${formatMoney(card.canTake)}.`}
                  </Typography>
                </>
              }
            />
          ))}
        </RadioGroup>
      </FormControl>
      {split && (
        <Box sx={{ width: '100%' }}>
          <Section
            id="split"
            title="How it is divided"
            note="No single card can take the full amount, so it goes back to more than one."
          >
            <AmountTable
              labelledBy="split"
              headings={['Card', 'Amount']}
              lines={split.map((part, index) => ({ key: index, label: cardName(part), amount: part.amount }))}
              total={{ label: 'Refund', amount }}
            />
          </Section>
        </Box>
      )}
      <ActionAlert error={confirm.error} onTryAgain={send} neverTwice />
      <Button type="submit" variant="contained" size="large" disabled={!choice} loading={confirm.isPending}>
        Refund {formatMoney(amount)}
      </Button>
      <Typography variant="body2" color="textSecondary">
        This is a test refund. No real money moves.
      </Typography>
    </Box>
  )
}

/** Shows the refund that came back, or finds out how it really stands when something went wrong. */
function useRefundAction<TInput>(send: (input: TInput) => Promise<Refund>, { id }: Refund) {
  const client = useQueryClient()
  const { queryKey } = refundQuery(id)
  return useAction({
    mutationFn: send,
    onSuccess: async (refund) => {
      await client.cancelQueries({ queryKey })
      client.setQueryData(queryKey, refund)
      void refreshPolicies(client)
    },
    onError: () => {
      void client.invalidateQueries({ queryKey })
      void refreshPolicies(client)
    },
  })
}

function RefundResult({ refund }: { refund: Refund }) {
  const retry = useRefundAction<void>(() => retryRefund(refund.id), refund)
  // After a refund that failed completely, a later charge can use up the credit. Then nothing is left to send.
  const failed = refund.status === 'FAILED'
  const policy = useQuery({ ...policyQuery(refund.policyId), enabled: failed })
  const creditLeft = policy.data !== undefined && !isZero(policy.data.account.credit)
  const canSendAgain = failed ? creditLeft : hasFailedPart(refund)
  const { title, text } = describe(refund, useUser().role === 'BROKER', creditLeft)
  return (
    <ResultPage
      title={title}
      more={
        <>
          {refund.parts.length > 0 && (
            <Box sx={{ width: '100%', maxWidth: 560 }}>
              <Section id="parts" title="Where it goes">
                <AmountTable
                  labelledBy="parts"
                  headings={['Card', 'Amount']}
                  lines={refund.parts.map((part, index) => ({
                    key: index,
                    label: cardText(part),
                    details: (
                      <>
                        <strong>{partStatusWords[part.status]}</strong>
                        {part.reason && `. ${part.reason}`}
                      </>
                    ),
                    amount: part.amount,
                  }))}
                  total={{ label: 'Refund', amount: refund.amount }}
                />
              </Section>
            </Box>
          )}
          <ActionAlert error={retry.error} onTryAgain={() => retry.start()} neverTwice />
          {canSendAgain && (
            <Button variant="contained" loading={retry.isPending} onClick={() => retry.start()}>
              Send the failed part again
            </Button>
          )}
          <PolicyLink refund={refund} />
        </>
      }
    >
      {text}
    </ResultPage>
  )
}

function describe(refund: Refund, isBroker: boolean, creditLeft: boolean): { title: string; text: string } {
  const amount = formatMoney(refund.amount)
  switch (refund.status) {
    case 'WAITING_FOR_CARD':
      return {
        title: 'Waiting for the customer to choose a card',
        text: `${amount} goes back to a card that they paid with. They choose it on their own page.`,
      }
    case 'PROCESSING':
      return hasFailedPart(refund)
        ? {
            title: 'A part of the refund did not go through',
            text: 'Only the failed part is sent again. What was refunded stays refunded.',
          }
        : { title: 'The refund is on its way', text: `Stripe is sending ${amount} back. This page checks again.` }
    case 'SUCCEEDED':
      return { title: 'The refund is complete', text: `${amount} went back. Stripe confirmed it.` }
    case 'FAILED':
      return { title: 'The refund did not go through', text: `No money moved.${creditLeft ? ' It can be sent again.' : ''}` }
    case 'CLOSED':
      return {
        title: 'This refund was replaced',
        text: `The amount changed before it was sent. ${isBroker ? 'The' : 'Your'} policy shows what is open now.`,
      }
  }
}

function PolicyLink({ refund }: { refund: Refund }) {
  return (
    <MuiLink component={Link} to={`/policies/${refund.policyId}`} sx={{ py: 0.5 }}>
      Go to the policy
    </MuiLink>
  )
}

function NotFoundPageContent() {
  return (
    <ResultPage title="Refund not found" more={<NotFoundMessage />}>
      {null}
    </ResultPage>
  )
}
