package app.diniz.core.domain

/** Aura d'un créateur dans un domaine : chiffre, palier (1 à 6), pairs / public, tendance de la semaine. */
data class DomainAura(
    val domain: ArtDomain,
    val score: Int,
    val palier: Int,
    val peers: String,
    val publicLevel: String,
    /** `null` tant qu'il n'y a pas une semaine d'historique. */
    val trendPercent: Double?,
)
