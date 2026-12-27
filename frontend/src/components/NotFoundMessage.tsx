import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { Link } from 'react-router'

/** Another customer's record looks the same as one that does not exist, so the message covers both. */
export function NotFoundMessage() {
  return (
    <Box sx={{ display: 'grid', gap: 2, justifyItems: 'start' }}>
      <Typography role="alert">
        There is nothing here that you can see. The link may be old, or it belongs to another login.
      </Typography>
      <Button component={Link} to="/" variant="contained">
        Go to the start page
      </Button>
    </Box>
  )
}
