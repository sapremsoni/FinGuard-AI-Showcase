import { protectedRequest } from '../auth/api'

export const accountTypes = ['CHECKING', 'SAVINGS', 'CASH', 'CREDIT', 'OTHER'] as const
export type AccountType = (typeof accountTypes)[number]
export const directions = ['INCOME', 'EXPENSE'] as const
export type Direction = (typeof directions)[number]
export const scopes = ['BOTH', ...directions] as const
export type Scope = (typeof scopes)[number]

type Revision = { id: string; revision: number }

export type Account = Revision & {
  name: string
  currency: string
  type: AccountType
  openingAmount: string
  openingDate: string
  balance: string
  totalIncome: string
  totalExpense: string
  transactionCount: number
  archived: boolean
}

export type Category = Revision & {
  name: string
  scope: Scope
  archived: boolean
}

export type TransactionInput = {
  accountId: string
  categoryId: string | null
  postedOn: string
  direction: Direction
  amount: string
  merchant: string
  sourceRef: string | null
  allowDuplicate: boolean
}

export type Transaction = Revision & Omit<TransactionInput, 'allowDuplicate'> & {
  accountName: string
  categoryName: string | null
  currency: string
  source: string
  deleted: boolean
}
export type History = {
  revision: number
  action: 'CREATED' | 'UPDATED' | 'DELETED'
  occurredAt: string
  transaction: Transaction
}
type Page = { items: Transaction[]; nextCursor: string | null }

const revisionHeader = (record: Revision) => ({ 'If-Match': `"${record.revision}"` })

async function list<T>(url: string): Promise<T[]> {
  const data: { items: T[] } = await (await protectedRequest(url)).json()
  return data.items
}

export const ledger = {
  accounts: () => list<Account>('/accounts?includeArchived=true'),
  categories: () => list<Category>('/categories?includeArchived=true'),
  createAccount(body: Pick<Account, 'name' | 'type' | 'currency' | 'openingAmount' | 'openingDate'>) {
    return protectedRequest('/accounts', { method: 'POST', body })
  },
  editAccount(record: Account, body: Pick<Account, 'name' | 'type'>) {
    return protectedRequest(`/accounts/${record.id}`, { method: 'PATCH', body, headers: revisionHeader(record) })
  },
  archiveAccount(record: Account) {
    return protectedRequest(`/accounts/${record.id}`, { method: 'DELETE', headers: revisionHeader(record) })
  },
  createCategory(body: Pick<Category, 'name' | 'scope'>) {
    return protectedRequest('/categories', { method: 'POST', body })
  },
  editCategory(record: Category, body: Pick<Category, 'name' | 'scope'>) {
    return protectedRequest(`/categories/${record.id}`, { method: 'PATCH', body, headers: revisionHeader(record) })
  },
  archiveCategory(record: Category) {
    return protectedRequest(`/categories/${record.id}`, { method: 'DELETE', headers: revisionHeader(record) })
  },
  async transactions(query: string): Promise<Page> {
    return (await protectedRequest(`/transactions?${query}`)).json()
  },
  createTransaction(body: TransactionInput, key: string) {
    return protectedRequest('/transactions', { method: 'POST', body, headers: { 'Idempotency-Key': key } })
  },
  editTransaction(record: Transaction, body: TransactionInput) {
    return protectedRequest(`/transactions/${record.id}`, { method: 'PATCH', body, headers: revisionHeader(record) })
  },
  deleteTransaction(record: Transaction) {
    return protectedRequest(`/transactions/${record.id}`, { method: 'DELETE', headers: revisionHeader(record) })
  },
  history(id: string, before?: number) {
    const query = before === undefined ? '' : `?before=${before}`
    return list<History>(`/transactions/${id}/history${query}`)
  },
}

export function today() {
  const current = new Date()
  return [String(current.getFullYear()), String(current.getMonth() + 1).padStart(2, '0'),
    String(current.getDate()).padStart(2, '0')].join('-')
}
