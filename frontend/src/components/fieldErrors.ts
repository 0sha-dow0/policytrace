import { ApiError } from '../api/http'

/** What the server says about single inputs, by the name of the input. */
export function fieldErrors(error: Error | null): Record<string, string> {
  return error instanceof ApiError ? error.fields : {}
}
