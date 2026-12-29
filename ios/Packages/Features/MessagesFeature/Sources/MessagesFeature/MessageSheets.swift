import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Les motifs proposés pour signaler un message ou une personne depuis la messagerie.
let chatReportReasons: [ReportReason] = [.harassment, .inappropriate, .spam, .impersonation, .other]

// MARK: - Appui long sur un message

/// Appui long : réagir, répondre, transférer, copier ; mon message : modifier, supprimer sans trace ; un autre : signaler.
/// Dans un groupe, mon aura sur le message vient en tête.
struct MessageActionsSheet: View {
    let model: ConversationModel
    let message: ChatMessage
    let conversation: ChatConversation?
    @Environment(\.dismiss) private var dismiss
    @State private var step: Step = .actions
    @State private var done: String?

    private enum Step { case actions, forward, report, emoji }
    private static let emojis = ["❤️", "😂", "😮", "😢", "🔥", "👏"]

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            switch step {
            case .actions: actions
            case .forward: ForwardList(model: model, message: message) { dismiss() }
            case .report: reportReasons
            case .emoji: anyEmoji
            }
        }
        .padding(DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }

    @ViewBuilder
    private var actions: some View {
        let canAct = conversation?.isRequest == false
        // Dans un groupe : mon aura sur ce message (pas sur les miens, ni sur ceux de l'app).
        if canAct, conversation?.kind == .group, !message.isMine, message.kind != .system {
            MessageAuraControl(model: model, message: message)
        }
        if canAct, message.kind != .system {
            // Six réactions rapides, puis « + » : tous les émojis. Ma réaction, si elle n'est pas parmi les six, passe
            // en tête (pour la retirer d'un geste).
            let mineOther = message.reactions.first { $0.mine && !Self.emojis.contains($0.emoji) }?.emoji
            let quick = mineOther.map { [$0] + Self.emojis.prefix(5) } ?? Self.emojis
            HStack(spacing: 0) {
                ForEach(quick, id: \.self) { emoji in
                    let mine = message.reactions.contains { $0.emoji == emoji && $0.mine }
                    Button {
                        Task { await model.react(message, emoji: mine ? nil : emoji) }
                        dismiss()
                    } label: {
                        Text(emoji)
                            .font(.system(size: 28))
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(Circle().fill(mine ? DinizPalette.surfaceRaised : .clear))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(mine ? String(localized: "Retirer \(emoji)") : String(localized: "Réagir \(emoji)"))
                }
                Button { step = .emoji } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 18, weight: .medium))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(width: 40, height: 40)
                        .background(Circle().fill(DinizPalette.surfaceRaised))
                        .frame(maxWidth: .infinity, minHeight: 48)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Tous les émojis")
            }
        }
        VStack(spacing: 0) {
            if canAct, conversation?.canWrite != false {
                row(String(localized: "Répondre"), icon: "arrowshape.turn.up.left") {
                    model.editing = nil
                    model.replyTo = message
                    dismiss()
                }
            }
            row(String(localized: "Transférer"), icon: "arrowshape.turn.up.right") { step = .forward }
            if !message.text.isEmpty {
                row(String(localized: "Copier"), icon: "doc.on.doc") {
                    UIPasteboard.general.string = message.text
                    dismiss()
                }
            }
            if message.editable, conversation?.canWrite != false {
                row(String(localized: "Modifier"), icon: "pencil") {
                    model.startEditing(message)
                    dismiss()
                }
            }
            if message.isMine, message.deletable {
                row(
                    String(localized: "Supprimer pour tout le monde"),
                    detail: conversation?.awaiting == true
                        ? String(localized: "Sans trace · tant que la demande n'est pas acceptée")
                        : String(localized: "Sans trace · \(ChatFormat.remaining(until: message.deleteUntil))"),
                    icon: "trash",
                    destructive: true
                ) {
                    Task { await model.delete(message) }
                    dismiss()
                }
            }
            if !message.isMine, message.author != nil {
                row(String(localized: "Signaler"), icon: "flag", destructive: true) { step = .report }
            }
        }
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        Text(footnote)
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(DinizPalette.textSecondary)
    }

    /// Tous les émojis, dans un panneau DINIZ : aucun clavier, rien ne s'y écrit.
    private var anyEmoji: some View {
        EmojiPanel { emoji in
            Task { await model.react(message, emoji: emoji) }
            dismiss()
        }
    }

    private var footnote: String {
        if message.isMine {
            return String(localized: "Pendant 72 h, ton message s'efface pour tout le monde, sans « message supprimé ». Dans une demande pas encore acceptée, tu peux l'effacer à tout moment.")
        }
        return String(localized: "Un signalement part à l'équipe, \(message.author?.displayName ?? "") n'en sait rien.")
    }

    @ViewBuilder
    private var reportReasons: some View {
        Text("Pourquoi signaler ce message ?")
            .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            .foregroundStyle(DinizPalette.textPrimary)
        if let done {
            Text(done).font(DinizFont.interface(DinizFontSize.body + 1)).foregroundStyle(DinizPalette.textSecondary)
        } else {
            VStack(spacing: 0) {
                ForEach(chatReportReasons, id: \.self) { reason in
                    row(reason.label, icon: "flag") {
                        Task {
                            if await model.report(message, reason: reason) {
                                done = String(localized: "Merci : l'équipe a reçu ton signalement. La personne n'en sait rien.")
                            }
                        }
                    }
                }
            }
            .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
    }

    private func row(
        _ title: String, detail: String = "", icon: String, destructive: Bool = false, action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: DinizSpacing.md) {
                Image(systemName: icon).frame(width: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    if !detail.isEmpty {
                        Text(detail).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                    }
                }
                Spacer()
            }
            .foregroundStyle(destructive ? DinizPalette.live : DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.lg)
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Transférer : choisir les conversations où le message part, de ma part.
private struct ForwardList: View {
    let model: ConversationModel
    let message: ChatMessage
    let onDone: () -> Void
    @Environment(\.messagesCenter) private var center
    @State private var chosen: Set<String> = []
    @State private var conversations: [ChatConversation] = []
    @State private var isSending = false

    var body: some View {
        Text("Transférer à…")
            .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            .foregroundStyle(DinizPalette.textPrimary)
        ScrollView {
            LazyVStack(spacing: 0) {
                ForEach(conversations.filter { $0.canWrite }) { conversation in
                    Button {
                        if chosen.contains(conversation.id) { chosen.remove(conversation.id) } else { chosen.insert(conversation.id) }
                    } label: {
                        HStack(spacing: DinizSpacing.md) {
                            ConversationAvatar(conversation: conversation, size: 40)
                            Text(conversation.title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium)).lineLimit(1)
                            Spacer()
                            Image(systemName: chosen.contains(conversation.id) ? "checkmark.circle.fill" : "circle")
                                .font(.system(size: 22))
                        }
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(minHeight: 56)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(chosen.contains(conversation.id) ? .isSelected : [])
                }
            }
            .frame(maxWidth: .infinity, alignment: .center)
        }
        .frame(maxHeight: 360)
        Button {
            isSending = true
            Task {
                if await model.forward(message, to: Array(chosen)) { onDone() }
                isSending = false
            }
        } label: {
            Group {
                if isSending { ProgressView().tint(DinizPalette.onPrimary) } else { Text("Envoyer") }
            }
            .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .bold))
            .foregroundStyle(DinizPalette.onPrimary)
            .frame(maxWidth: .infinity, minHeight: 50)
            .background(Capsule().fill(DinizPalette.textPrimary))
        }
        .buttonStyle(.plain)
        .disabled(chosen.isEmpty || isSending)
        .opacity(chosen.isEmpty ? 0.5 : 1)
        .task {
            guard let center else { return }
            await center.load(.all)
            conversations = center.conversations(.all)
        }
    }
}

extension EnvironmentValues {
    /// La messagerie, pour les feuilles qui ont besoin de la liste des conversations.
    @Entry var messagesCenter: MessagesCenter? = nil
}

// MARK: - Options d'une conversation à deux

/// « ••• » d'une conversation à deux : voir le profil, supprimer de mon côté, bloquer, supprimer et bloquer, signaler.
struct ConversationOptionsSheet: View {
    let model: ConversationModel
    let center: MessagesCenter
    let conversation: ChatConversation
    let onOpenProfile: (String) -> Void
    let onGone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var isReporting = false
    @State private var notice: String?

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            if let other = conversation.other {
                HStack(spacing: DinizSpacing.md) {
                    DinizAvatar(url: other.avatarURL, name: other.displayName, size: 52)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(other.displayName).font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
                        Text("@\(other.handle)").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                    }
                    Spacer()
                    Button("Voir le profil") {
                        dismiss()
                        onOpenProfile(other.handle)
                    }
                    .font(DinizFont.interface(DinizFontSize.body + 1, weight: .semibold))
                }
                .foregroundStyle(DinizPalette.textPrimary)
                if isReporting { reasons(other) } else { options(other) }
            }
            if let notice {
                Text(notice).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
            }
            Button("Annuler") { dismiss() }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(maxWidth: .infinity, minHeight: 48)
        }
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }

    private func options(_ other: Person) -> some View {
        VStack(spacing: 0) {
            option(String(localized: "Supprimer la conversation"), String(localized: "De ton côté seulement : \(other.displayName) garde la sienne.")) {
                if await model.removeForMe() { gone() }
            }
            if !conversation.blockedByMe {
                option(String(localized: "Bloquer \(other.displayName)"), String(localized: "Cette personne ne peut plus t'écrire. La conversation reste.")) {
                    notice = await center.block(other.handle)
                    if notice == nil {
                        await model.refreshHeader()
                        dismiss()
                    }
                }
            }
            option(String(localized: "Supprimer et bloquer"), String(localized: "La conversation disparaît des deux côtés, définitivement."), destructive: true) {
                if await model.removeAndBlock() { gone() }
            }
            option(String(localized: "Signaler \(other.displayName)"), "", destructive: true) { isReporting = true }
        }
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
    }

    private func reasons(_ other: Person) -> some View {
        VStack(spacing: 0) {
            ForEach(chatReportReasons, id: \.self) { reason in
                option(reason.label, "") {
                    notice = await center.report(account: other.handle, reason: reason)
                        ?? String(localized: "Merci : l'équipe a reçu ton signalement. La personne n'en sait rien.")
                    isReporting = false
                }
            }
        }
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
    }

    private func gone() {
        dismiss()
        onGone()
    }

    private func option(_ title: String, _ detail: String, destructive: Bool = false, action: @escaping () async -> Void) -> some View {
        Button { Task { await action() } } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(destructive ? DinizPalette.live : DinizPalette.textPrimary)
                if !detail.isEmpty {
                    Text(detail).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .padding(.horizontal, DinizSpacing.lg)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Choisir des personnes

/// Choisir à qui écrire (une personne : la conversation à deux ; plusieurs : un groupe), ou qui ajouter au groupe.
struct PeoplePickerSheet: View {
    let title: String
    let action: String
    let allowsGroupTitle: Bool
    var preselected: [Person] = []
    let onDone: ([String], String) async throws -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: [Person] = []
    @State private var groupTitle = ""
    @State private var notice: String?
    @State private var isWorking = false

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                PeoplePicker(chosen: $chosen, groupTitle: $groupTitle, allowsGroupTitle: allowsGroupTitle)
                if let notice {
                    Text(notice).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.sm)
            .background(DinizPalette.background)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { DinizBarWord("Annuler") { dismiss() } }
                    .dinizPlain()
                ToolbarItem(placement: .confirmationAction) {
                    DinizBarWord(verbatim: action, isBold: true) { confirm() }
                        .disabled(chosen.isEmpty || isWorking)
                }
                .dinizPlain()
            }
            .onAppear { if chosen.isEmpty { chosen = preselected } }
        }
    }

    private func confirm() {
        isWorking = true
        Task {
            do {
                try await onDone(chosen.map(\.handle), groupTitle)
                dismiss()
            } catch {
                notice = MessagesCenter.text(for: error)
            }
            isWorking = false
        }
    }
}

/// Chercher des personnes et en choisir : le champ, celles qui sont choisies, puis les résultats à cocher.
struct PeoplePicker: View {
    @Binding var chosen: [Person]
    @Binding var groupTitle: String
    /// Plusieurs personnes choisies : le nom du groupe qu'elles forment, facultatif.
    let allowsGroupTitle: Bool
    @Environment(\.dinizPeopleSearch) private var search
    @State private var query = ""
    @State private var found: [Person] = []

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            ChatSearchField(placeholder: String(localized: "Nom ou @identifiant"), text: $query)
            if !chosen.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: DinizSpacing.sm) {
                        ForEach(chosen, id: \.handle) { person in
                            Button { chosen.removeAll { $0.handle == person.handle } } label: {
                                HStack(spacing: 6) {
                                    Text(person.displayName)
                                    Image(systemName: "xmark").font(.system(size: 10, weight: .bold))
                                }
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .foregroundStyle(DinizPalette.onPrimary)
                                .padding(.horizontal, DinizSpacing.md)
                                .frame(height: 32)
                                .background(Capsule().fill(DinizPalette.textPrimary))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(String(localized: "Retirer \(person.displayName)"))
                        }
                    }
                }
            }
            if allowsGroupTitle, chosen.count > 1 {
                DinizTextField(String(localized: "Nom du groupe (facultatif)"), text: $groupTitle)
            }
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(found, id: \.handle) { person in
                        let isChosen = chosen.contains { $0.handle == person.handle }
                        Button {
                            if isChosen { chosen.removeAll { $0.handle == person.handle } } else { chosen.append(person) }
                        } label: {
                            HStack(spacing: DinizSpacing.md) {
                                DinizAvatar(url: person.avatarURL, name: person.displayName, size: 44)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(person.displayName).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                    Text("@\(person.handle)").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                                }
                                Spacer()
                                Image(systemName: isChosen ? "checkmark.circle.fill" : "circle").font(.system(size: 22))
                            }
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(minHeight: 60)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(isChosen ? .isSelected : [])
                    }
                }
                .frame(maxWidth: .infinity, alignment: .center)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .task(id: query) {
            let text = query.trimmingCharacters(in: .whitespaces)
            guard !text.isEmpty else {
                found = chosen
                return
            }
            try? await Task.sleep(for: .milliseconds(200))
            guard !Task.isCancelled else { return }
            found = await search(text)
        }
    }
}

// MARK: - Photos et vidéos en plein écran

/// Les photos et vidéos d'un message, en plein écran ; on glisse de l'une à l'autre.
struct ChatMediaViewer: View {
    let media: [ChatMedia]
    let onClose: () -> Void
    @State private var current: String?

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()
            TabView(selection: $current) {
                ForEach(media) { item in
                    Group {
                        if item.kind == .video, let url = item.shownURL {
                            LoopingVideoView(
                                url: url, fills: item.width > 0 && item.height > 0 ? Double(item.height) / Double(item.width) >= 1.2 : nil,
                                isActive: current == item.id, onProgress: { _ in }
                            )
                        } else if let url = item.shownURL {
                            DinizCachedImage(url: url, fills: false)
                        } else {
                            Image(systemName: "photo").foregroundStyle(.white.opacity(0.6))
                        }
                    }
                    .tag(Optional(item.id))
                }
            }
            .tabViewStyle(.page(indexDisplayMode: media.count > 1 ? .automatic : .never))
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(.black.opacity(0.4)))
            }
            .padding(DinizSpacing.lg)
            .accessibilityLabel("Fermer")
        }
        .onAppear { current = media.first?.id }
        .preferredColorScheme(.dark)
    }
}
