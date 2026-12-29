import PhotosUI
import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

// Les groupes animés : leur créateur décide qui écrit ; les autres lisent, donnent leur aura aux messages et peuvent
// demander la parole.

extension ChatWriteMode {
    var label: String {
        switch self {
        case .creator: String(localized: "Moi seulement")
        case .chosen: String(localized: "Moi et ceux que je choisis")
        case .everyone: String(localized: "Tout le monde")
        }
    }

    var detail: String {
        switch self {
        case .creator: String(localized: "Les membres lisent et donnent leur aura")
        case .chosen: String(localized: "Les membres peuvent demander à écrire")
        case .everyone: String(localized: "Un groupe entre proches")
        }
    }
}

extension ChatFormat {
    /// Sous le nom d'un groupe, dans la boîte : « Groupe · Sami K. et 2 autres écrivent · 1 240 », « Groupe · tu
    /// l'animes · 58 » ; un groupe où tout le monde écrit : « Groupe · 5 membres ».
    static func groupLine(_ conversation: ChatConversation) -> String {
        let count = conversation.memberCount.formatted()
        guard conversation.isAnimated else { return String(localized: "Groupe · \(conversation.memberCount) membres") }
        if conversation.isOwner { return String(localized: "Groupe · tu l'animes · \(count)") }
        let writers = conversation.writers
        guard let owner = writers.first?.person.displayName else { return String(localized: "Groupe · \(conversation.memberCount) membres") }
        let others = writers.count - 1
        if others == 0 { return String(localized: "Groupe · \(owner) écrit · \(count)") }
        return String(localized: "Groupe · \(owner) et \(others) autres écrivent · \(count)")
    }
}

// MARK: - Qui écrit : les trois réglages

/// Les trois réglages « Qui écrit », en lignes à cocher ; celui qui est choisi porte le point.
struct WriteModeCard: View {
    let selection: ChatWriteMode
    /// La ligne d'explication sous chaque réglage (dans « Qui écrit » ; la création n'en montre pas).
    var showsDetail = true
    let onPick: (ChatWriteMode) -> Void

    var body: some View {
        VStack(spacing: 0) {
            ForEach(ChatWriteMode.allCases) { mode in
                let isOn = mode == selection
                Button { onPick(mode) } label: {
                    HStack(spacing: DinizSpacing.md) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(mode.label)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                .foregroundStyle(DinizPalette.textPrimary)
                            if showsDetail {
                                Text(mode.detail)
                                    .font(DinizFont.interface(DinizFontSize.caption))
                                    .foregroundStyle(DinizPalette.textMuted)
                            }
                        }
                        .multilineTextAlignment(.leading)
                        Spacer(minLength: DinizSpacing.sm)
                        Circle()
                            .strokeBorder(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted.opacity(0.55), lineWidth: 2)
                            .frame(width: 20, height: 20)
                            .overlay { if isOn { Circle().fill(DinizPalette.textPrimary).frame(width: 10, height: 10) } }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 13)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isOn ? .isSelected : [])
                .overlay(alignment: .bottom) {
                    if mode != ChatWriteMode.allCases.last { Rectangle().fill(DinizPalette.surfaceRaised).frame(height: 1) }
                }
            }
        }
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

/// Le titre d'une section, en petites capitales espacées.
private struct GroupSectionTitle: View {
    let text: String

    var body: some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.caption))
            .dinizTracking(0.6)
            .textCase(.uppercase)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.horizontal, 4)
    }
}

// MARK: - Nouveau : un message, ou un groupe

/// Le crayon de la boîte : écrire à quelqu'un, ou créer un groupe (son nom, quelques mots, sa photo, qui y écrit).
struct NewConversationSheet: View {
    /// Le groupe en cours de création y est gardé (`groupDraft`).
    @Bindable var center: MessagesCenter
    let onOpen: (ChatConversation) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var kind: Kind = .message
    @State private var chosen: [Person] = []
    @State private var groupTitle = ""
    @State private var photo: UIImage?
    @State private var picked: PhotosPickerItem?
    @State private var notice: String?
    @State private var isWorking = false
    /// Peu de hauteur pour le formulaire (petit écran, clavier ouvert) : le bouton suit les champs au lieu de rester en
    /// bas, où il les cacherait.
    @State private var isTight = false

    private enum Kind: Hashable { case message, group }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                DinizSwitch([Kind.message, .group], selection: $kind) { option in
                    option == .message ? String(localized: "Message") : String(localized: "Groupe")
                }
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.top, DinizSpacing.xs)
                .padding(.bottom, DinizSpacing.xl)
                switch kind {
                case .message: message
                case .group: group
                }
            }
            .frame(maxWidth: DinizTablet.formWidth)
            .frame(maxWidth: .infinity)
            .background(DinizPalette.background)
            .navigationTitle("Nouveau")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    DinizBarWord("Fermer") {
                        center.groupDraft = ChatGroupDraft()
                        dismiss()
                    }
                }
                .dinizPlain()
                if kind == .message {
                    ToolbarItem(placement: .confirmationAction) {
                        DinizBarWord("Discuter", isBold: true) { startMessage() }
                            .disabled(chosen.isEmpty || isWorking)
                    }
                    .dinizPlain()
                }
            }
            .onChange(of: kind) { notice = nil }
            // Un groupe commencé puis interrompu (l'iPhone Duo plié) : on le retrouve tel quel.
            .onAppear {
                let draft = center.groupDraft
                guard !draft.title.isEmpty || !draft.about.isEmpty || draft.photo != nil else { return }
                kind = .group
                photo = draft.photo.flatMap { UIImage(data: $0.data) }
            }
            .onChange(of: picked) { _, item in
                guard let item else { return }
                Task {
                    if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) {
                        photo = image
                        // Les photos de l'iPhone (HEIC) partent en JPEG, que le serveur accepte.
                        center.groupDraft.photo = image.jpegData(compressionQuality: 0.9).map { MediaUpload(data: $0, filename: "photo.jpg") }
                    }
                    picked = nil
                }
            }
        }
    }

    // MARK: Message

    private var message: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            PeoplePicker(chosen: $chosen, groupTitle: $groupTitle, allowsGroupTitle: true)
            noticeLine
        }
        .padding(.horizontal, DinizSpacing.lg)
    }

    private func startMessage() {
        work {
            let conversation = try await center.start(with: chosen.map(\.handle), title: groupTitle)
            onOpen(conversation)
        }
    }

    // MARK: Groupe

    private var group: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(spacing: DinizSpacing.md) {
                    photoPicker
                    field(String(localized: "Nom du groupe"), text: $center.groupDraft.title, size: 16, lines: 1...1)
                        .submitLabel(.done)
                        .onChange(of: center.groupDraft.title) { _, value in if value.count > 80 { center.groupDraft.title = String(value.prefix(80)) } }
                    field(String(localized: "De quoi on parle ici"), text: $center.groupDraft.about, size: DinizFontSize.bodyLarge, lines: 2...4)
                        .onChange(of: center.groupDraft.about) { _, value in if value.count > 300 { center.groupDraft.about = String(value.prefix(300)) } }
                    VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                        GroupSectionTitle(text: String(localized: "Qui écrit"))
                        WriteModeCard(selection: center.groupDraft.writeMode, showsDetail: false) { center.groupDraft.writeMode = $0 }
                    }
                    .padding(.top, 10)
                    if isTight { createBar.padding(.top, DinizSpacing.sm) }
                }
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.bottom, DinizSpacing.lg)
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollBounceBehavior(.basedOnSize)
            if !isTight {
                createBar
                    .padding(.horizontal, DinizSpacing.lg)
                    .padding(.top, DinizSpacing.md)
                    // La feuille de l'iPad n'a pas de marge en bas : le bouton garde la sienne.
                    .padding(.bottom, DinizSpacing.lg)
            }
        }
        .onGeometryChange(for: Bool.self) { $0.size.height < Self.tightHeight } action: { isTight = $0 }
    }

    /// Sous cette hauteur, le formulaire et le bouton fixe ne tiennent plus ensemble (iPhone Duo fermé, clavier ouvert).
    private static let tightHeight: CGFloat = 300

    private var createBar: some View {
        VStack(spacing: DinizSpacing.sm) {
            noticeLine
            Button { createGroup() } label: {
                Text("Créer le groupe")
                    .font(DinizFont.interface(16, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(RoundedRectangle(cornerRadius: 22).fill(DinizPalette.textPrimary))
                    .contentShape(RoundedRectangle(cornerRadius: 22))
            }
            .buttonStyle(.plain)
            .disabled(!canCreate)
            .opacity(canCreate ? 1 : 0.35)
        }
    }

    private var canCreate: Bool { !center.groupDraft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isWorking }

    private var photoPicker: some View {
        PhotosPicker(selection: $picked, matching: .images) {
            VStack(spacing: DinizSpacing.sm) {
                ZStack {
                    if let photo {
                        Image(uiImage: photo).resizable().scaledToFill()
                    } else {
                        Image(systemName: "photo")
                            .font(.system(size: 24, weight: .regular))
                            .foregroundStyle(DinizPalette.textMuted)
                    }
                }
                .frame(width: 84, height: 84)
                .clipShape(RoundedRectangle(cornerRadius: 24))
                .overlay {
                    if photo == nil {
                        RoundedRectangle(cornerRadius: 24)
                            .strokeBorder(DinizPalette.textMuted.opacity(0.55), style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
                    }
                }
                Text(photo == nil ? String(localized: "Photo du groupe") : String(localized: "Changer la photo"))
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.bottom, 10)
    }

    private func field(_ placeholder: String, text: Binding<String>, size: CGFloat, lines: ClosedRange<Int>) -> some View {
        TextField(placeholder, text: text, axis: lines.upperBound > 1 ? .vertical : .horizontal)
            .lineLimit(lines)
            .font(DinizFont.interface(size))
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.horizontal, 14)
            .padding(.vertical, 13)
            .frame(minHeight: lines.upperBound > 1 ? 66 : nil, alignment: .topLeading)
            .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
    }

    private func createGroup() {
        work {
            var group = center.groupDraft
            group.title = center.groupDraft.title.trimmingCharacters(in: .whitespacesAndNewlines)
            group.about = center.groupDraft.about.trimmingCharacters(in: .whitespacesAndNewlines)
            onOpen(try await center.createGroup(group))
        }
    }

    // MARK: Commun

    @ViewBuilder
    private var noticeLine: some View {
        if let notice {
            Text(notice)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.auraText)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func work(_ action: @escaping () async throws -> Void) {
        guard !isWorking else { return }
        isWorking = true
        Task {
            do {
                try await action()
                dismiss()
            } catch {
                notice = MessagesCenter.text(for: error)
            }
            isWorking = false
        }
    }
}

// MARK: - Qui écrit

/// « Qui écrit » : le créateur d'un groupe règle qui y écrit, retire la parole, et répond à ceux qui la demandent.
struct GroupWritersScreen: View {
    let model: ConversationModel
    let onOpenProfile: (String) -> Void

    var body: some View {
        ScrollView {
            if let conversation = model.conversation {
                VStack(alignment: .leading, spacing: 18) {
                    WriteModeCard(selection: conversation.writeMode) { mode in
                        if mode != conversation.writeMode { Task { await model.setWriteMode(mode) } }
                    }
                    if let notice = model.notice {
                        Text(notice)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.auraText)
                            .padding(.horizontal, 4)
                    }
                    if conversation.isAnimated { writers(conversation) }
                    if conversation.writeMode == .chosen, !model.writeRequests.isEmpty { requests }
                }
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.top, DinizSpacing.sm)
                .padding(.bottom, DinizSpacing.xxl)
                .dinizTabletColumn(DinizTablet.formWidth)
            }
        }
        .background(DinizPalette.background)
        .toolbarRole(.editor)
        .navigationBarTitleDisplayMode(.inline)
        .dinizHidesTabBar()
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Qui écrit")
                        .font(DinizFont.interface(20, weight: .bold))
                        .foregroundStyle(DinizPalette.textPrimary)
                    if let conversation = model.conversation {
                        Text(verbatim: "\(conversation.title) · " + String(localized: "\(conversation.memberCount) membres"))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .dinizPlain()
        }
        // Les demandes se relisent quand leur nombre change (une nouvelle arrive pendant que la page est ouverte).
        .task(id: model.conversation?.writeRequests) { await model.loadWriteRequests() }
    }

    private func writers(_ conversation: ChatConversation) -> some View {
        let writers = conversation.writers
        return VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            GroupSectionTitle(text: String(localized: "Ils écrivent · \(writers.count)"))
            VStack(spacing: 0) {
                ForEach(writers) { member in
                    HStack(spacing: DinizSpacing.md) {
                        Button { if !member.isMe { onOpenProfile(member.person.handle) } } label: {
                            HStack(spacing: DinizSpacing.md) {
                                DinizAvatar(url: member.person.avatarURL, name: member.person.displayName, size: 36)
                                Text(member.isMe ? String(localized: "\(member.person.displayName) (toi)") : member.person.displayName)
                                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                    .foregroundStyle(DinizPalette.textPrimary)
                                    .lineLimit(1)
                                Spacer(minLength: DinizSpacing.sm)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        if member.role == .owner {
                            Text("Créateur")
                                .font(DinizFont.interface(DinizFontSize.body))
                                .foregroundStyle(DinizPalette.textMuted)
                        } else if conversation.writeMode == .chosen {
                            Button { Task { await model.setWriter(member.person.handle, canWrite: false) } } label: {
                                Text("Retirer la parole")
                                    .font(DinizFont.interface(DinizFontSize.body))
                                    .foregroundStyle(DinizPalette.textSecondary)
                                    .frame(minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 14)
                    .frame(minHeight: 58)
                    .overlay(alignment: .bottom) {
                        if member.id != writers.last?.id { Rectangle().fill(DinizPalette.surfaceRaised).frame(height: 1) }
                    }
                }
            }
            .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
        }
    }

    private var requests: some View {
        let asks = model.writeRequests
        return VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            GroupSectionTitle(text: String(localized: "Demandent à écrire · \(asks.count)"))
            VStack(spacing: 0) {
                ForEach(asks) { ask in
                    VStack(alignment: .leading, spacing: 10) {
                        Button { onOpenProfile(ask.person.handle) } label: {
                            HStack(alignment: .top, spacing: DinizSpacing.md) {
                                DinizAvatar(url: ask.person.avatarURL, name: ask.person.displayName, size: 36)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(ask.person.displayName)
                                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                        .foregroundStyle(DinizPalette.textPrimary)
                                    // La phrase de la personne, telle qu'elle l'a écrite, entre guillemets.
                                    Text(verbatim: "« \(ask.sentence) »")
                                        .font(DinizFont.interface(DinizFontSize.body))
                                        .foregroundStyle(DinizPalette.textSecondary)
                                        .multilineTextAlignment(DinizLanguage.readingAlignment(of: ask.sentence))
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        HStack(spacing: DinizSpacing.sm) {
                            Button { Task { await model.answer(ask, accept: true) } } label: {
                                Text("Donner la parole")
                                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                    .foregroundStyle(DinizPalette.onPrimary)
                                    .padding(.horizontal, 14)
                                    .frame(height: 32)
                                    .background(Capsule().fill(DinizPalette.textPrimary))
                                    .frame(minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            Button { Task { await model.answer(ask, accept: false) } } label: {
                                Text("Non")
                                    .font(DinizFont.interface(DinizFontSize.body))
                                    .foregroundStyle(DinizPalette.textSecondary)
                                    .padding(.horizontal, 14)
                                    .frame(height: 32)
                                    .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                                    .frame(minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                        }
                        .buttonStyle(.plain)
                        .padding(.leading, 48)
                    }
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                    .padding(.bottom, 6)
                    .overlay(alignment: .bottom) {
                        if ask.id != asks.last?.id { Rectangle().fill(DinizPalette.surfaceRaised).frame(height: 1) }
                    }
                }
            }
            .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
        }
    }
}

// MARK: - Lire un groupe animé

/// Le bas d'un groupe où je n'écris pas : je le lis, je donne mon aura, et je peux demander la parole quand son
/// créateur la donne.
struct GroupReaderFooter: View {
    let model: ConversationModel
    let conversation: ChatConversation
    @State private var isAsking = false

    var body: some View {
        HStack(spacing: DinizSpacing.md) {
            Text("Tu lis ce groupe.\nAppui long sur un message : ton aura.")
                .font(DinizFont.interface(DinizFontSize.body))
                .lineSpacing(2)
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            if conversation.writeMode == .chosen {
                if conversation.myWriteAsk == .pending {
                    Text("Demande envoyée")
                        .font(DinizFont.interface(DinizFontSize.body + 1, weight: .medium))
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.horizontal, DinizSpacing.lg)
                        .frame(height: 38)
                } else {
                    Button { isAsking = true } label: {
                        Text("Demander à écrire")
                            .font(DinizFont.interface(DinizFontSize.body + 1, weight: .medium))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .padding(.horizontal, DinizSpacing.lg)
                            .frame(height: 38)
                            .background(Capsule().fill(DinizPalette.surface))
                            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.top, DinizSpacing.md)
        .overlay(alignment: .top) { Rectangle().fill(DinizPalette.border).frame(height: 1) }
        .sheet(isPresented: $isAsking) {
            Group {
                AskToWriteSheet(owner: conversation.writers.first?.person.displayName ?? conversation.title) { sentence in
                    try await model.askToWrite(sentence)
                }
            }
            .dinizLayer(.transient)
        }
    }
}

/// « Demander à écrire » : une phrase, que seul le créateur du groupe lit.
private struct AskToWriteSheet: View {
    let owner: String
    let onSend: (String) async throws -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var sentence = ""
    @State private var notice: String?
    @State private var isSending = false
    @FocusState private var isFocused: Bool
    private static let limit = 140

    private var trimmed: String { sentence.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text("Demander à écrire")
                .font(DinizFont.interface(22, weight: .bold))
                .dinizTracking(-0.4)
            Text("Une phrase pour \(owner) : pourquoi tu veux écrire ici. Personne d'autre ne la lit.")
                .font(DinizFont.interface(DinizFontSize.body + 1))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            TextField(String(localized: "Ta phrase"), text: $sentence, axis: .vertical)
                .lineLimit(2...4)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .focused($isFocused)
                .padding(.horizontal, 14)
                .padding(.vertical, 13)
                .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
                .onChange(of: sentence) { _, value in
                    if value.count > Self.limit { sentence = String(value.prefix(Self.limit)) }
                }
            Text(verbatim: "\(sentence.count) / \(Self.limit)")
                .font(DinizFont.interface(DinizFontSize.caption).monospacedDigit())
                .foregroundStyle(DinizPalette.textMuted)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .padding(.top, -DinizSpacing.sm)
            if let notice {
                Text(notice)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Button(action: send) {
                Text("Envoyer")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(trimmed.isEmpty || isSending)
            .opacity(trimmed.isEmpty || isSending ? 0.35 : 1)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizFittedSheet()
        .dinizSwipeDownClosesKeyboard()
        .onAppear { isFocused = true }
    }

    /// La feuille ne se referme qu'une fois la demande partie : en cas de refus, la phrase reste et la raison est dite.
    private func send() {
        isSending = true
        Task {
            do {
                try await onSend(trimmed)
                dismiss()
            } catch {
                notice = MessagesCenter.text(for: error)
            }
            isSending = false
        }
    }
}

// MARK: - L'aura d'un message

/// Sous un message d'un groupe : l'aura qu'il a reçue.
struct MessageAuraLine: View {
    let aura: ChatAura

    var body: some View {
        HStack(spacing: 4) {
            AuraSparkleShape().fill(DinizPalette.auraText).frame(width: 10, height: 10)
            Text(verbatim: aura.total < 0 ? "− \(abs(aura.total).formatted())" : aura.total.formatted())
                .font(DinizFont.interface(DinizFontSize.caption, weight: aura.mine == 0 ? .regular : .semibold))
                .foregroundStyle(DinizPalette.auraText)
        }
        .padding(.horizontal, 2)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Aura : \(aura.total)"))
    }
}

/// En tête des actions d'un message d'un groupe : mon aura sur lui, de −5 à +5, un point à la fois. Les crans sont
/// ceux du bouton Aura des œuvres : verts en positif, rouges en négatif (remplis à l'envers).
struct MessageAuraControl: View {
    let model: ConversationModel
    let message: ChatMessage
    private static let cap = 5

    var body: some View {
        // Mon don tel que je viens de le choisir (il change pendant que la feuille est ouverte).
        let given = model.aura(on: message)
        HStack(spacing: DinizSpacing.md) {
            step("minus", label: String(localized: "Un point d'aura de moins"), isEnabled: given > -Self.cap, by: -1)
            VStack(spacing: 6) {
                Text(given == 0 ? String(localized: "Ton aura") : String(localized: "Ton aura : \(signed(given))"))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(given == 0 ? DinizPalette.textPrimary : DinizPalette.auraText)
                    .contentTransition(.numericText(value: Double(given)))
                HStack(spacing: 3) {
                    ForEach(0..<Self.cap, id: \.self) { index in
                        let lit = given < 0 ? index >= Self.cap - abs(given) : index < given
                        Capsule()
                            .fill(lit
                                ? AnyShapeStyle(LinearGradient(colors: given < 0 ? DinizGradient.negative : DinizGradient.positive, startPoint: .leading, endPoint: .trailing))
                                : AnyShapeStyle(DinizPalette.border))
                            .frame(width: 22, height: 4)
                    }
                }
                .accessibilityHidden(true)
            }
            .frame(maxWidth: .infinity)
            .animation(.easeOut(duration: 0.15), value: given)
            step("plus", label: String(localized: "Un point d'aura de plus"), isEnabled: given < Self.cap, by: 1)
        }
        .padding(.horizontal, DinizSpacing.sm)
        .frame(minHeight: 64)
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
    }

    /// « + 3 », « − 2 ».
    private func signed(_ points: Int) -> String { (points > 0 ? "+ " : "− ") + abs(points).formatted() }

    private func step(_ symbol: String, label: String, isEnabled: Bool, by change: Int) -> some View {
        Button {
            let points = model.aura(on: message) + change
            guard abs(points) <= Self.cap else { return }
            UISelectionFeedbackGenerator().selectionChanged()
            Task { await model.giveAura(message, points: points) }
        } label: {
            Image(systemName: symbol)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: 40, height: 40)
                .background(Circle().fill(DinizPalette.surfaceRaised))
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .opacity(isEnabled ? 1 : 0.35)
        .accessibilityLabel(label)
    }
}
