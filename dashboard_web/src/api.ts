import type { Incident, IncidentFilters, IncidentStatus, StatusUpdate } from './incidents'

export class ApiError extends Error {
  constructor(readonly status: number) {
    super(`Request failed (${status})`)
  }
}

export type Session = {
  realmId: string
  role: string
  csrfToken: string
  identity?: 'demo'
  displayName?: string
  email?: string
  verified?: boolean
}

export type DemoStatus = Extract<IncidentStatus, 'received' | 'acknowledged' | 'resolved'>
export type DemoStatusUpdate = Exclude<DemoStatus, 'received'>

export type DemoIncident = {
  id: string
  category: string
  priority: string
  status: DemoStatus
  version?: number
  acknowledgedAt?: string | null
  resolvedAt?: string | null
  history?: { status: DemoStatus; changedAt: string; version: number }[]
  note: string | null
  receivedAt: string
  originDeviceId: string
}

export type DemoDevice = { id: string; label: string; status: string }
type WireIncident = Omit<Incident, 'note' | 'reportedHops' | 'location' | 'kind'> & {
  kind?: Incident['kind']
  note?: string | null
  reportedHops?: number | null
  location?: Incident['location'] | null
}

export type StatusEvent = { to: string; changedAt: string; version: number }
export type IncidentDetail = { incident: Incident; history: StatusEvent[] }
export type Summary = {
  total: number
  received: number
  acknowledged: number
  inProgress: number
  resolved: number
  dismissed: number
}

export type DeviceOverview = {
  total: number
  active: number
  inactive: number
  items: {
    id: string
    enrolledAt: string
    certificateExpiresAt: string
    revokedAt: string | null
    enrollmentStatus: 'active' | 'inactive'
    lastSeenAt: string | null
    lastSyncAt: string | null
    reportedHops: number | null
  }[]
}

export function label(value: string) {
  const words = value.replaceAll('_', ' ')
  return words.charAt(0).toUpperCase() + words.slice(1)
}

function displayIncident(incident: WireIncident): Incident {
  return {
    ...incident,
    kind: incident.kind ?? 'emergency',
    category: label(incident.category),
    priority: label(incident.priority),
    note: incident.note ?? undefined,
    reportedHops: incident.reportedHops ?? undefined,
    location: incident.location ?? undefined,
  }
}

async function request(path: string, options?: RequestInit) {
  const response = await fetch(path, { ...options, credentials: 'same-origin', cache: 'no-store' })
  if (!response.ok) throw new ApiError(response.status)
  return response
}

async function get<T>(path: string, signal: AbortSignal): Promise<T> {
  return (await request(path, { signal })).json()
}

export const authStatus = (signal: AbortSignal) =>
  get<{
    configured: boolean
    localConfigured?: boolean
    localAdminRegistrationEnabled?: true
    demoConfigured?: true
    demoRegistrationEnabled?: true
  }>('/auth/status', signal)
export const operatorSession = (signal: AbortSignal) => get<Session>('/v1/operators/me', signal)

export async function registerLocalAdmin(email: string, password: string) {
  await request('/auth/local/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-RescueMesh-Login': '1' },
    body: JSON.stringify({ email, password }),
  })
}

export async function signInLocal(email: string, password: string, newPassword?: string) {
  await request('/auth/local/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-RescueMesh-Login': '1' },
    body: JSON.stringify({ email, password, newPassword }),
  })
}

export async function signInDemo(email: string, password: string) {
  await request('/auth/local/demo/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-RescueMesh-Login': '1' },
    body: JSON.stringify({ email, password }),
  })
}

export async function registerDemoReviewer(email: string, password: string) {
  await request('/auth/local/demo/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-RescueMesh-Login': '1' },
    body: JSON.stringify({ email, password }),
  })
}

export const demoIncidents = (signal: AbortSignal) =>
  get<{ items: DemoIncident[] }>('/v1/demo/incidents', signal)
export const demoDevices = (signal: AbortSignal) =>
  get<{ items: DemoDevice[] }>('/v1/demo/devices', signal)

export async function updateDemoStatus(
  id: string, status: DemoStatusUpdate, expectedVersion: number, csrfToken: string, signal: AbortSignal,
): Promise<DemoIncident> {
  const response = await request('/v1/demo/incidents/' + encodeURIComponent(id) + '/status', {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': csrfToken },
    body: JSON.stringify({ status, expectedVersion }),
    signal,
  })
  return response.json()
}

export async function resetDemo(csrfToken: string, signal: AbortSignal): Promise<{ items: DemoIncident[] }> {
  const response = await request('/v1/demo/reset', {
    method: 'POST',
    headers: { 'X-CSRF-Token': csrfToken },
    signal,
  })
  return response.json()
}

export async function signOut(csrf: string) {
  await request('/auth/logout', { method: 'POST', headers: { 'X-CSRF-Token': csrf } })
}

export async function incidentPage(filters: IncidentFilters, cursor: string | null, signal: AbortSignal) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(filters)) {
    if (value) query.set(key, value)
  }
  if (cursor) query.set('cursor', cursor)
  const page = await get<{ items: WireIncident[]; nextCursor: string | null }>(`/v1/incidents?${query}`, signal)
  return { items: page.items.map(displayIncident), nextCursor: page.nextCursor ?? null }
}

export async function incidentSummary(signal: AbortSignal): Promise<Summary> {
  const { received, acknowledged, inProgress, resolved, dismissed } =
    await get<Record<'received' | 'acknowledged' | 'inProgress' | 'resolved' | 'dismissed', number>>('/v1/incidents/summary', signal)
  return {
    total: received + acknowledged + inProgress + resolved + dismissed,
    received, acknowledged, inProgress, resolved, dismissed,
  }
}

export async function incidentDetail(id: string, signal: AbortSignal): Promise<IncidentDetail> {
  const detail = await get<{ incident: WireIncident; history: StatusEvent[] }>(
    `/v1/incidents/${encodeURIComponent(id)}`, signal,
  )
  return { ...detail, incident: displayIncident(detail.incident) }
}

export const deviceOverview = (signal: AbortSignal) => get<DeviceOverview>('/v1/devices/overview', signal)

export async function updateIncidentStatus(
  incident: Incident, status: StatusUpdate, csrfToken: string, signal: AbortSignal,
): Promise<IncidentDetail> {
  const response = await request(`/v1/incidents/${encodeURIComponent(incident.id)}/status`, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': csrfToken },
    body: JSON.stringify({ status, expectedVersion: incident.version }),
    signal,
  })
  const detail: { incident: WireIncident; history: StatusEvent[] } = await response.json()
  return { ...detail, incident: displayIncident(detail.incident) }
}
