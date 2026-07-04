import SwiftUI
import SharedLogic

struct ChatRoomView: View {
    let conversationId: String
    let title: String
    let messages: [MessageDto]
    let currentUserPhone: String
    let onBack: () -> Void
    let onSendMessage: (String) -> Void
    let onSendAttachment: (AttachmentPayload) -> Void
    let onMarkRead: (String) -> Void
    let onSendTyping: () -> Void

    @State private var textInput = ""
    @State private var showAttachmentSheet = false
    @State private var showSystemContactPicker = false
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(spacing: 0) {
            // Messages list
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
                                MessageBubbleView(
                                    message: message,
                                    isOwn: message.senderPhone == currentUserPhone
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

            // Composer
            MessageComposerView(
                text: $textInput,
                onSend: {
                    let trimmed = textInput.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !trimmed.isEmpty else { return }
                    onSendMessage(trimmed)
                    textInput = ""
                },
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
}

// MARK: - Message Bubble

struct MessageBubbleView: View {
    let message: MessageDto
    let isOwn: Bool

    var body: some View {
        HStack {
            if isOwn { Spacer(minLength: 60) }

            VStack(alignment: isOwn ? .trailing : .leading, spacing: 4) {
                if let text = message.text {
                    Text(text)
                        .font(.body)
                        .foregroundColor(isOwn ? .white : .primary)
                }

                // Attachments
                ForEach(message.attachments, id: \.id) { attachment in
                    AttachmentContentView(attachment: attachment, isOwn: isOwn)
                }

                // Timestamp
                HStack(spacing: 4) {
                    Text(message.shortTime)
                        .font(.caption2)
                        .foregroundColor(isOwn ? .white.opacity(0.6) : .secondary)
                    if isOwn {
                        Image(systemName: "checkmark")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(isOwn ? Color.accentColor : Color(.systemGray5))
            .clipShape(RoundedCorner(radius: 18, corners: isOwn ? [.topLeft, .topRight, .bottomLeft] : [.topLeft, .topRight, .bottomRight]))

            if !isOwn { Spacer(minLength: 60) }
        }
    }
}

// MARK: - Attachment Content

struct AttachmentContentView: View {
    let attachment: AttachmentDto
    let isOwn: Bool

    var body: some View {
        Group {
            switch onEnum(of: attachment.payload) {
            case .location(let data):
                HStack(spacing: 6) {
                    Image(systemName: "location.fill")
                        .font(.caption)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(data.name ?? "📍 Location")
                            .font(.caption.weight(.medium))
                        Text("\(data.latitude), \(data.longitude)")
                            .font(.caption2)
                    }
                }
            case .contact(let data):
                HStack(spacing: 6) {
                    Image(systemName: "person.fill")
                        .font(.caption)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(data.displayName)
                            .font(.caption.weight(.medium))
                        Text(data.phoneNumber)
                            .font(.caption2)
                    }
                }
            case .poll(let data):
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Image(systemName: "chart.bar.fill")
                            .font(.caption)
                        Text(data.question)
                            .font(.caption.weight(.medium))
                    }
                    ForEach(Array(data.options.enumerated()), id: \.offset) { index, option in
                        Text(option)
                            .font(.caption)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color(.systemGray4))
                            .cornerRadius(8)
                    }
                }
            }
        }
        .foregroundColor(isOwn ? .white : .primary)
    }
}

// MARK: - Message Composer

struct MessageComposerView: View {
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

// MARK: - Attachment Sheet

struct AttachmentSheetView: View {
    let onLocation: () -> Void
    let onContact: () -> Void
    let onPoll: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Text("Share")
                .font(.title3.weight(.bold))
                .padding(.top, 24)

            Button(action: onLocation) {
                Label("Location", systemImage: "location.fill")
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
            }
            .foregroundColor(.accentColor)

            Divider().padding(.horizontal)

            Button(action: onContact) {
                Label("Contact", systemImage: "person.fill")
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
            }
            .foregroundColor(.accentColor)

            Divider().padding(.horizontal)

            Button(action: onPoll) {
                Label("Poll", systemImage: "chart.bar.fill")
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
            }
            .foregroundColor(.accentColor)

            Spacer()
        }
        .padding(.horizontal, 24)
        .presentationDetents([.medium])
    }
}

// MARK: - Shape helper

struct RoundedCorner: Shape {
    var radius: CGFloat
    var corners: UIRectCorner

    func path(in rect: CGRect) -> Path {
        let path = UIBezierPath(
            roundedRect: rect,
            byRoundingCorners: corners,
            cornerRadii: CGSize(width: radius, height: radius)
        )
        return Path(path.cgPath)
    }
}
