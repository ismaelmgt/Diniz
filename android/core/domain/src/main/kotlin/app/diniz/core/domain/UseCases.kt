package app.diniz.core.domain

/** Charge un fil du Général : Pour toi, Abonnements ou Récent (le même pour tous). */
class LoadFeedWorks(private val repository: FeedRepository) {
    suspend operator fun invoke(mode: FeedMode, limit: Int = 30): List<Work> = when (mode) {
        FeedMode.POUR_TOI -> repository.forYouWorks(limit)
        FeedMode.ABONNEMENTS -> repository.followingWorks(limit)
        FeedMode.RECENT -> repository.recentWorks(limit)
    }
}

/** « Pas pour moi » : écarter une œuvre de mes fils, ou l'y remettre. */
class HideFromFeed(private val repository: FeedRepository) {
    suspend operator fun invoke(workId: String) = repository.hide(workId)
    suspend fun undo(workId: String) = repository.unhide(workId)
}

/** Mon don sur une œuvre (au plus 5 points, dans un seul sens). */
class LoadMyWorkAura(private val repository: AuraRepository) {
    suspend operator fun invoke(workId: String): MyWorkAura = repository.mine(workId)
}

/** Règle mon don sur une œuvre : −5 à +5, 0 le reprend. Les règles (plafond, pondération) sont appliquées par le serveur. */
class GiveAura(private val repository: AuraRepository) {
    suspend operator fun invoke(workId: String, points: Int, watchedRatio: Double): AuraGiftResult =
        repository.setMine(workId, points, watchedRatio)
}

class LoadCurrentAccount(private val repository: AccountRepository) {
    suspend operator fun invoke(): Account? = repository.currentAccount()
}

class SignUp(private val repository: AccountRepository) {
    suspend operator fun invoke(
        handle: String, displayName: String, password: String, email: String = "", emailCode: String = "",
    ): SignedUp = repository.signUp(handle, displayName, password, email, emailCode)
}

/** L'adresse e-mail du compte : la vérifier à l'inscription, l'ajouter ou la changer, retrouver son compte avec elle. */
class ManageEmail(private val repository: AccountRepository) {
    suspend fun sendSignupCode(email: String) = repository.sendSignupEmailCode(email)
    suspend fun sendChangeCode(email: String) = repository.sendEmailChangeCode(email)
    suspend fun confirm(code: String) = repository.confirmEmail(code)
    suspend fun sendRecoveryCode(handle: String) = repository.sendRecoveryEmailCode(handle)
    suspend fun recover(handle: String, code: String, newPassword: String): Account =
        repository.recoverByEmail(handle, code, newPassword)
}

/** Mot de passe oublié : se reconnecter avec un code de secours et un nouveau mot de passe. */
class RecoverAccount(private val repository: AccountRepository) {
    suspend operator fun invoke(handle: String, code: String, newPassword: String): Account =
        repository.recover(handle, code, newPassword)
}

/** Sécurité du compte : les appareils connectés, les codes de secours. */
class ManageSecurity(private val repository: AccountRepository) {
    suspend fun sessions(): List<DeviceSession> = repository.sessions()
    suspend fun endSession(id: String) = repository.endSession(id)
    suspend fun newRecoveryCodes(): List<String> = repository.newRecoveryCodes()
}

class LogIn(private val repository: AccountRepository) {
    suspend operator fun invoke(handle: String, password: String): Account = repository.logIn(handle, password)
}

class LogOut(private val repository: AccountRepository) {
    suspend operator fun invoke() = repository.logOut()
}

class ChangePassword(private val repository: AccountRepository) {
    suspend operator fun invoke(current: String, new: String) = repository.changePassword(current, new)
}

class PublishWork(private val repository: WorkRepository) {
    suspend operator fun invoke(domain: ArtDomain?, title: String, media: List<MediaUpload>, credits: List<CreditDraft> = emptyList()) =
        repository.publish(domain, title, media, credits)
}

/** Gestion d'une œuvre : la modifier ou la supprimer (créateur), voir ses donateurs, retirer son don. */
class ManageWork(private val repository: WorkRepository) {
    suspend fun update(workId: String, text: String, credits: List<CreditDraft>, altText: String? = null) =
        repository.update(workId, text, credits, altText)
    suspend fun delete(workId: String) = repository.delete(workId)
    suspend fun setSalon(workId: String, domain: ArtDomain?) = repository.setSalon(workId, domain)
    suspend fun donors(workId: String) = repository.donors(workId)
    suspend fun remixes(workId: String) = repository.remixes(workId)
    suspend fun setRemixOpen(workId: String, open: Boolean) = repository.setRemixOpen(workId, open)
}

/** Aura d'un créateur, domaine par domaine. */
class LoadCreatorAura(private val repository: AuraRepository) {
    suspend operator fun invoke(accountId: String): List<DomainAura> = repository.creatorAura(accountId)
}

/** Personnaliser mon profil : photo, nom, présentation, pronoms, liens ; épingler des œuvres. */
class ManageMyProfile(private val repository: AccountRepository) {
    suspend fun update(draft: ProfileDraft) = repository.updateProfile(draft)
    suspend fun pin(workIds: List<String>) = repository.setPinned(workIds)
    suspend fun pin(workIds: List<String>, tab: ProfilePinTab) = repository.setTabPins(tab, workIds)
}

class SetChallengePolicy(private val repository: AccountRepository) {
    suspend operator fun invoke(policy: ChallengePolicy) = repository.setChallengePolicy(policy)
}
