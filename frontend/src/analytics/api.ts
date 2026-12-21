import { protectedRequest } from '../auth/api'

export type AnalyticsFilters = { from: string; through: string; accountId: string; currency: string }
type AccountOption = { id: string; name: string; currency: string; archived: boolean }
type Scope = {
  period: { from: string; to: string; previousFrom: string }
  accountId: string | null
  currency: string | null
  currencies: string[]
  availableAccounts: AccountOption[]
}
export type Summary = {
  income: string
  expenses: string
  netSavings: string
  transactionCount: number
  previousExpenses: string
  expenseChange: string
  expenseChangePercent: string | null
  savingsRate: string | null
  flowState: 'NO_ACTIVITY' | 'DEFICIT' | 'BALANCED' | 'SAVING'
}
export type Month = { month: string; income: string; expenses: string }
export type Spending = { key: string; label: string; amount: string }
export type Balance = { accountId: string; name: string; currency: string; archived: boolean; balance: string }
export type Recent = {
  id: string
  postedOn: string
  merchant: string
  direction: 'INCOME' | 'EXPENSE'
  amount: string
  accountId: string
  accountName: string
  categoryName: string | null
}
export type Dashboard = {
  scope: Scope
  summary: Summary | null
  trends: Month[]
  categories: Spending[]
  merchants: Spending[]
  balances: Balance[]
  recent: Recent[]
}

export function exclusiveEnd(through: string) {
  const date = new Date(`${through}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + 1)
  return date.toISOString().split('T')[0]
}

export function daysInRange(from: string, through: string) {
  return (Date.parse(`${through}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86400000 + 1
}

export function localDate(date: Date) {
  return [date.getFullYear(), String(date.getMonth() + 1).padStart(2, '0'),
    String(date.getDate()).padStart(2, '0')].join('-')
}

export function periodPreset(preset: 'current' | 'previous', now = new Date()) {
  const y = now.getFullYear(), m = now.getMonth()
  return preset === 'current'
    ? { from: localDate(new Date(y, m, 1)), through: localDate(now) }
    : { from: localDate(new Date(y, m - 1, 1)), through: localDate(new Date(y, m, 0)) }
}

export function displayMoney(currency: string, value: string) {
  const negative = value.startsWith('-')
  const [integer, fraction] = (negative ? value.slice(1) : value).split('.')
  const group = new Intl.NumberFormat(undefined, { maximumFractionDigits: 0 }).format(BigInt(integer))
  return `${negative ? '−' : ''}${currency} ${group}${fraction === undefined ? '' : `.${fraction}`}`
}

export function monthTitle(value: string) {
  return new Intl.DateTimeFormat(undefined, { month: 'short', year: 'numeric', timeZone: 'UTC' })
    .format(new Date(`${value}-01T00:00:00Z`))
}

export async function fetchAnalytics(filters: AnalyticsFilters): Promise<Dashboard> {
  const query = new URLSearchParams({ from: filters.from, to: exclusiveEnd(filters.through) })
  if (filters.accountId) query.set('accountId', filters.accountId)
  if (filters.currency) query.set('currency', filters.currency)
  return (await protectedRequest(`/analytics?${query}`)).json()
}
