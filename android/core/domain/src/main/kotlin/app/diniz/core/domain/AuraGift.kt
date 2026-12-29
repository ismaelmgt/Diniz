package app.diniz.core.domain

import kotlin.math.abs

/**
 * Mon don sur une œuvre : au plus [cap] points, dans un seul sens (+ ou −), pour toujours.
 * Je peux le reprendre à tout moment, ce qui libère la place. [points] est signé (0 si je n'ai rien donné).
 * [isOwn] : mon œuvre (même anonyme en battle) ; je ne peux pas lui donner d'aura, le bouton est éteint.
 * [isDuel] : mon vote dans un duel ; 5 points se partagent entre les deux œuvres, rien ne se retire à aucune.
 */
data class MyWorkAura(val points: Int, val cap: Int, val isOwn: Boolean = false, val isDuel: Boolean = false) {
    /** Le plus bas que je peux régler : −[cap], ou 0 dans un duel (un retrait fait ailleurs, déjà là, peut y rester). */
    val floor: Int get() = if (isDuel) minOf(0, points) else -cap

    /** Ce qu'il reste à donner sur cette œuvre. */
    val room: Int get() = (cap - abs(points)).coerceAtLeast(0)
}

/** Résultat d'un don : nouvelle aura de l'œuvre et mon don sur elle. */
data class AuraGiftResult(val aura: WorkAura, val mine: MyWorkAura)
