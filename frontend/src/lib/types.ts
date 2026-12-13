export interface GraphNode {
  id: string
  type: string
  label: string
  properties: Record<string, unknown>
}
export interface GraphData {
  nodes: GraphNode[]
  edges: { from: string; to: string; label: string }[]
}
export interface Summary {
  categories: Record<string, number>
  sentiment: Record<string, number>
  actionItems: Record<string, number>
}
export interface Mail {
  id: number
  subject: string
  sender: string
  time: string
  preview: string
  tone: string
}
export interface Detail {
  body: string
  category: string
  sentiment: number | null
  topics: string[]
  tasks: string[]
  saved: number
  hasMeeting: boolean
}
export interface Reply {
  draftV1: string
  critiqueNotes: string
  reviewRequired?: boolean
  finalReply: string
  muted: boolean
  muteReason: string
  citations: { emailIds: string[]; topics: string[]; taskIds: string[] }
  agentTrace: string[]
}
export interface Meeting {
  title: string
  start: string
  end: string
  location: string
  participants: string[]
  status: string
  conflict: boolean
  googleCalendarUrl: string
}
export interface Answer {
  answer: string
  citations: { messageId: string; emailId: number | null }[]
  evidenceSnippets: string[]
}
