package app.diniz.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalDinizColors = staticCompositionLocalOf { DinizDarkColors }

/** Thème DINIZ : suit le réglage clair / sombre du téléphone. */
@Composable
fun DinizTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalDinizColors provides if (darkTheme) DinizDarkColors else DinizLightColors,
        content = content,
    )
}

object DinizTheme {
    val colors: DinizColors
        @Composable @ReadOnlyComposable get() = LocalDinizColors.current
}
