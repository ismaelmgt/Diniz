package app.diniz.feature.battles

import app.diniz.core.designsystem.theme.shownUrl
import app.diniz.core.designsystem.theme.thumbnailUrl

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.VideoThumbnail
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.i18n.readingDirectionOf
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.BattlePerson
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.DuelPhase
import app.diniz.core.domain.DuelRematch
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Work
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import java.util.Locale

// ---------------------------------------------------------------- ce que dit un duel

/** Mon résultat dans un duel fini. */
internal enum class DuelOutcome { WON, LOST, DRAW }

/** Ce que dit la pastille d'un duel dans « Tes duels » : il attend quelque chose de moi, il est calme, ou c'est une victoire. */
internal data class DuelPill(val text: String, val tone: Tone) {
    enum class Tone { ACTION, QUIET, AURA }
}

/** Ma participation (je la reconnais, même anonyme). */
internal val Battle.myEntry: BattleEntry? get() = entries.firstOrNull { it.mine }

/** Duel fini avec une seule œuvre : l'autre n'a rien envoyé à temps. */
internal val Battle.isForfeit: Boolean get() = phase == DuelPhase.CLOSED && entries.size == 1

/** Duel fini à égalité : les deux œuvres premières. */
internal val Battle.isDraw: Boolean get() = phase == DuelPhase.CLOSED && entries.size == 2 && entries.all { it.rank == 1 }

/** L'œuvre gagnante d'un duel fini (aucune en cas d'égalité). */
internal val Battle.winnerEntry: BattleEntry?
    get() = if (phase != DuelPhase.CLOSED || isDraw) null else entries.firstOrNull { it.rank == 1 }

/** L'œuvre qui a perdu, voilée sur l'affiche de la fin. */
internal val Battle.loserEntry: BattleEntry?
    get() = winnerEntry?.let { winner -> entries.firstOrNull { it.work.id != winner.work.id } }

/** Mon résultat, si je joue ce duel et qu'il est fini. */
internal val Battle.outcome: DuelOutcome?
    get() {
        if (phase != DuelPhase.CLOSED || myRole != BattleRole.PARTICIPANT) return null
        if (isDraw) return DuelOutcome.DRAW
        return if (winnerEntry?.mine == true) DuelOutcome.WON else DuelOutcome.LOST
    }

/** Le thème à dire dans une phrase : un duel de l'arène n'en a pas, c'est « Arène ». */
internal val Battle.spokenTheme: String get() = theme.ifEmpty { tr("Arène") }

/** « Revanche », « La belle », « Finale » ; rien pour un premier duel. */
internal val Battle.roundLabel: String?
    get() = when (kind) {
        "revenge" -> tr("Revanche")
        "belle" -> tr("La belle")
        "final" -> tr("Finale")
        else -> null
    }

/** Où en est le duel, et s'il attend quelque chose de moi. */
internal fun Battle.pill(now: Instant = Instant.now()): DuelPill? = when (phase) {
    DuelPhase.WAITING -> DuelPill(tr("Recherche…"), DuelPill.Tone.QUIET)
    DuelPhase.INVITED ->
        if (myRole == BattleRole.INVITED) DuelPill(tr("À accepter"), DuelPill.Tone.ACTION) else DuelPill(tr("En attente"), DuelPill.Tone.QUIET)
    DuelPhase.CREATING -> when {
        myEntrySent -> DuelPill(tr("Envoyée"), DuelPill.Tone.QUIET)
        else -> DuelClock.left(voteStartsAt ?: endsAt, now)?.let { DuelPill(tr("À toi · %1\$s", it), DuelPill.Tone.ACTION) }
            ?: DuelPill(tr("À toi"), DuelPill.Tone.ACTION)
    }
    DuelPhase.ANNOUNCED -> DuelClock.left(voteStartsAt ?: endsAt, now)?.let { DuelPill(tr("Vote dans %1\$s", it), DuelPill.Tone.ACTION) }
        ?: DuelPill(tr("Annoncé"), DuelPill.Tone.ACTION)
    DuelPhase.VOTING -> DuelClock.left(endsAt, now)?.let { DuelPill(tr("Vote · %1\$s", it), DuelPill.Tone.QUIET) }
        ?: DuelPill(tr("Vote"), DuelPill.Tone.QUIET)
    DuelPhase.CLOSED -> {
        val series = rematch
        if (series != null && score.size == 2) {
            when (series) {
                DuelRematch.BELLE -> DuelPill(tr("%1\$d-%2\$d · la belle", score[0], score[1]), DuelPill.Tone.AURA)
                DuelRematch.REVENGE -> DuelPill(tr("%1\$d-%2\$d · revanche", score[0], score[1]), DuelPill.Tone.AURA)
            }
        } else {
            when (outcome) {
                DuelOutcome.WON -> DuelPill(tr("Gagné"), DuelPill.Tone.AURA)
                DuelOutcome.LOST -> DuelPill(tr("Perdu"), DuelPill.Tone.QUIET)
                DuelOutcome.DRAW -> DuelPill(tr("Égalité"), DuelPill.Tone.QUIET)
                null -> null
            }
        }
    }
    DuelPhase.CANCELLED -> DuelPill(tr("Annulé"), DuelPill.Tone.QUIET)
    null -> null
}

// ---------------------------------------------------------------- durées et nombres

/** Les durées des duels, au format de la langue de l'app. */
internal object DuelClock {
    /** « 18:24 » : les heures et les minutes jusqu'à [date] (zéro une fois passée). */
    fun hoursMinutes(date: Instant, now: Instant = Instant.now()): String {
        val seconds = Duration.between(now, date).seconds.coerceAtLeast(0)
        return "%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60)
    }

    /** « 6 h », « 45 min » : le temps qui reste, en une seule unité, arrondi en dessous ; `null` une fois passé. */
    fun left(date: Instant, now: Instant = Instant.now()): String? {
        val seconds = Duration.between(now, date).seconds
        if (seconds <= 0) return null
        val format = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
        return if (seconds >= 3600) format.format(Measure(seconds / 3600, MeasureUnit.HOUR))
        else format.format(Measure(maxOf(1L, seconds / 60), MeasureUnit.MINUTE))
    }

    /** Part écoulée d'un duel commencé : 24 h de création puis 24 h de vote. */
    fun progress(voteStartsAt: Instant, endsAt: Instant, now: Instant = Instant.now()): Float {
        val half = Duration.between(voteStartsAt, endsAt)
        val start = voteStartsAt.minus(half)
        val total = Duration.between(start, endsAt).toMillis().toFloat()
        if (total <= 0f) return 0f
        return (Duration.between(start, now).toMillis() / total).coerceIn(0f, 1f)
    }
}

internal object DuelFormat {
    /** « 11e », « 11th » : le rang, à la manière de la langue de l'app. */
    fun ordinal(rank: Int): String = android.icu.text.MessageFormat("{0,ordinal}", Locale.getDefault()).format(arrayOf<Any>(rank))

    /** « + 142 » : l'aura reçue pendant le vote. */
    fun points(value: Int): String = if (value < 0) "− ${-value}" else "+ $value"

    /** « + 3 », « − 1,5 » : l'enjeu d'aura gagné ou perdu. */
    fun stake(value: Double): String {
        val shown = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(kotlin.math.abs(value))
        return if (value < 0) "− $shown" else "+ $shown"
    }
}

// ---------------------------------------------------------------- pièces

/** Les gros boutons des duels : plein (Jouer, Créer mon œuvre) ou discret (Partager, Suivre). */
@Composable
internal fun DuelButton(title: String, modifier: Modifier = Modifier, primary: Boolean = true, isSending: Boolean = false, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val ink = if (primary) colors.onPrimary else colors.textPrimary
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape)
            .background(if (primary) colors.textPrimary else colors.surfaceRaised)
            .clickable(enabled = !isSending, role = Role.Button, onClick = onClick)
            .padding(horizontal = DinizSpacing.lg),
    ) {
        BasicText(
            if (isSending) tr("Envoi…") else title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(if (primary) DinizFontSize.bodyLarge * 1.2f else DinizFontSize.bodyLarge, if (primary) FontWeight.Bold else FontWeight.SemiBold)
                .copy(color = ink),
        )
    }
}

/** Le « × » des duels, dans un rond noir cerclé du dégradé de l'aura. */
@Composable
internal fun VersusMark(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).background(Color.Black, CircleShape)
            .border(2.dp, Brush.linearGradient(DinizGradient.aube), CircleShape),
    ) {
        BasicText("×", style = DinizTextStyles.oeuvre((size.value * 0.6f).sp).copy(color = Color.White))
    }
}

/** Un visage du duel : moi (« Toi » cerclé), l'adversaire (sa photo ou ses initiales), ou « ? » tant qu'on le cherche. */
@Composable
internal fun DuelFace(person: BattlePerson?, size: Dp, me: Boolean = false) {
    val colors = DinizTheme.colors
    when {
        me -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(size).background(colors.surface, CircleShape)
                .border((size.value / 58f).coerceAtLeast(1.5f).dp, colors.textPrimary, CircleShape),
        ) {
            BasicText(tr("Toi"), maxLines = 1, style = DinizTextStyles.ui((size.value * 0.21f).coerceAtLeast(9f).sp, FontWeight.Bold).copy(color = colors.textPrimary))
        }
        person != null -> DinizAvatar(person.avatarUrl, person.name, size)
        else -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(size).drawDashedCircle(colors.textSecondary),
        ) {
            BasicText("?", style = DinizTextStyles.ui((size.value * 0.36f).sp, FontWeight.SemiBold).copy(color = colors.textSecondary))
        }
    }
}

/** Un rond en pointillés (l'adversaire qu'on cherche encore). */
private fun Modifier.drawDashedCircle(color: Color) = this.drawBehind {
    drawCircle(color, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
}

/** La couverture d'une participation, qui remplit son cadre : la photo, ou l'image choisie d'une vidéo. */
@Composable
internal fun EntryCover(work: Work, modifier: Modifier = Modifier) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (work.media.kind == MediaKind.VIDEO) {
            val poster = work.media.posterUrl
            if (poster != null) AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else VideoThumbnail(work.media.thumbnailUrl, Modifier.fillMaxSize())
            Image(rememberVectorPainter(Icons.Filled.PlayArrow), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(22.dp))
        } else {
            // Une demi-page : la version « en grand » selon la qualité du moment, comme l'iPhone.
            AsyncImage(work.media.shownUrl(androidx.compose.ui.platform.LocalContext.current), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Une moitié coupée en biais : la gauche va de 56 % en haut à 44 % en bas, la droite de 57 % à 45 %. */
internal fun diagonalHalf(leading: Boolean) = GenericShape { size, _ ->
    val w = size.width
    if (leading) {
        moveTo(0f, 0f); lineTo(w * 0.56f, 0f); lineTo(w * 0.44f, size.height); lineTo(0f, size.height)
    } else {
        moveTo(w * 0.57f, 0f); lineTo(w, 0f); lineTo(w, size.height); lineTo(w * 0.45f, size.height)
    }
    close()
}

/** Les deux œuvres d'un duel, coupées en biais ; une seule (forfait) prend tout le cadre. [veiled] : l'œuvre qui a perdu. */
@Composable
internal fun SplitCovers(entries: List<BattleEntry>, modifier: Modifier = Modifier, veiled: String? = null) {
    Box(modifier.background(Color.Black)) {
        if (entries.size == 1) {
            EntryCover(entries.first().work, Modifier.fillMaxSize())
        } else {
            entries.take(2).forEachIndexed { index, entry ->
                Box(Modifier.fillMaxSize().clip(diagonalHalf(index == 0))) {
                    EntryCover(entry.work, Modifier.fillMaxSize())
                    if (entry.work.id == veiled) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)))
                }
            }
        }
    }
}

/** Une pastille des duels : pleine (on attend quelque chose de moi), discrète, ou aux couleurs de l'aura. */
@Composable
internal fun DuelPillView(pill: DuelPill) {
    val colors = DinizTheme.colors
    val base = Modifier.height(24.dp)
    val shaped = when (pill.tone) {
        DuelPill.Tone.ACTION -> base.background(colors.textPrimary, CircleShape)
        DuelPill.Tone.QUIET -> base.border(1.dp, colors.border, CircleShape)
        DuelPill.Tone.AURA -> base.background(colors.aura.copy(alpha = 0.18f), CircleShape)
    }
    Box(shaped.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        BasicText(
            pill.text, maxLines = 1,
            style = DinizTextStyles.ui(DinizFontSize.caption, if (pill.tone == DuelPill.Tone.QUIET) FontWeight.SemiBold else FontWeight.Bold).copy(
                color = when (pill.tone) {
                    DuelPill.Tone.ACTION -> colors.onPrimary
                    DuelPill.Tone.QUIET -> colors.textPrimary
                    DuelPill.Tone.AURA -> colors.auraText
                },
            ),
        )
    }
}

/** Petite étiquette espacée en capitales (« À LA UNE », « TES DUELS »). */
@Composable
internal fun DuelLabel(text: String, color: Color = DinizTheme.colors.textSecondary, modifier: Modifier = Modifier) {
    BasicText(
        text.uppercase(), modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = color, letterSpacing = 2.sp),
    )
}

/**
 * Un thème en serif sur plusieurs lignes, plus serrées que l'interligne de la police (« Le temps / qui passe »). Un mot
 * trop long pour la largeur rapetisse à la largeur.
 */
@Composable
internal fun TightTitle(text: String, size: TextUnit, color: Color, modifier: Modifier = Modifier, centered: Boolean = false) {
    val words = text.split(" ").filter { it.isNotEmpty() }
    // Les mots se suivent dans le sens du thème : « موضوع حر » part de la droite ; l'affiche, elle, ne bouge pas.
    val rightToLeft = readingDirectionOf(text) == LayoutDirection.Rtl
    val style = DinizTextStyles.oeuvre(size).copy(color = color)
    Layout(
        content = { words.forEach { BasicText(it, maxLines = 1, softWrap = false, style = style) } },
        modifier = modifier.semantics { heading(); contentDescription = text },
    ) { measurables, constraints ->
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val placeables = measurables.map { it.measure(Constraints(maxWidth = maxWidth)) }
        val lineHeight = (size.toPx() * 0.92f).toInt()
        val space = (size.toPx() * 0.24f).toInt()
        val rows = mutableListOf<MutableList<Int>>()
        val widths = mutableListOf<Int>()
        placeables.forEachIndexed { i, p ->
            val last = rows.lastOrNull()
            val needed = if (last == null) p.width else widths.last() + space + p.width
            if (last == null || needed > maxWidth) {
                rows += mutableListOf(i); widths += p.width
            } else {
                last += i; widths[widths.size - 1] = needed
            }
        }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (widths.maxOrNull() ?: 0)
        val height = if (rows.isEmpty()) 0 else (rows.size - 1) * lineHeight + placeables.first().height
        layout(width, height) {
            rows.forEachIndexed { line, row ->
                var x = if (centered) (width - widths[line]) / 2 else 0
                row.forEach { i ->
                    placeables[i].place(if (rightToLeft) width - x - placeables[i].width else x, line * lineHeight)
                    x += placeables[i].width + space
                }
            }
        }
    }
}

/** La part de chaque œuvre dans l'aura reçue pendant le vote : la gagnante en dégradé de l'aura. */
@Composable
internal fun ShareBar(share: Float, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Row(modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val part = share.coerceIn(0.03f, 0.97f)
        Box(Modifier.weight(part).fillMaxSize().background(Brush.horizontalGradient(DinizGradient.aube), CircleShape))
        Box(Modifier.weight(1f - part).fillMaxSize().background(colors.surfaceRaised, CircleShape))
    }
}

/**
 * La confirmation d'un duel, en bas de l'écran : ce qui va se passer, puis « oui » ou « annuler ». On n'entre jamais
 * dans un duel (et on n'en sort jamais) d'un seul toucher par erreur.
 */
@Composable
internal fun DuelConfirmPanel(state: BattlesState, pending: DuelPending, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val colors = DinizTheme.colors
    val theme = state.home?.theme?.theme.orEmpty()
    val salon = state.domain.label
    val opponent = state.detail?.opponent?.name.orEmpty()
    val label = when (pending) {
        DuelPending.Play -> tr("Jouer · %1\$s", salon)
        DuelPending.Withdraw -> tr("Se désister")
    }
    val title = when (pending) {
        DuelPending.Play -> theme
        DuelPending.Withdraw -> tr("Te désister de ce duel ?")
    }
    val detail = when (pending) {
        DuelPending.Play -> tr("On te trouve un adversaire de ton niveau. Ensuite 24 h pour créer, puis 24 h de vote, sans nom. Tu peux te désister tant que le vote n'a pas commencé.")
        DuelPending.Withdraw -> if (opponent.isEmpty()) tr("Le duel s'annule.")
        else tr("Le duel s'annule. Si %1\$s a déjà envoyé son œuvre, la victoire lui revient par forfait.", opponent)
    }
    val confirm = when (pending) {
        DuelPending.Play -> tr("Lancer la recherche")
        DuelPending.Withdraw -> tr("Me désister")
    }
    DinizBottomPanel(onDismiss = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(top = DinizSpacing.md)) {
            DuelLabel(label)
            BasicText(title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.oeuvre(34.sp).copy(color = colors.textPrimary))
            BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = DinizSpacing.sm)) {
                DuelButton(confirm, isSending = state.isSending, onClick = onConfirm)
                DuelButton(if (pending == DuelPending.Withdraw) tr("Rester") else tr("Annuler"), primary = false, onClick = onCancel)
            }
        }
    }
}

/** Rien à placer : le « × » posé au tiers haut d'un cadre (affiche, carte à la une). */
@Composable
internal fun VersusAt(fraction: Float, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        VersusMark(44.dp, Modifier.align(Alignment.TopCenter).padding(top = maxHeight * fraction - 22.dp))
    }
}
