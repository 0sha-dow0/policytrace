import type { ReactNode } from 'react'
import Box from '@mui/material/Box'

/** Room for messages above the main content. Takes no space while there are none. */
export function Notices({ children }: { children: ReactNode }) {
  return <Box sx={{ '& .MuiAlert-root, & [role=status] > *': { mb: 3 } }}>{children}</Box>
}
