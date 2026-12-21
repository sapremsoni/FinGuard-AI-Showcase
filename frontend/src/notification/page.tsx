import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { ApiError, protectedRequest } from '../auth/api'
import { receiveNotifications } from './stream'
import './styles.css'

type Kind = 'FRAUD' | 'BUDGET' | 'IMPORT' | 'RECURRING'
type Item = { id: string; kind: Kind; eventCode: string; sourceId: string; dueOn: string | null; createdAt: string; read: boolean }
type Page = { items: Item[]; nextCursor: string | null; unreadCount: number; lastEventId: string }
type Preference = { kind: Kind; enabled: boolean }

const labels: Record<Kind, string> = { FRAUD: 'Fraud alerts', BUDGET: 'Budget crossings', IMPORT: 'Statement imports', RECURRING: 'Recurring reminders' }
const titles: Record<string, string> = {
  FINANCIAL_REVIEW: 'Financial activity flagged for review',
  SIMULATOR_REVIEW: 'Simulator activity flagged for review',
  OVERSPENT: 'Budget limit exceeded',
  THRESHOLD: 'Budget threshold reached',
  READY: 'Statement preview ready',
  CONFIRMED: 'Statement import confirmed',
  FAILED: 'Statement import failed',
  EXPIRED: 'Statement preview expired',
  PAYMENT_DUE: 'Recurring payment due',
}
const links: Record<Kind, string> = { FRAUD: '/fraud', BUDGET: '/budgets', IMPORT: '/imports', RECURRING: '/subscriptions' }

async function list(unread: boolean, signal?: AbortSignal, cursor?: string): Promise<Page> {
  const query = new URLSearchParams({ unread: String(unread) })
  if (cursor) query.set('cursor', cursor)
  return (await protectedRequest('/notifications?' + query, { signal })).json()
}

export function NotificationsPage() {
  const [page, setPage] = useState<Page>()
  const [preferences, setPreferences] = useState<Preference[]>([])
  const [unread, setUnread] = useState(false)
  const [reload, setReload] = useState(0)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [connection, setConnection] = useState('Connecting')

  useEffect(() => {
    const controller = new AbortController()
    protectedRequest('/notification-preferences', { signal: controller.signal }).then(response => response.json())
      .then(result => { if (!controller.signal.aborted) setPreferences(result.items) })
      .catch(reason => { if (!controller.signal.aborted) setError(reason.message) })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    let retryTimer: number | undefined
    let resume: (() => void) | undefined

    async function monitor() {
      let cursor: string | undefined
      let delay = 500
      while (!signal.aborted) {
        try {
          const snapshot = await list(unread, signal)
          if (signal.aborted) return
          setPage(snapshot)
          cursor ??= snapshot.lastEventId
          await receiveNotifications(cursor, signal, () => {
            delay = 500
            if (!signal.aborted) setConnection('Live')
          }, async frame => {
            if (frame.event === 'resync') {
              cursor = undefined
              return false
            }
            if (frame.event === 'notification' && frame.id && !signal.aborted) {
              const updated = await list(unread, signal)
              if (!signal.aborted) setPage(updated)
              cursor = frame.id
            }
            return !signal.aborted
          })
        } catch (reason) {
          if (signal.aborted) return
          if (reason instanceof ApiError && (reason.status === 401 || reason.status === 403)) {
            setConnection('Offline')
            setError(reason.message)
            return
          }
        }
        if (signal.aborted) return
        setConnection('Reconnecting')
        await new Promise<void>(resolve => {
          resume = resolve
          retryTimer = window.setTimeout(resolve, delay)
        })
        delay = Math.min(delay * 2, 8000)
      }
    }

    void monitor()
    return () => {
      controller.abort()
      window.clearTimeout(retryTimer)
      resume?.()
    }
  }, [unread, reload])

  async function run(action: () => Promise<void>) {
    setPending(true)
    setError('')
    try { await action() }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'The request failed.') }
    finally { setPending(false) }
  }

  return <>
    <div className="page-heading"><div><h1>Notifications</h1><p role="status">{connection}{page ? ` · ${page.unreadCount} unread` : ''}</p></div></div>
    {error && <p className="form-message error" role="alert">{error}</p>}
    <div className="notification-layout">
      <section className="panel phase13-panel" aria-label="Inbox">
        <div className="phase13-heading"><h2>Inbox</h2><label>
          <input type="checkbox" checked={unread} onChange={event => {
            setPage(undefined)
            setUnread(event.target.checked)
            setConnection('Connecting')
          }} /> Unread only
        </label></div>
        {!page ? <p className="load-state" role="status">Loading notifications…</p> : page.items.length === 0 ? <p className="ledger-empty">No notifications to show.</p>
          : <ul className="notification-list">{page.items.map(item => <li key={item.id}>
            <div><strong>{titles[item.eventCode] ?? labels[item.kind]}</strong>
              <p>{item.read ? 'Read' : 'Unread'} · <time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleString()}</time></p>
              {item.dueOn && <p>{item.kind === 'BUDGET' ? 'Budget month' : 'Due'} {item.dueOn}</p>}
              <Link to={item.kind === 'IMPORT' ? '/imports/' + item.sourceId : links[item.kind]}>{labels[item.kind]}</Link>
            </div>
            <button disabled={pending} onClick={() => void run(async () => {
              await protectedRequest('/notifications/' + item.id, { method: 'PATCH', body: { read: !item.read } })
              setReload(value => value + 1)
            })}>{item.read ? 'Mark unread' : 'Mark read'}</button>
          </li>)}</ul>}
        {page?.nextCursor && <button disabled={pending} onClick={() => void run(async () => {
          const older = await list(unread, undefined, page.nextCursor ?? undefined)
          const known = new Set(page.items.map(item => item.id))
          setPage(current => current?.lastEventId === page.lastEventId
            ? { ...current, items: [...current.items, ...older.items.filter(item => !known.has(item.id))], nextCursor: older.nextCursor }
            : current)
        })}>Older notifications</button>}
      </section>
      <section className="panel phase13-panel" aria-label="Notification preferences">
        <h2>Preferences</h2>
        {preferences.map(preference => <label key={preference.kind}>
          <input type="checkbox" checked={preference.enabled} disabled={pending} onChange={event => {
            const enabled = event.target.checked
            void run(async () => {
              const response = await protectedRequest('/notification-preferences', {
                method: 'PATCH', body: { kind: preference.kind, enabled },
              })
              const updated: Preference = await response.json()
              setPreferences(previous => previous.map(item => item.kind === updated.kind ? updated : item))
            })
          }} /> {labels[preference.kind]}
        </label>)}
      </section>
    </div>
  </>
}
