import { useCallback, useRef, useState } from 'react'
import { protectedRequest } from '../auth/api'
import { FormMessage, submitted, useAction } from '../auth/forms'
import { ResourceState, useResource } from '../finance/resource'

type Account = { id: string; name: string; currency: string; balance: string }
type Operation = {
  id: string; kind: string; sourceId: string | null; destinationId: string | null
  currency: string; amount: string; scenario: string | null
  status: 'POSTED' | 'DECLINED'; createdAt: string
}
type Overview = { accounts: Account[]; transactions: Operation[]; hasMore: boolean; consistent: boolean }

const options = [
  ['CREDIT', 'Credit'], ['DEBIT', 'Debit'], ['UPI', 'UPI payment'], ['CARD', 'Card payment'],
  ['TRANSFER', 'Account transfer'], ['NORMAL_DEPOSIT', 'Normal deposit'],
  ['NORMAL_PURCHASE', 'Normal card purchase'], ['SUSPICIOUS_SPIKE', 'Suspicious high-value UPI payment'],
  ['SUSPICIOUS_TRANSFER', 'Suspicious high-value transfer'],
] as const

const label = (key: string) => options.find(option => option[0] === key)?.[1] ?? key

export function SimulatorPage() {
  const [page, setPage] = useState(0)
  const [mode, setMode] = useState('CREDIT')
  const [selected, setSelected] = useState('')
  const [message, setMessage] = useState('')
  const retry = useRef<{ signature: string; key: string } | null>(null)
  const action = useAction()
  const load = useCallback(async (): Promise<Overview> =>
    (await protectedRequest(`/virtual?page=${page}`)).json(), [page])
  const { resource, reload } = useResource(load)
  const data = resource.state === 'ready' ? resource.data : null
  const accounts = data?.accounts ?? []
  const accountId = accounts.some(account => account.id === selected) ? selected : accounts[0]?.id
  const source = accounts.find(account => account.id === accountId)
  const destinations = accounts.filter(account => source && account.id !== source.id && account.currency === source.currency)
  const transfer = mode === 'TRANSFER' || mode === 'SUSPICIOUS_TRANSFER'
  const generated = mode.startsWith('NORMAL_') || mode.startsWith('SUSPICIOUS_')

  return <>
    <div className="page-heading"><div>
      <h1>Virtual banking simulator</h1>
      <p>Practice payments and explore transaction scenarios using synthetic funds.</p>
    </div></div>
    <section className="ledger-card ledger-form-panel" aria-labelledby="virtual-accounts">
      <h2 id="virtual-accounts">Virtual accounts</h2>
      <form className="ledger-form" onSubmit={event => {
        const value = submitted(event)
        setMessage('')
        void action.run(async () => {
          await protectedRequest('/virtual/accounts', { method: 'POST', body: {
            name: value('name'), currency: value('currency').trim().toUpperCase(),
          } })
          setMessage('Virtual account created.')
          reload()
        }, true)
      }}>
        <label>Account name<input name="name" required maxLength={80} /></label>
        <label>Currency code<input name="currency" defaultValue="INR" required pattern="[A-Za-z]{3}" maxLength={3} /></label>
        <button disabled={action.pending}>Create virtual account</button>
      </form>
      <ResourceState resource={resource} reload={reload} label="simulation" />
      {data && (accounts.length ? <ul aria-label="Virtual balances">
        {accounts.map(account => <li key={account.id}>{account.name} · {account.currency} {account.balance}</li>)}
      </ul> : <p>Create a virtual account to start.</p>)}
    </section>
    <section className="ledger-card ledger-form-panel" aria-labelledby="virtual-payment">
      <h2 id="virtual-payment">Simulate a transaction</h2>
      <form className="ledger-form" onSubmit={event => {
        const value = submitted(event)
        const body = {
          accountId,
          destinationId: transfer ? value('destination') : undefined,
          ...(generated ? { scenario: mode } : { kind: mode, amount: value('amount').trim() }),
        }
        setMessage('')
        void action.run(async () => {
          const signature = JSON.stringify(body)
          if (retry.current?.signature !== signature) retry.current = { signature, key: crypto.randomUUID() }
          const operation: Operation = await (await protectedRequest('/virtual/transactions', {
            method: 'POST', body, headers: { 'Idempotency-Key': retry.current.key },
          })).json()
          retry.current = null
          setMessage(operation.status === 'POSTED' ? 'Simulation posted.' : 'Simulation declined because of insufficient funds.')
          setPage(0)
          reload()
        }, true)
      }}>
        <label>Transaction type<select value={mode} onChange={event => setMode(event.target.value)}>
          <optgroup label="Manual transactions">{options.slice(0, 5).map(([key, name]) =>
            <option key={key} value={key}>{name}</option>)}</optgroup>
          <optgroup label="Generated scenarios">{options.slice(5).map(([key, name]) =>
            <option key={key} value={key}>{name}</option>)}</optgroup>
        </select></label>
        <label>Virtual account<select value={accountId ?? ''} onChange={event => setSelected(event.target.value)} required>
          {!accounts.length && <option value="">Choose an account</option>}
          {accounts.map(account => <option key={account.id} value={account.id}>{account.name} ({account.currency})</option>)}
        </select></label>
        {transfer && <label>Destination account<select key={accountId} name="destination" required defaultValue="">
          <option value="">Choose a same-currency account</option>
          {destinations.map(account => <option key={account.id} value={account.id}>{account.name}</option>)}
        </select></label>}
        {!generated && <label>Amount<input name="amount" inputMode="decimal" maxLength={20} required /></label>}
        <button disabled={action.pending || !accountId || (transfer && !destinations.length)}>Run simulation</button>
      </form>
      <FormMessage error={action.error} success={message} />
    </section>
    <section className="ledger-card ledger-form-panel" aria-labelledby="virtual-history">
      <h2 id="virtual-history">Simulation history</h2>
      {data && <>
        <p role={data.consistent ? undefined : 'alert'}>{data.consistent ? 'Ledger checks passed' : 'Ledger consistency check failed'}</p>
        {data.transactions.length ? <div className="table-frame" role="region" aria-label="Simulated transactions table" tabIndex={0}><table>
          <thead><tr><th>Time</th><th>Transaction</th><th>From</th><th>To</th><th>Amount</th><th>Status</th></tr></thead>
          <tbody>{data.transactions.map(operation => <tr key={operation.id}>
            <td><time dateTime={operation.createdAt}>{new Date(operation.createdAt).toLocaleString()}</time></td>
            <td>{label(operation.scenario ?? operation.kind)}</td>
            <td>{accounts.find(account => account.id === operation.sourceId)?.name ?? 'Synthetic clearing'}</td>
            <td>{accounts.find(account => account.id === operation.destinationId)?.name ?? 'Synthetic clearing'}</td>
            <td>{operation.currency} {operation.amount}</td>
            <td>{operation.status === 'POSTED' ? 'Posted' : 'Declined · Insufficient funds'}</td>
          </tr>)}</tbody>
        </table></div> : <p className="ledger-empty">No transactions on this page.</p>}
      </>}
      {(page > 0 || data?.hasMore) && <div className="ledger-actions">
        <button disabled={page === 0} onClick={() => setPage(previous => previous - 1)}>Previous page</button>
        <button disabled={!data?.hasMore} onClick={() => setPage(previous => previous + 1)}>Next page</button>
      </div>}
    </section>
  </>
}
