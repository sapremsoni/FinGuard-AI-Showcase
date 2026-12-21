import { useCallback, useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Download, FileSpreadsheet, Upload } from 'lucide-react'
import { ApiError } from '../auth/api'
import { FormMessage, useAction } from '../auth/forms'
import { ledger } from '../finance/api'
import { ResourceState, useResource } from '../finance/resource'
import { documentApi, fileOrError, type ImportJob, type ImportRow, type StatementProfile } from './api'

const jobLabels = { READY: 'Ready for review', FAILED: 'Parsing failed', CONFIRMED: 'Confirmed', EXPIRED: 'Expired' }

function UploadStatement() {
  const { resource, reload } = useResource(ledger.accounts)
  const { pending, error, run } = useAction()
  const navigate = useNavigate()
  const accounts = resource.state === 'ready' ? resource.data.filter(account => !account.archived) : []

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    void run(async () => {
      const data = new FormData(form)
      const job = await documentApi.uploadStatement(fileOrError(form), String(data.get('accountId')),
        String(data.get('profile')) as StatementProfile)
      navigate(`/imports/${job.id}`)
    }, true)
  }

  return <section className="ledger-card document-panel">
    <h2><Upload size={18} aria-hidden="true" /> Upload a statement</h2>
    <p>Use a CSV export or a text PDF. Maximum file size is 2 MiB.</p>
    <ResourceState resource={resource} reload={reload} label="accounts" />
    {resource.state === 'ready' && !accounts.length ?
      <p><Link to="/accounts">Create an active account</Link> to import a statement.</p> :
      <form className="ledger-form" onSubmit={submit}>
        <label>Destination account<select name="accountId" defaultValue="" required>
          <option value="">Choose an account</option>
          {accounts.map(account => <option key={account.id} value={account.id}>{account.name} · {account.currency}</option>)}
        </select></label>
        <label>Statement layout<select name="profile" defaultValue="AUTO">
          <option value="AUTO">Detect automatically</option>
          <option value="SIGNED_AMOUNT">Signed amount</option>
          <option value="DEBIT_CREDIT">Debit and credit columns</option>
          <option value="HDFC">HDFC withdrawal and deposit columns</option>
        </select></label>
        <label>Statement file<input name="file" required type="file" accept=".csv,.pdf,text/csv,application/pdf" /></label>
        <FormMessage error={error} />
        <button className="primary" disabled={pending || !accounts.length}>
          {pending ? 'Preparing preview…' : 'Prepare preview'}
        </button>
      </form>}
  </section>
}

function PreviewRows({ job, rows, refreshed }: { job: ImportJob; rows: ImportRow[]; refreshed: () => void }) {
  const [selected, setSelected] = useState(() => new Set(rows.filter(row => row.status === 'READY').map(row => row.id)))
  const request = useRef<{ selection: string; key: string }>(null)
  const { pending, error, run } = useAction()
  const eligible = rows.filter(row => row.status === 'READY')
  const canReview = job.status === 'READY'
  const canDownload = job.status !== 'EXPIRED' && Boolean(job.error || job.invalid || job.duplicate)

  function confirm() {
    const rowIds = [...selected].sort()
    const selection = rowIds.join(',')
    if (request.current?.selection !== selection) request.current = { selection, key: crypto.randomUUID() }
    const key = request.current.key
    void run(async () => {
      await documentApi.confirm(job, rowIds, key)
      refreshed()
    }, true)
  }

  return <>
    <div className="ledger-actions document-toolbar">
      {canReview && <>
        <button onClick={() => setSelected(new Set(eligible.map(row => row.id)))} disabled={pending || !eligible.length}>Select eligible</button>
        <button onClick={() => setSelected(new Set())} disabled={pending || !selected.size}>Clear selection</button>
        <button className="primary" disabled={pending || !selected.size} onClick={confirm}>
          {pending ? 'Confirming…' : `Confirm ${selected.size} selected`}
        </button>
      </>}
      {canDownload && <button disabled={pending} onClick={() => void run(async () => documentApi.downloadErrors(job), true)}>
        <Download size={16} aria-hidden="true" /> Download error report
      </button>}
      <button onClick={refreshed} disabled={pending}>Refresh preview</button>
    </div>
    <FormMessage error={error} />
    {rows.length > 0 && <div className="ledger-card table-frame document-panel" role="region" aria-label="Statement rows table" tabIndex={0}>
      <table aria-label="Statement rows">
        <thead><tr>{canReview && <th scope="col">Include</th>}
          <th scope="col">Row</th><th scope="col">Description</th><th scope="col">Date</th>
          <th scope="col">Amount</th><th scope="col">Status</th>
        </tr></thead>
        <tbody>{rows.map(row => <tr key={row.id}>
          {canReview && <td>{row.status === 'READY' && <input type="checkbox" aria-label={`Include row ${row.number}`}
            checked={selected.has(row.id)} disabled={pending} onChange={event => {
              const include = event.target.checked
              setSelected(old => {
                const next = new Set(old)
                if (include) next.add(row.id)
                else next.delete(row.id)
                return next
              })
            }} />}</td>}
          <td>{row.number}</td>
          <td>{row.merchant ?? '—'}{row.category && <small>{row.category}</small>}</td>
          <td>{row.postedOn ?? '—'}</td>
          <td>{row.amount == null ? '—' : <>{job.currency} {row.amount}<small>{row.direction?.toLowerCase()}</small></>}</td>
          <td><strong>{row.status.toLowerCase()}</strong>{row.issue && <small>{row.issue}</small>}</td>
        </tr>)}</tbody>
      </table>
    </div>}
  </>
}

function ImportPreview({ id }: { id: string }) {
  const load = useCallback(async () => {
    const job = await documentApi.job(id)
    if (job.status === 'EXPIRED') return { job, rows: [], expired: true }
    try {
      return { job, rows: await documentApi.rows(id), expired: false }
    } catch (error) {
      if (error instanceof ApiError && error.status === 410) return { job, rows: [], expired: true }
      throw error
    }
  }, [id])
  const { resource, reload } = useResource(load)

  return <>
    <Link className="document-back" to="/imports">Back to import history</Link>
    <ResourceState resource={resource} reload={reload} label="statement preview" />
    {resource.state === 'ready' && (() => {
      const { job, rows, expired } = resource.data
      return <>
        <div className="page-heading">
          <div><h1>Statement preview</h1><p>{job.fileName} · {job.layout ?? job.fileType}</p></div>
          <span className="badge">{expired ? 'Expired' : jobLabels[job.status]}</span>
        </div>
        {job.error && <p className="ledger-empty" role="alert">{job.error}</p>}
        {expired ? <p className="ledger-empty">This preview expired. Upload the statement again to review it.</p> : <>
          <div className="ledger-card document-summary">
            <span><strong>{job.totalRows}</strong> Rows</span><span><strong>{job.ready}</strong> Eligible</span>
            <span><strong>{job.invalid}</strong> Invalid</span><span><strong>{job.duplicate}</strong> Matching</span>
            <span><strong>{job.imported}</strong> Imported</span><span><strong>{job.skipped}</strong> Skipped</span>
          </div>
          {job.status === 'READY' && <p>Review the rows and confirm the entries you want to add.</p>}
          {job.status === 'CONFIRMED' && <p role="status">Import complete. <Link to={`/transactions?accountId=${job.accountId}`}>View transactions</Link></p>}
          <PreviewRows key={job.revision} job={job} rows={rows} refreshed={reload} />
        </>}
      </>
    })()}
  </>
}

function ImportHistory() {
  const [previous, setPrevious] = useState<string[]>([])
  const cursor = previous.at(-1)
  const load = useCallback(() => documentApi.imports(cursor), [cursor])
  const { resource, reload } = useResource(load)
  return <section className="document-panel">
    <h2>Import history</h2>
    <ResourceState resource={resource} reload={reload} label="import history" />
    {resource.state === 'ready' && <>
      {!resource.data.items.length ? <p className="ledger-empty">Uploaded statements will appear here.</p> :
        <ul className="ledger-card document-list">{resource.data.items.map(job => <li key={job.id}>
          <span className="service-icon"><FileSpreadsheet size={19} aria-hidden="true" /></span>
          <div><Link to={`/imports/${job.id}`}>{job.fileName}</Link>
            <small>{new Date(job.createdAt).toLocaleString()} · {job.fileType} · {job.imported} imported</small></div>
          <span className="badge">{jobLabels[job.status]}</span>
        </li>)}</ul>}
      {(previous.length > 0 || resource.data.nextCursor) && <nav className="ledger-pagination" aria-label="Import history pages">
        <button onClick={() => setPrevious(value => value.slice(0, -1))} disabled={!previous.length}>Previous page</button>
        <button disabled={!resource.data.nextCursor} onClick={() => {
          const next = resource.data.nextCursor
          if (next) setPrevious(value => [...value, next])
        }}>Next page</button>
      </nav>}
    </>}
  </section>
}

export function ImportsPage() {
  const { id } = useParams()
  if (id) return <ImportPreview key={id} id={id} />
  return <>
    <div className="page-heading"><div><h1>Statement imports</h1><p>Review statement rows before adding them to an account.</p></div></div>
    <UploadStatement />
    <ImportHistory />
  </>
}
