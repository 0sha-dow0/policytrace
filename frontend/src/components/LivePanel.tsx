import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import type { LiveAnswer } from '../api/useLiveAnswer'
import { formatMoney } from '../format/money'
import { amountStyle, colors, visuallyHidden } from '../theme'
import { fieldErrors } from './fieldErrors'
import { RetryAlert } from './RetryAlert'

type Props<T> = {
  id: string
  title: string
  live: LiveAnswer<T>
  /** What is still missing before there can be an answer. */
  missing: string
  /** The most important result in a few words, for screen readers. */
  announce: (answer: T) => string
  children: (answer: T) => ReactNode
  /** Always shown below the answer. */
  footer?: ReactNode
}

/** Money that the server works out while someone fills in a form. */
export function LivePanel<T>({ id, title, live, missing, announce, children, footer }: Props<T>) {
  const updating = live.state === 'updating'
  const shown = live.state === 'ready' ? live.answer : updating ? live.lastAnswer : undefined
  return (
    <Box
      component="section"
      aria-labelledby={id}
      sx={{ bgcolor: colors.mist, borderRadius: 2, p: { xs: 2.5, md: 3 } }}
    >
      <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 2 }}>
        <Typography variant="h2" id={id}>
          {title}
        </Typography>
        <Typography variant="body2" aria-hidden="true">
          {updating && 'Updating'}
        </Typography>
      </Box>
      <Box role="status" sx={visuallyHidden}>
        {live.state === 'ready' ? announce(live.answer) : updating && 'Updating the price'}
      </Box>
      <Box sx={{ mt: 1.5, display: 'grid', gap: 2.5 }}>
        {live.state === 'incomplete' && <Typography>{missing}</Typography>}
        {updating && !shown && <Typography>Working out the price.</Typography>}
        {live.state === 'failed' && <Problem {...live} />}
        {shown && (
          <Box aria-busy={updating} sx={{ opacity: updating ? 0.45 : 1 }}>
            {children(shown)}
          </Box>
        )}
        {footer}
      </Box>
    </Box>
  )
}

function Problem({ error, tryAgain }: { error: Error; tryAgain: () => void }) {
  return Object.keys(fieldErrors(error)).length > 0 ? (
    <Typography>There is no price yet. Please fix the marked field first.</Typography>
  ) : (
    <RetryAlert error={error} onTryAgain={tryAgain} />
  )
}

/** The one amount that counts, below the lines it comes from. */
export function PanelTotal({ label, amount }: { label: string; amount: string }) {
  return (
    <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 2, mt: 2 }}>
      <Typography sx={{ fontWeight: 600 }}>{label}</Typography>
      <Typography
        sx={{ ...amountStyle, fontSize: { xs: '1.75rem', md: '2rem' }, fontWeight: 700, letterSpacing: '-0.02em' }}
      >
        {formatMoney(amount)}
      </Typography>
    </Box>
  )
}
