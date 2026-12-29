package app.diniz.feature.profile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.i18n.DinizLanguage
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import java.text.Collator

/**
 * Langue : la liste des langues de DINIZ, chacune écrite dans sa langue, la coche sur celle en cours (celle du
 * téléphone si DINIZ la parle, sinon le français, ou celle choisie ici). Un choix relance l'app dans cette langue.
 */
@Composable
internal fun LanguagePage() {
    val context = LocalContext.current
    val colors = DinizTheme.colors
    val current = remember { DinizLanguage.current(context) }
    val languages = remember {
        val collator = Collator.getInstance()
        DinizLanguage.available(context).sortedWith { a, b -> collator.compare(DinizLanguage.name(a), DinizLanguage.name(b)) }
    }
    SettingsHeader(tr("LANGUE DE Diniz"))
    languages.forEach { tag ->
        val isOn = tag == current
        Column(
            Modifier.fillMaxWidth().selectable(isOn, role = Role.RadioButton) {
                if (!isOn) context.findActivity()?.let { DinizLanguage.choose(it, tag) }
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
                BasicText(
                    DinizLanguage.name(tag),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                    modifier = Modifier.weight(1f),
                )
                if (isOn) {
                    Image(
                        rememberVectorPainter(Icons.Filled.Check), null,
                        colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
