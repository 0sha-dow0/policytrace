import { createContext, useContext } from 'react'
import type { Topic } from './explanations'

/** Opens the panel for an amount, or moves on to it when the panel is already open. */
export type Explain = (topic: Topic, pressed: HTMLElement) => void

export const ExplainContext = createContext<Explain | null>(null)

export function useExplain(): Explain {
  const explain = useContext(ExplainContext)
  if (!explain) {
    throw new Error('An amount that explains itself needs an ExplainArea around it')
  }
  return explain
}
