import Box from '@mui/material/Box'
import { colors, visuallyHidden } from '../theme'

/** One value that a change replaced. Written by the server, ready to show. */
export type Change = { label: string; before: string | null; after: string | null }

/** For example "Yearly sales: $500,000.00 → $600,000.00". With only one value, just that one. */
export function Changed({ label, before, after }: Change) {
  return (
    <div>
      {label}:{' '}
      {before && after && (
        <>
          {before}
          <span aria-hidden="true"> → </span>
          <Box component="span" sx={visuallyHidden}>{' changed to '}</Box>
        </>
      )}
      <Box component="span" sx={{ color: colors.ink }}>
        {after ?? before}
      </Box>
    </div>
  )
}
