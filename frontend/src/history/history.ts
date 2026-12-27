import { queryOptions } from '@tanstack/react-query'
import { apiGet } from '../api/http'
import { untilAwake } from '../api/untilAwake'

export type HistoryEvent = {
  id: number
  type: string
  title: string
  /** Empty when a service did it. */
  who: string | null
  /** For example service:stripe. */
  service: string | null
  recordedOn: string
  recordedAt: string
  reason: string | null
  details: { label: string; before: string | null; after: string | null }[]
}

/** Newest first. */
export function historyQuery(policyId: number) {
  return queryOptions({
    queryKey: ['policies', 'history', policyId],
    queryFn: ({ signal }) =>
      untilAwake((attempt) => apiGet<HistoryEvent[]>(`/policies/${policyId}/history`, attempt), signal),
    staleTime: 0,
  })
}
