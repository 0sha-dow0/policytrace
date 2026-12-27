import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import { colors } from '../theme'

type Props = { children: ReactNode; code?: boolean }

/** A small label that is not a button. With `code`, for names that machines use, such as service:stripe. */
export function Tag({ children, code = false }: Props) {
  return (
    <Box
      component="span"
      sx={{
        display: 'inline-block',
        px: 0.875,
        borderRadius: 0.75,
        bgcolor: colors.quiet,
        border: `1px solid ${colors.line}`,
        color: colors.ink,
        fontSize: '0.8125rem',
        lineHeight: 1.6,
        fontFamily: code ? 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace' : undefined,
        whiteSpace: 'nowrap',
      }}
    >
      {children}
    </Box>
  )
}
