import Box from '@mui/material/Box'
import { LoadingText } from '../components/LoadingText'
import { MessagePage } from '../components/MessagePage'
import { WakingMessage } from '../components/WakingMessage'

export function LoadingPage() {
  return (
    <MessagePage>
      <title>Loading | PolicyTrace</title>
      <Box sx={{ width: '100%' }}>
        <WakingMessage waiting atFirst={<LoadingText />} />
      </Box>
    </MessagePage>
  )
}
