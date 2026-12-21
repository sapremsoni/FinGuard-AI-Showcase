import { useCallback, useState, type FormEvent } from 'react'
import { Activity, ArrowDownLeft, ArrowUpRight, Coins, Wallet } from 'lucide-react'
import { Link } from 'react-router-dom'
import { ResourceState, useResource } from '../finance/resource'
import {
  daysInRange, displayMoney, fetchAnalytics, periodPreset, type AnalyticsFilters, type Dashboard, type Spending, type Summary,
} from './api'
import { CashFlow, CategoryChart } from './charts'
import { PlanningOverview } from '../planning/pages'
import './styles.css'

const initialFilters = (): AnalyticsFilters => ({ ...periodPreset('current'), accountId: '', currency: '' })

function MetricCards({ summary, currency }: { summary: Summary; currency: string }) {
  return <dl className="analytics-metrics">
    <div className="analytics-metric"><dt><ArrowDownLeft size={17} aria-hidden="true" /> Total income</dt><dd>{displayMoney(currency, summary.income)}</dd></div>
    <div className="analytics-metric"><dt><ArrowUpRight size={17} aria-hidden="true" /> Total expenses</dt><dd>{displayMoney(currency, summary.expenses)}</dd></div>
    <div className="analytics-metric analytics-featured"><dt><Coins size={17} aria-hidden="true" /> Net savings</dt><dd>{displayMoney(currency, summary.netSavings)}</dd></div>
    <div className="analytics-metric"><dt><Activity size={17} aria-hidden="true" /> Transactions</dt><dd>{summary.transactionCount.toLocaleString()}</dd></div>
  </dl>
}

function SpendingComparison({ summary, currency }: { summary: Summary; currency: string }) {
  return <section className="analytics-panel">
    <h2>Spending comparison</h2><p>Previous period of equal length</p>
    <dl className="analytics-snapshot">
      <div><dt>Previous expenses</dt><dd>{displayMoney(currency, summary.previousExpenses)}</dd></div>
      <div><dt>Expense change</dt><dd>{displayMoney(currency, summary.expenseChange)}</dd></div>
      <div><dt>Percent change</dt><dd>{summary.expenseChangePercent === null ? 'No prior expenses' : `${summary.expenseChangePercent}%`}</dd></div>
    </dl>
  </section>
}

const flowLabels = { NO_ACTIVITY: 'No activity', DEFICIT: 'Expenses exceeded income', BALANCED: 'Income covered expenses', SAVING: 'Income exceeded expenses' }

function CashFlowHealth({ summary }: { summary: Summary }) {
  return <section className="analytics-panel">
    <h2>Cash flow health</h2><p>{flowLabels[summary.flowState]}</p>
    <dl className="analytics-snapshot">
      <div><dt>Savings rate</dt><dd>{summary.savingsRate === null ? 'No income in this period' : `${summary.savingsRate}%`}</dd></div>
    </dl>
    <details className="analytics-chart-data"><summary>How it is calculated</summary>
      <p>Net savings equals income minus expenses. Savings rate is net savings divided by income, expressed as a percentage.</p>
    </details>
  </section>
}

function Merchants({ items, currency }: { items: Spending[]; currency: string }) {
  const maximum = Math.max(0, ...items.map(item => Number(item.amount))) || 1
  return <section className="analytics-panel">
    <div className="analytics-panel-header"><div><h2>Spending by merchant</h2><p>Ranked by expense amount</p></div></div>
    {!items.length ? <p className="analytics-empty">No merchant expenses in this period.</p> :
      <ul className="analytics-lines merchant-lines">{items.map(item => <li key={item.key}>
        <div><span>{item.label}</span><strong>{displayMoney(currency, item.amount)}</strong></div>
        <meter value={Number(item.amount)} min={0} max={maximum} aria-hidden="true" />
      </li>)}</ul>}
  </section>
}

function Balances({ balances, through }: { balances: Dashboard['balances']; through: string }) {
  return <section className="analytics-panel">
    <div className="analytics-panel-header"><div><h2>Account balances</h2><p>As of <time dateTime={through}>{through}</time></p></div>
      <Wallet size={20} aria-hidden="true" /></div>
    {!balances.length ? <p className="analytics-empty">No accounts had opened by this date.</p> :
      <ul className="analytics-lines">{balances.map(account => <li key={account.accountId}>
        <Link to={`/transactions?accountId=${account.accountId}`}>{account.name}{account.archived ? ' · Archived' : ''}</Link>
        <strong>{displayMoney(account.currency, account.balance)}</strong>
      </li>)}</ul>}
  </section>
}

function RecentActivity({ rows, currency }: { rows: Dashboard['recent']; currency: string }) {
  return <section className="analytics-panel analytics-recent">
    <div className="analytics-panel-header"><div><h2>Recent transactions</h2><p>Latest posted entries in the selected period</p></div>
      <Link to="/transactions">Open ledger</Link></div>
    {!rows.length ? <p className="analytics-empty">No transactions in this period.</p> :
      <div className="analytics-table" role="region" aria-label="Recent transactions table" tabIndex={0}>
        <table aria-label="Recent transactions"><thead><tr><th>Description</th><th>Account</th><th>Posted</th><th>Amount</th></tr></thead>
          <tbody>{rows.map(row => <tr key={row.id}><th scope="row">{row.merchant}<small>{row.categoryName ?? 'Uncategorized'}</small></th>
            <td>{row.accountName}</td><td><time dateTime={row.postedOn}>{row.postedOn}</time></td>
            <td><small>{row.direction === 'INCOME' ? 'Income' : 'Expense'}</small>{displayMoney(currency, row.amount)}</td></tr>)}</tbody>
        </table>
      </div>}
  </section>
}

export default function DashboardPage() {
  const [filters, setFilters] = useState(initialFilters)
  const [draft, setDraft] = useState(initialFilters)
  const [filterError, setFilterError] = useState('')
  const load = useCallback(() => fetchAnalytics(filters), [filters])
  const { resource, reload } = useResource(load)
  const snapshot = resource.state === 'ready' ? resource.data : undefined
  const accounts = snapshot?.scope.availableAccounts ?? []
  const currencies = [...new Set(accounts.filter(account => !draft.accountId || account.id === draft.accountId)
    .map(account => account.currency))].sort()
  const currentCurrency = draft.currency || (currencies.includes(snapshot?.scope.currency ?? '') ? snapshot?.scope.currency ?? '' : '')

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const days = daysInRange(draft.from, draft.through)
    if (!Number.isFinite(days) || days < 1 || days > 366) {
      setFilterError('Choose a date range from 1 to 366 days.')
      return
    }
    setFilterError('')
    setFilters({ ...draft, currency: currentCurrency })
  }

  function preset(which: 'current' | 'previous') {
    const next = { ...draft, ...periodPreset(which), currency: currentCurrency }
    setFilterError('')
    setDraft(next)
    setFilters(next)
  }

  const currency = snapshot?.scope.currency
  const summary = snapshot?.summary

  return <section className="analytics-page">
    <div className="page-heading analytics-heading">
      <div><h1>Financial overview</h1><p>Track income, expenses, and account balances.</p></div>
      <div className="ledger-actions">
        <button type="button" onClick={() => preset('current')} disabled={resource.state === 'loading'}>This month</button>
        <button type="button" onClick={() => preset('previous')} disabled={resource.state === 'loading'}>Last month</button>
      </div>
    </div>
    <form className="analytics-panel ledger-form analytics-filters" onSubmit={submit} aria-label="Dashboard filters">
      <label>From date<input type="date" value={draft.from} required onChange={event => setDraft({ ...draft, from: event.target.value })} /></label>
      <label>Through date<input type="date" value={draft.through} required onChange={event => setDraft({ ...draft, through: event.target.value })} /></label>
      <label>Account<select value={draft.accountId} onChange={event => setDraft({ ...draft, accountId: event.target.value, currency: '' })}
        disabled={resource.state === 'loading'}>
        <option value="">All accounts</option>
        {accounts.map(account => <option key={account.id} value={account.id}>{account.name}{account.archived ? ' (archived)' : ''}</option>)}
      </select></label>
      <label>Currency<select value={currentCurrency} onChange={event => setDraft({ ...draft, currency: event.target.value })}
        disabled={resource.state === 'loading' || currencies.length < 2}>
        <option value="">Default currency</option>
        {currencies.map(value => <option key={value} value={value}>{value}</option>)}
      </select></label>
      <button className="primary" type="submit" disabled={resource.state === 'loading'}>Apply filters</button>
      {filterError && <p className="form-message error" role="alert">{filterError}</p>}
    </form>
    <ResourceState resource={resource} reload={reload} label="financial overview" />
    {snapshot && !summary && <section className="analytics-panel analytics-empty">
      <h2>Start with an account</h2><p>Your dashboard uses the transactions you record or import.</p>
      <Link to="/accounts">Add a financial account</Link>
    </section>}
    {snapshot && currency && summary && <>
      <MetricCards summary={summary} currency={currency} />
      <div className="analytics-grid">
        <CashFlow months={snapshot.trends} currency={currency} />
        <CategoryChart items={snapshot.categories} currency={currency} />
      </div>
      <div className="analytics-grid analytics-two">
        <SpendingComparison summary={summary} currency={currency} />
        <CashFlowHealth summary={summary} />
        <Merchants items={snapshot.merchants} currency={currency} />
        <Balances balances={snapshot.balances} through={filters.through} />
      </div>
      <PlanningOverview month={filters.through.slice(0, 7)} currency={currency} />
      <RecentActivity rows={snapshot.recent} currency={currency} />
    </>}
  </section>
}
