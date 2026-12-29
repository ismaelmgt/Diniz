import SwiftUI
import Observation
import DinizData
import DinizDomain
import DinizNetwork
import DinizUIKit
import FeedFeature
import EchoFeature
import ProfileFeature
import BattlesFeature
import MessagesFeature
#if DINIZ_LIVE
import LiveFeature
#endif
// Appels : éteints dans la 1.0 (WebRTC apporte son propre chiffrement, soumis à une démarche réglementaire
// en France). Pour les rallumer : le produit VoiceFeature dans la cible DINIZ et DINIZ_CALLS dans ses réglages.
#if DINIZ_CALLS
import VoiceFeature
#endif

/// Seul endroit qui assemble les modules : réseau → repositories → use cases → ViewModels.
@MainActor
@Observable
final class AppContainer {
    let feedViewModel: FeedViewModel
    /// L'écho : les œuvres qui se répondent (onglet Écho).
    let echoViewModel: EchoViewModel
    let battlesViewModel: BattlesViewModel
    let profileViewModel: ProfileViewModel
    /// Sans compte connecté, seul l'écran d'accueil est accessible.
    let session: SessionViewModel
    /// Profil public d'un créateur, ouvert d'où qu'on vienne.
    let makeCreatorProfile: @MainActor (String, ProfileFace) -> CreatorProfileViewModel
    /// Envoie les visionnages en attente (passage en arrière-plan).
    let flushWorkViews: FlushWorkViews
    /// Fiche « i » des œuvres, la même dans tous les fils.
    let workInfo: WorkInfoPresenter
    /// Suggestions de comptes pour tous les champs « personne » (inviter, créditer).
    let peopleSearch: DinizPeopleSearch
    /// Mes enregistrements (signet des œuvres, onglet Enregistrés).
    let saveCenter: DinizSaveCenter
    let relayCenter: DinizRelayCenter
    /// La Genèse (les stories) : la rangée en haut de Messages, le lecteur, les fragments.
    let genesisCenter: GenesisCenter
    /// Les directs (version de développement seulement, tant que la démarche réglementaire n'est pas terminée).
    let streamCenter: StreamCenter?
    let liveScreens: DinizLiveScreens?
    /// Signaler (une œuvre, un compte) : partagé par les écrans qui le proposent.
    let reporter: Reporter
    /// Bloquer un compte depuis ce qu'on regarde (le « ••• » d'une story des autres).
    let blockCreator: BlockCreator
    /// L'écho partagé : répondre depuis la page d'une œuvre, la section Échos des profils, les échos enregistrés.
    let echoCenter: DinizEchoCenter
    /// Créer une publication : brouillons, envoi des originaux, publications en cours (la barre), programmées.
    let publicationCenter: DinizPublicationCenter
    /// Où l'app reprend après l'arrière-plan : chaque fenêtre et chaque onglet la regardent.
    let resumeClock = DinizResumeClock()
    /// La messagerie : la boîte, les conversations, le temps réel et le point de son onglet.
    let messagesCenter: MessagesCenter
    #if DINIZ_CALLS
    /// Les appels audio à deux (iOS 26 et après ; avant : `nil`, et aucun bouton d'appel).
    let voiceCalls: (any VoiceCalls)?
    #endif
    /// Les jetons push de ce téléphone, rattachés au compte connecté.
    let pushDevices: PushDevices
    /// L'écran qu'ouvre une notification touchée (un duel, un compte, l'activité).
    let pushRouter = PushRouter()
    /// « Annuler » quelques secondes après « Pas pour moi », dans la pastille des dons d'aura.
    let setAsideUndo: WorkSetAsideUndo

    init() {
        let tokens = KeychainTokenStore()
        let client = DinizAPI.client(baseURL: AppConfiguration.apiBaseURL, accessToken: { tokens.token() })
        let aura = AuraRepositoryLive(client: client)
        let accounts = AccountRepositoryLive(client: client, tokens: tokens, baseURL: AppConfiguration.apiBaseURL)
        let follows = FollowRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let statsRepository = StatsRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let importRepository = ImportRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let notificationRepository = NotificationRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let supportRepository = SupportRepositoryLive(client: client)
        let reporter = Reporter(sendReport: SendReport(repository: supportRepository))
        // Une seule connexion temps réel : la messagerie et les appels l'écoutent chacun.
        let live = ChatLiveConnection(baseURL: AppConfiguration.apiBaseURL, accessToken: { tokens.token() })
        messagesCenter = MessagesCenter(
            chats: ManageChats(
                repository: ChatRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL),
                live: live
            ),
            block: BlockCreator(repository: follows),
            sendReport: SendReport(repository: supportRepository)
        )
        #if DINIZ_CALLS
        voiceCalls = DinizVoiceCalls.make(
            manage: ManageVoiceCalls(
                repository: VoiceRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL),
                live: live
            )
        )
        #endif
        let pushDevices = PushDevices(
            manage: ManagePushDevices(repository: PushDeviceRepositoryLive(client: client)),
            isSignedIn: { tokens.token() != nil }
        )
        self.pushDevices = pushDevices
        let loadCurrentAccount = LoadCurrentAccount(repository: accounts)
        let followCreator = FollowCreator(repository: follows)
        let unfollowCreator = UnfollowCreator(repository: follows)
        let session = SessionViewModel(
            loadCurrentAccount: loadCurrentAccount,
            signUp: SignUp(repository: accounts),
            logIn: LogIn(repository: accounts),
            checkHandle: CheckHandle(repository: accounts),
            recoverAccount: RecoverAccount(repository: accounts),
            manageEmail: ManageEmail(repository: accounts)
        )
        self.session = session
        let loadOpenDomains = LoadOpenDomains(repository: CatalogRepositoryLive(client: client))
        let loadMyWorkAura = LoadMyWorkAura(repository: aura)
        let battles = BattleRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let signals = SignalRepositoryLive(client: client)
        let recordWorkView = RecordWorkView(repository: signals)
        let creators = CreatorRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        let loadCreatorProfile = LoadCreatorProfile(repository: creators)
        let searchCreators = SearchCreators(repository: creators)
        let giveAura = GiveAura(repository: aura)
        flushWorkViews = FlushWorkViews(repository: signals)
        let makeProfile: @MainActor (String, ProfileFace) -> CreatorProfileViewModel = { handle, face in
            CreatorProfileViewModel(
                handle: handle,
                loadCreatorProfile: loadCreatorProfile,
                gifts: AuraGiftSession(giveAura: giveAura, loadMyWorkAura: loadMyWorkAura),
                recordWorkView: recordWorkView,
                followCreator: followCreator,
                unfollowCreator: unfollowCreator,
                blockCreator: BlockCreator(repository: follows),
                reporter: reporter,
                face: face
            )
        }
        makeCreatorProfile = makeProfile

        feedViewModel = FeedViewModel(
            loadFeed: LoadFeedWorks(repository: FeedRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)),
            gifts: AuraGiftSession(giveAura: giveAura, loadMyWorkAura: loadMyWorkAura),
            recordWorkView: recordWorkView,
            loadCurrentAccount: loadCurrentAccount,
            followCreator: followCreator,
            unfollowCreator: unfollowCreator
        )
        let echoCenter = DinizEchoCenter(
            repository: EchoRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL),
            gifts: AuraGiftSession(giveAura: giveAura, loadMyWorkAura: loadMyWorkAura),
            loadDomains: { (try? await loadOpenDomains()) ?? [] },
            loadMyHandle: { [accounts] in try? await accounts.currentAccount()?.handle }
        )
        self.echoCenter = echoCenter
        self.reporter = reporter
        blockCreator = BlockCreator(repository: follows)
        publicationCenter = DinizPublicationCenter(
            repository: PublicationRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)
        )
        // « Ça t'attend », dans Créer : mes duels en création dont l'œuvre n'est pas encore partie.
        let loadMyBattles = LoadBattles(repository: battles)
        publicationCenter.loadWaitingDuels = {
            ((try? await loadMyBattles(scope: .mine)) ?? []).filter { $0.isDuel && $0.phase == .creating && !$0.myEntrySent }
        }
        echoViewModel = EchoViewModel(center: echoCenter)
        battlesViewModel = BattlesViewModel(
            loadBattles: LoadBattles(repository: battles),
            loadBattle: LoadBattle(repository: battles),
            respondToBattle: RespondToBattle(repository: battles),
            submitBattleEntry: SubmitBattleEntry(repository: battles),
            duels: ManageDuels(repository: battles),
            followCreator: followCreator,
            unfollowCreator: unfollowCreator,
            gifts: AuraGiftSession(giveAura: giveAura, loadMyWorkAura: loadMyWorkAura),
            recordWorkView: recordWorkView
        )
        peopleSearch = DinizPeopleSearch({ await searchCreators(query: $0) }, exists: { handle in
            do {
                _ = try await loadCreatorProfile(handle: handle)
                return true
            } catch DinizFailure.rejected {
                return false  // le serveur répond que ce compte n'existe pas (ou plus)
            } catch {
                return nil
            }
        })
        genesisCenter = GenesisCenter(repository: GenesisRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL))
        #if DINIZ_LIVE
        let streams = StreamCenter(repository: StreamRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL))
        streamCenter = streams
        liveScreens = LiveScreens.make(streams: streams, publications: publicationCenter, geneses: genesisCenter)
        #else
        streamCenter = nil
        liveScreens = nil
        #endif
        relayCenter = DinizRelayCenter(repository: FeedRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL))
        saveCenter = DinizSaveCenter(
            repository: SaveRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL),
            gifts: AuraGiftSession(giveAura: giveAura, loadMyWorkAura: loadMyWorkAura)
        )
        profileViewModel = ProfileViewModel(
            loadCurrentAccount: LoadCurrentAccount(repository: accounts),
            // Les jetons push partent pendant que le compte est encore connecté.
            logOut: LogOut(repository: accounts, beforeLogOut: { [pushDevices] in await pushDevices.forgetAll() }),
            changePassword: ChangePassword(repository: accounts),
            loadOpenDomains: loadOpenDomains,
            publishWork: PublishWork(repository: WorkRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL)),
            loadCreatorAura: LoadCreatorAura(repository: aura),
            loadFollowRequests: LoadFollowRequests(repository: follows),
            answerFollowRequest: AnswerFollowRequest(repository: follows),
            setProfilePrivacy: SetProfilePrivacy(repository: follows),
            loadBlocked: LoadBlocked(repository: follows),
            blockCreator: BlockCreator(repository: follows),
            muteCreator: MuteCreator(repository: follows),
            manageFollowing: ManageFollowing(repository: follows),
            manageFollowers: ManageFollowers(repository: follows),
            setChallengePolicy: SetChallengePolicy(repository: accounts),
            manageProfile: ManageMyProfile(repository: accounts),
            stats: StatsViewModel(
                loadMyStats: LoadMyStats(repository: statsRepository),
                loadMyDonors: LoadMyDonors(repository: statsRepository),
                loadMyWorkStats: LoadMyWorkStats(repository: statsRepository),
                exportMyStats: ExportMyStats(repository: statsRepository)
            ),
            notifications: NotificationsViewModel(
                loadActivity: LoadActivity(repository: notificationRepository),
                manageSettings: ManageNotificationSettings(repository: notificationRepository)
            ),
            imports: ImportViewModel(
                importArchive: ImportInstagramArchive(repository: importRepository),
                loadItems: LoadImportItems(repository: importRepository),
                publishItems: PublishImportItems(repository: importRepository),
                discardItem: DiscardImportItem(repository: importRepository),
                loadOpenDomains: loadOpenDomains
            ),
            support: SupportViewModel(
                sendReport: SendReport(repository: supportRepository),
                loadMyReports: LoadMyReports(repository: supportRepository),
                downloadMyArchive: DownloadMyArchive(repository: supportRepository),
                deleteMyAccount: DeleteMyAccount(repository: supportRepository),
                loadLegalText: LoadLegalText(repository: supportRepository)
            ),
            security: SecurityViewModel(manage: ManageSecurity(repository: accounts), email: ManageEmail(repository: accounts)),
            makeShowcase: { makeProfile($0, .publicFace) },
            onSignedOut: { [session] in session.signedOut() }
        )
        let manageWork = ManageWork(repository: WorkRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL))
        let loadWorkStats = LoadMyWorkStats(repository: statsRepository)
        let currentHandle: @Sendable () async -> String? = { [accounts] in try? await accounts.currentAccount()?.handle }
        let stats = profileViewModel.stats
        let hideFromFeed = HideFromFeed(repository: FeedRepositoryLive(client: client, baseURL: AppConfiguration.apiBaseURL))
        let muteCreator = MuteCreator(repository: follows)
        let setAsideUndo = WorkSetAsideUndo()
        self.setAsideUndo = setAsideUndo
        workInfo = WorkInfoPresenter { work, context in
            AnyView(
                WorkInfoSheet(
                    viewModel: WorkInfoViewModel(
                        work: work, why: context.why, myHandle: currentHandle, manageWork: manageWork, loadWorkStats: loadWorkStats,
                        reporter: reporter, loadOpenDomains: loadOpenDomains, hideFromFeed: hideFromFeed, muteCreator: muteCreator,
                        setAside: setAsideUndo
                    ),
                    context: context,
                    stats: stats
                )
            )
        }
        // Une publication vient d'aboutir : mon profil et le fil la montrent.
        publicationCenter.onPublished = { [profileViewModel, feedViewModel] in
            profileViewModel.showcase?.send(.load)
            feedViewModel.send(.load)
        }
        // Une réponse de l'écho vient d'aboutir : mon don sur l'œuvre visée et l'écho se rechargent.
        publicationCenter.onReplied = { [echoCenter, profileViewModel] parentID in
            // L'œuvre continuée a maintenant son fil : mon atelier se relit (sa carte devient « Infinite »).
            profileViewModel.showcase?.send(.load)
            Task {
                await echoCenter.gifts.refresh(workID: parentID)
                NotificationCenter.default.post(name: .dinizEchoChanged, object: parentID)
            }
        }
        // Le serveur ne reconnaît plus la session (compte supprimé depuis un autre téléphone, base remise à zéro,
        // déconnexion à distance) : la même déconnexion que le bouton du Profil, puis l'écran d'accueil, qui dit
        // « Ta session a pris fin. Reconnecte-toi. ».
        sessionEndedObserver = NotificationCenter.default.addObserver(forName: .dinizSessionEnded, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, case .signedIn = self.session.status else { return }
                self.session.sessionEndedByServer()
                self.profileViewModel.send(.logOut)
            }
        }
    }

    @ObservationIgnored private var sessionEndedObserver: NSObjectProtocol?
}
