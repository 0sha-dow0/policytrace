import { useRef } from 'react'
import { useMutation, type UseMutationOptions } from '@tanstack/react-query'

/**
 * For buttons that change something: a second press does nothing while the first is under way. The button
 * is switched off as well, but only once the page has been drawn again, and a double click can be faster.
 */
export function useAction<TAnswer, TInput = void>(options: UseMutationOptions<TAnswer, Error, TInput>) {
  const running = useRef(false)
  const { mutate, ...action } = useMutation(options)

  const start = (input: TInput) => {
    if (!running.current) {
      running.current = true
      mutate(input, {
        onSettled: () => {
          running.current = false
        },
      })
    }
  }
  return { ...action, start }
}
