package app.diniz.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Le fond qu'une page impose sous la barre d'état et la barre de gestes (un thème coloré de conversation) : l'écran
 * racine, qui règle les icônes du téléphone, en tient compte. [dark] vrai : fond sombre, icônes claires ; null : rien
 * d'imposé.
 */
class DinizSystemBarsRequest {
    var dark by mutableStateOf<Boolean?>(null)
}

val LocalSystemBarsRequest = staticCompositionLocalOf<DinizSystemBarsRequest?> { null }

/** Le temps où cette page est à l'écran, les icônes du téléphone suivent son fond ([dark] null : celui de l'app). */
@Composable
fun DinizSystemBarsBackground(dark: Boolean?) {
    val request = LocalSystemBarsRequest.current ?: return
    DisposableEffect(request, dark) {
        request.dark = dark
        onDispose { request.dark = null }
    }
}
