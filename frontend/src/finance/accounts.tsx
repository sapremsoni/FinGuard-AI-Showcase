import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { Archive, Plus, Wallet } from 'lucide-react'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { accountTypes, ledger, today, type Account, type AccountType, type Category, type Scope, scopes } from './api'
import { ResourceState, useResource } from './resource'

function AccountForm({ account, saved }: { account?: Account; saved: () => void }) {
  const { pending, error, run } = useAction()

  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    const body = { name: field('name'), type: field('type') as AccountType }
    void run(async () => {
      if (account) await ledger.editAccount(account, body)
      else await ledger.createAccount({
        ...body, currency: field('currency').toUpperCase(), openingDate: field('openingDate'),
        openingAmount: field('openingAmount').trim(),
      })
      saved()
    }, true)
  }

  return <form className="ledger-form" aria-label={account ? 'Edit account' : 'New account'} onSubmit={submit}>
    <label>Account name<input name="name" required maxLength={100} defaultValue={account?.name} /></label>
    <label>Account type<select name="type" defaultValue={account?.type ?? 'CHECKING'}>
      {accountTypes.map(type => <option key={type} value={type}>{type.toLowerCase()}</option>)}
    </select></label>
    {!account && <>
      <label>Currency code<input name="currency" required minLength={3} maxLength={3} pattern="[A-Za-z]{3}" defaultValue="INR" /></label>
      <label>Opening amount<input name="openingAmount" required inputMode="decimal" maxLength={21} defaultValue="0" /></label>
      <label>Opening date<input name="openingDate" type="date" required defaultValue={today()} /></label>
    </>}
    <FormMessage error={error} />
    <button className="primary" disabled={pending}>{account ? 'Save account' : 'Create account'}</button>
  </form>
}

function AccountCard({ account, reload }: { account: Account; reload: () => void }) {
  const [editing, setEditing] = useState(false)
  const { pending, error, run } = useAction()

  return <article className="ledger-card">
    <div className="ledger-card-heading">
      <span className="service-icon"><Wallet size={20} aria-hidden="true" /></span>
      <div><h2>{account.name}</h2><p>{account.type.toLowerCase()} · {account.currency}</p></div>
      {account.archived && <span className="badge">Archived</span>}
    </div>
    <div className="ledger-balance"><span>Balance</span><strong>{account.currency} {account.balance}</strong>
      <small>Opened {account.openingDate} with {account.currency} {account.openingAmount}</small>
    </div>
    <dl className="ledger-totals">
      <div><dt>Income</dt><dd>{account.totalIncome}</dd></div>
      <div><dt>Expenses</dt><dd>{account.totalExpense}</dd></div>
      <div><dt>Transactions</dt><dd>{account.transactionCount}</dd></div>
    </dl>
    <div className="ledger-actions">
      <Link to={`/transactions?accountId=${account.id}`}>View transactions</Link>
      {!account.archived && <>
        <button onClick={() => setEditing(value => !value)}>{editing ? 'Cancel edit' : 'Edit account'}</button>
        <button disabled={pending} onClick={() => {
          if (window.confirm(`Archive ${account.name}? Existing transactions will stay available.`)) {
            void run(async () => { await ledger.archiveAccount(account); reload() }, true)
          }
        }}><Archive size={15} aria-hidden="true" /> Archive</button>
      </>}
    </div>
    {editing && <AccountForm key={account.revision} account={account} saved={() => { setEditing(false); reload() }} />}
    <FormMessage error={error} />
  </article>
}

export function AccountsPage() {
  const [adding, setAdding] = useState(false)
  const { resource, reload } = useResource(ledger.accounts)
  return <section>
    <div className="page-heading">
      <div><h1>Financial accounts</h1><p>Balances and recorded activity by account.</p></div>
      <button className="primary" onClick={() => setAdding(value => !value)}>
        <Plus size={16} aria-hidden="true" /> {adding ? 'Cancel' : 'Add account'}
      </button>
    </div>
    {adding && <div className="ledger-card ledger-form-panel"><h2>New account</h2>
      <AccountForm saved={() => { setAdding(false); reload() }} /></div>}
    <ResourceState resource={resource} reload={reload} label="accounts" />
    {resource.state === 'ready' && (!resource.data.length
      ? <p className="ledger-empty">Create an account to start recording transactions.</p>
      : <div className="ledger-grid">{resource.data.map(account =>
        <AccountCard key={account.id} account={account} reload={reload} />)}</div>)}
  </section>
}

function CategoryForm({ category, saved }: { category?: Category; saved: () => void }) {
  const { pending, error, run } = useAction()
  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    const body = { name: field('name'), scope: field('scope') as Scope }
    void run(async () => {
      if (category) await ledger.editCategory(category, body)
      else await ledger.createCategory(body)
      saved()
    }, true)
  }

  return <form className="ledger-form" aria-label={category ? 'Edit category' : 'New category'} onSubmit={submit}>
    <label>Category name<input name="name" required maxLength={100} defaultValue={category?.name} /></label>
    <label>Scope<select name="scope" defaultValue={category?.scope ?? 'BOTH'}>
      {scopes.map(scope => <option key={scope} value={scope}>{scope === 'BOTH' ? 'Income and expense' : scope.toLowerCase()}</option>)}
    </select></label>
    <FormMessage error={error} />
    <button className="primary" disabled={pending}>{category ? 'Save category' : 'Create category'}</button>
  </form>
}

function CategoryRow({ category, reload }: { category: Category; reload: () => void }) {
  const [editing, setEditing] = useState(false)
  const { pending, error, run } = useAction()
  return <li className="category-row">
    <div className="category-title"><strong>{category.name}</strong>
      <small>{category.archived ? 'Archived · ' : ''}{category.scope === 'BOTH' ? 'Income and expense' : category.scope.toLowerCase()}</small></div>
    {!category.archived && <div className="ledger-actions">
      <button onClick={() => setEditing(value => !value)}>{editing ? 'Cancel edit' : 'Edit category'}</button>
      <button disabled={pending} onClick={() => {
        if (window.confirm(`Archive ${category.name}? Existing transactions will keep this category.`)) {
          void run(async () => { await ledger.archiveCategory(category); reload() }, true)
        }
      }}>Archive</button>
    </div>}
    {editing && <CategoryForm key={category.revision} category={category} saved={() => { setEditing(false); reload() }} />}
    <FormMessage error={error} />
  </li>
}

export function CategoriesPage() {
  const [adding, setAdding] = useState(false)
  const { resource, reload } = useResource(ledger.categories)
  return <section>
    <div className="page-heading"><div><h1>Categories</h1><p>Classify income and expenses.</p></div>
      <button className="primary" onClick={() => setAdding(value => !value)}>
        <Plus size={16} aria-hidden="true" /> {adding ? 'Cancel' : 'Add category'}
      </button>
    </div>
    {adding && <div className="ledger-card ledger-form-panel"><h2>New category</h2>
      <CategoryForm saved={() => { setAdding(false); reload() }} /></div>}
    <ResourceState resource={resource} reload={reload} label="categories" />
    {resource.state === 'ready' && (!resource.data.length
      ? <p className="ledger-empty">Create a category to classify transactions.</p>
      : <ul className="ledger-card category-list">{resource.data.map(category =>
        <CategoryRow key={category.id} category={category} reload={reload} />)}</ul>)}
  </section>
}
