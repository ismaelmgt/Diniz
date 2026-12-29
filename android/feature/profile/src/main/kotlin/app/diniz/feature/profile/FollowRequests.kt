package app.diniz.feature.profile

import app.diniz.core.domain.Follower
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.Color
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural

import app.diniz.core.designsystem.component.DinizAvatar
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.FollowRequest
import app.diniz.core.domain.FollowedAccount

/** Petite pastille du Profil : les demandes d'abonnement en attente, sous mon identifiant. */
@Composable
internal fun FollowRequestsBanner(requests: List<FollowRequest>, onOpen: () -> Unit) {
    val colors = DinizTheme.colors
    val shown = requests.take(2)
    val label = trPlural("%1\$d demandes d'abonnement", "%1\$d demande d'abonnement", requests.size)
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = label },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
            modifier = Modifier.height(28.dp).border(1.dp, colors.border, CircleShape).padding(start = 4.dp, end = DinizSpacing.sm),
        ) {
            Box(Modifier.size(width = (20 + 14 * (shown.size - 1)).dp, height = 20.dp)) {
                shown.forEachIndexed { index, request ->
                    Ringed(request.avatarUrl, request.displayName, 20.dp, colors.background, Modifier.offset(x = (14 * index).dp))
                }
            }
            BasicText(
                trPlural("%1\$d demandes", "%1\$d demande", requests.size),
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
            Image(
                rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** Liste des demandes : accepter ou refuser, une par une. */
@Composable
internal fun FollowRequestsPanel(requests: List<FollowRequest>, onAnswer: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss) {
        BasicText(
            tr("Demandes d'abonnement"),
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
        )
        BasicText(
            tr("Une fois acceptés, ils voient ton atelier et ton palmarès, et comptent parmi tes proches."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
        requests.forEach { request ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.xs),
            ) {
                DinizAvatar(request.avatarUrl, request.displayName, 40.dp)
                Column(Modifier.weight(1f)) {
                    BasicText(request.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    BasicText("@${request.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
                BasicText(
                    tr("Refuser"),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textSecondary),
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { onAnswer(request.handle, false) }
                        .padding(horizontal = DinizSpacing.xs, vertical = DinizSpacing.md),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.height(32.dp).background(colors.textPrimary, CircleShape)
                        .clickable(role = Role.Button) { onAnswer(request.handle, true) }
                        .padding(horizontal = DinizSpacing.md),
                ) {
                    BasicText(tr("Accepter"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.onPrimary))
                }
            }
        }
    }
}

/**
 * Les artistes que je suis : toucher un nom ouvre son profil ; « Suivi » se désabonne (on peut se raviser tant que la
 * liste est ouverte).
 */
@Composable
internal fun FollowingPanel(
    following: List<FollowedAccount>,
    onToggle: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss) {
        BasicText(
            tr("Abonnements"),
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
        )
        if (following.isEmpty()) {
            BasicText(tr("Tu ne suis encore personne."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
        }
        following.forEach { person ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.xs),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                        .clickable(role = Role.Button, onClickLabel = tr("Ouvrir son profil")) { onOpen(person.handle) },
                ) {
                    DinizAvatar(person.avatarUrl, person.displayName, 40.dp)
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            person.displayName, maxLines = 1,
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
                        )
                        BasicText("@${person.handle}", maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                    }
                }
                ProfileFollowButton(person.isFollowing, person.isRequested) { onToggle(person.handle) }
            }
        }
    }
}

/**
 * Mes abonnés : toucher un nom ouvre son profil ; « Retirer » l'enlève tout de suite de mes abonnés (il n'en est pas
 * prévenu). [followers] `null` : la liste arrive.
 */
@Composable
internal fun FollowersPanel(
    followers: List<Follower>?,
    onRemove: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        BasicText(
            tr("Abonnés"),
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
            modifier = Modifier.padding(bottom = DinizSpacing.md).semantics { heading() },
        )
        if (followers != null && followers.isEmpty()) {
            BasicText(tr("Personne ne te suit encore."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
        }
        followers.orEmpty().forEach { person ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.xs),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                        .clickable(role = Role.Button, onClickLabel = tr("Ouvre son profil")) { onOpen(person.handle) },
                ) {
                    DinizAvatar(person.avatarUrl, person.displayName, 40.dp)
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            person.displayName, maxLines = 1,
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
                        )
                        BasicText("@${person.handle}", maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                    }
                }
                val label = tr("Retirer %1\$s de tes abonnés", person.displayName)
                BasicText(
                    tr("Retirer"),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable(role = Role.Button) { onRemove(person.handle) }
                        .semantics { contentDescription = label }
                        .padding(horizontal = DinizSpacing.lg, vertical = 6.dp),
                )
            }
        }
    }
}

/** Photo cerclée du fond, pour les pastilles qui se chevauchent. */
@Composable
internal fun Ringed(url: String?, name: String, size: Dp, ring: Color, modifier: Modifier = Modifier) {
    DinizAvatar(url, name, size, modifier.border(2.dp, ring, CircleShape))
}
