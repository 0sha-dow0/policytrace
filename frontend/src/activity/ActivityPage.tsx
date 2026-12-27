import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import { useTheme } from '@mui/material/styles'
import Table from '@mui/material/Table'
import TableBody from '@mui/material/TableBody'
import TableCell from '@mui/material/TableCell'
import TableHead from '@mui/material/TableHead'
import TableRow from '@mui/material/TableRow'
import Typography from '@mui/material/Typography'
import useMediaQuery from '@mui/material/useMediaQuery'
import { useInfiniteQuery } from '@tanstack/react-query'
import { PageHeading } from '../components/PageHeading'
import { QueryContent } from '../components/QueryContent'
import { RetryAlert } from '../components/RetryAlert'
import { Tag } from '../components/Tag'
import { formatTime } from '../format/dates'
import { amountStyle, colors } from '../theme'
import { eventsQuery, type IntegrationEvent } from './events'

const HEADING_ID = 'integration-log'

/** Every message between this app and Stripe or DocuSign. Only for the broker. */
export function ActivityPage() {
  const log = useInfiniteQuery(eventsQuery)
  const { data, error, refetch, hasNextPage, isFetchingNextPage, isFetchNextPageError, fetchNextPage } = log
  return (
    <>
      <Box id={HEADING_ID}>
        <PageHeading title="Integration log">Integration log</PageHeading>
      </Box>
      <Typography color="textSecondary" sx={{ mt: 0.5, maxWidth: '65ch' }}>
        Every message between this app and Stripe or DocuSign, newest first. Both are test versions.
      </Typography>
      <Box sx={{ mt: 3 }}>
        {/* A problem with older messages is shown at the button that asked for them. */}
        <QueryContent
          query={{ data: data?.pages.flatMap((page) => page.events), error: isFetchNextPageError ? null : error, refetch }}
        >
          {(events) => (events.length === 0 ? <Typography>No messages yet.</Typography> : <EventList events={events} />)}
        </QueryContent>
        {isFetchNextPageError ? (
          <Box sx={{ mt: 3 }}>
            <RetryAlert error={error} onTryAgain={() => void fetchNextPage()} />
          </Box>
        ) : (
          hasNextPage && (
            <Button variant="outlined" loading={isFetchingNextPage} onClick={() => void fetchNextPage()} sx={{ mt: 3 }}>
              Load more
            </Button>
          )
        )}
      </Box>
    </>
  )
}

const DIRECTIONS: Record<IntegrationEvent['direction'], string> = { OUT: 'Sent', IN: 'Received' }
const RESULTS: Record<IntegrationEvent['result'], string> = { OK: 'OK', FAILED: 'Failed', IGNORED: 'Ignored' }

/** A table on a laptop, and one block for each message on a phone. */
function EventList({ events }: { events: IntegrationEvent[] }) {
  const narrow = useMediaQuery(useTheme().breakpoints.down('md'))
  if (narrow) {
    return (
      <Box
        component="ul"
        aria-labelledby={HEADING_ID}
        sx={{ listStyle: 'none', m: 0, p: 0, borderTop: `1px solid ${colors.line}` }}
      >
        {events.map((event) => (
          <Box component="li" key={event.id} sx={{ py: 1.75, borderBottom: `1px solid ${colors.line}` }}>
            <Typography variant="body2" color="textSecondary" sx={{ ...amountStyle, mb: 0.5 }}>
              {formatTime(event.createdAt)}
            </Typography>
            <Tag code>{event.service}</Tag> {DIRECTIONS[event.direction]}, <Result {...event} />
            <What {...event} />
            <ExternalId {...event} />
          </Box>
        ))}
      </Box>
    )
  }
  return (
    <Table aria-labelledby={HEADING_ID} sx={{ '& td': { verticalAlign: 'top' } }}>
      <TableHead>
        <TableRow>
          <TableCell>Time</TableCell>
          <TableCell>Service</TableCell>
          <TableCell>Direction</TableCell>
          <TableCell>What</TableCell>
          <TableCell>Id</TableCell>
          <TableCell>Result</TableCell>
        </TableRow>
      </TableHead>
      <TableBody>
        {events.map((event) => (
          <TableRow key={event.id}>
            <TableCell sx={amountStyle}>{formatTime(event.createdAt)}</TableCell>
            <TableCell>
              <Tag code>{event.service}</Tag>
            </TableCell>
            <TableCell>{DIRECTIONS[event.direction]}</TableCell>
            <TableCell>
              <What {...event} />
            </TableCell>
            <TableCell sx={{ width: '20%' }}>
              <ExternalId {...event} />
            </TableCell>
            <TableCell>
              <Result {...event} />
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}

function What({ summary, action }: IntegrationEvent) {
  return (
    <Box sx={{ overflowWrap: 'anywhere' }}>
      {summary}
      <Typography variant="body2" color="textSecondary">
        {action}
      </Typography>
    </Box>
  )
}

function ExternalId({ externalId }: IntegrationEvent) {
  return (
    externalId && (
      <Box component="code" sx={{ fontSize: '0.8125rem', overflowWrap: 'anywhere' }}>
        {externalId}
      </Box>
    )
  )
}

function Result({ result }: IntegrationEvent) {
  return <Box component="span" sx={{ fontWeight: result === 'FAILED' ? 700 : 400 }}>{RESULTS[result]}</Box>
}
