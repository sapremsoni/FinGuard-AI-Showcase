import { downloadBlob, protectedRequest } from '../auth/api'

export const maxUploadSize = 2 * 1024 * 1024
export const documentKinds = ['BANK_STATEMENT', 'CREDIT_CARD_STATEMENT', 'SALARY_SLIP',
  'INVOICE', 'RECEIPT', 'LOAN', 'UNKNOWN'] as const
export const documentFieldNames = ['reference', 'date', 'total', 'currency', 'period'] as const
export type DocumentKind = (typeof documentKinds)[number]
export type FieldName = (typeof documentFieldNames)[number]
export type StatementProfile = 'AUTO' | 'SIGNED_AMOUNT' | 'DEBIT_CREDIT' | 'HDFC'
export type Page<T> = { items: T[]; nextCursor: string | null }

export type ImportJob = {
  id: string
  accountId: string
  currency: string
  fileName: string
  fileType: 'CSV' | 'PDF'
  layout: StatementProfile | null
  status: 'READY' | 'FAILED' | 'CONFIRMED' | 'EXPIRED'
  error: string | null
  revision: number
  totalRows: number
  ready: number
  invalid: number
  duplicate: number
  imported: number
  skipped: number
  createdAt: string
  expiresAt: string
}

export type ImportRow = {
  id: string
  number: number
  postedOn: string | null
  direction: 'INCOME' | 'EXPENSE' | null
  amount: string | null
  merchant: string | null
  reference: string | null
  category: string | null
  status: 'READY' | 'INVALID' | 'DUPLICATE' | 'IMPORTED' | 'SKIPPED'
  issue: string | null
  transactionId: string | null
}

export type DocumentMetadata = {
  id: string
  fileName: string
  kind: DocumentKind
  classificationEvidence: 'HEADING_MATCH' | 'UNCLASSIFIED' | 'USER_CORRECTED'
  fields: { name: FieldName; value: string; evidence: 'EXPLICIT_LABEL' | 'USER_CORRECTED' }[]
  summary: string
  revision: number
  createdAt: string
  expiresAt: string
}
export type DocumentDetail = { metadata: DocumentMetadata; extractedText: string }

const before = (cursor?: string) => cursor ? `?before=${encodeURIComponent(cursor)}` : ''
const revision = (value: number) => ({ 'If-Match': `"${value}"` })

export function fileOrError(event: HTMLFormElement): File {
  const file = new FormData(event).get('file')
  if (!(file instanceof File) || file.size === 0) throw new Error('Choose a file with content.')
  if (file.size > maxUploadSize) throw new Error('Upload a file of 2 MiB or smaller.')
  return file
}

export const documentApi = {
  async imports(cursor?: string): Promise<Page<ImportJob>> {
    return (await protectedRequest(`/imports${before(cursor)}`)).json()
  },
  async uploadStatement(file: File, accountId: string, profile: StatementProfile): Promise<ImportJob> {
    const body = new FormData()
    body.append('file', file)
    body.append('accountId', accountId)
    body.append('profile', profile)
    return (await protectedRequest('/imports', { method: 'POST', body })).json()
  },
  async job(id: string): Promise<ImportJob> {
    return (await protectedRequest(`/imports/${encodeURIComponent(id)}`)).json()
  },
  async rows(id: string): Promise<ImportRow[]> {
    const response = await protectedRequest(`/imports/${encodeURIComponent(id)}/rows`)
    return (await response.json()).items
  },
  async confirm(job: ImportJob, rowIds: string[], key: string): Promise<ImportJob> {
    return (await protectedRequest(`/imports/${job.id}/confirm`, {
      method: 'POST', body: { rowIds }, headers: { ...revision(job.revision), 'Idempotency-Key': key },
    })).json()
  },
  async downloadErrors(job: ImportJob) {
    const response = await protectedRequest(`/imports/${job.id}/errors`)
    downloadBlob(await response.blob(), 'import-errors.json')
  },
  async documents(cursor?: string): Promise<Page<DocumentMetadata>> {
    return (await protectedRequest(`/documents${before(cursor)}`)).json()
  },
  async uploadDocument(file: File): Promise<DocumentDetail> {
    const body = new FormData()
    body.append('file', file)
    return (await protectedRequest('/documents', { method: 'POST', body })).json()
  },
  async document(id: string): Promise<DocumentDetail> {
    return (await protectedRequest(`/documents/${encodeURIComponent(id)}`)).json()
  },
  async correct(metadata: DocumentMetadata, kind: DocumentKind, fields: { name: FieldName; value: string }[]) {
    return protectedRequest(`/documents/${metadata.id}/extraction`, {
      method: 'PATCH', body: { kind, fields }, headers: revision(metadata.revision),
    })
  },
  async delete(metadata: DocumentMetadata) {
    return protectedRequest(`/documents/${metadata.id}`, {
      method: 'DELETE', headers: revision(metadata.revision),
    })
  },
}
