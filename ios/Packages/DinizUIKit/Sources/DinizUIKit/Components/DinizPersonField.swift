import SwiftUI
import DinizDomain

/// Recherche de comptes fournie une fois par l'app (à la racine) : chaque champ « personne » s'en sert.
public struct DinizPeopleSearch: Sendable {
    private let run: @Sendable (String) async -> [Person]
    private let check: @Sendable (String) async -> Bool?

    /// - Parameter exists: ce compte existe-t-il encore ? `false` : supprimé ; `nil` : on ne sait pas (hors ligne).
    public init(_ run: @escaping @Sendable (String) async -> [Person], exists: @escaping @Sendable (String) async -> Bool? = { _ in nil }) {
        self.run = run
        self.check = exists
    }

    public func callAsFunction(_ query: String) async -> [Person] { await run(query) }

    /// Le compte de cet identifiant existe-t-il encore ? `nil` si le serveur ne répond pas.
    public func exists(_ handle: String) async -> Bool? { await check(handle) }
}

public extension EnvironmentValues {
    @Entry var dinizPeopleSearch = DinizPeopleSearch { _ in [] }
}

/// Champ « personne » : on tape un nom ou un @identifiant, DINIZ propose les comptes qui correspondent.
/// Le champ garde l'identifiant choisi (sans @).
public struct DinizPersonField: View {
    @Binding private var handle: String
    private let placeholder: String
    @Environment(\.dinizPeopleSearch) private var search
    @State private var people: [Person] = []
    @FocusState private var focused: Bool

    public init(_ placeholder: String = String(localized: "Nom ou @identifiant"), handle: Binding<String>) {
        self.placeholder = placeholder
        _handle = handle
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                Text("@").foregroundStyle(DinizPalette.textMuted)
                TextField(placeholder, text: $handle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .textContentType(.username)
                    .focused($focused)
                    .submitLabel(.done)
            }
            .font(DinizFont.interface(DinizFontSize.bodyLarge))
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 46)
            if focused && !people.isEmpty {
                ForEach(people, id: \.handle) { person in
                    Button {
                        handle = person.handle
                        people = []
                        focused = false
                    } label: {
                        HStack(spacing: DinizSpacing.md) {
                            DinizAvatar(url: person.avatarURL, name: person.displayName, size: 30)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(person.displayName).font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                                Text("@\(person.handle)").font(DinizFont.interface(DinizFontSize.caption))
                                    .foregroundStyle(DinizPalette.textSecondary)
                            }
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.horizontal, DinizSpacing.md)
                        .padding(.vertical, DinizSpacing.sm)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .overlay(alignment: .top) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                }
            }
        }
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
        .task(id: handle) {
            let query = handle.trimmingCharacters(in: .whitespaces)
            guard focused, !query.isEmpty else {
                people = []
                return
            }
            try? await Task.sleep(for: .milliseconds(200))
            guard !Task.isCancelled else { return }
            let found = await search(query)
            // Rien à proposer si la saisie est déjà exactement l'identifiant trouvé.
            people = found.count == 1 && found[0].handle == query.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "@")) ? [] : found
        }
        .onChange(of: focused) { _, isFocused in if !isFocused { people = [] } }
    }
}
