import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, it } from 'vitest'
import { apiError, broker, fakeApi, json, noContent, type Answer } from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { activePolicy, summaryOf } from '../test/samples'

const ME = 'GET /api/auth/me'
const LIST = 'GET /api/policies'
const RESET = 'POST /api/demo/reset'

const old = summaryOf(activePolicy)
const fresh = { ...old, id: 9, number: 'GL-100009', customerName: 'Rosewood Bakery' }

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))

it('says what is deleted, stays busy, then shows the fresh list', async () => {
  let finish = () => {}
  const slowly: Answer = () => new Promise((resolve) => (finish = () => resolve(new Response(null, { status: 204 }))))
  const api = fakeApi({ [ME]: [json(200, broker)], [LIST]: [json(200, [old]), json(200, [fresh])], [RESET]: [slowly] })
  renderApp('/')
  await screen.findByRole('link', { name: 'GL-100001' })

  press('Reset demo data')
  const dialog = within(screen.getByRole('dialog', { name: 'Reset demo data' }))
  expect(dialog.getByText('Everything that people added is deleted too.')).toBeTruthy()
  expect(api.count(RESET)).toBe(0)
  press('Delete and reset')

  expect(await dialog.findByText(/This can take up to a minute/)).toBeTruthy()
  expect(dialog.getByRole<HTMLButtonElement>('button', { name: 'Cancel' }).disabled).toBe(true)
  await waitFor(() => expect(api.count(RESET)).toBe(1))
  finish()

  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  expect(screen.getByRole('link', { name: 'GL-100009' })).toBeTruthy()
  expect(screen.queryByRole('link', { name: 'GL-100001' })).toBeNull()
  expect(screen.getByText(/^The demo data was reset/)).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Reset demo data' }))
})

it('shows why it did not work, and tries again', async () => {
  const stripe = 'Stripe did not answer. Nothing was changed. Please try again.'
  const api = fakeApi({
    [ME]: [json(200, broker)],
    [LIST]: [json(200, [old])],
    [RESET]: [apiError(502, 'STRIPE_UNAVAILABLE', stripe), noContent],
  })
  renderApp('/')
  await screen.findByRole('link', { name: 'GL-100001' })

  press('Reset demo data')
  press('Delete and reset')
  expect(await screen.findByText(stripe)).toBeTruthy()
  press('Try again')

  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  expect(api.count(RESET)).toBe(2)
})

it('is not there outside demo mode', async () => {
  fakeApi({ [ME]: [json(200, { ...broker, demoMode: false })], [LIST]: [json(200, [old])] })
  renderApp('/')

  await screen.findByRole('link', { name: 'GL-100001' })
  expect(screen.queryByRole('button', { name: 'Reset demo data' })).toBeNull()
})
