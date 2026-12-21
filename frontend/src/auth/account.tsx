import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { ApiError, downloadExport, identityApi, type Profile, type Session } from './api'
import { FormMessage, submitted, useAction } from './forms'
import { useSession } from './session'

export function ProfilePage({ profile }: { profile: Profile }) {
  const { setProfile } = useSession()
  const { pending, error, run } = useAction()
  const [success, setSuccess] = useState('')

  function update(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    setSuccess('')
    void run(async () => {
      const current = await identityApi.update(field('displayName'), profile.revision)
      setProfile(current)
      setSuccess('Profile saved.')
    }, true)
  }

  function download() {
    setSuccess('')
    void run(downloadExport, true)
  }

  return <section className="identity-card">
    <h1>Your profile</h1>
    <form key={profile.revision} onSubmit={update}>
      <label>Email<input type="email" value={profile.email} readOnly /></label>
      <label>Display name<input name="displayName" autoComplete="name" defaultValue={profile.displayName}
        maxLength={100} required /></label>
      <FormMessage error={error} success={success} />
      <button className="primary" disabled={pending}>Save profile</button>
    </form>
    <div className="form-links">
      <button disabled={pending} onClick={download}>Export my data</button>
      <Link to="/security">Manage security</Link>
    </div>
  </section>
}

export function SecurityPage() {
  const { setProfile } = useSession()
  const { pending, error, run } = useAction()
  const [sessions, setSessions] = useState<Session[] | null>(null)
  const [loadError, setLoadError] = useState('')
  const [reload, setReload] = useState(0)
  const [showDelete, setShowDelete] = useState(false)

  useEffect(() => {
    let current = true
    identityApi.sessions()
      .then(values => { if (current) setSessions(values) })
      .catch((failure: unknown) => {
        if (!current) return
        if (failure instanceof ApiError && failure.status === 401) setProfile(null)
        else setLoadError('Sessions could not be loaded.')
      })
    return () => { current = false }
  }, [reload, setProfile])

  function revoke(session: Session) {
    void run(async () => {
      await identityApi.revoke(session.id)
      if (session.current) {
        setProfile(null)
      } else {
        setSessions(old => old?.filter(row => row.id !== session.id) ?? null)
      }
    }, true)
  }

  function deleteAccount(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    void run(async () => {
      await identityApi.delete(field('password'))
      setProfile(null)
    }, true)
  }

  return <div className="identity-stack">
    <section className="identity-card">
      <h1>Security</h1>
      <h2>Active sessions</h2>
      {loadError ? <><p className="form-message error" role="alert">{loadError}</p><button onClick={() => {
        setLoadError('')
        setReload(value => value + 1)
      }}>Try again</button></> : sessions === null ? <p className="load-state" role="status">Loading sessions…</p>
        : sessions.length === 0 ? <p className="ledger-empty">No active sessions.</p>
        : <ul className="session-list">{sessions.map(session =>
          <li key={session.id}>
            <div><strong>{session.current ? 'This session' : 'Web session'}</strong>
              <small>Signed in {new Date(session.createdAt).toLocaleString()}</small></div>
            <button disabled={pending} onClick={() => revoke(session)}>{session.current ? 'End this session' : 'Revoke'}</button>
          </li>)}</ul>}
      {!showDelete && <FormMessage error={error} />}
    </section>
    <section className="identity-card">
      <h2>Delete account</h2>
      <p>This permanently removes your profile and ends all sessions.</p>
      {showDelete ? <form onSubmit={deleteAccount}>
        <label>Confirm with your password<input name="password" type="password" autoComplete="current-password"
          required maxLength={72} /></label>
        <FormMessage error={error} />
        <div className="button-row">
          <button className="danger" disabled={pending}>Permanently delete account</button>
          <button type="button" disabled={pending} onClick={() => setShowDelete(false)}>Cancel</button>
        </div>
      </form> : <div className="form-links"><button className="danger"
          disabled={pending} onClick={() => setShowDelete(true)}>Delete my account</button></div>}
    </section>
  </div>
}
