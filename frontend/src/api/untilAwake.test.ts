import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, ServerAsleepError } from './http'
import { untilAwake } from './untilAwake'

const neverAnswers = () => new Promise<string>(() => {})
const asleep = () => Promise.reject(new ServerAsleepError())

describe('untilAwake', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })
  afterEach(() => {
    expect(vi.getTimerCount(), 'no timer is left running').toBe(0)
  })

  it('answers at once when the server is awake', async () => {
    const ask = vi.fn(() => Promise.resolve('hello'))

    await expect(untilAwake(ask, new AbortController().signal)).resolves.toBe('hello')

    expect(ask).toHaveBeenCalledTimes(1)
  })

  it('asks every 3 seconds until there is a real answer', async () => {
    const ask = vi.fn<() => Promise<string>>().mockImplementation(asleep)
    const result = untilAwake(ask, new AbortController().signal)

    await vi.advanceTimersByTimeAsync(2_999)
    expect(ask).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(ask).toHaveBeenCalledTimes(2)

    ask.mockResolvedValue('hello')
    await vi.advanceTimersByTimeAsync(3_000)
    await expect(result).resolves.toBe('hello')
    await vi.advanceTimersByTimeAsync(30_000)
    expect(ask).toHaveBeenCalledTimes(3)
  })

  it('keeps asking while earlier requests hang, and cancels them once one answers', async () => {
    const signals: AbortSignal[] = []
    const ask = vi.fn((signal: AbortSignal) => {
      signals.push(signal)
      return signals.length < 3 ? neverAnswers() : Promise.resolve('hello')
    })
    const result = untilAwake(ask, new AbortController().signal)

    await vi.advanceTimersByTimeAsync(6_000)

    await expect(result).resolves.toBe('hello')
    expect(signals.every((signal) => signal.aborted)).toBe(true)
  })

  it('treats an API error as a real answer', async () => {
    const error = new ApiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side. Please try again.')
    const ask = vi.fn(() => Promise.reject(error))

    await expect(untilAwake(ask, new AbortController().signal)).rejects.toBe(error)

    expect(ask).toHaveBeenCalledTimes(1)
  })

  it('gives up after 3 minutes', async () => {
    const settled = vi.fn()
    const result = untilAwake(asleep, new AbortController().signal)
    result.catch(settled)

    await vi.advanceTimersByTimeAsync(3 * 60_000 - 1)
    expect(settled).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)

    await expect(result).rejects.toBeInstanceOf(ServerAsleepError)
  })

  it('stops asking when it is cancelled', async () => {
    const ask = vi.fn(asleep)
    const cancel = new AbortController()
    const result = untilAwake(ask, cancel.signal)
    result.catch(() => {})

    cancel.abort(new Error('cancelled'))
    await vi.advanceTimersByTimeAsync(30_000)

    await expect(result).rejects.toThrow('cancelled')
    expect(ask).toHaveBeenCalledTimes(1)
  })
})
