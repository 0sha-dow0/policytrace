import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { leaveFor } from '../api/leave'
import { useAction } from '../api/useAction'
import { refreshAfterError, refreshPolicies } from './policies'

/**
 * For buttons that end on DocuSign or Stripe. Busy from the click until the browser has left, so it
 * cannot be pressed twice. Without an address there is nothing left to do over there: the person stays,
 * and the button is busy until the policy on screen is up to date.
 */
export function useLeaving(getAddress: () => Promise<{ url: string | null }>, onStay?: () => void) {
  const client = useQueryClient()
  const { start, reset, isPending, data, error } = useAction({
    mutationFn: async (): Promise<'left' | 'stayed'> => {
      const { url } = await getAddress()
      if (url !== null) {
        leaveFor(url)
        return 'left'
      }
      onStay?.()
      await refreshPolicies(client)
      return 'stayed'
    },
    onError: (error) => refreshAfterError(client, error),
  })

  useEffect(() => {
    // The browser's Back button can bring this page back exactly as it was left, busy button included.
    const cameBack = (event: PageTransitionEvent) => {
      if (event.persisted) {
        reset()
        void refreshPolicies(client)
      }
    }
    window.addEventListener('pageshow', cameBack)
    return () => window.removeEventListener('pageshow', cameBack)
  }, [client, reset])

  return { leave: () => start(), isLeaving: isPending || data === 'left', error }
}
