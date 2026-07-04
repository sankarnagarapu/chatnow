import Foundation
import SharedLogic

// MARK: - SwiftUI observation bridge for ChatStore

@MainActor
final class ChatObserver: ObservableObject {
    @Published private(set) var state: ChatState
    @Published private(set) var isLoading = false

    private var stateTask: Task<Void, Never>?
    private var loadingTask: Task<Void, Never>?

    init() {
        state = initialChatState()
    }

    func observe(_ store: ChatStore) {
        stateTask = Task { [weak self] in
            for await s in store.state {
                self?.state = s
            }
        }
        loadingTask = Task { [weak self] in
            for await l in store.isLoading {
                self?.isLoading = l.boolValue
            }
        }
    }

    func stop() {
        stateTask?.cancel()
        loadingTask?.cancel()
        stateTask = nil
        loadingTask = nil
    }
}

// MARK: - Helpers for converting Kotlin data to Swift

extension ConversationDto {
    var displayName: String {
        name ?? participants.first ?? "Unknown"
    }

    var lastMessagePreview: String {
        lastMessage?.text ?? "Tap to start chatting"
    }
}

extension MessageDto {
    var shortTime: String {
        let parts = createdAt.split(separator: "T")
        guard parts.count >= 2 else { return createdAt }
        return String(parts[1].prefix(5))
    }
}
