package app.diniz.core.domain

/** Mode du fil Général. RECENT est le fil chronologique non personnalisé (exigence DSA). */
enum class FeedMode {
    POUR_TOI,
    ABONNEMENTS,
    RECENT,
}
