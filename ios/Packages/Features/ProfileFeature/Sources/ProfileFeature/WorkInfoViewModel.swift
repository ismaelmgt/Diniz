import AVFoundation
import Foundation
import Observation
import DinizDomain
import DinizUIKit

/// Panneau « ••• » d'une œuvre : à propos, dons publics ; chez les autres, l'artiste (suivre, remixer) et ce que j'écarte de mes fils ; pour son créateur, ses chiffres, ses remix, modifier et supprimer.
@MainActor
@Observable
public final class WorkInfoViewModel: Identifiable {
    public let work: Work
    /// Pourquoi l'œuvre est dans ce fil (exigence DSA) ; `nil` hors fil.
    public let why: String?
    public private(set) var text: String
    /// La description de l'image, pour qui ne la voit pas ; modifiable après publication.
    public private(set) var altText: String
    public private(set) var credits: [WorkCredit]
    /// Domaine de l'œuvre ; `nil` : publication libre.
    public private(set) var salon: ArtDomain?
    /// Domaines ouverts, proposés pour changer celui de l'œuvre.
    public private(set) var openDomains: [ArtDomain] = []
    public private(set) var isMine = false
    public private(set) var donors: WorkDonors?
    public private(set) var stats: WorkStats?
    public private(set) var duration: String?
    public private(set) var message: String?
    public private(set) var isWorking = false
    /// Supprimée : la fiche se ferme.
    public private(set) var isDeleted = false
    /// Écarté de mes fils (l'œuvre, ou l'artiste) : le panneau se ferme aussitôt, sans confirmation. On revient sur
    /// un artiste masqué depuis Paramètres → Artistes masqués.
    public private(set) var isSetAside = false
    /// Mes œuvres : les remix publiés à partir d'elle, et si les autres peuvent encore la remixer.
    public private(set) var remixes: [RemixLine] = []
    public private(set) var remixOpen: Bool
    public nonisolated var id: String { work.id }

    /// Écarté (ou revu) pendant que le panneau est ouvert : les fils se rechargent à sa fermeture seulement, sinon
    /// l'œuvre disparaîtrait du fil sous le panneau avant qu'on ait pu lire le message et son « Annuler ».
    private var changedWhileOpen = false

    private let myHandle: @Sendable () async -> String?
    private let manageWork: ManageWork
    private let loadWorkStats: LoadMyWorkStats
    private let loadOpenDomains: LoadOpenDomains?
    private let hideFromFeed: HideFromFeed?
    private let muteCreator: MuteCreator?
    /// « Annuler » quelques secondes après « Pas pour moi », une fois le panneau fermé.
    private let setAside: WorkSetAsideUndo?
    /// Signaler l'œuvre d'un autre ; `nil` si l'envoi n'est pas disponible.
    public let reporter: Reporter?

    public init(
        work: Work, why: String?, myHandle: @escaping @Sendable () async -> String?, manageWork: ManageWork,
        loadWorkStats: LoadMyWorkStats, reporter: Reporter? = nil, loadOpenDomains: LoadOpenDomains? = nil,
        hideFromFeed: HideFromFeed? = nil, muteCreator: MuteCreator? = nil, setAside: WorkSetAsideUndo? = nil
    ) {
        self.work = work
        self.why = why
        self.text = work.title
        self.altText = work.altText
        self.credits = work.credits
        self.myHandle = myHandle
        self.manageWork = manageWork
        self.loadWorkStats = loadWorkStats
        self.reporter = reporter
        self.loadOpenDomains = loadOpenDomains
        self.hideFromFeed = hideFromFeed
        self.muteCreator = muteCreator
        self.setAside = setAside
        self.remixOpen = work.remixOpen
        self.salon = work.domain
    }

    /// L'artiste est connu (une participation de battle reste anonyme jusqu'à la clôture).
    public var hasArtist: Bool { !work.creatorHandle.isEmpty }
    public var canHide: Bool { hideFromFeed != nil }
    public var canMute: Bool { muteCreator != nil && hasArtist }
    /// L'artiste l'a ouverte au remix (le serveur refuse encore une participation de battle en cours).
    public var canRemix: Bool { hasArtist && work.remixOpen }

    public func load() async {
        isMine = await myHandle() == work.creatorHandle && !work.creatorHandle.isEmpty
        donors = try? await manageWork.donors(workID: work.id)
        if isMine {
            stats = try? await loadWorkStats(workID: work.id, period: .all)
            openDomains = (try? await loadOpenDomains?()) ?? []
            remixes = (try? await manageWork.remixes(workID: work.id)) ?? []
        }
        if work.media.kind == .video, work.gallery.count == 1 { duration = await Self.duration(of: work.media.url) }
    }

    public func save(text: String, altText: String? = nil, credits: [CreditDraft]) async -> Bool {
        guard !isWorking else { return false }
        isWorking = true
        defer { isWorking = false }
        do {
            self.credits = try await manageWork.update(workID: work.id, text: text, altText: altText, credits: credits)
            self.text = text
            if let altText { self.altText = altText }
            message = nil
            NotificationCenter.default.post(name: .dinizWorkChanged, object: work.id)
            return true
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "La modification n'a pas abouti. Réessaie dans un instant.")
        }
        return false
    }

    /// Donner un domaine à l'œuvre ou le lui retirer (`nil`). Impossible pour une participation à une battle.
    public func setSalon(_ domain: ArtDomain?) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await manageWork.setSalon(workID: work.id, domain: domain)
            salon = domain
            message = domain.map { String(localized: "Domaine : \($0.label).") } ?? String(localized: "Sans domaine : c'est une publication libre.")
            NotificationCenter.default.post(name: .dinizWorkChanged, object: work.id)
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le changement n'a pas abouti. Réessaie dans un instant.")
        }
    }

    public func delete() async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await manageWork.delete(workID: work.id)
            isDeleted = true
            NotificationCenter.default.post(name: .dinizWorkChanged, object: work.id)
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "La suppression n'a pas abouti. Réessaie dans un instant.")
        }
    }

    // MARK: - Écarter de mes fils

    /// « Pas pour moi » : l'œuvre quitte mes fils (elle reste sur le profil de l'artiste). Le panneau se ferme ;
    /// « Annuler » l'y remet pendant quelques secondes, et les fils se rechargent.
    public func hide() async {
        guard let hideFromFeed else { return }
        let workID = work.id
        await perform(failure: String(localized: "Ça n'a pas abouti. Réessaie dans un instant."), notifies: false) {
            try await hideFromFeed(workID: workID)
            self.changedWhileOpen = true
            self.isSetAside = true
            self.setAside?.offer(workID: workID) {
                try await hideFromFeed.undo(workID: workID)
                NotificationCenter.default.post(name: .dinizWorkChanged, object: workID)
            }
        }
    }

    /// Masquer l'artiste de mes fils ; il n'en sait rien et son profil reste ouvert.
    public func mute() async {
        guard let muteCreator, hasArtist else { return }
        await perform(failure: String(localized: "Ça n'a pas abouti. Réessaie dans un instant."), notifies: false) {
            try await muteCreator(handle: self.work.creatorHandle)
            self.changedWhileOpen = true
            self.isSetAside = true
        }
    }

    // MARK: - Remix

    /// Remixer l'œuvre : le serveur me prépare un brouillon garni de ses médias, que le studio ouvre au montage.
    public func startRemix(with center: DinizPublicationCenter) async -> PublicationDraft? {
        guard !isWorking else { return nil }
        isWorking = true
        defer { isWorking = false }
        do {
            let draft = try await center.startRemix(of: work.id)
            message = nil
            return draft
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le remix n'a pas pu commencer. Réessaie dans un instant.")
        }
        return nil
    }

    /// « Les autres peuvent la remixer » (mes œuvres) : effet immédiat, l'interrupteur revient si le serveur refuse.
    public func setRemixOpen(_ open: Bool) async {
        let before = remixOpen
        remixOpen = open
        do {
            try await manageWork.setRemixOpen(workID: work.id, open: open)
            message = nil
        } catch DinizFailure.rejected(let reason) {
            remixOpen = before
            message = reason
        } catch {
            remixOpen = before
            message = String(localized: "Le changement n'a pas abouti. Réessaie dans un instant.")
        }
    }

    /// Le panneau se ferme : ce que j'ai écarté quitte les fils maintenant.
    public func panelClosed() {
        guard changedWhileOpen else { return }
        changedWhileOpen = false
        NotificationCenter.default.post(name: .dinizWorkChanged, object: work.id)
    }

    private func perform(failure: String, notifies: Bool = true, _ work: () async throws -> Void) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await work()
            message = nil
            if notifies { NotificationCenter.default.post(name: .dinizWorkChanged, object: self.work.id) }
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = failure
        }
    }

    static func points(_ value: Double) -> String { abs(value).formatted(.number.precision(.fractionLength(0...1))) }

    private static func duration(of url: URL) async -> String? {
        guard let time = try? await AVURLAsset(url: url).load(.duration), time.seconds.isFinite else { return nil }
        let seconds = Int(time.seconds.rounded())
        return String(format: "%d:%02d", seconds / 60, seconds % 60)
    }
}
