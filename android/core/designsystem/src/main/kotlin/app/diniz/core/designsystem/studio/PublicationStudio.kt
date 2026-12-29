package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.i18n.localSpeed
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.RemoveModerator
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle as LayerStyle
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.creation.InAppGallery
import app.diniz.core.designsystem.creation.rememberCameraCapture
import app.diniz.core.designsystem.echo.EchoViewer
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Adjustment
import app.diniz.core.domain.displayTitle
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.DraftState
import app.diniz.core.domain.FilterPreset
import app.diniz.core.domain.Habillage
import app.diniz.core.domain.MediaEdit
import app.diniz.core.domain.ProtectedWork
import app.diniz.core.domain.PublicationAspect
import app.diniz.core.domain.PublicationDraft
import app.diniz.core.domain.TextPage
import java.time.ZoneId
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Les écrans du parcours (planches C1 à C20) : l'accueil par la forme, puis Choisir · Façonner · Raconter · Diffuser, et
 * l'aperçu avant de publier. Façonner dépend de la forme : la retouche (une image), le montage (un film), le morceau, ses
 * pistes et son habillage (un son), la page (un texte). Le retour suit toujours le même chemin.
 */
private enum class Step { CREATE, CHOOSE, PAGE, RETOUCH, MONTAGE, MORCEAU, SONS, HABILLAGE, TELL, SHARE, PREVIEW }

/**
 * Créer une publication : la forme d'abord, puis choisir, façonner, raconter, diffuser. Les originaux partent dès qu'on
 * les choisit, les retouches sont des réglages, le brouillon est gardé sur le serveur au fil de l'eau ; publier ferme
 * l'écran tout de suite (la barre en haut de l'app suit la suite).
 */
@Composable
fun PublicationStudio(
    center: PublicationCenter,
    domains: List<ArtDomain>,
    reply: StudioReply? = null,
    /** Un brouillon déjà préparé (une participation de duel) ou à reprendre ; `null` : une page blanche. */
    draft: PublicationDraft? = null,
    /** « Utiliser ce son » : la publication commence avec ce son sur sa piste. */
    sound: app.diniz.core.domain.DinizSound? = null,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    // Les domaines ouverts ; s'ils ne sont pas encore chargés, tous (le serveur reste juge).
    val salons = domains.ifEmpty { ArtDomain.entries }
    val start = remember { draft ?: if (reply != null) PublicationDraft(replyTo = reply.parentId) else PublicationDraft() }
    var session by remember {
        mutableStateOf(
            StudioSession(center, context, start).also { s ->
                s.reply = reply ?: start.replyTo.takeIf { it.isNotEmpty() }?.let { StudioReply(it, "") }
                sound?.let {
                    s.startSoundMix(it)
                    s.isUsingSound = true
                }
            },
        )
    }
    // Une participation de duel commence directement par sa forme, celle de son domaine (C17).
    var form by remember { mutableStateOf(if (start.battleId.isEmpty()) StudioForm.IMAGE else StudioForm.of(start.salon)) }
    var step by remember {
        mutableStateOf(
            when {
                start.version > 0 || start.battleId.isEmpty() -> Step.CREATE
                form == StudioForm.TEXTE -> {
                    session.draft = session.draft.withPage(session.draft.page ?: TextPage())
                    Step.PAGE
                }
                form == StudioForm.SON -> {
                    session.draft = session.draft.copy(habillage = session.draft.habillage ?: Habillage.PLATINE)
                    Step.MORCEAU
                }
                else -> Step.CHOOSE
            },
        )
    }
    val isDuel = session.draft.battleId.isNotEmpty()
    /** L'écran « Façonner » de la forme en cours. */
    fun shapeStep(): Step = when {
        session.draft.page != null -> Step.PAGE
        session.isTrack -> if (session.hasSoundMix) Step.HABILLAGE else Step.MORCEAU
        session.isMontage -> Step.MONTAGE
        else -> Step.RETOUCH
    }
    // Une création ne se referme jamais d'elle-même ; encore vide (rien de choisi ni d'écrit), après un quart d'heure dehors.
    DinizLayerEffect(if (session.isBlank) DinizLayer.READING else DinizLayer.WORK, onClose)
    LaunchedEffect(Unit) {
        center.loadFilters()
        center.refreshDrafts()
        // Un brouillon à reprendre : on retrouve ses médias et ses retouches, puis son écran « Façonner ».
        if (start.version > 0) {
            session.reopen().join()
            form = formOf(session)
            // Un remix s'ouvre au montage : l'original y est déjà, sur la piste des prises.
            if (session.draft.remixOf != null && session.draft.page == null && !session.isMontage) {
                form = StudioForm.FILM
                session.startMontage()
            }
            step = shapeStep()
        }
    }
    /** Une forme choisie à l'accueil : son écran « Choisir » (ou directement « Façonner » pour un texte, un son). */
    fun choose(chosen: StudioForm) {
        form = chosen
        when (chosen) {
            StudioForm.TEXTE -> {
                session.update { it.withPage(it.page ?: TextPage()) }
                step = Step.PAGE
            }
            StudioForm.SON -> {
                session.update { it.withPage(null).copy(habillage = it.habillage ?: Habillage.PLATINE) }
                step = Step.MORCEAU
            }
            StudioForm.IMAGE, StudioForm.FILM -> {
                if (session.draft.page != null) session.update { it.withPage(null) }
                if (session.isTrack) {
                    session.update { it.copy(habillage = null) }
                    if (!session.isUsingSound) session.removeSound()
                }
                step = Step.CHOOSE
            }
        }
    }
    /** « Suivant » au choix : un film se monte (les prises dans l'ordre) ; une série de photos se retouche. */
    fun shape() {
        if (form == StudioForm.FILM) {
            if (!session.isMontage) session.startMontage()
            step = Step.MONTAGE
        } else {
            if (session.isMontage) session.stopMontage()
            step = Step.RETOUCH
        }
    }
    /** Rouvrir un brouillon ou une programmée (Reprendre) : ses médias et ses retouches reviennent. */
    val open: (PublicationDraft) -> Unit = { reopened ->
        val next = StudioSession(center, context, reopened).also {
            if (reopened.replyTo.isNotEmpty()) it.reply = StudioReply(reopened.replyTo, "")
        }
        session = next
        next.reopen().invokeOnCompletion {
            form = formOf(next)
            step = shapeStep()
        }
    }
    /** « Ça t'attend » : un duel qui attend mon œuvre ; on part de la forme de son domaine. */
    val openDuel: (app.diniz.core.domain.Battle) -> Unit = { duel ->
        val next = StudioSession(center, context, PublicationDraft(salon = duel.domain, battleId = duel.id))
        session = next
        val shape = StudioForm.of(duel.domain)
        form = shape
        step = when (shape) {
            StudioForm.TEXTE -> {
                next.draft = next.draft.withPage(TextPage())
                Step.PAGE
            }
            StudioForm.SON -> {
                next.draft = next.draft.copy(habillage = Habillage.PLATINE)
                Step.MORCEAU
            }
            StudioForm.IMAGE, StudioForm.FILM -> Step.CHOOSE
        }
    }
    val back: () -> Unit = {
        when (step) {
            Step.CREATE -> onClose()
            Step.CHOOSE, Step.PAGE, Step.MORCEAU -> if (isDuel) onClose() else step = Step.CREATE
            Step.RETOUCH, Step.MONTAGE -> step = Step.CHOOSE
            Step.SONS -> step = Step.MORCEAU
            Step.HABILLAGE -> step = if (session.hasSoundMix) Step.SONS else Step.MORCEAU
            Step.TELL -> step = shapeStep()
            Step.SHARE -> step = Step.TELL
            Step.PREVIEW -> step = if (isDuel) Step.TELL else Step.SHARE
        }
    }
    BackHandler(onBack = back)
    Box(Modifier.fillMaxSize().background(StudioBlack).statusBarsPadding().navigationBarsPadding().dismissKeyboardOnSwipeDown()) {
        when (step) {
            Step.CREATE -> StudioCreateScreen(session, onClose, onForm = ::choose, onOpenDraft = open, onOpenDuel = openDuel)
            Step.CHOOSE -> Choose(session, form, onBack = back, onClose = onClose, onNext = ::shape)
            Step.PAGE -> StudioPageStep(session, onBack = back, onNext = { step = Step.TELL })
            Step.RETOUCH -> Retouch(session, onBack = back, onNext = { step = Step.TELL })
            Step.MONTAGE -> MontageStep(session, onBack = back, onNext = { step = Step.TELL })
            Step.MORCEAU -> MorceauStep(session, onBack = back, onNext = { step = Step.SONS })
            Step.SONS -> SongStep(session, onBack = back, onNext = { step = Step.HABILLAGE })
            Step.HABILLAGE -> HabillageStep(session, onBack = back, onNext = { step = Step.TELL })
            Step.TELL -> StudioTellStep(session, onBack = back, onNext = { step = if (isDuel) Step.PREVIEW else Step.SHARE })
            Step.SHARE -> StudioShareStep(session, salons, onBack = back, onNext = { step = Step.PREVIEW })
            Step.PREVIEW -> StudioPreviewStep(session, onBack = back, onDone = onClose)
        }
    }
}

/** La forme d'un brouillon rouvert. */
private fun formOf(session: StudioSession): StudioForm = when {
    session.draft.page != null -> StudioForm.TEXTE
    session.isTrack -> StudioForm.SON
    session.isMontage -> StudioForm.FILM
    else -> StudioForm.IMAGE
}

// ─── 1 · Choisir ───

private enum class Source { ROLL, CAMERA, FILES }

/**
 * Choisir (C3, C4, C17) : la pellicule n'arrive qu'après la forme, filtrée pour elle (les images seules pour une image,
 * « Vidéos · Tout » pour un film). Pellicule · Appareil · Fichiers ; la bande numérotée garde l'ordre de la série (ou des
 * prises), l'anneau dit où en est l'envoi de chaque original.
 */
@Composable
private fun Choose(session: StudioSession, form: StudioForm, onBack: () -> Unit, onClose: () -> Unit, onNext: () -> Unit) {
    val isDuel = session.draft.battleId.isNotEmpty()
    var videosOnly by remember { mutableStateOf(true) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { session.add(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { session.add(it) }
    val camera = rememberCameraCapture { session.add(listOf(it)) }
    Column(Modifier.fillMaxSize()) {
        val title = when {
            isDuel -> tr("Ma participation")
            form == StudioForm.FILM -> tr("Un film")
            else -> tr("Une image")
        }
        StudioBar(
            if (isDuel) tr("Fermer") else "‹", title, tr("Suivant"), enabled = session.items.isNotEmpty() && !session.isLoading,
            onLeading = if (isDuel) onClose else onBack, onTrailing = onNext,
        )
        StudioSteps(StudioStep.CHOOSE, isDuel)
        if (isDuel) StudioDuelBanner()
        // Pellicule · Appareil · Fichiers : l'appareil et les fichiers s'ouvrent, la pellicule reste dessous.
        StudioWords(Source.entries, Source.ROLL, {
            when (it) {
                Source.ROLL -> tr("Pellicule")
                Source.CAMERA -> tr("Appareil")
                Source.FILES -> tr("Fichiers")
            }
        }, { picked ->
            when (picked) {
                Source.CAMERA -> if (session.items.size < 10) camera?.invoke(form == StudioForm.FILM)
                Source.FILES -> files.launch(if (form == StudioForm.FILM) arrayOf("video/*", "image/*") else arrayOf("image/*"))
                Source.ROLL -> {}
            }
        }, Modifier.padding(horizontal = DinizSpacing.lg))
        // Tous les médias choisis, l'un après l'autre : le compteur dit lequel.
        Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(290.dp).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            if (session.items.isEmpty()) {
                BasicText(
                    if (session.isLoading) tr("Préparation…") else tr("Choisis jusqu'à 10 photos ou vidéos"),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.6f), textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    modifier = Modifier.padding(horizontal = DinizSpacing.lg),
                )
            } else {
                val pager = rememberPagerState { session.items.size }
                LaunchedEffect(session.selected) { if (pager.currentPage != session.selected && session.selected < session.items.size) pager.animateScrollToPage(session.selected) }
                LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { session.selected = it } }
                HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        session.items.getOrNull(page)?.let { item ->
                            item.preview?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                            if (item.isVideo) BasicText("▶", style = DinizTextStyles.ui(30.sp).copy(color = Color.White.copy(alpha = 0.85f)))
                        }
                    }
                }
                if (session.items.size > 1) {
                    BasicText("${pager.currentPage + 1} / ${session.items.size}", style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
                        repeat(session.items.size) { k -> StudioDot(k == pager.currentPage, 6) }
                    }
                }
            }
        }
        // La bande numérotée : l'ordre de la série (ou des prises), l'envoi de chaque original.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = DinizSpacing.lg), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                session.items.forEachIndexed { index, item ->
                    // Un appui long, puis glisser : le média change de place.
                    Box(Modifier.size(54.dp).reorderable(index, session.items.size, 62.dp, session::moveItem).clickable { session.selected = index }) {
                        item.preview?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))) }
                        if (index == session.selected) Box(Modifier.fillMaxSize().border(2.dp, Color.White, RoundedCornerShape(9.dp)))
                        Box(Modifier.padding(4.dp)) { StudioNumber(index + 1) }
                        StudioRing(if (item.uploadId.isEmpty()) 0f else session.center.uploads.progress(item.uploadId) ?: 1f, 16, Modifier.align(Alignment.BottomEnd).padding(3.dp))
                    }
                }
            }
            if (session.items.isNotEmpty()) {
                val count = session.items.size
                val note = if (form == StudioForm.FILM) {
                    val total = session.items.sumOf { if (it.isVideo) it.durationMs else 3000L }
                    tr("%1\$d prises · %2\$s", count, clockOf(total)) + "\n" + tr("montées dans l'ordre")
                } else {
                    (if (count > 1) tr("Une série de %1\$d", count) else tr("Une image")) + "\n" + tr("glisse pour l'ordre")
                }
                BasicText(
                    note, style = DinizTextStyles.ui(11.5.sp).copy(color = Color.White.copy(alpha = 0.55f), textAlign = androidx.compose.ui.text.style.TextAlign.End),
                    modifier = Modifier.padding(start = 8.dp, end = DinizSpacing.lg),
                )
            }
        }
        InAppGallery(
            chosen = session.items.mapNotNull { it.source },
            maxMedia = 10,
            onToggle = { picked ->
                val existing = session.items.firstOrNull { it.source == picked.uri }
                if (existing != null) session.remove(existing) else session.add(listOf(picked.uri))
            },
            onSystemPicker = {
                system.launch(
                    PickVisualMediaRequest(if (form == StudioForm.FILM) ActivityResultContracts.PickVisualMedia.ImageAndVideo else ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onCamera = camera?.let { open -> { video: Boolean -> open(video) } },
            cameraFull = session.items.size >= 10,
            modifier = Modifier.weight(1f),
            filter = { item -> if (form == StudioForm.FILM) !videosOnly || item.isVideo else !item.isVideo },
            trailing = {
                if (form == StudioForm.FILM) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudioWords(listOf(true, false), videosOnly, { if (it) tr("Vidéos") else tr("Tout") }, { videosOnly = it },
                            textSize = DinizFontSize.body, spacing = 16, underlineRow = false)
                        BasicText(tr("une photo dure 3 s"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                    }
                } else {
                    BasicText(tr("jusqu'à 10"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                }
            },
        )
    }
}

// ─── 2 · Retoucher ───

private enum class Tool(val label: String) {
    CUT(tr("Couper")), COVER(tr("Couverture")), FILTERS(tr("Filtres")), ADJUST(tr("Réglages")), CROP(tr("Recadrer")), REDRESS(tr("Redresser")),
}

/** Un texte en cours d'écriture : [layerId] nul pour un nouveau ; [layer], tel qu'il s'ouvre dans l'écran d'écriture. */
private data class Writing(val layerId: String?, val layer: TextLayer)

private val NEW_TEXT = TextLayer(text = "", style = LayerStyle.SIMPLE, font = app.diniz.core.domain.TextFont.SIMPLE)

@Composable
private fun Retouch(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    var tool by remember { mutableStateOf(Tool.FILTERS) }
    var adjustment by remember { mutableStateOf(Adjustment.EXPOSURE) }
    var original by remember { mutableStateOf(false) }
    // Filtre et intensité : sur le média choisi (par défaut) ou sur tous ceux du carrousel.
    var appliesToAll by remember { mutableStateOf(false) }
    // Le texte choisi sur l'aperçu, et celui qu'on écrit (nouveau ou réécrit).
    var textSelection by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf<Writing?>(null) }
    // Redresser : la toile seule, ou avec son cadre (les deux contours trouvés).
    var redressFrame by remember { mutableStateOf(false) }
    // La musique : la note l'ouvre, la pastille montre le morceau, le passage choisi (ou les pistes) joue en boucle.
    val music = rememberStudioMusic(session)
    val item = session.current
    Column(Modifier.fillMaxSize()) {
        StudioBar("‹", tr("Façonner"), tr("Suivant"), onLeading = onBack, onTrailing = onNext)
        StudioSteps(StudioStep.SHAPE, isDuel = session.draft.battleId.isNotEmpty())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            session.items.forEachIndexed { index, it ->
                val on = index == session.selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(44.dp).reorderable(index, session.items.size, 52.dp, session::moveItem).clickable { session.selected = index },
                ) {
                    Box(Modifier.size(34.dp, 42.dp).alpha(if (on) 1f else 0.5f)) {
                        it.preview?.let { p -> Image(p.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp))) }
                        if (on) Box(Modifier.fillMaxSize().border(2.dp, Color.White, RoundedCornerShape(6.dp)))
                        Box(Modifier.padding(3.dp)) { StudioNumber(index + 1, 14) }
                    }
                    // Le filtre de chaque média, sous sa vignette : chacun peut avoir le sien.
                    BasicText(
                        it.edit.filter.ifEmpty { tr("Original") }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(8.5.sp, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 0.95f else 0.5f)),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        if (item == null) return@Column
        val tools = if (item.isVideo) listOf(Tool.CUT, Tool.COVER, Tool.FILTERS, Tool.ADJUST, Tool.CROP) else listOf(Tool.FILTERS, Tool.ADJUST, Tool.CROP, Tool.REDRESS)
        // Les outils qui montrent l'image d'origine entière : ni textes ni musique par-dessus.
        val bare = tool == Tool.CROP || tool == Tool.REDRESS
        if (tool !in tools) tool = Tool.FILTERS
        Box(
            Modifier.fillMaxWidth().height(352.dp).background(Color.White.copy(alpha = 0.04f))
                // Maintenir l'image montre l'original (à côté des textes, qui prennent leurs propres gestes).
                .pointerInput(item.key) {
                    detectTapGestures(onPress = { original = true; tryAwaitRelease(); original = false })
                },
            contentAlignment = Alignment.Center,
        ) {
            val video = item.videoUri
            when {
                // Une vidéo se lit dans l'aperçu, avec sa coupe, sa vitesse, son volume et ses couleurs (comme l'iPhone).
                item.isVideo && video != null -> StudioVideoPreview(video, item.edit, session.center.filters, Modifier.fillMaxSize())
                tool == Tool.CROP && !item.isVideo -> Cropper(session, item)
                tool == Tool.REDRESS && !item.isVideo -> StudioRedresser(session, item, session.center.filters, redressFrame)
                else -> EditedPreview(item, session.draft.aspect, session.center.filters, original)
            }
            // Les textes, comme dans une story : visibles et maniables dans tous les outils (sauf au recadrage, où
            // l'image n'est pas encore coupée) ; on les glisse, on les pince, on les touche pour les réécrire.
            if (!bare) {
                TextCanvas(
                    item.edit.texts, contentAspect(item, session.draft.aspect), editing = true, selection = textSelection,
                    onSelect = { textSelection = it }, onChange = { texts -> session.edit(item) { it.copy(texts = texts) } },
                    onEdit = { id -> item.edit.texts.firstOrNull { it.id == id }?.let { writing = Writing(id, it) } },
                    story = true,
                )
            }
            // « Aa » écrit un nouveau texte ; la note ouvre la musique.
            if (!bare) {
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    TextAddButton({ writing = Writing(null, NEW_TEXT) })
                    if (!session.isTrack) MusicNote({ music.openFromNote(session) })
                }
            }
            // La musique vaut pour toute la publication (jouée en boucle sur les photos, ou par-dessus la vidéo) : la note
            // l'ouvre, la pastille montre le morceau. Pas pour un morceau publié seul, ni pendant le recadrage (elle reste
            // pendant Redresser, où seuls le texte et la note s'effacent).
            if (!session.isTrack && tool != Tool.CROP) StudioMusicPill(music, session, Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val hint = when (tool) {
                Tool.FILTERS -> if (item.isVideo) tr("L'aperçu suit le rendu final") else tr("Maintiens l'image : l'original")
                Tool.ADJUST -> if (item.edit.touched.isEmpty()) {
                    tr("Fais glisser la règle ; deux touchers la remettent à zéro")
                } else {
                    trPlural("%1\$d réglages · un point sous chacun", "%1\$d réglage · un point sous chacun", item.edit.touched.size)
                }
                Tool.CROP -> tr("Fais glisser le cadre")
                Tool.REDRESS -> tr("Une toile, une page, une affiche prise de biais")
                Tool.CUT -> tr("Garde %1\$s → %2\$s", clockOf((item.edit.trimStart * 1000).toLong()), clockOf((trimEnd(item) * 1000).toLong()))
                Tool.COVER -> tr("Touche l'instant qui sera la couverture")
            }
            if (tool == Tool.FILTERS && session.items.size > 1) {
                // Chaque média peut avoir son filtre ; « Tous les médias » applique le même à tout le carrousel.
                StudioWords(listOf(false, true), appliesToAll, { if (it) tr("Tous les médias") else tr("Ce média") }, { all ->
                    appliesToAll = all
                    // Passer à « Tous » donne à tout le carrousel le filtre du média choisi.
                    if (all) session.items.forEach { other -> session.edit(other) { it.copy(filter = item.edit.filter, filterVersion = item.edit.filterVersion, intensity = item.edit.intensity) } }
                }, Modifier.weight(1f), textSize = DinizFontSize.caption, spacing = 16, underlineRow = false)
            } else {
                BasicText(hint, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.5f)), modifier = Modifier.weight(1f))
            }
            when {
                tool == Tool.ADJUST && item.edit.touched.isNotEmpty() -> StudioAction(tr("Réinitialiser"), primary = true) { session.edit(item) { it.copy(adjust = emptyMap()) } }
                tool == Tool.CUT -> BasicText(tr("%1\$s s sur %2\$s s", ((trimEnd(item) - item.edit.trimStart) / item.edit.speed).toInt(), item.durationMs / 1000),
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White))
            }
        }
        Column(Modifier.weight(1f)) {
            when (tool) {
                Tool.FILTERS -> FiltersPanel(session, item, appliesToAll)
                Tool.ADJUST -> AdjustPanel(session, item, adjustment) { adjustment = it }
                Tool.CROP -> CropPanel(session, item)
                Tool.REDRESS -> RedressPanel(session, item, redressFrame) { redressFrame = it }
                Tool.CUT -> CutPanel(session, item)
                Tool.COVER -> CoverPanel(session, item)
            }
        }
        StudioWords(tools, tool, { it.label }, { tool = it }, Modifier.align(Alignment.CenterHorizontally).padding(horizontal = DinizSpacing.lg, vertical = 6.dp), spacing = 26, underlineRow = false)
    }
    writing?.let { w ->
        val current = session.current
        TextEditorDialog(w.layer, textPalette(current?.preview), current?.preview) { result ->
            writing = null
            // Annulé : rien ne change. Un texte vide n'est pas gardé : un nouveau est abandonné, un ancien est retiré.
            if (current == null || result == null) return@TextEditorDialog
            val written = result.text.trim()
            if (w.layerId != null) {
                session.edit(current) { e ->
                    e.copy(
                        texts = if (written.isEmpty()) e.texts.filterNot { it.id == w.layerId } else e.texts.map {
                            if (it.id == w.layerId) {
                                it.copy(text = written, style = result.style, color = result.color, font = result.font, align = result.align, size = result.size)
                            } else {
                                it
                            }
                        },
                    )
                }
                if (written.isEmpty()) textSelection = null
            } else if (written.isNotEmpty()) {
                // Un nouveau texte garde l'endroit où l'on a touché l'image.
                val layer = TextLayer(
                    text = written, style = result.style, color = result.color, font = result.font, align = result.align, size = result.size,
                    x = w.layer.x, y = w.layer.y,
                )
                session.edit(current) { it.copy(texts = it.texts + layer) }
                textSelection = layer.id
            }
        }
    }
}

private fun trimEnd(item: StudioItem) = if (item.edit.trimEnd > 0) item.edit.trimEnd else item.durationMs / 1000.0

/** La photo (ou la couverture de la vidéo) retouchée, recalculée quand un réglage change ; l'original en maintenant. */
@Composable
internal fun EditedPreview(item: StudioItem, aspect: PublicationAspect, filters: List<FilterPreset>, original: Boolean, fills: Boolean = false) {
    var rendered by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.edit, aspect, filters.size) {
        val source = item.preview ?: return@LaunchedEffect
        val edit = item.edit
        rendered = withContext(Dispatchers.Default) { StudioLook.render(source, edit, aspect, filters, geometry = !item.isVideo) }
    }
    val shown = if (original) item.preview else rendered ?: item.preview
    shown?.let { Image(it.asImageBitmap(), if (original) tr("Image d'origine") else tr("Image retouchée"), contentScale = if (fills) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    if (item.isVideo && !fills) BasicText("▶", style = DinizTextStyles.ui(34.sp).copy(color = Color.White.copy(alpha = 0.85f)))
}

@Composable
private fun FiltersPanel(session: StudioSession, item: StudioItem, appliesToAll: Boolean) {
    var family by remember { mutableStateOf("") }
    val families = session.center.filters.map { it.family }.filter { it.isNotEmpty() }.distinct()
    val shown = if (family.isEmpty()) session.center.filters else session.center.filters.filter { it.family == family }
    // Les médias que touche un choix : le média choisi, ou tout le carrousel.
    val targets = if (appliesToAll && session.items.size > 1) session.items.toList() else listOf(item)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (families.isNotEmpty()) {
            StudioWords(listOf("") + families, family, { it.ifEmpty { tr("Tous") } }, { family = it }, Modifier.padding(horizontal = DinizSpacing.lg), textSize = DinizFontSize.body, spacing = 18, underlineRow = false)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = DinizSpacing.lg), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(listOf("" to tr("Original")) + shown.map { it.name to it.name }, key = { it.first.ifEmpty { "original" } }) { (name, label) ->
                val on = item.edit.filter == name
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(70.dp).clickable(role = Role.Button) {
                    val version = session.center.filters.firstOrNull { f -> f.name == name }?.version ?: 1
                    val intensity = if (name.isEmpty() || item.edit.filter.isEmpty()) 100 else item.edit.intensity
                    targets.forEach { target -> session.edit(target) { it.copy(filter = name, filterVersion = version, intensity = intensity) } }
                }) {
                    FilterThumb(item, name, session.center.filters)
                    BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(11.5.sp, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.55f)),
                        modifier = Modifier.padding(top = 6.dp).drawWithContent { drawContent(); if (on) drawRect(Color.White, Offset(0f, size.height), Size(size.width, 1.5.dp.toPx())) })
                }
            }
        }
        if (item.edit.filter.isNotEmpty()) StudioSlider(tr("Intensité"), item.edit.intensity.toFloat(), { v ->
            targets.filter { it.edit.filter == item.edit.filter }.forEach { target -> session.edit(target) { it.copy(intensity = v.toInt()) } }
        }, Modifier.padding(horizontal = DinizSpacing.lg))
    }
}

@Composable
private fun FilterThumb(item: StudioItem, filter: String, filters: List<FilterPreset>) {
    var thumb by remember(item.key, filter) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.key, filter, filters.size) {
        val source = item.preview ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.Default) {
            val small = Bitmap.createScaledBitmap(source, 160, (160f * source.height / source.width).toInt().coerceAtLeast(1), true)
            StudioLook.render(small, MediaEdit(filter = filter), PublicationAspect.PORTRAIT, filters)
        }
    }
    Box(Modifier.size(62.dp, 76.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f))) {
        thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun AdjustPanel(session: StudioSession, item: StudioItem, adjustment: Adjustment, onSelect: (Adjustment) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
            Adjustment.entries.forEach { a ->
                val on = a == adjustment
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(86.dp).clickable(role = Role.Tab) { onSelect(a) }) {
                    BasicText(symbol(a), style = DinizTextStyles.ui(20.sp).copy(color = Color.White.copy(alpha = if (on) 1f else 0.6f)))
                    BasicText(a.label, maxLines = 1, style = DinizTextStyles.ui(10.5.sp, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.55f)),
                        modifier = Modifier.padding(top = 4.dp).drawWithContent { drawContent(); if (on) drawRect(Color.White, Offset(0f, size.height), Size(size.width, 1.5.dp.toPx())) })
                    Box(Modifier.padding(top = 5.dp).size(4.dp).background(if (item.edit.value(a) != 0 && !on) Color.White else Color.Transparent, CircleShape))
                }
            }
        }
        StudioRuler(item.edit.value(adjustment).toFloat(), if (adjustment.isPositiveOnly) 0f..100f else -100f..100f) { v ->
            session.edit(item) { it.with(adjustment, v.toInt()) }
        }
    }
}

/** Des signes en trait, sans police d'icônes de plus. */
private fun symbol(a: Adjustment) = when (a) {
    Adjustment.EXPOSURE -> "±"
    Adjustment.BRIGHTNESS -> "☼"
    Adjustment.CONTRAST -> "◐"
    Adjustment.HIGHLIGHTS -> "◓"
    Adjustment.SHADOWS -> "◒"
    Adjustment.SATURATION -> "◍"
    Adjustment.VIBRANCE -> "◎"
    Adjustment.WARMTH -> "♨"
    Adjustment.TINT -> "◬"
    Adjustment.SHARPNESS -> "◇"
    Adjustment.STRUCTURE -> "▦"
    Adjustment.GRAIN -> "⁘"
    Adjustment.VIGNETTE -> "◌"
    Adjustment.FADE -> "≋"
}

@Composable
private fun CropPanel(session: StudioSession, item: StudioItem) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioWords(PublicationAspect.entries, session.draft.aspect, { it.label }, { aspect ->
            session.update { it.copy(aspect = aspect) }
            // Le format vaut pour tout le carrousel : chaque cadre repart du centre.
            session.items.forEach { other -> session.edit(other) { it.copy(crop = app.diniz.core.domain.Crop()) } }
        }, Modifier.padding(horizontal = DinizSpacing.lg), textSize = 14.sp, spacing = 24)
        StudioRuler(item.edit.straighten.toFloat(), -45f..45f, "°") { v -> session.edit(item) { it.copy(straighten = v.toDouble()) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg), horizontalArrangement = Arrangement.SpaceBetween) {
            StudioAction("↻ " + tr("Pivoter")) { session.edit(item) { it.copy(quarterTurns = (it.quarterTurns + 1) % 4, crop = app.diniz.core.domain.Crop()) } }
            StudioAction("⇋ " + tr("Miroir")) { session.edit(item) { it.copy(mirror = !it.mirror) } }
            StudioAction(tr("Réinitialiser"), primary = true) { session.edit(item) { it.copy(crop = app.diniz.core.domain.Crop(), straighten = 0.0, quarterTurns = 0, mirror = false) } }
        }
    }
}

/** Recadrer : l'image tournée et redressée en entier, le cadre du format par-dessus ; on fait glisser le cadre. */
@Composable
private fun Cropper(session: StudioSession, item: StudioItem) {
    var base by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.edit.quarterTurns, item.edit.mirror, item.edit.straighten, item.edit.filter, item.edit.corners, item.edit.neutral) {
        val source = item.preview ?: return@LaunchedEffect
        val edit = item.edit.copy(crop = app.diniz.core.domain.Crop())
        // L'œuvre redressée d'abord (ses coins), comme le serveur : le cadre se place sur elle.
        base = withContext(Dispatchers.Default) {
            StudioLook.colors(StudioLook.geometry(StudioLook.flatten(source, edit), edit, PublicationAspect.ORIGINAL, crop = false), edit, session.center.filters)
        }
    }
    val bitmap = base ?: return
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = minOf(boxW / bitmap.width, boxH / bitmap.height)
        val fw = bitmap.width * scale
        val fh = bitmap.height * scale
        val rect = StudioLook.cropRect(bitmap.width, bitmap.height, item.edit, session.draft.aspect)
        val frame = androidx.compose.ui.geometry.Rect(rect.left * scale, rect.top * scale, rect.right * scale, rect.bottom * scale)
        androidx.compose.foundation.Canvas(
            Modifier.size(with(androidx.compose.ui.platform.LocalDensity.current) { fw.toDp() }, with(androidx.compose.ui.platform.LocalDensity.current) { fh.toDp() })
                .pointerInput(item.key, session.draft.aspect) {
                    detectDragGestures { change, drag ->
                        if (session.draft.aspect == PublicationAspect.ORIGINAL) return@detectDragGestures
                        change.consume()
                        val c = StudioLook.cropRect(bitmap.width, bitmap.height, item.edit, session.draft.aspect)
                        val w = c.width().toDouble() / bitmap.width
                        val h = c.height().toDouble() / bitmap.height
                        val x = (c.left.toDouble() / bitmap.width + drag.x / fw).coerceIn(0.0, 1 - w)
                        val y = (c.top.toDouble() / bitmap.height + drag.y / fh).coerceIn(0.0, 1 - h)
                        session.edit(item) { it.copy(crop = app.diniz.core.domain.Crop(x, y, w, h)) }
                    }
                },
        ) {
            drawImage(bitmap.asImageBitmap(), dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
            val dim = Color.Black.copy(alpha = 0.6f)
            drawRect(dim, Offset.Zero, Size(size.width, frame.top))
            drawRect(dim, Offset(0f, frame.bottom), Size(size.width, size.height - frame.bottom))
            drawRect(dim, Offset(0f, frame.top), Size(frame.left, frame.height))
            drawRect(dim, Offset(frame.right, frame.top), Size(size.width - frame.right, frame.height))
            drawRect(Color.White.copy(alpha = 0.8f), frame.topLeft, frame.size, style = Stroke(1.dp.toPx()))
            for (k in 1..2) {
                drawLine(Color.White.copy(alpha = 0.35f), Offset(frame.left + frame.width * k / 3, frame.top), Offset(frame.left + frame.width * k / 3, frame.bottom), 1f)
                drawLine(Color.White.copy(alpha = 0.35f), Offset(frame.left, frame.top + frame.height * k / 3), Offset(frame.right, frame.top + frame.height * k / 3), 1f)
            }
        }
    }
}

@Composable
private fun CutPanel(session: StudioSession, item: StudioItem) {
    val frames = rememberFrames(item, 9)
    val duration = item.durationMs / 1000.0
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = DinizSpacing.lg)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(60.dp).clearAndSetSemantics {
                contentDescription = tr("Coupe de la vidéo")
                stateDescription = tr("De %1\$s à %2\$s", clockOf((item.edit.trimStart * 1000).toLong()), clockOf((trimEnd(item) * 1000).toLong()))
            },
        ) {
            val width = constraints.maxWidth.toFloat()
            Row(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
                frames.forEach { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxSize()) }
            }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().pointerInput(item.key) {
                detectDragGestures { change, _ ->
                    val t = (change.position.x / width * duration).coerceIn(0.0, duration)
                    val start = item.edit.trimStart
                    val end = trimEnd(item)
                    session.edit(item) {
                        if (kotlin.math.abs(t - start) < kotlin.math.abs(t - end)) it.copy(trimStart = t.coerceAtMost(end - 0.6))
                        else it.copy(trimEnd = if (t >= duration - 0.05) 0.0 else t.coerceAtLeast(start + 0.6))
                    }
                }
            }) {
                val left = (item.edit.trimStart / duration * size.width).toFloat()
                val right = (trimEnd(item) / duration * size.width).toFloat()
                drawRect(Color.Black.copy(alpha = 0.65f), Offset.Zero, Size(left, size.height))
                drawRect(Color.Black.copy(alpha = 0.65f), Offset(right, 0f), Size(size.width - right, size.height))
                drawRoundRect(Color.White, Offset(left, 0f), Size(right - left, size.height), androidx.compose.ui.geometry.CornerRadius(9f), style = Stroke(3.dp.toPx()))
                // Deux poignées blanches, un trait sombre au milieu de chacune.
                listOf(left, right).forEach { x ->
                    drawRoundRect(Color.White, Offset(x - 6.dp.toPx(), 0f), Size(12.dp.toPx(), size.height), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                    drawRoundRect(
                        StudioBlack, Offset(x - 1.dp.toPx(), (size.height - 14.dp.toPx()) / 2), Size(2.dp.toPx(), 14.dp.toPx()),
                        androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(tr("Vitesse"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)), modifier = Modifier.weight(1f))
            StudioWords(listOf(0.5, 1.0, 1.5, 2.0), item.edit.speed, { localSpeed(it) },
                { s -> session.edit(item) { it.copy(speed = s) } }, textSize = DinizFontSize.body, spacing = 18, underlineRow = false)
        }
        StudioSlider(tr("Son d'origine"), item.edit.volume.toFloat(), { v -> session.edit(item) { it.copy(volume = v.toInt()) } })
    }
}

@Composable
private fun CoverPanel(session: StudioSession, item: StudioItem) {
    val frames = rememberFrames(item, 10)
    val start = item.edit.trimStart
    val end = trimEnd(item)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        frames.forEachIndexed { k, frame ->
            // L'instant se compte dans la vidéo coupée, à sa vitesse.
            val at = (start + (end - start) * k / 9.0 - start) / item.edit.speed
            val on = kotlin.math.abs(at - item.edit.coverTime) < 0.01
            Box(Modifier.size(54.dp, 72.dp).alpha(if (on) 1f else 0.6f).clickable { session.edit(item) { it.copy(coverTime = at) } }) {
                Image(frame.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)))
                if (on) Box(Modifier.fillMaxSize().border(2.dp, Color.White, RoundedCornerShape(6.dp)))
            }
        }
    }
}

@Composable
private fun rememberFrames(item: StudioItem, count: Int): List<Bitmap> {
    val context = LocalContext.current
    var frames by remember(item.key) { mutableStateOf(emptyList<Bitmap>()) }
    LaunchedEffect(item.key) {
        val uri = item.videoUri ?: return@LaunchedEffect
        frames = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().run {
                    if (uri.scheme == "http" || uri.scheme == "https") setDataSource(uri.toString(), HashMap()) else setDataSource(context, uri)
                    val duration = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
                    (0 until count).mapNotNull { k -> getScaledFrameAtTime(duration * 1000 * (2 * k + 1) / (2 * count), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160) }
                        .also { release() }
                }
            }.getOrDefault(emptyList())
        }
    }
    return frames
}

// ─── 6 · Un morceau seul : sa page, puis son habillage ───

/** Un morceau seul, d'abord : son son et sa jaquette (facultative), ensemble ; rien ne s'ouvre tout seul. */
@Composable
private fun MorceauStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    val mix = rememberMixPlayer()
    var preparing by remember { mutableStateOf(false) }
    // Un morceau a une seule photo : les autres choisies avant (un carrousel) ne la suivent pas.
    LaunchedEffect(Unit) { session.items.drop(1).forEach { session.remove(it) } }
    val sound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            mix.stop()
            preparing = true
            scope.launch {
                session.startSoundMix(uri)
                preparing = false
            }
        }
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            session.items.toList().forEach { session.remove(it) }
            session.add(listOf(uri))
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StudioBar("‹", tr("Un morceau"), tr("Suivant"), enabled = session.hasSoundMix, onLeading = { mix.stop(); onBack() }) { mix.stop(); onNext() }
        StudioSteps(StudioStep.CHOOSE, isDuel = session.draft.battleId.isNotEmpty())
        MorceauBlock(tr("Le son")) {
            when {
                session.hasSoundMix -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.size(40.dp).background(Color.White.copy(alpha = 0.14f), CircleShape)
                            .clickable(role = Role.Button, onClickLabel = if (mix.isPlaying) tr("Arrêter l'écoute") else tr("Écouter le morceau")) { mix.toggle(session, loops = false) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            rememberVectorPainter(if (mix.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow), null,
                            colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        BasicText(session.mixLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
                        BasicText(clockOf((session.mixLength * 1000).toLong()), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)))
                    }
                    StudioAction(tr("Changer")) { sound.launch("audio/*") }
                }
                preparing -> BasicText(tr("Préparation du son…"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)), modifier = Modifier.heightIn(min = 44.dp))
                else -> StudioAction("♪ " + tr("Choisir un fichier"), primary = true) { sound.launch("audio/*") }
            }
        }
        MorceauBlock(tr("La jaquette · facultative")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                    session.items.firstOrNull()?.preview?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioAction(if (session.items.isEmpty()) tr("Choisir une photo") else tr("Changer de photo"), primary = true) {
                        photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    val first = session.items.firstOrNull()
                    if (first != null) {
                        StudioAction(tr("Retirer")) { session.remove(first) }
                    } else {
                        BasicText(tr("Sans photo : le titre du morceau"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun MorceauBlock(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StudioLabel(title)
        content()
    }
}

@Composable
private fun HabillageStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    fun stop() {
        player?.release()
        player = null
        playing = false
    }
    // Un morceau monté sur des pistes Son : on les entend mêlées.
    val mix = rememberMixPlayer()
    DisposableEffect(Unit) { onDispose { stop() } }
    val habillage = session.draft.habillage ?: Habillage.PLATINE
    val ready = if (session.hasSoundMix) session.sounds.isNotEmpty() else session.sound?.uploadId?.isNotEmpty() == true
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StudioBar("‹", tr("Façonner"), tr("Suivant"), enabled = ready, onLeading = { stop(); mix.stop(); onBack() }) { stop(); mix.stop(); onNext() }
        StudioSteps(StudioStep.SHAPE, isDuel = session.draft.battleId.isNotEmpty())
        Box(Modifier.fillMaxWidth().height(260.dp).clipToBounds().padding(horizontal = 30.dp).clickable(role = Role.Button) {
            when {
                playing || mix.isPlaying -> { stop(); mix.stop() }
                session.hasSoundMix -> mix.play(session, loops = false)
                else -> session.sound?.file?.let { f -> player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() }; playing = true }
            }
        }, contentAlignment = Alignment.Center) {
            HabillageView(habillage, session.current?.preview, null, session.draft.text, playing || mix.isPlaying)
        }
        // Les choix et l'explication sous l'aperçu, jamais sur la photo.
        Column(Modifier.padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Habillage.entries.forEach { style ->
                    val on = style == habillage
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(role = Role.Tab) { session.update { it.copy(habillage = style) } }) {
                        Box(Modifier.size(80.dp, 64.dp).then(if (on) Modifier.border(2.dp, Color.White, RoundedCornerShape(10.dp)) else Modifier).padding(3.dp)) {
                            HabillageView(style, session.current?.preview, null, session.draft.text, false)
                        }
                        BasicText(style.label, style = DinizTextStyles.ui(11.5.sp, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.6f)), modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            BasicText(
                when (habillage) {
                    Habillage.PLATINE -> tr("Le disque tourne pendant l'écoute et s'arrête en pause. Ta photo est l'étiquette, au centre du vinyle : elle tourne avec lui. Sans photo, l'étiquette porte le titre du morceau.")
                    Habillage.MAGNETO -> tr("Les bobines tournent pendant l'écoute. Ta photo est au centre des bobines ; sans photo, le titre du morceau.")
                    Habillage.POCHETTE -> tr("Ta photo devient la pochette ; le disque en sort et tourne pendant l'écoute. Sans photo, la pochette porte le titre du morceau.")
                    Habillage.ONDE -> tr("Des barres suivent la musique, sur ta photo assombrie ; sans photo, sur un fond sombre.")
                },
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
            )
        }
    }
}

// ─── 5 · Reprendre : brouillons et programmées (C2) ───

/** Mes programmées, mes brouillons et mes publications à réessayer : on les reprend, on les reprogramme, on les annule. */
@Composable
fun DraftsScreen(center: PublicationCenter, onClose: () -> Unit, onOpen: (PublicationDraft) -> Unit) {
    LaunchedEffect(Unit) { center.refreshDrafts() }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(StudioBlack)) {
        StudioBar("‹", tr("Reprendre"), null, onLeading = onClose)
        if (center.drafts.none { it.state != DraftState.PUBLIE }) {
            Spacer(Modifier.weight(1f))
            BasicText(
                tr("Aucun brouillon. Ce que tu commences se garde ici, même sur un autre appareil."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.6f), textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                modifier = Modifier.fillMaxWidth().padding(DinizSpacing.xl),
            )
            Spacer(Modifier.weight(1f))
            return
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = DinizSpacing.md), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf(
                tr("Programmées") to DraftState.PROGRAMME, tr("Brouillons") to DraftState.BROUILLON,
                tr("À réessayer") to DraftState.ECHEC, tr("En publication") to DraftState.EN_PUBLICATION,
            ).forEach { (title, state) ->
                val list = center.drafts.filter { it.state == state }
                if (list.isNotEmpty()) Column {
                    StudioLabel(title, Modifier.padding(horizontal = DinizSpacing.lg).padding(bottom = 6.dp))
                    list.forEach { draft -> DraftRow(center, draft, onOpen) }
                }
            }
            BasicText(
                tr("Tout est gardé sur le serveur, sur tous tes appareils. Un brouillon s'efface 30 jours après sa dernière modification."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                modifier = Modifier.padding(horizontal = DinizSpacing.lg),
            )
        }
    }
}

@Composable
private fun DraftRow(center: PublicationCenter, draft: PublicationDraft, onOpen: (PublicationDraft) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
            .drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(horizontal = DinizSpacing.lg, vertical = 10.dp),
    ) {
        DraftThumb(draft, Modifier.size(48.dp, 60.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                draft.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(14.5.sp, FontWeight.SemiBold).copy(color = Color.White),
            )
            DraftWhen(draft)
            if (draft.state == DraftState.ECHEC && draft.failure.isNotEmpty()) {
                BasicText(draft.failure, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                when (draft.state) {
                    DraftState.PROGRAMME -> {
                        StudioAction(tr("Modifier"), primary = true) { onOpen(draft) }
                        StudioAction(tr("Publier tout de suite")) { center.publishNow(draft) }
                        StudioAction(tr("Annuler")) { center.unschedule(draft.id) }
                    }
                    DraftState.ECHEC -> {
                        StudioAction(tr("Réessayer"), primary = true) { center.retry(draft.id) }
                        StudioAction(tr("Ouvrir")) { onOpen(draft) }
                    }
                    DraftState.BROUILLON -> {
                        StudioAction(tr("Reprendre"), primary = true) { onOpen(draft) }
                        StudioAction(tr("Supprimer")) { center.delete(draft.id) }
                    }
                    else -> {}
                }
            }
        }
    }
}

// ─── 4 · La barre de publication, puis « En ligne » (C16) ───

/**
 * En haut de l'app, d'un onglet à l'autre : « Publication en cours · 62 % », puis « En ligne · titre · Voir › », ou
 * « Échec · Réessayer ». Toucher « En ligne » ouvre la feuille « Ton œuvre est en ligne. ».
 */
@Composable
fun PublicationBanner(modifier: Modifier = Modifier) {
    val center = LocalPublications.current ?: return
    var online by remember { mutableStateOf<TrackedPublication?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var continuing by remember { mutableStateOf<TrackedPublication?>(null) }
    center.tracked.firstOrNull()?.let { entry ->
        val published = entry.state == DraftState.PUBLIE
        Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp)
                .background(Color(0xF51A1A1D), RoundedCornerShape(14.dp))
                .clickable(enabled = entry.state != DraftState.EN_PUBLICATION, role = if (published) Role.Button else null) {
                    if (published) online = entry
                    center.dismiss(entry.id)
                }
                .drawWithContent {
                    drawContent()
                    if (entry.state == DraftState.EN_PUBLICATION) {
                        val y = size.height - 1.dp.toPx()
                        drawLine(Color.White, Offset(14.dp.toPx(), y), Offset(14.dp.toPx() + (size.width - 28.dp.toPx()) * entry.progress, y), 2.dp.toPx())
                    }
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(Modifier.size(28.dp, 34.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.15f))) {
                entry.thumbnail?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            val headline = when (entry.state) {
                DraftState.PUBLIE -> androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(tr("En ligne"))
                    pop()
                    if (entry.title.isNotEmpty()) append(" · " + entry.title)
                }
                DraftState.ECHEC -> androidx.compose.ui.text.AnnotatedString(tr("Échec"))
                else -> androidx.compose.ui.text.AnnotatedString(tr("Publication en cours · %1\$s %%", (entry.progress * 100).toInt()))
            }
            BasicText(
                headline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.body, if (published) FontWeight.Normal else FontWeight.SemiBold).copy(color = Color.White),
                modifier = Modifier.weight(1f),
            )
            when (entry.state) {
                DraftState.ECHEC -> StudioAction(tr("Réessayer"), primary = true) { center.retry(entry.id) }
                DraftState.PUBLIE -> BasicText(tr("Voir ›"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
                else -> StudioRing(entry.progress, 18)
            }
        }
    }
    online?.let { entry ->
        OnlineSheet(
            center, entry,
            onView = { online = null; viewing = entry.contentId },
            onContinue = { online = null; continuing = entry },
            onClose = { online = null },
        )
    }
    viewing?.let { id -> EchoViewer(id) { viewing = null } }
    continuing?.let { entry ->
        val domains = LocalEcho.current?.domains.orEmpty()
        Dialog(onDismissRequest = { continuing = null }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            PublicationStudio(center, domains, reply = StudioReply(entry.contentId, entry.title)) { continuing = null }
        }
    }
}

/**
 * « Ton œuvre est en ligne. » (C16) : où elle paraît, sa protection, qui a été prévenu de son crédit ; puis Voir et
 * Continuer dans l'Infinite.
 */
@Composable
private fun OnlineSheet(center: PublicationCenter, entry: TrackedPublication, onView: () -> Unit, onContinue: () -> Unit, onClose: () -> Unit) {
    var protection by remember { mutableStateOf<ProtectedWork?>(null) }
    // « Partager » : la feuille « Envoyer à… » de la messagerie, quand l'app la fournit.
    val workShare = app.diniz.core.designsystem.component.LocalWorkShare.current
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(entry.contentId) {
        // Sans registre KHIS Rights sur le serveur, rien n'est protégé : on n'en dit rien.
        if (entry.contentId.isEmpty() || runCatching { center.repository.protection() }.getOrNull()?.isAvailable != true) return@LaunchedEffect
        protection = runCatching { center.repository.protection(entry.contentId) }.getOrNull()
    }
    val where = when {
        entry.replyTo.isNotEmpty() -> tr("Dans ton fil Infinite")
        entry.salon != null -> tr("Dans le Général et ton profil · %1\$s", entry.salon.label)
        else -> tr("Dans le Général et ton profil")
    }
    val state = protection?.state
    val protectionText = when (state) {
        ProtectedWork.State.REGISTERED -> tr(
            "Protégée · empreinte du %1\$s",
            protection?.registeredAt?.let {
                java.time.format.DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it)
            }.orEmpty(),
        )
        ProtectedWork.State.PENDING -> tr("Protection en cours : elle part au registre dès qu'il répond")
        ProtectedWork.State.OFF -> tr("Pas protégée (Paramètres › Protection des œuvres)")
        null -> null // rien tant qu'on ne sait pas
    }
    // La création est toujours sombre : sa feuille aussi.
    DinizTheme(darkTheme = true) {
        app.diniz.core.designsystem.component.DinizBottomPanel(onDismiss = onClose) {
            BasicText(tr("Ton œuvre est en ligne."), style = DinizTextStyles.oeuvre(30.sp).copy(color = DinizTheme.colors.textPrimary), modifier = Modifier.padding(top = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                OnlineLine(androidx.compose.material.icons.Icons.Outlined.Visibility, where)
                if (protectionText != null) {
                    OnlineLine(
                        if (state == ProtectedWork.State.OFF) androidx.compose.material.icons.Icons.Outlined.RemoveModerator else androidx.compose.material.icons.Icons.Outlined.VerifiedUser,
                        protectionText,
                    )
                }
                if (entry.credits.isNotEmpty()) {
                    // « @a, @b et @c », dans les mots de la langue de l'app.
                    val names = android.icu.text.ListFormatter.getInstance(java.util.Locale.getDefault()).format(entry.credits.map { "@$it" })
                    OnlineLine(androidx.compose.material.icons.Icons.Outlined.Group, tr("Demande de crédit envoyée à %1\$s", names))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                BasicText(
                    tr("Voir"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = DinizTheme.colors.textPrimary),
                    modifier = Modifier.clickable(role = Role.Button, onClick = onView)
                        .drawBehind { drawRect(Color.White, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx())) }
                        .padding(vertical = 8.dp),
                )
                if (workShare != null) {
                    BasicText(
                        tr("Partager"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = DinizTheme.colors.textPrimary.copy(alpha = 0.7f)),
                        modifier = Modifier.clickable(role = Role.Button) { sharing = true }.padding(vertical = 8.dp),
                    )
                }
                if (entry.replyTo.isEmpty()) {
                    BasicText(
                        tr("Continuer dans l'Infinite"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = DinizTheme.colors.textPrimary.copy(alpha = 0.7f)),
                        modifier = Modifier.clickable(role = Role.Button, onClick = onContinue).padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
    if (sharing && workShare != null) {
        workShare(app.diniz.core.designsystem.component.DinizSharedWork(id = entry.contentId, title = entry.title, creatorHandle = "")) { sharing = false }
    }
}

@Composable
private fun OnlineLine(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(DinizTheme.colors.textPrimary.copy(alpha = 0.7f)), modifier = Modifier.size(20.dp))
        BasicText(text, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textPrimary.copy(alpha = 0.7f)))
    }
}
