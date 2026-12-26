import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { Link } from 'react-router'
import { MessagePage } from '../components/MessagePage'
import { PageHeading } from '../components/PageHeading'

export function NotFoundPage() {
  return (
    <MessagePage>
      <PageHeading title="Page not found">Page not found</PageHeading>
      <Typography>There is no page at this address. The link may be old or mistyped.</Typography>
      <Button component={Link} to="/" variant="contained">
        Go to the start page
      </Button>
    </MessagePage>
  )
}
