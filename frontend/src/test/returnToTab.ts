import { act } from '@testing-library/react'
import { vi } from 'vitest'

/** Leaves the browser tab and comes back to it at once. */
export async function returnToTab() {
  const visibility = vi.spyOn(document, 'visibilityState', 'get')
  await act(async () => {
    for (const state of ['hidden', 'visible'] as const) {
      visibility.mockReturnValue(state)
      window.dispatchEvent(new Event('visibilitychange'))
    }
  })
  visibility.mockRestore()
}
