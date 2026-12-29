import Foundation
import Observation

/// Don d'aura par geste : le don relâché reste annulable quelques secondes avant d'être envoyé.
/// Pas de budget : au plus 5 points par œuvre, dans un seul sens (en duel, 5 points à partager entre les deux œuvres,
/// sans négatif) ;
/// la session retient mon don sur chaque œuvre vue.
/// Partagé par tous les écrans qui affichent des œuvres en plein écran.
@MainActor
@Observable
public final class AuraGiftSession {
    /// Don réglé, pas encore envoyé : `points` est la valeur voulue sur l'œuvre (−5 à +5 ; 0 le reprend).
    public struct Pending: Equatable, Sendable {
        public let workID: String
        public let creatorName: String
        public let points: Int
    }

    /// En duel, les points à partager entre les œuvres : 4 à l'une, il en reste 1 pour l'autre.
    public static let duelBudget = 5

    /// Délai pendant lequel « Annuler » reste possible.
    public static let undoDelay: Duration = .seconds(4)

    public private(set) var pending: Pending?
    public private(set) var message: String?
    /// Mon don sur chaque œuvre déjà affichée (pour les cinq crans du bouton).
    public private(set) var mine: [String: MyWorkAura] = [:]
    /// Appelé après un don accepté : l'écran met à jour l'aura affichée de l'œuvre.
    public var onGiven: ((String, WorkAura) -> Void)?

    private let giveAura: GiveAura
    private let loadMyWorkAura: LoadMyWorkAura
    private var sending: Task<Void, Never>?
    private var pendingRatio = 0.0
    /// Dons partis, réponse du serveur attendue : ils comptent déjà, sinon l'œuvre reprendrait son ancien don un instant
    /// et l'autre œuvre du duel, ses 5 points.
    private var leaving: [String: Int] = [:]
    private var messageTask: Task<Void, Never>?

    public init(giveAura: GiveAura, loadMyWorkAura: LoadMyWorkAura) {
        self.giveAura = giveAura
        self.loadMyWorkAura = loadMyWorkAura
    }

    /// Mon don sur cette œuvre, réglage en attente ou en route compris (`nil` avant chargement ou sans compte).
    public func given(on workID: String) -> MyWorkAura? {
        let waiting = pending?.workID == workID ? pending?.points : leaving[workID]
        guard let waiting else { return mine[workID] }
        return MyWorkAura(points: waiting, cap: mine[workID]?.cap ?? 5, isOwn: mine[workID]?.isOwn ?? false)
    }

    /// En duel : mon don sur cette œuvre, plafonné par ce que les autres œuvres du duel m'ont laissé du budget.
    /// `live` : la valeur sous le doigt sur une autre œuvre, pendant le geste (les crans d'ici se grisent au fur et à
    /// mesure). Tant que le don sur une autre œuvre n'est pas chargé, le plafond reste celui donné par le serveur ;
    /// `vote` le charge avant d'envoyer.
    public func given(on workID: String, sharingWith others: [String], live: [String: Int] = [:]) -> MyWorkAura? {
        let here = given(on: workID)
        var elsewhere = 0
        for other in others where other != workID {
            if let points = live[other] ?? given(on: other)?.points {
                elsewhere += abs(points)
            } else {
                return here.map { MyWorkAura(points: $0.points, cap: $0.cap, isOwn: $0.isOwn, isDuel: true) }
            }
        }
        let room = min(5, max(0, Self.duelBudget - elsewhere))
        return MyWorkAura(points: here?.points ?? 0, cap: room, isOwn: here?.isOwn ?? false, isDuel: true)
    }

    /// En duel : régler mon vote sur une œuvre. Ce que j'ai mis sur l'autre est lu d'abord s'il manque encore, puis la
    /// valeur est ramenée à ce qui reste des 5 points : 4 à l'une ne laisse jamais plus de 1 à l'autre.
    public func vote(work: Work, points: Int, sharingWith others: [String], watchedRatio: Double) {
        let unknown = others.filter { $0 != work.id && given(on: $0) == nil }
        guard !unknown.isEmpty else {
            share(work: work, points: points, with: others, watchedRatio: watchedRatio)
            return
        }
        Task {
            for id in unknown { await refresh(workID: id) }
            share(work: work, points: points, with: others, watchedRatio: watchedRatio)
        }
    }

    private func share(work: Work, points: Int, with others: [String], watchedRatio: Double) {
        let current = given(on: work.id)?.points ?? 0
        let elsewhere = others.filter { $0 != work.id }.reduce(0) { $0 + abs(given(on: $1)?.points ?? 0) }
        let room = max(0, Self.duelBudget - elsewhere)
        let wanted = min(max(points, min(0, current)), room)
        guard wanted != current else {
            if points > room { remindFull(MyWorkAura(points: current, cap: room, isDuel: true)) }
            return
        }
        stage(work: work, points: wanted, watchedRatio: watchedRatio)
    }

    /// Charge (ou recharge) mon don sur une œuvre : quand elle s'affiche, ou après l'avoir reprise.
    public func refresh(workID: String) async {
        if let loaded = try? await loadMyWorkAura(workID: workID) { mine[workID] = loaded }
    }

    /// Le geste est relâché sur une valeur : elle attend `undoDelay`, puis part. Un nouveau réglage envoie le précédent tout de suite.
    public func stage(work: Work, points: Int, watchedRatio: Double) {
        guard points != (given(on: work.id)?.points ?? 0) || pending?.workID == work.id else { return }
        if let previous = pending {
            sending?.cancel()
            Task { await commit(previous, ratio: pendingRatio) }
        }
        let gift = Pending(workID: work.id, creatorName: work.creatorName, points: points)
        pending = gift
        pendingRatio = watchedRatio
        message = nil
        sending = Task { [weak self] in
            try? await Task.sleep(for: Self.undoDelay)
            guard !Task.isCancelled, let self, self.pending == gift else { return }
            await self.commit(gift, ratio: watchedRatio)
        }
    }

    /// Envoyer tout de suite le don réglé, sans attendre la fin du délai d'annulation.
    public func sendNow() {
        guard let gift = pending else { return }
        sending?.cancel()
        let ratio = pendingRatio
        Task { await commit(gift, ratio: ratio) }
    }

    /// Un don réglé ou en route attend encore sur l'une de ces œuvres.
    public func isWaiting(on workIDs: [String]) -> Bool {
        workIDs.contains { pending?.workID == $0 || leaving[$0] != nil }
    }

    public func undo() {
        sending?.cancel()
        pending = nil
    }

    /// L'œuvre a déjà reçu tout ce que je peux lui donner : rappeler que le geste change le don.
    public func remindFull(_ mine: MyWorkAura) {
        if mine.cap < Self.duelBudget {
            show(String(localized: "Tes 5 points du duel sont déjà donnés. Reprends-en sur l'autre œuvre pour en donner ici."))
            return
        }
        show(mine.points < 0
            ? String(localized: "Tu as donné le maximum en négatif à cette œuvre. Appuie longuement sur le bouton Aura pour changer ton don.")
            : String(localized: "Tu as tout donné à cette œuvre. Appuie longuement sur le bouton Aura pour changer ton don."))
    }

    private func commit(_ gift: Pending, ratio: Double) async {
        leaving[gift.workID] = gift.points
        if pending == gift { pending = nil }
        // Un réglage plus récent de la même œuvre, parti entre-temps, garde la main.
        defer { if leaving[gift.workID] == gift.points { leaving[gift.workID] = nil } }
        do {
            let result = try await giveAura(workID: gift.workID, points: gift.points, watchedRatio: ratio)
            mine[gift.workID] = result.mine
            onGiven?(gift.workID, result.aura)
        } catch DinizFailure.notSignedIn {
            show(String(localized: "Crée ton compte dans Profil pour donner de l'aura."))
        } catch DinizFailure.rejected(let reason) {
            show(reason)
            await refresh(workID: gift.workID)
        } catch {
            show(String(localized: "Le serveur est injoignable. Ton aura n'est pas partie."))
        }
    }

    private func show(_ text: String) {
        message = text
        messageTask?.cancel()
        messageTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            self?.message = nil
        }
    }
}
