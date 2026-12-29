package app.diniz.core.domain

/** Accès aux domaines ouverts. Implémenté par core:data, injecté par l'app. */
interface CatalogRepository {
    suspend fun openDomains(): List<ArtDomain>
}
