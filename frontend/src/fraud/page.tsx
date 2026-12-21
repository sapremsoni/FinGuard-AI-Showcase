import { useCallback, useState } from 'react'
import { protectedRequest } from '../auth/api'
import { AssessmentHistory } from './history'
import { classification, methods, reasons } from './labels'
import './history.css'
import { ResourceState, useResource } from '../finance/resource'

type Assessment = {
  id: string
  source: 'MANUAL' | 'STATEMENT' | 'SIMULATION'
  description: string
  amount: string
  currency: string
  activityDate: string
  method: 'MODEL_AND_RULES' | 'RULES_ONLY' | 'UNABLE' | null
  classification: 'REGULAR' | 'REVIEW' | 'UNABLE' | null
  score: number | null
  modelVersion: string | null
  evaluatedAt: string | null
  reasons: string[]
}

const source = { MANUAL: 'Manual transaction', STATEMENT: 'Statement import', SIMULATION: 'Simulation' }
function ReviewDetails({ id, ledger }: { id: string; ledger: 'LEDGER' | 'SIMULATION' }) {
  const [open, setOpen] = useState(false)
  return <>
    <button type="button" aria-expanded={open} onClick={() => setOpen(previous => !previous)}>
      {open ? 'Hide explanation history' : 'Explanation and feedback'}
    </button>
    {open && <AssessmentHistory id={id} ledger={ledger} />}
  </>
}

export function FraudPage() {
  const [ledger, setLedger] = useState<'LEDGER' | 'SIMULATION'>('LEDGER')
  const [page, setPage] = useState(0)
  const load = useCallback(async (): Promise<{ items: Assessment[]; hasMore: boolean }> =>
    (await protectedRequest(`/fraud/assessments?ledger=${ledger}&page=${page}`)).json(), [ledger, page])
  const { resource, reload } = useResource(load)

  return <>
    <div className="page-heading">
      <div><h1>Fraud monitoring</h1><p>Review advisory assessments for your activity.</p></div>
      <button onClick={reload}>Refresh assessments</button>
    </div>
    <p>The models learned from synthetic INR transactions. Real-world accuracy is unverified.
      Scores are review signals and do not estimate the probability of fraud. Assessments never block transactions.</p>
    <div className="ledger-form ledger-form-panel"><label>Activity
      <select value={ledger} onChange={event => {
        setLedger(event.target.value === 'SIMULATION' ? 'SIMULATION' : 'LEDGER')
        setPage(0)
      }}>
        <option value="LEDGER">Financial records</option>
        <option value="SIMULATION">Simulated activity</option>
      </select>
    </label></div>
    <ResourceState resource={resource} reload={reload} label="fraud assessments" />
    {resource.state === 'ready' && <>
      {resource.data.items.length === 0 && <p className="ledger-empty">No assessments for this activity.</p>}
      <div className="ledger-grid">
        {resource.data.items.map(item => <article className="ledger-card fraud-card" key={`${ledger}:${item.id}`}>
          <h2>{item.description}</h2>
          <p>{source[item.source]} · {item.currency} {item.amount} · {item.activityDate.slice(0, 10)}</p>
          <strong>{item.classification ? classification[item.classification] : 'Evaluation pending'}</strong>
          {item.method && <p>{methods[item.method]}</p>}
          {item.score !== null && <p>Advisory score {item.score.toFixed(3)} · Model {item.modelVersion}</p>}
          {item.evaluatedAt && <p>Evaluated <time dateTime={item.evaluatedAt}>{new Date(item.evaluatedAt).toLocaleString()}</time></p>}
          {item.reasons.length > 0 && <ul>{item.reasons.map(reason =>
            <li key={reason}>{reasons[reason] ?? reason}</li>)}</ul>}
          <ReviewDetails id={item.id} ledger={ledger} />
        </article>)}
      </div>
      <div className="ledger-pagination">
        <button disabled={page === 0} onClick={() => setPage(previous => previous - 1)}>Previous</button>
        <button disabled={!resource.data.hasMore} onClick={() => setPage(previous => previous + 1)}>Next</button>
      </div>
    </>}
  </>
}
