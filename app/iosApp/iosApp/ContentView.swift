import SwiftUI
import SharedLogic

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

// MARK: - App entry point

@main
struct ChatNowApp: App {
    @StateObject private var authObserver = AuthObserver()
    @StateObject private var chatObserver = ChatObserver()
    private let authStore: AuthStore
    private let chatStore: ChatStore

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
        chatStore = ChatStore(repository: chatRepo)
        chatStore.start()
    }

    var body: some Scene {
        WindowGroup {
            ContentView(
                authStore: authStore,
                authObserver: authObserver,
                chatStore: chatStore,
                chatObserver: chatObserver
            )
            .onAppear {
                authObserver.observe(authStore)
                chatObserver.observe(chatStore)
            }
            .onDisappear {
                authObserver.stop()
                chatObserver.stop()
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
            LoadingView(message: "Signing you in\u2026")

        case .biometricRequired(let data):
            BiometricPromptView(
                phoneNumber: data.phoneNumber,
                onAuthenticate: { authStore.authenticateWithBiometrics() },
                onSkip: { authStore.goBack() }
            )

        case .authenticated(let data):
            NavigationStack {
                MainChatView(
                    phoneNumber: data.phoneNumber,
                    chatStore: chatStore,
                    chatObserver: chatObserver,
                    onLogout: { authStore.logout() }
                )
            }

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

// MARK: - Main Chat View

struct MainChatView: View {
    let phoneNumber: String
    let chatStore: ChatStore
    @ObservedObject var chatObserver: ChatObserver
    let onLogout: () -> Void

    var body: some View {
        switch onEnum(of: chatObserver.state.screen) {
        case .conversationList:
            ConversationListView(
                conversations: chatObserver.state.conversations,
                onConversationTap: { conversation in
                    chatStore.navigateToChatRoom(conversationId: conversation.id)
                },
                onFabTap: { chatStore.navigateToContactPicker() }
            )

        case .contactPicker:
            ContactPickerView(
                contacts: chatObserver.state.contacts,
                onContactTap: { contact in
                    chatStore.createConversation(participantPhone: contact.phoneNumber)
                },
                onBack: { chatStore.navigateToConversationList() },
                onSearch: { chatStore.searchContacts(query: $0) }
            )

        case .chatRoom(let screen):
            ChatRoomView(
                conversationId: screen.conversationId,
                title: screen.title,
                messages: chatObserver.state.messages[screen.conversationId] ?? [],
                currentUserPhone: phoneNumber,
                onBack: { chatStore.navigateToConversationList() },
                onSendMessage: { text in
                    chatStore.sendMessage(conversationId: screen.conversationId, text: text, attachments: [])
                },
                onSendAttachment: { attachment in
                    chatStore.sendMessage(conversationId: screen.conversationId, text: nil, attachments: [attachment])
                },
                onMarkRead: { messageId in
                    chatStore.markRead(conversationId: screen.conversationId, messageId: messageId)
                },
                onSendTyping: {
                    chatStore.sendTyping(conversationId: screen.conversationId)
                }
            )
        }
    }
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
