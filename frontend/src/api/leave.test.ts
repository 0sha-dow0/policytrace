import { describe, expect, it, vi } from 'vitest'
import { browser, leaveFor, UnsafeAddressError } from './leave'

describe('leaving for another site', () => {
  it.each([
    'https://checkout.stripe.com/c/pay/cs_test_1#abc',
    'https://demo.docusign.net/Signing/?t=1',
    'http://localhost:5173/api/fake/stripe/1',
    'http://127.0.0.1:8080/api/fake/docusign/1',
  ])('goes to %s', (address) => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})

    leaveFor(address)

    expect(goTo).toHaveBeenCalledExactlyOnceWith(address)
  })

  it.each([
    'javascript:alert(1)',
    ' JavaScript:alert(1)',
    'java\nscript:alert(1)',
    'data:text/html,<p>hi</p>',
    'http://checkout.stripe.com/',
    'http://localhost.evil.example/',
    'http://localhost@evil.example/',
    'file:///etc/passwd',
    '/payments/1',
    '',
  ])('refuses %j', (address) => {
    const goTo = vi.spyOn(browser, 'goTo').mockImplementation(() => {})

    expect(() => leaveFor(address)).toThrow(UnsafeAddressError)

    expect(goTo).not.toHaveBeenCalled()
  })
})
