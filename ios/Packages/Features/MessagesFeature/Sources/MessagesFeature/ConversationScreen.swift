import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import DinizDomain
import DinizUIKit

/// Une conversation : à deux ou en groupe (animé par son créateur, ou non) ; une demande s'y lit avant d'être acceptée.
struct ConversationScreen: View {
    let model: ConversationModel
    let center: MessagesCenter
    let onOpenProfile: (String) -> Void
    @Environment(\.messagesPath) private var path
    @Environment(\.dinizVoiceCaller) private var caller
    @State private var acting: ChatMessage?
    @State private var openedWork: OpenedWork?
    @State private var viewing: ChatMessage?
    @State private var isShowingOptions = false
    /// Le jeton de cette page auprès du centre : il sait ainsi quelles conversations sont à l'écran.
    @State private var page = UUID()

    /// Le thème de la conversation : son fond couvre tout l'écran, son mode vaut pour la barre du haut et l'écriture.
    private var theme: ChatTheme { ChatTheme(key: model.conversation?.theme ?? "") }

    var body: some View {
        VStack(spacing: 0) {
            if let conversation = model.conversation {
                if conversation.isRequest { requestBanner(conversation) }
                messagesList(conversation)
                footer(conversation)
            } else if model.loadState == .failed {
                DinizLoadFailure(String(localized: "Impossible d'ouvrir la conversation")) { Task { await model.load() } }
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background { Rectangle().fill(theme.background ?? AnyShapeStyle(DinizPalette.background)).ignoresSafeArea() }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarRole(.editor)
        // Dans une conversation, la barre d'onglets laisse la place au champ d'écriture.
        .dinizHidesTabBar()
        .toolbar {
            if let conversation = model.conversation {
                ToolbarItem(placement: .principal) { header(conversation) }
                    .dinizPlain()
                ToolbarItem(placement: .topBarTrailing) {
                    HStack(spacing: 0) {
                        // Appeler, à deux seulement (pas en groupe), quand on peut s'écrire.
                        if let caller, let other = callable(conversation) {
                            Button { caller.call(other) } label: {
                                Image(systemName: "phone").font(.system(size: 17, weight: .regular))
                                    .frame(width: 44, height: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Appeler \(conversation.title)")
                        }
                        Button {
                            if conversation.kind == .direct { isShowingOptions = true } else { path.push(.details(model.id)) }
                        } label: {
                            Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold))
                                .frame(width: 44, height: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Options de la conversation")
                    }
                }
                .dinizPlain()
            }
        }
        // Un thème coloré impose son mode à la conversation (pas aux feuilles qu'elle ouvre).
        .modifier(ThemeScheme(scheme: theme.scheme))
        .task {
            await model.load()
            await center.read(model.id)
        }
        .onAppear { center.shown(model.id, page: page) }
        .onDisappear { center.closed(model.id, page: page) }
        .sheet(item: $acting) { message in
            Group {
            MessageActionsSheet(model: model, message: message, conversation: model.conversation)
            }
            .dinizLayer(.transient)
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
        .sheet(isPresented: $isShowingOptions) {
            Group {
                if let conversation = model.conversation {
                    ConversationOptionsSheet(model: model, center: center, conversation: conversation, onOpenProfile: onOpenProfile) {
                        path.reset()
                    }
                }
            }
            .dinizLayer(.transient)
        }
    }

    // MARK: En-tête

    private func header(_ conversation: ChatConversation) -> some View {
        // Le groupe que j'anime : son nom ouvre « Qui écrit » ; les détails restent sous « ••• ».
        let opensWriters = conversation.kind == .group && conversation.isOwner
        return Button { path.push(opensWriters ? .writers(model.id) : .details(model.id)) } label: {
            HStack(spacing: 10) {
                ConversationAvatar(conversation: conversation, size: conversation.kind == .group ? 38 : 34)
                VStack(alignment: .leading, spacing: 1) {
                    Text(conversation.title)
                        .font(conversation.kind == .project ? DinizFont.oeuvre(19) : DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .semibold))
                        .lineLimit(1)
                    // Un groupe dit qui écrit et combien le lisent : la ligne rétrécit un peu avant de se couper.
                    Text(conversation.subtitle)
                        .font(DinizFont.interface(conversation.kind == .group ? DinizFontSize.caption : DinizFontSize.caption + 1))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.9)
                }
            }
            .foregroundStyle(DinizPalette.textPrimary)
            // Toute la place entre le retour et les boutons de droite, sur iPhone comme dans la colonne de l'iPad.
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .buttonStyle(.plain)
        .accessibilityHint(opensWriters ? String(localized: "Qui écrit") : String(localized: "Détails de la conversation"))
    }

    /// L'autre personne, si on peut l'appeler : une conversation à deux, acceptée, où l'on peut écrire.
    private func callable(_ conversation: ChatConversation) -> Person? {
        guard conversation.kind == .direct, !conversation.isRequest, conversation.canWrite, !conversation.blockedByMe else { return nil }
        return conversation.other
    }

    /// Dans un groupe, la demande est une invitation : c'est le groupe qui ne sait rien, pas une personne.
    private func requestBanner(_ conversation: ChatConversation) -> some View {
        Text(conversation.kind == .group
            ? String(localized: "Invitation · le groupe ne sait pas que tu lis")
            : String(localized: "Demande · \(conversation.title) ne sait pas que tu lis"))
            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            .foregroundStyle(DinizPalette.textSecondary)
            .padding(.horizontal, DinizSpacing.md)
            .frame(height: 28)
            .background(Capsule().fill(DinizPalette.surface))
            .padding(.top, DinizSpacing.sm)
    }

    // MARK: Messages

    private func messagesList(_ conversation: ChatConversation) -> some View {
        let messages = model.messages
        let lastMine = messages.last { $0.isMine }
        return ScrollView {
            LazyVStack(spacing: 4) {
                if model.hasEarlier, !messages.isEmpty {
                    ProgressView()
                        .tint(DinizPalette.textSecondary)
                        .padding(.vertical, DinizSpacing.md)
                        .task { await model.loadEarlier() }
                }
                if let project = conversation.project { ProjectCard(project: project) }
                ForEach(Array(messages.enumerated()), id: \.element.id) { index, message in
                    let previous = index > 0 ? messages[index - 1] : nil
                    if ChatFormat.needsSeparator(before: message.createdAt, previous: previous?.createdAt) {
                        Text(ChatFormat.separator(message.createdAt))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                            .padding(.vertical, DinizSpacing.sm)
                    }
                    MessageRow(
                        message: message,
                        theme: theme,
                        inGroup: conversation.kind != .direct,
                        // Un groupe animé se lit comme un fil : chaque message dit qui l'écrit, et quand.
                        isAnimated: conversation.isAnimated,
                        showsAuthor: conversation.isAnimated
                            || (conversation.kind != .direct && previous?.author?.handle != message.author?.handle),
                        showsAura: conversation.kind == .group,
                        onLongPress: { acting = message },
                        // Un appui long sur une photo ou une œuvre ouvre les actions, pas la photo au lâcher.
                        onOpenMedia: { _ in if acting == nil { viewing = message } },
                        onOpenWork: { work in if acting == nil { openedWork = OpenedWork(id: work.id) } }
                    )
                    .padding(.top, conversation.isAnimated ? 10 : previous?.isMine == message.isMine ? 0 : 6)
                    if message.edited || message.ephemeral { badges(message) }
                    if message.id == lastMine?.id, let seen = seenText(conversation, after: message) {
                        Text(seen)
                            .font(DinizFont.interface(DinizFontSize.label + 0.5))
                            .foregroundStyle(DinizPalette.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .trailing)
                            .padding(.trailing, 4)
                    }
                }
                if !model.typingNames.isEmpty { TypingBubble(names: model.typingNames, fill: theme.theirs) }
            }
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.bottom, DinizSpacing.sm)
        }
        .defaultScrollAnchor(.bottom)
        // Même avec peu de messages, la liste suit le doigt : glisser vers le bas referme le clavier.
        .scrollBounceBehavior(.always, axes: .vertical)
        .scrollDismissesKeyboard(.interactively)
    }

    private func badges(_ message: ChatMessage) -> some View {
        HStack(spacing: 6) {
            if message.edited { Text("Modifié") }
            if message.ephemeral { Image(systemName: "timer").accessibilityLabel("Éphémère") }
        }
        .font(DinizFont.interface(DinizFontSize.label + 0.5))
        .foregroundStyle(DinizPalette.textSecondary)
        .frame(maxWidth: .infinity, alignment: message.isMine ? .trailing : .leading)
        .padding(.horizontal, 4)
    }

    /// « Vu à 20:41 » sous mon dernier message, à deux ; « Vu par Lina, Yanis » en groupe.
    private func seenText(_ conversation: ChatConversation, after message: ChatMessage) -> String? {
        let readers = conversation.reads.filter { $0.readAt >= message.createdAt }
        guard !readers.isEmpty else { return nil }
        if conversation.kind == .direct, let read = readers.first {
            return String(localized: "Vu à \(read.readAt.formatted(date: .omitted, time: .shortened))")
        }
        return String(localized: "Vu par \(readers.map(\.name).formatted(.list(type: .and)))")
    }

    // MARK: Bas de l'écran

    @ViewBuilder
    private func footer(_ conversation: ChatConversation) -> some View {
        VStack(spacing: DinizSpacing.sm) {
            if let notice = model.notice {
                Text(notice)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, DinizSpacing.xl)
            }
            if conversation.isRequest {
                RequestFooter(model: model, conversation: conversation) { isShowingOptions = true } onRefused: { path.pop() }
            } else if conversation.canWrite {
                ChatComposer(model: model, conversation: conversation)
            } else if conversation.kind == .group {
                GroupReaderFooter(model: model, conversation: conversation)
            } else {
                Text(conversation.cannotWrite)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(DinizSpacing.lg)
            }
        }
        .padding(.bottom, DinizSpacing.sm)
    }
}

/// Le projet d'une conversation d'équipe, en tête : son format, son tournage, son lieu.
private struct ProjectCard: View {
    let project: ChatProject

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("PROJET")
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                .dinizTracking(2)
                .foregroundStyle(DinizPalette.textSecondary)
            Text(project.title).font(DinizFont.oeuvre(24)).foregroundStyle(DinizPalette.textPrimary)
            if !line.isEmpty {
                Text(line).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(DinizSpacing.lg)
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        .padding(.vertical, DinizSpacing.sm)
    }

    /// « Court-métrage · 12 → 18 janv. · Tanger ».
    private var line: String {
        var parts: [String] = []
        if !project.kind.isEmpty { parts.append(project.kind) }
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.dateFormat = "yyyy-MM-dd"
        if let start = parser.date(from: project.shootStart) {
            let first = start.formatted(.dateTime.day().month(.abbreviated))
            if let end = parser.date(from: project.shootEnd), end != start {
                let last = end.formatted(.dateTime.day().month(.abbreviated))
                parts.append("\(first) → \(last)")
            } else {
                parts.append(first)
            }
        }
        if !project.city.isEmpty { parts.append(project.city) }
        return parts.joined(separator: " · ")
    }
}

/// « … est en train d'écrire » : trois points dans une bulle.
private struct TypingBubble: View {
    let names: [String]
    let fill: AnyShapeStyle
    @State private var phase = 0

    var body: some View {
        HStack(spacing: 4) {
            ForEach(0..<3, id: \.self) { index in
                Circle()
                    .fill(DinizPalette.textSecondary.opacity(index == phase ? 1 : 0.45))
                    .frame(width: 6, height: 6)
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 36)
        .background(UnevenRoundedRectangle(topLeadingRadius: 18, bottomLeadingRadius: 6, bottomTrailingRadius: 18, topTrailingRadius: 18).fill(fill))
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.top, 4)
        .accessibilityElement()
        .accessibilityLabel(String(localized: "\(names.formatted(.list(type: .and))) écrit"))
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(350))
                phase = (phase + 1) % 3
            }
        }
    }
}

/// Une demande ouverte : la lire, puis l'accepter ou la refuser.
private struct RequestFooter: View {
    let model: ConversationModel
    let conversation: ChatConversation
    let onMore: () -> Void
    let onRefused: () -> Void

    var body: some View {
        VStack(spacing: DinizSpacing.md) {
            Text(explanation)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
            HStack(spacing: DinizSpacing.md) {
                Button {
                    Task { if await model.refuse() { onRefused() } }
                } label: {
                    Text("Refuser")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(maxWidth: .infinity, minHeight: 50)
                        .background(Capsule().fill(DinizPalette.surfaceRaised))
                }
                Button {
                    Task { await model.accept() }
                } label: {
                    Text("Accepter")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .bold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 50)
                        .background(Capsule().fill(DinizPalette.textPrimary))
                }
            }
            .buttonStyle(.plain)
            // Dans un groupe, il n'y a pas une personne à bloquer ici (la feuille s'ouvrirait vide) : ses membres sont sous
            // « ••• », et un message se signale d'un appui long.
            if conversation.kind == .direct {
                Button("Bloquer ou signaler", action: onMore)
                    .font(DinizFont.interface(DinizFontSize.body + 1, weight: .semibold))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.sm)
    }

    /// Ce qu'accepter change. Dans un groupe, on y entre ; retirer ses messages tant que l'autre n'a pas accepté ne vaut
    /// qu'à deux.
    private var explanation: String {
        if conversation.kind == .group {
            return String(localized: "Accepter te fait entrer dans le groupe, et ses membres verront que tu as lu.")
        }
        return String(localized: "Accepter ouvre la conversation, et \(conversation.title) verra que tu as lu. Tant que tu n'as pas accepté, la personne peut retirer ses messages.")
    }
}

/// Le champ d'écriture : photos et vidéos, texte, message vocal ; la réponse ou la modification en cours au-dessus.
private struct ChatComposer: View {
    @Bindable var model: ConversationModel
    let conversation: ChatConversation
    @State private var picked: [PhotosPickerItem] = []
    @State private var recorder = VoiceRecorder()
    @FocusState private var focused: Bool

    var body: some View {
        VStack(spacing: DinizSpacing.sm) {
            if let reply = model.replyTo { banner(title: String(localized: "Répondre à \(reply.author?.displayName ?? "")"), text: reply.text) { model.replyTo = nil } }
            if model.editing != nil { banner(title: String(localized: "Modifier le message"), text: "") { model.cancelEditing() } }
            if recorder.isRecording || model.unsentVoice != nil { recording } else { field }
            if recorder.denied {
                Text("Autorise le micro dans Réglages pour enregistrer un message vocal.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
        }
        .padding(.horizontal, DinizSpacing.md)
        // « Répondre » ou « Modifier » choisi dans les actions d'un message : le clavier s'ouvre, une fois la feuille
        // des actions refermée (pas de clavier derrière une feuille).
        .onChange(of: model.replyTo?.id) { _, id in if id != nil { focusSoon() } }
        .onChange(of: model.editing?.id) { _, id in if id != nil { focusSoon() } }
        .onChange(of: picked) { _, items in
            guard !items.isEmpty else { return }
            Task {
                var uploads: [MediaUpload] = []
                for item in items {
                    guard let data = try? await item.loadTransferable(type: Data.self) else { continue }
                    if item.supportedContentTypes.contains(where: { $0.conforms(to: .movie) }) {
                        uploads.append(MediaUpload(data: data, filename: "video.mov"))
                    } else if let jpeg = UIImage(data: data)?.jpegData(compressionQuality: 0.9) {
                        // Les photos de l'iPhone (HEIC) partent en JPEG, que le serveur accepte.
                        uploads.append(MediaUpload(data: jpeg, filename: "photo.jpg"))
                    }
                }
                picked = []
                let unread = items.count - uploads.count
                // Aucune photo lue (dans iCloud, sans réseau) : rien ne part, surtout pas le texte en cours.
                if !uploads.isEmpty { await model.send(media: uploads) }
                if unread > 0, model.notice == nil {
                    model.notice = String(localized: "Une partie de ta sélection n'a pas pu être lue. Vérifie le réseau et réessaie.")
                }
            }
        }
    }

    private func focusSoon() {
        Task {
            try? await Task.sleep(for: .milliseconds(400))
            focused = true
        }
    }

    private var field: some View {
        HStack(spacing: 10) {
            PhotosPicker(selection: $picked, maxSelectionCount: 10, matching: .any(of: [.images, .videos])) {
                Image(systemName: "photo.on.rectangle.angled")
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(width: 42, height: 42)
                    .background(Circle().fill(DinizPalette.surfaceRaised))
            }
            // Un message en cours de modification ne reçoit pas de photo.
            .disabled(model.editing != nil)
            .opacity(model.editing == nil ? 1 : 0.35)
            .accessibilityLabel("Joindre des photos ou des vidéos")
            HStack(spacing: DinizSpacing.sm) {
                TextField(String(localized: "Message"), text: $model.draft, axis: .vertical)
                    .lineLimit(1...5)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .focused($focused)
                    .onChange(of: model.draft) { model.draftChanged() }
                    .accessibilityLabel(String(localized: "Écrire à \(conversation.title)"))
                if model.draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && model.editing == nil {
                    Button { Task { await recorder.start() } } label: {
                        Image(systemName: "mic").font(.system(size: 18, weight: .medium))
                    }
                    .accessibilityLabel("Enregistrer un message vocal")
                } else {
                    Button { Task { await model.send() } } label: {
                        Image(systemName: "arrow.up")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundStyle(DinizPalette.onPrimary)
                            .frame(width: 30, height: 30)
                            .background(Circle().fill(DinizPalette.textPrimary))
                    }
                    .accessibilityLabel(model.editing == nil ? String(localized: "Envoyer") : String(localized: "Enregistrer la modification"))
                }
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.leading, DinizSpacing.lg)
            .padding(.trailing, 8)
            .padding(.vertical, 7)
            .frame(minHeight: 44)
            .background(RoundedRectangle(cornerRadius: 22).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 22).strokeBorder(DinizPalette.border, lineWidth: 1))
        }
    }

    /// L'enregistrement en cours ; ou le message vocal qui n'est pas parti, à renvoyer ou à jeter.
    private var recording: some View {
        HStack(spacing: DinizSpacing.md) {
            Button {
                if recorder.isRecording { recorder.cancel() } else { model.discardUnsentVoice() }
            } label: {
                Image(systemName: "trash").font(.system(size: 17, weight: .medium)).frame(width: 42, height: 42)
            }
            .accessibilityLabel("Annuler le message vocal")
            if recorder.isRecording { Circle().fill(DinizPalette.live).frame(width: 10, height: 10) }
            Text(ChatFormat.duration(recorder.isRecording ? recorder.elapsed : model.unsentVoice?.duration ?? 0))
                .font(DinizFont.interface(DinizFontSize.bodyLarge).monospacedDigit())
            Spacer()
            Button {
                if let voice = recorder.isRecording ? recorder.finish() : model.unsentVoice { Task { await model.sendVoice(voice) } }
            } label: {
                Image(systemName: "arrow.up")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(DinizPalette.textPrimary))
            }
            .accessibilityLabel("Envoyer le message vocal")
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.sm)
        .frame(height: 50)
        .background(RoundedRectangle(cornerRadius: 25).fill(DinizPalette.surface))
    }

    private func banner(title: String, text: String, onCancel: @escaping () -> Void) -> some View {
        HStack(spacing: DinizSpacing.sm) {
            Rectangle().fill(DinizPalette.textPrimary).frame(width: 3, height: 32)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
                if !text.isEmpty {
                    Text(text).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary).lineLimit(1)
                }
            }
            Spacer()
            Button(action: onCancel) { Image(systemName: "xmark").font(.system(size: 13, weight: .bold)) }
                .accessibilityLabel("Annuler")
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.sm)
    }
}

/// Le mode clair ou sombre qu'impose un thème coloré à la conversation et à sa barre du haut ; rien sans thème.
private struct ThemeScheme: ViewModifier {
    let scheme: ColorScheme?

    func body(content: Content) -> some View {
        if let scheme {
            content
                .environment(\.colorScheme, scheme)
                .toolbarColorScheme(scheme, for: .navigationBar)
        } else {
            content
        }
    }
}
