import { useCallback, useRef, useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { ArrowDownLeft, ArrowUpRight, Download, Plus } from 'lucide-react'
import { ApiError, downloadExport } from '../auth/api'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { directions, ledger, today, type Account, type Category, type Direction, type Transaction, type TransactionInput } from './api'
import { ResourceState, useResource } from './resource'

type Filters = {
  search?: string
  accountId?: string
  categoryId?: string
  direction?: string
  from?: string
  to?: string
  sort?: string
  limit?: string
  includeDeleted?: string
}

function TransactionForm({ record, accounts, categories, selectedAccount, saved, cancel }: {
  record?: Transaction
  accounts: Account[]
  categories: Category[]
  selectedAccount?: string
  saved: () => void
  cancel: () => void
}) {
  const [direction, setDirection] = useState<Direction>(record?.direction ?? 'EXPENSE')
  const [categoryId, setCategoryId] = useState(record?.categoryId ?? '')
  const [duplicate, setDuplicate] = useState(false)
  const retry = useRef<{ payload: string; key: string }>(null)
  const { pending, error, run } = useAction()
  const selectableAccounts = accounts.filter(account => !account.archived || account.id === record?.accountId)
  const selectableCategories = categories.filter(category =>
    (!category.archived || category.id === record?.categoryId) && (category.scope === 'BOTH' || category.scope === direction))

  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    const value: TransactionInput = {
      accountId: field('accountId'),
      categoryId: categoryId || null,
      postedOn: field('postedOn'),
      direction,
      amount: field('amount').trim(),
      merchant: field('merchant'),
      sourceRef: field('sourceRef').trim() || null,
      allowDuplicate: field('allowDuplicate') === 'on',
    }
    void run(async () => {
      try {
        if (record) await ledger.editTransaction(record, value)
        else {
          const payload = JSON.stringify(value)
          if (retry.current?.payload !== payload) retry.current = { payload, key: crypto.randomUUID() }
          await ledger.createTransaction(value, retry.current.key)
        }
        saved()
      } catch (failure) {
        if (failure instanceof ApiError && failure.code === 'POSSIBLE_DUPLICATE') setDuplicate(true)
        throw failure
      }
    }, true)
  }

  return <div className="ledger-card ledger-form-panel">
    <h2>{record ? 'Edit transaction' : 'New transaction'}</h2>
    <form className="ledger-form" onSubmit={submit}>
      <label>Account<select name="accountId" required defaultValue={record?.accountId ??
        (selectableAccounts.some(account => account.id === selectedAccount) ? selectedAccount : '')}>
        <option value="">Choose an account</option>
        {selectableAccounts.map(account => <option key={account.id} value={account.id}>
          {account.name} · {account.currency}{account.archived ? ' (archived)' : ''}
        </option>)}
      </select></label>
      <label>Merchant or description<input name="merchant" required maxLength={160} defaultValue={record?.merchant} /></label>
      <label>Direction<select value={direction} onChange={event => {
        setDirection(event.target.value as Direction)
        setCategoryId('')
      }}>
        {directions.map(value => <option key={value} value={value}>{value.toLowerCase()}</option>)}
      </select></label>
      <label>Amount<input name="amount" inputMode="decimal" required maxLength={20} defaultValue={record?.amount} /></label>
      <label>Posting date<input name="postedOn" type="date" required defaultValue={record?.postedOn ?? today()} /></label>
      <label>Category<select value={categoryId} onChange={event => setCategoryId(event.target.value)}>
        <option value="">Uncategorized</option>
        {selectableCategories.map(category => <option key={category.id} value={category.id}>{category.name}</option>)}
      </select></label>
      <label>Source reference <small>Optional</small><input name="sourceRef" maxLength={120} defaultValue={record?.sourceRef ?? ''} /></label>
      {duplicate && <label className="ledger-check">
        <input type="checkbox" name="allowDuplicate" /> Save this as a separate matching transaction
      </label>}
      <FormMessage error={error} />
      <div className="ledger-actions">
        <button className="primary" disabled={pending}>{record ? 'Save transaction' : 'Create transaction'}</button>
        <button type="button" onClick={cancel} disabled={pending}>Cancel</button>
      </div>
    </form>
  </div>
}

function FiltersForm({ current, accounts, categories, apply }: {
  current: Filters
  accounts: Account[]
  categories: Category[]
  apply: (filters: Filters) => void
}) {
  const [accountId, setAccountId] = useState(current.accountId ?? '')

  function submit(event: FormEvent<HTMLFormElement>) {
    const field = submitted(event)
    const sort = field('sort')
    apply({
      search: field('search').trim(), accountId, categoryId: field('categoryId'), direction: field('direction'),
      from: field('from'), to: field('to'), sort: !accountId && (sort === 'highest' || sort === 'lowest') ? 'newest' : sort,
      limit: field('limit'), includeDeleted: field('includeDeleted') === 'on' ? 'true' : '',
    })
  }

  return <form className="ledger-card ledger-form ledger-filters" aria-label="Filter transactions" onSubmit={submit}>
    <label>Search<input name="search" type="search" placeholder="Merchant, account or category" maxLength={120} defaultValue={current.search} /></label>
    <label>Filter account<select value={accountId} onChange={event => setAccountId(event.target.value)}>
      <option value="">All accounts</option>
      {accounts.map(account => <option key={account.id} value={account.id}>{account.name}</option>)}
    </select></label>
    <label>Filter category<select name="categoryId" defaultValue={current.categoryId}>
      <option value="">All categories</option>
      {categories.map(category => <option key={category.id} value={category.id}>{category.name}</option>)}
    </select></label>
    <label>Filter direction<select name="direction" defaultValue={current.direction}>
      <option value="">All directions</option>
      {directions.map(direction => <option key={direction} value={direction}>{direction.toLowerCase()}</option>)}
    </select></label>
    <label>From date<input name="from" type="date" defaultValue={current.from} /></label>
    <label>Before date<input name="to" type="date" defaultValue={current.to} /></label>
    <label>Sort by<select name="sort" defaultValue={current.sort ?? 'newest'}>
      <option value="newest">Newest first</option><option value="oldest">Oldest first</option>
      <option value="highest" disabled={!accountId}>Highest amount</option>
      <option value="lowest" disabled={!accountId}>Lowest amount</option>
    </select></label>
    <label>Rows per page<select name="limit" defaultValue={current.limit ?? '25'}>
      <option value="10">10</option><option value="25">25</option><option value="50">50</option>
    </select></label>
    <label className="ledger-check"><input type="checkbox" name="includeDeleted"
      defaultChecked={current.includeDeleted === 'true'} /> Include deleted</label>
    <button type="submit">Apply filters</button>
  </form>
}

function TransactionHistory({ record, close }: { record: Transaction; close: () => void }) {
  const [before, setBefore] = useState<number>()
  const load = useCallback(() => ledger.history(record.id, before), [record.id, before])
  const { resource, reload } = useResource(load)
  return <section className="ledger-card ledger-form-panel">
    <div className="ledger-card-heading"><div><h2>Transaction history</h2><p>{record.merchant}</p></div>
      <button onClick={close}>Close history</button></div>
    <ResourceState resource={resource} reload={reload} label="history" />
    {resource.state === 'ready' && <>
      <ul className="history-list">{resource.data.map(entry => <li key={entry.revision}>
        <div><strong>{entry.action.toLowerCase()} · Revision {entry.revision}</strong>
          <small>{new Date(entry.occurredAt).toLocaleString()}</small></div>
        <div>{entry.transaction.currency} {entry.transaction.amount}
          <small>{entry.transaction.merchant} · {entry.transaction.postedOn}</small>
          <small>{entry.transaction.accountName} · {entry.transaction.categoryName ?? 'Uncategorized'}</small>
          {entry.transaction.sourceRef && <small>Reference {entry.transaction.sourceRef}</small>}
        </div>
      </li>)}</ul>
      {before !== undefined && <button onClick={() => setBefore(undefined)}>Latest changes</button>}
      {resource.data.length === 25 && resource.data.at(-1)!.revision > 0 && <button
        onClick={() => setBefore(resource.data.at(-1)!.revision)}>Older changes</button>}
    </>}
  </section>
}

export function TransactionsPage() {
  const [searchParams] = useSearchParams()
  const [filters, setFilters] = useState<Filters>(() => ({ accountId: searchParams.get('accountId') ?? '' }))
  const [cursors, setCursors] = useState<string[]>([])
  const [editor, setEditor] = useState<Transaction | 'new' | null>(null)
  const [history, setHistory] = useState<Transaction | null>(null)
  const [notice, setNotice] = useState('')
  const [filterFormKey, setFilterFormKey] = useState(0)
  const { pending, error, run } = useAction()
  const accountOptions = useResource(ledger.accounts)
  const categoryOptions = useResource(ledger.categories)
  const accounts = accountOptions.resource.state === 'ready' ? accountOptions.resource.data : []
  const categories = categoryOptions.resource.state === 'ready' ? categoryOptions.resource.data : []
  const load = useCallback(() => {
    const params = new URLSearchParams()
    for (const [key, value] of Object.entries(filters)) if (value) params.set(key, value)
    const cursor = cursors.at(-1)
    if (cursor) params.set('cursor', cursor)
    return ledger.transactions(params.toString())
  }, [filters, cursors])
  const { resource, reload } = useResource(load)

  function refreshList(message: string) {
    setEditor(null)
    setHistory(null)
    setNotice(message)
    setCursors([])
    reload()
  }

  function remove(record: Transaction) {
    if (window.confirm(`Delete the transaction for ${record.merchant}? Its history will remain available.`)) {
      void run(async () => {
        await ledger.deleteTransaction(record)
        refreshList('Transaction deleted.')
      }, true)
    }
  }

  return <section>
    <div className="page-heading">
      <div><h1>Transactions</h1><p>Record income and expenses across your accounts.</p></div>
      <div className="ledger-actions">
        <button onClick={() => void run(downloadExport, true)} disabled={pending}><Download size={16} aria-hidden="true" /> Export data</button>
        <button className="primary" disabled={!accounts.some(account => !account.archived)}
          onClick={() => { setEditor('new'); setNotice('') }}><Plus size={16} aria-hidden="true" /> Add transaction</button>
      </div>
    </div>
    <ResourceState {...accountOptions} label="account choices" />
    <ResourceState {...categoryOptions} label="category choices" />
    {accountOptions.resource.state === 'ready' && !accounts.some(account => !account.archived) &&
      <p className="ledger-empty"><Link to="/accounts">Create an active account</Link> to add a transaction.</p>}
    {editor && <TransactionForm key={editor === 'new' ? 'new' : `${editor.id}-${editor.revision}`}
      record={editor === 'new' ? undefined : editor} accounts={accounts} categories={categories}
      selectedAccount={filters.accountId} saved={() => refreshList('Transaction saved.')} cancel={() => setEditor(null)} />}
    <FiltersForm key={filterFormKey} current={filters} accounts={accounts} categories={categories} apply={next => {
      setCursors([]); setFilters(next)
    }} />
    <div className="ledger-list-heading">
      <h2>Transaction activity</h2>
      <button onClick={() => { setCursors([]); setFilters({}); setFilterFormKey(old => old + 1) }}>Clear filters</button>
    </div>
    <FormMessage error={error} success={notice} />
    <ResourceState resource={resource} reload={reload} label="transactions" />
    {resource.state === 'ready' && (resource.data.items.length === 0
      ? <p className="ledger-empty">No transactions match these filters.</p>
      : <div className="ledger-card table-frame" role="region" aria-label="Transactions table" tabIndex={0}>
        <table aria-label="Transactions"><thead><tr>
          <th scope="col">Description</th><th scope="col">Account</th><th scope="col">Posted</th>
          <th scope="col">Amount</th><th scope="col">Actions</th>
        </tr></thead><tbody>
          {resource.data.items.map(record => <tr key={record.id}>
            <td><strong>{record.merchant}</strong><small>{record.categoryName ?? 'Uncategorized'}{record.deleted ? ' · Deleted' : ''}</small></td>
            <td>{record.accountName}</td><td><time dateTime={record.postedOn}>{record.postedOn}</time></td>
            <td><span className="entry-amount">
              {record.direction === 'INCOME' ? <ArrowDownLeft size={16} aria-hidden="true" /> : <ArrowUpRight size={16} aria-hidden="true" />}
              <span><small>{record.direction.toLowerCase()}</small>{record.currency} {record.amount}</span>
            </span></td>
            <td><div className="ledger-actions">
              {!record.deleted && <>
                <button onClick={() => { setEditor(record); setNotice('') }} aria-label={`Edit ${record.merchant}`}>Edit</button>
                <button disabled={pending} onClick={() => remove(record)} aria-label={`Delete ${record.merchant}`}>Delete</button>
              </>}
              <button onClick={() => setHistory(record)} aria-label={`History for ${record.merchant}`}>History</button>
            </div></td>
          </tr>)}
        </tbody></table>
      </div>)}
    {resource.state === 'ready' && (cursors.length > 0 || resource.data.nextCursor) && <nav className="ledger-pagination" aria-label="Transaction pages">
      <button disabled={!cursors.length} onClick={() => setCursors(old => old.slice(0, -1))}>Previous page</button>
      <span>Page {cursors.length + 1}</span>
      <button disabled={!resource.data.nextCursor} onClick={() => {
        const next = resource.data.nextCursor
        if (next) setCursors(old => [...old, next])
      }}>Next page</button>
    </nav>}
    {history && <TransactionHistory key={history.id} record={history} close={() => setHistory(null)} />}
  </section>
}
