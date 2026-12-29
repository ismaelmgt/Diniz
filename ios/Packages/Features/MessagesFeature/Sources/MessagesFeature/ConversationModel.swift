import Foundation
import Observation
import DinizDomain

/// Une conversation ouverte : ses messages, ce que j'écris, et ce que j'en fais (répondre, modifier, supprimer…).
@MainActor
@Observable
final class ConversationModel {
    let id: String
    private(set) var conversation: ChatConversation?
    private(set) var messages: [ChatMessage] = []
    private(set) var loadState: LoadState = .idle
    private(set) var hasEarlier = true
    /// Un refus ou une panne à dire, sous la conversation.
    var notice: String?
    var draft = ""
    /// Le message auquel je réponds (cité au-dessus du champ).
    var replyTo: ChatMessage?
    /// Mon message en cours de modification (son texte est dans le champ).
    var editing: ChatMessage?
    /// Un message vocal qui n'est pas parti : il attend dans le champ, à renvoyer ou à jeter.
    private(set) var unsentVoice: VoiceRecording?
    /// Mon aura sur un message telle que je viens de la choisir, avant la réponse du serveur.
    private(set) var choosingAura: [String: Int] = [:]
    /// Groupe que j'anime : les demandes pour écrire qui attendent ma réponse.
    private(set) var writeRequests: [ChatWriteRequest] = []
    /// Les autres qui écrivent en ce moment (identifiant → jusqu'à quand).
    private(set) var typing: [String: Date] = [:]
    private let chats: ManageChats
    private weak var center: MessagesCenter?
    private var lastTyping = Date.distantPast
    /// Ce que j'écrivais avant de modifier un message : il revient dans le champ ensuite.
    private var heldDraft = ""
    /// Le dernier message reçu du serveur : la suite se demande à partir de lui. Pas mes envois : un message arrivé
    /// pendant l'un d'eux peut le précéder, et se perdrait.
    private var lastReceived: String?
    /// Les envois partent l'un après l'autre, dans l'ordre : une vidéo qui part n'en bloque aucun.
    private var sending: Task<Bool, Never>?
    private var loadNotice: String?
    private var isReplacing = false
    private var needsReplacing = false
    /// Une page de messages, comme le serveur la découpe.
    private static let page = 50
    /// Un message va jusque-là (la limite du serveur).
    static let maxText = 4_000

    init(id: String, chats: ManageChats, center: MessagesCenter) {
        self.id = id
        self.chats = chats
        self.center = center
    }

    // MARK: - Lecture

    func load() async {
        if conversation == nil { loadState = .loading }
        do {
            async let header = chats.conversation(id: id)
            try await readLatestPage()
            conversation = try await header
            loadState = .loaded
            // La panne d'avant est passée ; un autre refus reste dit.
            if notice == loadNotice { notice = nil }
            loadNotice = nil
        } catch {
            // La page a quitté l'écran pendant le chargement (sur iPad, on choisit une autre conversation alors qu'une
            // page est ouverte par-dessus) : ce n'est pas une panne, elle recharge à son retour.
            guard !Task.isCancelled else { return }
            if conversation == nil { loadState = .failed }
            notice = MessagesCenter.text(for: error)
            loadNotice = notice
        }
    }

    /// Les messages d'avant, quand on remonte ; sans réseau, l'essai se répète tant qu'on les attend.
    func loadEarlier() async {
        while hasEarlier, !Task.isCancelled, let first = messages.first {
            if let earlier = try? await chats.messages(conversationID: id, before: first.id) {
                hasEarlier = earlier.count >= Self.page
                insert(earlier)
                return
            }
            try? await Task.sleep(for: .seconds(3))
        }
    }

    /// Les messages arrivés depuis le dernier reçu (ils comptent comme lus).
    func fetchNew() async {
        guard var last = lastReceived else { return await load() }
        do {
            while true {
                let fresh = try await chats.messages(conversationID: id, after: last)
                insert(fresh)
                guard let newest = fresh.last else { break }
                last = newest.id
                lastReceived = last
                if fresh.count < Self.page { break }
            }
            await refreshHeader()
        } catch {
            // Le dernier reçu a pu être supprimé entre-temps : la suite ne se demande plus à partir de lui.
            guard !Task.isCancelled else { return }
            await catchUp()
        }
    }

    /// Après une absence (l'app en arrière-plan, la connexion coupée) : la dernière page fait foi, avec ce qui a été
    /// écrit, modifié, supprimé ou reçu comme réactions entre-temps.
    func catchUp() async {
        guard conversation != nil else { return await load() }
        guard (try? await readLatestPage()) != nil else { return }
        await refreshHeader()
    }

    /// Relit la dernière page ; les messages plus anciens déjà affichés restent au-dessus, s'ils la touchent.
    private func readLatestPage() async throws {
        let before = Set(messages.map(\.id))
        let page = try await chats.messages(conversationID: id)
        let inPage = Set(page.map(\.id))
        // Mes messages partis pendant cette lecture : elle ne les connaît pas encore.
        let sentMeanwhile = messages.filter { !before.contains($0.id) && !inPage.contains($0.id) }
        var older: [ChatMessage] = []
        if page.count >= Self.page, let first = page.first, messages.contains(where: { inPage.contains($0.id) }) {
            older = messages.filter { before.contains($0.id) && !inPage.contains($0.id) && $0.createdAt < first.createdAt }
        }
        messages = older + page
        insert(sentMeanwhile)
        if older.isEmpty { hasEarlier = page.count >= Self.page }
        lastReceived = page.last?.id
    }

    /// Ajoute les messages qui manquent, chacun à sa place dans le temps.
    private func insert(_ fresh: [ChatMessage]) {
        let known = Set(messages.map(\.id))
        let missing = fresh.filter { !known.contains($0.id) }
        guard !missing.isEmpty else { return }
        messages = (messages + missing).sorted { $0.createdAt < $1.createdAt }
    }

    func refreshHeader() async {
        if let fresh = try? await chats.conversation(id: id) { conversation = fresh }
    }

    /// Ce qu'annonce le temps réel pour cette conversation.
    func handle(_ event: ChatEvent) {
        switch event {
        case .message:
            Task { await received() }
        case .messageUpdated(_, let messageID):
            Task { await replace(messageID) }
        case .messageDeleted(_, let messageID):
            removed(messageID)
        case .read, .conversation:
            Task { await refreshHeader() }
        case .typing(_, let handle):
            typing[handle] = Date().addingTimeInterval(5)
            Task {
                try? await Task.sleep(for: .seconds(5.2))
                typing = typing.filter { $0.value > Date() }
            }
        case .conversationDeleted:
            conversation = nil
            messages = []
            lastReceived = nil
            loadState = .failed
        case .reconnected:
            Task { await catchUp() }
        }
    }

    /// Un message vient d'arriver dans cette conversation, affichée à l'écran.
    func received() async {
        typing = [:]
        await fetchNew()
    }

    /// Les noms de ceux qui écrivent en ce moment.
    var typingNames: [String] {
        let now = Date()
        let handles = typing.filter { $0.value > now }.map(\.key)
        return handles.compactMap { handle in conversation?.members.first { $0.person.handle == handle }.map { $0.nickname.isEmpty ? $0.person.displayName : $0.nickname } }
    }

    // MARK: - Écrire

    /// Quelque chose attend d'être envoyé : un texte, une modification, un message vocal.
    var hasUnsent: Bool {
        !draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || editing != nil || unsentVoice != nil
    }

    func draftChanged() {
        if draft.unicodeScalars.count > Self.maxText {
            draft = String(String.UnicodeScalarView(draft.unicodeScalars.prefix(Self.maxText)))
            notice = String(localized: "Un message va jusqu'à \(Self.maxText) caractères : la suite est coupée.")
        }
        guard Date().timeIntervalSince(lastTyping) > 3, !draft.isEmpty else { return }
        lastTyping = Date()
        Task { await chats.typing(conversationID: id) }
    }

    func send(media: [MediaUpload] = []) async {
        let text = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        if let editing {
            // Des photos choisies juste avant de modifier un message partent seules : le champ porte l'ancien texte.
            guard media.isEmpty else {
                _ = await deliver(text: "", media: media, replyTo: nil)
                return
            }
            guard !text.isEmpty else { return }
            await edit(editing, text: text)
            return
        }
        guard !text.isEmpty || !media.isEmpty else { return }
        let reply = replyTo
        // Le champ se libère tout de suite : ce que j'écris pendant l'envoi est le message suivant.
        draft = ""
        replyTo = nil
        notice = nil
        guard await !deliver(text: text, media: media, replyTo: reply) else { return }
        // Pas parti : le texte revient, devant ce que j'ai pu écrire depuis.
        if editing == nil {
            draft = [text, draft].filter { !$0.isEmpty }.joined(separator: "\n")
            if replyTo == nil { replyTo = reply }
        } else {
            heldDraft = [text, heldDraft].filter { !$0.isEmpty }.joined(separator: "\n")
        }
    }

    func sendVoice(_ recording: VoiceRecording) async {
        unsentVoice = nil
        let reply = replyTo
        replyTo = nil
        if await !deliver(text: "", media: [recording.media], replyTo: reply) {
            unsentVoice = recording
            if replyTo == nil, editing == nil { replyTo = reply }
        }
    }

    func discardUnsentVoice() { unsentVoice = nil }

    /// Envoie après les envois déjà en cours ; faux s'il n'est pas parti (la raison est dite).
    private func deliver(text: String, media: [MediaUpload], replyTo reply: ChatMessage?) async -> Bool {
        let previous = sending
        let task = Task { () -> Bool in
            _ = await previous?.value
            do {
                let sent = try await chats.send(conversationID: id, text: text, media: media, replyTo: reply?.id ?? "")
                insert([sent])
                notice = nil
                return true
            } catch {
                notice = MessagesCenter.text(for: error)
                return false
            }
        }
        sending = task
        return await task.value
    }

    func startEditing(_ message: ChatMessage) {
        if editing == nil { heldDraft = draft }
        replyTo = nil
        editing = message
        draft = message.text
    }

    func cancelEditing() {
        editing = nil
        draft = heldDraft
        heldDraft = ""
    }

    private func edit(_ message: ChatMessage, text: String) async {
        do {
            let updated = try await chats.edit(messageID: message.id, text: text)
            put(updated)
            // Une autre modification a pu commencer entre-temps.
            if editing?.id == message.id { cancelEditing() }
            notice = nil
        } catch {
            notice = MessagesCenter.text(for: error)
        }
    }

    // MARK: - Un message

    func delete(_ message: ChatMessage) async {
        do {
            try await chats.delete(messageID: message.id)
            removed(message.id)
            notice = nil
        } catch {
            notice = MessagesCenter.text(for: error)
        }
    }

    func react(_ message: ChatMessage, emoji: String?) async {
        do {
            put(try await chats.react(messageID: message.id, emoji: emoji))
            notice = nil
        } catch {
            notice = MessagesCenter.text(for: error)
        }
    }

    func report(_ message: ChatMessage, reason: ReportReason) async -> Bool {
        do {
            try await chats.report(messageID: message.id, reason: reason)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    func forward(_ message: ChatMessage, to conversationIDs: [String]) async -> Bool {
        do {
            _ = try await chats.forward(messageID: message.id, to: conversationIDs)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    // MARK: - La conversation

    func accept() async {
        await change { try await $0.accept(conversationID: $1) }
        await load()
    }

    func refuse() async -> Bool {
        do {
            try await chats.refuse(conversationID: id)
            await center?.gone(id)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    func removeForMe() async -> Bool {
        do {
            try await chats.remove(conversationID: id)
            await center?.gone(id)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    func removeAndBlock() async -> Bool {
        do {
            try await chats.removeAndBlock(conversationID: id)
            await center?.gone(id)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    func leave() async -> Bool {
        do {
            try await chats.leave(conversationID: id)
            await center?.gone(id)
            return true
        } catch {
            notice = MessagesCenter.text(for: error)
            return false
        }
    }

    func mute(_ muted: Bool) async { await change { try await $0.mute(conversationID: $1, muted: muted) } }
    func setTheme(_ theme: String) async { await change { try await $0.setTheme(conversationID: $1, theme: theme) } }
    func setEphemeral(_ seconds: Int) async { await change { try await $0.setEphemeral(conversationID: $1, seconds: seconds) } }
    func setTitle(_ title: String) async { await change { try await $0.setTitle(conversationID: $1, title: title) } }
    func setNickname(_ handle: String, _ nickname: String) async {
        await change { try await $0.setNickname(conversationID: $1, handle: handle, nickname: nickname) }
    }
    /// Un refus (quelqu'un n'accepte pas les messages…) revient à la feuille d'ajout, qui reste ouverte.
    func addMembers(_ handles: [String]) async throws { try await apply { try await $0.addMembers(conversationID: $1, handles: handles) } }

    // MARK: - Groupe animé

    func setWriteMode(_ mode: ChatWriteMode) async { await change { try await $0.setWriteMode(conversationID: $1, mode: mode) } }
    func setWriter(_ handle: String, canWrite: Bool) async {
        await change { try await $0.setWriter(conversationID: $1, handle: handle, canWrite: canWrite) }
    }
    /// « Demander à écrire » : ma phrase part au créateur du groupe.
    func askToWrite(_ sentence: String) async throws { try await apply { try await $0.askToWrite(conversationID: $1, sentence: sentence) } }

    func loadWriteRequests() async {
        guard conversation?.isOwner == true, conversation?.writeMode == .chosen else {
            writeRequests = []
            return
        }
        if let fresh = try? await chats.writeRequests(conversationID: id) { writeRequests = fresh }
    }

    /// Donner la parole à qui la demande, ou non.
    func answer(_ request: ChatWriteRequest, accept: Bool) async {
        do {
            writeRequests = try await chats.answerWriteRequest(conversationID: id, handle: request.person.handle, accept: accept)
            notice = nil
            await refreshHeader()
        } catch {
            notice = MessagesCenter.text(for: error)
        }
    }

    /// Mon aura sur un message, telle que l'écran la montre.
    func aura(on message: ChatMessage) -> Int {
        choosingAura[message.id] ?? messages.first { $0.id == message.id }?.aura.mine ?? message.aura.mine
    }

    /// Mon aura sur un message du groupe ; 0 la reprend. Des touchers rapides se suivent sans se perdre : le dernier
    /// choix est celui qui reste.
    func giveAura(_ message: ChatMessage, points: Int) async {
        let isSending = choosingAura[message.id] != nil
        choosingAura[message.id] = points
        guard !isSending else { return }
        defer { choosingAura[message.id] = nil }
        while let wanted = choosingAura[message.id] {
            do {
                put(try await chats.giveAura(messageID: message.id, points: wanted == 0 ? nil : wanted))
                notice = nil
            } catch {
                notice = MessagesCenter.text(for: error)
                return
            }
            if choosingAura[message.id] == wanted { return }
        }
    }

    func search(_ words: String) async -> [ChatMessage] {
        (try? await chats.search(conversationID: id, query: words)) ?? []
    }

    func shared(_ what: ChatShared) async -> [ChatMessage] {
        (try? await chats.shared(conversationID: id, what: what)) ?? []
    }

    private func change(_ action: (ManageChats, String) async throws -> ChatConversation) async {
        do {
            try await apply(action)
        } catch {
            notice = MessagesCenter.text(for: error)
        }
    }

    private func apply(_ action: (ManageChats, String) async throws -> ChatConversation) async throws {
        conversation = try await action(chats, id)
        notice = nil
        await fetchNew()
    }

    /// Un message effacé sans trace : il quitte la conversation, et les réponses qui le citaient perdent leur citation
    /// (le serveur l'a retirée ; on reprend ces messages-là).
    private func removed(_ messageID: String) {
        messages.removeAll { $0.id == messageID }
        if replyTo?.id == messageID { replyTo = nil }
        if editing?.id == messageID { cancelEditing() }
        if let quoting = messages.first(where: { $0.replyTo?.id == messageID }) {
            Task { await replace(quoting.id) }
        }
    }

    /// Un message modifié (texte, réactions, aura) : la dernière page relue le remplace. Dans un groupe nombreux, elles
    /// arrivent par dizaines : une relecture vaut pour toutes celles qui sont arrivées pendant la précédente.
    private func replace(_ messageID: String) async {
        // Lire la page la marque comme lue : seulement si la conversation est à l'écran (elle se relit à son retour).
        guard center?.isShown(id) == true, messages.contains(where: { $0.id == messageID }) else { return }
        needsReplacing = true
        guard !isReplacing else { return }
        isReplacing = true
        defer { isReplacing = false }
        while needsReplacing {
            needsReplacing = false
            guard let page = try? await chats.messages(conversationID: id) else { return }
            for message in page { put(message) }
            try? await Task.sleep(for: .milliseconds(400))
        }
    }

    private func put(_ message: ChatMessage) {
        if let index = messages.firstIndex(where: { $0.id == message.id }) {
            messages[index] = message
        }
    }
}
