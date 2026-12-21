import { useEffect, useState, type FormEvent } from 'react'
import { protectedRequest } from '../auth/api'

type User = { id: string; suspended: boolean; administrator: boolean; createdAt: string }
type Audit = { id: string; actorId: string | null; subjectId: string | null; action: string; reason: string; traceId: string; createdAt: string }
type Page<T> = { items: T[]; nextCursor: string | null }
type Health = { application: string; database: string; ml: string }
type Stats = {
  fraud: { ledger: string; classification: string; method: string | null; modelVersion: string | null; count: number }[]
  imports: { status: string; count: number }[]
}

async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
  return (await protectedRequest('/admin/' + path, { signal })).json()
}

export function AdminPage() {
  const [health, setHealth] = useState<Health>()
  const [statistics, setStatistics] = useState<Stats>()
  const [users, setUsers] = useState<Page<User>>()
  const [audit, setAudit] = useState<Page<Audit>>()
  const [target, setTarget] = useState<User>()
  const [reason, setReason] = useState('')
  const [userId, setUserId] = useState('')
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  const [reload, setReload] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    Promise.all([get<Health>('health', signal), get<Stats>('statistics', signal),
      get<Page<User>>('users', signal), get<Page<Audit>>('audit', signal)])
      .then(([nextHealth, nextStats, nextUsers, nextAudit]) => {
        if (!signal.aborted) {
          setHealth(nextHealth)
          setStatistics(nextStats)
          setUsers(nextUsers)
          setAudit(nextAudit)
        }
      })
      .catch(reason => { if (!signal.aborted) setError(reason.message) })
    return () => controller.abort()
  }, [reload])

  async function run(action: () => Promise<void>) {
    setPending(true)
    setError('')
    try { await action() }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'The administration request failed.') }
    finally { setPending(false) }
  }

  function update(event: FormEvent) {
    event.preventDefault()
    if (!target) return
    void run(async () => {
      const response = await protectedRequest('/admin/users/' + target.id + '/status', {
        method: 'PATCH', body: { suspended: !target.suspended, reason },
      })
      const updated: User = await response.json()
      setUsers(previous => previous && { ...previous, items: previous.items.map(item => item.id === updated.id ? updated : item) })
      setTarget(undefined)
      setReason('')
      setAudit(await get<Page<Audit>>('audit'))
    })
  }

  return <>
    <div className="page-heading"><h1>Administration</h1><button disabled={pending} onClick={() => {
      setError('')
      setReload(value => value + 1)
    }}>Refresh administration</button></div>
    {error && <p className="form-message error" role="alert">{error}</p>}
    {!health && !error && <p className="load-state" role="status">Loading administration…</p>}
    <div className="identity-stack">
      {health && <section className="panel phase13-panel"><h2>Service health</h2>
        <dl><dt>Application</dt><dd>{health.application}</dd><dt>Database</dt><dd>{health.database}</dd><dt>Internal ML</dt><dd>{health.ml}</dd></dl>
      </section>}
      {statistics && <section className="panel phase13-panel"><h2>Aggregate statistics</h2>
        <h3>Fraud assessments</h3>
        {statistics.fraud.length === 0 ? <p className="ledger-empty">No assessments.</p> : <div className="phase13-table" role="region" aria-label="Fraud assessments table" tabIndex={0}>
          <table aria-label="Fraud assessments"><thead><tr><th>Ledger</th><th>Classification</th><th>Method</th><th>Model</th><th>Count</th></tr></thead>
            <tbody>{statistics.fraud.map((item, index) => <tr key={index}>
              <td>{item.ledger}</td><td>{item.classification}</td><td>{item.method ?? '—'}</td><td>{item.modelVersion ?? '—'}</td><td>{item.count}</td>
            </tr>)}</tbody></table>
        </div>}
        <h3>Statement imports</h3>
        {statistics.imports.length === 0 ? <p className="ledger-empty">No imports.</p> : <dl>{statistics.imports.map(item => <div key={item.status}>
          <dt>{item.status}</dt><dd>{item.count}</dd>
        </div>)}</dl>}
      </section>}
      {users && <section className="panel phase13-panel"><h2>Users</h2>
        <form onSubmit={event => {
          event.preventDefault()
          void run(async () => {
            setUsers(await get<Page<User>>(userId.trim() ? 'users?id=' + encodeURIComponent(userId.trim()) : 'users'))
            setTarget(undefined)
          })
        }}>
          <label>Filter by account ID<input value={userId} onChange={event => setUserId(event.target.value)} /></label>
          <button disabled={pending}>Find users</button>
        </form>
        {target && <form onSubmit={update}><p>{target.suspended ? 'Reactivate' : 'Suspend'} account {target.id}</p>
          <label>Reason<textarea required maxLength={300} value={reason} onChange={event => setReason(event.target.value)} /></label>
          <button disabled={pending || !reason.trim()}>Confirm {target.suspended ? 'reactivation' : 'suspension'}</button>
          <button type="button" disabled={pending} onClick={() => setTarget(undefined)}>Cancel</button>
        </form>}
        <div className="phase13-table" role="region" aria-label="Redacted users table" tabIndex={0}><table aria-label="Redacted users">
          <thead><tr><th>Account ID</th><th>Status</th><th>Role</th><th>Action</th></tr></thead>
          <tbody>{users.items.map(item => <tr key={item.id}><td>{item.id}</td><td>{item.suspended ? 'Suspended' : 'Active'}</td>
            <td>{item.administrator ? 'Administrator' : 'User'}</td><td>{!item.administrator && <button disabled={pending}
              onClick={() => { setReason(''); setTarget(item) }}>{item.suspended ? 'Reactivate' : 'Suspend'}</button>}</td>
          </tr>)}</tbody>
        </table></div>
        {users.nextCursor && <button disabled={pending} onClick={() => void run(async () => {
          const next = await get<Page<User>>('users?cursor=' + users.nextCursor)
          setUsers({ items: [...users.items, ...next.items], nextCursor: next.nextCursor })
        })}>More users</button>}
      </section>}
      {audit && <section className="panel phase13-panel"><h2>Audit history</h2>
        {audit.items.length === 0 ? <p className="ledger-empty">No status changes recorded.</p> : <div className="phase13-table" role="region" aria-label="Audit history table" tabIndex={0}>
          <table aria-label="Audit history"><thead><tr><th>Action</th><th>Account ID</th><th>Actor ID</th><th>Reason</th><th>Recorded</th><th>Trace ID</th></tr></thead>
            <tbody>{audit.items.map(item => <tr key={item.id}><td>{item.action}</td><td>{item.subjectId ?? 'Removed account'}</td>
              <td>{item.actorId ?? 'Removed account'}</td><td>{item.reason}</td><td>{new Date(item.createdAt).toLocaleString()}</td><td>{item.traceId}</td></tr>)}</tbody>
          </table></div>}
        {audit.nextCursor && <button disabled={pending} onClick={() => void run(async () => {
          const next = await get<Page<Audit>>('audit?cursor=' + audit.nextCursor)
          setAudit({ items: [...audit.items, ...next.items], nextCursor: next.nextCursor })
        })}>Older audit records</button>}
      </section>}
    </div>
  </>
}
