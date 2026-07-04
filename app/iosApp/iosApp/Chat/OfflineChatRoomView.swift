import SwiftUI
import SharedLogic

/// SwiftUI counterpart of the sharedUI `ChatRoomScreen`. Consumes the offline
/// `MessageRepository` and renders `OfflineMessage` rows with the same status
/// affordances as Android/Desktop (PENDING/SENT/DELIVERED/READ/FAILED + retry).
///
/// Notes on lifecycle:
/// - `MessageRepository` is constructed once in `ChatNowApp.init()` and lives
///   for the lifetime of the app process (mirrors how `authStore`/`chatStore`
///   are held). There is no symmetric `stop()` because `MessageRepository`
///   exposes no scoped resources to release; the underlying SQLDelight store
///   is closed by the OS when the process exits.
/// - Messages arrive in the order the repository emits them (PENDING last via
///   server_seq COALESCE). We do not re-sort in SwiftUI.
struct OfflineChatRoomView: View {
    let conversationId: String
    let title: String
    let messages: [OfflineMessage]
    let currentUserPhone: String
    let repository: MessageRepository
    let onBack: () -> Void
    let onSendAttachment: (AttachmentPayload) -> Void
    let onMarkRead: (String) -> Void
    let onSendTyping: () -> Void

    @State private var textInput = ""
    @State private var showAttachmentSheet = false
    @State private var showSystemContactPicker = false
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(spacing: 0) {
            if messages.isEmpty {
                Spacer()
                VStack(spacing: 8) {
                    Image(systemName: "message.fill")
                        .font(.system(size: 36))
                        .foregroundColor(.secondary.opacity(0.4))
                    Text("Send a message to start chatting")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                }
                Spacer()
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 4) {
                            ForEach(messages, id: \.id) { message in
                                OfflineMessageBubble(
                                    message: message,
                                    isOwn: message.senderId == currentUserPhone,
                                    onRetry: { retry(message) }
                                )
                                .id(message.id)
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                    }
                    .onChange(of: messages.count) { _, _ in
                        if let last = messages.last {
                            withAnimation {
                                proxy.scrollTo(last.id, anchor: .bottom)
                            }
                            onMarkRead(last.id)
                        }
                    }
                }
            }

            OfflineMessageComposer(
                text: $textInput,
                onSend: { send() },
                onAttachmentTap: { showAttachmentSheet = true },
                isFocused: $isFocused
            )
        }
        .navigationTitle(title)
        .navigationBarBackButtonHidden(true)
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button(action: onBack) {
                    Image(systemName: "chevron.left")
                }
            }
        }
        .background(Color(.systemBackground))
        .sheet(isPresented: $showAttachmentSheet) {
            AttachmentSheetView(
                onLocation: {
                    showAttachmentSheet = false
                    onSendAttachment(AttachmentPayload.Location(
                        latitude: 0.0, longitude: 0.0, name: "Share location", address: nil
                    ))
                },
                onContact: {
                    showAttachmentSheet = false
                    showSystemContactPicker = true
                },
                onPoll: {
                    showAttachmentSheet = false
                    onSendAttachment(AttachmentPayload.Poll(
                        question: "", options: ["Option 1", "Option 2"],
                        isMultipleChoice: false, votes: [:]
                    ))
                }
            )
        }
        .sheet(isPresented: $showSystemContactPicker) {
            SystemContactPickerView(
                onSelect: { contact in
                    showSystemContactPicker = false
                    onSendAttachment(contact)
                },
                onCancel: {
                    showSystemContactPicker = false
                }
            )
        }
    }

    private func send() {
        let trimmed = textInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let body = trimmed
        textInput = ""
        Task {
            _ = try? await repository.sendMessage(conversationId: conversationId, body: body)
        }
    }

    private func retry(_ message: OfflineMessage) {
        Task {
            try? await repository.retryOfflineMessage(clientMessageId: message.id)
        }
    }
}

// MARK: - Message Bubble

struct OfflineMessageBubble: View {
    let message: OfflineMessage
    let isOwn: Bool
    let onRetry: () -> Void

    var body: some View {
        HStack {
            if isOwn { Spacer(minLength: 60) }

            VStack(alignment: isOwn ? .trailing : .leading, spacing: 4) {
                Text(message.body)
                    .font(.body)
                    .foregroundColor(isOwn ? .white : .primary)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(isOwn ? Color.accentColor : Color(.systemGray5))
                    .clipShape(RoundedCorner(
                        radius: 18,
                        corners: isOwn ? [.topLeft, .topRight, .bottomLeft] : [.topLeft, .topRight, .bottomRight]
                    ))

                // Timestamp + status
                HStack(spacing: 4) {
                    Text(formatTime(message.createdAt))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                    if isOwn {
                        statusIcon
                        statusLabel
                    }
                }

                if isOwn && message.status == .failed {
                    Button(action: onRetry) {
                        Label("Retry", systemImage: "arrow.clockwise")
                            .font(.caption2.weight(.medium))
                            .foregroundColor(.red)
                    }
                    .buttonStyle(.plain)
                }
            }

            if !isOwn { Spacer(minLength: 60) }
        }
    }

    @ViewBuilder
    private var statusIcon: some View {
        switch message.status {
        case .pending:
            Image(systemName: "clock")
                .font(.caption2)
                .foregroundColor(.secondary)
        case .sent:
            Image(systemName: "checkmark")
                .font(.caption2)
                .foregroundColor(.secondary)
        case .delivered:
            Image(systemName: "checkmark.circle")
                .font(.caption2)
                .foregroundColor(.secondary)
        case .read:
            Image(systemName: "checkmark.circle.fill")
                .font(.caption2)
                .foregroundColor(.blue)
        case .failed:
            Image(systemName: "exclamationmark.circle.fill")
                .font(.caption2)
                .foregroundColor(.red)
        }
    }

    private var statusLabel: some View {
        Text(message.status.name.lowercased())
            .font(.caption2)
            .foregroundColor(message.status == .failed ? .red : .secondary)
    }

    private func formatTime(_ epochMillis: Int64) -> String {
        // createdAt is millis since epoch; render as HH:mm in local time.
        let date = Date(timeIntervalSince1970: TimeInterval(epochMillis) / 1000)
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm"
        return formatter.string(from: date)
    }
}

// MARK: - Composer

struct OfflineMessageComposer: View {
    @Binding var text: String
    let onSend: () -> Void
    let onAttachmentTap: () -> Void
    @FocusState.Binding var isFocused: Bool

    var body: some View {
        HStack(spacing: 8) {
            Button(action: onAttachmentTap) {
                Image(systemName: "plus.circle.fill")
                    .font(.title2)
                    .foregroundColor(.secondary)
            }

            TextField("Message", text: $text)
                .focused($isFocused)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(Color(.systemGray6))
                .clipShape(Capsule())

            if !text.trimmingCharacters(in: .whitespaces).isEmpty {
                Button(action: onSend) {
                    Image(systemName: "arrow.up.circle.fill")
                        .font(.title2)
                        .foregroundColor(.accentColor)
                }
            }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .background(.regularMaterial)
    }
}
