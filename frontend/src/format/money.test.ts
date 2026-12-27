import { describe, expect, it } from 'vitest'
import { formatLimit, formatMoney, isZero, parseMoneyInput } from './money'

describe('formatMoney', () => {
  it.each([
    ['9125.00', '$9,125.00'],
    ['0.00', '$0.00'],
    ['999.99', '$999.99'],
    ['1000.05', '$1,000.05'],
    ['1234567.10', '$1,234,567.10'],
    ['-920.00', '-$920.00'],
    ['-1380.00', '-$1,380.00'],
    // More digits than a floating point number can hold.
    ['9007199254740993.01', '$9,007,199,254,740,993.01'],
  ])('shows %s as %s', (amount, shown) => {
    expect(formatMoney(amount)).toBe(shown)
  })

  it('shows anything unexpected as it is instead of guessing', () => {
    expect(formatMoney('9125')).toBe('9125')
  })
})

describe('formatLimit', () => {
  it('leaves the cents out', () => {
    expect(formatLimit('1000000.00')).toBe('$1,000,000')
  })
})

describe('isZero', () => {
  it.each([
    ['0.00', true],
    ['-0.00', true],
    ['0.01', false],
    ['100.00', false],
    ['-35.00', false],
  ])('%s is %s', (amount, zero) => {
    expect(isZero(amount)).toBe(zero)
  })
})

describe('parseMoneyInput', () => {
  it.each([
    ['500000', '500000.00'],
    ['500,000', '500000.00'],
    ['$500,000.5', '500000.50'],
    [' 1 200.75 ', '1200.75'],
    ['12.', '12.00'],
    ['007', '7.00'],
    ['0', '0.00'],
  ])('reads %j as %s', (typed, amount) => {
    expect(parseMoneyInput(typed)).toBe(amount)
  })

  it.each(['', 'abc', '-5', '1.234', '1e6', '5 USD', '$'])('refuses %j', (typed) => {
    expect(parseMoneyInput(typed)).toBeNull()
  })
})
