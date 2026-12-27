import { infiniteQueryOptions } from '@tanstack/react-query'
import { apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'

export type IntegrationEvent = {
  id: number
  createdAt: string
  /** For example service:stripe. */
  service: string
  /** OUT: we asked them. IN: they told us. */
  direction: 'OUT' | 'IN'
  action: string
  externalId: string | null
  result: 'OK' | 'FAILED' | 'IGNORED'
  summary: string
}

/** Newest first. `next` leads to the older ones, and is null at the end. */
export type EventPage = { events: IntegrationEvent[]; next: number | null }

export const eventsQuery = infiniteQueryOptions({
  queryKey: ['integration-events'],
  queryFn: ({ pageParam, signal }) =>
    untilAwake(
      (attempt) => apiGet<EventPage>(`/integration-events${pageParam === null ? '' : `?before=${pageParam}`}`, attempt),
      signal,
    ),
  initialPageParam: null as number | null,
  getNextPageParam: (last) => last.next,
  staleTime: 0,
})
