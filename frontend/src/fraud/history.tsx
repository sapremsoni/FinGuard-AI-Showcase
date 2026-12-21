import { useCallback, useState } from 'react'
import { protectedRequest } from '../auth/api'
import { useAction } from '../auth/forms'
import { ResourceState, useResource } from '../finance/resource'
import { classification, reasons } from './labels'

type Contribution = { feature: string; value: number }
type Component = { kind: 'SUPERVISED' | 'ISOLATION'; baseValue: number; output: number; contributions: Contribution[] }
type Verdict = 'GENUINE' | 'CONFIRMED_FRAUD' | 'FALSE_POSITIVE' | 'MISSED_FRAUD'
type Feedback = { verdict: Verdict; reportedAt: string }
type Version = {
  revision: number
  current: boolean
  classification: keyof typeof classification | null
  modelVersion: string | null
  evaluatedAt: string | null
  explanationStatus: 'PENDING' | 'ATTRIBUTED' | 'RULES_ONLY' | 'UNAVAILABLE'
  rules: string[]
  reasons: string[]
  attribution: { explanationVersion: string; components: Component[] } | null
  feedback: Feedback | null
}

const verdicts: Record<Verdict, string> = {
  GENUINE: 'Genuine transaction',
  CONFIRMED_FRAUD: 'Confirmed fraud',
  FALSE_POSITIVE: 'False positive',
  MISSED_FRAUD: 'Missed fraud',
}
const features: Record<string, string> = {
  amount_inr: 'Transaction amount in INR',
  amount_vs_prior_mean: 'Amount compared with earlier average',
  history_count: 'Earlier account records',
}
const signed = new Intl.NumberFormat(undefined, { signDisplay: 'exceptZero', minimumFractionDigits: 4, maximumFractionDigits: 4 })

function Contributions({ component }: { component: Component }) {
  const title = component.kind === 'SUPERVISED' ? 'Supervised risk score' : 'Isolation Forest anomaly score'
  const max = Math.max(...component.contributions.map(({ value }) => Math.abs(value)), 1e-9)
  return <figure className="fraud-chart">
    <figcaption>{title}</figcaption>
    <p>Baseline {component.baseValue.toFixed(4)} · Model output {component.output.toFixed(4)}</p>
    <ul aria-label={`${title} feature contributions`}>
      {component.contributions.map(({ feature, value }) => {
        const width = 50 * Math.abs(value) / max
        const start = value < 0 ? 50 - width : 50
        return <li key={feature}>
          <span>{features[feature] ?? feature}</span> <strong>{signed.format(value)}</strong>
          <svg aria-hidden="true" className="fraud-bar-track" viewBox="0 0 100 10" preserveAspectRatio="none">
            <rect className={value < 0 ? 'fraud-bar negative' : 'fraud-bar positive'} x={start} y="1" width={width} height="8" />
            <line className="fraud-zero" x1="50" x2="50" y1="0" y2="10" vectorEffect="non-scaling-stroke" />
          </svg>
        </li>
      })}
    </ul>
  </figure>
}

function FeedbackForm({ path, version }: { path: string; version: Version }) {
  const [saved, setSaved] = useState(version.feedback)
  const [selected, setSelected] = useState<Verdict | ''>('')
  const { pending, error, run } = useAction()
  if (saved) return <p role="status">Feedback recorded · {verdicts[saved.verdict]} · {new Date(saved.reportedAt).toLocaleString()}</p>
  if (!version.current) return null
  const choices: Verdict[] = version.classification === 'REVIEW'
    ? ['GENUINE', 'CONFIRMED_FRAUD', 'FALSE_POSITIVE'] : ['GENUINE', 'MISSED_FRAUD']
  return <form className="ledger-form" onSubmit={event => {
    event.preventDefault()
    if (!selected) return
    void run(async () => {
      const result = await protectedRequest(path, { method: 'PUT', body: { revision: version.revision, verdict: selected } })
      setSaved(await result.json())
    }, true)
  }}>
    <label>Your feedback
      <select required value={selected} onChange={event => setSelected(event.target.value as Verdict | '')}>
        <option value="">Choose feedback</option>
        {choices.map(choice => <option value={choice} key={choice}>{verdicts[choice]}</option>)}
      </select>
    </label>
    <button disabled={pending || !selected}>Save feedback</button>
    {error && <p role="alert">{error}</p>}
  </form>
}

function Explanation({ version }: { version: Version }) {
  return <>
    <p>{version.classification ? classification[version.classification] : 'Evaluation pending'}
      {version.evaluatedAt && <> · <time dateTime={version.evaluatedAt}>{new Date(version.evaluatedAt).toLocaleString()}</time></>}
    </p>
    {version.modelVersion && <p>Model {version.modelVersion}</p>}
    {version.explanationStatus === 'PENDING' && <p>Explanation pending. Reopen this history to check again.</p>}
    {version.explanationStatus === 'UNAVAILABLE' && <p>Explanation unavailable.</p>}
    {version.explanationStatus === 'RULES_ONLY' && <p>Rules-only explanation.
      {version.rules.length === 0 && ' No review rule triggered.'}</p>}
    {version.rules.length > 0 && <ul>{version.rules.map(rule => <li key={rule}>{reasons[rule] ?? rule}</li>)}</ul>}
    {version.reasons.filter(reason => !version.rules.includes(reason)).map(reason =>
      <p key={reason}>{reasons[reason] ?? (reason === 'RECORD_SUPERSEDED' ? 'This revision was replaced before evaluation.' : reason)}</p>)}
    {version.attribution && <>
      <p>SHAP contributions show which features raised or lowered each score relative to a synthetic baseline.
        They describe model behavior and cannot establish fraud.</p>
      <p>Explanation version {version.attribution.explanationVersion}</p>
      {version.attribution.components.map(component => <Contributions component={component} key={component.kind} />)}
    </>}
  </>
}

export function AssessmentHistory({ id, ledger }: { id: string; ledger: 'LEDGER' | 'SIMULATION' }) {
  const [page, setPage] = useState(0)
  const base = `/fraud/assessments/${id}`
  const load = useCallback(async (): Promise<{ items: Version[]; hasMore: boolean }> =>
    (await protectedRequest(`${base}/history?ledger=${ledger}&page=${page}`)).json(), [base, ledger, page])
  const { resource, reload } = useResource(load)
  return <section className="fraud-history" aria-label="Explanation history">
    <h3>Explanation history</h3>
    <ResourceState resource={resource} reload={reload} label="explanation history" />
    {resource.state === 'ready' && <>
      {resource.data.items.map(version => <section className="fraud-version" key={version.revision}>
        <h4>Revision {version.revision}{version.current && ' · Current'}</h4>
        <Explanation version={version} />
        <FeedbackForm path={`${base}/feedback?ledger=${ledger}`} version={version} />
      </section>)}
      {(page > 0 || resource.data.hasMore) && <div className="ledger-pagination">
        <button disabled={page === 0} onClick={() => setPage(page - 1)}>Newer revisions</button>
        <button disabled={!resource.data.hasMore} onClick={() => setPage(page + 1)}>Older revisions</button>
      </div>}
    </>}
  </section>
}
