package app.diniz.core.network

/** Fournit le jeton d'accès courant. Implémenté par core:data (stockage chiffré). */
fun interface AccessTokenProvider {
    fun token(): String?
}
