import { describe, expect, it } from 'vitest'
import { parseReadiness } from './health'

describe('parseReadiness', () => {
  it('preserves the advisory ML outage', () => {
    const value = { status: 'ready', database: 'ready', ml: 'unavailable' }
    expect(parseReadiness(value)).toEqual(value)
  })

  it.each([null, {}, { status: 'ready', database: 'unavailable', ml: 'ready' }])(
    'rejects malformed or inconsistent responses: %j',
    value => expect(() => parseReadiness(value)).toThrow('Invalid readiness response'),
  )
})
