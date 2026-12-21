import { expect, it, vi } from 'vitest'
import { discardAccess, identityApi, readCsrfCookie } from './api'

const csrf = 'A'.repeat(43)

it('reads only the exact CSRF cookie', () => {
  expect(readCsrfCookie(`theme=dark; fg_csrf=${csrf}`)).toBe(csrf)
  expect(readCsrfCookie(`other_fg_csrf=${csrf}`)).toBeUndefined()
})

it('rejects missing, malformed and ambiguous CSRF cookies', () => {
  expect(readCsrfCookie('')).toBeUndefined()
  expect(readCsrfCookie('fg_csrf=invalid')).toBeUndefined()
  expect(readCsrfCookie(`fg_csrf=${csrf}; fg_csrf=${csrf}`)).toBeUndefined()
})

it('does not retry a pending write with a different browser account after refresh', async () => {
  const token = (sub: string) => `header.${btoa(JSON.stringify({ sub })).replace(/=+$/, '')}.signature`
  const fetchMock = vi.fn()
    .mockResolvedValueOnce(Response.json({ accessToken: token('original-account') }))
    .mockResolvedValueOnce(Response.json({ id: 'original-account' }))
    .mockResolvedValueOnce(Response.json({}, { status: 401 }))
    .mockResolvedValueOnce(Response.json({ accessToken: token('new-browser-account') }))
  vi.stubGlobal('navigator', {})
  vi.stubGlobal('document', { cookie: `fg_csrf=${csrf}` })
  vi.stubGlobal('fetch', fetchMock)
  try {
    await identityApi.login('original@example.test', 'test password')
    await expect(identityApi.update('Pending profile change', 0)).rejects.toMatchObject({ status: 401 })
    await expect(identityApi.update('Later profile change', 0)).rejects.toMatchObject({ status: 401 })
    expect(fetchMock).toHaveBeenCalledTimes(4)
    expect(fetchMock.mock.calls[3][0]).toBe('/api/v1/auth/refresh')
  } finally {
    discardAccess()
    vi.unstubAllGlobals()
  }
})
