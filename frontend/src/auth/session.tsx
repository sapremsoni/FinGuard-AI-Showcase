import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { discardAccess, identityApi, type Profile } from './api'

type SessionState =
  | { state: 'checking' }
  | { state: 'error' }
  | { state: 'ready'; profile: Profile | null }

type SessionContext = {
  session: SessionState
  setProfile: (profile: Profile | null) => void
  retry: () => void
}

const Context = createContext<SessionContext | null>(null)

export function SessionProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<SessionState>({ state: 'checking' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let current = true
    identityApi.restore()
      .then(profile => { if (current) setSession({ state: 'ready', profile }) })
      .catch(() => { if (current) setSession({ state: 'error' }) })
    return () => { current = false }
  }, [attempt])

  const setProfile = useCallback((profile: Profile | null) => {
    if (!profile) discardAccess()
    setSession({ state: 'ready', profile })
  }, [])

  return <Context.Provider value={{
    session,
    setProfile,
    retry() {
      setSession({ state: 'checking' })
      setAttempt(old => old + 1)
    },
  }}>{children}</Context.Provider>
}

export function useSession() {
  const context = useContext(Context)
  if (!context) throw new Error('SessionProvider is required')
  return context
}

export function RequireSession({ children, admin = false }: { children: ReactNode; admin?: boolean }) {
  const { session, retry } = useSession()
  const location = useLocation()
  if (session.state === 'checking') return <p className="load-state" role="status">Checking your session…</p>
  if (session.state === 'error') return <section className="ledger-error" aria-label="Session error">
    <p role="alert">Your session could not be checked.</p><button onClick={retry}>Try again</button>
  </section>
  if (!session.profile) return <Navigate to="/login" state={{ next: location.pathname }} replace />
  if (admin && !session.profile.roles.includes('ADMIN')) {
    return <section><h1>Access denied</h1><p>This page requires an administrator account.</p></section>
  }
  return children
}
