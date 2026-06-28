import SwiftUI
import SharedLogic

struct ContactPickerView: View {
    let contacts: [UserProfileDto]
    let onContactTap: (UserProfileDto) -> Void
    let onBack: () -> Void
    let onSearch: (String) -> Void

    @State private var searchText = ""

    var body: some View {
        VStack(spacing: 0) {
            // Search bar
            HStack {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(.secondary)
                TextField("Search by phone number", text: $searchText)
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
                    Text("Search by phone number to find users")
                        .font(.caption)
                        .foregroundColor(.secondary.opacity(0.6))
                }
                Spacer()
            } else {
                List(contacts, id: \.phoneNumber) { contact in
                    Button(action: { onContactTap(contact) }) {
                        HStack(spacing: 16) {
                            ZStack {
                                Circle()
                                    .fill(Color(.systemGray5))
                                    .frame(width: 48, height: 48)
                                Text(contact.phoneNumber.suffix(2))
                                    .font(.subheadline.weight(.bold))
                                    .foregroundColor(.secondary)
                            }

                            VStack(alignment: .leading, spacing: 2) {
                                Text(contact.displayName ?? contact.phoneNumber)
                                    .font(.body.weight(.medium))
                                    .foregroundColor(.primary)
                                Text(contact.phoneNumber)
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                }
                .listStyle(.plain)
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
        .background(Color(.systemBackground))
    }
}
