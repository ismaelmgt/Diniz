package app.diniz.core.data

import app.diniz.core.domain.ManageMyProfile
import app.diniz.core.data.session.KeystoreTokenStore
import app.diniz.core.domain.AccountRepository
import app.diniz.core.domain.AuraRepository
import app.diniz.core.domain.BattleRepository
import app.diniz.core.domain.CreatorRepository
import app.diniz.core.domain.FollowCreator
import app.diniz.core.domain.FollowRepository
import app.diniz.core.domain.UnfollowCreator
import app.diniz.core.domain.FlushWorkViews
import app.diniz.core.domain.LoadCreatorProfile
import app.diniz.core.domain.SearchCreators
import app.diniz.core.domain.RecordWorkView
import app.diniz.core.domain.SignalRepository
import app.diniz.core.domain.LoadBattle
import app.diniz.core.domain.LoadBattles
import app.diniz.core.domain.RespondToBattle
import app.diniz.core.domain.SubmitBattleEntry
import app.diniz.core.domain.CatalogRepository
import app.diniz.core.domain.FeedRepository
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.LoadCreatorAura
import app.diniz.core.domain.LoadCurrentAccount
import app.diniz.core.domain.LoadOpenDomains
import app.diniz.core.domain.LoadFeedWorks
import app.diniz.core.domain.PublishWork
import app.diniz.core.domain.AnswerFollowRequest
import app.diniz.core.domain.ChangePassword
import app.diniz.core.domain.LoadFollowRequests
import app.diniz.core.domain.BlockCreator
import app.diniz.core.domain.HideFromFeed
import app.diniz.core.domain.MuteCreator
import app.diniz.core.domain.ManageDuels
import app.diniz.core.domain.ManageFollowers
import app.diniz.core.domain.ManageFollowing
import app.diniz.core.domain.DiscardImportItem
import app.diniz.core.domain.LoadBlocked
import app.diniz.core.domain.SetChallengePolicy
import app.diniz.core.domain.LoadActivity
import app.diniz.core.domain.ManageWork
import app.diniz.core.domain.ManageNotificationSettings
import app.diniz.core.domain.NotificationRepository
import app.diniz.core.domain.ExportMyStats
import app.diniz.core.domain.ImportInstagramArchive
import app.diniz.core.domain.ImportRepository
import app.diniz.core.domain.LoadImportItems
import app.diniz.core.domain.PublishImportItems
import app.diniz.core.domain.LoadMyDonors
import app.diniz.core.domain.LoadMyStats
import app.diniz.core.domain.LoadMyWorkStats
import app.diniz.core.domain.StatsRepository
import app.diniz.core.domain.SetProfilePrivacy
import app.diniz.core.domain.CheckHandle
import app.diniz.core.domain.LogIn
import app.diniz.core.domain.LogOut
import app.diniz.core.domain.SignUp
import app.diniz.core.domain.WorkRepository
import app.diniz.core.network.AccessTokenProvider
import app.diniz.core.network.SessionLostListener
import app.diniz.core.domain.SessionEvents
import app.diniz.core.network.generated.api.AbonnementsApi
import app.diniz.core.network.generated.api.ImportApi
import app.diniz.core.network.generated.api.NotificationsApi
import app.diniz.core.network.generated.api.StatistiquesApi
import app.diniz.core.network.generated.api.CompteApi
import app.diniz.core.network.generated.api.SignalementsApi
import app.diniz.core.domain.SaveRepository
import app.diniz.core.domain.EchoRepository
import app.diniz.core.network.generated.api.EnregistrementsApi
import app.diniz.core.network.generated.api.EchoApi
import app.diniz.core.domain.SupportRepository
import app.diniz.core.domain.SendReport
import app.diniz.core.domain.LoadMyReports
import app.diniz.core.domain.DownloadMyArchive
import app.diniz.core.domain.DeleteMyAccount
import app.diniz.core.network.generated.api.AppelsApi
import app.diniz.core.network.generated.api.AuraApi
import app.diniz.core.network.generated.api.ProfilsApi
import app.diniz.core.network.generated.api.SignauxApi
import app.diniz.core.network.generated.api.BattlesApi
import app.diniz.core.network.generated.api.CatalogueApi
import app.diniz.core.network.generated.api.FilApi
import app.diniz.core.network.generated.api.IdentiteApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.api.OeuvresApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import app.diniz.core.domain.RecoverAccount
import app.diniz.core.domain.ManageSecurity
import app.diniz.core.domain.ManageEmail

/** Assemblage des repositories et use cases : les features ne voient que le Domain. */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides fun accessTokens(store: KeystoreTokenStore): AccessTokenProvider = store
    @Provides fun sessionLost(): SessionLostListener = SessionLostListener { SessionEvents.signalSessionLost() }

    @Provides fun catalogueApi(retrofit: Retrofit): CatalogueApi = retrofit.create(CatalogueApi::class.java)
    @Provides fun filApi(retrofit: Retrofit): FilApi = retrofit.create(FilApi::class.java)
    @Provides fun auraApi(retrofit: Retrofit): AuraApi = retrofit.create(AuraApi::class.java)
    @Provides fun identiteApi(retrofit: Retrofit): IdentiteApi = retrofit.create(IdentiteApi::class.java)
    @Provides fun oeuvresApi(retrofit: Retrofit): OeuvresApi = retrofit.create(OeuvresApi::class.java)
    @Provides fun mediasApi(retrofit: Retrofit): MediasApi = retrofit.create(MediasApi::class.java)
    @Provides fun musiqueApi(retrofit: Retrofit): app.diniz.core.network.generated.api.MusiqueApi =
        retrofit.create(app.diniz.core.network.generated.api.MusiqueApi::class.java)
    @Provides fun sonsApi(retrofit: Retrofit): app.diniz.core.network.generated.api.SonsApi =
        retrofit.create(app.diniz.core.network.generated.api.SonsApi::class.java)
    @Provides fun mentionsApi(retrofit: Retrofit): app.diniz.core.network.generated.api.MentionsApi =
        retrofit.create(app.diniz.core.network.generated.api.MentionsApi::class.java)
    @Provides fun battlesApi(retrofit: Retrofit): BattlesApi = retrofit.create(BattlesApi::class.java)
    // Les routes `voice` des appels audio (:core:calls, version de dev) sont dans cette API du contrat.
    @Provides fun appelsApi(retrofit: Retrofit): AppelsApi = retrofit.create(AppelsApi::class.java)
    @Provides fun signauxApi(retrofit: Retrofit): SignauxApi = retrofit.create(SignauxApi::class.java)
    @Provides fun profilsApi(retrofit: Retrofit): ProfilsApi = retrofit.create(ProfilsApi::class.java)
    @Provides fun abonnementsApi(retrofit: Retrofit): AbonnementsApi = retrofit.create(AbonnementsApi::class.java)
    @Provides fun statistiquesApi(retrofit: Retrofit): StatistiquesApi = retrofit.create(StatistiquesApi::class.java)
    @Provides fun signalementsApi(retrofit: Retrofit): SignalementsApi = retrofit.create(SignalementsApi::class.java)
    @Provides fun compteApi(retrofit: Retrofit): CompteApi = retrofit.create(CompteApi::class.java)
    @Provides fun importApi(retrofit: Retrofit): ImportApi = retrofit.create(ImportApi::class.java)
    @Provides fun notificationsApi(retrofit: Retrofit): NotificationsApi = retrofit.create(NotificationsApi::class.java)
    @Provides fun moderationApi(retrofit: Retrofit): app.diniz.core.network.generated.api.ModerationApi =
        retrofit.create(app.diniz.core.network.generated.api.ModerationApi::class.java)
    @Provides fun messagerieApi(retrofit: Retrofit): app.diniz.core.network.generated.api.MessagerieApi =
        retrofit.create(app.diniz.core.network.generated.api.MessagerieApi::class.java)
    @Provides fun chatRepository(live: ChatRepositoryLive): app.diniz.core.domain.ChatRepository = live
    @Provides fun chatLive(live: ChatLiveConnection): app.diniz.core.domain.ChatLive = live
    @Provides fun manageChats(repository: app.diniz.core.domain.ChatRepository, live: app.diniz.core.domain.ChatLive) =
        app.diniz.core.domain.ManageChats(repository, live)

    @Provides fun catalogRepository(api: CatalogueApi): CatalogRepository = CatalogRepositoryLive(api)
    @Provides fun feedRepository(live: FeedRepositoryLive): FeedRepository = live
    @Provides fun relayRepository(live: FeedRepositoryLive): app.diniz.core.domain.RelayRepository = live
    @Provides fun auraRepository(live: AuraRepositoryLive): AuraRepository = live
    @Provides fun accountRepository(live: AccountRepositoryLive): AccountRepository = live
    @Provides fun workRepository(live: WorkRepositoryLive): WorkRepository = live
    @Provides fun battleRepository(live: BattleRepositoryLive): BattleRepository = live
    @Provides fun signalRepository(live: SignalRepositoryLive): SignalRepository = live
    @Provides fun creatorRepository(live: CreatorRepositoryLive): CreatorRepository = live
    @Provides fun followRepository(live: FollowRepositoryLive): FollowRepository = live
    @Provides fun statsRepository(live: StatsRepositoryLive): StatsRepository = live
    @Provides fun supportRepository(live: SupportRepositoryLive): SupportRepository = live
    @Provides fun protectionApi(retrofit: Retrofit): app.diniz.core.network.generated.api.ProtectionApi =
        retrofit.create(app.diniz.core.network.generated.api.ProtectionApi::class.java)
    @Provides fun legalApi(retrofit: Retrofit): app.diniz.core.network.generated.api.LegalApi =
        retrofit.create(app.diniz.core.network.generated.api.LegalApi::class.java)
    @Provides fun protectionRepository(live: ProtectionRepositoryLive): app.diniz.core.domain.ProtectionRepository = live
    @Provides fun manageWorkProtection(repository: app.diniz.core.domain.ProtectionRepository) =
        app.diniz.core.domain.ManageWorkProtection(repository)
    @Provides fun loadLegalText(repository: SupportRepository) = app.diniz.core.domain.LoadLegalText(repository)
    @Provides fun enregistrementsApi(retrofit: Retrofit): EnregistrementsApi = retrofit.create(EnregistrementsApi::class.java)
    @Provides fun saveRepository(live: SaveRepositoryLive): SaveRepository = live
    @Provides fun echoApi(retrofit: Retrofit): EchoApi = retrofit.create(EchoApi::class.java)
    @Provides fun brouillonsApi(retrofit: Retrofit): app.diniz.core.network.generated.api.BrouillonsApi =
        retrofit.create(app.diniz.core.network.generated.api.BrouillonsApi::class.java)
    @Provides fun publicationRepository(live: PublicationRepositoryLive): app.diniz.core.domain.PublicationRepository = live
    @Provides fun echoRepository(live: EchoRepositoryLive): EchoRepository = live
    @Provides fun importRepository(live: ImportRepositoryLive): ImportRepository = live
    @Provides fun notificationRepository(live: NotificationRepositoryLive): NotificationRepository = live

    @Provides fun loadOpenDomains(repository: CatalogRepository) = LoadOpenDomains(repository)
    @Provides fun loadFeedWorks(repository: FeedRepository) = LoadFeedWorks(repository)
    @Provides fun loadMyWorkAura(repository: AuraRepository) = LoadMyWorkAura(repository)
    @Provides fun giveAura(repository: AuraRepository) = GiveAura(repository)
    @Provides fun loadCurrentAccount(repository: AccountRepository) = LoadCurrentAccount(repository)
    @Provides fun manageMyProfile(repository: AccountRepository) = ManageMyProfile(repository)
    @Provides fun signUp(repository: AccountRepository) = SignUp(repository)
    @Provides fun logIn(repository: AccountRepository) = LogIn(repository)
    @Provides fun recoverAccount(repository: AccountRepository) = RecoverAccount(repository)
    @Provides fun manageSecurity(repository: AccountRepository) = ManageSecurity(repository)
    @Provides fun manageEmail(repository: AccountRepository) = ManageEmail(repository)
    @Provides fun checkHandle(repository: AccountRepository) = CheckHandle(repository)
    @Provides fun logOut(repository: AccountRepository) = LogOut(repository)
    @Provides fun changePassword(repository: AccountRepository) = ChangePassword(repository)
    @Provides fun publishWork(repository: WorkRepository) = PublishWork(repository)
    @Provides fun manageWork(repository: WorkRepository) = ManageWork(repository)
    @Provides fun loadCreatorAura(repository: AuraRepository) = LoadCreatorAura(repository)
    @Provides fun loadBattles(repository: BattleRepository) = LoadBattles(repository)
    @Provides fun loadBattle(repository: BattleRepository) = LoadBattle(repository)
    @Provides fun manageDuels(repository: BattleRepository) = ManageDuels(repository)
    @Provides fun respondToBattle(repository: BattleRepository) = RespondToBattle(repository)
    @Provides fun submitBattleEntry(repository: BattleRepository) = SubmitBattleEntry(repository)
    @Provides fun recordWorkView(repository: SignalRepository) = RecordWorkView(repository)
    @Provides fun flushWorkViews(repository: SignalRepository) = FlushWorkViews(repository)
    @Provides fun loadCreatorProfile(repository: CreatorRepository) = LoadCreatorProfile(repository)
    @Provides fun searchCreators(repository: CreatorRepository) = SearchCreators(repository)
    @Provides fun followCreator(repository: FollowRepository) = FollowCreator(repository)
    @Provides fun unfollowCreator(repository: FollowRepository) = UnfollowCreator(repository)
    @Provides fun loadFollowRequests(repository: FollowRepository) = LoadFollowRequests(repository)
    @Provides fun answerFollowRequest(repository: FollowRepository) = AnswerFollowRequest(repository)
    @Provides fun setProfilePrivacy(repository: FollowRepository) = SetProfilePrivacy(repository)
    @Provides fun loadMyStats(repository: StatsRepository) = LoadMyStats(repository)
    @Provides fun loadMyDonors(repository: StatsRepository) = LoadMyDonors(repository)
    @Provides fun loadMyWorkStats(repository: StatsRepository) = LoadMyWorkStats(repository)
    @Provides fun exportMyStats(repository: StatsRepository) = ExportMyStats(repository)
    @Provides fun sendReport(repository: SupportRepository) = SendReport(repository)
    @Provides fun loadMyReports(repository: SupportRepository) = LoadMyReports(repository)
    @Provides fun downloadMyArchive(repository: SupportRepository) = DownloadMyArchive(repository)
    @Provides fun deleteMyAccount(repository: SupportRepository) = DeleteMyAccount(repository)
    @Provides fun importInstagramArchive(repository: ImportRepository) = ImportInstagramArchive(repository)
    @Provides fun loadImportItems(repository: ImportRepository) = LoadImportItems(repository)
    @Provides fun publishImportItems(repository: ImportRepository) = PublishImportItems(repository)
    @Provides fun discardImportItem(repository: ImportRepository) = DiscardImportItem(repository)
    @Provides fun blockCreator(repository: FollowRepository) = BlockCreator(repository)
    @Provides fun muteCreator(repository: FollowRepository) = MuteCreator(repository)
    @Provides fun manageFollowing(repository: FollowRepository) = ManageFollowing(repository)
    @Provides fun manageFollowers(repository: FollowRepository) = ManageFollowers(repository)
    @Provides fun hideFromFeed(repository: FeedRepository) = HideFromFeed(repository)
    @Provides fun loadBlocked(repository: FollowRepository) = LoadBlocked(repository)
    @Provides fun setChallengePolicy(repository: AccountRepository) = SetChallengePolicy(repository)
    @Provides fun loadActivity(repository: NotificationRepository) = LoadActivity(repository)
    @Provides fun manageNotificationSettings(repository: NotificationRepository) = ManageNotificationSettings(repository)
}
