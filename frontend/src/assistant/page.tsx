import { useEffect, useState, type FormEvent } from 'react'
import { protectedRequest } from '../auth/api'
import './styles.css'

type Conversation = { id: string; title: string }
type Source = {
  name: string; ledger: 'FINANCIAL' | 'SIMULATOR'; currency: string | null
  from: string | null; to: string | null; previousFrom: string | null; asOf: string | null
}
type Message = {
  id: string; question: string
  answer: {
    summary: string; source: Source; interpretation: string | null
    facts: { label: string; value: string }[]
  }
}
type Page<T> = { items: T[]; nextCursor: string | null }
const root = '/assistant/conversations'
const prompts = ['Spending', 'Category changes', 'Budgets', 'Savings', 'Savings goals', 'Subscriptions', 'Fraud alerts', 'Forecasts']

async function getPage<T>(path: string, cursor?: string | null, signal?: AbortSignal): Promise<Page<T>> {
  const response = await protectedRequest(path + (cursor ? '?cursor=' + encodeURIComponent(cursor) : ''), { signal })
  return response.json()
}

async function create<T>(path: string, body: object): Promise<T> {
  const response = await protectedRequest(path, { method: 'POST', body })
  return response.json()
}

function Answer({ message }: { message: Message }) {
  const { summary, source, facts, interpretation } = message.answer
  return <article className="assistant-answer">
    <h3>{message.question}</h3>
    <p>{summary}</p>
    {facts.length > 0 && <dl>{facts.map((fact, index) => <div key={index}>
      <dt>{fact.label}</dt><dd>{fact.value}</dd>
    </div>)}</dl>}
    {interpretation && <p>{interpretation}</p>}
    <footer>
      <span>{source.name} · {source.ledger === 'SIMULATOR' ? 'Simulator' : 'Financial'}</span>
      <span>{source.currency ?? 'Currency unspecified'}</span>
      {source.from && <span>{source.from} to {source.to} (end excluded)</span>}
      {source.previousFrom && <span>Comparison {source.previousFrom} to {source.from} (end excluded)</span>}
      {source.asOf && <span>As of {source.asOf}</span>}
    </footer>
  </article>
}

export function AssistantPage() {
  const [conversations, setConversations] = useState<Page<Conversation>>({ items: [], nextCursor: null })
  const [selection, setSelection] = useState<Conversation>()
  const [messages, setMessages] = useState<Page<Message>>({ items: [], nextCursor: null })
  const [title, setTitle] = useState('')
  const [question, setQuestion] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [currency, setCurrency] = useState('')
  const [ledger, setLedger] = useState('FINANCIAL')
  const [pending, setPending] = useState(false)
  const [loadingConversations, setLoadingConversations] = useState(true)
  const [loadingMessages, setLoadingMessages] = useState(false)
  const [error, setError] = useState('')
  const [confirmDelete, setConfirmDelete] = useState(false)

  function report(reason: unknown) {
    setError(reason instanceof Error ? reason.message : 'The assistant request failed.')
  }

  useEffect(() => {
    const controller = new AbortController()
    getPage<Conversation>(root, null, controller.signal).then(setConversations)
      .catch(reason => { if (!controller.signal.aborted) report(reason) })
      .finally(() => { if (!controller.signal.aborted) setLoadingConversations(false) })
    return () => controller.abort()
  }, [])

  const id = selection?.id
  useEffect(() => {
    if (!id) return
    const controller = new AbortController()
    getPage<Message>(root + '/' + id + '/messages', null, controller.signal).then(result => {
      if (!controller.signal.aborted) setMessages(result)
    }).catch(reason => { if (!controller.signal.aborted) report(reason) })
      .finally(() => { if (!controller.signal.aborted) setLoadingMessages(false) })
    return () => controller.abort()
  }, [id])

  function select(conversation?: Conversation) {
    if (conversation?.id === id) return
    setLoadingMessages(Boolean(conversation))
    setMessages({ items: [], nextCursor: null })
    setSelection(conversation)
    setConfirmDelete(false)
    setQuestion('')
    setError('')
  }

  async function run(action: () => Promise<void>) {
    setError('')
    setPending(true)
    try { await action() } catch (reason) { report(reason) } finally { setPending(false) }
  }

  function newConversation(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      const conversation = await create<Conversation>(root, { title })
      setConversations(previous => ({ ...previous, items: [conversation, ...previous.items] }))
      select(conversation)
      setTitle('')
    })
  }

  function ask(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      const item = await create<Message>(root + '/' + id + '/messages', {
        question, from: from || null, to: to || null, currency: currency.trim().toUpperCase() || null, ledger,
      })
      setMessages(previous => ({ ...previous, items: [item, ...previous.items] }))
      setQuestion('')
    })
  }

  return <>
    <div className="page-heading"><div><h1>Financial assistant</h1><p>Ask a question about your financial records.</p></div></div>
    {error && <p className="form-message error" role="alert">{error}</p>}
    <div className="assistant-layout">
      <aside className="panel assistant-conversations" aria-label="Conversations">
        <h2>Conversations</h2>
        <form onSubmit={newConversation}>
          <label>Conversation title<input required maxLength={100} value={title} onChange={event => setTitle(event.target.value)} /></label>
          <button disabled={pending || loadingConversations}>New conversation</button>
        </form>
        {loadingConversations && <p className="load-state" role="status">Loading conversations…</p>}
        {conversations.items.map(item => <button type="button" key={item.id} disabled={pending}
          aria-pressed={id === item.id} onClick={() => select(item)}>{item.title}</button>)}
        {conversations.nextCursor && <button disabled={pending} onClick={() => void run(async () => {
          const next = await getPage<Conversation>(root, conversations.nextCursor)
          setConversations({ items: [...conversations.items, ...next.items], nextCursor: next.nextCursor })
        })}>More conversations</button>}
      </aside>
      <section className="panel assistant-workspace" aria-label="Assistant conversation">
        {!selection ? <p className="ledger-empty">Create or select a conversation to ask a question.</p> : <>
          <div className="assistant-heading">
            <h2>{selection.title}</h2>
            {!confirmDelete ? <button disabled={pending} onClick={() => setConfirmDelete(true)}>Delete conversation</button>
              : <div role="group" aria-label="Confirm deletion">
                <button disabled={pending} onClick={() => void run(async () => {
                  await protectedRequest(root + '/' + id, { method: 'DELETE' })
                  setConversations(previous => ({ ...previous, items: previous.items.filter(item => item.id !== id) }))
                  select()
                })}>Confirm delete</button>
                <button disabled={pending} onClick={() => setConfirmDelete(false)}>Cancel</button>
              </div>}
          </div>
          <form onSubmit={ask}>
            <div className="assistant-prompts" aria-label="Supported questions">
              {prompts.map(prompt => <button key={prompt} type="button" disabled={pending}
                onClick={() => setQuestion(prompt)}>{prompt}</button>)}
            </div>
            <label>Question<textarea value={question} onChange={event => setQuestion(event.target.value)}
              required maxLength={500} rows={2} /></label>
            <div className="assistant-filters">
              <label>Start date<input type="date" value={from} onChange={event => setFrom(event.target.value)} /></label>
              <label>End date (exclusive)<input type="date" value={to} onChange={event => setTo(event.target.value)} /></label>
              <label>Currency<input value={currency} maxLength={3} pattern="[A-Za-z]{3}" placeholder="e.g. INR"
                onChange={event => setCurrency(event.target.value)} /></label>
              <label>Activity<select value={ledger} onChange={event => setLedger(event.target.value)}>
                <option value="FINANCIAL">Financial</option><option value="SIMULATOR">Simulator</option>
              </select></label>
            </div>
            <button disabled={pending || loadingMessages}>Ask assistant</button>
          </form>
          {loadingMessages && <p className="load-state" role="status">Loading messages…</p>}
          {pending && <p role="status">Working…</p>}
          <div aria-live="polite">{messages.items.map(item => <Answer message={item} key={item.id} />)}</div>
          {messages.nextCursor && <button disabled={pending} onClick={() => void run(async () => {
            const next = await getPage<Message>(root + '/' + id + '/messages', messages.nextCursor)
            setMessages({ items: [...messages.items, ...next.items], nextCursor: next.nextCursor })
          })}>Older messages</button>}
        </>}
      </section>
    </div>
  </>
}
