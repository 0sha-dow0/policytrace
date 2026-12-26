import type { ReactNode } from 'react'
import Box from '@mui/material/Box'
import type { UseQueryResult } from '@tanstack/react-query'
import { ApiError } from '../api/http'
import { LoadingText } from './LoadingText'
import { NotFoundMessage } from './NotFoundMessage'
import { RetryAlert } from './RetryAlert'
import { WakingMessage } from './WakingMessage'

type Props<T> = {
  query: UseQueryResult<T>
  children: (data: T) => ReactNode
}

/** The states every screen has: still loading, not there, failed with a way to try again, and the content. */
export function QueryContent<T>({ query, children }: Props<T>) {
  const { data, error } = query

  if (error instanceof ApiError && error.status === 404) {
    return <NotFoundMessage />
  }
  if (data === undefined && !error) {
    return <WakingMessage waiting atFirst={<LoadingText />} />
  }
  return (
    <>
      {error && (
        <Box sx={{ mb: 3 }}>
          <RetryAlert error={error} onTryAgain={() => void query.refetch()} />
        </Box>
      )}
      {data !== undefined && children(data)}
    </>
  )
}
