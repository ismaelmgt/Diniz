package app.diniz.core.domain

import java.time.Instant

/**
 * La forme « Un texte » : un poème, une page, mis en forme. Il reste un vrai texte (lisible par tous, cherchable,
 * traduisible) ; le serveur n'en fait qu'une couverture pour les vignettes.
 */
data class TextPage(
    val layout: Layout = Layout.PAGE,
    /** La couleur du papier, 0xRRGGBB, parmi [PAPERS]. */
    val paper: Long = PAPERS[0],
    val heading: String = "",
    val body: String = "",
) {
    enum class Layout(val key: String) {
        PAGE("page"), TITRE("titre"), CITATION("citation"), MANUSCRIT("manuscrit");

        companion object {
            fun of(key: String?) = entries.firstOrNull { it.key == key } ?: PAGE
        }
    }

    val isWritten: Boolean get() = heading.isNotBlank() || body.isNotBlank()

    /** Un papier clair : l'encre est sombre ; sinon, elle est claire. */
    val isLightPaper: Boolean
        get() {
            val r = (paper shr 16) and 0xFF
            val g = (paper shr 8) and 0xFF
            val b = paper and 0xFF
            return 0.299 * r + 0.587 * g + 0.114 * b > 150
        }

    /** « #F2EEE6 » : ce que le serveur attend. */
    val paperHex: String get() = "#%06X".format(paper)

    companion object {
        /** Les six papiers de DINIZ : ivoire, encre, nuit, bordeaux, olive, kraft. */
        val PAPERS: List<Long> = listOf(0xF2EEE6, 0x0A0A0B, 0x1E2A44, 0x6B2E2E, 0x2F3B2A, 0xE8D9C0)
        const val BODY_LIMIT = 3000
        const val HEADING_LIMIT = 120

        fun paper(hex: String?): Long = hex?.trim()?.removePrefix("#")?.toLongOrNull(16) ?: PAPERS[0]
    }
}

/** Paramètres › Protection des œuvres : chaque publication inscrite dans KHIS Rights dès qu'elle paraît. */
data class WorkProtection(
    /** Le registre KHIS Rights est réglé sur le serveur. */
    val isAvailable: Boolean,
    val isEnabled: Boolean,
    val registered: Int,
    val pending: Int,
    /** Mes œuvres déjà en ligne, jamais inscrites. */
    val unprotected: Int,
)

/** Une de mes œuvres et sa protection : l'empreinte de chacun de ses fichiers, la date de l'inscription. */
data class ProtectedWork(
    val contentId: String,
    val title: String,
    val state: State,
    val registeredAt: Instant?,
    val fingerprints: List<String>,
) {
    enum class State(val key: String) {
        REGISTERED("registered"), PENDING("pending"), OFF("off");

        companion object {
            fun of(key: String?) = entries.firstOrNull { it.key == key } ?: PENDING
        }
    }
}
