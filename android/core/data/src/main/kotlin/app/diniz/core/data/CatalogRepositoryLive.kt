package app.diniz.core.data

import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.tr
import app.diniz.core.domain.CatalogRepository
import app.diniz.core.network.generated.api.CatalogueApi
import javax.inject.Inject

/** Domaines ouverts, lus sur le serveur (GET /v1/domains). */
class CatalogRepositoryLive @Inject constructor(private val api: CatalogueApi) : CatalogRepository {
    override suspend fun openDomains(): List<ArtDomain> {
        val response = api.listDomains()
        val body = response.body()
        if (!response.isSuccessful || body == null) throw RepositoryException(response.code())
        return body.mapNotNull { dto -> ArtDomain.entries.firstOrNull { it.name == dto.id.name } }
    }
}

/** Erreur d'accès aux données. Le message affiché à l'utilisateur est choisi par le ViewModel. */
class RepositoryException(val status: Int) : Exception(tr("Réponse inattendue du serveur : %1\$s", status))
