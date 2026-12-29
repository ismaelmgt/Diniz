package app.diniz.feature.battles

import app.diniz.core.designsystem.component.remainingLabel
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleScope
import app.diniz.core.domain.BattleStatus

internal val BattleScope.label: String
    get() = when (this) {
        BattleScope.ACTIVE -> tr("En cours")
        BattleScope.INVITATIONS -> tr("Invitations")
        BattleScope.RESULTS -> tr("Résultats")
        BattleScope.MINE -> tr("Les miennes")
    }

internal val BattleScope.emptyMessage: String
    get() = when (this) {
        BattleScope.ACTIVE -> tr("Aucune battle en cours")
        BattleScope.INVITATIONS -> tr("Aucun défi en attente")
        BattleScope.RESULTS -> tr("Aucune battle clôturée")
        BattleScope.MINE -> tr("Tu n'as encore participé à aucune battle")
    }

/** « 1 créateur · 3 œuvres ». */
internal val Battle.countsLine: String
    get() {
        val creators = trPlural("%1\$d créateurs", "%1\$d créateur", participantsCount)
        val works = trPlural("%1\$d œuvres", "%1\$d œuvre", entriesCount)
        return "$creators · $works"
    }

/** Ligne d'état : temps restant, attente des réponses ou clôture. */
internal val Battle.statusLine: String
    get() = when (status) {
        BattleStatus.PENDING -> tr("En attente des réponses")
        BattleStatus.ACTIVE -> tr("Se termine dans %1\$s", remainingLabel(endsAt).lowercase())
        BattleStatus.CLOSED -> tr("Clôturée")
        BattleStatus.CANCELLED -> tr("Annulée")
    }
