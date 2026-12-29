import Foundation
import Observation
import DinizDomain

/// La messagerie de l'app : le chiffre de son onglet, la boîte de réception, et le temps réel qui les tient à
/// jour (une conversation ouverte reçoit aussi ses évènements). Créée une fois par l'app, démarrée à la connexion.
@MainActor
@Observable
public final class MessagesCenter {
    public private(set) var summary = ChatSummary(unread: 0, requests: 0)
    /// Les conversations de chaque onglet de la boîte, la plus récente d'abord.
    private(set) var lists: [ChatFolder: [ChatConversation]] = [:]
    private(set) var listState: [ChatFolder: LoadState] = [:]
    /// Mes réglages (« Qui peut m'écrire »), chargés à l'ouverture de leur page.
    private(set) var settings: ChatSettings?
    private(set) var settingsMessage: String?
    /// Une ligne sous les onglets de la boîte quand une action y échoue (une quatrième épingle…), effacée seule.
    private(set) var inboxNotice: String?
    /// Une conversation à ouvrir tout de suite (le toucher d'une notification de message) : l'onglet Messages s'ouvre
    /// sur elle.
    public private(set) var requestedConversation: String?
    let chats: ManageChats
    private let blocker: BlockCreator
    private let sendReport: SendReport
    @ObservationIgnored private var listening: Task<Void, Never>?
    /// Les conversations ouvertes, gardées pour le temps réel ; hors observation : les créer pendant qu'une page se
    /// dessine ne la redessine pas.
    @ObservationIgnored private var open: [String: ConversationModel] = [:]
    /// Celles dont une page est à l'écran, chaque page sous son jeton : elles seules lisent ce qui arrive (lire un
    /// message le marque comme lu). Par page et non par conversation : sur iPad, la nouvelle page d'une conversation
    /// peut apparaître avant que l'ancienne ait disparu.
    @ObservationIgnored private var onScreen: [String: Set<UUID>] = [:]
    /// Où en est la messagerie principale : la conversation ouverte, puis ce qui s'empile dessus. Son écran la reprend
    /// quand l'app le recrée (plier ou déplier l'iPhone Duo, rétrécir la fenêtre sur iPad). Hors observation : la lire
    /// ne redessine rien.
    @ObservationIgnored var place: [MessagesRoute] = []
    /// Le groupe en cours de création : gardé ici, plier l'iPhone Duo ou rétrécir la fenêtre ne l'efface pas.
    var groupDraft = ChatGroupDraft()
    /// Le mot cherché dans chaque onglet de la boîte : une relecture en direct garde la recherche.
    @ObservationIgnored private var queries: [ChatFolder: String] = [:]
    @ObservationIgnored private var reloading: Task<Void, Never>?
    @ObservationIgnored private var lastReload = ContinuousClock.now - .seconds(60)

    public init(chats: ManageChats, block: BlockCreator, sendReport: SendReport) {
        self.chats = chats
        self.blocker = block
        self.sendReport = sendReport
    }

    /// Écoute le temps réel et lit le nombre de non-lus ; sans compte, rien ne se passe. Reprise après `pause()` (le
    /// retour dans l'app), elle rattrape ce qui est arrivé entre-temps : la boîte, le chiffre, les conversations ouvertes.
    public func start() {
        guard listening == nil else { return }
        listening = Task { [weak self] in
            guard let events = self?.chats.events() else { return }
            for await event in events {
                await self?.route(event)
            }
        }
        Task { await catchUp() }
    }

    /// L'app passe en arrière-plan : le temps réel se tait et sa connexion se ferme, pour que le serveur envoie les
    /// nouveaux messages en notification. La boîte, le chiffre et la conversation demandée restent (≠ `stop()`).
    public func pause() {
        listening?.cancel()
        listening = nil
    }

    /// Déconnexion : plus rien de ce compte ne reste, ni ses conversations ouvertes (messages, texte en cours), ni ses
    /// réglages. Le suivant à se connecter sur ce téléphone commence à zéro.
    public func stop() {
        listening?.cancel()
        listening = nil
        reloading?.cancel()
        reloading = nil
        summary = ChatSummary(unread: 0, requests: 0)
        lists = [:]
        listState = [:]
        queries = [:]
        settings = nil
        settingsMessage = nil
        inboxNotice = nil
        open = [:]
        onScreen = [:]
        groupDraft = ChatGroupDraft()
        requestedConversation = nil
        place = []
    }

    /// Ouvrir cette conversation, d'où que l'on soit dans l'app.
    public func show(conversationID: String) {
        requestedConversation = conversationID
        // Déjà ouverte, sa page n'est pas recréée : le message de la notification se demande ici.
        Task { await open[conversationID]?.fetchNew() }
    }

    func requestHandled() {
        requestedConversation = nil
    }

    public func refreshSummary() async {
        if let fresh = try? await chats.summary() { summary = fresh }
    }

    func conversations(_ folder: ChatFolder) -> [ChatConversation] { lists[folder] ?? [] }

    func state(_ folder: ChatFolder) -> LoadState { listState[folder] ?? .idle }

    func load(_ folder: ChatFolder, query: String = "") async {
        if lists[folder] == nil { listState[folder] = .loading }
        queries[folder] = query
        do {
            let found = try await chats.conversations(folder: folder, query: query)
            // Un autre mot cherché entre-temps : cette réponse ne le concerne plus.
            guard queries[folder] == query else { return }
            lists[folder] = found
            listState[folder] = .loaded
        } catch {
            guard !Task.isCancelled else { return }
            if lists[folder] == nil { listState[folder] = .failed }
        }
        await refreshSummary()
    }

    /// Le modèle d'une conversation, partagé par sa page et le temps réel tant qu'elle est ouverte.
    func model(for conversationID: String) -> ConversationModel {
        if let existing = open[conversationID] { return existing }
        let model = ConversationModel(id: conversationID, chats: chats, center: self)
        open[conversationID] = model
        return model
    }

    /// Un message écrit attend d'être envoyé dans une des conversations ouvertes : la messagerie reste ouverte au
    /// retour dans l'app.
    public var hasUnsentMessage: Bool { open.keys.contains { hasUnsentText($0) } }

    /// Un message écrit (ou en modification, ou vocal) attend d'être envoyé dans cette conversation.
    func hasUnsentText(_ conversationID: String) -> Bool { open[conversationID]?.hasUnsent == true }

    /// La page d'une conversation est à l'écran.
    func shown(_ conversationID: String, page: UUID) {
        onScreen[conversationID, default: []].insert(page)
    }

    func isShown(_ conversationID: String) -> Bool { onScreen[conversationID] != nil }

    /// Une conversation vient d'être chargée à l'écran, donc lue : son non-lu quitte la boîte et le chiffre (sur iPad,
    /// la boîte est affichée à côté d'elle).
    func read(_ conversationID: String) async {
        guard lists.values.contains(where: { $0.contains { $0.id == conversationID && $0.unread > 0 } }) else { return }
        await reloadLists()
    }

    /// Une conversation quittée : la boîte se met à jour (non-lus, dernier message).
    func closed(_ conversationID: String, page: UUID) {
        onScreen[conversationID]?.remove(page)
        if onScreen[conversationID]?.isEmpty == true { onScreen[conversationID] = nil }
        Task { await reloadLists() }
    }

    /// Une conversation que je viens de quitter, refuser ou supprimer depuis sa page : elle part de la boîte sans
    /// attendre (sur iPad, la boîte reste affichée à côté et rien d'autre ne la ferait relire).
    func gone(_ conversationID: String) async {
        for folder in lists.keys { lists[folder]?.removeAll { $0.id == conversationID } }
        await refreshSummary()
    }

    /// Écrire à quelqu'un, ou créer un groupe : la conversation à ouvrir.
    func start(with handles: [String], title: String = "") async throws -> ChatConversation {
        try await chats.open(handles: handles, title: title)
    }

    /// Créer un groupe : il paraît tout de suite dans la boîte.
    func createGroup(_ draft: ChatGroupDraft) async throws -> ChatConversation {
        let group = try await chats.createGroup(draft)
        groupDraft = ChatGroupDraft()
        await reloadLists()
        return group
    }

    func loadSettings() async {
        settingsMessage = nil
        do {
            settings = try await chats.settings()
        } catch {
            settingsMessage = Self.text(for: error)
        }
    }

    func save(_ updated: ChatSettings) async {
        let previous = settings
        settings = updated
        do {
            settings = try await chats.saveSettings(updated)
        } catch {
            settings = previous
            settingsMessage = Self.text(for: error)
        }
    }

    /// Bloquer quelqu'un depuis une conversation ; `nil` si c'est fait, sinon ce qui l'empêche.
    func block(_ handle: String) async -> String? {
        do {
            try await blocker(handle: handle)
            return nil
        } catch {
            return Self.text(for: error)
        }
    }

    /// Signaler un compte depuis une conversation (l'équipe le reçoit, la personne n'en sait rien).
    func report(account handle: String, reason: ReportReason) async -> String? {
        do {
            _ = try await sendReport(kind: .account, target: handle, reason: reason, details: "")
            return nil
        } catch {
            return Self.text(for: error)
        }
    }

    /// Épingler en haut de ma boîte (trois au plus), ou retirer l'épingle.
    func pin(_ conversation: ChatConversation, pinned: Bool) async {
        do {
            _ = try await chats.pin(conversationID: conversation.id, pinned: pinned)
            inboxNotice = nil
            await reloadLists()
        } catch {
            show(Self.text(for: error))
        }
    }

    /// Supprimer une conversation de ma boîte, de mon côté seulement ; une demande, la refuser (sans que la personne le
    /// sache). Elle part tout de suite de la liste, et revient si le serveur refuse.
    func remove(_ conversation: ChatConversation) async {
        let before = lists
        for folder in lists.keys { lists[folder]?.removeAll { $0.id == conversation.id } }
        do {
            if conversation.isRequest {
                try await chats.refuse(conversationID: conversation.id)
            } else {
                try await chats.remove(conversationID: conversation.id)
            }
            inboxNotice = nil
            await refreshSummary()
        } catch {
            lists = before
            show(Self.text(for: error))
        }
    }

    private func show(_ notice: String) {
        inboxNotice = notice
        Task {
            try? await Task.sleep(for: .seconds(5))
            if inboxNotice == notice { inboxNotice = nil }
        }
    }

    func restrict(_ handle: String, restricted: Bool) async -> String? {
        do {
            try await chats.restrict(handle: handle, restricted: restricted)
            // Restreinte, sa conversation passe dans les demandes (et en revient ensuite).
            await reloadLists()
            return nil
        } catch {
            return Self.text(for: error)
        }
    }

    /// Ce qui arrive en direct : la boîte et le chiffre se mettent à jour, la conversation ouverte aussi.
    private func route(_ event: ChatEvent) async {
        let conversationID: String
        switch event {
        case .message(let id, _), .messageUpdated(let id, _), .messageDeleted(let id, _), .read(let id),
             .conversation(let id), .conversationDeleted(let id):
            conversationID = id
        case .typing(let id, _):
            open[id]?.handle(event)
            return
        case .reconnected:
            await catchUp()
            return
        }
        if case .message = event {
            // Lu seulement si sa conversation est à l'écran, et avant de relire la boîte : son non-lu n'y reste pas.
            // Ailleurs, le message attend : la page le charge à son retour.
            if isShown(conversationID) { await open[conversationID]?.received() }
        } else {
            open[conversationID]?.handle(event)
        }
        if case .conversationDeleted = event {
            for folder in lists.keys { lists[folder]?.removeAll { $0.id == conversationID } }
        }
        // Quelqu'un d'autre a lu : rien ne change dans ma boîte.
        if case .read = event { return }
        reloadSoon()
    }

    /// Relire la boîte après un évènement : tout de suite, puis une fois par seconde au plus (un groupe nombreux en
    /// annonce des dizaines à la suite).
    private func reloadSoon() {
        guard reloading == nil else { return }
        let wait = Duration.seconds(1) - (ContinuousClock.now - lastReload)
        reloading = Task { [weak self] in
            if wait > .zero { try? await Task.sleep(for: wait) }
            guard !Task.isCancelled, let self else { return }
            self.lastReload = ContinuousClock.now
            self.reloading = nil
            await self.reloadLists()
        }
    }

    private func reloadLists() async {
        for folder in lists.keys {
            let query = queries[folder] ?? ""
            if let fresh = try? await chats.conversations(folder: folder, query: query), queries[folder] ?? "" == query, lists[folder] != nil {
                lists[folder] = fresh
            }
        }
        await refreshSummary()
    }

    /// Ce que le temps réel n'a pas pu dire pendant qu'il se taisait : la boîte, le chiffre, et les messages arrivés
    /// dans les conversations ouvertes.
    private func catchUp() async {
        for id in onScreen.keys { await open[id]?.catchUp() }
        await reloadLists()
    }

    static func text(for error: Error) -> String {
        switch error {
        case DinizFailure.notSignedIn: String(localized: "Crée ton compte dans Profil pour écrire.")
        case DinizFailure.rejected(let message): message
        default: String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }
}
