import { describe, expect, it } from 'vitest'
import { recordId } from './recordId'

describe('recordId', () => {
  it('reads an id from an address', () => {
    expect(recordId('1')).toBe(1)
    expect(recordId('100001')).toBe(100001)
  })

  it.each([undefined, '', '0', '-1', '1.5', '1e3', 'abc', '../auth/logout?', '1/withdraw', '9'.repeat(30)])(
    'refuses %j',
    (param) => {
      expect(recordId(param)).toBeNull()
    },
  )
})
