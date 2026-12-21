import { expect, it } from 'vitest'
import { daysInRange, displayMoney, exclusiveEnd, periodPreset } from './api'

it('round-trips an inclusive end date to the API exclusive bound across a leap day', () => {
  expect(exclusiveEnd('2024-02-29')).toBe('2024-03-01')
  expect(daysInRange('2024-02-28', '2024-03-01')).toBe(3)
})

it('uses the local calendar for month presets', () => {
  const onLeapDay = new Date(2024, 1, 29, 16, 30)
  expect(periodPreset('current', onLeapDay)).toEqual({ from: '2024-02-01', through: '2024-02-29' })
  expect(periodPreset('previous', onLeapDay)).toEqual({ from: '2024-01-01', through: '2024-01-31' })
})

it('keeps cents above the JavaScript safe integer range and supports fractional negatives', () => {
  expect(displayMoney('INR', '9999999999999999.99')).toContain('.99')
  expect(displayMoney('INR', '-0.01')).toBe('−INR 0.01')
})
