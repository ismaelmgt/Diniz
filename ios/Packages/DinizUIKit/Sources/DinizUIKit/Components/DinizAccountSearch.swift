import SwiftUI
import DinizDomain

/// Face d'un compte qu'on visite : ses œuvres et son aura, ou ses fils de l'Infinite.
public enum ProfileFace: Sendable, Hashable {
    case publicFace, echoesFace
}

/// Ouvre la page d'un compte, d'où qu'on vienne (fil, crédits, messages, recherche).
/// Fournie une fois par l'app : son propre nom ouvre l'onglet Profil, un autre ouvre la page de visite.
public struct DinizProfileOpener: Sendable {
    private let run: @MainActor @Sendable (String, ProfileFace) -> Void

    public init(_ run: @escaping @MainActor @Sendable (String, ProfileFace) -> Void) {
        self.run = run
    }

    @MainActor
    public func callAsFunction(_ handle: String, face: ProfileFace = .publicFace) { run(handle, face) }
}

public extension EnvironmentValues {
    @Entry var dinizOpenProfile = DinizProfileOpener { _, _ in }
}

/// Comptes ouverts depuis la recherche, gardés sur l'appareil (les 8 derniers).
enum RecentAccounts {
    private static let key = "diniz.search.recent"

    static func load() -> [Person] {
        (UserDefaults.standard.array(forKey: key) as? [[String: String]] ?? []).compactMap { item in
            guard let handle = item["handle"], let name = item["name"] else { return nil }
            return Person(handle: handle, displayName: name, avatarURL: item["avatar"].flatMap(URL.init(string:)))
        }
    }

    static func add(_ person: Person) {
        let list = [person] + load().filter { $0.handle != person.handle }
        save(Array(list.prefix(8)))
    }

    /// Retire des récents les comptes supprimés : rien d'un compte disparu ne reste sur l'appareil.
    static func remove(_ handles: Set<String>) {
        save(load().filter { !handles.contains($0.handle) })
    }

    private static func save(_ list: [Person]) {
        UserDefaults.standard.set(list.map { ["handle": $0.handle, "name": $0.displayName, "avatar": $0.avatarURL?.absoluteString ?? ""] }, forKey: key)
    }
}

/// La loupe : chercher un compte par nom ou @identifiant, et retrouver ceux qu'on a ouverts récemment.
public struct DinizAccountSearch: View {
    /// Compte choisi : la recherche se ferme, puis l'app l'ouvre.
    private let onPick: (Person) -> Void
    @Environment(\.dinizPeopleSearch) private var search
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var found: [Person] = []
    @State private var recents = RecentAccounts.load()
    @State private var hasSearched = false
    @FocusState private var focused: Bool

    public init(onPick: @escaping (Person) -> Void) {
        self.onPick = onPick
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            HStack(spacing: DinizSpacing.md) {
                HStack(spacing: DinizSpacing.sm) {
                    Image(systemName: "magnifyingglass").foregroundStyle(DinizPalette.textSecondary)
                    TextField("Nom ou @identifiant", text: $query)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .focused($focused)
                        .submitLabel(.search)
                    if !query.isEmpty {
                        Button { query = "" } label: {
                            Image(systemName: "xmark.circle.fill").foregroundStyle(DinizPalette.textMuted)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Effacer")
                    }
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .padding(.horizontal, DinizSpacing.md)
                .frame(height: 46)
                .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
                Button("Annuler") { dismiss() }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if query.trimmingCharacters(in: .whitespaces).isEmpty {
                        if !recents.isEmpty {
                            section(String(localized: "RÉCENTS"))
                            ForEach(recents, id: \.handle) { row($0) }
                        }
                    } else {
                        section(String(localized: "COMPTES"))
                        ForEach(found, id: \.handle) { row($0) }
                        if hasSearched && found.isEmpty {
                            Text("Aucun compte ne correspond à « \(query) ».")
                                .font(DinizFont.interface(DinizFontSize.body))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .padding(.vertical, DinizSpacing.md)
                        }
                    }
                    Text("On cherche par nom ou @identifiant. Un compte privé apparaît ; son contenu reste réservé à ses abonnés.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.top, DinizSpacing.lg)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.md)
        .background(DinizPalette.background)
        .onAppear { focused = true }
        // Un compte supprimé disparaît aussi des récents (le serveur ne répond pas : on garde, on revérifiera).
        .task { await pruneRecents() }
        .task(id: query) {
            let text = query.trimmingCharacters(in: .whitespaces)
            guard !text.isEmpty else {
                found = []
                hasSearched = false
                return
            }
            try? await Task.sleep(for: .milliseconds(200))
            guard !Task.isCancelled else { return }
            found = await search(text)
            hasSearched = true
        }
    }

    private func pruneRecents() async {
        var gone = Set<String>()
        for person in recents where await search.exists(person.handle) == false {
            gone.insert(person.handle)
        }
        guard !gone.isEmpty else { return }
        RecentAccounts.remove(gone)
        recents.removeAll { gone.contains($0.handle) }
    }

    private func section(_ title: String) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium)).dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.vertical, DinizSpacing.sm)
    }

    private func row(_ person: Person) -> some View {
        Button {
            RecentAccounts.add(person)
            onPick(person)
            dismiss()
        } label: {
            HStack(spacing: DinizSpacing.md) {
                DinizAvatar(url: person.avatarURL, name: person.displayName, size: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(person.displayName).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    Text("@\(person.handle)").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, DinizSpacing.sm)
            .contentShape(Rectangle())
            .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        }
        .buttonStyle(.plain)
    }
}

/// Bouton loupe des en-têtes : ouvre la recherche de comptes, puis le compte choisi.
public struct DinizSearchButton: View {
    @Environment(\.dinizOpenProfile) private var openProfile
    @State private var isSearching = false
    @State private var picked: Person?

    public init() {}

    public var body: some View {
        Button { isSearching = true } label: {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 24, weight: .medium))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Rechercher un compte")
        .fullScreenCover(isPresented: $isSearching, onDismiss: {
            if let person = picked {
                picked = nil
                openProfile(person.handle)
            }
        }) {
            Group {
                DinizAccountSearch { picked = $0 }
            }
            .dinizLayer(.transient)
        }
    }
}
