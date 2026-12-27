import { useId, useState } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { QueryContent } from '../components/QueryContent'
import { Section } from '../components/Section'
import { Tag } from '../components/Tag'
import { formatDate } from '../format/dates'
import { useFollowPolicy, type Policy } from '../policies/policies'
import { amountStyle, colors, visuallyHidden } from '../theme'
import { historyQuery, type HistoryEvent } from './history'

const SHOWN_AT_FIRST = 5

/** Who did what, and what changed. */
export function HistorySection({ policy }: { policy: Policy }) {
  const history = useQuery(historyQuery(policy.id))
  useFollowPolicy(policy, historyQuery)
  return (
    <Section id="history" title="History" note="Everything that happened to this policy, newest first.">
      <QueryContent query={history}>
        {(events) => (events.length === 0 ? <Typography>Nothing yet.</Typography> : <Events events={events} />)}
      </QueryContent>
    </Section>
  )
}

function Events({ events }: { events: HistoryEvent[] }) {
  const [all, setAll] = useState(false)
  const listId = useId()
  return (
    <>
      <Box component="ol" id={listId} sx={{ listStyle: 'none', m: 0, p: 0, borderTop: `1px solid ${colors.line}` }}>
        {events.slice(0, all ? undefined : SHOWN_AT_FIRST).map((event) => (
          <Event key={event.id} event={event} />
        ))}
      </Box>
      {events.length > SHOWN_AT_FIRST && (
        <Button variant="outlined" aria-expanded={all} aria-controls={listId} onClick={() => setAll(!all)} sx={{ mt: 2 }}>
          {all ? `Show the ${SHOWN_AT_FIRST} newest` : `Show all ${events.length}`}
        </Button>
      )}
    </>
  )
}

function Event({ event: { title, who, service, recordedOn, reason, details } }: { event: HistoryEvent }) {
  return (
    <Box component="li" sx={{ py: 1.75, borderBottom: `1px solid ${colors.line}`, overflowWrap: 'anywhere' }}>
      <Typography sx={{ fontWeight: 600 }}>{title}</Typography>
      <Typography component="div" variant="body2" color="textSecondary" sx={{ ...amountStyle, mt: 0.25 }}>
        {formatDate(recordedOn)}, {who || (service && <Tag code>{service}</Tag>)}
        {details.map((detail, index) => (
          <div key={index}>
            {detail.label}: <Change {...detail} />
          </div>
        ))}
        {reason && <div>Reason: {reason}</div>}
      </Typography>
    </Box>
  )
}

function Change({ before, after }: HistoryEvent['details'][number]) {
  const value = <Box component="span" sx={{ color: colors.ink }}>{after ?? before}</Box>
  return before && after ? (
    <>
      {before}
      <span aria-hidden="true"> → </span>
      <Box component="span" sx={visuallyHidden}>{' changed to '}</Box>
      {value}
    </>
  ) : (
    value
  )
}
