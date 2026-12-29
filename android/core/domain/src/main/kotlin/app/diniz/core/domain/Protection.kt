package app.diniz.core.domain

import java.time.Instant

// WorkProtection et ProtectedWork sont dans Creation.kt (partagés avec « Diffuser » et « En ligne »).

/** « Vérifier un fichier » : à qui il appartient, et depuis quand il est inscrit. */
data class FileCheck(
    val sha256: String,
    val isRegistered: Boolean,
    val registeredAt: Instant?,
    val isMine: Boolean,
    /** L'œuvre, si elle est visible ; vide sinon. */
    val contentId: String,
    val title: String,
    val creatorHandle: String,
    val creatorName: String,
)

/** Paramètres › Protection des œuvres : le réglage, le rattrapage, la liste et la vérification d'un fichier. */
interface ProtectionRepository {
    suspend fun protection(): WorkProtection
    suspend fun setProtection(enabled: Boolean): WorkProtection
    /** « Protéger aussi mes œuvres déjà en ligne ». */
    suspend fun protectPublishedWorks(): WorkProtection
    suspend fun protectedWorks(): List<ProtectedWork>
    /** Seule l'empreinte SHA-256 (64 caractères hexadécimaux) part au serveur, jamais le fichier. */
    suspend fun checkFile(sha256: String): FileCheck
}

class ManageWorkProtection(private val repository: ProtectionRepository) {
    suspend fun protection(): WorkProtection = repository.protection()
    suspend fun setEnabled(enabled: Boolean): WorkProtection = repository.setProtection(enabled)
    suspend fun protectPublished(): WorkProtection = repository.protectPublishedWorks()
    suspend fun works(): List<ProtectedWork> = repository.protectedWorks()
    suspend fun checkFile(sha256: String): FileCheck = repository.checkFile(sha256)
}
