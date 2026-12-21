import { useCallback, useState, type FormEvent, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { displayMoney } from '../analytics/api'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { ledger, today } from '../finance/api'
import { ResourceState, useResource } from '../finance/resource'
import { alertLabel, cadences, change, getBudgets, getGoals, getSubscriptions, list, save,
  type Budget, type Contribution, type Goal, type Subscription } from './api'
import './styles.css'

type Editor<T> = T | 'new' | null

function DataForm({ children, submit, label }: {
  children: ReactNode; submit: (field: (name: string) => string) => Promise<void>; label: string
}) {
  const { pending, error, run } = useAction()
  function handle(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    void run(() => submit(field), true)
  }
  return <form className="ledger-form planning-form" onSubmit={handle}>
    {children}<FormMessage error={error} />
    <button type="submit" className="primary" disabled={pending}>{label}</button>
  </form>
}

function RemoveAction({ label, remove }: { label: string; remove: () => Promise<void> }) {
  const { pending, error, run } = useAction()
  return <><button type="button" className="danger" disabled={pending} onClick={() => {
    if (window.confirm(`${label}?`)) void run(remove, true)
  }}>{label}</button><FormMessage error={error} /></>
}

function Progress({ label, value }: { label: string; value: string }) {
  return <progress aria-label={label} max={100} value={Math.min(100, Number(value))} />
}

export function BudgetsPage() {
  const { resource, reload } = useResource(getBudgets)
  const categories = useResource(ledger.categories)
  const [editor, setEditor] = useState<Editor<Budget>>(null)
  const [month, setMonth] = useState(today().slice(0, 7))
  const record = editor === 'new' ? undefined : editor ?? undefined
  const items = resource.state === 'ready' ? resource.data : []
  const visible = items.filter(row => !month || row.month === month)
  const options = categories.resource.state === 'ready' ? categories.resource.data : []
  return <section className="planning-page">
    <div className="page-heading"><div><h1>Budgets</h1><p>Track monthly expense limits against your ledger.</p></div>
      <button className="primary" onClick={() => setEditor(editor ? null : 'new')}>{editor ? 'Close editor' : 'Add budget'}</button>
    </div>
    <label className="planning-filter">Budget month<input type="month" value={month} onChange={event => setMonth(event.target.value)} /></label>
    {editor && <section className="ledger-card"><h2>{record ? 'Edit budget' : 'New budget'}</h2>
      <DataForm key={record?.id ?? 'new'} label="Save budget" submit={async field => {
        await save('/budgets', { month: field('month'), currency: field('currency').toUpperCase(),
          categoryId: field('category') || null, amount: field('amount'), threshold: Number(field('threshold')) }, record)
        setMonth(field('month')); setEditor(null); reload()
      }}>
        <label>Month<input type="month" name="month" defaultValue={record?.month ?? (month || today().slice(0, 7))} required /></label>
        <label>Currency<input name="currency" defaultValue={record?.currency ?? 'INR'} pattern="[A-Za-z]{3}" maxLength={3} required /></label>
        <label>Budget category<select name="category" defaultValue={record?.categoryId ?? ''}>
          <option value="">All expenses</option>
          {options.filter(option => option.scope !== 'INCOME' && (!option.archived || option.id === record?.categoryId))
            .map(option => <option key={option.id} value={option.id}>{option.name}</option>)}
        </select></label>
        <label>Spending limit<input name="amount" inputMode="decimal" defaultValue={record?.amount} required /></label>
        <label>Alert threshold (%)<input name="threshold" type="number" min="1" max="100" defaultValue={record?.threshold ?? 80} required /></label>
      </DataForm>
    </section>}
    <ResourceState resource={resource} reload={reload} label="budgets" />
    {resource.state === 'ready' && (!visible.length ? <p className="ledger-empty">No budgets in this month.</p> :
      <div className="ledger-grid">{visible.map(item => <article className="ledger-card planning-card" key={item.id}>
        <header><h2>{item.category ?? 'All expenses'}</h2><span className="badge">{alertLabel[item.alert]}</span></header>
        <p>{item.month} · {item.currency}</p>
        <strong>Spent {displayMoney(item.currency, item.spent)} of {displayMoney(item.currency, item.amount)}</strong>
        <Progress label="Budget utilization" value={item.utilization} />
        <p>{item.utilization}% used · {displayMoney(item.currency, item.remaining)} remaining</p>
        <p>Previous month {displayMoney(item.currency, item.previousSpending)} · Change {displayMoney(item.currency, item.spendingChange)}</p>
        {item.alert === 'OVERSPENT' && <p role="status">Review the expenses in this budget before adding more spending.</p>}
        {item.alert === 'THRESHOLD' && <p role="status">You’ve reached the {item.threshold}% threshold for this budget.</p>}
        <div className="ledger-actions"><button onClick={() => setEditor(item)}>Edit budget</button>
          <RemoveAction label="Delete budget" remove={async () => {
            await change(`/budgets/${item.id}`, 'DELETE', item.revision); reload()
          }} /></div>
      </article>)}</div>)}
  </section>
}

function GoalAllocations({ goal, updated }: { goal: Goal; updated: () => void }) {
  const load = useCallback(() => list<Contribution>(`/savings-goals/${goal.id}/contributions`), [goal.id])
  const { resource, reload } = useResource(load)
  const [incomeCursor, setIncomeCursor] = useState('')
  const loadIncome = useCallback(() => ledger.transactions(new URLSearchParams({
    direction: 'INCOME', limit: '25', ...(incomeCursor ? { cursor: incomeCursor } : {}),
  }).toString()), [incomeCursor])
  const income = useResource(loadIncome)
  return <div className="planning-allocations">
    <DataForm label="Allocate income" submit={async field => {
      await change(`/savings-goals/${goal.id}/contributions`, 'POST', goal.revision,
        { amount: field('amount'), transactionId: field('transactionId') })
      updated()
    }}>
      <label>Income transaction<select name="transactionId" defaultValue="" required>
        <option value="">Choose recorded income</option>
        {income.resource.state === 'ready' && income.resource.data.items.filter(item => item.currency === goal.currency)
          .map(item => <option key={item.id} value={item.id}>{item.merchant} · {item.postedOn} · {item.amount}</option>)}
      </select></label>
      <label>Allocation amount<input name="amount" inputMode="decimal" required /></label>
    </DataForm>
    <ResourceState {...income} label="income transactions" />
    {incomeCursor && <button onClick={() => setIncomeCursor('')}>Latest income</button>}
    {income.resource.state === 'ready' && income.resource.data.nextCursor &&
      <button onClick={() => setIncomeCursor(income.resource.state === 'ready' ? income.resource.data.nextCursor ?? '' : '')}>Older income</button>}
    <ResourceState resource={resource} reload={reload} label="allocations" />
    {resource.state === 'ready' && <ul className="planning-list">{resource.data.map(item => <li key={item.id}>
      <span>{item.merchant} · {item.postedOn}<small>{displayMoney(goal.currency, item.effective)} counted of {displayMoney(goal.currency, item.amount)}</small></span>
      <RemoveAction label="Remove allocation" remove={async () => {
        await change(`/savings-goals/${goal.id}/contributions/${item.id}`, 'DELETE', goal.revision); updated()
      }} />
    </li>)}</ul>}
  </div>
}

export function GoalsPage() {
  const { resource, reload } = useResource(getGoals)
  const [editor, setEditor] = useState<Editor<Goal>>(null)
  const [allocation, setAllocation] = useState('')
  const record = editor === 'new' ? undefined : editor ?? undefined
  return <section className="planning-page">
    <div className="page-heading"><div><h1>Savings goals</h1><p>Allocate recorded income to goals and track progress.</p></div>
      <button className="primary" onClick={() => setEditor(editor ? null : 'new')}>{editor ? 'Close editor' : 'Add savings goal'}</button></div>
    {editor && <section className="ledger-card"><h2>{record ? 'Edit goal' : 'New goal'}</h2>
      <DataForm key={record?.id ?? 'new'} label="Save goal" submit={async field => {
        await save('/savings-goals', { name: field('name'), currency: field('currency').toUpperCase(),
          target: field('target'), targetOn: field('targetOn') }, record)
        setEditor(null); reload()
      }}>
        <label>Goal name<input name="name" defaultValue={record?.name} maxLength={100} required /></label>
        <label>Currency<input name="currency" defaultValue={record?.currency ?? 'INR'} readOnly={!!record}
          pattern="[A-Za-z]{3}" maxLength={3} required /></label>
        <label>Target amount<input name="target" defaultValue={record?.target} inputMode="decimal" required /></label>
        <label>Target date<input type="date" name="targetOn" defaultValue={record?.targetOn ?? today()} required /></label>
      </DataForm>
    </section>}
    <ResourceState resource={resource} reload={reload} label="savings goals" />
    {resource.state === 'ready' && (!resource.data.length ? <p className="ledger-empty">No savings goals yet.</p> :
      <div className="ledger-grid">{resource.data.map(goal => <article className="ledger-card planning-card" key={goal.id}>
        <h2>{goal.name}</h2><p>Target date {goal.targetOn}</p>
        <strong>Saved {displayMoney(goal.currency, goal.saved)} of {displayMoney(goal.currency, goal.target)}</strong>
        <Progress label="Savings progress" value={goal.progress} />
        <p>{goal.progress}% funded · {displayMoney(goal.currency, goal.remaining)} remaining</p>
        <div className="ledger-actions"><button onClick={() => setAllocation(allocation === goal.id ? '' : goal.id)}>
          {allocation === goal.id ? 'Close allocations' : 'Manage allocations'}</button>
          <button onClick={() => setEditor(goal)}>Edit goal</button><RemoveAction label="Delete goal" remove={async () => {
            await change(`/savings-goals/${goal.id}`, 'DELETE', goal.revision); reload()
          }} /></div>
        {allocation === goal.id && <GoalAllocations goal={goal} updated={reload} />}
      </article>)}</div>)}
  </section>
}

export function SubscriptionsPage() {
  const { resource, reload } = useResource(getSubscriptions)
  const [selected, setSelected] = useState<Subscription['state']>('CANDIDATE')
  const [editing, setEditing] = useState<string>()
  const items = resource.state === 'ready' ? resource.data.filter(item => item.state === selected) : []
  return <section className="planning-page">
    <div className="page-heading"><div><h1>Recurring payments</h1><p>Review payment patterns and confirm the recurring expenses you recognize.</p></div></div>
    <div className="ledger-actions">{(['CANDIDATE', 'CONFIRMED', 'DISMISSED'] as const).map(state =>
      <button key={state} aria-pressed={selected === state} onClick={() => { setSelected(state); setEditing(undefined) }}>
        {state === 'CANDIDATE' ? 'Candidates' : state === 'CONFIRMED' ? 'Confirmed' : 'Dismissed'}</button>)}</div>
    <ResourceState resource={resource} reload={reload} label="recurring payments" />
    {resource.state === 'ready' && (!items.length ? <p className="ledger-empty">No {selected.toLowerCase()} payments.</p> :
      <div className="ledger-grid">{items.map(item => <article className="ledger-card planning-card" key={item.id}>
        <header><h2>{item.name}</h2><span className="badge">{item.state.toLowerCase()}</span></header>
        <p>{item.cadence.toLowerCase()} · Estimated payment {displayMoney(item.currency, item.amount)}</p>
        <strong>Next estimate {item.nextPayment}</strong>
        <p>{displayMoney(item.currency, item.monthlyCost)} per month · {displayMoney(item.currency, item.annualCost)} per year</p>
        {item.reminder !== 'NONE' && <p role="status">{item.reminder === 'OVERDUE' ? 'Estimated payment overdue' : 'Estimated payment due soon'}</p>}
        <details><summary>Payment history</summary>
          {item.history.length ? <ul className="planning-list">{item.history.map(row => <li key={row.transactionId}>
            <span>{row.date}</span><strong>{displayMoney(item.currency, row.amount)}</strong>
          </li>)}</ul> : <p>No active payments in the lookback window.</p>}</details>
        {editing === item.id ? <DataForm label="Save review" submit={async field => {
          const state = field('state') as 'CONFIRMED' | 'DISMISSED'
          await save('/subscriptions', { name: field('name'), state, cadence: field('cadence'),
            amount: field('amount'), nextDue: field('due') || null, reminderDays: Number(field('reminder')) }, item)
          setSelected(state); setEditing(undefined); reload()
        }}>
          <label>Payment name<input name="name" defaultValue={item.name} required maxLength={160} /></label>
          <label>Review decision<select name="state" defaultValue={item.state === 'DISMISSED' ? 'DISMISSED' : 'CONFIRMED'}>
            <option value="CONFIRMED">Confirm recurring payment</option><option value="DISMISSED">Dismiss pattern</option>
          </select></label>
          <label>Cadence<select name="cadence" defaultValue={item.cadence}>{cadences.map(choice =>
            <option key={choice} value={choice}>{choice.toLowerCase()}</option>)}</select></label>
          <label>Payment amount<input name="amount" inputMode="decimal" defaultValue={item.amount} required /></label>
          <label>Override next date<input name="due" type="date" defaultValue={item.nextDueOverride ?? ''} /></label>
          <label>Remind ahead (days)<input name="reminder" type="number" min="0" max="30" defaultValue={item.reminderDays} required /></label>
        </DataForm> : <button onClick={() => setEditing(item.id)}>Review payment</button>}
      </article>)}</div>)}
  </section>
}

export function PlanningOverview({ month, currency }: { month: string; currency: string }) {
  const loadBudgets = useCallback(() => list<Budget>(`/budgets?month=${encodeURIComponent(month)}`), [month])
  const budgets = useResource(loadBudgets)
  const subscriptions = useResource(getSubscriptions)
  return <div className="analytics-grid analytics-two">
    <section className="analytics-panel">
      <div className="analytics-panel-header"><div><h2>Budget progress</h2><p>Monthly totals across accounts · {month}</p></div><Link to="/budgets">Open budgets</Link></div>
      <ResourceState {...budgets} label="budget progress" />
      {budgets.resource.state === 'ready' && (() => {
        const items = budgets.resource.data.filter(item => item.currency === currency)
        return items.length ? <ul className="analytics-lines">{items.map(item => <li key={item.id}><span>{item.category ?? 'All expenses'}</span>
          <strong>{item.utilization}% · {alertLabel[item.alert]}</strong></li>)}</ul> : <p>No budgets for this month and currency.</p>
      })()}
    </section>
    <section className="analytics-panel">
      <div className="analytics-panel-header"><div><h2>Upcoming recurring payments</h2><p>Confirmed payments due within 30 days</p></div>
        <Link to="/subscriptions">Open recurring payments</Link></div>
      <ResourceState {...subscriptions} label="recurring payments" />
      {subscriptions.resource.state === 'ready' && (() => {
        const current = today()
        const end = new Date(`${current}T00:00:00Z`)
        end.setUTCDate(end.getUTCDate() + 30)
        const latest = end.toISOString().slice(0, 10)
        const items = subscriptions.resource.data.filter(item => item.state === 'CONFIRMED' && item.currency === currency &&
          item.nextPayment >= current && item.nextPayment <= latest).slice(0, 5)
        return items.length ? <ul className="analytics-lines">{items.map(item => <li key={item.id}><span>{item.name} · {item.nextPayment}</span>
          <strong>{displayMoney(currency, item.amount)}</strong></li>)}</ul> : <p>No confirmed payments due in the next 30 days.</p>
      })()}
    </section>
  </div>
}
