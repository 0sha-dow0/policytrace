import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { colors } from '../theme'

/** Two linked points: an amount, and the reason it traces back to. */
export function Logo() {
  return (
    <Box sx={{ display: 'inline-flex', alignItems: 'center', gap: 1.25, color: colors.ink }}>
      <svg width="30" height="26" viewBox="1 1 30 26" aria-hidden="true">
        <path d="M8 8v7a5 5 0 0 0 5 5h11" fill="none" stroke={colors.ink} strokeWidth="3" />
        <circle cx="8" cy="8" r="5" fill={colors.cerulean} stroke={colors.ink} strokeWidth="2.5" />
        <circle cx="24" cy="20" r="5" fill={colors.pink} stroke={colors.ink} strokeWidth="2.5" />
      </svg>
      <Typography component="span" sx={{ fontSize: '1.25rem', fontWeight: 700, letterSpacing: '-0.02em' }}>
        PolicyTrace
      </Typography>
    </Box>
  )
}
