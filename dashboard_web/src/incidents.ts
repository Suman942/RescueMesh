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
