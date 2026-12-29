package app.diniz.core.data

import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.FileCheck
import app.diniz.core.domain.ProtectedWork
import app.diniz.core.domain.ProtectionRepository
import app.diniz.core.domain.WorkProtection
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.api.ProtectionApi
import app.diniz.core.network.generated.model.ProtectedWorkOut
import app.diniz.core.network.generated.model.ProtectionOut
import app.diniz.core.network.generated.model.ProtectionSettingIn
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import retrofit2.Response

/** Protection des œuvres : `/v1/protection` (réglage, rattrapage, liste, vérification d'un fichier). */
class ProtectionRepositoryLive @Inject constructor(private val api: ProtectionApi) : ProtectionRepository {
    override suspend fun protection() = mapFailures { api.getWorkProtection().value().toProtection() }

    override suspend fun setProtection(enabled: Boolean) =
        mapFailures { api.setWorkProtection(ProtectionSettingIn(enabled = enabled)).value().toProtection() }

    override suspend fun protectPublishedWorks() = mapFailures { api.protectPublishedWorks().value().toProtection() }

    override suspend fun protectedWorks() = mapFailures { api.listProtectedWorks().value().works.map { it.toProtectedWork() } }

    override suspend fun checkFile(sha256: String) = mapFailures {
        val out = api.checkProtectedFile(sha256).value()
        FileCheck(
            sha256 = out.sha256, isRegistered = out.registered, registeredAt = instantOrNull(out.registeredAt),
            isMine = out.mine, contentId = out.contentId, title = out.title,
            creatorHandle = out.creatorHandle, creatorName = out.creatorName,
        )
    }

    private fun <T> Response<T>.value(): T = when (code()) {
        200 -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 422 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Refusé."))
        else -> throw DinizFailure.Unavailable
    }

    private fun ProtectionOut.toProtection() = WorkProtection(
        isAvailable = available, isEnabled = enabled, registered = registered, pending = pending, unprotected = unprotected,
    )

    private fun ProtectedWorkOut.toProtectedWork() = ProtectedWork(
        contentId = contentId,
        title = title,
        state = ProtectedWork.State.of(state.value),
        registeredAt = instantOrNull(registeredAt),
        fingerprints = files.map { it.sha256 },
    )

    /** Dates du serveur, avec ou sans décalage horaire ; vide : aucune. */
    private fun instantOrNull(text: String): Instant? = text.takeIf { it.isNotEmpty() }?.let {
        runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() ?: runCatching { Instant.parse(it) }.getOrNull()
    }
}
