import { fireEvent, screen, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, policyholder } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import type { IntegrationEvent } from './events'

const ME = 'GET /api/auth/me'
const LOG = 'GET /api/integration-events'

const received: IntegrationEvent = {
  id: 60,
  createdAt: '2026-12-26T18:03:00Z',
  service: 'service:stripe',
  direction: 'IN',
  action: 'PAGE_PAID',
  externalId: 'evt_made_up',
  result: 'OK',
  summary: 'Paid $35.00 with visa ending in 4242.',
}
const sent: IntegrationEvent = {
  ...received,
  id: 9,
  service: 'service:docusign',
  direction: 'OUT',
  action: 'log in',
  externalId: null,
  result: 'FAILED',
  summary: 'DocuSign did not answer.',
}

const rows = () =>
  within(screen.getByRole('table', { name: 'Integration log' })).getAllByRole('row').map((row) => row.textContent)

it('shows the broker what was sent and received, and loads older messages', async () => {
  fakeApi({
    [ME]: [json(200, broker)],
    [LOG]: [json(200, { events: [received], next: 60 })],
    [`${LOG}?before=60`]: [
      apiError(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'),
      json(200, { events: [sent], next: null }),
    ],
  })
  renderApp('/')
  fireEvent.click(await screen.findByRole('link', { name: 'Integration log' }))

  await screen.findByRole('table', { name: 'Integration log' })
  const newest = 'Dec 26, 2026, 10:03 AM PTservice:stripeReceivedPaid $35.00 with visa ending in 4242.PAGE_PAIDevt_made_upOK'
  expect(rows()).toEqual(['TimeServiceDirectionWhatIdResult', newest])

  fireEvent.click(screen.getByRole('button', { name: 'Load more' }))
  expect((await screen.findByRole('alert')).textContent).toContain('Something went wrong on our side.')
  expect(rows()).toHaveLength(2)
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByText('DocuSign did not answer.')).toBeTruthy()
  expect(rows().slice(1)).toEqual([
    newest,
    'Dec 26, 2026, 10:03 AM PTservice:docusignSentDocuSign did not answer.log inFailed',
  ])
  expect(screen.queryByRole('button', { name: 'Load more' })).toBeNull()
})

it('is not for a policyholder', async () => {
  const api = fakeApi({ [ME]: [json(200, policyholder)] })
  renderApp('/activity')

  expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeTruthy()
  expect(screen.queryByRole('link', { name: 'Integration log' })).toBeNull()
  expect(api.calls.map((call) => call.path)).toEqual(['/api/auth/me'])
})
