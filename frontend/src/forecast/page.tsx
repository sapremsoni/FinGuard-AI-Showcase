import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { protectedRequest } from '../auth/api'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { ledger } from '../finance/api'
import { ResourceState, useResource } from '../finance/resource'
import './styles.css'

type Run = {
  id: string
  target: 'MONTHLY' | 'CATEGORY'
  categoryName: string | null
  currency: string
  cutoff: string
  status: 'queued' | 'complete' | 'insufficient_data' | 'unavailable'
}
type Actual = { month: string; amount: string }
type Point = { month: string; estimate: string; lower: string; upper: string; model: Model }
type Model = 'last_month' | 'mean_3' | 'damped_trend'
type Evaluation = {
  horizon: number; samples: number; covered: number; mae: Record<Model | 'selected', string | null>
}
type Detail = {
  run: Run
  actuals: Actual[]
  points: Point[]
  evaluation: Evaluation[] | null
  recurring: { name: string; cadence: string; lastPayment: string; nextPayment: string; monthlyCost: string }[]
}

const models: Record<Model, string> = { last_month: 'Last month', mean_3: 'Three-month mean', damped_trend: 'Damped trend' }
const statuses: Record<Run['status'], string> = {
  queued: 'Forecast queued',
  complete: 'Forecast ready',
  insufficient_data: 'Insufficient history',
  unavailable: 'Forecast service unavailable',
}
const month = (date: string) => date.slice(0, 7)

function SpendingChart({ actuals, points, currency }: { actuals: Actual[]; points: Point[]; currency: string }) {
  const series = [...actuals.map(row => ({ ...row, upper: row.amount, lower: '0', actual: true })),
    ...points.map(row => ({ ...row, amount: row.estimate, actual: false }))]
  if (!series.length) return null
  const ceiling = Math.max(1, ...series.map(row => Number(row.upper)))
  const spacing = 590 / series.length
  const y = (amount: string) => 155 - 130 * Number(amount) / ceiling
  return <figure className="forecast-chart">
    <svg viewBox="0 0 620 185" role="img" aria-label={`Monthly spending actuals and forecast ranges in ${currency}`}>
      <line x1={15} x2={605} y1={155} y2={155} stroke="currentColor" />
      {series.map((row, index) => {
        const x = 15 + spacing * (index + 0.5)
        return <g key={row.month}>
          <title>{month(row.month)} {currency} {row.amount}
            {!row.actual && ` (range ${row.lower}–${row.upper})`}</title>
          {row.actual ? <rect className="forecast-actual" x={x - spacing * .28} y={y(row.amount)}
            width={spacing * .56} height={155 - y(row.amount)} />
            : <><line className="forecast-range" x1={x} x2={x} y1={y(row.lower)} y2={y(row.upper)} />
              <circle className="forecast-estimate" cx={x} cy={y(row.amount)} r={4} /></>}
        </g>
      })}
      <text x={15} y={177}>{month(series[0].month)}</text>
      <text x={605} y={177} textAnchor="end">{month(series[series.length - 1].month)}</text>
    </svg>
    <figcaption>Bars show actuals. Dots and vertical lines show estimates and 80% ranges.</figcaption>
  </figure>
}

function ForecastDetail({ id }: { id: string }) {
  const load = useCallback(async (): Promise<Detail> =>
    (await protectedRequest(`/forecasts/${id}`)).json(), [id])
  const { resource, reload } = useResource(load)
  const detail = resource.state === 'ready' ? resource.data : null
  useEffect(() => {
    if (detail?.run.status !== 'queued') return
    const timer = window.setTimeout(reload, 1000)
    return () => window.clearTimeout(timer)
  }, [detail, reload])
  if (!detail) return <ResourceState resource={resource} reload={reload} label="forecast" />

  const { run, actuals, points, recurring, evaluation } = detail
  return <section className="ledger-card forecast-detail">
    <h2>{run.categoryName ?? 'Monthly spending'} · {run.currency}</h2>
    <p role="status">{statuses[run.status]}</p>
    {run.status === 'insufficient_data' && <p>Forecasts require 12 completed months of ledger history and spending in at least three months.</p>}
    {run.status === 'unavailable' && <p>Your actuals are available below. Generate a new forecast to retry.</p>}
    <SpendingChart actuals={actuals} points={points} currency={run.currency} />
    {points.length > 0 && <div className="forecast-table" role="region" aria-label="Forecast estimates table" tabIndex={0}><table>
      <caption>Forecasts in {run.currency}</caption>
      <thead><tr><th>Month</th><th>Estimate</th><th>80% range</th><th>Model</th></tr></thead>
      <tbody>{points.map(point => <tr key={point.month}><td>{month(point.month)}</td><td>{point.estimate}</td>
        <td>{point.lower}–{point.upper}</td><td>{models[point.model]}</td></tr>)}</tbody>
    </table></div>}
    {actuals.length > 0 && <details><summary>Monthly actuals</summary>
      <div className="forecast-table" role="region" aria-label="Monthly actuals table" tabIndex={0}><table><caption>Ledger spending in {run.currency}</caption>
        <thead><tr><th>Month</th><th>Actual</th></tr></thead>
        <tbody>{actuals.map(row => <tr key={row.month}><td>{month(row.month)}</td><td>{row.amount}</td></tr>)}</tbody>
      </table></div>
    </details>}
    <h3>Recurring expense estimates</h3>
    <p>Currency-wide monthly equivalents as of {run.cutoff}. Recurring charges are already part of historical spending.</p>
    {recurring.length ? <div className="forecast-table" role="region" aria-label="Recurring expense estimates table" tabIndex={0}><table>
      <thead><tr><th>Merchant</th><th>Cadence</th><th>Expected charge date</th><th>Monthly ({run.currency})</th></tr></thead>
      <tbody>{recurring.map(row => <tr key={row.name}><td>{row.name}</td><td>{row.cadence.toLowerCase()}</td>
        <td>{row.nextPayment}</td><td>{row.monthlyCost}</td></tr>)}</tbody>
    </table></div> : <p className="ledger-empty">No recent repeating charges matched.</p>}
    {!!evaluation?.length && <details><summary>Historical accuracy</summary>
      <div className="forecast-table" role="region" aria-label="Historical accuracy table" tabIndex={0}><table>
        <caption>Mean absolute error in {run.currency} and observed 80% interval coverage</caption>
        <thead><tr><th>Months ahead</th><th>Tests</th><th>Selected</th>
          <th>Last month</th><th>Three-month mean</th><th>Damped trend</th><th>Coverage</th></tr></thead>
        <tbody>{evaluation.map(row => <tr key={row.horizon}><td>{row.horizon}</td><td>{row.samples}</td>
          {(['selected', 'last_month', 'mean_3', 'damped_trend'] as const).map(key => <td key={key}>{row.mae[key] ?? '—'}</td>)}
          <td>{row.samples ? `${row.covered}/${row.samples} (${(100 * row.covered / row.samples).toFixed(1)}%)` : '—'}</td>
        </tr>)}</tbody>
      </table></div>
    </details>}
  </section>
}

export function ForecastPage() {
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState('')
  const accounts = useResource(ledger.accounts)
  const categories = useResource(ledger.categories)
  const { pending, error, run } = useAction()
  const load = useCallback(async (): Promise<{ items: Run[]; hasMore: boolean }> =>
    (await protectedRequest(`/forecasts?page=${page}`)).json(), [page])
  const { resource, reload } = useResource(load)
  const currencies = accounts.resource.state === 'ready'
    ? [...new Set(accounts.resource.data.map(account => account.currency))].sort() : []
  const options = categories.resource.state === 'ready'
    ? categories.resource.data.filter(category => category.scope !== 'INCOME') : []
  const currentMonth = new Date().toISOString().slice(0, 7)
  function generate(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    void run(async () => {
      const categoryId = field('category') || null
      const response = await protectedRequest('/forecasts', { method: 'POST', body: {
        target: categoryId ? 'CATEGORY' : 'MONTHLY', categoryId, currency: field('currency'),
        cutoff: `${field('cutoff')}-01`, horizon: Number(field('horizon')),
      } })
      const created: Run = await response.json()
      setSelected(created.id)
      setPage(0)
      reload()
    }, true)
  }

  return <section className="forecast-page">
    <h1>Financial forecasting</h1>
    <ResourceState {...accounts} label="accounts" />
    <ResourceState {...categories} label="categories" />
    {accounts.resource.state === 'ready' && currencies.length === 0 && <p>Add a financial account to generate forecasts.</p>}
    {!!currencies.length && <form className="ledger-form ledger-form-panel" onSubmit={generate}>
      <label>Currency<select name="currency">{currencies.map(code => <option key={code}>{code}</option>)}</select></label>
      <label>Spending target<select name="category"><option value="">All expenses</option>
        {options.map(category => <option key={category.id} value={category.id}>{category.name}</option>)}
      </select></label>
      <label>First forecast month<input type="month" name="cutoff" defaultValue={currentMonth} min="1903-01" max={currentMonth} required /></label>
      <label>Months ahead<select name="horizon" defaultValue="3">{[1, 2, 3].map(value => <option key={value}>{value}</option>)}</select></label>
      <FormMessage error={error} />
      <button type="submit" className="primary" disabled={pending}>Generate forecast</button>
    </form>}
    <ResourceState resource={resource} reload={reload} label="forecast history" />
    {resource.state === 'ready' && resource.data.items.length > 0 && <section>
      <label className="forecast-history">Saved forecast
        <select value={resource.data.items.some(item => item.id === selected) ? selected : ''}
          onChange={event => setSelected(event.target.value)}>
          <option value="">Choose a forecast</option>
          {resource.data.items.map(item => <option key={item.id} value={item.id}>
            {month(item.cutoff)} · {item.currency} · {item.categoryName ?? 'Monthly spending'}
          </option>)}
        </select>
      </label>
      <div className="ledger-pagination">
        <button disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
        <button disabled={!resource.data.hasMore} onClick={() => setPage(page + 1)}>Next</button>
      </div>
    </section>}
    {selected && <ForecastDetail key={selected} id={selected} />}
  </section>
}
