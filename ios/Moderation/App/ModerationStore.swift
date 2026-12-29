import Foundation
import Observation
import Security

/// L'état de l'app de modération : la session de l'équipe, et ce que montrent ses écrans.
@MainActor
@Observable
final class ModerationStore {
    enum Phase: Equatable { case signedOut, signingIn, ready }

    private(set) var phase: Phase = .signedOut
    private(set) var me: Me?
    private(set) var queue: [CaseItem] = []
    private(set) var appeals: [AppealCase] = []
    private(set) var automated: [AutomatedItem] = []
    private(set) var health: Health?
    private(set) var templates: Templates?
    private(set) var suspended: [SuspendedAccount] = []
    private(set) var journal: [JournalEntry] = []
    private(set) var problems: [Problem] = []
    /// Ce qu'on a remis en fin de pile (« Pas sûr »), le temps de la session.
    private(set) var deferred: [String] = []
    private(set) var checkedAt: Date?
    private(set) var isLoading = false
    private(set) var isWorking = false
    var message: String?

    private var api: ModerationAPI

    init(baseURL: URL) {
        api = ModerationAPI(baseURL: baseURL, token: TokenStore.read())
        if api.token != nil { phase = .ready }
    }

    // MARK: Session

    func signIn(handle: String, password: String) async {
        phase = .signingIn
        do {
            let token = try await api.login(handle: handle.trimmingCharacters(in: .whitespaces).lowercased(), password: password)
            api.token = token
            // La file n'est ouverte qu'à l'équipe : c'est elle qui dit si ce compte peut modérer.
            _ = try await api.queue()
            TokenStore.save(token)
            phase = .ready
            await refresh()
        } catch let failure as ModerationAPI.Failure {
            api.token = nil
            phase = .signedOut
            message = failure == .notSignedIn ? String(localized: "Identifiant ou mot de passe incorrect.") : failure.message
        } catch {
            api.token = nil
            phase = .signedOut
            message = ModerationAPI.Failure.unavailable.message
        }
    }

    func signOut() {
        TokenStore.clear()
        api.token = nil
        me = nil
        queue = []
        appeals = []
        automated = []
        health = nil
        suspended = []
        journal = []
        problems = []
        deferred = []
        phase = .signedOut
    }

    // MARK: Lecture

    /// Tout ce que montrent les écrans, d'un coup (au lancement et en tirant vers le bas).
    func refresh() async {
        guard phase == .ready else { return }
        isLoading = true
        defer { isLoading = false }
        async let me = try? api.me()
        async let queue = attempt { try await self.api.queue() }
        async let appeals = attempt { try await self.api.appeals() }
        // Un mois : ce que personne n'a encore revu reste dans la pile, même vieux de plusieurs jours.
        async let automated = attempt { try await self.api.automated(days: 30) }
        async let health = attempt { try await self.api.health() }
        async let suspended = attempt { try await self.api.suspended() }
        async let journal = attempt { try await self.api.journal() }
        async let problems = attempt { try await self.api.problems() }
        let (m, q, a, auto, h) = await (me, queue, appeals, automated, health)
        let (s, j, p) = await (suspended, journal, problems)
        if let m { self.me = m }
        if let q { self.queue = q }
        if let a { self.appeals = a }
        if let auto { self.automated = auto }
        if let h { self.health = h }
        if let s { self.suspended = s }
        if let j { self.journal = j }
        if let p { self.problems = p }
        if phase == .ready, templates == nil { templates = await attempt { try await self.api.templates() } }
        checkedAt = .now
    }

    // MARK: La pile

    /// Tout ce qui attend une personne, le plus urgent en haut : le contenu illégal et le harcèlement, puis les recours
    /// (quelqu'un attend une réponse), les autres signalements, l'examen automatique à revoir, les problèmes de l'app.
    /// À rang égal, le plus ancien d'abord ; ce qu'on a remis à plus tard passe en dernier.
    var pile: [PileItem] {
        var items: [PileItem] = queue.map { .report($0) }
        items += appeals.filter(\.canSettle).map { .appeal($0) }
        items += automated.filter { !$0.superseded && !$0.checked }.map { .automated($0) }
        items += problems.map { .problem($0) }
        return items.sorted { a, b in
            let (da, db) = (deferred.contains(a.id), deferred.contains(b.id))
            if da != db { return !da }
            if a.rank != b.rank { return a.rank < b.rank }
            return a.since < b.since
        }
    }

    /// Les recours contre mes propres décisions : un autre modérateur les tranche, ils ne sont pas dans ma pile.
    var appealsForOthers: Int { appeals.filter { !$0.canSettle }.count }

    /// Ce que j'ai décidé aujourd'hui.
    var doneToday: Int {
        guard let me else { return 0 }
        return journal.filter { $0.moderatorHandle == me.handle && Calendar.current.isDateInToday($0.decision.createdAt) }.count
    }

    /// Le service le plus en peine, s'il y en a un (le bandeau de la pile).
    var alarm: ServiceHealth? {
        let alarming = (health?.services ?? []).filter { $0.state == "down" || $0.state == "warn" }
        return alarming.first { $0.state == "down" } ?? alarming.first
    }

    func postpone(_ item: PileItem) {
        deferred.removeAll { $0 == item.id }
        deferred.append(item.id)
    }

    /// Les motivations types d'une cible et d'une action.
    func templates(kind: String, action: String) -> [Template] {
        (templates?.decisions ?? []).filter { $0.kinds.contains(kind) && $0.actions.contains(action) }
    }

    func caseDetail(kind: String, target: String) async -> CaseDetail? {
        await attempt { try await self.api.caseDetail(kind: kind, target: target) }
    }

    // MARK: Gestes

    /// Prendre un dossier : ses signalements passent « en cours », les autres modérateurs le voient.
    func claim(_ item: CaseItem) async {
        _ = await attempt { try await self.api.claim(kind: item.targetKind, target: item.target) }
    }

    func decide(_ decision: DecisionBody) async -> Bool {
        isWorking = true
        defer { isWorking = false }
        guard await attempt({ try await self.api.decide(decision) }) != nil else { return false }
        await refresh()
        return true
    }

    /// Une décision automatique revue : elle tient.
    func check(_ item: AutomatedItem) async {
        isWorking = true
        defer { isWorking = false }
        guard await attempt({ try await self.api.check(decisionID: item.decisionId) }) != nil else { return }
        await refresh()
    }

    func closeProblem(_ problem: Problem) async {
        isWorking = true
        defer { isWorking = false }
        guard await attempt({ try await self.api.closeProblem(id: problem.id) }) != nil else { return }
        await refresh()
    }

    func settle(_ appeal: AppealCase, overturn: Bool, response: String) async -> Bool {
        isWorking = true
        defer { isWorking = false }
        let settled: Void? = await attempt {
            try await self.api.settle(decisionID: appeal.id, outcome: overturn ? "overturned" : "upheld", response: response)
        }
        guard settled != nil else { return false }
        await refresh()
        return true
    }

    // MARK: Outils

    /// Un appel au serveur : sa réponse, ou `nil` et un message (et la déconnexion si la session a expiré).
    private func attempt<T>(_ work: () async throws -> T) async -> T? {
        do {
            return try await work()
        } catch let failure as ModerationAPI.Failure {
            // Plusieurs appels partent ensemble : seul le premier refus de session parle, les suivants se taisent.
            guard phase == .ready else { return nil }
            if failure == .notSignedIn || failure == .notModerator { signOut() }
            message = failure.message
            return nil
        } catch {
            if phase == .ready { message = ModerationAPI.Failure.unavailable.message }
            return nil
        }
    }
}

/// Le jeton de la session, gardé dans le trousseau de l'iPhone (jamais en clair).
enum TokenStore {
    private static let service = "app.diniz.moderation"
    private static let account = "session"

    static func read() -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
            kSecAttrAccount as String: account, kSecReturnData as String: true,
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func save(_ token: String) {
        clear()
        let item: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
            kSecAttrAccount as String: account, kSecValueData as String: Data(token.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        SecItemAdd(item as CFDictionary, nil)
    }

    static func clear() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }
}

/// Un élément de la pile : ce qui attend une personne.
enum PileItem: Identifiable, Hashable {
    case report(CaseItem)
    case appeal(AppealCase)
    case automated(AutomatedItem)
    case problem(Problem)

    var id: String {
        switch self {
        case .report(let c): "report:\(c.id)"
        case .appeal(let a): "appeal:\(a.id)"
        case .automated(let a): "auto:\(a.id)"
        case .problem(let p): "problem:\(p.id)"
        }
    }

    /// 0 : le plus urgent.
    var rank: Int {
        switch self {
        case .report(let c): c.severity >= 5 ? 0 : c.severity >= 4 ? 1 : 3
        case .appeal: 2
        case .automated: 4
        case .problem: 5
        }
    }

    /// Depuis quand il attend.
    var since: Date {
        switch self {
        case .report(let c): c.oldestAt
        case .appeal(let a): a.appeal.createdAt
        case .automated(let a): a.createdAt
        case .problem(let p): p.createdAt
        }
    }

    /// Le contenu illégal ne se remet pas à plus tard.
    var canPostpone: Bool {
        if case .report(let c) = self { return c.severity < 5 }
        return true
    }
}
