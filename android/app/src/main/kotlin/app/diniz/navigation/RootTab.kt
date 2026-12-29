package app.diniz.navigation
import app.diniz.core.designsystem.component.DinizTabName
import app.diniz.core.domain.tr

/**
 * Barre d'onglets : Général · Infinite · Battles · Messages · Profil. [resumeName] : le nom que l'onglet donne à l'horloge
 * du retour quand on le touche alors qu'on y est déjà (il revient à son début).
 */
enum class RootTab(val title: String, val resumeName: String) {
    GENERAL(tr("Général"), DinizTabName.GENERAL),
    ECHO("Infinite", DinizTabName.ECHO),
    BATTLES(tr("Battles"), DinizTabName.BATTLES),
    MESSAGES(tr("Messages"), DinizTabName.MESSAGES),
    PROFIL(tr("Profil"), DinizTabName.PROFIL),
}
