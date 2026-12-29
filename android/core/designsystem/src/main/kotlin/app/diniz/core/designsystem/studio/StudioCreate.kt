package app.diniz.core.designsystem.studio

import android.icu.text.RelativeDateTimeFormatter
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.echo.EchoProfileSection
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.Battle
import app.diniz.core.domain.DraftState
import app.diniz.core.domain.PublicationDraft
import app.diniz.core.domain.displayTitle
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Ce qu'on montre : la forme choisie à l'accueil « Créer » (C1). Elle décide de ce que la pellicule propose et des
 * outils de « Façonner » ; la série ou le montage se décident d'eux-mêmes selon elle.
 */
internal enum class StudioForm {
    IMAGE, FILM, SON, TEXTE;

    val title: String
        get() = when (this) {
            IMAGE -> tr("Une image")
            FILM -> tr("Un film")
            SON -> tr("Un son")
            TEXTE -> tr("Un texte")
        }

    val detail: String
        get() = when (this) {
            IMAGE -> tr("Photo, peinture, dessin, seule ou en série")
            FILM -> tr("Une prise ou un montage, en vertical")
            SON -> tr("Un morceau, sa pochette, son tourne-disque")
            TEXTE -> tr("Un poème, une ou plusieurs pages")
        }

    companion object {
        /** La forme attendue dans un domaine (pour une participation de duel). */
        fun of(salon: ArtDomain?): StudioForm = when (salon) {
            ArtDomain.MUSIQUE -> SON
            ArtDomain.CINEMA, ArtDomain.DANSE -> FILM
            ArtDomain.ECRITURE -> TEXTE
            else -> IMAGE
        }
    }
}

/** Les étapes du parcours, en haut de chaque écran. */
internal enum class StudioStep { CHOOSE, SHAPE, TELL, SHARE }

/**
 * Choisir · Façonner · Raconter · Diffuser (Choisir · Façonner · Envoyer pour une participation de duel) : l'étape en
 * cours est soulignée.
 */
@Composable
internal fun StudioSteps(current: StudioStep, isDuel: Boolean = false, modifier: Modifier = Modifier) {
    val names = if (isDuel) {
        listOf(tr("Choisir"), tr("Façonner"), tr("Envoyer"))
    } else {
        listOf(tr("Choisir"), tr("Façonner"), tr("Raconter"), tr("Diffuser"))
    }
    val on = minOf(current.ordinal, names.lastIndex)
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(bottom = 10.dp)
            .clearAndSetSemantics { contentDescription = tr("Étape %1\$d sur %2\$d", on + 1, names.size) },
    ) {
        names.forEachIndexed { index, name ->
            if (index > 0) BasicText("·", style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White.copy(alpha = 0.2f)))
            val isOn = index == on
            BasicText(
                name,
                style = DinizTextStyles.ui(12.sp, if (isOn) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (isOn) 1f else 0.38f)),
                modifier = Modifier
                    .drawBehind { if (isOn) drawRect(Color.White, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx())) }
                    .padding(bottom = 3.dp),
            )
        }
    }
}

/**
 * L'accueil « Créer » (C1) : on part de ce qu'on montre, pas de la pellicule. En dessous, « Ça t'attend » (un duel
 * dont l'œuvre est attendue) et « Reprendre » (brouillons et programmées) n'apparaissent que s'il y a quelque chose.
 * Une suite ou un son repris ont leur propre accueil (C18, C19).
 */
@Composable
internal fun StudioCreateScreen(
    session: StudioSession,
    onClose: () -> Unit,
    onForm: (StudioForm) -> Unit,
    onOpenDraft: (PublicationDraft) -> Unit,
    onOpenDuel: (Battle) -> Unit,
) {
    var duels by remember { mutableStateOf(emptyList<Battle>()) }
    var showingDrafts by remember { mutableStateOf(false) }
    var pickingThread by remember { mutableStateOf(false) }
    val echo = LocalEcho.current
    val isPlain = session.reply == null && !session.isUsingSound && session.draft.battleId.isEmpty()
    LaunchedEffect(isPlain) {
        if (!isPlain) return@LaunchedEffect
        session.center.refreshDrafts()
        duels = runCatching { session.center.repository.waitingDuels() }.getOrDefault(emptyList())
    }
    if (showingDrafts) {
        DraftsScreen(session.center, onClose = { showingDrafts = false }, onOpen = { showingDrafts = false; onOpenDraft(it) })
        return
    }
    if (pickingThread) {
        StudioThreadPicker(onClose = { pickingThread = false })
        return
    }
    // Une suite : une forme au choix, sans domaine. Un son repris : une image ou un film.
    val forms = if (session.isUsingSound) listOf(StudioForm.IMAGE, StudioForm.FILM) else StudioForm.entries.toList()
    val heading = when {
        session.reply != null -> tr("D'un art à l'autre : quelle forme pour la suite ?")
        session.isUsingSound -> tr("Sur quoi poser ce son ?")
        else -> tr("Qu'est-ce que tu montres aujourd'hui ?")
    }
    val note = when {
        session.reply != null -> tr("Ensuite : Choisir, Façonner, Raconter. Pas de domaine à choisir : une suite vit dans l'Infinite, avec sa propre aura.")
        session.isUsingSound -> tr("Le passage se choisit ensuite, à la demi-seconde. Si son auteur ferme son son plus tard, ton œuvre le garde.")
        else -> null
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = DinizSpacing.sm)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Fermer"), onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Image(rememberVectorPainter(Icons.Outlined.Close), tr("Fermer"), colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(22.dp))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DinizSpacing.xxl)) {
            when {
                session.reply != null -> {
                    val subject = session.reply?.subject.orEmpty()
                    StudioBanner(Icons.Outlined.AllInclusive, tr("SUITE DE"), if (subject.isEmpty()) tr("Ton œuvre") else "« $subject »", tr("Elle paraîtra dans ton fil Infinite, après elle"))
                }
                session.isUsingSound -> StudioBanner(Icons.Outlined.MusicNote, tr("SON REPRIS"), "♪ " + session.mixLabel, tr("Son nom restera sur ton œuvre"))
            }
            BasicText(
                heading,
                style = DinizTextStyles.oeuvre(if (isPlain) 38.sp else 30.sp).copy(color = Color.White, lineHeight = if (isPlain) 42.sp else 34.sp),
                modifier = Modifier.padding(horizontal = 24.dp).padding(top = 6.dp, bottom = 22.dp),
            )
            forms.forEach { form ->
                val detail = when {
                    !session.isUsingSound -> form.detail
                    form == StudioForm.IMAGE -> tr("Il joue en boucle sur ta photo ou ta série")
                    else -> tr("Il entre sur une piste Son de ton montage")
                }
                StudioFormRow(form.title, detail, onClick = { onForm(form) }) { StudioFormVisual(form) }
            }
            if (isPlain && echo != null) {
                // Une suite : choisir un de ses fils, puis « Continuer » sur l'œuvre où le reprendre.
                StudioFormRow(tr("Une suite"), tr("Continuer un de tes fils dans l'Infinite"), onClick = { pickingThread = true }) {
                    Image(rememberVectorPainter(Icons.Outlined.AllInclusive), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(28.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            note?.let {
                BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)), modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
            }
            if (isPlain) {
                Waiting(duels, onOpenDuel)
                Resume(session, onOpenDraft) { showingDrafts = true }
            }
        }
    }
}

/** « reste 5 h 12 » : le temps qu'il reste pour envoyer son œuvre. */
internal fun remainingUntil(at: Instant): String {
    val minutes = Duration.between(Instant.now(), at).toMinutes().coerceAtLeast(0)
    return tr("reste %1\$d h %2\$s", (minutes / 60).toInt(), "%02d".format(minutes % 60))
}

/** « Ça t'attend » : un duel dont mon œuvre est attendue. */
@Composable
private fun Waiting(duels: List<Battle>, onOpenDuel: (Battle) -> Unit) {
    if (duels.isEmpty()) return
    Column {
        StudioLabel(tr("Ça t'attend"), Modifier.padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 4.dp))
        duels.forEach { duel ->
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpenDuel(duel) }.padding(horizontal = 24.dp, vertical = 11.dp),
            ) {
                Box(Modifier.size(22.dp).background(Color.White.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                    Image(rememberVectorPainter(Icons.Outlined.Flag), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(13.dp))
                }
                Column(Modifier.weight(1f)) {
                    BasicText(
                        tr("Duel « %1\$s »", duel.theme), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(13.5.sp, FontWeight.SemiBold).copy(color = Color.White),
                    )
                    BasicText(tr("Ton œuvre est attendue"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                }
                BasicText(remainingUntil(duel.endsAt), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.7f)))
            }
        }
    }
}

/** « Reprendre » : les derniers brouillons et programmées ; « Tout voir › » ouvre la liste (C2). */
@Composable
private fun Resume(session: StudioSession, onOpen: (PublicationDraft) -> Unit, onAll: () -> Unit) {
    val drafts = session.center.drafts.filter { it.state != DraftState.PUBLIE }
    if (drafts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StudioLabel(tr("Reprendre"), Modifier.padding(horizontal = 24.dp).padding(top = 14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            drafts.take(6).forEach { draft ->
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.clickable(role = Role.Button) { onOpen(draft) },
                ) {
                    DraftThumb(draft, Modifier.size(36.dp, 45.dp).clip(RoundedCornerShape(6.dp)))
                    Column {
                        BasicText(
                            draft.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.widthIn(max = 120.dp),
                        )
                        DraftWhen(draft)
                    }
                }
            }
            BasicText(
                tr("Tout voir ›"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.7f)),
                modifier = Modifier.clickable(role = Role.Button, onClick = onAll).padding(vertical = 12.dp),
            )
        }
    }
}

/** Une forme de l'accueil : son nom en grand, ce qu'elle couvre dessous, son dessin à droite. */
@Composable
private fun StudioFormRow(title: String, detail: String, onClick: () -> Unit, visual: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
            .drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 24.dp, vertical = 13.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(title, style = DinizTextStyles.ui(21.sp, FontWeight.SemiBold).copy(color = Color.White, letterSpacing = (-0.3).sp))
            BasicText(detail, style = DinizTextStyles.ui(12.5.sp).copy(color = Color.White.copy(alpha = 0.55f)))
        }
        Box(Modifier.size(54.dp, 48.dp), contentAlignment = Alignment.Center) { visual() }
    }
}

/** Le petit dessin de chaque forme : deux tirages, une pellicule, un disque, une page « Aa ». */
@Composable
private fun StudioFormVisual(form: StudioForm) {
    when (form) {
        StudioForm.IMAGE -> Box(Modifier.size(54.dp, 46.dp)) {
            Box(
                Modifier.offset(x = 14.dp).size(34.dp, 42.dp).rotate(8f).clip(RoundedCornerShape(5.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF7FA4C8), Color(0xFF121B26)))),
            )
            Box(
                Modifier.offset(x = 4.dp, y = 2.dp).size(34.dp, 42.dp).clip(RoundedCornerShape(5.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFE8B27A), Color(0xFF3A2A3A))))
                    .border(1.5.dp, StudioBlack, RoundedCornerShape(5.dp)),
            )
        }
        StudioForm.FILM -> Canvas(Modifier.size(54.dp, 40.dp).clip(RoundedCornerShape(5.dp))) {
            val tones = listOf(Color(0xFFC9A27E), Color(0xFFE8B27A), Color(0xFF7FA4C8))
            val gap = 2.dp.toPx()
            val band = 4.dp.toPx()
            val w = (size.width - gap * 2) / 3
            tones.forEachIndexed { k, tone -> drawRect(tone, Offset(k * (w + gap), band), Size(w, size.height - band * 2)) }
            // Les perforations de la pellicule, en haut et en bas.
            var x = 1.dp.toPx()
            while (x < size.width) {
                drawRect(Color.White.copy(alpha = 0.5f), Offset(x, 1.dp.toPx()), Size(2.dp.toPx(), 2.dp.toPx()))
                drawRect(Color.White.copy(alpha = 0.5f), Offset(x, size.height - 3.dp.toPx()), Size(2.dp.toPx(), 2.dp.toPx()))
                x += 5.dp.toPx()
            }
        }
        StudioForm.SON -> Canvas(Modifier.size(46.dp)) {
            drawCircle(Color(0xFF1B1B1D))
            drawCircle(Color(0xFF111111), radius = size.minDimension / 2 - 7.5.dp.toPx(), style = Stroke(3.dp.toPx()))
            drawCircle(Color(0xFFE3C07A), radius = 7.dp.toPx())
        }
        StudioForm.TEXTE -> Box(Modifier.size(40.dp, 48.dp).background(Color(0xFFF2EEE6), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
            BasicText("Aa", style = DinizTextStyles.oeuvre(22.sp).copy(color = StudioBlack))
        }
    }
}

/** Le bandeau d'une entrée particulière : ce qu'on continue, le son repris, le duel. */
@Composable
internal fun StudioBanner(icon: ImageVector, kicker: String, title: String, detail: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)
            .background(Color(0xFF161618), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.size(36.dp).background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            StudioLabel(kicker)
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
            BasicText(detail, maxLines = 2, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
        }
    }
}

/** Le bandeau d'une participation de duel (C17) : anonyme jusqu'à la fin du vote. */
@Composable
internal fun StudioDuelBanner() = StudioBanner(Icons.Outlined.Flag, tr("DUEL"), tr("Ta participation"), tr("Anonyme jusqu'à la fin du vote"))

/** « Une suite » : mes fils de l'Infinite ; en ouvrir un, puis « Continuer » sur l'œuvre où le reprendre. */
@Composable
private fun StudioThreadPicker(onClose: () -> Unit) {
    val echo = LocalEcho.current
    LaunchedEffect(echo) { echo?.load() }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(StudioBlack)) {
        StudioBar("‹", tr("Une suite"), null, onLeading = onClose)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg).padding(bottom = DinizSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                tr("Ouvre un de tes fils, puis touche « Continuer » sur l'œuvre où le reprendre."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
            )
            // La création est toujours sombre : la section de mon profil aussi.
            echo?.myHandle?.let { handle -> DinizTheme(darkTheme = true) { EchoProfileSection(handle, isMine = true) } }
        }
    }
}

/** La vignette d'un brouillon : son premier original, sa page, sinon un aplat (une note pour un morceau). */
@Composable
internal fun DraftThumb(draft: PublicationDraft, modifier: Modifier) {
    Box(modifier.background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        val first = draft.media.firstOrNull()
        val url = first?.url
        val page = draft.page
        when {
            // Un film : son image de couverture (sinon la première de sa coupe), lue dans la vidéo.
            first != null && url != null && first.kind == "video" ->
                DraftVideoCover(url, if (first.edit.coverTime > 0) first.edit.coverTime else first.edit.trimStart)
            url != null -> AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // Un texte : le papier de sa première page, et « Aa » à son encre.
            page != null -> Box(Modifier.fillMaxSize().background(Color(0xFF000000 or page.paper)), contentAlignment = Alignment.Center) {
                BasicText("Aa", style = DinizTextStyles.oeuvre(15.sp).copy(color = if (page.isLightPaper) Color(0xFF16140F) else Color(0xFFF2EEE6)))
            }
            draft.habillage != null -> BasicText("♪", style = DinizTextStyles.ui(16.sp).copy(color = Color.White.copy(alpha = 0.7f)))
        }
    }
}

/** L'image d'une vidéo de brouillon à l'instant [time], tirée par la réserve d'images du montage. */
@Composable
private fun DraftVideoCover(url: String, time: Double) {
    val context = LocalContext.current
    val frames = remember { MontageFrames(context, FrameSize.THUMB) }
    val uri = remember(url) { Uri.parse(url) }
    val frame by produceState(frames.cached(uri, time), uri, time) { if (value == null) value = frames.load(uri, time) }
    frame?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}

/** Quand : la date d'une programmée (avec son horloge), sinon la dernière modification. */
@Composable
internal fun DraftWhen(draft: PublicationDraft) {
    val color = if (draft.state == DraftState.ECHEC) Color(0xFFFF8A8A) else Color.White.copy(alpha = 0.55f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (draft.state == DraftState.PROGRAMME && draft.scheduledAt != null) {
            Image(rememberVectorPainter(Icons.Outlined.Schedule), null, colorFilter = ColorFilter.tint(color), modifier = Modifier.size(10.dp))
        }
        BasicText(whenOf(draft), style = DinizTextStyles.ui(DinizFontSize.label).copy(color = color))
    }
}

internal fun whenOf(draft: PublicationDraft): String = when (draft.state) {
    DraftState.PROGRAMME -> draft.scheduledAt?.let { localPattern("EEEdHHmm").withZone(ZoneId.systemDefault()).format(it) } ?: tr("Programmée")
    DraftState.ECHEC -> tr("Échec")
    DraftState.EN_PUBLICATION -> tr("En publication")
    else -> relativeOf(draft.updatedAt)
}

/** « il y a 2 h », « hier »… dans la langue de l'app, comme la date relative de l'iPhone. */
internal fun relativeOf(at: Instant): String {
    val format = RelativeDateTimeFormatter.getInstance(Locale.getDefault())
    val last = RelativeDateTimeFormatter.Direction.LAST
    val seconds = Duration.between(at, Instant.now()).seconds.coerceAtLeast(0)
    val days = seconds / 86_400
    return when {
        seconds < 60 -> format.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        seconds < 3_600 -> format.format((seconds / 60).toDouble(), last, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        days < 1 -> format.format((seconds / 3_600).toDouble(), last, RelativeDateTimeFormatter.RelativeUnit.HOURS)
        days == 1L -> format.format(last, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        days < 7 -> format.format(days.toDouble(), last, RelativeDateTimeFormatter.RelativeUnit.DAYS)
        days < 30 -> format.format((days / 7).toDouble(), last, RelativeDateTimeFormatter.RelativeUnit.WEEKS)
        else -> format.format((days / 30).toDouble(), last, RelativeDateTimeFormatter.RelativeUnit.MONTHS)
    }
}

/** Un trait de séparation discret, sur toute la largeur. */
@Composable
internal fun StudioRule(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))

/** Un point blanc (les médias d'une série). */
@Composable
internal fun StudioDot(on: Boolean, size: Int = 5) = Box(Modifier.size(size.dp).background(Color.White.copy(alpha = if (on) 1f else 0.45f), CircleShape))
