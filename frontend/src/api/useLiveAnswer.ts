import { useEffect, useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { apiPost } from './http'
import { untilAwake } from './untilAwake'

/** What the server works out for the inputs on screen. The browser itself never calculates money. */
export type LiveAnswer<T> =
  | { state: 'incomplete' }
  /** `lastAnswer` belongs to the inputs before the latest change. */
  | { state: 'updating'; lastAnswer?: T }
  | { state: 'ready'; answer: T }
  | { state: 'failed'; error: Error; tryAgain: () => void }

const SETTLE_MS = 400

/**
 * The answer for the inputs on screen, asked for once the person pauses. Null while something is missing.
 * Each answer is stored under the question it was asked for, so a slow answer to an earlier question can
 * never show up as the current one. Nothing is kept for later, because the same question can have a new
 * answer after a change.
 */
export function useLiveAnswer<T>(path: string, question: object | null): LiveAnswer<T> {
  const wanted = question && JSON.stringify(question)
  const asked = useSettled(wanted, SETTLE_MS)
  const { data, error, isPlaceholderData, refetch } = useQuery({
    queryKey: ['live', path, asked],
    queryFn: ({ signal }) => untilAwake(() => apiPost<T>(path, JSON.parse(asked!)), signal),
    enabled: asked !== null,
    placeholderData: keepPreviousData,
    refetchOnWindowFocus: false,
    gcTime: 0,
  })
  // The types cannot rule out that T is a function, which placeholderData treats differently.
  const answer = data as T | undefined

  if (wanted === null) {
    return { state: 'incomplete' }
  }
  if (asked !== wanted) {
    return { state: 'updating', lastAnswer: answer }
  }
  if (error) {
    return { state: 'failed', error, tryAgain: () => void refetch() }
  }
  if (!answer || isPlaceholderData) {
    return { state: 'updating', lastAnswer: answer }
  }
  return { state: 'ready', answer }
}

/** The value once it has not changed for a moment. */
function useSettled<T>(value: T, delayMs: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), delayMs)
    return () => clearTimeout(timer)
  }, [value, delayMs])
  return settled
}
