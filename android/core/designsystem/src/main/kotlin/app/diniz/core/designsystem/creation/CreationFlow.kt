package app.diniz.core.designsystem.creation

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import androidx.compose.foundation.gestures.detectTapGestures
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import app.diniz.core.domain.CreditDraft
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.diniz.core.designsystem.component.VideoThumbnail
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.montage.Chip
import app.diniz.core.designsystem.montage.ImageTrack
import app.diniz.core.designsystem.montage.MontageAspect
import app.diniz.core.designsystem.montage.MontageRenderer
import app.diniz.core.designsystem.montage.MontageSettings
import app.diniz.core.designsystem.montage.SoundStep
import app.diniz.core.designsystem.montage.cropPhoto
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.MediaUpload
import coil3.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un média de la publication en cours : photo ou vidéo, avec sa taille affichée et ses réglages. */
private data class Draft(val uri: Uri, val isVideo: Boolean, val width: Int, val height: Int, val durationMs: Long, val settings: MontageSettings)

private enum class Step { CHOOSE, EDIT, SOUND, PUBLISH }

/** Son posé sur une publication de photos ou un carrousel : un passage de 30 s, joué en boucle. */
private data class PublicationSoundDraft(val file: java.io.File, val name: String, val durationMs: Long, val levels: List<Float>, val startMs: Long = 0) {
    val endMs: Long get() = minOf(startMs + LENGTH_MS, durationMs)
    companion object { const val LENGTH_MS = 30_000L }
}

/**
 * Une réponse dans l'écho : à quoi elle répond, mon don de départ sur cette œuvre (−5 à +5), si je peux lui en donner
 * (pas sur la mienne), et l'envoi : son art (facultatif), ses médias et mon aura voulue.
 */
data class CreationReply(
    val subject: String,
    val startPoints: Int,
    val canGive: Boolean,
    val onReply: (ArtDomain?, List<MediaUpload>, Int) -> Unit,
)

/** Création d'une publication en plein écran : choisir, éditer (format, cadre, coupe, son), publier (ou répondre). */
@Composable
fun CreationFlow(
    heading: String,
    domains: List<ArtDomain>,
    actionTitle: String,
    isSending: Boolean,
    message: String?,
    maxMedia: Int,
    allowsCredits: Boolean,
    onSubmit: (ArtDomain?, String, List<MediaUpload>, List<CreditDraft>) -> Unit,
    onDismiss: () -> Unit,
    /** Réponse dans l'écho : pas de texte ; l'art (facultatif) et mon aura sur l'œuvre à laquelle je réponds. */
    reply: CreationReply? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drafts = remember { mutableStateListOf<Draft>() }
    var selected by remember { mutableStateOf(0) }
    // « Original » par défaut : rien n'est recadré tant qu'on ne choisit pas un format.
    var aspect by remember { mutableStateOf(MontageAspect.ORIGINAL) }
    var step by remember { mutableStateOf(Step.CHOOSE) }
    var text by remember { mutableStateOf("") }
    var toCreatif by remember { mutableStateOf(false) }
    var domain by remember { mutableStateOf<ArtDomain?>(null) }
    var rendering by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf<PublicationSoundDraft?>(null) }
    val credits = remember { mutableStateListOf<CreditDraft>() }
    var crediting by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf(false) }
    /** Texte alternatif : la description de l'image pour les lecteurs d'écran. */
    var altText by remember { mutableStateOf("") }
    var soundReturn by remember { mutableStateOf(Step.EDIT) }
    /** Réponse : mon aura voulue sur l'œuvre à laquelle je réponds (−5 à +5), et l'art de ma réponse. */
    var points by remember { mutableStateOf(0) }
    var replyDomain by remember { mutableStateOf<ArtDomain?>(null) }
    LaunchedEffect(reply?.startPoints) { reply?.let { points = it.startPoints } }
    val mixesIntoVideo = drafts.size == 1 && drafts[0].isVideo
    val soundName = if (mixesIntoVideo) drafts[0].settings.sound?.name else sound?.name
    val onPicked: (List<Uri>) -> Unit = { uris ->
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { uris.take(maxMedia).mapNotNull { draftOf(context, it) } }
            drafts.clear()
            drafts.addAll(loaded)
            selected = 0
        }
    }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { onPicked(listOf(it)) } }
    val multiple = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = maxMedia.coerceAtLeast(2))) { onPicked(it) }
    // Appareil : la photo ou la vidéo prise rejoint la publication ; pour un seul média, elle remplace le précédent.
    val camera = rememberCameraCapture { uri ->
        scope.launch {
            val draft = withContext(Dispatchers.IO) { draftOf(context, uri) } ?: return@launch
            if (maxMedia == 1) drafts.clear()
            if (drafts.size < maxMedia) {
                drafts.add(draft)
                selected = drafts.size - 1
            }
        }
    }
    val pick = {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        if (maxMedia > 1) multiple.launch(request) else single.launch(request)
    }
    // Galerie intégrée : un toucher ajoute le média (numéroté dans l'ordre), un deuxième le retire.
    val toggle: (GalleryItem) -> Unit = { item ->
        val index = drafts.indexOfFirst { it.uri == item.uri }
        if (index >= 0) {
            drafts.removeAt(index)
            selected = selected.coerceAtMost((drafts.size - 1).coerceAtLeast(0))
        } else if (drafts.size < maxMedia || maxMedia == 1) {
            scope.launch {
                val draft = withContext(Dispatchers.IO) { draftOf(context, item.uri) } ?: return@launch
                if (maxMedia == 1) drafts.clear()
                drafts.add(draft)
                selected = drafts.size - 1
            }
        }
    }
    val salon = if (toCreatif) domain ?: domains.firstOrNull() else null
    val publish = {
        if (!rendering) scope.launch {
            rendering = true
            error = null
            val uploads = runCatching {
                drafts.mapIndexed { index, draft ->
                    val settings = draft.settings.copy(aspect = aspect)
                    if (draft.isVideo) {
                        val file = MontageRenderer.export(context, draft.uri, settings, draft.width, draft.height)
                        MediaUpload(file.readBytes(), "oeuvre-${index + 1}.mp4", "video/mp4").also { file.delete() } // i18n: nom de fichier
                    } else {
                        val bytes = cropPhoto(context, draft.uri, aspect, settings.cropX, settings.cropY, settings) ?: error("photo")
                        MediaUpload(bytes, "oeuvre-${index + 1}.jpg", "image/jpeg") // i18n: nom de fichier
                    }
                } + listOfNotNull(
                    sound.takeIf { !mixesIntoVideo }?.let { s ->
                        val file = app.diniz.core.designsystem.montage.soundExcerpt(context, s.file, s.startMs, s.endMs - s.startMs)
                        MediaUpload(file.readBytes(), "son.m4a", "audio/mp4", isSound = true).also { file.delete() }
                    },
                )
            }
            rendering = false
            uploads.map { list ->
                // Le texte alternatif voyage avec le premier média de la publication.
                val first = list.indexOfFirst { !it.isSound }
                list.mapIndexed { i, upload -> if (i == first) MediaUpload(upload.bytes, upload.filename, upload.mimeType, upload.isSound, altText) else upload }
            }.onSuccess {
                if (reply != null) reply.onReply(replyDomain, it, if (reply.canGive) points else 0)
                else onSubmit(salon, text.trim(), it, credits.filter { c -> c.handle.isNotBlank() && c.role.isNotBlank() })
            }.onFailure { error = tr("Les médias n'ont pas pu être préparés. Réessaie.") }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Une création : jamais refermée d'elle-même.
        DinizLayerEffect(DinizLayer.WORK, onDismiss)
        BackHandler {
            when (step) {
                Step.CHOOSE -> onDismiss()
                Step.EDIT -> step = Step.CHOOSE
                Step.SOUND -> step = soundReturn
                Step.PUBLISH -> step = Step.EDIT
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).dismissKeyboardOnSwipeDown()) {
            when (step) {
                Step.CHOOSE -> Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Bar(tr("Annuler"), heading, tr("Suivant"), drafts.isNotEmpty(), onDismiss) { step = Step.EDIT }
                    // Le média choisi en grand, avec sa place dans le carrousel.
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().weight(0.9f).background(Color.White.copy(alpha = 0.06f))) {
                        val draft = drafts.getOrNull(selected)
                        if (draft == null) {
                            Note(if (maxMedia > 1) tr("Choisis jusqu'à %1\$s photos ou vidéos", maxMedia) else tr("Choisis une photo ou une vidéo"))
                        } else if (draft.isVideo) {
                            VideoThumbnail(draft.uri.toString())
                        } else {
                            AsyncImage(draft.uri, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        if (drafts.size > 1) BasicText(
                            "${selected + 1} / ${drafts.size}",
                            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White),
                            modifier = Modifier.align(Alignment.BottomStart).padding(DinizSpacing.md)
                                .background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    InAppGallery(
                        drafts.map { it.uri }, maxMedia, toggle, onSystemPicker = { pick() },
                        onCamera = camera, cameraFull = maxMedia > 1 && drafts.size >= maxMedia, modifier = Modifier.weight(1.1f),
                    )
                    if (maxMedia > 1 && drafts.isNotEmpty()) Note(
                        trPlural("%1\$d médias · l'ordre est celui des numéros", "%1\$d média · l'ordre est celui des numéros", drafts.size),
                        Modifier.fillMaxWidth().padding(DinizSpacing.sm), center = true,
                    )
                }
                Step.EDIT -> EditStep(
                    drafts = drafts, selected = selected, aspect = aspect,
                    onSelect = { selected = it }, onAspect = { aspect = it },
                    onSettings = { i, s -> drafts[i] = drafts[i].copy(settings = s) },
                    onMove = { from, to -> if (to in drafts.indices) { drafts.add(to, drafts.removeAt(from)); selected = to } },
                    onRemove = { i -> drafts.removeAt(i); selected = 0 },
                    hasSound = soundName != null,
                    onBack = { step = Step.CHOOSE }, onSound = { soundReturn = Step.EDIT; step = Step.SOUND }, onNext = { step = Step.PUBLISH },
                )
                Step.SOUND -> if (mixesIntoVideo) {
                    val draft = drafts[0]
                    SoundStep(draft.uri, draft.durationMs, draft.settings.copy(aspect = aspect), { drafts[0] = draft.copy(settings = it) }) { step = soundReturn }
                } else {
                    PublicationSoundStep(drafts.getOrNull(selected), sound, { sound = it }) { step = soundReturn }
                }
                Step.PUBLISH -> Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Bar("‹", if (reply == null) tr("Publier") else tr("Répondre"), null, false, { step = Step.EDIT }) {}
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg)) {
                        // L'aperçu à gauche (le toucher l'ouvre en plein écran), le texte et son compteur à droite.
                        Row(Modifier.padding(horizontal = DinizSpacing.lg).padding(top = DinizSpacing.sm), horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                            val first = drafts.firstOrNull()
                            Box(
                                Modifier.size(96.dp, 120.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))
                                    .clickable(role = Role.Button) { previewing = true }.semantics { contentDescription = tr("Aperçu plein écran") },
                            ) {
                                first?.let { if (it.isVideo) VideoThumbnail(it.uri.toString()) else AsyncImage(it.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                if (drafts.size > 1) BasicText(
                                    "1/${drafts.size}",
                                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            if (reply != null) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                // Une réponse n'a pas de texte : à la place, ce à quoi elle répond.
                                Note(tr("Ta réponse à"))
                                BasicText(reply.subject, maxLines = 3, style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = Color.White))
                                Note(tr("Pas de texte : ton œuvre répond."))
                            } else Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White)
                                BasicTextField(
                                    value = text, onValueChange = { text = it.take(2200) }, textStyle = style,
                                    cursorBrush = SolidColor(Color.White), minLines = 4,
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = tr("Texte de la publication") },
                                    decorationBox = { inner -> Box { if (text.isEmpty()) BasicText(tr("Écris un texte…"), style = style.copy(color = Color.White.copy(alpha = 0.4f))); inner() } },
                                )
                                Note("${text.length} / 2 200")
                            }
                        }
                        if (reply != null) {
                            // Réponse : son art, au choix (un second toucher le retire)…
                            if (domains.isNotEmpty()) Column(Modifier.padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                                BasicText(
                                    tr("SON ART"),
                                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.45f), letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp)),
                                )
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                                    domains.forEach { d -> Pill(d.label, replyDomain == d) { replyDomain = if (replyDomain == d) null else d } }
                                }
                            }
                            // … et mon aura sur l'œuvre à laquelle je réponds, par le geste à cinq crans : son sens nomme ma réponse.
                            Column(Modifier.padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                                BasicText(
                                    tr("TON AURA SUR %1\$s", reply.subject.uppercase()),
                                    maxLines = 1,
                                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.45f), letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp)),
                                )
                                if (reply.canGive) Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg), verticalAlignment = Alignment.CenterVertically) {
                                    app.diniz.core.designsystem.component.AuraGestureButton(
                                        mine = app.diniz.core.domain.MyWorkAura(points, 5), onCommit = { points = it }, onFull = {},
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        BasicText(
                                            when { points > 0 -> tr("Ta réponse la soutient"); points < 0 -> tr("Ta réponse la conteste"); else -> tr("Ta réponse, sans aura") },
                                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                                        )
                                        Note(tr("Appuie longuement, puis glisse vers le haut pour la soutenir, vers le bas pour la contester."))
                                    }
                                } else Note(tr("C'est ton œuvre : ta réponse ne lui donne pas d'aura."))
                            }
                        }
                        // Le domaine de l'œuvre : publication libre, ou un domaine choisi.
                        if (reply == null && domains.isNotEmpty()) Column(Modifier.padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                            BasicText(
                                tr("DOMAINE"),
                                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.45f), letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp)),
                            )
                            // La création est toujours sombre : la bascule prend les couleurs du thème sombre.
                            app.diniz.core.designsystem.theme.DinizTheme(darkTheme = true) {
                                app.diniz.core.designsystem.component.DinizSwitch(listOf(false, true), toCreatif, { if (it) tr("Choisir un domaine") else tr("Libre") }) { toCreatif = it }
                            }
                            Note(if (toCreatif) tr("Son aura compte dans ce domaine, et elle peut entrer en battle.") else tr("Ton profil et le fil Général."))
                            if (toCreatif) Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                                domains.forEach { d -> Pill(d.label, salon == d) { domain = d } }
                            }
                        }
                        Column {
                            if (allowsCredits) Option(
                                tr("Crédits"),
                                credits.filter { it.handle.isNotBlank() }.joinToString { "@" + it.handle.removePrefix("@") }.ifEmpty { tr("Les personnes avec qui tu as créé") },
                            ) { crediting = true }
                            Option(tr("Son"), soundName ?: tr("Ajouter un son")) { soundReturn = Step.PUBLISH; step = Step.SOUND }
                            Option(tr("Texte alternatif"), altText.ifBlank { tr("Décris l'image pour les personnes aveugles") }) { describing = true }
                            Option(tr("Aperçu dans le fil"), tr("Exactement comme on la verra")) { previewing = true }
                        }
                        (error ?: message)?.let { Box(Modifier.padding(horizontal = DinizSpacing.xl)) { Note(it) } }
                    }
                    // Une publication a besoin d'un texte ; une réponse n'en a pas.
                    val hasText = reply != null || text.isNotBlank()
                    val ready = hasText && !isSending && !rendering
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
                    val credited = credits.count { it.handle.isNotBlank() && it.role.isNotBlank() }
                    Note(
                        if (reply != null) listOf(replyDomain?.label ?: tr("Art libre"), trPlural("%1\$d médias", "%1\$d média", drafts.size)).joinToString(" · ")
                        else listOfNotNull(
                            salon?.label ?: tr("Publication libre"),
                            trPlural("%1\$d médias", "%1\$d média", drafts.size),
                            credited.takeIf { it > 0 }?.let { trPlural("%1\$d personnes créditées", "%1\$d personne créditée", it) },
                        ).joinToString(" · "),
                        Modifier.fillMaxWidth().padding(top = DinizSpacing.sm),
                        center = true,
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.md).fillMaxWidth().heightIn(min = 52.dp)
                            .background(Color.White.copy(alpha = if (hasText) 1f else 0.4f), RoundedCornerShape(DinizRadius.md))
                            .clickable(enabled = ready, role = Role.Button) { publish() },
                    ) {
                        BasicText(
                            when { rendering -> tr("Préparation…"); isSending -> tr("Envoi…"); else -> actionTitle },
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.Black),
                        )
                    }
                }
            }
            if (previewing) Preview(drafts, aspect, text.trim()) { previewing = false }
            if (crediting) CreditsPanel(credits) { crediting = false }
            if (describing) AltTextPanel(altText, { altText = it.take(1000) }) { describing = false }
        }
    }
}

/** Le média choisi en grand, un format pour tout le carrousel, la bande des médias et les outils. */
@Composable
private fun EditStep(
    drafts: List<Draft>, selected: Int, aspect: MontageAspect,
    onSelect: (Int) -> Unit, onAspect: (MontageAspect) -> Unit, onSettings: (Int, MontageSettings) -> Unit,
    onMove: (Int, Int) -> Unit, onRemove: (Int) -> Unit, hasSound: Boolean, onBack: () -> Unit, onSound: () -> Unit, onNext: () -> Unit,
) {
    var tool by remember { mutableStateOf("format") }
    val draft = drafts.getOrNull(selected) ?: return
    // Couper n'existe que pour une vidéo.
    LaunchedEffect(draft.isVideo) { if (!draft.isVideo && tool == "trim") tool = "format" }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Bar("‹", tr("Retouche"), tr("Suivant"), true, onBack, onNext)
        CroppedMedia(draft, aspect, tool == "format", Modifier.weight(1f).fillMaxWidth().padding(horizontal = DinizSpacing.md)) { onSettings(selected, it) }
        Strip(drafts, selected, onSelect, onMove)
        // Le panneau de l'outil choisi, au-dessus de la barre d'outils.
        Column(Modifier.fillMaxWidth().heightIn(min = 96.dp), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            when (tool) {
                "format" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        MontageAspect.entries.forEach { a -> Pill(a.label, a == aspect) { onAspect(a) } }
                    }
                    Note(tr("Fais glisser l'image pour la placer dans le cadre"), Modifier.align(Alignment.CenterHorizontally))
                }
                "adjust" -> Column(Modifier.padding(horizontal = DinizSpacing.xl), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    val s = draft.settings
                    AdjustSlider(tr("Lumière"), s.light) { onSettings(selected, s.copy(light = it)) }
                    AdjustSlider(tr("Contraste"), s.contrast) { onSettings(selected, s.copy(contrast = it)) }
                    AdjustSlider(tr("Couleurs"), s.colors) { onSettings(selected, s.copy(colors = it)) }
                }
                "trim" -> if (draft.isVideo) Box(Modifier.padding(horizontal = DinizSpacing.lg)) {
                    ImageTrack(draft.settings, draft.durationMs, 0) { onSettings(selected, it) }
                }
            }
        }
        // Barre d'outils : une icône ronde par outil, pleine quand il est ouvert.
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.md)) {
            Tool(tr("Format"), androidx.compose.material.icons.Icons.Outlined.Crop, tool == "format", Modifier.weight(1f)) { tool = "format" }
            if (draft.isVideo) Tool(tr("Couper"), androidx.compose.material.icons.Icons.Outlined.ContentCut, tool == "trim", Modifier.weight(1f)) { tool = "trim" }
            Tool(tr("Ajuster"), androidx.compose.material.icons.Icons.Outlined.WbSunny, tool == "adjust", Modifier.weight(1f)) { tool = "adjust" }
            Tool(tr("Son"), androidx.compose.material.icons.Icons.Outlined.MusicNote, hasSound, Modifier.weight(1f), onSound)
            if (drafts.size > 1) Tool(tr("Retirer"), androidx.compose.material.icons.Icons.Outlined.Delete, false, Modifier.weight(1f)) { onRemove(selected) }
        }
        Spacer(Modifier.height(DinizSpacing.sm))
    }
}

/** Le média dans le cadre du format : on le déplace au doigt ; la vidéo joue, coupée, comme publiée. */
@OptIn(UnstableApi::class)
@Composable
private fun CroppedMedia(draft: Draft, aspect: MontageAspect, cropping: Boolean, modifier: Modifier, onSettings: (MontageSettings) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = aspect.ratio ?: (draft.width.toFloat() / draft.height.coerceAtLeast(1))
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val (frameW, frameH) = if (boxW / boxH > ratio) boxH * ratio to boxH else boxW to boxW / ratio
        val fill = maxOf(frameW / draft.width.coerceAtLeast(1), frameH / draft.height.coerceAtLeast(1))
        val shownW = draft.width * fill
        val shownH = draft.height * fill
        val slackW = shownW - frameW
        val slackH = shownH - frameH
        var drag by remember(draft.uri) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        val s = draft.settings
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.requiredSize(with(density) { frameW.toDp() }, with(density) { frameH.toDp() }).clip(RoundedCornerShape(4.dp))
                .pointerInput(cropping, draft.uri, s.cropX, s.cropY) {
                    if (!cropping) return@pointerInput
                    detectDragGestures(
                        onDragEnd = {
                            onSettings(
                                s.copy(
                                    cropX = if (slackW > 1) (s.cropX - 2 * drag.x / slackW).coerceIn(-1f, 1f) else 0f,
                                    cropY = if (slackH > 1) (s.cropY - 2 * drag.y / slackH).coerceIn(-1f, 1f) else 0f,
                                ),
                            )
                            drag = androidx.compose.ui.geometry.Offset.Zero
                        },
                    ) { change, amount -> change.consume(); drag += amount }
                },
        ) {
            val offset = IntOffset((-s.cropX * slackW / 2 + drag.x).roundToInt(), (-s.cropY * slackH / 2 + drag.y).roundToInt())
            val size = Modifier.requiredSize(with(density) { shownW.toDp() }, with(density) { shownH.toDp() }).offset { offset }
            // Aperçu des réglages : la même matrice de couleur que la photo publiée.
            val filter = if (s.isAdjusted) androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                androidx.compose.ui.graphics.ColorMatrix(app.diniz.core.designsystem.montage.adjustMatrix(s.light, s.contrast, s.colors)),
            ) else null
            if (draft.isVideo) LiveVideo(draft, size) else AsyncImage(draft.uri, null, contentScale = ContentScale.FillBounds, colorFilter = filter, modifier = size)
            if (cropping) Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.6f)))
        }
    }
}

/** Vidéo coupée, jouée en boucle et en silence relatif (son d'origine au volume réglé). */
@OptIn(UnstableApi::class)
@Composable
private fun LiveVideo(draft: Draft, modifier: Modifier) {
    val context = LocalContext.current
    val player = remember(draft.uri) { ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, draft.settings.trimStartMs, draft.settings.trimEndMs) {
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(draft.settings.trimStartMs).setEndPositionMs(draft.settings.trimEndMs).build()
        player.setMediaItem(MediaItem.Builder().setUri(draft.uri).setClippingConfiguration(clip).build())
        player.prepare()
        player.playWhenReady = true
    }
    LaunchedEffect(draft.settings.originalVolume) { player.volume = draft.settings.originalVolume }
    AndroidView(
        factory = {
            // Une TextureView remplit le cadre et accepte un filtre de couleur, comme l'image d'une photo.
            android.view.TextureView(it).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                player.setVideoTextureView(this)
            }
        },
        // Aperçu des réglages : la même matrice de couleur que la vidéo publiée.
        update = { view ->
            val s = draft.settings
            view.setLayerPaint(
                if (s.isAdjusted) {
                    android.graphics.Paint().apply {
                        colorFilter = android.graphics.ColorMatrixColorFilter(app.diniz.core.designsystem.montage.adjustMatrix(s.light, s.contrast, s.colors))
                    }
                } else {
                    null
                },
            )
        },
        modifier = modifier,
    )
}

/** Bande des médias : toucher pour éditer ; flèches pour réordonner le média choisi. */
@Composable
private fun Strip(drafts: List<Draft>, selected: Int, onSelect: (Int) -> Unit, onMove: ((Int, Int) -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
    ) {
        if (onMove != null && drafts.size > 1) Pill("‹", false) { onMove(selected, selected - 1) }
        drafts.forEachIndexed { index, draft ->
            Box(
                Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.1f))
                    .border(if (index == selected) 2.dp else 0.dp, Color.White, RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { onSelect(index) }
                    .semantics { contentDescription = if (draft.isVideo) tr("Vidéo %1\$s", index + 1) else tr("Photo %1\$s", index + 1) },
            ) {
                if (draft.isVideo) VideoThumbnail(draft.uri.toString()) else AsyncImage(draft.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (draft.isVideo) BasicText(
                    clock(draft.settings.lengthMs),
                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.align(Alignment.BottomStart).padding(3.dp),
                )
            }
        }
        if (onMove != null && drafts.size > 1) Pill("›", false) { onMove(selected, selected + 1) }
    }
}

/** La publication en plein écran, comme dans le fil : on fait défiler le carrousel. */
@Composable
private fun Preview(drafts: List<Draft>, aspect: MontageAspect, text: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val pager = rememberPagerState { drafts.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            CroppedMedia(drafts[page], aspect, false, Modifier.fillMaxSize()) {}
        }
        BasicText(
            text, maxLines = 3,
            style = DinizTextStyles.oeuvre().copy(color = Color.White),
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f))
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(DinizSpacing.xl),
        )
        BasicText(
            "‹", style = DinizTextStyles.ui(DinizFontSize.title).copy(color = Color.White),
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(DinizSpacing.md)
                .clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = tr("Retour") }.padding(DinizSpacing.sm),
        )
    }
}

@Composable
private fun Bar(leading: String?, title: String, trailing: String?, canAdvance: Boolean, onLeading: () -> Unit, onTrailing: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = DinizSpacing.lg)) {
        Box(Modifier.width(90.dp)) {
            if (leading == "‹") Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp).background(Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(role = Role.Button, onClick = onLeading).semantics { contentDescription = tr("Retour") },
            ) {
                BasicText("‹", style = DinizTextStyles.ui(DinizFontSize.title).copy(color = Color.White))
            } else if (leading != null) BasicText(
                leading, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White),
                modifier = Modifier.clickable(role = Role.Button, onClick = onLeading),
            )
        }
        BasicText(
            title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.width(90.dp), contentAlignment = Alignment.CenterEnd) {
            if (trailing != null) BasicText(
                trailing,
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = if (canAdvance) 1f else 0.4f)),
                modifier = Modifier.clickable(enabled = canAdvance, role = Role.Button, onClick = onTrailing),
            )
        }
    }
}

@Composable
private fun Tool(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.clickable(role = Role.Tab, onClick = onClick).padding(vertical = DinizSpacing.sm),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.12f), CircleShape),
        ) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.graphics.vector.rememberVectorPainter(icon), null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (on) Color.Black else Color.White), modifier = Modifier.size(20.dp),
            )
        }
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White.copy(alpha = if (on) 1f else 0.6f)))
    }
}

/** Un réglage de -1 à 1, centré sur 0 (inchangé) ; un double toucher le remet à zéro. */
@Composable
private fun AdjustSlider(title: String, value: Float, onChange: (Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White), modifier = Modifier.weight(1f))
            BasicText(
                if (value == 0f) "0" else "%+d".format((value * 100).roundToInt()),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
            )
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(28.dp)
                .semantics { contentDescription = "$title : ${(value * 100).roundToInt()}" }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onChange(0f) }) }
                .pointerInput(Unit) {
                    detectDragGestures(onDragStart = { onChange((it.x / size.width * 2 - 1).coerceIn(-1f, 1f)) }) { change, _ ->
                        change.consume()
                        onChange((change.position.x / size.width * 2 - 1).coerceIn(-1f, 1f))
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f), CircleShape))
            Box(Modifier.offset(x = maxWidth / 2).width(1.dp).height(10.dp).background(Color.White.copy(alpha = 0.4f)))
            Box(Modifier.offset(x = maxWidth * ((value + 1) / 2) - 8.dp).size(16.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun Pill(title: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.heightIn(min = 30.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.12f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.sm),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = if (on) Color.Black else Color.White))
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier, end: Boolean = false, center: Boolean = false) {
    BasicText(
        text, modifier = modifier,
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(
            color = Color.White.copy(alpha = 0.55f),
            textAlign = when {
                center -> androidx.compose.ui.text.style.TextAlign.Center
                end -> androidx.compose.ui.text.style.TextAlign.End
                else -> androidx.compose.ui.text.style.TextAlign.Start
            },
        ),
    )
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.15f)))

private fun clock(ms: Long): String {
    val seconds = (ms / 1000.0).roundToInt()
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Lit le média choisi : photo ou vidéo, taille affichée (rotation appliquée), durée. */
private fun draftOf(context: Context, uri: Uri): Draft? = runCatching {
    val mime = context.contentResolver.getType(uri) ?: return null
    if (mime.startsWith("video/")) {
        MediaMetadataRetriever().use { r ->
            r.setDataSource(context, uri)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            val (width, height) = if (rotation % 180 != 0) h to w else w to h
            Draft(uri, true, width, height, duration, MontageSettings(0, duration))
        }
    } else {
        val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
        var size = 0 to 0
        android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            size = info.size.width to info.size.height
            decoder.setTargetSize(1, 1)
        }
        Draft(uri, false, size.first, size.second, 0L, MontageSettings(0, 0))
    }
}.getOrNull()

/**
 * Décrire l'image pour les personnes aveugles ou malvoyantes. Avec [onPublish] (le rappel avant de publier), le bouton
 * dit « Publier sans » tant que le champ est vide, « Publier » sinon, et publie ; glisser la feuille vers le bas la
 * ferme sans publier.
 */
@Composable
internal fun AltTextPanel(value: String, onChange: (String) -> Unit, onPublish: (() -> Unit)? = null, onDone: () -> Unit) {
    app.diniz.core.designsystem.component.DinizBottomPanel(onDismiss = onDone, layer = DinizLayer.WORK) {
        BasicText(tr("Décrire l'image"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary))
        BasicText(
            tr("Ce texte est lu aux personnes aveugles ou malvoyantes à la place de l'image. Décris ce qu'on y voit."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textSecondary),
        )
        app.diniz.core.designsystem.component.Field(value, { onChange(it.take(1000)) }, tr("Des vagues frappent des rochers au coucher du soleil…"), minLines = 3)
        if (onPublish != null) {
            app.diniz.core.designsystem.component.DinizPrimaryButton(
                if (value.isBlank()) tr("Publier sans") else tr("Publier"),
                onClick = {
                    onDone()
                    onPublish()
                },
            )
        } else {
            app.diniz.core.designsystem.component.DinizPrimaryButton("OK", onClick = onDone)
        }
    }
}

/** Ligne d'option : titre, détail éventuel, chevron. */
@Composable
private fun Option(title: String, detail: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.lg),
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White))
            detail?.let { Note(it) }
        }
        BasicText("›", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.45f)))
    }
}

/** Son posé sur des photos ou un carrousel : choisir le fichier, puis le passage de 30 s sur la forme d'onde. */
@Composable
private fun PublicationSoundStep(draft: Draft?, sound: PublicationSoundDraft?, onSound: (PublicationSoundDraft?) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(sound?.file, sound?.startMs) {
        val s = sound ?: return@LaunchedEffect player.stop()
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.startMs).setEndPositionMs(s.endMs).build()
        player.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(s.file)).setClippingConfiguration(clip).build())
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.prepare()
        player.playWhenReady = true
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val copy = app.diniz.core.designsystem.montage.copyToCache(context, uri)
            val length = copy?.let { app.diniz.core.designsystem.montage.audioDuration(it) } ?: 0L
            if (copy == null || length <= 0) {
                message = tr("Ce son ne peut pas être lu.")
            } else {
                message = null
                onSound(
                    PublicationSoundDraft(
                        copy, app.diniz.core.designsystem.montage.displayName(context, uri), length,
                        app.diniz.core.designsystem.montage.MontageWaveform.levels(copy, 120),
                    ),
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Bar(null, tr("Son"), "OK", true, {}) { player.pause(); onDone() }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = DinizSpacing.md).clip(RoundedCornerShape(DinizRadius.md)).background(Color.White.copy(alpha = 0.06f))) {
            draft?.let { if (it.isVideo) VideoThumbnail(it.uri.toString()) else AsyncImage(it.uri, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(horizontal = DinizSpacing.lg)) {
            if (sound != null) {
                Note(tr("%1\$s · glisse le cadre sur le passage voulu", sound.name))
                SoundWindow(sound) { onSound(sound.copy(startMs = it)) }
                Note(tr("%1\$s → %2\$s · joué en boucle sur la publication", clock(sound.startMs), clock(sound.endMs)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                Pill(tr("Mes sons"), sound != null) { pick.launch("audio/*") }
                Pill(tr("Sans son"), sound == null) { onSound(null) }
            }
            message?.let { Note(it) }
        }
        Spacer(Modifier.height(DinizSpacing.sm))
    }
}

/** Forme d'onde réelle et cadre de 30 s à faire glisser. */
@Composable
private fun SoundWindow(sound: PublicationSoundDraft, onStart: (Long) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp)) {
        val widthPx = with(density) { maxWidth.toPx() }
        val scale = widthPx / sound.durationMs.coerceAtLeast(1)
        var start by remember(sound.file) { mutableStateOf(sound.startMs.toFloat()) }
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxSize().pointerInput(sound.file, scale) {
                detectDragGestures { change, amount ->
                    change.consume()
                    start = (start + amount.x / scale).coerceIn(0f, (sound.durationMs - PublicationSoundDraft.LENGTH_MS).coerceAtLeast(0).toFloat())
                    onStart(start.toLong())
                }
            },
        ) {
            val step = size.width / sound.levels.size.coerceAtLeast(1)
            sound.levels.forEachIndexed { index, level ->
                val h = (level * size.height * 0.8f).coerceAtLeast(2f)
                drawRect(Color.White.copy(alpha = 0.4f), androidx.compose.ui.geometry.Offset(index * step, (size.height - h) / 2), androidx.compose.ui.geometry.Size((step - 1).coerceAtLeast(1f), h))
            }
            val left = sound.startMs * scale
            val width = ((sound.endMs - sound.startMs) * scale).coerceAtLeast(12f)
            drawRoundRect(Color.White.copy(alpha = 0.12f), androidx.compose.ui.geometry.Offset(left, 0f), androidx.compose.ui.geometry.Size(width, size.height), androidx.compose.ui.geometry.CornerRadius(12f))
            drawRoundRect(Color.White, androidx.compose.ui.geometry.Offset(left, 0f), androidx.compose.ui.geometry.Size(width, size.height), androidx.compose.ui.geometry.CornerRadius(12f), style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
        }
    }
}

/** Bande qui sépare les groupes d'options. */
@Composable
private fun Band() = Box(Modifier.fillMaxWidth().padding(vertical = DinizSpacing.xs).height(6.dp).background(Color.White.copy(alpha = 0.08f)))

/** Crédits de la publication : @identifiant et rôle (« au son », « à l'image »…). */
@Composable
internal fun CreditsPanel(credits: MutableList<CreditDraft>, onDone: () -> Unit) {
    LaunchedEffect(Unit) { if (credits.isEmpty()) credits.add(CreditDraft("", "")) }
    app.diniz.core.designsystem.component.DinizBottomPanel(onDismiss = onDone, layer = DinizLayer.WORK) {
        BasicText(tr("Créditer des personnes"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary))
        // Ce qu'un crédit demande : la personne créditée confirme.
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.fillMaxWidth().background(app.diniz.core.designsystem.theme.DinizTheme.colors.surface, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp),
        ) {
            app.diniz.core.designsystem.component.AuraSparkle(12.dp, Modifier.padding(top = 3.dp), brush = androidx.compose.ui.graphics.SolidColor(app.diniz.core.designsystem.theme.DinizTheme.colors.auraText))
            BasicText(
                tr("Chaque personne créditée confirme. Tant qu'elle n'a pas confirmé, son nom s'affiche en attente."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary.copy(alpha = 0.85f)),
            )
        }
        credits.forEachIndexed { index, credit ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    app.diniz.core.designsystem.component.PersonField(credit.handle, { credits[index] = credit.copy(handle = it) })
                    app.diniz.core.designsystem.component.DinizTextField(credit.role, { credits[index] = credit.copy(role = it) }, tr("rôle (au son…)"), Modifier.fillMaxWidth())
                }
                BasicText(
                    "✕", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textSecondary),
                    modifier = Modifier.clickable(role = Role.Button) { credits.removeAt(index) }.semantics { contentDescription = tr("Retirer") }.padding(DinizSpacing.sm),
                )
            }
        }
        if (credits.size < 10) BasicText(
            "+ " + tr("Ajouter une personne"),
            style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary),
            modifier = Modifier.clickable(role = Role.Button) { credits.add(CreditDraft("", "")) }.padding(vertical = DinizSpacing.sm),
        )
        app.diniz.core.designsystem.component.DinizPrimaryButton("OK", onClick = onDone)
    }
}
