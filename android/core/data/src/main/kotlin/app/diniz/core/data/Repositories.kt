package app.diniz.core.data

import app.diniz.core.domain.ProfileDraft
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.model.PinsIn
import app.diniz.core.network.generated.model.ProfileUpdateIn
import app.diniz.core.network.generated.api.ProfilsApi
import app.diniz.core.network.generated.model.SalonIn
import app.diniz.core.network.generated.model.DonorLine
import app.diniz.core.network.generated.model.CreditIn
import app.diniz.core.network.generated.model.ContentUpdate
import app.diniz.core.domain.WorkDonors
import app.diniz.core.domain.WorkDonor
import app.diniz.core.domain.WorkCredit
import app.diniz.core.domain.CreditDraft
import app.diniz.core.data.session.KeystoreTokenStore
import app.diniz.core.domain.Account
import app.diniz.core.domain.AccountRepository
import app.diniz.core.domain.ProfilePinTab
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.MyWorkAura
import app.diniz.core.domain.AuraGiftResult
import app.diniz.core.domain.AuraRepository
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DomainAura
import app.diniz.core.domain.ChallengePolicy
import app.diniz.core.domain.FeedRepository
import app.diniz.core.domain.HandleCheck
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkRepository
import app.diniz.core.network.generated.api.AuraApi
import app.diniz.core.network.generated.api.FilApi
import app.diniz.core.network.generated.api.IdentiteApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.api.OeuvresApi
import app.diniz.core.network.generated.model.AccountCreate
import app.diniz.core.network.generated.model.LoginIn
import app.diniz.core.network.generated.model.PasswordChangeIn
import app.diniz.core.network.generated.model.ContentCreate
import app.diniz.core.network.generated.model.SetAuraIn
import javax.inject.Inject
import okhttp3.MediaType.Companion.toMediaType
import app.diniz.core.network.generated.model.ChallengePolicy as GeneratedChallengePolicy
import app.diniz.core.network.generated.model.ChallengePolicyIn
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import app.diniz.core.network.generated.model.RecoverIn
import app.diniz.core.network.generated.model.EmailCodeIn
import app.diniz.core.network.generated.model.EmailIn
import app.diniz.core.network.generated.model.EmailRecoverIn
import app.diniz.core.network.generated.model.EmailRecoveryRequestIn
import app.diniz.core.domain.SignedUp
import app.diniz.core.domain.DeviceSession
import java.time.Instant

class FeedRepositoryLive @Inject constructor(private val api: FilApi) : FeedRepository, app.diniz.core.domain.RelayRepository {
    override suspend fun relayedIds(): List<String> = mapFailures {
        val response = api.listMyRelays()
        if (response.code() == 401) throw DinizFailure.NotSignedIn
        response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
    }

    override suspend fun relay(workId: String) = mapFailures {
        val response = api.relayWork(workId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw response.errorMessage()?.let { DinizFailure.Rejected(it) } ?: DinizFailure.Unavailable
            429 -> throw DinizFailure.Rejected(tr("Doucement : réessaie dans quelques minutes."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun unrelay(workId: String) = mapFailures {
        val response = api.unrelayWork(workId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun recentWorks(limit: Int): List<Work> = mapFailures {
        val response = api.getRecentFeed(limit = limit)
        response.body()?.takeIf { response.isSuccessful }?.map { it.toWork() } ?: throw DinizFailure.Unavailable
    }

    override suspend fun forYouWorks(limit: Int): List<Work> = mapFailures {
        val response = api.getForYouFeed(limit = limit)
        if (response.code() == 401) throw DinizFailure.NotSignedIn
        response.body()?.takeIf { response.isSuccessful }?.map { it.toWork() } ?: throw DinizFailure.Unavailable
    }

    override suspend fun followingWorks(limit: Int): List<Work> = mapFailures {
        val response = api.getFollowingFeed(limit = limit)
        if (response.code() == 401) throw DinizFailure.NotSignedIn
        response.body()?.takeIf { response.isSuccessful }?.map { it.toWork() } ?: throw DinizFailure.Unavailable
    }

    override suspend fun hide(workId: String) = mapFailures {
        val response = api.hideFromFeed(workId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404 -> throw DinizFailure.Rejected(tr("Cette œuvre n'existe plus."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun unhide(workId: String) = mapFailures {
        val response = api.unhideFromFeed(workId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }
}

class AuraRepositoryLive @Inject constructor(private val api: AuraApi) : AuraRepository {
    override suspend fun mine(workId: String): MyWorkAura = mapFailures {
        val response = api.getMyWorkAura(workId)
        when {
            response.code() == 401 -> throw DinizFailure.NotSignedIn
            response.isSuccessful -> response.body()?.toMine() ?: throw DinizFailure.Unavailable
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun setMine(workId: String, points: Int, watchedRatio: Double): AuraGiftResult = mapFailures {
        val response = api.setMyWorkAura(workId, SetAuraIn(points = points, watchedRatio = watchedRatio))
        when (response.code()) {
            200 -> response.body()?.let { AuraGiftResult(it.content.toWorkAura(), it.mine.toMine()) }
                ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Aura refusée."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun creatorAura(accountId: String): List<DomainAura> = mapFailures {
        val response = api.getCreatorAura(accountId)
        val body = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        body.domains.map { it.toDomainAura() }
    }
}

class AccountRepositoryLive @Inject constructor(
    private val api: IdentiteApi,
    private val tokens: KeystoreTokenStore,
    private val profiles: ProfilsApi,
    private val media: MediasApi,
) : AccountRepository {
    override suspend fun currentAccount(): Account? {
        if (tokens.token() == null) return null
        return mapFailures {
            val response = api.getMe()
            when {
                response.code() == 401 -> {
                    tokens.clear() // jeton révoqué (mot de passe changé ailleurs, déconnexion) : on repart propre
                    null
                }
                response.isSuccessful -> response.body()?.toAccount()
                else -> throw DinizFailure.Unavailable
            }
        }
    }

    override suspend fun signUp(
        handle: String, displayName: String, password: String, email: String, emailCode: String,
    ): SignedUp = mapFailures {
        val body = AccountCreate(displayName = displayName, handle = handle, password = password, email = email, emailCode = emailCode)
        val response = api.createAccount(body)
        when (response.code()) {
            201 -> response.body()?.let { created ->
                tokens.save(created.accessToken)
                SignedUp(created.account.toAccount(), created.recoveryCodes.orEmpty())
            } ?: throw DinizFailure.Unavailable
            409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Identifiant déjà pris."))
            403, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            422 -> throw DinizFailure.Rejected(
                tr("Identifiant : 3 à 30 caractères (a-z, 0-9, _ et .). Mot de passe : 10 caractères au moins."),
            )
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun checkHandle(handle: String): HandleCheck = mapFailures {
        val response = api.checkHandle(handle)
        val body = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        HandleCheck(body.handle, body.valid, body.available, body.displayName, body.refusal.orEmpty())
    }

    override suspend fun logIn(handle: String, password: String): Account = mapFailures {
        val response = api.login(LoginIn(handle = handle, password = password))
        when (response.code()) {
            201 -> response.body()?.let { session ->
                tokens.save(session.accessToken)
                session.account.toAccount()
            } ?: throw DinizFailure.Unavailable
            401, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Identifiant ou mot de passe incorrect."))
            422 -> throw DinizFailure.Rejected(tr("Renseigne ton identifiant et ton mot de passe."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun logOut() {
        runCatching { api.logout() } // même hors ligne, l'appareil oublie le jeton
        tokens.clear()
    }

    override suspend fun changePassword(current: String, new: String) = mapFailures {
        val response = api.changePassword(PasswordChangeIn(newPassword = new, currentPassword = current))
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Mot de passe actuel incorrect."))
            422 -> throw DinizFailure.Rejected(tr("Le nouveau mot de passe doit faire 10 caractères au moins."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun recover(handle: String, code: String, newPassword: String): Account = mapFailures {
        val response = api.recoverAccount(RecoverIn(code = code, handle = handle, newPassword = newPassword))
        when (response.code()) {
            201 -> response.body()?.let { session ->
                tokens.save(session.accessToken)
                session.account.toAccount()
            } ?: throw DinizFailure.Unavailable
            401, 403, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Identifiant ou code de secours incorrect."))
            422 -> throw DinizFailure.Rejected(tr("Vérifie le code de secours et le nouveau mot de passe (10 caractères au moins)."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun sendSignupEmailCode(email: String) = mapFailures {
        val response = api.sendSignupEmailCode(EmailIn(email = email))
        when (response.code()) {
            204 -> Unit
            403, 409, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            422 -> throw DinizFailure.Rejected(tr("Cette adresse e-mail n'a pas l'air valide."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun sendEmailChangeCode(email: String) = mapFailures {
        val response = api.sendEmailChangeCode(EmailIn(email = email))
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 409, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            422 -> throw DinizFailure.Rejected(tr("Cette adresse e-mail n'a pas l'air valide."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun confirmEmail(code: String) = mapFailures {
        val response = api.confirmEmail(EmailCodeIn(code = code))
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun sendRecoveryEmailCode(handle: String) = mapFailures {
        val response = api.sendRecoveryEmailCode(EmailRecoveryRequestIn(handle = handle))
        when (response.code()) {
            204 -> Unit
            403, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun recoverByEmail(handle: String, code: String, newPassword: String): Account = mapFailures {
        val response = api.recoverAccountByEmail(EmailRecoverIn(code = code, handle = handle, newPassword = newPassword))
        when (response.code()) {
            201 -> response.body()?.let { session ->
                tokens.save(session.accessToken)
                session.account.toAccount()
            } ?: throw DinizFailure.Unavailable
            401, 403, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Trop d'essais. Réessaie plus tard."))
            422 -> throw DinizFailure.Rejected(
                tr("Vérifie le code reçu par e-mail et le nouveau mot de passe (10 caractères au moins)."),
            )
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun newRecoveryCodes(): List<String> = mapFailures {
        val response = api.newRecoveryCodes()
        when (response.code()) {
            200 -> response.body()?.codes ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun sessions(): List<DeviceSession> = mapFailures {
        val response = api.listSessions()
        when (response.code()) {
            200 -> response.body()?.map {
                DeviceSession(it.id, it.device, Instant.parse(it.createdAt), Instant.parse(it.lastUsedAt), it.current)
            } ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun endSession(id: String) = mapFailures {
        val response = api.endSession(id)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Cet appareil n'est plus connecté."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun setChallengePolicy(policy: ChallengePolicy) = mapFailures {
        val value = GeneratedChallengePolicy.entries.first { it.name == policy.name }
        when (api.setChallengePolicy(ChallengePolicyIn(value)).code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun updateProfile(draft: ProfileDraft) = mapFailures {
        // La nouvelle photo est d'abord envoyée comme n'importe quel média ; le serveur en tire un carré de 400 px.
        val photoId = draft.photo?.let { uploadMedia(media, it) } ?: ""
        val body = ProfileUpdateIn(
            displayName = draft.displayName, avatarMediaId = photoId, bio = draft.bio, links = draft.links,
            pronouns = draft.pronouns, removeAvatar = draft.removesPhoto,
        )
        val response = profiles.updateMyProfile(body)
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404, 415 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Ton profil n'a pas pu être enregistré."))
            422 -> throw DinizFailure.Rejected(tr("Vérifie ton profil : un nom, 150 signes au plus, 3 liens au plus."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun setPinned(workIds: List<String>) = mapFailures {
        val response = profiles.setMyPins(PinsIn(workIds))
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("L'œuvre n'a pas pu être épinglée."))
            422 -> throw DinizFailure.Rejected(tr("3 œuvres épinglées au plus."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun setTabPins(tab: ProfilePinTab, workIds: List<String>) = mapFailures {
        val response = profiles.setMyTabPins(tab.value, PinsIn(workIds))
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("L'épingle n'a pas pu être posée."))
            422 -> throw DinizFailure.Rejected(tr("3 épingles au plus par onglet."))
            else -> throw DinizFailure.Unavailable
        }
    }
}

class WorkRepositoryLive @Inject constructor(
    private val api: OeuvresApi,
    private val media: MediasApi,
    private val auraApi: AuraApi,
) : WorkRepository {
    override suspend fun publish(domain: ArtDomain?, title: String, media: List<MediaUpload>, credits: List<CreditDraft>) = mapFailures {
        val ids = media.filterNot { it.isSound }.map { uploadMedia(this.media, it) }
        val soundId = media.firstOrNull { it.isSound }?.let { uploadMedia(this.media, it) } ?: ""
        val first = ids.firstOrNull() ?: throw DinizFailure.Rejected(tr("Choisis au moins une photo ou une vidéo."))
        val response = api.publishContent(
            ContentCreate(
                domain = domain.toSalonValue(), mediaId = first, title = title, extraMediaIds = ids.drop(1), soundMediaId = soundId,
                credits = credits.map { CreditIn(it.handle, it.role) },
                altText = media.firstOrNull { !it.isSound }?.altText?.trim().orEmpty(),
            ),
        )
        when (response.code()) {
            201 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Une personne créditée est introuvable."))
            422 -> throw DinizFailure.Rejected(tr("Le texte fait 2 200 caractères au plus."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun update(workId: String, text: String, credits: List<CreditDraft>, altText: String?): List<WorkCredit> = mapFailures {
        val response = api.updateContent(
            workId, ContentUpdate(credits = credits.map { CreditIn(it.handle, it.role) }, altText = altText, title = text),
        )
        when (response.code()) {
            200 -> response.body()?.credits?.map { WorkCredit(it.handle, it.displayName, it.role) } ?: emptyList()
            401 -> throw DinizFailure.NotSignedIn
            // L'examen refuse un texte (la description comprise) : son message, tel quel.
            403 -> throw response.errorMessage()?.let { DinizFailure.Rejected(it) } ?: DinizFailure.Unavailable
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Œuvre ou identifiant introuvable."))
            422 -> throw DinizFailure.Rejected(tr("Vérifie le texte (2 200 caractères au plus) et les crédits."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun setSalon(workId: String, domain: ArtDomain?) = mapFailures {
        val response = api.setContentSalon(workId, SalonIn(domain = domain.toSalonValue()))
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404, 409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Changement impossible."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun delete(workId: String) = mapFailures {
        val response = api.deleteContent(workId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404, 409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Suppression impossible."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun donors(workId: String): WorkDonors = mapFailures {
        val response = auraApi.listWorkDonors(workId)
        val body = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        val line = { l: DonorLine -> WorkDonor(l.handle, l.displayName, l.points, mediaUrl(l.avatarUrl)) }
        WorkDonors(body.gave.map(line), body.took.map(line), body.myPoints)
    }

    override suspend fun remixes(workId: String): List<app.diniz.core.domain.RemixLine> = mapFailures {
        val response = api.listContentRemixes(workId)
        val body = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        body.map {
            app.diniz.core.domain.RemixLine(
                id = it.contentId, title = it.title, thumbnailUrl = mediaUrl(it.thumbnailUrl),
                handle = it.handle, name = it.displayName,
                createdAt = runCatching { Instant.parse(it.createdAt) }.getOrNull()
                    ?: runCatching { java.time.OffsetDateTime.parse(it.createdAt).toInstant() }.getOrNull(),
            )
        }
    }

    override suspend fun setRemixOpen(workId: String, open: Boolean) = mapFailures {
        val response = api.setContentRemixOpen(workId, app.diniz.core.network.generated.model.RemixOpenIn(open = open))
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw response.errorMessage()?.let { DinizFailure.Rejected(it) } ?: DinizFailure.Unavailable
            else -> throw DinizFailure.Unavailable
        }
    }

}

/** Envoie un fichier et renvoie l'identifiant du média (partagé par la publication et les battles). */
internal suspend fun uploadMedia(api: MediasApi, upload: MediaUpload): String {
    val part = MultipartBody.Part.createFormData(
        "file",
        upload.filename,
        upload.bytes.toRequestBody(upload.mimeType.toMediaType()),
    )
    val response = api.uploadMedia(part)
    return when (response.code()) {
        201 -> response.body()?.id ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        413, 415 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Ce fichier ne peut pas être publié."))
        else -> throw DinizFailure.Unavailable
    }
}
