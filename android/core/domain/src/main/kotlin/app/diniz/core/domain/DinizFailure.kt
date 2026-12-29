package app.diniz.core.domain

/** Échec d'une action, avec ce que l'interface peut en dire. */
sealed class DinizFailure(message: String) : Exception(message) {
    /** Il faut un compte pour cette action. */
    data object NotSignedIn : DinizFailure(tr("Connexion requise")) {
        private fun readResolve(): Any = NotSignedIn
    }

    /** Le serveur refuse l'action et explique pourquoi (règle d'aura, identifiant déjà pris…). */
    class Rejected(val reason: String) : DinizFailure(reason)

    /** Serveur injoignable ou réponse inattendue. */
    data object Unavailable : DinizFailure(tr("Serveur injoignable")) {
        private fun readResolve(): Any = Unavailable
    }
}
