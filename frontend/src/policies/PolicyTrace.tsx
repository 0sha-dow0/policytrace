import Box from '@mui/material/Box'
import { colors, visuallyHidden } from '../theme'
import type { PolicyStatus } from './policies'

type StepState = 'done' | 'now' | 'later'

/** A step reads as a task until it is done, so "Signed" never stands there before someone signed. */
const STEPS = [
  { done: 'Issued', open: 'Issue' },
  { done: 'Signed', open: 'Sign' },
  { done: 'Paid', open: 'Pay' },
  { done: 'Active', open: 'Active' },
]
const CURRENT: Partial<Record<PolicyStatus, number>> = { AWAITING_SIGNATURE: 1, AWAITING_PAYMENT: 2 }
const SPOKEN: Record<StepState, string> = { done: 'done', now: 'next', later: 'later' }

/** How far a policy has come, drawn like the logo: linked points, and the pink one is where it stands. */
export function PolicyTrace({ status, startsLater = false }: { status: PolicyStatus; startsLater?: boolean }) {
  const current = CURRENT[status] ?? (startsLater ? 3 : STEPS.length)
  return (
    <Box component="ol" aria-label="Progress" sx={{ display: 'flex', listStyle: 'none', m: 0, p: 0, maxWidth: 520 }}>
      {STEPS.map((step, index) => {
        const state = index < current ? 'done' : index === current ? 'now' : 'later'
        return (
          <Box
            component="li"
            key={step.done}
            sx={{
              flex: index < STEPS.length - 1 ? 1 : 'none',
              color: state === 'later' ? 'text.secondary' : 'text.primary',
              fontWeight: state === 'now' ? 700 : 400,
              fontSize: '0.9375rem',
            }}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', mb: 0.75 }} aria-hidden="true">
              <Point state={state} />
              {index < STEPS.length - 1 && (
                <Box sx={{ flexGrow: 1, height: 3, bgcolor: index < current ? colors.ink : colors.fieldLine }} />
              )}
            </Box>
            {state === 'done' ? step.done : step.open}
            <Box component="span" sx={visuallyHidden}>{`, ${SPOKEN[state]}`}</Box>
          </Box>
        )
      })}
    </Box>
  )
}

const FILL: Record<StepState, string> = { done: colors.cerulean, now: colors.pink, later: '#FFFFFF' }

function Point({ state }: { state: StepState }) {
  return (
    <Box
      sx={{
        width: 22,
        height: 22,
        flex: 'none',
        borderRadius: '50%',
        border: `3px solid ${state === 'later' ? colors.fieldLine : colors.ink}`,
        bgcolor: FILL[state],
        display: 'grid',
        placeItems: 'center',
      }}
    >
      {state === 'done' && (
        <svg width="10" height="10" viewBox="0 0 10 10">
          <path d="M2 5.2 4.2 7.4 8 3" fill="none" stroke={colors.ink} strokeWidth="2" strokeLinecap="round" />
        </svg>
      )}
    </Box>
  )
}
