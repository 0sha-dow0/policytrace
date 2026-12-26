import Chip from '@mui/material/Chip'
import { colors } from '../theme'
import type { PolicyStatus } from './policies'
import { statusWord } from './status'

const BACKGROUND: Record<PolicyStatus, string> = {
  AWAITING_SIGNATURE: colors.pink,
  AWAITING_PAYMENT: colors.pink,
  ACTIVE: colors.cerulean,
  EXPIRED: colors.line,
  WITHDRAWN: colors.line,
  CANCELLED: colors.line,
}

export function StatusChip({ policy }: { policy: { status: PolicyStatus; startDate: string } }) {
  return (
    <Chip
      label={statusWord(policy)}
      sx={{ bgcolor: BACKGROUND[policy.status], color: colors.ink, fontWeight: 600, fontSize: '0.9375rem' }}
    />
  )
}
