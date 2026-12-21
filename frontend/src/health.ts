type DependencyStatus = 'ready' | 'unavailable'

export type Readiness = {
  status: DependencyStatus
  database: DependencyStatus
  ml: DependencyStatus
}

function isStatus(value: unknown): value is DependencyStatus {
  return value === 'ready' || value === 'unavailable'
}

export function parseReadiness(value: unknown): Readiness {
  if (
    typeof value !== 'object' || value === null ||
    !('status' in value) || !isStatus(value.status) ||
    !('database' in value) || !isStatus(value.database) ||
    !('ml' in value) || !isStatus(value.ml) ||
    value.status !== value.database
  ) {
    throw new Error('Invalid readiness response')
  }
  return { status: value.status, database: value.database, ml: value.ml }
}

export async function fetchReadiness(signal: AbortSignal): Promise<Readiness> {
  const response = await fetch('/api/v1/health/ready', {
    cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(5000)]),
  })
  if (!response.ok && response.status !== 503) {
    throw new Error('Readiness endpoint unavailable')
  }
  return parseReadiness(await response.json())
}
