import { cleanup } from '@testing-library/react'
import { afterEach, vi } from 'vitest'

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  document.cookie = 'XSRF-TOKEN=; max-age=0; path=/'
})
