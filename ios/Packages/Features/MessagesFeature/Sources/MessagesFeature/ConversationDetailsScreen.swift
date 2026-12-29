import SwiftUI
import DinizDomain
import DinizUIKit

/// Les détails d'une conversation : profil, recherche, sourdine, thème, surnoms, messages éphémères, confidentialité,
/// groupe, ce qui a été partagé.
struct ConversationDetailsScreen: View {
    let model: ConversationModel
    let center: MessagesCenter
    let onOpenProfile: (String) -> Void
    @Environment(\.messagesPath) private var path
    @State private var sheet: Sheet?
    @State private var restricted = false
    @State private var notice: String?

    private enum Sheet: String, Identifiable {
        case theme, nicknames, ephemeral, options, addPeople, newGroup, title, report
        var id: String { rawValue }
    }

    var body: some View {
        ScrollView {
            if let conversation = model.conversation {
                VStack(spacing: DinizSpacing.xl) {
                    identity(conversation)
                    quickActions(conversation)
                    // Un réglage refusé, ou le serveur injoignable : dit ici, là où l'on vient de toucher.
                    if let notice = notice ?? model.notice {
                        Text(notice).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
                    }
                    if conversation.kind != .direct { members(conversation) }
                    // Un groupe animé : son créateur seul le règle.
                    if canManage(conversation) {
                        section(String(localized: "PERSONNALISER")) {
                            if conversation.kind == .group, conversation.isOwner {
                                row(String(localized: "Qui écrit"), value: conversation.writeMode.label) { path.push(.writers(model.id)) }
                            }
                            row(String(localized: "Thème de la conversation"), value: ChatTheme(key: conversation.theme).name) { sheet = .theme }
                            row(String(localized: "Surnoms")) { sheet = .nicknames }
                            row(String(localized: "Messages éphémères"), value: ephemeralLabel(conversation.ephemeralSeconds)) { sheet = .ephemeral }
                            if conversation.kind == .group { row(String(localized: "Nom du groupe"), value: conversation.title) { sheet = .title } }
                        }
                    }
                    section(String(localized: "CONFIDENTIALITÉ ET SÉCURITÉ")) {
                        row(String(localized: "Accusés de lecture"), value: "") { path.push(.settings) }
                        if let other = conversation.other {
                            toggle(String(localized: "Restreindre \(other.displayName)"), isOn: Binding(
                                get: { restricted },
                                set: { value in
                                    restricted = value
                                    Task {
                                        notice = await center.restrict(other.handle, restricted: value)
                                        if notice != nil { restricted = !value }
                                        await model.refreshHeader()
                                    }
                                }
                            ))
                            row(String(localized: "Bloquer ou supprimer")) { sheet = .options }
                        }
                    }
                    section(String(localized: "PARTAGÉS DANS LA CONVERSATION")) {
                        row(String(localized: "Œuvres partagées")) { path.push(.shared(model.id, .works)) }
                        row(String(localized: "Photos et vidéos")) { path.push(.shared(model.id, .media)) }
                        row(String(localized: "Liens")) { path.push(.shared(model.id, .links)) }
                    }
                    VStack(spacing: 0) {
                        if let other = conversation.other {
                            row(String(localized: "Créer un groupe avec \(other.displayName)")) { sheet = .newGroup }
                        }
                        if conversation.kind == .group {
                            row(String(localized: "Quitter le groupe"), destructive: true) {
                                Task { if await model.leave() { path.reset() } }
                            }
                        }
                        if let other = conversation.other {
                            row(String(localized: "Signaler un problème"), destructive: true) { sheet = .report }
                                .accessibilityHint(String(localized: "Signaler \(other.displayName)"))
                        }
                    }
                    .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
                }
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.xxl)
            }
        }
        .background(DinizPalette.background)
        .toolbarRole(.editor)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $sheet) { which in
            Group {
                sheetContent(which)
            }
            .dinizLayer(.transient)
        }
        .onAppear { restricted = model.conversation?.restricted ?? false }
    }

    // MARK: En tête

    private func identity(_ conversation: ChatConversation) -> some View {
        VStack(spacing: DinizSpacing.sm) {
            ConversationAvatar(conversation: conversation, size: 84)
            Text(conversation.title)
                .font(conversation.kind == .project ? DinizFont.oeuvre(30) : DinizFont.interface(DinizFontSize.workTitle + 3, weight: .bold))
                .foregroundStyle(DinizPalette.textPrimary)
                .multilineTextAlignment(.center)
            Text(conversation.subtitle).font(DinizFont.interface(DinizFontSize.body + 1)).foregroundStyle(DinizPalette.textSecondary)
            // Quelques mots sur le groupe, écrits par son créateur.
            if !conversation.about.isEmpty {
                Text(conversation.about)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, DinizSpacing.xs)
            }
        }
        .padding(.top, DinizSpacing.lg)
    }

    /// Thème, surnoms, nom, membres : dans un groupe animé, son créateur seul les règle.
    private func canManage(_ conversation: ChatConversation) -> Bool {
        !conversation.isAnimated || conversation.isOwner
    }

    private func quickActions(_ conversation: ChatConversation) -> some View {
        HStack(spacing: DinizSpacing.sm) {
            if let other = conversation.other {
                quick(String(localized: "Profil"), icon: "person") { onOpenProfile(other.handle) }
            }
            quick(String(localized: "Rechercher"), icon: "magnifyingglass") { path.push(.search(model.id)) }
            quick(conversation.muted ? String(localized: "Réactiver") : String(localized: "Sourdine"), icon: conversation.muted ? "bell" : "bell.slash") {
                Task { await model.mute(!conversation.muted) }
            }
            if conversation.kind == .direct {
                quick(String(localized: "Options"), icon: "ellipsis") { sheet = .options }
            } else if conversation.kind == .group, canManage(conversation) {
                quick(String(localized: "Ajouter"), icon: "person.badge.plus") { sheet = .addPeople }
            }
        }
    }

    private func quick(_ title: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 18, weight: .medium))
                Text(title).font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .frame(maxWidth: .infinity, minHeight: 64)
            .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
        .buttonStyle(.plain)
    }

    private func members(_ conversation: ChatConversation) -> some View {
        section(String(localized: "MEMBRES")) {
            ForEach(conversation.members) { member in
                Button { if !member.isMe { onOpenProfile(member.person.handle) } } label: {
                    HStack(spacing: DinizSpacing.md) {
                        DinizAvatar(url: member.person.avatarURL, name: member.person.displayName, size: 36)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(member.nickname.isEmpty ? member.person.displayName : member.nickname)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                            Text(member.isMe ? String(localized: "Toi") : "@\(member.person.handle)")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(DinizPalette.textSecondary)
                        }
                        Spacer()
                        // Pas sur ma propre ligne : « Toi · Invitation envoyée » se lirait comme si je l'avais envoyée.
                        if member.pending, !member.isMe {
                            Text("Invitation envoyée").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textMuted)
                        }
                    }
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.horizontal, DinizSpacing.lg)
                    .frame(minHeight: 56)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: Lignes

    private func section<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                .dinizTracking(2)
                .foregroundStyle(DinizPalette.textSecondary)
            VStack(spacing: 0) { content() }
                .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
    }

    private func row(_ title: String, value: String = "", destructive: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: DinizSpacing.sm) {
                Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(destructive ? DinizPalette.live : DinizPalette.textPrimary)
                Spacer()
                if !value.isEmpty {
                    Text(value).font(DinizFont.interface(DinizFontSize.body + 1)).foregroundStyle(DinizPalette.textSecondary).lineLimit(1)
                }
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(DinizPalette.textMuted)
            }
            .padding(.horizontal, DinizSpacing.lg)
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func toggle(_ title: String, isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) {
            Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium)).foregroundStyle(DinizPalette.textPrimary)
        }
        .tint(DinizPalette.aura)
        .padding(.horizontal, DinizSpacing.lg)
        .frame(minHeight: 52)
    }

    private func ephemeralLabel(_ seconds: Int) -> String {
        switch seconds {
        case 0: String(localized: "Désactivés")
        case 86_400: String(localized: "24 heures")
        default: String(localized: "7 jours")
        }
    }

    // MARK: Feuilles

    @ViewBuilder
    private func sheetContent(_ which: Sheet) -> some View {
        if let conversation = model.conversation {
            switch which {
            case .theme:
                ChoiceSheet(
                    title: String(localized: "Thème de la conversation"),
                    options: ChatTheme.all.map { ($0, ChatTheme(key: $0).name) },
                    selected: conversation.theme
                ) { key in await model.setTheme(key) }
            case .ephemeral:
                ChoiceSheet(
                    title: String(localized: "Messages éphémères"),
                    detail: String(localized: "Les nouveaux messages s'effacent d'eux-mêmes pour tout le monde, sans trace."),
                    options: [0, 86_400, 604_800].map { (String($0), ephemeralLabel($0)) },
                    selected: String(conversation.ephemeralSeconds)
                ) { value in await model.setEphemeral(Int(value) ?? 0) }
            case .nicknames:
                NicknamesSheet(model: model, conversation: conversation)
            case .title:
                TitleSheet(current: conversation.title) { await model.setTitle($0) }
            case .options:
                ConversationOptionsSheet(model: model, center: center, conversation: conversation, onOpenProfile: onOpenProfile) {
                    path.reset()
                }
            case .addPeople:
                PeoplePickerSheet(title: String(localized: "Ajouter au groupe"), action: String(localized: "Ajouter"), allowsGroupTitle: false) { handles, _ in
                    try await model.addMembers(handles)
                }
            case .newGroup:
                PeoplePickerSheet(
                    title: String(localized: "Nouveau groupe"), action: String(localized: "Créer"), allowsGroupTitle: true,
                    preselected: conversation.other.map { [$0] } ?? []
                ) { handles, title in
                    let group = try await center.start(with: handles, title: title)
                    path.push(.conversation(group.id))
                }
            case .report:
                ConversationOptionsSheet(model: model, center: center, conversation: conversation, onOpenProfile: onOpenProfile) {
                    path.reset()
                }
            }
        }
    }
}

/// Choisir une valeur dans une courte liste (thème, messages éphémères).
private struct ChoiceSheet: View {
    let title: String
    var detail: String = ""
    let options: [(String, String)]
    let selected: String
    let onPick: (String) async -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text(title).font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            if !detail.isEmpty {
                Text(detail).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
            VStack(spacing: 0) {
                ForEach(options, id: \.0) { key, label in
                    Button {
                        Task {
                            await onPick(key)
                            dismiss()
                        }
                    } label: {
                        HStack {
                            Text(label).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                            Spacer()
                            if key == selected { Image(systemName: "checkmark").font(.system(size: 15, weight: .bold)) }
                        }
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.horizontal, DinizSpacing.lg)
                        .frame(minHeight: 52)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(key == selected ? .isSelected : [])
                }
            }
            .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }
}

/// Les surnoms des membres dans la conversation (vide : leur nom).
private struct NicknamesSheet: View {
    let model: ConversationModel
    let conversation: ChatConversation
    @Environment(\.dismiss) private var dismiss
    @State private var names: [String: String] = [:]

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text("Surnoms").font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            ForEach(conversation.members) { member in
                VStack(alignment: .leading, spacing: 6) {
                    Text(member.isMe ? String(localized: "Toi") : member.person.displayName)
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                        .foregroundStyle(DinizPalette.textSecondary)
                    DinizTextField(member.person.displayName, text: Binding(
                        get: { names[member.person.handle] ?? member.nickname },
                        set: { names[member.person.handle] = $0 }
                    ))
                }
            }
            Button {
                Task {
                    for member in conversation.members {
                        if let name = names[member.person.handle], name != member.nickname {
                            await model.setNickname(member.person.handle, name)
                        }
                    }
                    dismiss()
                }
            } label: {
                Text("Enregistrer")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .bold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(Capsule().fill(DinizPalette.textPrimary))
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }
}

/// Le nom d'un groupe.
private struct TitleSheet: View {
    let current: String
    let onSave: (String) async -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text("Nom du groupe").font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            DinizTextField(String(localized: "Nom du groupe"), text: $title)
            Button {
                Task {
                    await onSave(title)
                    dismiss()
                }
            } label: {
                Text("Enregistrer")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .bold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(Capsule().fill(DinizPalette.textPrimary))
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
        .onAppear { title = current }
        .dinizFittedSheet()
    }
}

// MARK: - Partagés et recherche

/// Ce qui a été partagé dans la conversation : œuvres, photos et vidéos, ou liens.
struct SharedScreen: View {
    let model: ConversationModel
    let what: ChatShared
    @State private var messages: [ChatMessage] = []
    @State private var openedWork: OpenedWork?
    @State private var loaded = false
    @State private var viewing: ChatMessage?

    var body: some View {
        ScrollView {
            if loaded && messages.isEmpty {
                DinizEmptyState(systemImage: "tray", message: String(localized: "Rien de partagé pour l'instant")).frame(height: 300)
            }
            switch what {
            case .media:
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 3), spacing: 2) {
                    ForEach(messages.flatMap { m in m.media.map { (m, $0) } }, id: \.1.id) { message, item in
                        Button { viewing = message } label: {
                            ChatMediaThumb(media: item).aspectRatio(1, contentMode: .fill).frame(minHeight: 120).clipped()
                        }
                        .buttonStyle(.plain)
                    }
                }
            case .works:
                LazyVStack(spacing: DinizSpacing.md) {
                    ForEach(messages) { message in
                        if let work = message.work { WorkCardBubble(work: work) { openedWork = OpenedWork(id: work.id) } }
                    }
                }
                .padding(DinizSpacing.lg)
            case .links:
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(messages) { message in
                        Text(message.text)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .tint(DinizPalette.auraText)
                            .padding(.vertical, DinizSpacing.md)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                    }
                }
                .padding(.horizontal, DinizSpacing.xl)
            }
        }
        .background(DinizPalette.background)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarRole(.editor)
        .task {
            messages = await model.shared(what)
            loaded = true
        }
        .fullScreenCover(item: $viewing) { message in
            Group {
                ChatMediaViewer(media: message.media) { viewing = nil }
            }
            .dinizLayer(.reading)
        }
        .fullScreenCover(item: $openedWork) { work in
            Group {
                EchoViewer(startID: work.id)
            }
            .dinizLayer(.reading)
        }
    }

    private var title: String {
        switch what {
        case .works: String(localized: "Œuvres partagées")
        case .media: String(localized: "Photos et vidéos")
        case .links: String(localized: "Liens")
        }
    }
}

/// Chercher dans les messages d'une conversation.
struct ChatSearchScreen: View {
    let model: ConversationModel
    @State private var query = ""
    @State private var found: [ChatMessage] = []

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            ChatSearchField(placeholder: String(localized: "Rechercher dans la conversation"), text: $query)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(found) { message in
                        VStack(alignment: .leading, spacing: 4) {
                            Text("\(message.author?.displayName ?? "") · \(ChatFormat.inboxDate(message.createdAt))")
                                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                                .foregroundStyle(DinizPalette.textSecondary)
                            Text(message.text).font(DinizFont.interface(DinizFontSize.bodyLarge)).foregroundStyle(DinizPalette.textPrimary)
                        }
                        .padding(.vertical, DinizSpacing.md)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                    }
                }
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .background(DinizPalette.background)
        .navigationTitle(String(localized: "Rechercher"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbarRole(.editor)
        .task(id: query) {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            found = query.trimmingCharacters(in: .whitespaces).isEmpty ? [] : await model.search(query)
        }
    }
}
