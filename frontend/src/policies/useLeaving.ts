import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { leaveFor } from '../api/leave'
import { useAction } from '../api/useAction'
import { refreshAfterError, refreshPolicies } from './policies'

/**
 * For buttons that end on DocuSign or Stripe. Busy from the click until the browser has left, so it
 * cannot be pressed twice.
 */
export function useLeaving(getAddress: () => Promise<{ url: string }>) {
  const client = useQueryClient()
  const { start, reset, isPending, isSuccess, error } = useAction({
    mutationFn: async () => leaveFor((await getAddress()).url),
    onError: (error) => refreshAfterError(client, error),
  })

  useEffect(() => {
    // The browser's Back button can bring this page back exactly as it was left, busy button included.
    const cameBack = (event: PageTransitionEvent) => {
      if (event.persisted) {
        reset()
        refreshPolicies(client)
      }
    }
    window.addEventListener('pageshow', cameBack)
    return () => window.removeEventListener('pageshow', cameBack)
  }, [client, reset])

  return { leave: () => start(), isLeaving: isPending || isSuccess, error }
}
