import { ApiError, ServerAsleepError } from '../api/http'
import { UnsafeAddressError } from '../api/leave'

/** A sentence for people. The API writes its own. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError || error instanceof UnsafeAddressError) {
    return error.message
  }
  if (error instanceof ServerAsleepError) {
    return 'The demo server did not start. Check your connection, then try again.'
  }
  return 'Something went wrong. Please try again.'
}
