import SwiftUI
import Contacts
import SharedLogic

// MARK: - SwiftUI route (mirrors shared ChatScreen)

enum ChatRoute: Hashable {
    case contactPicker
    case chatRoom(conversationId: String, title: String)
}

// MARK: - SwiftUI observation bridge

@MainActor
final class AuthObserver: ObservableObject {
    @Published private(set) var state: AuthState = AuthState.Unauthenticated()
    @Published private(set) var isLoading = false

    private var stateTask: Task<Void, Never>?
    private var loadingTask: Task<Void, Never>?

    func observe(_ store: AuthStore) {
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

/// Holder for the current user's phone number so the offline `MessageRepository`
/// (constructed once at app init, before auth) can read it lazily at send time.
final class CurrentUserHolder {
    var phone: String?
}

/// Bridges the offline `MessageRepository.offlineMessages` StateFlow into a
/// `@Published` map of `conversationId -> [OfflineMessage]`, grouped by thread.
/// `OfflineMessage` rows arrive already sorted by the repository (PENDING last
/// via server_seq COALESCE); we do not re-sort here.
@MainActor
final class OfflineMessageObserver: ObservableObject {
    @Published private(set) var messagesByConversation: [String: [OfflineMessage]] = [:]

    private var task: Task<Void, Never>?

    func observe(_ repository: MessageRepository) {
        task?.cancel()
        task = Task { [weak self] in
            for await all in repository.offlineMessages {
                guard let self else { return }
                self.messagesByConversation = Dictionary(grouping: all, by: { $0.conversationId })
            }
        }
    }

    func stop() {
        task?.cancel()
        task = nil
    }
}

// MARK: - App entry point

@main
struct ChatNowApp: App {
    @StateObject private var authObserver = AuthObserver()
    @StateObject private var chatObserver = ChatObserver()
    @StateObject private var offlineMessageObserver = OfflineMessageObserver()
    private let authStore: AuthStore
    private let chatStore: ChatStore
    private let messageRepository: MessageRepository
    private let currentUser = CurrentUserHolder()

    init() {
        let storage = TokenStorage()
        let authRepo = AuthRepository(
            serverUrl: getPlatform().defaultServerUrl,
            storage: storage,
            client: AuthRepository.companion.defaultClient()
        )
        let biometricAuth = IosBiometricAuth()
        authStore = AuthStore(repository: authRepo, biometricAuth: biometricAuth)
        authStore.start()

        let chatRepo = ChatRepository(
            serverUrl: getPlatform().defaultServerUrl,
            getAccessToken: { authRepo.getAccessToken() },
            client: ChatRepository.companion.defaultClient()
        )
        let chatWsClient = ChatWebSocketClient(
            serverUrl: getPlatform().defaultServerUrl,
            getAccessToken: { authRepo.getAccessToken() }
        )
        chatStore = ChatStore(repository: chatRepo, webSocketClient: chatWsClient)
        chatStore.start()

        let offlineStore = createOfflineMessageStore()
        let nowMillisProvider: () -> SharedLogic.KotlinLong = {
            SharedLogic.KotlinLong(longLong: Int64(Date().timeIntervalSince1970 * 1000))
        }
        messageRepository = MessageRepository(
            offlineStore: offlineStore,
            currentUserId: { [weak currentUser] in currentUser?.phone },
            idGenerator: { generateUlidDefault() },
            nowMillis: nowMillisProvider
        )
    }

    var body: some Scene {
        WindowGroup {
            ContentView(
                authStore: authStore,
                authObserver: authObserver,
                chatStore: chatStore,
                chatObserver: chatObserver,
                messageRepository: messageRepository,
                offlineMessageObserver: offlineMessageObserver,
                currentUser: currentUser
            )
            .onAppear {
                authObserver.observe(authStore)
                chatObserver.observe(chatStore)
                offlineMessageObserver.observe(messageRepository)
            }
            .onDisappear {
                authObserver.stop()
                chatObserver.stop()
                offlineMessageObserver.stop()
            }
        }
    }
}

// MARK: - ContentView

struct ContentView: View {
    let authStore: AuthStore
    @ObservedObject var authObserver: AuthObserver
    let chatStore: ChatStore
    @ObservedObject var chatObserver: ChatObserver
    let messageRepository: MessageRepository
    @ObservedObject var offlineMessageObserver: OfflineMessageObserver
    let currentUser: CurrentUserHolder

    @State private var phone = ""
    @State private var isRecovery = false

    var body: some View {
        switch onEnum(of: authObserver.state) {
        case .unauthenticated:
            PhoneInputView(
                phone: $phone,
                isRecovery: $isRecovery,
                isLoading: authObserver.isLoading,
                onSubmit: { authStore.submitPhone(phone: phone, isRecovery: isRecovery) }
            )

        case .loggingIn:
            LoadingView(message: "Signing you in\u{2026}")

        case .biometricRequired(let data):
            BiometricPromptView(
                phoneNumber: data.phoneNumber,
                onAuthenticate: { authStore.authenticateWithBiometrics() },
                onSkip: { authStore.goBack() }
            )

        case .authenticated(let data):
            MainChatView(
                phoneNumber: data.phoneNumber,
                chatStore: chatStore,
                chatObserver: chatObserver,
                messageRepository: messageRepository,
                offlineMessageObserver: offlineMessageObserver,
                currentUser: currentUser
            )

        case .error(let data):
            PhoneInputView(
                phone: $phone,
                isRecovery: $isRecovery,
                isLoading: false,
                error: data.message,
                onSubmit: { authStore.submitPhone(phone: phone, isRecovery: isRecovery) }
            )
        }
    }
}

// MARK: - Main Chat View (NavigationStack with back-stack support)

struct MainChatView: View {
    let phoneNumber: String
    let chatStore: ChatStore
    @ObservedObject var chatObserver: ChatObserver
    let messageRepository: MessageRepository
    @ObservedObject var offlineMessageObserver: OfflineMessageObserver
    let currentUser: CurrentUserHolder
    @State private var path = NavigationPath()
    @State private var inviteShareItem: InviteShareItem?

    /// When the system (swipe gesture) pops the stack we need to sync the store.
    private func popStoreIfNeeded() {
        let rootCount = 1 // ConversationList is always the root on the KMP back stack
        let storeDepth = chatObserver.state.backStack.count
        if path.count + rootCount < storeDepth {
            chatStore.popBackStack()
        }
    }

    private func openContactPicker() {
        chatStore.navigateToContactPicker()
        chatStore.loadContacts()
        path.append(ChatRoute.contactPicker)
    }

    private func requestContactsThenOpenPicker() {
        let status = CNContactStore.authorizationStatus(for: .contacts)
        if status == .notDetermined {
            CNContactStore().requestAccess(for: .contacts) { _, _ in
                DispatchQueue.main.async {
                    openContactPicker()
                }
            }
        } else {
            openContactPicker()
        }
    }

    var body: some View {
        NavigationStack(path: $path) {
            ConversationListView(
                conversations: chatObserver.state.conversations,
                onConversationTap: { conversation in
                    chatStore.navigateToChatRoom(conversationId: conversation.id)
                    path.append(
                        ChatRoute.chatRoom(
                            conversationId: conversation.id,
                            title: conversation.name ?? conversation.participants.first ?? "Chat"
                        )
                    )
                },
                onFabTap: {
                    requestContactsThenOpenPicker()
                }
            )
            .navigationDestination(for: ChatRoute.self) { route in
                switch route {
                case .contactPicker:
                    ContactPickerView(
                        contacts: chatObserver.state.contacts,
                        onContactTap: { contact in
                            chatStore.createConversation(participantPhone: contact.phoneNumber)
                        },
                        onInviteTap: { contact in
                            inviteShareItem = InviteShareItem(
                                message: "Join me on ChatNow: \(contact.displayName)"
                            )
                        },
                        onBack: {
                            chatStore.popBackStack()
                            path.removeLast()
                        },
                        onSearch: { chatStore.searchContacts(query: $0) }
                    )

                case .chatRoom(let conversationId, let title):
                    OfflineChatRoomView(
                        conversationId: conversationId,
                        title: title,
                        messages: offlineMessageObserver.messagesByConversation[conversationId] ?? [],
                        currentUserPhone: phoneNumber,
                        repository: messageRepository,
                        onBack: {
                            chatStore.popBackStack()
                            path.removeLast()
                        },
                        onSendAttachment: { attachment in
                            chatStore.sendMessage(conversationId: conversationId, text: nil, attachments: [attachment])
                        },
                        onMarkRead: { messageId in
                            chatStore.markRead(conversationId: conversationId, messageId: messageId)
                        },
                        onSendTyping: {
                            chatStore.sendTyping(conversationId: conversationId)
                        }
                    )
                }
            }
        }
        .onAppear {
            currentUser.phone = phoneNumber
        }
        .onDisappear {
            currentUser.phone = nil
        }
        .onChange(of: path.count) { _, _ in
            popStoreIfNeeded()
        }
        .sheet(item: $inviteShareItem) { item in
            ShareSheetView(activityItems: [item.message])
        }
    }
}

struct InviteShareItem: Identifiable {
    let id = UUID()
    let message: String
}

// MARK: - Phone Input

struct PhoneInputView: View {
    @Binding var phone: String
    @Binding var isRecovery: Bool
    var isLoading = false
    var error: String? = nil
    var onSubmit: () -> Void

    var body: some View {
        VStack(spacing: 24) {
            Spacer()

            Image(systemName: "message.fill")
                .font(.system(size: 48))
                .foregroundStyle(
                    LinearGradient(
                        colors: [.accentColor, .cyan],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )

            VStack(spacing: 4) {
                Text("ChatNow")
                    .font(.largeTitle)
                    .fontWeight(.bold)
                Text("Enter your phone number to continue")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
            }

            if let error {
                Text(error)
                    .font(.caption)
                    .foregroundColor(.red)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
            }

            TextField("Phone number", text: $phone)
                .keyboardType(.phonePad)
                .textContentType(.telephoneNumber)
                .padding()
                .background(Color(.systemGray6))
                .cornerRadius(12)
                .padding(.horizontal, 32)

            Toggle(isOn: $isRecovery) {
                Text("This is a new device (recovery mode)")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            .padding(.horizontal, 32)
            .tint(.accentColor)

            Button(action: onSubmit) {
                if isLoading {
                    ProgressView()
                        .progressViewStyle(CircularProgressViewStyle(tint: .white))
                } else {
                    Text(isRecovery ? "Recover Account" : "Continue")
                        .fontWeight(.semibold)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 56)
            .background(phone.isEmpty ? Color.gray.opacity(0.3) : Color.accentColor)
            .foregroundColor(.white)
            .cornerRadius(16)
            .padding(.horizontal, 32)
            .disabled(phone.isEmpty || isLoading)

            Text("Your account is secured with two-factor authentication")
                .font(.caption2)
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 40)

            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemBackground))
    }
}

// MARK: - Loading

struct LoadingView: View {
    let message: String

    var body: some View {
        VStack(spacing: 16) {
            ProgressView()
                .scaleEffect(1.5)
            Text(message)
                .font(.subheadline)
                .foregroundColor(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemBackground))
    }
}

// MARK: - Biometric Prompt

struct BiometricPromptView: View {
    let phoneNumber: String
    let onAuthenticate: () -> Void
    let onSkip: () -> Void

    var body: some View {
        VStack(spacing: 24) {
            Spacer()

            Image(systemName: "message.fill")
                .font(.system(size: 56))
                .foregroundStyle(Color.accentColor)

            VStack(spacing: 4) {
                Text("Welcome back")
                    .font(.title)
                    .fontWeight(.bold)
                Text(phoneNumber)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                Text("Authenticate to sign in instantly")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .padding(.top, 4)
            }

            Button(action: onAuthenticate) {
                Text("Sign in")
                    .fontWeight(.semibold)
                    .frame(maxWidth: .infinity)
                    .frame(height: 56)
            }
            .background(Color.accentColor)
            .foregroundColor(.white)
            .cornerRadius(16)
            .padding(.horizontal, 32)

            Button(action: onSkip) {
                Text("Use a different account")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemBackground))
    }
}
