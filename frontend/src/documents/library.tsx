import { useCallback, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { FileText, Upload } from 'lucide-react'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { ResourceState, useResource } from '../finance/resource'
import { documentApi, documentFieldNames, documentKinds, fileOrError, type DocumentDetail, type DocumentKind } from './api'

const kindLabels: Record<DocumentKind, string> = {
  BANK_STATEMENT: 'Bank statement',
  CREDIT_CARD_STATEMENT: 'Credit card statement',
  SALARY_SLIP: 'Salary slip',
  INVOICE: 'Invoice',
  RECEIPT: 'Receipt',
  LOAN: 'Loan document',
  UNKNOWN: 'Unclassified',
}

function UploadDocument() {
  const navigate = useNavigate()
  const { pending, error, run } = useAction()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    void run(async () => {
      const detail = await documentApi.uploadDocument(fileOrError(form))
      navigate(`/documents/${detail.metadata.id}`)
    }, true)
  }

  return <section className="ledger-card document-panel">
    <h2><Upload size={18} aria-hidden="true" /> Upload a text PDF</h2>
    <p>The extracted text is available for 30 days. Maximum file size is 2 MiB.</p>
    <form className="ledger-form" onSubmit={submit}>
      <label>Document file<input name="file" type="file" accept=".pdf,application/pdf" required /></label>
      <FormMessage error={error} />
      <button className="primary" disabled={pending}>{pending ? 'Extracting text…' : 'Extract document'}</button>
    </form>
  </section>
}

function DocumentHistory() {
  const [previous, setPrevious] = useState<string[]>([])
  const cursor = previous.at(-1)
  const load = useCallback(() => documentApi.documents(cursor), [cursor])
  const { resource, reload } = useResource(load)
  return <section className="document-panel">
    <h2>Document library</h2>
    <ResourceState resource={resource} reload={reload} label="documents" />
    {resource.state === 'ready' && <>
      {!resource.data.items.length ? <p className="ledger-empty">Your extracted documents will appear here.</p> :
        <ul className="ledger-card document-list">{resource.data.items.map(doc => <li key={doc.id}>
          <span className="service-icon"><FileText size={19} aria-hidden="true" /></span>
          <div><Link to={`/documents/${doc.id}`}>{doc.fileName}</Link>
            <small>{doc.summary}</small></div>
          <span className="badge">{kindLabels[doc.kind]}</span>
        </li>)}</ul>}
      {(previous.length > 0 || resource.data.nextCursor) && <nav className="ledger-pagination" aria-label="Document pages">
        <button onClick={() => setPrevious(value => value.slice(0, -1))} disabled={!previous.length}>Previous page</button>
        <button disabled={!resource.data.nextCursor} onClick={() => {
          const next = resource.data.nextCursor
          if (next) setPrevious(value => [...value, next])
        }}>Next page</button>
      </nav>}
    </>}
  </section>
}

function DocumentReview({ detail, reload }: { detail: DocumentDetail; reload: () => void }) {
  const [editing, setEditing] = useState(false)
  const { pending, error, run } = useAction()
  const navigate = useNavigate()
  const document = detail.metadata

  function correct(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    const values = documentFieldNames.flatMap(name => {
      const value = field(name).trim()
      return value ? [{ name, value }] : []
    })
    void run(async () => {
      await documentApi.correct(document, field('kind') as DocumentKind, values)
      setEditing(false)
      reload()
    }, true)
  }

  function remove() {
    if (window.confirm('Delete this document and its extracted text?')) {
      void run(async () => {
        await documentApi.delete(document)
        navigate('/documents', { replace: true })
      }, true)
    }
  }

  return <>
    <div className="page-heading">
      <div><h1>Document extraction</h1><p>{document.fileName}</p></div>
      <span className="badge">{kindLabels[document.kind]}</span>
    </div>
    <section className="ledger-card document-panel">
      <h2>Review extracted details</h2>
      <p>{document.summary}</p>
      <p className="document-evidence">
        {document.classificationEvidence === 'HEADING_MATCH' ? 'Classification matched the heading.'
          : document.classificationEvidence === 'USER_CORRECTED' ? 'Classification corrected by you.'
          : 'The heading did not identify a single document type.'}
        {' '}Available until <time dateTime={document.expiresAt}>{new Date(document.expiresAt).toLocaleDateString()}</time>.
      </p>
      {!editing && (document.fields.length ? <dl className="document-fields">
        {document.fields.map(field => <div key={field.name}>
          <dt>{field.name}</dt>
          <dd>{field.value}<small>{field.evidence === 'USER_CORRECTED' ? 'Corrected by you' : 'Read from a printed label'}</small></dd>
        </div>)}
      </dl> : <p>There were no recognized field labels in the text.</p>)}
      {editing ? <form className="ledger-form" key={document.revision} onSubmit={correct}>
        <label>Document type<select name="kind" defaultValue={document.kind}>{documentKinds.map(kind =>
          <option key={kind} value={kind}>{kindLabels[kind]}</option>)}</select></label>
        {documentFieldNames.map(name => <label key={name}>{name[0].toUpperCase() + name.slice(1)}
          <input name={name} maxLength={160} defaultValue={document.fields.find(field => field.name === name)?.value ?? ''} />
        </label>)}
        <div className="ledger-actions">
          <button className="primary" disabled={pending}>Save corrections</button>
          <button type="button" onClick={() => setEditing(false)} disabled={pending}>Cancel</button>
        </div>
      </form> : <div className="ledger-actions document-toolbar">
        <button onClick={() => setEditing(true)} disabled={pending}>Correct extraction</button>
        <button className="danger" onClick={remove} disabled={pending}>Delete document</button>
      </div>}
      <FormMessage error={error} />
    </section>
    <details className="ledger-card document-panel">
      <summary>View extracted text</summary>
      <pre className="document-text">{detail.extractedText}</pre>
    </details>
  </>
}

function DocumentPreview({ id }: { id: string }) {
  const load = useCallback(() => documentApi.document(id), [id])
  const { resource, reload } = useResource(load)
  return <>
    <Link className="document-back" to="/documents">Back to documents</Link>
    <ResourceState resource={resource} reload={reload} label="extracted document" />
    {resource.state === 'ready' && <DocumentReview detail={resource.data} reload={reload} />}
  </>
}

export function DocumentsPage() {
  const { id } = useParams()
  if (id) return <DocumentPreview key={id} id={id} />
  return <>
    <div className="page-heading"><div><h1>Documents</h1><p>Review text and fields extracted from financial PDFs.</p></div></div>
    <UploadDocument />
    <DocumentHistory />
  </>
}
