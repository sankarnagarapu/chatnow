import SwiftUI
import SharedLogic

struct ConversationListView: View {
    let conversations: [ConversationDto]
    let onConversationTap: (ConversationDto) -> Void
    let onFabTap: () -> Void

    var body: some View {
        ZStack {
            if conversations.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "message.fill")
                        .font(.system(size: 48))
                        .foregroundColor(.secondary.opacity(0.4))
                    Text("No conversations yet")
                        .foregroundColor(.secondary)
                    Text("Tap + to start a new chat")
                        .font(.caption)
                        .foregroundColor(.secondary.opacity(0.6))
                }
            } else {
                List(conversations, id: \.id) { conversation in
                    Button(action: { onConversationTap(conversation) }) {
                        ConversationRow(conversation: conversation)
                    }
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .listRowSeparator(.hidden)
                }
                .listStyle(.plain)
            }

            // FAB
            VStack {
                Spacer()
                HStack {
                    Spacer()
                    Button(action: onFabTap) {
                        Image(systemName: "plus")
                            .font(.title2.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(width: 56, height: 56)
                            .background(Color.accentColor)
                            .clipShape(Circle())
                            .shadow(radius: 4)
                    }
                    .padding(16)
                }
            }
        }
        .navigationTitle("ChatNow")
        .background(Color(.systemBackground))
    }
}

struct ConversationRow: View {
    let conversation: ConversationDto

    var body: some View {
        HStack(spacing: 16) {
            // Avatar
            ZStack {
                Circle()
                    .fill(Color.accentColor.opacity(0.2))
                    .frame(width: 56, height: 56)
                Text(conversation.displayName.prefix(2).uppercased())
                    .font(.headline)
                    .foregroundColor(.accentColor)
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(conversation.displayName)
                    .font(.body.weight(.semibold))
                    .foregroundColor(.primary)

                Text(conversation.lastMessagePreview)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }

            Spacer()

            VStack(alignment: .trailing, spacing: 4) {
                if let lastMsg = conversation.lastMessage {
                    Text(lastMsg.shortTime)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }

                if conversation.unreadCount > 0 {
                    Text("\(conversation.unreadCount)")
                        .font(.caption2.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(Color.accentColor)
                        .clipShape(Capsule())
                }
            }
        }
        .padding(.vertical, 4)
    }
}
