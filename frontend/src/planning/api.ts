import { protectedRequest } from '../auth/api'

export type RecordVersion = { id: string; revision: number }
export type Budget = RecordVersion & {
  month: string; currency: string; categoryId: string | null; category: string | null
  amount: string; threshold: number; spent: string; remaining: string; utilization: string
  alert: 'ON_TRACK' | 'THRESHOLD' | 'OVERSPENT'; previousSpending: string; spendingChange: string
}
export type Goal = RecordVersion & {
  name: string; currency: string; target: string; targetOn: string; saved: string; remaining: string; progress: string
}
export type Contribution = {
  id: string; transactionId: string; merchant: string; postedOn: string; amount: string; effective: string
}
export const cadences = ['WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY'] as const
export type Subscription = RecordVersion & {
  name: string; currency: string; state: 'CANDIDATE' | 'CONFIRMED' | 'DISMISSED'
  cadence: (typeof cadences)[number]; amount: string; lastPayment: string; nextPayment: string
  nextDueOverride: string | null; monthlyCost: string; annualCost: string
  reminderDays: number; reminder: 'NONE' | 'UPCOMING' | 'OVERDUE'
  history: { transactionId: string; date: string; amount: string }[]
}

export async function list<T>(path: string): Promise<T[]> {
  const result: { items: T[] } = await (await protectedRequest(path)).json()
  return result.items
}
export function save(path: string, body: unknown, record?: RecordVersion) {
  return protectedRequest(record ? `${path}/${record.id}` : path, {
    method: record ? 'PATCH' : 'POST', body,
    headers: record ? { 'If-Match': `"${record.revision}"` } : undefined,
  })
}
export function change(path: string, method: 'POST' | 'DELETE', revision: number, body?: unknown) {
  return protectedRequest(path, { method, body, headers: { 'If-Match': `"${revision}"` } })
}
export const getBudgets = () => list<Budget>('/budgets')
export const getGoals = () => list<Goal>('/savings-goals')
export const getSubscriptions = () => list<Subscription>('/subscriptions')
export const alertLabel = { ON_TRACK: 'On track', THRESHOLD: 'Threshold reached', OVERSPENT: 'Overspent' }
