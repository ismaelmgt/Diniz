package app.diniz.core.designsystem.component

import app.diniz.core.designsystem.theme.thumbnailUrl

import androidx.compose.foundation.Image
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import app.diniz.core.designsystem.echo.EchoViewer
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.designsystem.studio.LocalPublications
import app.diniz.core.designsystem.studio.PublicationStudio
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DinizSound
import app.diniz.core.domain.SoundStamp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Les sons d'une œuvre qui en porte plusieurs, dans l'ordre où ils sont posés : chacun avec sa pochette et le nom de son
 * auteur ; en toucher un ouvre sa page.
 */
@Composable
fun SoundStampsScreen(stamps: List<SoundStamp>, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    var opened by remember { mutableStateOf<SoundStamp?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Ouverte depuis une œuvre, comme sur l'iPhone : refermée après une minute dehors.
        DinizLayerEffect(DinizLayer.TRANSIENT, onDismiss)
        Column(
            Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(DinizSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(
                tr("Fermer"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(vertical = 10.dp),
            )
            BasicText(
                tr("%1\$s sons sur cette œuvre", stamps.size),
                style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary),
                modifier = Modifier.padding(top = DinizSpacing.sm, bottom = DinizSpacing.sm),
            )
            stamps.forEach { stamp ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = tr("Ouvrir la page du son")) { opened = stamp }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceRaised), contentAlignment = Alignment.Center) {
                        if (stamp.coverUrl != null) {
                            AsyncImage(stamp.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Image(rememberVectorPainter(Icons.Filled.GraphicEq), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(20.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(stamp.name, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                        BasicText(
                            if (stamp.authorHandle.isEmpty()) tr("Son sans nom d'auteur") else "@${stamp.authorHandle}",
                            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                        )
                    }
                    BasicText("›", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textMuted))
                }
            }
        }
    }
    opened?.let { stamp -> SoundScreen(stamp.id) { opened = null } }
}

/**
 * La page d'un son : l'écouter, l'utiliser, les œuvres qui le portent (l'originale d'abord). L'auteur l'ouvre ou le ferme
 * à la reprise (pour la suite) ; les autres peuvent signaler un son qui n'est pas à qui l'a posté.
 */
@Composable
fun SoundScreen(soundId: String, onDismiss: () -> Unit) {
    val publications = LocalPublications.current ?: return
    val echo = LocalEcho.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = DinizTheme.colors
    var sound by remember { mutableStateOf<DinizSound?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var using by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(soundId) {
        try {
            sound = publications.repository.sound(soundId)
        } catch (rejected: DinizFailure.Rejected) {
            failure = rejected.message
        } catch (_: Exception) {
            failure = tr("Ce son n'est pas joignable pour l'instant.")
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Ouverte depuis une œuvre, comme sur l'iPhone : refermée après une minute dehors.
        DinizLayerEffect(DinizLayer.TRANSIENT, onDismiss)
        Column(
            Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(DinizSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        ) {
            BasicText(
                tr("Fermer"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(vertical = 10.dp),
            )
            val current = sound
            when {
                current != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        // La pochette de l'œuvre d'origine, l'avatar de l'auteur dessus.
                        Box(Modifier.size(80.dp)) {
                            Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceRaised), contentAlignment = Alignment.Center) {
                                if (current.coverUrl != null) {
                                    AsyncImage(current.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Image(rememberVectorPainter(Icons.Filled.GraphicEq), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(28.dp))
                                }
                            }
                            DinizAvatar(current.authorAvatarUrl, current.authorName, 26.dp, modifier = Modifier.align(Alignment.BottomEnd))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            BasicText(current.name, maxLines = 2, style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
                            BasicText(
                                listOf(
                                    if (current.isTrack) tr("morceau de @%1\$s", current.authorHandle) else tr("son de @%1\$s", current.authorHandle),
                                    if (current.duration > 0) clock(current.duration) else "",
                                ).filter { it.isNotEmpty() }.joinToString(" · "),
                                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                            )
                            if (current.uses > 0) {
                                BasicText(
                                    trPlural("Repris %1\$d fois", "Repris %1\$d fois", current.uses),
                                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Row(
                            Modifier.heightIn(min = 36.dp).background(colors.surfaceRaised, CircleShape)
                                .clickable(role = Role.Button) {
                                    val url = current.url ?: return@clickable
                                    if (playing) {
                                        player.pause()
                                    } else {
                                        if (player.mediaItemCount == 0) {
                                            player.setMediaItem(MediaItem.fromUri(url))
                                            player.prepare()
                                        }
                                        player.play()
                                    }
                                    playing = !playing
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Image(rememberVectorPainter(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
                            BasicText(if (playing) tr("Pause") else tr("Écouter"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                        }
                        if (current.isOpen || current.isMine) {
                            BasicText(
                                tr("Utiliser ce son"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Bold).copy(color = colors.textPrimary),
                                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) {
                                    player.pause()
                                    playing = false
                                    using = true
                                }.padding(vertical = 12.dp),
                            )
                        }
                    }
                    if (!current.isMine && current.isOpen) {
                        // Le crédit dit d'avance : il s'affichera tout seul sur l'œuvre qui le reprend.
                        Column(
                            Modifier.fillMaxWidth().background(colors.surfaceRaised, RoundedCornerShape(12.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicText(tr("Crédit automatique sur ton œuvre :"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                            BasicText("♪ ${current.name} · @${current.authorHandle}", style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                        }
                    }
                    if (current.isMine) {
                        // Ouvert ou fermé à la reprise : pour la suite seulement, les œuvres déjà publiées restent.
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            listOf(true, false).forEach { open ->
                                val on = current.isOpen == open
                                BasicText(
                                    if (open) tr("Ouvert") else tr("Fermé"),
                                    style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal)
                                        .copy(color = if (on) colors.textPrimary else colors.textMuted),
                                    modifier = Modifier.heightIn(min = 36.dp).clickable(role = Role.Button) {
                                        if (!on) scope.launch { runCatching { publications.repository.updateSound(current.id, open, "") }.onSuccess { sound = it } }
                                    }.padding(vertical = 8.dp),
                                )
                            }
                        }
                        BasicText(
                            tr("Les autres peuvent l'utiliser tant qu'il est ouvert. Ton nom reste sur chaque reprise."),
                            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                        )
                    }
                    message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)) }
                    BasicText(
                        trPlural("%1\$d œuvres avec ce son", "%1\$d œuvre avec ce son", current.works.size),
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary),
                    )
                    current.works.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEach { work ->
                                Box(
                                    Modifier.weight(1f).aspectRatio(3f / 4f).clip(RoundedCornerShape(2.dp)).background(colors.surfaceRaised)
                                        .clickable(role = Role.Button, onClickLabel = tr("Voir l'œuvre de @%1\$s", work.creatorHandle)) { viewing = work.id },
                                ) {
                                    AsyncImage(work.media.posterUrl ?: work.media.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    BasicText(
                                        "@${work.creatorHandle}",
                                        style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                                    )
                                }
                            }
                            repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                    if (!current.isMine) {
                        BasicText(
                            tr("Signaler ce son"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
                            modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { reporting = true }.padding(vertical = 12.dp),
                        )
                    }
                }
                failure != null -> BasicText(failure!!, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
                else -> BasicText("…", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            }
        }
    }
    val current = sound
    if (using && current != null) {
        PublicationStudio(publications, echo?.domains.orEmpty(), sound = current) { using = false }
    }
    viewing?.let { id -> EchoViewer(id) { viewing = null } }
    if (reporting) {
        DinizConfirmPanel(
            title = tr("Ce son n'est pas à la personne qui l'a posté ?"),
            lines = listOf(DinizConfirmLine(Icons.AutoMirrored.Outlined.VolumeOff, tr("Il sera coupé sur toutes les œuvres le temps de l'examen."))),
            action = tr("Signaler ce son (droits)"),
            destructive = true,
            onConfirm = {
                scope.launch {
                    message = try {
                        publications.repository.reportSound(soundId, "")
                        tr("Merci : le son est coupé le temps de l'examen.")
                    } catch (rejected: DinizFailure.Rejected) {
                        rejected.message
                    } catch (_: Exception) {
                        tr("Le signalement n'est pas parti. Réessaie dans un instant.")
                    }
                }
            },
            onDismiss = { reporting = false },
            // Un signalement : refermé après un quart d'heure dehors.
            layer = DinizLayer.READING,
        )
    }
}

private fun clock(seconds: Double): String {
    val value = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(value / 60, value % 60)
}
