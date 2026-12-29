import SwiftUI
import DinizDomain
import DinizUIKit

/// Partager une œuvre dans la messagerie (« Envoyer à… ») : l'œuvre en tête, les visages de ses conversations récentes
/// (ou de ceux qu'on cherche) à cocher, un mot facultatif, puis « Envoyer ». L'œuvre part en message, avec sa carte,
/// dans chaque conversation choisie. Sans personne de choisi : l'envoyer par une autre app.
public struct ShareWorkSheet: View {
    let center: MessagesCenter
    let work: DinizSharedWork
    let onDone: () -> Void
    @Environment(\.dinizPeopleSearch) private var search
    @State private var query = ""
    @State private var people: [Person] = []
    /// Les destinataires cochés, dans l'ordre où on les a choisis.
    @State private var picked: [Target] = []
    @State private var note = ""
    @State private var isSending = false
    @State private var sentTo: [Target] = []
    @State private var message: String?

    /// Une conversation existante, ou une personne avec qui en ouvrir une.
    struct Target: Hashable, Identifiable {
        let id: String
        let name: String
        let avatarURL: URL?
        let conversationID: String?
        let handle: String?
        /// Un groupe se montre en carré arrondi, avec sa photo à lui (jamais le visage d'un membre).
        var isGroup = false
    }

    public init(center: MessagesCenter, work: DinizSharedWork, onDone: @escaping () -> Void) {
        self.center = center
        self.work = work
        self.onDone = onDone
    }

    public var body: some View {
        VStack(spacing: 0) {
            header
            if sentTo.isEmpty {
                searchField
                ScrollView {
                    grid
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.top, DinizSpacing.md)
                        .padding(.bottom, DinizSpacing.xl)
                }
                .scrollDismissesKeyboard(.interactively)
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if !picked.isEmpty || work.link != nil || message != nil { bottomBar }
                }
            } else {
                sent
            }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .background(DinizPalette.background.ignoresSafeArea())
        .task { await center.load(.all) }
        .task(id: query) {
            let text = query.trimmingCharacters(in: CharacterSet(charactersIn: "@ "))
            guard !text.isEmpty else {
                people = []
                return
            }
            try? await Task.sleep(for: .milliseconds(250))
            people = await search(text)
        }
        .dinizSwipeDownClosesKeyboard()
    }

    // MARK: - En tête : l'œuvre qu'on envoie

    private var header: some View {
        HStack(spacing: DinizSpacing.md) {
            if work.image != nil || work.imageURL != nil {
                // L'œuvre elle-même, en tout petit : on voit ce qu'on envoie.
                cover
                    .frame(width: 42, height: 52)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                    .overlay(RoundedRectangle(cornerRadius: 6).stroke(DinizPalette.border, lineWidth: 0.5))
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text("Envoyer à…")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge + 2, weight: .semibold))
                Text(workLine)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .lineLimit(1)
            }
            Spacer(minLength: DinizSpacing.sm)
            Text("Fermer")
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .onTapGesture(perform: onDone)
                .accessibilityAddTraits(.isButton)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.lg)
        .padding(.bottom, DinizSpacing.md)
    }

    @ViewBuilder
    private var cover: some View {
        if let image = work.image {
            Image(uiImage: image).resizable().scaledToFill()
        } else if let url = work.imageURL {
            AsyncImage(url: url) { image in
                image.resizable().scaledToFill()
            } placeholder: {
                DinizPalette.surface
            }
        }
    }

    private var workLine: String {
        let title = work.title.components(separatedBy: "\n").first?.trimmingCharacters(in: .whitespaces) ?? ""
        let parts = [title.isEmpty ? "" : "« \(title) »", work.creatorHandle.isEmpty ? "" : "@\(work.creatorHandle)"]
        let line = parts.filter { !$0.isEmpty }.joined(separator: " · ")
        return line.isEmpty ? String(localized: "Ton œuvre, avec sa carte") : line
    }

    private var searchField: some View {
        HStack(spacing: DinizSpacing.sm) {
            Image(systemName: "magnifyingglass").foregroundStyle(DinizPalette.textSecondary)
            TextField(String(localized: "Cherche un nom ou un @"), text: $query)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            if !query.isEmpty {
                Image(systemName: "xmark.circle.fill")
                    .foregroundStyle(DinizPalette.textMuted)
                    .onTapGesture { query = "" }
                    .accessibilityLabel(String(localized: "Effacer la recherche"))
                    .accessibilityAddTraits(.isButton)
            }
        }
        .padding(.horizontal, DinizSpacing.md)
        .frame(height: 44)
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
        .padding(.horizontal, DinizSpacing.xl)
    }

    // MARK: - Les visages à cocher

    private var targets: [Target] {
        if query.trimmingCharacters(in: .whitespaces).isEmpty {
            // Là où je peux écrire : pas les groupes que je ne fais que lire.
            return center.conversations(.all).filter { !$0.isRequest && $0.canWrite }.prefix(16).map { conversation in
                let isGroup = conversation.kind != .direct
                return Target(
                    id: "c:" + conversation.id, name: conversation.title,
                    avatarURL: isGroup ? conversation.photoURL : conversation.avatars.first?.avatarURL,
                    conversationID: conversation.id, handle: nil, isGroup: isGroup
                )
            }
        }
        return people.map { person in
            Target(
                id: "p:" + person.handle, name: person.displayName.isEmpty ? "@\(person.handle)" : person.displayName,
                avatarURL: person.avatarURL, conversationID: nil, handle: person.handle
            )
        }
    }

    @ViewBuilder
    private var grid: some View {
        let shown = targets
        if shown.isEmpty {
            Text(query.isEmpty ? String(localized: "Pas encore de conversation. Cherche quelqu'un par son nom ou son @.") : String(localized: "Personne à ce nom."))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, DinizSpacing.sm)
                .padding(.top, DinizSpacing.lg)
        } else {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: DinizSpacing.sm, alignment: .top), count: 4), spacing: DinizSpacing.lg) {
                ForEach(shown) { target in face(target) }
            }
        }
    }

    private func face(_ target: Target) -> some View {
        let isPicked = picked.contains(target)
        return VStack(spacing: 6) {
            portrait(target)
                .padding(3)
                .overlay {
                    // L'anneau suit la forme du portrait.
                    RoundedRectangle(cornerRadius: target.isGroup ? 19 : 33).stroke(DinizPalette.textPrimary, lineWidth: isPicked ? 2 : 0)
                }
                .overlay(alignment: .bottomTrailing) {
                    if isPicked {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(DinizPalette.onPrimary)
                            .frame(width: 22, height: 22)
                            .background(Circle().fill(DinizPalette.textPrimary))
                            .overlay(Circle().stroke(DinizPalette.background, lineWidth: 2))
                    }
                }
            Text(target.name)
                .font(DinizFont.interface(DinizFontSize.caption, weight: isPicked ? .semibold : .regular))
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .frame(maxWidth: .infinity)
        }
        .contentShape(Rectangle())
        .onTapGesture {
            if let index = picked.firstIndex(of: target) { picked.remove(at: index) } else { picked.append(target) }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isPicked ? [.isButton, .isSelected] : .isButton)
    }

    @ViewBuilder
    private func portrait(_ target: Target) -> some View {
        if target.isGroup {
            GroupAvatar(title: target.name, photoURL: target.avatarURL, size: 60)
        } else {
            DinizAvatar(url: target.avatarURL, name: target.name, size: 60)
        }
    }

    // MARK: - En bas : envoyer, ou partager ailleurs

    private var bottomBar: some View {
        VStack(spacing: DinizSpacing.md) {
            if let message {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            if picked.isEmpty {
                // « Copier le lien » est déjà dans le panneau de l'œuvre : ici, seulement les autres apps.
                HStack(spacing: DinizSpacing.xl) {
                    if let link = work.link {
                        ShareLink(item: link) {
                            elsewhereLabel(icon: "square.and.arrow.up", title: String(localized: "Autres apps"))
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer()
                }
            } else {
                TextField(String(localized: "Un mot avec l'œuvre (facultatif)"), text: $note, axis: .vertical)
                    .lineLimit(1...4)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .padding(.horizontal, DinizSpacing.md)
                    .padding(.vertical, 11)
                    .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
                Button { Task { await send() } } label: {
                    ZStack {
                        if isSending {
                            ProgressView().tint(DinizPalette.onPrimary)
                        } else {
                            Text(picked.count == 1 ? String(localized: "Envoyer") : String(localized: "Envoyer à \(picked.count)"))
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        }
                    }
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                }
                .buttonStyle(.plain)
                .disabled(isSending)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, DinizSpacing.md)
        .background(DinizPalette.background)
        .overlay(alignment: .top) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        .animation(.easeOut(duration: 0.2), value: picked.isEmpty)
    }

    private func elsewhereLabel(icon: String, title: String) -> some View {
        Label(title, systemImage: icon)
            .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
            .foregroundStyle(DinizPalette.textPrimary)
            .frame(minHeight: 44)
    }

    // MARK: - Envoyé

    private var sent: some View {
        VStack(spacing: DinizSpacing.md) {
            Spacer()
            Image(systemName: "checkmark")
                .font(.system(size: 22, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(width: 52, height: 52)
                .background(Circle().fill(DinizPalette.textPrimary))
            Text(sentLine)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .multilineTextAlignment(.center)
            Spacer()
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, DinizSpacing.xl)
        .accessibilityElement(children: .combine)
    }

    private var sentLine: String {
        guard let first = sentTo.first else { return "" }
        if sentTo.count == 1 { return String(localized: "Envoyée à \(first.name).") }
        return String(localized: "Envoyée à \(first.name) et \(sentTo.count - 1) autres.")
    }

    /// Un message par conversation choisie (le mot, s'il y en a un, et la carte de l'œuvre) ; une personne sans
    /// conversation en ouvre une. Ce qui n'a pas pu partir reste coché, avec la raison.
    private func send() async {
        guard !isSending else { return }
        isSending = true
        defer { isSending = false }
        message = nil
        let text = note.trimmingCharacters(in: .whitespacesAndNewlines)
        var done: [Target] = []
        var failure: String?
        for target in picked {
            do {
                let conversationID: String
                if let id = target.conversationID {
                    conversationID = id
                } else if let handle = target.handle {
                    conversationID = try await center.start(with: [handle]).id
                } else {
                    continue
                }
                _ = try await center.chats.send(conversationID: conversationID, text: text, contentID: work.id)
                done.append(target)
            } catch DinizFailure.rejected(let reason) {
                failure = reason
            } catch {
                failure = String(localized: "Le message n'a pas pu partir. Réessaie dans un instant.")
            }
        }
        picked.removeAll { done.contains($0) }
        if let failure {
            message = done.isEmpty ? failure : String(localized: "Envoyée à \(done.count), pas aux autres : \(failure)")
            return
        }
        withAnimation(.easeOut(duration: 0.2)) { sentTo = done }
        try? await Task.sleep(for: .seconds(1.2))
        onDone()
    }
}
