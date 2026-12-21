import { protectedRequest } from '../auth/api'

export type DeliveryFrame = { id?: string; event?: string }

export function parseFrame(frame: string): DeliveryFrame {
  const result: DeliveryFrame = {}
  for (const line of frame.split(/\r?\n/)) {
    if (line.startsWith('id:')) result.id = line.slice(3).trimStart()
    if (line.startsWith('event:')) result.event = line.slice(6).trimStart()
  }
  return result
}

export async function receiveNotifications(cursor: string, signal: AbortSignal,
  connected: () => void, onFrame: (frame: DeliveryFrame) => Promise<boolean>) {
  const response = await protectedRequest('/notifications/stream', {
    headers: { Accept: 'text/event-stream', 'Last-Event-ID': cursor }, signal, timeoutMs: 22000,
  })
  if (!response.body || !response.headers.get('Content-Type')?.includes('text/event-stream')) {
    throw new Error('The notification stream is unavailable.')
  }
  connected()
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  let pending = ''
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) return
      pending += value
      const frames = pending.split(/\r?\n\r?\n/)
      pending = frames.pop() ?? ''
      for (const frame of frames) if (!await onFrame(parseFrame(frame))) return
      if (pending.length > 8192) throw new Error('The notification stream returned an invalid frame.')
    }
  } finally {
    await reader.cancel().catch(() => undefined)
    reader.releaseLock()
  }
}
