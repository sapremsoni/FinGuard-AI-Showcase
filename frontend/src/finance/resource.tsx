import { useEffect, useState } from 'react'
import { ApiError } from '../auth/api'
import { useSession } from '../auth/session'

type Resource<T> = { state: 'loading' } | { state: 'error'; detail: string } | { state: 'ready'; data: T }

export function useResource<T>(load: () => Promise<T>) {
  const [resource, setResource] = useState<Resource<T>>({ state: 'loading' })
  const [revision, setRevision] = useState(0)
  const { setProfile } = useSession()

  useEffect(() => {
    let active = true
    setResource({ state: 'loading' })
    load().then(data => {
      if (active) setResource({ state: 'ready', data })
    }).catch((error: unknown) => {
      if (!active) return
      if (error instanceof ApiError && error.status === 401) setProfile(null)
      else setResource({ state: 'error', detail: error instanceof ApiError ? error.message : 'Could not load these records.' })
    })
    return () => { active = false }
  }, [load, revision, setProfile])

  return { resource, reload: () => setRevision(value => value + 1) }
}

export function ResourceState({ resource, reload, label }: {
  resource: Resource<unknown>
  reload: () => void
  label: string
}) {
  if (resource.state === 'loading') return <p className="load-state" role="status">Loading {label}…</p>
  if (resource.state === 'error') return <div className="ledger-error">
    <p role="alert">{resource.detail}</p><button onClick={reload}>Try again</button>
  </div>
  return null
}
