export type Incident = {
  id: string
  messageId: string
  category: string
  priority: string
  status: string
  version: number
  receivedAt: string
  note?: string
  reportedHops?: number
  location?: { latitude: number; longitude: number; accuracyM: number; capturedAt: string }
}

export const incidents: Incident[] = [
  {
    id: 'RM-1042',
    messageId: '8fab8ea7-44de-4ddc-89a2-fd11260dd2ba',
    category: 'Evacuation',
    priority: 'High',
    status: 'Received',
    version: 1,
    receivedAt: '2026-12-04T07:02:00Z',
    note: 'Four people at the exercise assembly point are waiting for transport.',
    reportedHops: 1,
    location: {
      latitude: 25.5701, longitude: 91.8832, accuracyM: 68, capturedAt: '2026-12-04T06:48:00Z',
    },
  },
  {
    id: 'RM-1041',
    messageId: 'fbf203e8-2bbb-45c3-84a4-d7d9d63131af',
    category: 'Medical',
    priority: 'Urgent',
    status: 'Received',
    version: 1,
    receivedAt: '2026-12-04T06:56:00Z',
    note: 'The exercise first-aid station has requested a responder.',
    reportedHops: 0,
  },
  {
    id: 'RM-1040',
    messageId: '3b2cb84b-b890-43f0-813d-e45b3282c77a',
    category: 'Supplies',
    priority: 'Normal',
    status: 'Acknowledged',
    version: 2,
    receivedAt: '2026-12-04T06:30:00Z',
    note: 'The exercise shelter is requesting drinking water.',
    reportedHops: 1,
  },
]
