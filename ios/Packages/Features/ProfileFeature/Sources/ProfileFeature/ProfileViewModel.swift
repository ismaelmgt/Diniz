import Foundation
import Observation
import DinizDomain
import DinizUIKit

@MainActor
@Observable
public final class ProfileViewModel {
    public private(set) var state = ProfileState()
    /// Vitrine de mon compte (palmarès et atelier), créée une fois le compte connu.
    public private(set) var showcase: CreatorProfileViewModel?
    private let makeShowcase: @MainActor (String) -> CreatorProfileViewModel
    private let loadCurrentAccount: LoadCurrentAccount
    private let logOut: LogOut
    /// Retour à l'écran d'accueil après la déconnexion.
    private let onSignedOut: @MainActor () -> Void
    /// Une déconnexion en cours : les demandes suivantes (plusieurs refus du serveur d'un coup) n'en lancent pas d'autre.
    private var isDisconnecting = false
    private let changePassword: ChangePassword
    private let loadOpenDomains: LoadOpenDomains
    private let publishWork: PublishWork
    private let loadCreatorAura: LoadCreatorAura
    private let loadFollowRequests: LoadFollowRequests
    private let answerFollowRequest: AnswerFollowRequest
    private let setProfilePrivacy: SetProfilePrivacy
    private let loadBlocked: LoadBlocked
    private let blockCreator: BlockCreator
    private let muteCreator: MuteCreator?
    private let manageFollowing: ManageFollowing?
    private let manageFollowers: ManageFollowers?
    private let setChallengePolicy: SetChallengePolicy
    private let manageProfile: ManageMyProfile
    /// Message de la modification du profil (refus du serveur…).
    public private(set) var profileMessage: String?
    public private(set) var isSavingProfile = false
    /// Mes statistiques (Paramètres et bouton de l'atelier).
    public let stats: StatsViewModel
    /// Import des publications Instagram (Paramètres → Compte).
    public let imports: ImportViewModel
    /// Activité (cloche) et choix des notifications.
    public let notifications: NotificationsViewModel
    /// Aide et signalement, Mes données, Supprimer le compte.
    public let support: SupportViewModel
    /// Appareils connectés et codes de secours (Paramètres → Sécurité) ; `nil` : la page ne les montre pas.
    public let security: SecurityViewModel?

    public init(
        loadCurrentAccount: LoadCurrentAccount,
        logOut: LogOut,
        changePassword: ChangePassword,
        loadOpenDomains: LoadOpenDomains,
        publishWork: PublishWork,
        loadCreatorAura: LoadCreatorAura,
        loadFollowRequests: LoadFollowRequests,
        answerFollowRequest: AnswerFollowRequest,
        setProfilePrivacy: SetProfilePrivacy,
        loadBlocked: LoadBlocked,
        blockCreator: BlockCreator,
        muteCreator: MuteCreator? = nil,
        manageFollowing: ManageFollowing? = nil,
        manageFollowers: ManageFollowers? = nil,
        setChallengePolicy: SetChallengePolicy,
        manageProfile: ManageMyProfile,
        stats: StatsViewModel,
        notifications: NotificationsViewModel,
        imports: ImportViewModel,
        support: SupportViewModel,
        security: SecurityViewModel? = nil,
        makeShowcase: @escaping @MainActor (String) -> CreatorProfileViewModel,
        onSignedOut: @escaping @MainActor () -> Void
    ) {
        self.loadCurrentAccount = loadCurrentAccount
        self.logOut = logOut
        self.onSignedOut = onSignedOut
        self.changePassword = changePassword
        self.loadOpenDomains = loadOpenDomains
        self.publishWork = publishWork
        self.loadCreatorAura = loadCreatorAura
        self.loadFollowRequests = loadFollowRequests
        self.answerFollowRequest = answerFollowRequest
        self.setProfilePrivacy = setProfilePrivacy
        self.loadBlocked = loadBlocked
        self.blockCreator = blockCreator
        self.muteCreator = muteCreator
        self.manageFollowing = manageFollowing
        self.manageFollowers = manageFollowers
        self.setChallengePolicy = setChallengePolicy
        self.manageProfile = manageProfile
        self.stats = stats
        self.imports = imports
        self.notifications = notifications
        self.makeShowcase = makeShowcase
        self.support = support
        self.security = security
        imports.onPublished = { [weak self] in self?.showcase?.send(.load) }
        // Compte supprimé : le jeton est déjà révoqué, l'appareil l'oublie et revient à l'accueil.
        support.onDeleted = { [weak self] in self?.send(.logOut) }
    }

    public func send(_ intent: ProfileIntent) {
        switch intent {
        case .load:
            Task { await load() }
        case .logOut:
            Task { await disconnect() }
        case .setPrivate(let isPrivate):
            Task { await updatePrivacy(isPrivate) }
        case .openRequests:
            state.isRequestsPresented = true
        case .dismissRequests:
            state.isRequestsPresented = false
        case .openFollowing:
            state.isFollowingPresented = true
            Task { await refreshFollowing() }
        case .dismissFollowing:
            state.isFollowingPresented = false
            // Ceux dont je me suis désabonné quittent la liste en la refermant.
            state.following.removeAll { !$0.isFollowing && !$0.isRequested }
        case .toggleFollowing(let handle):
            Task { await toggleFollowing(handle) }
        case .openFollowers:
            state.isFollowersPresented = true
            Task { await refreshFollowers() }
        case .dismissFollowers:
            state.isFollowersPresented = false
        case .removeFollower(let handle):
            Task { await removeFollower(handle) }
        case .answerRequest(let handle, let accept):
            Task { await answer(handle: handle, accept: accept) }
        case .openWorkStats(let id):
            state.statsWorkID = id
        case .dismissWorkStats:
            state.statsWorkID = nil
        case .loadBlocked:
            Task { state.blocked = (try? await loadBlocked()) ?? state.blocked }
        case .unblock(let handle):
            Task { await unblock(handle) }
        case .loadMuted:
            Task { state.muted = (try? await muteCreator?.muted()) ?? state.muted }
        case .unmute(let handle):
            Task { await unmute(handle) }
        case .setChallengePolicy(let policy):
            Task { await updateChallengePolicy(policy) }
        case .openActivity:
            state.isActivityPresented = true
        case .dismissActivity:
            state.isActivityPresented = false
            Task { await notifications.refreshStatus() }
        case .openSettings:
            state.isSettingsPresented = true
        case .dismissSettings:
            state.isSettingsPresented = false
        case .openPasswordForm:
            state.passwordMessage = nil
            state.isPasswordFormPresented = true
        case .dismissPasswordForm:
            state.isPasswordFormPresented = false
        case .changePassword(let current, let new):
            Task { await updatePassword(current: current, new: new) }
        case .openPublishForm:
            state.message = nil
            state.isPublishFormPresented = true
            Task { await refreshDomains() }
        case .dismissPublishForm:
            state.isPublishFormPresented = false
        case .publish(let domain, let title, let media, let credits):
            Task { await publish(domain: domain, title: title, media: media, credits: credits) }
        }
    }

    private func load() async {
        state.loadState = .loading
        do {
            state.account = try await loadCurrentAccount()
            if let account = state.account {
                state.auras = (try? await loadCreatorAura(accountID: account.id)) ?? []
                refreshShowcase(account.handle)
                await notifications.refreshStatus()
                state.followRequests = account.isPrivate ? ((try? await loadFollowRequests()) ?? []) : []
                await refreshFollowing()
            }
            state.loadState = .loaded
        } catch {
            state.loadState = .failed
        }
    }

    private func disconnect() async {
        guard !isDisconnecting else { return }
        isDisconnecting = true
        defer { isDisconnecting = false }
        await logOut()
        // La phrase d'aide sur l'aura reviendra à la connexion suivante.
        UserDefaults.standard.removeObject(forKey: DinizPreferences.auraHintDismissedKey)
        let domains = state.openDomains
        state = ProfileState()
        state.openDomains = domains
        showcase = nil
        onSignedOut()
    }

    private func updatePassword(current: String, new: String) async {
        guard !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            try await changePassword(current: current, new: new)
            state.isPasswordFormPresented = false
            state.account = try? await loadCurrentAccount()
        } catch DinizFailure.rejected(let message) {
            state.passwordMessage = message
        } catch DinizFailure.notSignedIn {
            state.passwordMessage = String(localized: "Ta session a expiré. Reconnecte-toi.")
        } catch {
            state.passwordMessage = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    private func unblock(_ handle: String) async {
        guard let index = state.blocked.firstIndex(where: { $0.handle == handle }) else { return }
        let account = state.blocked.remove(at: index)
        if (try? await blockCreator.unblock(handle: handle)) == nil {
            state.blocked.insert(account, at: min(index, state.blocked.count))
        }
    }

    /// Revoir un artiste masqué : il quitte la liste tout de suite, et y revient si le serveur refuse.
    private func unmute(_ handle: String) async {
        guard let muteCreator, let index = state.muted.firstIndex(where: { $0.handle == handle }) else { return }
        let account = state.muted.remove(at: index)
        if (try? await muteCreator.unmute(handle: handle)) == nil {
            state.muted.insert(account, at: min(index, state.muted.count))
        } else {
            NotificationCenter.default.post(name: .dinizWorkChanged, object: nil)
        }
    }

    /// Qui peut me défier : bascule optimiste, revient si le serveur refuse.
    private func updateChallengePolicy(_ policy: ChallengePolicy) async {
        guard let previous = state.account?.challengePolicy, previous != policy else { return }
        state.account?.challengePolicy = policy
        state.privacyMessage = nil
        do {
            try await setChallengePolicy(policy)
        } catch {
            state.account?.challengePolicy = previous
            state.privacyMessage = String(localized: "Le réglage n'a pas pu être enregistré. Réessaie dans un instant.")
        }
    }

    /// Profil privé ou public : bascule optimiste. Repasser en public accepte les demandes (côté serveur).
    private func updatePrivacy(_ isPrivate: Bool) async {
        guard let was = state.account?.isPrivate, was != isPrivate else { return }
        state.privacyMessage = nil
        state.account?.isPrivate = isPrivate
        do {
            try await setProfilePrivacy(isPrivate: isPrivate)
            state.followRequests = isPrivate ? ((try? await loadFollowRequests()) ?? []) : []
        } catch {
            state.account?.isPrivate = was
            state.privacyMessage = String(localized: "Le réglage n'a pas pu être enregistré. Réessaie dans un instant.")
        }
    }

    /// Les artistes que je suis, relus (sauf pendant que la liste est ouverte avec des désabonnements en cours).
    private func refreshFollowing() async {
        guard let manageFollowing, let fresh = try? await manageFollowing() else { return }
        let undone = state.following.filter { !$0.isFollowing }
        state.following = fresh + undone.filter { old in !fresh.contains { $0.handle == old.handle } }
    }

    /// Se désabonner depuis la liste (il y reste le temps de se raviser), ou se réabonner : bascule tout de suite,
    /// revient si le serveur refuse.
    private func toggleFollowing(_ handle: String) async {
        guard let manageFollowing, let index = state.following.firstIndex(where: { $0.handle == handle }) else { return }
        let before = state.following[index]
        let wasFollowing = before.isFollowing || before.isRequested
        state.following[index].isFollowing = !wasFollowing
        state.following[index].isRequested = false
        do {
            let status = wasFollowing
                ? try await manageFollowing.unfollow(handle: handle)
                : try await manageFollowing.follow(handle: handle)
            guard let now = state.following.firstIndex(where: { $0.handle == handle }) else { return }
            state.following[now].isFollowing = status == .following
            state.following[now].isRequested = status == .requested
        } catch {
            if let now = state.following.firstIndex(where: { $0.handle == handle }) { state.following[now] = before }
        }
    }

    private func refreshFollowers() async {
        guard let manageFollowers, let fresh = try? await manageFollowers() else { return }
        state.followers = fresh
    }

    /// Retirer un abonné : il quitte la liste tout de suite (et le compteur baisse), revient si le serveur refuse.
    private func removeFollower(_ handle: String) async {
        guard let manageFollowers, let index = state.followers.firstIndex(where: { $0.handle == handle }) else { return }
        let follower = state.followers.remove(at: index)
        do {
            try await manageFollowers.remove(handle: handle)
            await stats.load()
        } catch {
            state.followers.insert(follower, at: min(index, state.followers.count))
        }
    }

    /// Accepter ou refuser : la demande quitte la liste tout de suite, revient si le serveur refuse.
    private func answer(handle: String, accept: Bool) async {
        guard let index = state.followRequests.firstIndex(where: { $0.handle == handle }) else { return }
        let request = state.followRequests.remove(at: index)
        do {
            try await answerFollowRequest(handle: handle, accept: accept)
        } catch {
            state.followRequests.insert(request, at: min(index, state.followRequests.count))
        }
        if state.followRequests.isEmpty { state.isRequestsPresented = false }
    }

    /// Enregistre ma photo, mon nom, ma présentation, mes pronoms et mes liens ; vrai si c'est fait.
    public func saveProfile(_ draft: ProfileDraft) async -> Bool {
        guard !isSavingProfile else { return false }
        isSavingProfile = true
        profileMessage = nil
        defer { isSavingProfile = false }
        do {
            try await manageProfile.update(draft)
            state.account = try? await loadCurrentAccount()
            refreshShowcase(state.account?.handle)
            return true
        } catch DinizFailure.rejected(let reason) {
            profileMessage = reason
        } catch {
            profileMessage = String(localized: "Ton profil n'a pas pu être enregistré. Réessaie dans un instant.")
        }
        return false
    }

    public func clearProfileMessage() { profileMessage = nil }

    /// Épingle un fil en tête de mon onglet Infinite (3 au plus), ou le désépingle.
    public func togglePin(_ workID: String, in tab: ProfilePinTab) async {
        guard var account = state.account else { return }
        var pinned = account.pinnedThreads
        if let index = pinned.firstIndex(of: workID) {
            pinned.remove(at: index)
        } else if pinned.count >= 3 {
            state.message = String(localized: "3 épingles au plus : désépingles-en une d'abord.")
            return
        } else {
            pinned.append(workID)
        }
        do {
            try await manageProfile.pin(pinned, in: tab)
            account.pinnedThreads = pinned
            state.account = account
        } catch DinizFailure.rejected(let reason) {
            state.message = reason
        } catch {
            state.message = String(localized: "L'épingle n'a pas pu être posée. Réessaie dans un instant.")
        }
    }

    /// Épingle l'œuvre en tête de mon atelier (3 au plus), ou la désépingle.
    public func togglePin(_ workID: String) async {
        guard var account = state.account else { return }
        var pinned = account.pinned
        if let index = pinned.firstIndex(of: workID) {
            pinned.remove(at: index)
        } else if pinned.count >= 3 {
            state.message = String(localized: "3 œuvres épinglées au plus : désépingles-en une d'abord.")
            return
        } else {
            pinned.append(workID)
        }
        do {
            try await manageProfile.pin(pinned)
            account.pinned = pinned
            state.account = account
            showcase?.send(.load)
        } catch DinizFailure.rejected(let reason) {
            state.message = reason
        } catch {
            state.message = String(localized: "L'œuvre n'a pas pu être épinglée. Réessaie dans un instant.")
        }
    }

    private func refreshShowcase(_ handle: String?) {
        guard let handle else { return }
        if showcase?.handle != handle { showcase = makeShowcase(handle) }
        showcase?.send(.load)
    }

    private func refreshDomains() async {
        state.openDomains = (try? await loadOpenDomains()) ?? []
    }

    private func publish(domain: ArtDomain?, title: String, media: [MediaUpload], credits: [CreditDraft]) async {
        guard !state.isSending else { return }
        state.isSending = true
        defer { state.isSending = false }
        do {
            try await publishWork(domain: domain, title: title, media: media, credits: credits)
            state.isPublishFormPresented = false
            showcase?.send(.load)
        } catch DinizFailure.notSignedIn {
            state.message = String(localized: "Crée ton compte pour publier.")
        } catch DinizFailure.rejected(let message) {
            state.message = message
        } catch {
            state.message = String(localized: "Publication impossible pour l'instant.")
        }
    }
}
