// ─── Types ──────────────────────────────────────────────────────────────────

export interface ConversationDto {
    id: string
    type: string
    name: string | null
    participants: string[]
    lastMessage: MessageDto | null
    unreadCount: number
    createdAt: string
    updatedAt: string
}

export interface MessageDto {
    id: string
    conversationId: string
    senderPhone: string
    text: string | null
    attachments: AttachmentDto[]
    replyToId: string | null
    createdAt: string
    editedAt: string | null
}

export interface AttachmentDto {
    id: string
    type: "location" | "contact" | "poll"
    payload: LocationPayload | ContactPayload | PollPayload
}

export interface LocationPayload {
    latitude: number
    longitude: number
    name: string | null
    address: string | null
}

export interface ContactPayload {
    phoneNumber: string
    displayName: string
}

export interface PollPayload {
    question: string
    options: string[]
    isMultipleChoice: boolean
    votes: Record<string, number[]>
}

export interface UserProfileDto {
    phoneNumber: string
    displayName: string | null
}

// ─── WebSocket Frame ─────────────────────────────────────────────────────────

export interface WsFrame {
    type: string
    conversationId?: string
    text?: string
    senderPhone?: string
    message?: MessageDto
    conversation?: ConversationDto
    messageId?: string
    status?: string
    errorMessage?: string
    attachmentId?: string
    selectedOptions?: number[]
}

// ─── Server URL ─────────────────────────────────────────────────────────────

const SERVER_URL = "http://localhost:8080"

// ─── Auth header helper ─────────────────────────────────────────────────────

function authHeaders(): Record<string, string> {
    const token = sessionStorage.getItem("auth_access_token")
    return token ? { Authorization: `Bearer ${token}` } : {}
}

// ─── REST API ───────────────────────────────────────────────────────────────

async function getJson<T>(path: string, params?: Record<string, string>): Promise<T> {
    const url = new URL(`${SERVER_URL}${path}`)
    if (params) Object.entries(params).forEach(([k, v]) => url.searchParams.set(k, v))
    const res = await fetch(url, { headers: authHeaders() })
    if (!res.ok) throw new Error(`GET ${path} failed: ${res.status}`)
    return res.json() as Promise<T>
}

async function postJson<T>(path: string, body: unknown): Promise<T> {
    const res = await fetch(`${SERVER_URL}${path}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", ...authHeaders() },
        body: JSON.stringify(body),
    })
    if (!res.ok) throw new Error(`POST ${path} failed: ${res.status}`)
    return res.json() as Promise<T>
}

// ─── Conversations ──────────────────────────────────────────────────────────

export async function getConversations(): Promise<ConversationDto[]> {
    const res = await getJson<{ conversations: ConversationDto[] }>("/api/conversations")
    return res.conversations
}

export async function createConversation(participantPhone: string): Promise<ConversationDto> {
    return postJson<ConversationDto>("/api/conversations", {
        participantPhone,
        type: "individual",
    })
}

export async function getMessages(conversationId: string, beforeId?: string, limit = 30): Promise<{ messages: MessageDto[]; hasMore: boolean }> {
    const params: Record<string, string> = { limit: String(limit) }
    if (beforeId) params.before = beforeId
    return getJson(`/api/conversations/${conversationId}/messages`, params)
}

export async function sendMessage(conversationId: string, text?: string, attachments?: any[]): Promise<MessageDto> {
    return postJson<MessageDto>(`/api/conversations/${conversationId}/messages`, { text, attachments: attachments || [] })
}

export async function markRead(conversationId: string, lastReadMessageId: string): Promise<void> {
    await postJson(`/api/conversations/${conversationId}/read`, { lastReadMessageId })
}

// ─── Users ──────────────────────────────────────────────────────────────────

export async function getRegisteredUsers(): Promise<UserProfileDto[]> {
    const res = await getJson<{ users: UserProfileDto[] }>("/api/users")
    return res.users
}

export async function searchUsers(query: string): Promise<UserProfileDto[]> {
    const res = await getJson<{ users: UserProfileDto[] }>("/api/users/search", { q: query })
    return res.users
}

// ─── WebSocket ──────────────────────────────────────────────────────────────

let ws: WebSocket | null = null
let wsListeners: Array<(frame: WsFrame) => void> = []

export function connectWebSocket(): WebSocket {
    if (ws?.readyState === WebSocket.OPEN) return ws

    const token = sessionStorage.getItem("auth_access_token")
    ws = new WebSocket(`ws://localhost:8080/ws/chat?token=${token}`)

    ws.onmessage = (event) => {
        try {
            const frame: WsFrame = JSON.parse(event.data)
            wsListeners.forEach(fn => fn(frame))
        } catch { /* ignore */ }
    }

    ws.onclose = () => {
        ws = null
        // Auto-reconnect after 3s
        setTimeout(connectWebSocket, 3000)
    }

    return ws
}

export function disconnectWebSocket() {
    ws?.close()
    ws = null
    wsListeners = []
}

export function onWsFrame(fn: (frame: WsFrame) => void) {
    wsListeners.push(fn)
    return () => { wsListeners = wsListeners.filter(f => f !== fn) }
}

export function sendWsFrame(frame: WsFrame) {
    if (ws?.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify(frame))
    }
}

export function sendTyping(conversationId: string) {
    sendWsFrame({ type: "typing", conversationId })
}
