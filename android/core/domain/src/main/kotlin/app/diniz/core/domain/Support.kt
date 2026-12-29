package app.diniz.core.domain

import java.time.Instant

/** Ce qu'on signale : une œuvre, un compte, ou un problème de l'app. */
enum class ReportKind(val value: String) {
    WORK("work"), ACCOUNT("account"), PROBLEM("problem");

    /** Motifs proposés selon ce qu'on signale. */
    val reasons: List<ReportReason>
        get() = when (this) {
            WORK -> listOf(ReportReason.INAPPROPRIATE, ReportReason.RIGHTS, ReportReason.PRODUCT_PLACEMENT, ReportReason.HARASSMENT, ReportReason.SPAM, ReportReason.OTHER)
            ACCOUNT -> listOf(ReportReason.IMPERSONATION, ReportReason.PRODUCT_PLACEMENT, ReportReason.HARASSMENT, ReportReason.INAPPROPRIATE, ReportReason.SPAM, ReportReason.OTHER)
            PROBLEM -> listOf(ReportReason.BUG, ReportReason.OTHER)
        }
}

enum class ReportReason(val value: String, val label: String) {
    INAPPROPRIATE("inappropriate", tr("Contenu choquant ou illégal")),
    HARASSMENT("harassment", tr("Harcèlement ou haine")),
    RIGHTS("rights", tr("Œuvre volée (droits d'auteur)")),
    SPAM("spam", tr("Spam ou arnaque")),
    IMPERSONATION("impersonation", tr("Usurpation d'identité")),
    PRODUCT_PLACEMENT("product_placement", tr("Placement de produit ou contenu sponsorisé")),
    BUG("bug", tr("Quelque chose ne marche pas")),
    OTHER("other", tr("Autre")),
}

/** Un signalement envoyé, tel que son auteur le retrouve dans « Mes signalements ». */
data class Report(
    val id: String,
    val kind: ReportKind,
    val targetLabel: String,
    val reason: ReportReason,
    val isReviewed: Boolean,
    val createdAt: Instant,
)

/** Signalements, archive de ses données et suppression du compte. */
interface SupportRepository {
    /** `target` : id de l'œuvre ou identifiant du compte ; vide pour un problème. */
    suspend fun report(kind: ReportKind, target: String, reason: ReportReason, details: String): Report
    suspend fun myReports(): List<Report>
    /** Zip de toutes ses données ; renvoie son chemin. */
    suspend fun downloadArchive(): String
    /** Renvoie la date d'effacement définitif (sauf reconnexion d'ici là). */
    suspend fun requestDeletion(confirmHandle: String): Instant
    /** Un texte légal, dans la langue de l'app quand le serveur l'a. */
    suspend fun legalText(page: LegalPage): LegalText
}

/** Les textes légaux de DINIZ, lus sur le serveur (Paramètres › Mentions légales). */
enum class LegalPage(val value: String) {
    MENTIONS("mentions"), CONDITIONS("conditions"), CONFIDENTIALITE("confidentialite"), VENTE("vente");

    val title: String
        get() = when (this) {
            MENTIONS -> tr("Mentions légales")
            CONDITIONS -> tr("Conditions d'utilisation")
            CONFIDENTIALITE -> tr("Politique de confidentialité")
            VENTE -> tr("Conditions de vente")
        }
}

/** Un texte légal : son titre et son texte en Markdown (titres, listes, gras). */
data class LegalText(val page: LegalPage, val title: String, val markdown: String)

class LoadLegalText(private val repository: SupportRepository) {
    suspend operator fun invoke(page: LegalPage): LegalText = repository.legalText(page)
}

class SendReport(private val repository: SupportRepository) {
    suspend operator fun invoke(kind: ReportKind, target: String, reason: ReportReason, details: String): Report =
        repository.report(kind, target, reason, details)
}

class LoadMyReports(private val repository: SupportRepository) {
    suspend operator fun invoke(): List<Report> = repository.myReports()
}

class DownloadMyArchive(private val repository: SupportRepository) {
    suspend operator fun invoke(): String = repository.downloadArchive()
}

class DeleteMyAccount(private val repository: SupportRepository) {
    suspend operator fun invoke(confirmHandle: String): Instant = repository.requestDeletion(confirmHandle)
}
