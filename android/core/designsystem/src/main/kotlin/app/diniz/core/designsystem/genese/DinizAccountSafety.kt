package app.diniz.core.designsystem.genese

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Signaler ou bloquer l'auteur de ce qu'on regarde (le « ••• » d'une story des autres), comme DinizAccountSafety.swift :
 * la feuille de signalement et le blocage du Profil, fournis une fois par l'app. Sans eux, la story des autres n'a pas
 * de « ••• ».
 */
class DinizAccountSafety(
    /** Bloque le compte ; `true` si c'est fait. */
    private val blockAccount: suspend (handle: String) -> Boolean,
    /** La feuille « Signaler » pour ce compte ; [onDismiss] quand elle se referme. */
    private val reportPanel: @Composable (handle: String, name: String, onDismiss: () -> Unit) -> Unit,
) {
    @Composable
    fun ReportPanel(handle: String, name: String, onDismiss: () -> Unit) = reportPanel(handle, name, onDismiss)

    suspend fun block(handle: String): Boolean = blockAccount(handle)
}

val LocalAccountSafety = staticCompositionLocalOf<DinizAccountSafety?> { null }
