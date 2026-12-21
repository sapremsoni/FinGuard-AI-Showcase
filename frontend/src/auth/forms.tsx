import { useEffect, useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ApiError, identityApi } from './api'
import { useSession } from './session'

export function useAction() {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const { setProfile } = useSession()

  async function run(action: () => Promise<void>, protectedAction = false) {
    setPending(true)
    setError('')
    try {
      await action()
    } catch (failure) {
      if (protectedAction && failure instanceof ApiError && failure.status === 401) {
        setProfile(null)
      } else {
        setError(failure instanceof ApiError ? failure.message
          : failure instanceof Error && failure.name === 'Error' ? failure.message
          : 'The request could not be completed. Try again.')
      }
    } finally {
      setPending(false)
    }
  }

  return { pending, error, run }
}

export function submitted(event: FormEvent<HTMLFormElement>) {
  event.preventDefault()
  const values = new FormData(event.currentTarget)
  return (key: string) => String(values.get(key) ?? '')
}

export function checkPassword(password: string, confirmation: string) {
  if (Array.from(password).length < 12 || new TextEncoder().encode(password).length > 72) {
    throw new Error('Use at least 12 characters and at most 72 UTF-8 bytes.')
  }
  if (password !== confirmation) throw new Error('The passwords do not match.')
}

export function FormMessage({ error, success }: { error: string; success?: string }) {
  if (error) return <p className="form-message error" role="alert">{error}</p>
  if (success) return <p className="form-message" role="status">{success}</p>
  return null
}

export function AuthPage({ mode }: { mode: 'login' | 'register' }) {
  const registration = mode === 'register'
  const navigate = useNavigate()
  const location = useLocation()
  const { setProfile } = useSession()
  const { pending, error, run } = useAction()
  const title = registration ? 'Create an account' : 'Sign in'

  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    void run(async () => {
      if (registration) {
        checkPassword(field('password'), field('confirm'))
        await identityApi.register(field('email'), field('displayName'), field('password'))
        navigate('/login', { replace: true, state: { registered: true } })
        return
      }
      setProfile(await identityApi.login(field('email'), field('password')))
      const requested = typeof location.state?.next === 'string' ? location.state.next : ''
      const next = /^\/(profile|security|admin|dashboard|analytics|budgets|savings-goals|subscriptions|simulator|fraud|forecasts|assistant|notifications|accounts|transactions|categories|imports|documents)$|^\/(imports|documents)\/[0-9a-f-]{36}$/i.test(requested)
        ? requested : '/profile'
      navigate(next, { replace: true })
    })
  }

  return <section className="identity-card" aria-labelledby="auth-title">
    <h1 id="auth-title">{title}</h1>
    <p>{registration ? 'Set up your FinGuard AI profile.' : 'Manage your FinGuard AI account and sessions.'}</p>
    <form key={mode} onSubmit={submit}>
      {registration && <label>Display name<input name="displayName" autoComplete="name" required maxLength={100} /></label>}
      <label>Email<input name="email" type="email" autoComplete="username" required maxLength={254} /></label>
      <label>Password<input name="password" type="password" autoComplete={registration ? 'new-password' : 'current-password'}
        required maxLength={72} aria-describedby={registration ? 'password-help' : undefined} /></label>
      {registration && <>
        <small id="password-help">Use at least 12 characters.</small>
        <label>Confirm password<input name="confirm" type="password" autoComplete="new-password" required maxLength={72} /></label>
      </>}
      <FormMessage error={error} success={location.state?.registered ? 'Account created. Sign in to continue.' : undefined} />
      <button className="primary" disabled={pending}>{pending ? 'Please wait…' : title}</button>
    </form>
    <div className="form-links">
      {registration ? <Link to="/login">Sign in</Link> : <>
        <Link to="/register">Create an account</Link>
        <Link to="/reset-password">Forgot password?</Link>
      </>}
    </div>
  </section>
}

export function ResetPage() {
  const [token, setToken] = useState<string | null>(null)
  const { hash } = useLocation()
  const [sent, setSent] = useState(false)
  const [changed, setChanged] = useState(false)
  const { setProfile } = useSession()
  const { pending, error, run } = useAction()

  useEffect(() => {
    const captureToken = () => {
      const value = new URLSearchParams(window.location.hash.slice(1)).get('token')
      if (!value) return
      setToken(value)
      setChanged(false)
      window.history.replaceState(window.history.state, '', window.location.pathname)
    }
    captureToken()
    window.addEventListener('hashchange', captureToken)
    return () => window.removeEventListener('hashchange', captureToken)
  }, [hash])

  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    void run(async () => {
      if (token) {
        checkPassword(field('newPassword'), field('confirm'))
        await identityApi.confirmReset(token, field('newPassword'))
        setProfile(null)
        setChanged(true)
      } else {
        await identityApi.requestReset(field('email'))
        setSent(true)
      }
    })
  }

  return <section className="identity-card">
    <h1>{token ? 'Set a new password' : 'Reset password'}</h1>
    {!changed && <form onSubmit={submit}>
      {token ? <>
        <label>New password<input name="newPassword" type="password" autoComplete="new-password" required maxLength={72} /></label>
        <small>Use at least 12 characters.</small>
        <label>Confirm password<input name="confirm" type="password" autoComplete="new-password" required maxLength={72} /></label>
      </> : <label>Email<input name="email" type="email" autoComplete="username" required maxLength={254} /></label>}
      <FormMessage error={error} success={sent && !token ? 'If an account uses this email, a reset link will be sent.' : undefined} />
      <button className="primary" disabled={pending}>{pending ? 'Please wait…' : token ? 'Save password' : 'Send reset link'}</button>
    </form>}
    {changed && <FormMessage error="" success="Password changed. Sign in with your new password." />}
    <div className="form-links"><Link to="/login">Back to sign in</Link></div>
  </section>
}
