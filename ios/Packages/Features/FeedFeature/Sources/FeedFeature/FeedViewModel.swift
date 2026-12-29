import Foundation
import Observation
import DinizDomain
import DinizUIKit

@MainActor
@Observable
public final class FeedViewModel {
    public private(set) var state = FeedState()
    private let loadFeed: LoadFeedWorks
    /// Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre).
    public let gifts: AuraGiftSession
    private let recordWorkView: RecordWorkView
    private let loadCurrentAccount: LoadCurrentAccount
    private let followCreator: FollowCreator
    private let unfollowCreator: UnfollowCreator
    private var tracker = WorkViewTracker(surface: .feedRecent)

    public init(
        loadFeed: LoadFeedWorks,
        gifts: AuraGiftSession,
        recordWorkView: RecordWorkView,
        loadCurrentAccount: LoadCurrentAccount,
        followCreator: FollowCreator,
        unfollowCreator: UnfollowCreator
    ) {
        self.loadFeed = loadFeed
        self.gifts = gifts
        self.recordWorkView = recordWorkView
        self.loadCurrentAccount = loadCurrentAccount
        self.followCreator = followCreator
        self.unfollowCreator = unfollowCreator
        gifts.onGiven = { [weak self] id, aura in self?.applyAura(id, aura) }
        // Le fil choisi la dernière fois : on le retrouve en revenant dans l'app.
        if let saved = UserDefaults.standard.string(forKey: DinizPreferences.feedModeKey).flatMap(FeedMode.init(rawValue:)) {
            state.mode = saved
        }
        tracker = WorkViewTracker(surface: Self.surface(state.mode))
    }

    public func send(_ intent: FeedIntent) {
        switch intent {
        case .selectMode(let mode):
            guard mode != state.mode else { return }
            // L'œuvre affichée est enregistrée avec le fil qu'on quitte, puis le nouveau fil se charge.
            track(nil)
            state.mode = mode
            UserDefaults.standard.set(mode.rawValue, forKey: DinizPreferences.feedModeKey)
            state.works = []
            state.currentWorkID = nil
            state.loadState = .idle
            tracker = WorkViewTracker(surface: Self.surface(mode))
            Task { await load() }
        case .load:
            Task { await load() }
        case .backToTop:
            state.currentWorkID = state.works.first?.id
            Task {
                state.currentWorkID = nil
                await load()
            }
        case .show(let workID):
            state.currentWorkID = workID
            track(workID)
        case .leave:
            track(nil)
        case .progress(let workID, let ratio):
            state.watched[workID] = max(state.watched[workID] ?? 0, ratio)
        case .toggleFollow(let workID):
            Task { await toggleFollow(workID) }
        }
    }

    /// L'app passe en arrière-plan : l'œuvre affichée est enregistrée tout de suite (avant l'envoi de la file).
    public func pauseTracking() async {
        let watched = state.watched
        if let view = tracker.show(nil, position: 0, watched: { watched[$0] ?? 0 }) {
            await recordWorkView(view)
        }
    }

    /// L'app revient au premier plan : on reprend le compte sur l'œuvre affichée.
    public func resumeTracking() {
        track(state.currentWorkID)
    }

    /// Journal des visionnages (futur entraînement de la recommandation) : l'œuvre qui quitte l'écran est enregistrée.
    private func track(_ workID: String?) {
        let position = state.works.firstIndex { $0.id == workID } ?? 0
        let watched = state.watched
        if let view = tracker.show(workID, position: position, watched: { watched[$0] ?? 0 }) {
            Task { await recordWorkView(view) }
        }
    }

    /// Où l'œuvre a été vue, pour le journal des visionnages.
    private static func surface(_ mode: FeedMode) -> ViewSurface {
        switch mode {
        case .pourToi: .feedForYou
        case .abonnements: .feedFollowing
        case .recent: .feedRecent
        }
    }

    private func load() async {
        guard state.loadState != .loading else { return }
        state.loadState = .loading
        let mode = state.mode
        do {
            let works = try await loadFeed(mode)
            guard mode == state.mode else { return }  // on a changé de fil entre-temps
            state.works = works
            if state.currentWorkID == nil || !state.works.contains(where: { $0.id == state.currentWorkID }) {
                state.currentWorkID = state.works.first?.id
            }
            state.loadState = .loaded
        } catch {
            if mode == state.mode { state.loadState = .failed }
        }
        state.myHandle = (try? await loadCurrentAccount())?.handle
    }

    /// Abonnement : bascule optimiste, revert si le serveur refuse. Un profil privé répond par une demande.
    private func toggleFollow(_ workID: String) async {
        guard let index = state.works.firstIndex(where: { $0.id == workID }) else { return }
        let handle = state.works[index].creatorHandle
        let was: FollowStatus = state.works[index].isFollowing ? .following : (state.works[index].isRequested ? .requested : .none)
        setStatus(forCreator: handle, to: was == .none ? .following : .none)
        do {
            let now = was == .none ? try await followCreator(handle: handle) : try await unfollowCreator(handle: handle)
            setStatus(forCreator: handle, to: now)
        } catch {
            setStatus(forCreator: handle, to: was)
        }
    }

    /// Même créateur sur plusieurs œuvres du fil : on garde l'état cohérent partout.
    private func setStatus(forCreator handle: String, to status: FollowStatus) {
        for index in state.works.indices where state.works[index].creatorHandle == handle {
            state.works[index].isFollowing = status == .following
            state.works[index].isRequested = status == .requested
        }
    }

    /// Aura mise à jour après un don accepté par le serveur.
    private func applyAura(_ workID: String, _ aura: WorkAura) {
        if let index = state.works.firstIndex(where: { $0.id == workID }) {
            state.works[index].aura = aura
        }
    }
}
