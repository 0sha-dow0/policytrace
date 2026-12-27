import { act, fireEvent, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  apiError,
  broker,
  fakeApi,
  hang,
  html,
  json,
  loggedOut,
  networkError,
  policyholder,
  type Answer,
} from '../test/fakeApi'
import { renderApp } from '../test/renderApp'
import { returnToTab } from '../test/returnToTab'

const ME = 'GET /api/auth/me'
const LOGIN = 'POST /api/auth/login'
const WAKING = 'Starting the demo server, this can take about a minute.'
const wrongPassword = apiError(401, 'BAD_CREDENTIALS', 'Email or password is incorrect.')

const emailInput = () => screen.getByLabelText<HTMLInputElement>('Email')
const passwordInput = () => screen.getByLabelText<HTMLInputElement>('Password')
const logInButton = () => screen.getByRole<HTMLButtonElement>('button', { name: 'Log in' })

function submitLogin(email: string, password: string) {
  fireEvent.change(emailInput(), { target: { value: email } })
  fireEvent.change(passwordInput(), { target: { value: password } })
  fireEvent.submit(screen.getByRole('form', { name: 'Log in' }))
}

/** The text of the input's error message, found the way a screen reader finds it. */
function errorOf(input: HTMLInputElement) {
  const id = input.getAttribute('aria-describedby')
  return id ? document.getElementById(id)?.textContent : null
}

describe('logging in', () => {
  it('sends the credentials once and opens the start page', async () => {
    const api = fakeApi({ [ME]: [loggedOut], [LOGIN]: [json(200, policyholder)] })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })

    submitLogin('owner@rosewoodbakery.example', 'made-up')

    const heading = await screen.findByRole('heading', { name: 'Rosewood Bakery' })
    expect(document.activeElement).toBe(heading)
    expect(api.calls.filter((call) => call.method === 'POST')).toEqual([
      {
        method: 'POST',
        path: '/api/auth/login',
        csrf: 'token-1',
        body: { email: 'owner@rosewoodbakery.example', password: 'made-up' },
      },
    ])
  })

  it('gives the heading of the start page the focus in the same moment it appears', async () => {
    fakeApi({ [ME]: [loggedOut], [LOGIN]: [json(200, policyholder)] })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })
    let focusedAtFirst: Element | null = null
    const watcher = new MutationObserver(() => {
      if (!focusedAtFirst && screen.queryByRole('heading', { name: 'Rosewood Bakery' })) {
        focusedAtFirst = document.activeElement
      }
    })
    watcher.observe(document.body, { childList: true, subtree: true })

    submitLogin('owner@rosewoodbakery.example', 'made-up')

    const heading = await screen.findByRole('heading', { name: 'Rosewood Bakery' })
    watcher.disconnect()
    expect(focusedAtFirst).toBe(heading)
  })

  it('shows the message for a wrong password and selects the password', async () => {
    fakeApi({ [ME]: [loggedOut], [LOGIN]: [wrongPassword] })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })

    submitLogin('broker@policytrace.example', 'wrong')

    expect((await screen.findByRole('alert')).textContent).toBe('Email or password is incorrect.')
    expect(emailInput().value).toBe('broker@policytrace.example')
    expect(document.activeElement).toBe(passwordInput())
    expect(logInButton().disabled).toBe(false)
  })

  it('ties each field error to its input and focuses the first one', async () => {
    const fields = { password: 'Enter your password.', email: 'Enter a valid email.' }
    fakeApi({
      [ME]: [loggedOut],
      [LOGIN]: [apiError(400, 'VALIDATION_FAILED', 'Please fix the highlighted fields.', fields)],
    })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })

    submitLogin('nonsense', '')

    expect((await screen.findByRole('alert')).textContent).toBe('Please fix the highlighted fields.')
    expect(errorOf(emailInput())).toBe('Enter a valid email.')
    expect(errorOf(passwordInput())).toBe('Enter your password.')
    expect(emailInput().getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(emailInput())
  })

  it('is busy while sending and ignores a second submit', async () => {
    let answer: (response: Response) => void = () => {}
    const slow: Answer = () => new Promise((resolve) => (answer = resolve))
    const api = fakeApi({ [ME]: [loggedOut], [LOGIN]: [slow] })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })

    submitLogin('broker@policytrace.example', 'made-up')
    await vi.waitFor(() => expect(logInButton().disabled).toBe(true))
    fireEvent.submit(screen.getByRole('form', { name: 'Log in' }))
    answer(Response.json(broker))

    await screen.findByRole('heading', { name: 'Policies' })
    expect(api.count(LOGIN)).toBe(1)
  })

  it('has the attributes that password managers and phone keyboards need', async () => {
    fakeApi({ [ME]: [loggedOut] })
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Log in' })

    expect(emailInput().type).toBe('email')
    expect(emailInput().autocomplete).toBe('username')
    expect(passwordInput().type).toBe('password')
    expect(passwordInput().autocomplete).toBe('current-password')
  })
})

describe('when the server is asleep', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })

  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))

  it.each([
    ['hangs', hang],
    ['answers with an HTML page and status 200', html(200)],
    ['answers 502', html(502)],
    ['cannot be reached', networkError],
  ])('explains the wait after 3 seconds when the first call %s', async (_name, answer) => {
    fakeApi({ [ME]: [answer] })
    renderApp('/')

    await pass(2_900)
    expect(screen.queryByText(WAKING)).toBeNull()
    await pass(200)
    expect(screen.getByRole('status').textContent).toBe(WAKING)
  })

  it('continues by itself once the server answers', async () => {
    const api = fakeApi({ [ME]: [html(200), networkError, json(200, broker)] })
    renderApp('/')

    await pass(6_100)

    expect(screen.getByRole('heading', { name: 'Policies' })).toBeTruthy()
    expect(api.count(ME)).toBe(3)
  })

  it('gives up after 3 minutes and offers to try again', async () => {
    const answers = [html(503)]
    const api = fakeApi({ [ME]: answers })
    renderApp('/')

    await pass(3 * 60_000 - 100)
    expect(screen.getByText(WAKING)).toBeTruthy()
    await pass(200)
    expect(screen.queryByText(WAKING)).toBeNull()
    expect(screen.getByRole('alert').textContent).toContain('did not start')
    const callsBefore = api.count(ME)
    await pass(60_000)
    expect(api.count(ME)).toBe(callsBefore)

    answers[0] = loggedOut
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    await pass(100)
    expect(screen.getByRole('heading', { name: 'Log in' })).toBeTruthy()
  })

  it('never repeats a login by itself, and asks the person to log in again', async () => {
    const api = fakeApi({
      [ME]: [loggedOut, html(200), html(200), loggedOut],
      [LOGIN]: [html(502), json(200, broker)],
    })
    renderApp('/login')
    await pass(100)

    submitLogin('broker@policytrace.example', 'made-up')
    await pass(100)
    expect(screen.getByRole('status').textContent).toBe(WAKING)
    expect(logInButton().disabled).toBe(true)

    await pass(6_000)
    expect(screen.queryByText(WAKING)).toBeNull()
    expect(screen.getByRole('alert').textContent).toBe('Your login did not go through. Please log in again.')
    expect(emailInput().value).toBe('broker@policytrace.example')
    await pass(60_000)
    expect(api.count(LOGIN)).toBe(1)

    fireEvent.submit(screen.getByRole('form', { name: 'Log in' }))
    await pass(100)
    expect(api.count(LOGIN)).toBe(2)
    expect(screen.getByRole('heading', { name: 'Policies' })).toBeTruthy()
  })

  it('offers to try again when the server does not wake up after a login', async () => {
    const api = fakeApi({ [ME]: [loggedOut, networkError], [LOGIN]: [networkError] })
    renderApp('/login')
    await pass(100)

    submitLogin('broker@policytrace.example', 'made-up')
    await pass(3 * 60_000 + 100)
    expect(screen.getByRole('alert').textContent).toContain('did not start')
    expect(screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
    const callsBefore = api.calls.length
    await pass(60_000)
    expect(api.calls.length).toBe(callsBefore)
    expect(api.count(LOGIN)).toBe(1)
  })

  it('explains the wait when the login itself is held for more than 3 seconds', async () => {
    fakeApi({ [ME]: [loggedOut], [LOGIN]: [hang] })
    renderApp('/login')
    await pass(100)

    submitLogin('broker@policytrace.example', 'made-up')
    await pass(2_900)
    expect(screen.queryByText(WAKING)).toBeNull()
    await pass(200)

    expect(screen.getByRole('status').textContent).toBe(WAKING)
  })

  it('does not start the 3 minutes again when someone returns to the tab during the wait', async () => {
    const api = fakeApi({ [ME]: [networkError] })
    renderApp('/')
    await pass(2 * 60_000)
    const callsBefore = api.count(ME)

    await returnToTab()
    expect(api.count(ME)).toBe(callsBefore)
    await pass(60_000 + 100)

    expect(screen.getByRole('alert').textContent).toContain('did not start')
  })
})

describe('returning to the tab with the login page open', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })

  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))

  /** What a person would notice if it changed: their input, the focus, the notice, a locked form. */
  const whatIsShown = () => ({
    email: emailInput().value,
    password: passwordInput().value,
    focus: document.activeElement?.id,
    notice: screen.queryByRole('alert')?.textContent,
    status: screen.getByRole('status').textContent,
    locked: logInButton().disabled || emailInput().readOnly || passwordInput().readOnly,
  })

  it.each([
    ['after a wrong password', { [ME]: [loggedOut, hang], [LOGIN]: [wrongPassword] }],
    ['after the server woke up', { [ME]: [loggedOut, loggedOut, hang], [LOGIN]: [html(502)] }],
  ])('changes nothing %s', async (_name, answers) => {
    const api = fakeApi(answers)
    renderApp('/login')
    await pass(100)
    submitLogin('broker@policytrace.example', 'made-up')
    await pass(100)
    act(() => emailInput().focus())
    const before = whatIsShown()
    expect(before).toMatchObject({ email: 'broker@policytrace.example', focus: 'email', status: '', locked: false })
    const callsBefore = api.count(ME)

    await returnToTab()
    await pass(1_000)

    expect(api.count(ME)).toBe(callsBefore + 1)
    expect(whatIsShown()).toEqual(before)
  })

  it('explains the wait after 3 seconds if the server fell asleep, and leaves the form usable', async () => {
    fakeApi({ [ME]: [loggedOut, networkError] })
    renderApp('/login')
    await pass(100)
    fireEvent.change(emailInput(), { target: { value: 'broker@policytrace.example' } })

    await returnToTab()
    await pass(2_900)
    expect(screen.queryByText(WAKING)).toBeNull()
    await pass(200)

    expect(whatIsShown()).toMatchObject({ email: 'broker@policytrace.example', status: WAKING, locked: false })
  })

  it('shows two notices that are both true if the server fell asleep again after a failed login', async () => {
    fakeApi({ [ME]: [loggedOut, loggedOut, networkError], [LOGIN]: [html(502)] })
    renderApp('/login')
    await pass(100)
    submitLogin('broker@policytrace.example', 'made-up')
    await pass(100)
    const notice = 'Your login did not go through. Please log in again.'
    expect(whatIsShown()).toMatchObject({ notice, status: '', locked: false })

    await returnToTab()
    await pass(3_100)

    expect(whatIsShown()).toMatchObject({ notice, status: WAKING, locked: false })
  })
})
