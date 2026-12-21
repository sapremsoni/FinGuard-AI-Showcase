export type Profile = {
  id: string
  email: string
  displayName: string
  revision: number
  createdAt: string
  roles: ('USER' | 'ADMIN')[]
}

export type Session = {
  id: string
  createdAt: string
  refreshedAt: string
  expiresAt: string
  current: boolean
}

export class ApiError extends Error {
  constructor(readonly status: number, message: string, readonly code?: string) {
    super(message)
  }
}

export function readCsrfCookie(cookies = document.cookie): string | undefined {
  const values = cookies.split(';').map(cookie => cookie.trim())
    .filter(cookie => cookie.startsWith('fg_csrf=')).map(cookie => cookie.slice('fg_csrf='.length))
  return values.length === 1 && /^[A-Za-z0-9_-]{43}$/.test(values[0]) ? values[0] : undefined
}

type Request = {
  signal?: AbortSignal
  timeoutMs?: number
  method?: string
  body?: unknown
  headers?: Record<string, string>
}

async function send(path: string, options: Request = {}, accessToken?: string): Promise<Response> {
  const headers = new Headers(options.headers)
  const body = options.body
  const multipart = body instanceof FormData
  if (body !== undefined && !multipart) headers.set('Content-Type', 'application/json')
  if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`)
  const timeout = AbortSignal.timeout(options.timeoutMs ?? 12000)
  const response = await fetch(`/api/v1${path}`, {
    method: options.method ?? 'GET',
    headers,
    body: multipart ? body : body === undefined ? undefined : JSON.stringify(body),
    credentials: 'same-origin',
    cache: 'no-store',
    signal: options.signal ? AbortSignal.any([options.signal, timeout]) : timeout,
  })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new ApiError(response.status, typeof problem?.detail === 'string'
      ? problem.detail : 'The service could not complete the request.',
      typeof problem?.code === 'string' ? problem.code : undefined)
  }
  return response
}

type Access = { accessToken: string; expiresIn: number }
const sessionLock = 'finguard-session'
let access: string | undefined
let sessionChanged = false
let generation = 0
let pendingRefresh: Promise<void> | undefined

async function withSessionLock(task: () => Promise<void>): Promise<void> {
  if (navigator.locks) await navigator.locks.request(sessionLock, task)
  else await task()
}

export function discardAccess() {
  generation += 1
  access = undefined
}

function accessSubject(token: string): string {
  // This association only prevents applying a pending browser action to another
  // account. The API verifies signatures and makes every authorization decision.
  const body = token.split('.')[1]
  try {
    const claims: { sub?: unknown } = JSON.parse(atob(body.replace(/-/g, '+').replace(/_/g, '/')))
    if (typeof claims.sub === 'string' && claims.sub) return claims.sub
  } catch {
    throw new ApiError(401, 'Sign in to continue.')
  }
  throw new ApiError(401, 'Sign in to continue.')
}

async function refresh(): Promise<void> {
  if (sessionChanged) throw new ApiError(401, 'Sign in to continue.')
  if (!pendingRefresh) {
    const currentGeneration = generation
    const expectedSubject = access ? accessSubject(access) : undefined
    pendingRefresh = withSessionLock(async () => {
      if (currentGeneration !== generation) throw new ApiError(401, 'Sign in to continue.')
      const csrf = readCsrfCookie()
      if (!csrf) throw new ApiError(401, 'Sign in to continue.')
      const response = await send('/auth/refresh', {
        method: 'POST', headers: { 'X-CSRF-Token': csrf },
      })
      const next: Access = await response.json()
      if (currentGeneration !== generation) throw new ApiError(401, 'Sign in to continue.')
      if (expectedSubject && accessSubject(next.accessToken) !== expectedSubject) {
        sessionChanged = true
        discardAccess()
        throw new ApiError(401, 'The browser session changed. Sign in to continue.')
      }
      access = next.accessToken
    }).finally(() => { pendingRefresh = undefined })
  }
  return pendingRefresh
}

export async function protectedRequest(path: string, options?: Request): Promise<Response> {
  if (!access) await refresh()
  const attemptedToken = access
  try {
    return await send(path, options, attemptedToken)
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 401) throw error
    if (attemptedToken === access) await refresh()
    return send(path, options, access)
  }
}

export const identityApi = {
  register(email: string, displayName: string, password: string) {
    return send('/auth/register', { method: 'POST', body: { email, displayName, password } })
  },
  async login(email: string, password: string) {
    await withSessionLock(async () => {
      discardAccess()
      const response = await send('/auth/login', { method: 'POST', body: { email, password } })
      const result: Access = await response.json()
      sessionChanged = false
      access = result.accessToken
    })
    return this.profile()
  },
  async restore() {
    if (!readCsrfCookie()) return null
    try {
      return await this.profile()
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        discardAccess()
        return null
      }
      throw error
    }
  },
  async logout() {
    await withSessionLock(async () => {
      const csrf = readCsrfCookie()
      if (csrf) {
        await send('/auth/logout', { method: 'POST', headers: { 'X-CSRF-Token': csrf } })
      }
      discardAccess()
    })
  },
  async profile(): Promise<Profile> {
    return (await protectedRequest('/users/me')).json()
  },
  async update(displayName: string, revision: number): Promise<Profile> {
    return (await protectedRequest('/users/me', {
      method: 'PATCH', headers: { 'If-Match': `"${revision}"` }, body: { displayName },
    })).json()
  },
  async sessions(): Promise<Session[]> {
    const response = await protectedRequest('/users/me/sessions')
    const result: { items: Session[] } = await response.json()
    return result.items
  },
  revoke(id: string) {
    return protectedRequest(`/users/me/sessions/${encodeURIComponent(id)}`, { method: 'DELETE' })
  },
  async export(): Promise<Blob> {
    return (await protectedRequest('/users/me/export')).blob()
  },
  async delete(password: string) {
    await protectedRequest('/users/me', { method: 'DELETE', body: { password } })
    discardAccess()
  },
  requestReset(email: string) {
    return send('/auth/password-reset/request', { method: 'POST', body: { email } })
  },
  async confirmReset(token: string, newPassword: string) {
    await withSessionLock(async () => {
      await send('/auth/password-reset/confirm', { method: 'POST', body: { token, newPassword } })
      discardAccess()
    })
  },
  async admin(): Promise<{ role: 'ADMIN' }> {
    return (await protectedRequest('/admin/access')).json()
  },
}

export function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export async function downloadExport() {
  downloadBlob(await identityApi.export(), 'finguard-export.json')
}
