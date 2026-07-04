import SwiftUI
import SharedLogic

struct ContactPickerView: View {
    let contacts: [ContactItem]
    let onContactTap: (ContactItem) -> Void
    let onInviteTap: (ContactItem) -> Void
    let onBack: () -> Void
    let onSearch: (String) -> Void

    @State private var searchText = ""

    private var onChatNow: [ContactItem] { contacts.filter { $0.isRegistered } }
    private var invite: [ContactItem] { contacts.filter { !$0.isRegistered } }

    var body: some View {
        VStack(spacing: 0) {
            // Search bar
            HStack {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(.secondary)
                TextField("Search by name or phone number", text: $searchText)
                    .onChange(of: searchText) { _, newValue in
                        onSearch(newValue)
                    }
            }
            .padding(12)
            .background(Color(.systemGray6))
            .cornerRadius(12)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)

            if contacts.isEmpty {
                Spacer()
                VStack(spacing: 8) {
                    Image(systemName: "person.fill")
                        .font(.system(size: 40))
                        .foregroundColor(.secondary.opacity(0.4))
                    Text("No contacts found")
                        .foregroundColor(.secondary)
                    Text("Search by name or phone number to find users")
                        .font(.caption)
                        .foregroundColor(.secondary.opacity(0.6))
                }
                Spacer()
            } else {
                List {
                    if !onChatNow.isEmpty {
                        Section(header: Text("On ChatNow")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.accentColor)
                        ) {
                            ForEach(onChatNow, id: \.phoneNumber) { contact in
                                Button(action: { onContactTap(contact) }) {
                                    ContactRowView(contact: contact, isRegistered: true)
                                }
                                .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                            }
                        }
                    }

                    if !invite.isEmpty {
                        Section(header: Text("Invite")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.accentColor)
                        ) {
                            ForEach(invite, id: \.phoneNumber) { contact in
                                Button(action: { onInviteTap(contact) }) {
                                    ContactRowView(contact: contact, isRegistered: false)
                                }
                                .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                            }
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
        }
        .navigationTitle("New Chat")
        .navigationBarBackButtonHidden(true)
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button(action: onBack) {
                    Image(systemName: "chevron.left")
                }
            }
        }
        .background(Color(.systemGroupedBackground))
    }
}

// MARK: - Contact Row

struct ContactRowView: View {
    let contact: ContactItem
    let isRegistered: Bool

    var body: some View {
        HStack(spacing: 16) {
            ZStack {
                Circle()
                    .fill(isRegistered ? Color.accentColor.opacity(0.2) : Color(.systemGray5))
                    .frame(width: 48, height: 48)
                Text(String(contact.displayName.prefix(1)).uppercased())
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(isRegistered ? .accentColor : .secondary)
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(contact.displayName)
                    .font(.body.weight(.medium))
                    .foregroundColor(.primary)
                Text(contact.phoneNumber)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            Spacer()

            if isRegistered {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundColor(.accentColor)
                    .font(.caption)
            } else {
                Text("Invite")
                    .font(.caption.weight(.medium))
                    .foregroundColor(.accentColor)
            }
        }
    }
}
