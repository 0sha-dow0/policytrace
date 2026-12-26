import Typography from '@mui/material/Typography'
import { keyframes } from '@mui/material/styles'

// Usually the answer arrives at once. Waiting a moment avoids a flash of "Loading".
const appear = keyframes`from { visibility: hidden } to { visibility: visible }`

export function LoadingText() {
  return <Typography sx={{ animation: `${appear} 400ms step-end backwards` }}>Loading</Typography>
}
