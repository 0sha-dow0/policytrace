import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { amountStyle } from '../theme'

export function Facts({ children }: { children: ReactNode }) {
  return (
    <Box component="dl" sx={{ m: 0, display: 'grid', gap: 2.5 }}>
      {children}
    </Box>
  )
}

export function Fact({ name, value, hint }: { name: string; value: ReactNode; hint?: ReactNode }) {
  return (
    <div>
      <Typography component="dt" variant="body2" sx={{ fontWeight: 600 }}>
        {name}
      </Typography>
      <Box component="dd" sx={{ m: 0 }}>
        <Typography component="div" sx={{ ...amountStyle, overflowWrap: 'anywhere' }}>
          {value}
        </Typography>
        {hint && (
          <Typography component="div" variant="body2" color="textSecondary" sx={{ overflowWrap: 'anywhere' }}>
            {hint}
          </Typography>
        )}
      </Box>
    </div>
  )
}
