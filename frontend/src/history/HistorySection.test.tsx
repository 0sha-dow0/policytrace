import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { activePolicy } from '../test/samples'
import type { HistoryEvent } from './history'

const HISTORY = 'GET /api/policies/1/history'

function anEvent(id: number, changes: Partial<HistoryEvent> = {}): HistoryEvent {
  return {
    id,
    type: 'PAYMENT_SUCCEEDED',
    title: `Event ${id}`,
    who: null,
    service: 'service:stripe',
    recordedOn: '2026-12-26',
    recordedAt: '2026-12-27T04:08:01Z',
    reason: null,
    details: [],
    ...changes,
  }
}

const corrected = anEvent(7, {
  title: 'Coverage date corrected',
  who: 'Broker',
  service: null,
  reason: 'The car was rented earlier.',
  details: [{ label: 'Hired and non-owned auto starts', before: 'Dec 5, 2026', after: 'Nov 28, 2026' }],
})
const events = [corrected, ...[6, 5, 4, 3, 2, 1].map((id) => anEvent(id))]

it.each([
  ['broker', broker],
  ['policyholder', policyholder],
])('shows the %s the 5 newest events first, then all of them', async (_name, user) => {
  fakeApi({
    'GET /api/auth/me': [json(200, user)],
    'GET /api/policies/1': [json(200, activePolicy)],
    [HISTORY]: [json(200, events)],
  })
  renderApp('/policies/1')

  const history = within(await screen.findByRole('region', { name: 'History' }))
  const items = () => history.getAllByRole('listitem').map((item) => item.textContent)
  await waitFor(() => expect(items()).toHaveLength(5))
  expect(items().slice(0, 2)).toEqual([
    'Coverage date correctedDec 26, 2026, BrokerHired and non-owned auto starts: Dec 5, 2026 →  changed to Nov 28, 2026' +
      'Reason: The car was rented earlier.',
    'Event 6Dec 26, 2026, service:stripe',
  ])

  fireEvent.click(history.getByRole('button', { name: 'Show all 7' }))
  expect(items()).toHaveLength(7)
})

it('can try again when it did not load, and the rest of the page stays', async () => {
  fakeApi({
    'GET /api/auth/me': [json(200, broker)],
    'GET /api/policies/1': [json(200, activePolicy)],
    [HISTORY]: [apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'), json(200, events)],
  })
  renderApp('/policies/1')

  expect((await screen.findByRole('alert')).textContent).toContain('Something went wrong on our side.')
  expect(screen.getByRole('table', { name: 'Coverage' })).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('Coverage date corrected')).toBeTruthy()
})
