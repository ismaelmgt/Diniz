package app.diniz.core.designsystem.component

import android.content.Intent
import app.diniz.core.domain.tr
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import coil3.compose.AsyncImage

/** Photo de profil ronde ; sans photo, les initiales du nom sur un rond plein ([onMedia] : sur une œuvre, translucide). */
@Composable
fun DinizAvatar(url: String?, name: String, size: Dp, modifier: Modifier = Modifier, onMedia: Boolean = false) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).clip(CircleShape)
            .background(if (onMedia) Color.White.copy(alpha = 0.18f) else colors.textPrimary),
    ) {
        BasicText(
            initialsOf(name),
            style = DinizTextStyles.ui((size.value * 0.36f).coerceAtLeast(11f).sp, FontWeight.SemiBold)
                .copy(color = if (onMedia) Color.White else colors.onPrimary),
        )
        if (url != null) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun initialsOf(name: String): String =
    name.split(" ").filter { it.isNotBlank() }.take(2).map { it.first() }.joinToString("").uppercase().ifEmpty { "·" }

/** « nora.photo » plutôt que « https://nora.photo/ ». */
fun shownLink(link: String): String =
    link.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

/** Les liens d'un profil ; un toucher demande d'abord « Tu quittes DINIZ ». */
@Composable
fun DinizProfileLinks(links: List<String>, modifier: Modifier = Modifier) {
    if (links.isEmpty()) return
    val colors = DinizTheme.colors
    val context = LocalContext.current
    var leaving by remember { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = modifier) {
        links.forEach { link ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.clickable(role = Role.Button) { leaving = link }.padding(vertical = 4.dp),
            ) {
                Image(rememberVectorPainter(Icons.Filled.Link), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(15.dp))
                BasicText(
                    shownLink(link), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textPrimary),
                )
            }
        }
    }
    leaving?.let { link ->
        DinizBottomPanel(onDismiss = { leaving = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(top = DinizSpacing.sm)) {
                BasicText(tr("Tu quittes Diniz"), style = DinizTextStyles.ui(18.sp, FontWeight.SemiBold).copy(color = colors.textPrimary))
                BasicText(shownLink(link), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
                Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp).clip(CircleShape).background(colors.surfaceRaised)
                            .clickable(role = Role.Button) { leaving = null },
                    ) {
                        BasicText(tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp).clip(CircleShape).background(colors.textPrimary)
                            .clickable(role = Role.Button) {
                                leaving = null
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                            },
                    ) {
                        BasicText(tr("Ouvrir"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary))
                    }
                }
            }
        }
    }
}
