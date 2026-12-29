import Foundation
import Observation
import DinizDomain

@MainActor
@Observable
public final class BattlesViewModel {
    public private(set) var state = BattlesState()
    private let loadBattles: LoadBattles
    private let loadBattle: LoadBattle
    private let respondToBattle: RespondToBattle
    private let submitBattleEntry: SubmitBattleEntry
    private let duels: ManageDuels
    private let followCreator: FollowCreator
    private let unfollowCreator: UnfollowCreator
    /// Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre et du vote).
    public let gifts: AuraGiftSession
    private let recordWorkView: RecordWorkView
    /// Le duel à l'écran dans l'arène, gardé ici : l'arène recréée (iPhone Duo déplié, fenêtre élargie) y revient.
    @ObservationIgnored var arenaPlace: String?
    private var tracker = WorkViewTracker(surface: .battle)
    private static let domainKey = "diniz.battles.domain"
    private static let arenaDomainKey = "diniz.arena.domain"
    /// Mes œuvres annoncées déjà vues : elles ne reviennent pas.
    private static let seenAnnouncedKey = "diniz.arena.seenAnnounced"

    public init(
        loadBattles: LoadBattles,
        loadBattle: LoadBattle,
        respondToBattle: RespondToBattle,
        submitBattleEntry: SubmitBattleEntry,
        duels: ManageDuels,
        followCreator: FollowCreator,
        unfollowCreator: UnfollowCreator,
        gifts: AuraGiftSession,
        recordWorkView: RecordWorkView
    ) {
        self.loadBattles = loadBattles
        self.loadBattle = loadBattle
        self.respondToBattle = respondToBattle
        self.submitBattleEntry = submitBattleEntry
        self.duels = duels
        self.followCreator = followCreator
        self.unfollowCreator = unfollowCreator
        self.gifts = gifts
        self.recordWorkView = recordWorkView
        if let saved = UserDefaults.standard.string(forKey: Self.domainKey), let domain = ArtDomain(rawValue: saved) {
            state.domain = domain
        }
        gifts.onGiven = { [weak self] id, aura in self?.applyAura(id, aura) }
        if let saved = UserDefaults.standard.string(forKey: Self.arenaDomainKey), let domain = ArtDomain(rawValue: saved) {
            state.arenaDomain = domain
        }
    }

    public func send(_ intent: BattlesIntent) {
        switch intent {
        case .open(let battleID):
            state.message = nil
            state.themes = nil
            Task { await open(battleID) }
        case .refreshDetail:
            if let battleID = state.detail?.id { Task { await open(battleID) } }
        case .closeDetail:
            state.detail = nil
            state.detailLoadState = .idle
            state.themes = nil
            state.message = nil
            Task { await loadHome() }
        case .respond(let accept):
            Task { await respond(accept) }
        case .openEntryForm:
            state.message = nil
            state.isEntryFormPresented = true
        case .dismissEntryForm:
            state.isEntryFormPresented = false
        case .submitEntry(let title, let media):
            Task { await submit(title: title, media: media) }
        case .view(let entryID):
            state.viewerEntryID = entryID
        case .closeViewer:
            state.viewerEntryID = nil
        case .shown(let workID):
            let position = state.detail?.entries.firstIndex { $0.id == workID } ?? 0
            let watched = state.watched
            if let view = tracker.show(workID, position: position, watched: { watched[$0] ?? 0 }) {
                Task { await recordWorkView(view) }
            }
        case .progress(let workID, let ratio):
            state.watched[workID] = max(state.watched[workID] ?? 0, ratio)
        case .loadHome:
            Task { await loadHome() }
        case .selectDomain(let domain):
            guard domain != state.domain else { return }
            state.domain = domain
            state.message = nil
            UserDefaults.standard.set(domain.rawValue, forKey: Self.domainKey)
            Task { await loadHome() }
        case .play:
            Task { await play() }
        case .ask(let pending):
            state.message = nil
            state.pending = pending
        case .cancelPending:
            state.pending = nil
        case .confirmPending:
            guard let pending = state.pending else { return }
            state.pending = nil
            switch pending {
            case .play: Task { await play() }
            case .challenge(let handle, _, let theme): Task { await challenge(handle, theme: theme) }
            case .withdraw: Task { await withdraw() }
            }
        case .withdraw:
            Task { await withdraw() }
        case .openChallenge:
            state.message = nil
            state.isChallengePresented = true
        case .closeChallenge:
            state.isChallengePresented = false
        case .challenge(let handle, let theme):
            Task { await challenge(handle, theme: theme) }
        case .rematch:
            Task { await rematch() }
        case .openSeason:
            state.isSeasonPresented = true
            Task { await loadSeason() }
        case .closeSeason:
            state.isSeasonPresented = false
        case .voteTheme(let key):
            Task { await vote(key) }
        case .proposeTheme(let theme):
            Task { await propose(theme) }
        case .openStudio:
            state.isStudioPresented = true
        case .studioClosed:
            state.isStudioPresented = false
            if let id = state.detail?.id { Task { await open(id) } }
        case .toggleFollow(let workID):
            Task { await toggleFollow(workID) }
        case .nextDuel:
            Task { await nextDuel() }
        case .loadArena:
            Task { await loadArena() }
        case .selectArenaDomain(let domain):
            guard domain != state.arenaDomain else { return }
            state.arenaDomain = domain
            UserDefaults.standard.set(domain?.rawValue ?? "", forKey: Self.arenaDomainKey)
            state.arena = []
            Task { await loadArena() }
        case .recapShown:
            state.flash.recap = nil
        case .keepAnnounced:
            if let id = state.announced?.id { Self.remember([id], key: Self.seenAnnouncedKey) }
            state.announced = nil
        case .withdrawAnnounced:
            Task { await withdrawAnnounced() }
        }
    }

    // MARK: - L'arène

    private func loadArena() async {
        let domain = state.arenaDomain
        if state.arena.isEmpty { state.arenaLoadState = .loading }
        do {
            let duels = try await duels.arena(domain: domain)
            guard domain == state.arenaDomain else { return }
            // Recharger ne réordonne jamais ce qui défile déjà : les duels connus restent à leur place (mis à jour),
            // les nouveaux s'ajoutent à la fin, ceux dont le vote est fini partent. Une page ne renvoie pas tout : un
            // duel connu absent de la page reste tant que son vote court.
            let fresh = Dictionary(duels.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            let now = Date.now
            let kept = state.arena.compactMap { fresh[$0.id] ?? ($0.endsAt > now ? $0 : nil) }
            let known = Set(kept.map(\.id))
            state.arena = kept + duels.filter { !known.contains($0.id) }
            state.arenaLoadState = .loaded
        } catch {
            if state.arena.isEmpty { state.arenaLoadState = .failed }
        }
        await loadAnnounced()
    }

    /// Le duel à l'écran et le suivant : ce que j'ai déjà donné à leurs œuvres, pour que les 5 points se partagent dès le
    /// premier geste.
    func prepareVotes(from battleID: String?) async {
        guard let index = state.arena.firstIndex(where: { $0.id == battleID }) else { return }
        for battle in state.arena[index...].prefix(2) {
            for entry in battle.entries { await gifts.refresh(workID: entry.id) }
        }
    }

    /// Mon vote sur une œuvre d'un duel : 5 points à partager entre ses deux œuvres.
    func vote(for entry: BattleEntry, points: Int, in entries: [BattleEntry]) {
        gifts.vote(
            work: entry.work, points: points, sharingWith: entries.map(\.id), watchedRatio: state.watched[entry.id] ?? 0
        )
    }

    /// Je reviens aux deux œuvres. Vote complet (les 5 points donnés, ou un don à chacune) : il part aussitôt, et l'écran se
    /// partage selon ce que je viens de choisir. Sinon l'attente reste : le temps d'ouvrir l'autre œuvre.
    func settleVotes(in entries: [BattleEntry]) {
        let given = entries.map { abs(gifts.given(on: $0.id)?.points ?? 0) }
        if given.reduce(0, +) >= AuraGiftSession.duelBudget || given.allSatisfy({ $0 > 0 }) { gifts.sendNow() }
    }

    /// Un de mes votes sur ce duel n'est pas encore arrivé au serveur : sa tendance n'est pas à jour.
    func isWaitingForVotes(in battle: Battle) -> Bool { gifts.isWaiting(on: battle.entries.map(\.id)) }

    /// Mon œuvre que DINIZ vient de mettre en duel, pas encore vue : le panneau la montre.
    private func loadAnnounced() async {
        guard state.announced == nil, let home = try? await duels.home(domain: state.domain) else { return }
        let seen = Self.remembered(Self.seenAnnouncedKey)
        state.announced = home.mine.first { $0.isArena && $0.phase == .announced && !seen.contains($0.id) }
    }

    private func withdrawAnnounced() async {
        guard let battle = state.announced, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            _ = try await duels.withdraw(battleID: battle.id)
            Self.remember([battle.id], key: Self.seenAnnouncedKey)
            state.announced = nil
        } catch {
            state.message = Self.message(for: error)
        }
    }

    /// Ai-je déjà jugé ce duel ? Mon don en cours, ou la tendance que le serveur ne montre qu'après un don.
    func hasJudged(_ battle: Battle) -> Bool {
        battle.entries.contains { ($0.livePercent > 0) || (gifts.given(on: $0.id)?.points ?? 0) != 0 }
    }

    /// Mon don est parti sur une œuvre de l'arène : je relis le duel pour en voir la tendance, et je compte au flash si
    /// mon choix va dans le sens du public ; tous les dix, le bilan.
    private func revealTendency(of battleID: String) async {
        guard let fresh = try? await loadBattle(id: battleID) else { return }
        guard let index = state.arena.firstIndex(where: { $0.id == battleID }) else { return }
        state.arena[index] = fresh
        var flash = state.flash
        if !flash.counted.contains(battleID), let mine = myChoice(in: fresh),
           let leader = fresh.entries.max(by: { $0.livePercent < $1.livePercent }) {
            flash.counted.insert(battleID)
            flash.judged += 1
            if mine == leader.id { flash.withPublicInBlock += 1 }
            if flash.judged % Flash.recapEvery == 0 {
                flash.recap = flash.withPublicInBlock
                flash.withPublicInBlock = 0
            }
        }
        state.flash = flash
    }

    /// Le flash vient de juger ce duel (et attend sa tendance pour passer au suivant).
    func judgedInFlash(_ battle: Battle) -> Bool { state.flash.counted.contains(battle.id) }

    /// La fin de l'arène approche : on la recharge, pour qu'il y ait toujours un duel à l'écran.
    func refillArena() {
        Task { await loadArena() }
    }

    /// L'œuvre que j'ai le plus soutenue dans ce duel ; `nil` si je n'ai rien donné.
    func myChoice(in battle: Battle) -> String? {
        let given = battle.entries.map { ($0.id, gifts.given(on: $0.id)?.points ?? 0) }
        guard let best = given.max(by: { $0.1 < $1.1 }), best.1 > 0 else { return nil }
        return best.0
    }

    private static func remembered(_ key: String) -> Set<String> {
        Set(UserDefaults.standard.stringArray(forKey: key) ?? [])
    }

    private static func remember(_ ids: [String], key: String) {
        // Les 200 derniers suffisent : un vieux verdict ne revient de toute façon plus dans les résultats.
        let all = Array((UserDefaults.standard.stringArray(forKey: key) ?? []) + ids).suffix(200)
        UserDefaults.standard.set(Array(all), forKey: key)
    }

    private func loadHome() async {
        let domain = state.domain
        if state.home == nil { state.homeLoadState = .loading }
        do {
            let home = try await duels.home(domain: domain)
            guard domain == state.domain else { return }
            state.home = home
            state.homeLoadState = .loaded
        } catch {
            if state.home == nil { state.homeLoadState = .failed }
        }
    }

    private func open(_ battleID: String) async {
        if state.detail?.id != battleID { state.detailLoadState = .loading }
        do {
            let battle = try await loadBattle(id: battleID)
            state.detail = battle
            state.detailLoadState = .loaded
            for entry in battle.entries { await gifts.refresh(workID: entry.id) }
            if battle.phase == .closed, battle.myRole == .none { await loadThemes(battle.domain) }
        } catch {
            state.detailLoadState = .failed
        }
    }

    private func respond(_ accept: Bool) async {
        guard let battle = state.detail, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            state.detail = try await respondToBattle(battleID: battle.id, accept: accept)
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func submit(title: String, media: MediaUpload) async {
        guard let battle = state.detail, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            state.detail = try await submitBattleEntry(battleID: battle.id, title: title, media: media)
            state.isEntryFormPresented = false
        } catch {
            state.message = Self.message(for: error)
        }
    }

    /// « Jouer » : le duel trouvé, ou l'attente, s'ouvre aussitôt.
    private func play() async {
        guard !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        state.message = nil
        do {
            let duel = try await duels.play(domain: state.detail?.domain ?? state.domain)
            state.detail = duel
            state.detailLoadState = .loaded
            await loadHome()
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func withdraw() async {
        guard let battle = state.detail, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            state.detail = try await duels.withdraw(battleID: battle.id)
            state.message = nil
            await loadHome()
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func challenge(_ handle: String, theme: String) async {
        guard !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            let duel = try await duels.duel(domain: state.domain, handle: handle, theme: theme)
            state.isChallengePresented = false
            state.detail = duel
            state.detailLoadState = .loaded
            await loadHome()
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func rematch() async {
        guard let battle = state.detail, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            state.detail = try await duels.rematch(battleID: battle.id)
            await loadHome()
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func loadSeason() async {
        let domain = state.detail?.domain ?? state.domain
        if state.season?.domain != domain {
            state.season = nil
            state.seasonLoadState = .loading
        }
        do {
            state.season = try await duels.season(domain: domain)
            state.seasonLoadState = .loaded
        } catch {
            if state.season == nil { state.seasonLoadState = .failed }
        }
    }

    private func loadThemes(_ domain: ArtDomain) async {
        state.themes = try? await duels.themes(domain: domain)
    }

    private func propose(_ theme: String) async {
        guard let domain = state.detail?.domain ?? state.home?.theme.domain, !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            state.themes = try await duels.proposeTheme(domain: domain, theme: theme)
            state.message = nil
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private func vote(_ key: String) async {
        guard let domain = state.detail?.domain ?? state.home?.theme.domain else { return }
        do {
            state.themes = try await duels.voteTheme(domain: domain, key: key)
        } catch {
            state.message = Self.message(for: error)
        }
    }

    /// Suivre l'auteur d'une participation révélée : bascule optimiste, revert si le serveur refuse. Un profil privé
    /// répond par une demande.
    private func toggleFollow(_ workID: String) async {
        guard let work = state.detail?.entries.first(where: { $0.id == workID })?.work, !work.creatorHandle.isEmpty else { return }
        let handle = work.creatorHandle
        let was: FollowStatus = work.isFollowing ? .following : (work.isRequested ? .requested : .none)
        setStatus(forCreator: handle, to: was == .none ? .following : .none)
        do {
            let now = was == .none ? try await followCreator(handle: handle) : try await unfollowCreator(handle: handle)
            setStatus(forCreator: handle, to: now)
        } catch {
            setStatus(forCreator: handle, to: was)
            state.message = Self.message(for: error)
        }
    }

    private func setStatus(forCreator handle: String, to status: FollowStatus) {
        guard let entries = state.detail?.entries else { return }
        for index in entries.indices where entries[index].work.creatorHandle == handle {
            state.detail?.entries[index].work.isFollowing = status == .following
            state.detail?.entries[index].work.isRequested = status == .requested
        }
    }

    /// « Autre duel » : un duel au vote dont je ne suis pas, du même salon d'abord, sans don de ma part si possible.
    private func nextDuel() async {
        let current = state.detail
        do {
            let active = try await loadBattles(scope: .active)
            let voting = active.filter { $0.isDuel && $0.phase == .voting && $0.myRole == .none && $0.id != current?.id }
            let ordered = voting.filter { $0.domain == current?.domain } + voting.filter { $0.domain != current?.domain }
            let untouched = ordered.first { duel in duel.entries.allSatisfy { (gifts.given(on: $0.id)?.points ?? 0) == 0 } }
            guard let next = untouched ?? ordered.first else {
                state.message = String(localized: "Aucun autre duel au vote pour l'instant.")
                return
            }
            state.message = nil
            state.themes = nil
            await open(next.id)
        } catch {
            state.message = Self.message(for: error)
        }
    }

    private static func message(for error: Error) -> String {
        switch error {
        case DinizFailure.notSignedIn: String(localized: "Crée ton compte dans Profil pour participer.")
        case DinizFailure.rejected(let message): message
        default: String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    /// Aura mise à jour après un don accepté par le serveur.
    private func applyAura(_ workID: String, _ aura: WorkAura) {
        if let index = state.detail?.entries.firstIndex(where: { $0.id == workID }) {
            state.detail?.entries[index].work.aura = aura
        }
        let inArena = state.arena.first { $0.entries.contains { $0.id == workID } }
        if let battle = inArena { Task { await revealTendency(of: battle.id) } }
    }
}
