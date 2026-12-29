package app.diniz.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.diniz.core.domain.Work
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Panneau « ••• » d'une œuvre, fourni par l'app (il a besoin des services) : chaque fil le présente de la même façon.
 * Sans panneau fourni, le bouton « ••• » montre seulement pourquoi l'œuvre est proposée.
 */
fun interface WorkInfoPresenter {
    @Composable
    fun Show(work: Work, context: WorkPanelContext, onDismiss: () -> Unit)
}

/**
 * Ce que la page d'une œuvre confie à son panneau : ce qui dépend d'elle (où elle est affichée, ce qu'elle sait
 * ouvrir) plutôt que des services de l'app.
 * [why] : pourquoi l'œuvre est dans ce fil (exigence DSA). [follow] : suivre l'artiste depuis le fil.
 * [openThread] : voir le fil dans Infinite (œuvre continuée, hors de l'infini). [continueWork] : continuer l'œuvre
 * (seulement la mienne : le panneau le vérifie). [showBare] : l'œuvre seule. [openProfile] : le profil d'une personne
 * citée dans le panneau (qui a donné de l'aura) ; `null` : les noms ne réagissent pas.
 */
class WorkPanelContext(
    val why: String?,
    val follow: FollowAction?,
    val openThread: (() -> Unit)?,
    val continueWork: (() -> Unit)?,
    val showBare: () -> Unit,
    val openProfile: ((String) -> Unit)? = null,
)

val LocalWorkInfo = staticCompositionLocalOf<WorkInfoPresenter?> { null }

/** Une œuvre modifiée, supprimée ou écartée depuis son panneau : les listes qui l'affichent se rechargent. */
/** Une publication vient d'aboutir : mon profil et le fil la montrent (comme l'iPhone, AppContainer.onPublished). */
object PublishedWorks {
    private val published = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val events: SharedFlow<Unit> = published.asSharedFlow()

    fun published() {
        published.tryEmit(Unit)
    }
}

object WorkChanges {
    private val changes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = changes.asSharedFlow()

    fun changed(workId: String) {
        changes.tryEmit(workId)
    }
}
