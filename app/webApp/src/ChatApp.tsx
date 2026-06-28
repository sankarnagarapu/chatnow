import {useEffect, useState, useCallback, useRef} from 'react';
import type {
    ConversationDto,
    MessageDto,
    UserProfileDto,
    WsFrame,
    LocationPayload,
    ContactPayload,
    PollPayload,
} from './chat/chatApi.ts';
import {
    getConversations,
    createConversation,
    getMessages,
    sendMessage,
    markRead,
    getRegisteredUsers,
    searchUsers,
    connectWebSocket,
    onWsFrame,
    sendWsFrame,
    sendTyping,
} from './chat/chatApi.ts';

// ─── Types ──────────────────────────────────────────────────────────────────

type Screen =
    | { type: "conversationList" }
    | { type: "contactPicker" }
    | { type: "chatRoom"; conversationId: string; title: string }

// ─── Main Chat Component ────────────────────────────────────────────────────

export function ChatApp({onLogout}: { onLogout: () => void }) {
    const [screen, setScreen] = useState<Screen>({type: "conversationList"});
    const [conversations, setConversations] = useState<ConversationDto[]>([]);
    const [messages, setMessages] = useState<Record<string, MessageDto[]>>({});
    const [contacts, setContacts] = useState<UserProfileDto[]>([]);
    const phone = sessionStorage.getItem("auth_phone") || "";

    // Load conversations + connect WebSocket on mount
    useEffect(() => {
        getConversations().then(setConversations);
        getRegisteredUsers().then(setContacts);
        connectWebSocket();
        const unsub = onWsFrame((frame: WsFrame) => {
            if (frame.type === "new_message" && frame.message) {
                setMessages(prev => ({
                    ...prev,
                    [frame.message!.conversationId]: [
                        ...(prev[frame.message!.conversationId] || []),
                        frame.message!,
                    ],
                }));
                getConversations().then(setConversations);
            }
            if (frame.type === "conversation_created" && frame.conversation) {
                setConversations(prev => [frame.conversation!, ...prev]);
            }
        });
        return unsub;
    }, []);

    // Handlers
    const openChatRoom = useCallback(async (convId: string) => {
        const title = conversations.find(c => c.id === convId)?.name ||
            conversations.find(c => c.id === convId)?.participants.find(p => p !== phone) || convId;
        setScreen({type: "chatRoom", conversationId: convId, title});
        const res = await getMessages(convId);
        setMessages(prev => ({...prev, [convId]: res.messages}));
    }, [conversations, phone]);

    const startConversation = useCallback(async (participantPhone: string) => {
        const conv = await createConversation(participantPhone);
        if (conv) {
            setConversations(prev => [conv, ...prev]);
            setScreen({type: "chatRoom", conversationId: conv.id, title: participantPhone});
            setMessages(prev => ({...prev, [conv.id]: []}));
        }
    }, []);

    const handleSendMessage = useCallback(async (conversationId: string, text: string) => {
        const msg = await sendMessage(conversationId, text);
        if (msg) {
            setMessages(prev => ({
                ...prev,
                [conversationId]: [...(prev[conversationId] || []), msg],
            }));
            getConversations().then(setConversations);
        }
    }, []);

    const handleSendAttachment = useCallback(async (conversationId: string, payload: any) => {
        const msg = await sendMessage(conversationId, undefined, [payload]);
        if (msg) {
            setMessages(prev => ({
                ...prev,
                [conversationId]: [...(prev[conversationId] || []), msg],
            }));
        }
    }, []);

    const handleMarkRead = useCallback((conversationId: string, messageId: string) => {
        markRead(conversationId, messageId);
    }, []);

    // Render screen
    switch (screen.type) {
        case "conversationList":
            return (
                <ConversationListScreen
                    conversations={conversations}
                    phone={phone}
                    onConversationClick={openChatRoom}
                    onFabClick={() => setScreen({type: "contactPicker"})}
                    onLogout={onLogout}
                />
            );
        case "contactPicker":
            return (
                <ContactPickerScreen
                    contacts={contacts}
                    onContactClick={startConversation}
                    onBack={() => setScreen({type: "conversationList"})}
                    onSearch={(q) => {
                        if (q) searchUsers(q).then(setContacts);
                        else getRegisteredUsers().then(setContacts);
                    }}
                />
            );
        case "chatRoom":
            return (
                <ChatRoomScreen
                    conversationId={screen.conversationId}
                    title={screen.title}
                    messages={messages[screen.conversationId] || []}
                    phone={phone}
                    onBack={() => setScreen({type: "conversationList"})}
                    onSendMessage={(text) => handleSendMessage(screen.conversationId, text)}
                    onSendAttachment={(payload) => handleSendAttachment(screen.conversationId, payload)}
                    onMarkRead={(msgId) => handleMarkRead(screen.conversationId, msgId)}
                    onSendTyping={() => sendTyping(screen.conversationId)}
                />
            );
    }
}

// ─── Conversation List Screen ────────────────────────────────────────────────

function ConversationListScreen({
    conversations,
    onConversationClick,
    onFabClick,
    onLogout,
}: {
    conversations: ConversationDto[];
    onConversationClick: (id: string) => void;
    onFabClick: () => void;
    onLogout: () => void;
}) {
    return (
        <div className="chat-view">
            <div className="chat-header">
                <h1>ChatNow</h1>
                <button className="auth-button auth-button-outline auth-button-sm" onClick={onLogout}>Log out</button>
            </div>
            {conversations.length === 0 ? (
                <div className="chat-empty">
                    <div className="chat-empty-icon">💬</div>
                    <p>No conversations yet</p>
                    <p className="chat-empty-sub">Tap + to start a new chat</p>
                </div>
            ) : (
                <div className="chat-list">
                    {conversations.map(c => (
                        <div key={c.id} className="chat-list-item" onClick={() => onConversationClick(c.id)}>
                            <div className="chat-avatar">{c.name?.[0] || c.participants[0]?.[0] || "?"}</div>
                            <div className="chat-list-content">
                                <div className="chat-list-name">{c.name || c.participants.filter(p => p !== sessionStorage.getItem("auth_phone"))[0]}</div>
                                <div className="chat-list-preview">{c.lastMessage?.text || "Tap to start chatting"}</div>
                            </div>
                            <div className="chat-list-meta">
                                {c.lastMessage && <span className="chat-time">{c.lastMessage.createdAt.split("T")[1]?.slice(0, 5)}</span>}
                                {c.unreadCount > 0 && <span className="chat-badge">{c.unreadCount}</span>}
                            </div>
                        </div>
                    ))}
                </div>
            )}
            <button className="chat-fab" onClick={onFabClick}>+</button>
        </div>
    );
}

// ─── Contact Picker Screen ──────────────────────────────────────────────────

function ContactPickerScreen({
    contacts,
    onContactClick,
    onBack,
    onSearch,
}: {
    contacts: UserProfileDto[];
    onContactClick: (phone: string) => void;
    onBack: () => void;
    onSearch: (q: string) => void;
}) {
    const [search, setSearch] = useState("");
    return (
        <div className="chat-view">
            <div className="chat-header">
                <button className="chat-back" onClick={onBack}>←</button>
                <h1>New Chat</h1>
            </div>
            <input
                className="auth-input"
                placeholder="Search by phone number"
                value={search}
                onChange={e => { setSearch(e.target.value); onSearch(e.target.value); }}
                style={{margin: "8px 16px", width: "calc(100% - 32px)"}}
            />
            {contacts.length === 0 ? (
                <div className="chat-empty">
                    <div className="chat-empty-icon">👤</div>
                    <p>No contacts found</p>
                </div>
            ) : (
                <div className="chat-list">
                    {contacts.map(u => (
                        <div key={u.phoneNumber} className="chat-list-item" onClick={() => onContactClick(u.phoneNumber)}>
                            <div className="chat-avatar">{u.phoneNumber.slice(-2)}</div>
                            <div className="chat-list-content">
                                <div className="chat-list-name">{u.displayName || u.phoneNumber}</div>
                                <div className="chat-list-preview">{u.phoneNumber}</div>
                            </div>
                        </div>
                    ))}
                </div>
            )}
        </div>
    );
}

// ─── Chat Room Screen ───────────────────────────────────────────────────────

function ChatRoomScreen({
    conversationId,
    title,
    messages,
    phone,
    onBack,
    onSendMessage,
    onSendAttachment,
    onMarkRead,
    onSendTyping,
}: {
    conversationId: string;
    title: string;
    messages: MessageDto[];
    phone: string;
    onBack: () => void;
    onSendMessage: (text: string) => void;
    onSendAttachment: (payload: any) => void;
    onMarkRead: (messageId: string) => void;
    onSendTyping: () => void;
}) {
    const [input, setInput] = useState("");
    const [showSheet, setShowSheet] = useState(false);
    const listRef = useRef<HTMLDivElement>(null);

    useEffect(() => {
        if (listRef.current) {
            listRef.current.scrollTop = listRef.current.scrollHeight;
        }
        if (messages.length > 0) {
            onMarkRead(messages[messages.length - 1].id);
        }
    }, [messages.length]);

    const handleSend = () => {
        if (!input.trim()) return;
        onSendMessage(input);
        setInput("");
    };

    return (
        <div className="chat-view">
            <div className="chat-header">
                <button className="chat-back" onClick={onBack}>←</button>
                <h1>{title}</h1>
            </div>

            <div className="chat-messages" ref={listRef}>
                {messages.length === 0 ? (
                    <div className="chat-empty">
                        <div className="chat-empty-icon">💬</div>
                        <p>Send a message to start chatting</p>
                    </div>
                ) : (
                    messages.map(m => (
                        <div key={m.id} className={`chat-bubble ${m.senderPhone === phone ? "chat-bubble-own" : ""}`}>
                            {m.text && <div className="chat-bubble-text">{m.text}</div>}
                            {m.attachments.map(a => (
                                <div key={a.id} className="chat-attachment">
                                    {a.type === "location" && <span>📍 {(a.payload as LocationPayload).name || "Location"}</span>}
                                    {a.type === "contact" && <span>👤 {(a.payload as ContactPayload).displayName} - {(a.payload as ContactPayload).phoneNumber}</span>}
                                    {a.type === "poll" && <span>📊 {(a.payload as PollPayload).question}</span>}
                                </div>
                            ))}
                            <div className="chat-bubble-time">{m.createdAt.split("T")[1]?.slice(0, 5)}</div>
                        </div>
                    ))
                )}
            </div>

            <div className="chat-composer">
                <button className="chat-attach-btn" onClick={() => setShowSheet(!showSheet)}>+</button>
                <input
                    className="chat-input"
                    placeholder="Message"
                    value={input}
                    onChange={e => { setInput(e.target.value); if (e.target.value) onSendTyping(); }}
                    onKeyDown={e => e.key === "Enter" && handleSend()}
                />
                {input.trim() && (
                    <button className="chat-send-btn" onClick={handleSend}>→</button>
                )}
            </div>

            {showSheet && (
                <div className="chat-sheet">
                    <h3>Share</h3>
                    <div className="chat-sheet-item" onClick={() => { setShowSheet(false); onSendAttachment({type: "location", latitude: 0, longitude: 0, name: "Share location"}); }}>
                        📍 Location
                    </div>
                    <div className="chat-sheet-item" onClick={() => { setShowSheet(false); onSendAttachment({type: "contact", phoneNumber: "", displayName: ""}); }}>
                        👤 Contact
                    </div>
                    <div className="chat-sheet-item" onClick={() => { setShowSheet(false); onSendAttachment({type: "poll", question: "", options: ["Option 1", "Option 2"], isMultipleChoice: false}); }}>
                        📊 Poll
                    </div>
                </div>
            )}
        </div>
    );
}
