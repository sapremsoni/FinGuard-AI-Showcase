import { describe, expect, it } from 'vitest'
import { parseFrame } from './stream'

describe('notification event framing', () => {
  it('uses the sequence from an authenticated event as text', () => {
    expect(parseFrame('id:9007199254740993\r\nevent: notification\r\ndata: {"private":"content"}'))
      .toEqual({ id: '9007199254740993', event: 'notification' })
  })

  it('keeps comments and resync frames from advancing the cursor', () => {
    expect(parseFrame(':heartbeat')).toEqual({})
    expect(parseFrame('event:resync\ndata:{"lastEventId":"42"}')).toEqual({ event: 'resync' })
  })
})
