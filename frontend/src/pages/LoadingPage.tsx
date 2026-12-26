import Box from '@mui/material/Box'
import Typography from '@mui/material/Typography'
import { keyframes } from '@mui/material/styles'
import { MessagePage } from '../components/MessagePage'
import { WakingMessage } from '../components/WakingMessage'

// Usually the answer arrives at once. Waiting a moment avoids a flash of "Loading".
const appear = keyframes`from { visibility: hidden } to { visibility: visible }`

export function LoadingPage() {
  return (
    <MessagePage>
      <title>Loading | PolicyTrace</title>
      <Box sx={{ width: '100%' }}>
        <WakingMessage
          waiting
          atFirst={<Typography sx={{ animation: `${appear} 400ms step-end backwards` }}>Loading</Typography>}
        />
      </Box>
    </MessagePage>
  )
}
