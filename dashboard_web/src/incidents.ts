export const incidentStatuses = ['received', 'acknowledged', 'in_progress', 'resolved', 'dismissed'] as const
export type IncidentStatus = typeof incidentStatuses[number]
export type StatusUpdate = Exclude<IncidentStatus, 'received'>
export type IncidentFilters = { status: string; category: string; priority: string }

export const incidentActions: Record<IncidentStatus, readonly StatusUpdate[]> = {
  received: ['acknowledged', 'dismissed'],
  acknowledged: ['in_progress', 'resolved', 'dismissed'],
  in_progress: ['resolved', 'dismissed'],
  resolved: [],
  dismissed: [],
}

export const actionLabels: Record<StatusUpdate, string> = {
  acknowledged: 'Acknowledge',
  in_progress: 'Start response',
  resolved: 'Resolve',
  dismissed: 'Dismiss',
}

export type Incident = {
  id: string
  messageId: string
  kind: 'emergency' | 'drill'
  category: string
  priority: string
  status: IncidentStatus
  version: number
  createdAt: string
  receivedAt: string
  note?: string
  reportedHops?: number
  location?: { latitude: number; longitude: number; accuracyM: number; capturedAt: string }
}
