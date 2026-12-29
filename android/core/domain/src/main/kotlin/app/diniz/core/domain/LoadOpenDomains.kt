package app.diniz.core.domain

/** Charge les domaines ouverts, dans l'ordre décidé par le serveur. */
class LoadOpenDomains(private val repository: CatalogRepository) {
    suspend operator fun invoke(): List<ArtDomain> = repository.openDomains()
}
