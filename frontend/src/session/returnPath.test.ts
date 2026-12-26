import { describe, expect, it } from 'vitest'
import { returnPath } from './returnPath'

describe('returnPath', () => {
  it('keeps a path on this site with its query and hash', () => {
    expect(returnPath({ from: '/policies/7?tab=history#june' })).toBe('/policies/7?tab=history#june')
  })

  it.each([
    'https://evil.example/',
    '//evil.example/',
    '/\\evil.example/',
    '/\t/evil.example/',
    '/x/..//evil.example/',
    'javascript:alert(1)',
    'policies/7',
    '',
  ])('refuses %j', (from) => {
    expect(returnPath({ from })).toBe('/')
  })

  it('uses the start page when there is nothing to return to', () => {
    expect(returnPath(null)).toBe('/')
    expect(returnPath({})).toBe('/')
    expect(returnPath({ from: 7 })).toBe('/')
    expect(returnPath({ from: '/login' })).toBe('/')
  })
})
