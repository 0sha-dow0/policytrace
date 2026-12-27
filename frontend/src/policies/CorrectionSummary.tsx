import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { formatMoney } from '../format/money'
import { entryKind, type EntryType } from '../statement/statement'
import { amountStyle, colors } from '../theme'
import { isPaying } from './nextStep'
import { statementQuery, type Policy } from './policies'

type UnsettledLine = { id: number; type: EntryType; coverageName: string | null; amount: string }

/**
 * The sentence of the latest correction, for the amount that is open. Null when no correction is part of it.
 * The sentence is about one correction only. When the amount has other parts as well, `lines` names all of them.
 */
export function useOpenCorrection(policy: Policy, amount: string | undefined) {
  const lines = useUnsettledLines(policy)
  const sentence = policy.corrections[0]?.sentence
  if (!sentence || !amount) {
    return null
  }
  const namesAmount = sentence.includes(formatMoney(amount))
  if (!lines) {
    return namesAmount ? { sentence, lines: [] } : null
  }
  const types = lines.map((line) => line.type)
  if (!types.includes('REVERSAL') && !types.includes('REBILL')) {
    return null
  }
  const isOneCorrection = lines.length === 2 && types.includes('REVERSAL') && types.includes('REBILL')
  return { sentence, lines: isOneCorrection && namesAmount ? [] : lines }
}

/** The lines behind the amount. A payment under way has reserved them, and then only the statement has them. */
function useUnsettledLines(policy: Policy): UnsettledLine[] | undefined {
  const paying = isPaying(policy)
  const statement = useQuery({
    ...statementQuery(policy.id),
    enabled: paying && policy.corrections.length > 0,
  })
  if (!paying) {
    return policy.openLines
  }
  const notReserved = policy.openLines.map((line) => line.id)
  return statement.data?.lines
    .filter((line) => line.kind === 'ENTRY')
    .filter((entry) => !entry.settledBy && !notReserved.includes(entry.id))
    .map(({ id, type, title, amount }) => ({ id, type, coverageName: title, amount }))
}

type Props = { sentence: string; lines: UnsettledLine[]; children: ReactNode }

/** Why the amount below is what it is. */
export function CorrectionSummary({ sentence, lines, children }: Props) {
  return (
    <Box sx={{ mb: 3, display: 'grid', gap: 1.5 }}>
      <Typography sx={{ fontSize: '1.1875rem', maxWidth: '52ch', overflowWrap: 'anywhere' }}>{sentence}</Typography>
      {lines.length > 0 && (
        <Box
          component="ul"
          aria-label="What is open"
          sx={{ listStyle: 'none', m: 0, p: 0, maxWidth: 520, borderBottom: `1px solid ${colors.fieldLine}` }}
        >
          {lines.map((line) => (
            <Box
              component="li"
              key={line.id}
              sx={{ display: 'flex', justifyContent: 'space-between', gap: 2, py: 0.75 }}
            >
              <span>{nameOf(line)}</span>
              <Box component="span" sx={{ ...amountStyle, whiteSpace: 'nowrap' }}>
                {formatMoney(line.amount)}
              </Box>
            </Box>
          ))}
        </Box>
      )}
      {children}
    </Box>
  )
}

/** Only the early cancellation fee belongs to no coverage. */
function nameOf({ type, coverageName }: UnsettledLine): string {
  return type === 'EARLY_CANCELLATION_FEE'
    ? entryKind(type)
    : `${entryKind(type)}: ${coverageName ?? entryKind('EARLY_CANCELLATION_FEE')}`
}
