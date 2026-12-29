package app.diniz.core.domain

/** Vérification d'un identifiant : format, disponibilité, nom affiché du compte existant (vide si libre). */
/** [refusal] : pourquoi ce nom n'est pas permis (charte, nom réservé à l'équipe), tel que le serveur le dit ; vide sinon. */
data class HandleCheck(val handle: String, val isValid: Boolean, val isAvailable: Boolean, val displayName: String, val refusal: String = "")

class CheckHandle(private val repository: AccountRepository) {
    suspend operator fun invoke(handle: String): HandleCheck = repository.checkHandle(handle)
}
