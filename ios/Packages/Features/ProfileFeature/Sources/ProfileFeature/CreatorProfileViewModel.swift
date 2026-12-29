import Foundation
import Observation
import DinizDomain
import DinizUIKit

/// Vitrine d'un créateur (profil public, et bas de mon propre profil).
@MainActor
@Observable
public final class CreatorProfileViewModel: Identifiable {
    public let handle: String
    public nonisolated var id: String { handle }
    public private(set) var state = CreatorProfileState()
    private let loadCreatorProfile: LoadCreatorProfile
    /// Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre).
    public let gifts: AuraGiftSession
    private let recordWorkView: RecordWorkView
    private let followCreator: FollowCreator
    private let unfollowCreator: UnfollowCreator
    private let blockCreator: BlockCreator
    /// Signaler ce compte (« … » du profil) ; `nil` si indisponible.
    public let reporter: Reporter?
    /// Face affichée : Public, ou Infinite.
    public var face: ProfileFace
    private var tracker = WorkViewTracker(surface: .profile)

    public init(
        handle: String,
        loadCreatorProfile: LoadCreatorProfile,
        gifts: AuraGiftSession,
        recordWorkView: RecordWorkView,
        followCreator: FollowCreator,
        unfollowCreator: UnfollowCreator,
        blockCreator: BlockCreator,
        reporter: Reporter? = nil,
        face: ProfileFace = .publicFace
    ) {
        self.face = face
        self.handle = handle
        self.loadCreatorProfile = loadCreatorProfile
        self.gifts = gifts
        self.recordWorkView = recordWorkView
        self.followCreator = followCreator
        self.unfollowCreator = unfollowCreator
        self.blockCreator = blockCreator
        self.reporter = reporter
        gifts.onGiven = { [weak self] id, aura in self?.applyAura(id, aura) }
    }

    public func send(_ intent: CreatorProfileIntent) {
        switch intent {
        case .load:
            Task { await load() }
        case .view(let workID):
            state.viewerWorkID = workID
        case .shown(let workID):
            let position = state.profile?.works.firstIndex { $0.id == workID } ?? 0
            let watched = state.watched
            if let view = tracker.show(workID, position: position, watched: { watched[$0] ?? 0 }) {
                Task { await recordWorkView(view) }
            }
        case .closeViewer:
            state.viewerWorkID = nil
        case .progress(let workID, let ratio):
            state.watched[workID] = max(state.watched[workID] ?? 0, ratio)
        case .toggleFollow:
            Task { await toggleFollow() }
        case .block:
            Task { await setBlocked(true) }
        case .unblock:
            Task { await setBlocked(false) }
        }
    }

    /// Abonnement depuis le profil : bascule optimiste, revert si le serveur refuse.
    /// Sur un profil privé, « Suivre » envoie une demande ; la vitrine s'ouvre quand elle est acceptée.
    private func toggleFollow() async {
        guard let was = state.profile?.followStatus else { return }
        apply(was == .none ? .following : .none)
        do {
            apply(was == .none ? try await followCreator(handle: handle) : try await unfollowCreator(handle: handle))
        } catch {
            apply(was)
        }
    }

    private func apply(_ status: FollowStatus) {
        state.profile?.isFollowing = status == .following
        state.profile?.isRequested = status == .requested
    }

    /// Bloquer ou débloquer, puis recharger : la vitrine se masque ou revient.
    private func setBlocked(_ blocked: Bool) async {
        do {
            if blocked { try await blockCreator(handle: handle) } else { try await blockCreator.unblock(handle: handle) }
            await load()
        } catch {
            state.loadState = .loaded
        }
    }

    private func load() async {
        state.loadState = .loading
        state.isGone = false
        do {
            state.profile = try await loadCreatorProfile(handle: handle)
            state.loadState = .loaded
        } catch DinizFailure.rejected(_) {
            // 404 « Aucun compte » : supprimé, ou il m'a bloqué.
            state.isGone = true
            state.loadState = .failed
        } catch {
            state.loadState = .failed
        }
    }

    /// Aura mise à jour après un don accepté par le serveur.
    private func applyAura(_ workID: String, _ aura: WorkAura) {
        if let index = state.profile?.works.firstIndex(where: { $0.id == workID }) {
            state.profile?.works[index].aura = aura
        }
    }
}
