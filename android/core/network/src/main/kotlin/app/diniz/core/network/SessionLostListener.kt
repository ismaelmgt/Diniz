package app.diniz.core.network

/**
 * Prévenu quand le serveur ne reconnaît plus le jeton d'une requête (401) : compte supprimé depuis un autre téléphone,
 * base remise à zéro, déconnexion à distance, inactivité. L'app oublie alors le jeton et revient à l'accueil.
 */
fun interface SessionLostListener {
    fun onSessionLost()
}
