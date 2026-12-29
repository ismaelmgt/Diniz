package app.diniz.core.designsystem.component

import app.diniz.core.designsystem.theme.shownUrl
import app.diniz.core.designsystem.theme.thumbnailUrl

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.foundation.layout.wrapContentHeight
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.domain.tr
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Pause
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.combinedClickable
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizPreferences
import androidx.compose.ui.graphics.Shadow
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import app.diniz.core.domain.WorkMedia
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.diniz.core.designsystem.theme.DinizTheme
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.MyWorkAura
import app.diniz.core.domain.Work
import coil3.compose.AsyncImage

/**
 * Une œuvre en plein écran dans le fil : le média occupe tout, les informations et le bouton Aura par-dessus.
 * Le fond prend la couleur dominante de l'œuvre (« la couleur vient des œuvres »).
 */
/** [onCreator] ouvre le profil du créateur ; `null` quand l'œuvre est anonyme ou que le profil n'est pas accessible. */
/**
 * Une œuvre en plein écran : le média occupe tout ; par-dessus, la colonne d'actions (l'Aura, et « ••• » qui ouvre le
 * panneau de tout ce qu'on peut faire de l'œuvre),
 * le créateur, le titre, l'aura + et − avec la tendance du jour, et la progression des vidéos.
 * [why] explique pourquoi l'œuvre est proposée (exigence DSA) ; `null` masque le bouton.
 * [onCreator] ouvre le profil du créateur ; `null` quand l'œuvre est anonyme.
 */
@Composable
fun WorkPage(
    work: Work,
    isActive: Boolean,
    mine: MyWorkAura?,
    onProgress: (Double) -> Unit,
    onGive: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onFull: (MyWorkAura) -> Unit = {},
    why: String? = null,
    onCreator: (() -> Unit)? = null,
    follow: FollowAction? = null,
    /** Dans l'infini, où le portefeuille mène d'une œuvre à l'autre : tout y est comme dans le fil, sauf le signe ∞. */
    isInInfinite: Boolean = false,
    /** En attente derrière une autre œuvre (le duel) : la lecture s'arrête sans revenir au début, le carrousel garde sa page. */
    isHeld: Boolean = false,
) {
    val tapOverride = LocalWorkPageTap.current
    /** Position de lecture de la vidéo affichée (0 à 1) : elle revient à 0 à chaque tour de la boucle. */
    var position by remember(work.id) { mutableDoubleStateOf(0.0) }
    // Le doigt sur la barre de lecture : l'instant montré (0 à 1) ; et la durée de la vidéo, pour l'afficher.
    var scrub by remember(work.id) { mutableStateOf<Double?>(null) }
    var duration by remember(work.id) { mutableDoubleStateOf(0.0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Aller à un instant (0 : revenir au début) puis reprendre.
    val seek: (Double) -> Unit = { at ->
        scrub = at
        position = at
        scope.launch {
            delay(150)
            scrub = null
        }
    }
    val onPosition: (Double) -> Unit = { if (scrub == null) position = it }
    var whyVisible by remember { mutableStateOf(false) }
    var infoVisible by remember { mutableStateOf(false) }
    var textExpanded by remember(work.id) { mutableStateOf(false) }
    var bareVisible by remember { mutableStateOf(false) }
    var viewingThread by remember { mutableStateOf(false) }
    var continuing by remember { mutableStateOf(false) }
    val workInfo = LocalWorkInfo.current
    val echo = LocalEcho.current
    // Une œuvre sensible : floutée derrière son avertissement tant qu'on n'a pas choisi de la voir ; rien ne joue.
    var revealed by remember(work.id) { mutableStateOf(false) }
    val veiled = work.warning != null && !revealed
    val active = isActive && !veiled
    // L'œuvre seule par-dessus : la page se met en pause (sa vidéo ne joue pas deux fois).
    val playing = active && !bareVisible
    // Carrousel : glisser vers la droite (le fil, lui, défile vers le haut). Ses photos, ou les pages d'un texte.
    val marksCount = if (work.pages.size > 1) work.pages.size else work.gallery.size
    val pager = rememberPagerState(pageCount = { marksCount })
    val current = work.gallery.getOrNull(pager.currentPage) ?: work.media
    // La page de texte affichée (la seule, ou celle du carrousel de pages) : le fond prend son papier.
    val shownPage = work.pages.getOrNull(pager.currentPage) ?: work.page
    // La page d'une œuvre garde sa disposition dans toutes les langues : la colonne d'aura à droite, sous le pouce.
    DinizFixedLayout {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            // Une page de texte occupe tout l'écran, sur son papier ; une image se détache sur sa couleur dominante.
            .background(shownPage?.let { app.diniz.core.designsystem.studio.paperColor(it.paper) } ?: parseHexColor(current.dominantColorHex) ?: Color.Black),
    ) {
        // Son posé sur la publication : il joue en boucle tant qu'elle est à l'écran ; les vidéos se taisent alors.
        val habillage = work.habillage
        // Un morceau : les mêmes commandes qu'une vidéo (toucher : pause et muet ; appui long à gauche : ×2).
        var songPaused by remember(work.id) { mutableStateOf(false) }
        var songFast by remember(work.id) { mutableStateOf(false) }
        var songControls by remember(work.id) { mutableStateOf(false) }
        var songShown by remember(work.id) { mutableIntStateOf(0) }
        work.soundUrl?.let { url ->
            if (habillage != null) {
                // Un morceau : la barre de lecture le suit, et l'on y va où l'on veut (le début, une minute…).
                PublicationSound(
                    url, active, scrub = if (active) scrub else null,
                    onPosition = { if (scrub == null) position = it },
                    onDuration = { duration = it },
                    paused = songPaused || isHeld,
                    speed = if (songFast) 2f else 1f,
                )
            } else {
                PublicationSound(url, active, paused = isHeld)
            }
        }
        val silent = work.soundUrl != null
        // Le média, flouté quand l'œuvre est sensible (un voile opaque sur les Android qui ne savent pas flouter).
        Box(Modifier.fillMaxSize().then(if (veiled) Modifier.blur(48.dp) else Modifier)) {
            val textPage = work.page
            if (work.pages.size > 1) {
                // Un texte en plusieurs pages : il se lit comme un carrousel, page après page. Chaque page a la taille
                // exacte de l'œuvre, pour que son texte commence au même endroit qu'une page seule.
                LaunchedEffect(work.id) { onProgress(1.0) }
                HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { index ->
                    TextPageView(work.pages[index], tapOverride)
                }
            } else if (textPage != null) {
                // Un texte : la page elle-même, en plein écran sur son papier, en vrai texte (lisible, cherchable,
                // traduisible). Le nom de l'auteur est déjà en bas : la page ne le répète pas.
                LaunchedEffect(work.id) { onProgress(1.0) }
                TextPageView(textPage, tapOverride)
            } else if (habillage != null) {
                // Un morceau seul : l'app dessine son habillage ; le disque tourne pendant l'écoute. À gauche de la colonne
                // d'actions, comme sur la planche : jamais dessous.
                Box(Modifier.fillMaxSize().padding(start = 18.dp, end = 96.dp, bottom = 170.dp), contentAlignment = Alignment.Center) {
                    app.diniz.core.designsystem.studio.HabillageView(habillage, null, work.media.thumbnailUrl, work.title, active && !songPaused && !isHeld)
                }
                if (work.soundUrl != null) {
                    val context = LocalContext.current
                    LaunchedEffect(isActive) {
                        songPaused = isActive && !DinizPreferences.autoplay.allowsNow(context)
                        if (!isActive) {
                            songFast = false
                            songControls = false
                        }
                    }
                    LaunchedEffect(songShown, songPaused) {
                        if (!songPaused) {
                            delay(CONTROLS_VISIBLE_MS)
                            songControls = false
                        }
                    }
                    val togglePause: () -> Unit = {
                        songPaused = !songPaused
                        songControls = true
                        songShown++
                    }
                    Box(
                        Modifier.fillMaxSize().padding(top = 96.dp, bottom = 220.dp).pointerInput(work.id) {
                            val strip = FAST_STRIP.toPx()
                            detectTapGestures(
                                onTap = { tapOverride?.invoke() ?: togglePause() },
                                onLongPress = { at -> if (at.x < strip) songFast = true },
                                onPress = {
                                    tryAwaitRelease()
                                    songFast = false
                                },
                            )
                        }.semantics {
                            contentDescription = if (songPaused) tr("Morceau en pause") else tr("Morceau")
                            customActions = listOf(muteAction())
                        },
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = songControls || songPaused,
                            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(100)),
                            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            CenterControls(paused = songPaused, onPause = togglePause, onSound = { songShown++ })
                        }
                        if (songFast) {
                            BasicText(
                                "▶▶ 2×",
                                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                    .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.xs),
                            )
                        }
                    }
                }
            } else if (work.gallery.size > 1) {
                // La photo suivante est déjà chargée quand on glisse vers elle.
                HorizontalPager(state = pager, beyondViewportPageCount = 2, modifier = Modifier.fillMaxSize()) { page ->
                    MediaView(
                        work.gallery[page], work.altText.ifBlank { work.title }, playing && pager.currentPage == page, silent, onPosition, onProgress,
                        scrub = if (pager.currentPage == page) scrub else null, onDuration = { duration = it }, isHeld = isHeld,
                    )
                }
            } else {
                MediaView(
                    work.media, work.altText.ifBlank { work.title }, playing, silent, onPosition, onProgress,
                    scrub = scrub, onDuration = { duration = it }, isHeld = isHeld,
                )
            }
            if (veiled && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)))
            }
        }
        // Voiles haut et bas : la lisibilité des onglets et des informations, quelle que soit l'œuvre. Sur une page de
        // texte, plus courts : ils ne couvrent pas ce qui est écrit.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (work.page == null) {
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f),
                            0.18f to Color.Transparent,
                            0.5f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.75f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.3f),
                            0.1f to Color.Transparent,
                            0.74f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.7f),
                        )
                    },
                ),
        )
        if (textExpanded) {
            // Un voile léger derrière le texte déroulé ; toucher l'œuvre le replie.
            Box(
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.25f to Color.Transparent,
                            0.55f to Color.Black.copy(alpha = 0.55f),
                            1f to Color.Black.copy(alpha = 0.8f),
                        ),
                    )
                    .clickable(role = Role.Button, onClickLabel = tr("Replier le texte")) { textExpanded = false },
            )
        }
        if (veiled) SensitiveVeil(work.warning) { revealed = true }
        // La pastille ALT d'une image décrite (Paramètres › Décrire les images).
        if (DinizPreferences.showDescriptions && work.page == null && work.altText.isNotBlank() && !veiled) {
            AltBadge(work.id, work.altText)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = DinizSpacing.xl, end = DinizSpacing.xl, bottom = DinizSpacing.xxl + LocalPageBottomInset.current + LocalPageBarInset.current),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Information(
                    work, onCreator, follow, Modifier.weight(1f), expanded = textExpanded,
                    onExpand = { textExpanded = true }, onCollapse = { textExpanded = false },
                )
                Actions(
                    work, mine, onGive, onFull,
                    showMore = workInfo != null || why != null,
                    moreLabel = if (workInfo != null) tr("Plus d'actions") else tr("Pourquoi cette œuvre"),
                    onMore = { if (workInfo != null) infoVisible = true else whyVisible = true },
                )
            }
        }
        // Progression de la vidéo ou du morceau : d'un bord à l'autre de l'écran, tout en bas.
        // Au-dessus de la barre de navigation quand l'œuvre est en plein écran (visionneuse).
        if (current.kind == MediaKind.VIDEO || (habillage != null && work.soundUrl != null)) {
            ProgressBar(
                position, scrub, duration,
                onScrub = { at ->
                    if (at == null) scrub?.let { position = it }
                    scrub = at
                },
                onSeek = seek,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (LocalPageProgressInset.current ?: LocalPageBarInset.current) + LocalPageBottomInset.current),
            )
        }
        if (marksCount > 1) {
            CarouselMarks(
                pager.currentPage, marksCount, isText = work.pages.size > 1,
                Modifier.padding(bottom = LocalPageBarInset.current + LocalPageBottomInset.current),
            )
        }
    }
    }
    if (whyVisible && why != null) WhyDialog(why) { whyVisible = false }
    if (infoVisible && workInfo != null) {
        val openProfile = LocalOpenProfile.current
        val context = WorkPanelContext(
            why = why,
            follow = follow,
            // L'infini : seulement une œuvre qui a déjà un fil, hors de l'infini, jamais une participation de battle.
            openThread = if (echo != null && !isInInfinite && work.battle == null && work.continued) ({ viewingThread = true }) else null,
            // Continuer : une nouvelle suite de l'œuvre (seul l'artiste continue ; jamais une participation de battle).
            continueWork = if (echo != null && work.battle == null) ({ continuing = true }) else null,
            showBare = { bareVisible = true },
            openProfile = { handle -> openProfile.open(handle, ProfileFace.PUBLIC) },
        )
        workInfo.Show(work, context) { infoVisible = false }
    }
    if (bareVisible) WorkBareViewer(work) { bareVisible = false }
    if (viewingThread) app.diniz.core.designsystem.echo.EchoViewer(work.id) { viewingThread = false }
    if (continuing && echo != null) app.diniz.core.designsystem.echo.EchoReplyFlow(echo, work, onReplied = {}) { continuing = false }
}

/** Un média plein cadre : une image paysage s'affiche entière, une vidéo joue si la page est active. */
/** Son coupé : commun à toutes les vidéos, gardé d'une session à l'autre (Paramètres → Lecture et données). */
object VideoSound {
    var muted: Boolean
        get() = DinizPreferences.muted
        set(value) = DinizPreferences.updateMuted(value)
}

@Composable
private fun MediaView(
    media: WorkMedia, label: String, isActive: Boolean, silent: Boolean, onPosition: (Double) -> Unit, onProgress: (Double) -> Unit,
    scrub: Double? = null, onDuration: (Double) -> Unit = {}, isHeld: Boolean = false,
) {
    val tapOverride = LocalWorkPageTap.current
    when (media.kind) {
        MediaKind.IMAGE -> {
            // Verticale (4:5, 3:4, 9:16) : plein cadre. Carrée ou paysage : entière, rien n'est coupé.
            var fills by remember(media.url) { mutableStateOf(false) }
            val context = LocalContext.current
            val imageUrl = remember(media) { media.shownUrl(context) }
            AsyncImage(
                model = imageUrl,
                contentDescription = label.take(120),
                contentScale = if (fills) ContentScale.Crop else ContentScale.Fit,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    fills = size.width > 0 && size.height / size.width >= 1.2f
                },
                modifier = Modifier.fillMaxSize(),
            )
            // Les textes qui n'apparaissent qu'un temps : dessinés pendant qu'on regarde la photo.
            if (media.texts.isNotEmpty() && media.width > 0 && media.height > 0) {
                TimedTextsOverlay(media.texts, media.width.toDouble() / media.height, fills, isActive)
            }
            LaunchedEffect(media.url) { onProgress(1.0) }
            if (silent) {
                var controls by remember(media.url) { mutableStateOf(false) }
                var shown by remember(media.url) { mutableIntStateOf(0) }
                LaunchedEffect(shown) {
                    delay(CONTROLS_VISIBLE_MS)
                    controls = false
                }
                Box(
                    Modifier.fillMaxSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            val tap = tapOverride
                            if (tap != null) tap() else { controls = true; shown++ }
                        }
                        .semantics { customActions = listOf(muteAction()) },
                ) {
                    if (controls) CenterControls(paused = null, onPause = {}, onSound = { shown++ }, Modifier.align(Alignment.Center))
                }
            }
        }
        MediaKind.VIDEO -> {
            // Un toucher met en pause ou relance, et montre au centre la petite pause avec le son juste au-dessus ;
            // pendant la lecture, ils s'effacent presque aussitôt. Maintenir le doigt tout à gauche lit en ×2.
            var paused by remember(media.url) { mutableStateOf(false) }
            var fast by remember(media.url) { mutableStateOf(false) }
            var controls by remember(media.url) { mutableStateOf(false) }
            var shown by remember(media.url) { mutableIntStateOf(0) }
            LaunchedEffect(shown, paused) {
                if (!paused) {
                    delay(CONTROLS_VISIBLE_MS)
                    controls = false
                }
            }
            val togglePause: () -> Unit = {
                paused = !paused
                controls = true
                shown++
            }
            val context = LocalContext.current
            // Lecture automatique selon le réglage (toujours, Wi‑Fi, jamais) : sinon la vidéo attend un toucher.
            LaunchedEffect(isActive) {
                paused = isActive && !DinizPreferences.autoplay.allowsNow(context)
                if (!isActive) {
                    fast = false
                    controls = false
                }
            }
            // La zone de toucher laisse libres le haut (onglets, retour) et le bas (texte, aura, barre de lecture).
            val barInset = LocalPageBarInset.current
            Box(Modifier.fillMaxSize()) {
                val context = LocalContext.current
                val videoUrl = remember(media) { media.shownUrl(context) }
                LoopingVideo(
                    url = videoUrl, isActive = isActive, onProgress = onProgress,
                    isPaused = paused || isHeld, isMuted = VideoSound.muted || silent, speed = if (fast) 2f else 1f, onPosition = onPosition,
                    scrub = scrub, onDuration = onDuration,
                )
                Box(
                    Modifier.fillMaxSize().padding(top = 96.dp, bottom = 220.dp + barInset).pointerInput(media.url) {
                        // Bande étroite tout à gauche : l'appui maintenu y lit en ×2 ; ailleurs, il ne change rien.
                        val strip = FAST_STRIP.toPx()
                        detectTapGestures(
                            onTap = { tapOverride?.invoke() ?: togglePause() },
                            onLongPress = { position -> if (position.x < strip) fast = true },
                            onPress = {
                                tryAwaitRelease()
                                fast = false
                            },
                        )
                    }.semantics {
                        contentDescription = if (paused) tr("Vidéo en pause") else tr("Vidéo")
                        customActions = listOf(muteAction())
                    },
                )
                // Apparition franche, disparition en fondu court.
                androidx.compose.animation.AnimatedVisibility(
                    visible = controls || paused,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(100)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    CenterControls(paused = paused, onPause = togglePause, onSound = { shown++ })
                }
                if (fast) {
                    BasicText(
                        "▶▶ 2×",
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 104.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.xs),
                    )
                }
            }
        }
    }
}

/** Temps d'affichage des commandes du centre pendant la lecture (en pause, elles restent). */
private const val CONTROLS_VISIBLE_MS = 800L

/** La pastille ALT d'une image décrite : la toucher affiche la description, la retoucher la referme. */
@Composable
private fun AltBadge(workId: String, altText: String) {
    var shown by remember(workId) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(top = 104.dp, end = 12.dp), contentAlignment = Alignment.TopEnd) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        role = Role.Button, onClickLabel = tr("Description de l'image"),
                    ) { shown = !shown }
                    .semantics { contentDescription = tr("Description de l'image") },
            ) {
                BasicText(
                    "ALT",
                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = Color.White, letterSpacing = 1.sp),
                    modifier = Modifier.background(Color.Black.copy(alpha = if (shown) 0.8f else 0.55f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = shown,
                enter = androidx.compose.animation.fadeIn(tween(200)),
                exit = androidx.compose.animation.fadeOut(tween(200)),
            ) {
                BasicText(
                    altText,
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White),
                    modifier = Modifier.widthIn(max = 300.dp)
                        .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(DinizRadius.md))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { shown = false }
                        .padding(DinizSpacing.md),
                )
            }
        }
    }
}

/** Largeur de la bande, tout à gauche, où un appui maintenu lit la vidéo en ×2. */
private val FAST_STRIP = 56.dp

/** Couper ou remettre le son, pour les lecteurs d'écran. */
private fun muteAction() = CustomAccessibilityAction(if (VideoSound.muted) tr("Remettre le son") else tr("Couper le son")) {
    VideoSound.muted = !VideoSound.muted
    true
}

/**
 * Au centre : le son, et pour une vidéo la petite pause (ou la lecture) juste en dessous.
 * [paused] vaut `null` pour une photo avec un son (pas de pause) ; [onSound] relance le délai d'effacement.
 */
@Composable
private fun CenterControls(paused: Boolean?, onPause: () -> Unit, onSound: () -> Unit, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = modifier) {
        val muted = VideoSound.muted
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                .clickable(role = Role.Button, onClickLabel = if (muted) tr("Remettre le son") else tr("Couper le son")) {
                    VideoSound.muted = !muted
                    onSound()
                },
        ) {
            Image(
                rememberVectorPainter(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp), null,
                colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp),
            )
        }
        if (paused != null) Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                .clickable(role = Role.Button, onClickLabel = if (paused) tr("Lire") else tr("Mettre en pause"), onClick = onPause),
        ) {
            Image(
                rememberVectorPainter(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause), null,
                colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(30.dp),
            )
        }
    }
}

/**
 * Une page de texte, en plein écran sur son papier, en vrai texte (lisible, cherchable, traduisible), calée en haut. Le
 * nom de l'auteur est déjà en bas : la page ne le répète pas. Un toucher fait l'action demandée sur l'œuvre.
 */
@Composable
private fun TextPageView(page: app.diniz.core.domain.TextPage, tap: (() -> Unit)?) {
    Box(
        Modifier.fillMaxSize()
            .then(
                if (tap != null) {
                    Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { tap() }
                } else {
                    Modifier
                },
            )
            .padding(top = 96.dp, end = 56.dp, bottom = 170.dp),
    ) {
        app.diniz.core.designsystem.studio.StudioPagePreview(page, "", compact = false)
    }
}

/** Repères du carrousel : des points en bas, centrés sur l'œuvre, sans compteur ; ses photos ou les pages d'un texte. */
@Composable
private fun CarouselMarks(page: Int, count: Int, isText: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().semantics {
            contentDescription = if (isText) tr("Page %1\$s sur %2\$s", page + 1, count) else tr("Photo %1\$s sur %2\$s", page + 1, count)
        },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
        ) {
            repeat(count) { index ->
                Box(Modifier.size(6.dp).background(Color.White.copy(alpha = if (index == page) 1f else 0.45f), CircleShape))
            }
        }
    }
}

@Composable
private fun Information(
    work: Work,
    onCreator: (() -> Unit)?,
    follow: FollowAction?,
    modifier: Modifier,
    expanded: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
) {
    val openProfile = LocalOpenProfile.current
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = modifier) {
        work.battle?.let { BattleBanner(it) }
        // Pour toi : quelqu'un que je suis l'a relayée, ou lui a donné de l'aura.
        work.sharedBy?.let { shared -> SharedByLine(shared) { openProfile.open(shared.person.handle, ProfileFace.PUBLIC) } }
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), verticalAlignment = Alignment.CenterVertically) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (onCreator != null) Modifier.clickable(role = Role.Button, onClickLabel = tr("Ouvrir le profil"), onClick = onCreator) else Modifier,
            ) {
                DinizAvatar(work.creatorAvatarUrl, work.creatorName, 36.dp, onMedia = true)
                BasicText(
                    work.creatorName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                )
            }
            if (follow != null) FollowButton(isFollowing = follow.isFollowing, onClick = follow.onToggle, isRequested = follow.isRequested)
        }
        // Le texte de la publication, dans la typo des titres, à leur place : replié sur 2 lignes,
        // il se déroule sur place (vers le haut) et défile s'il est long.
        // Une réponse de l'écho n'a pas de texte : pas de bandeau vide.
        val isLong = work.title.length > 70 || '\n' in work.title
        if (work.title.isEmpty()) {
            Unit
        } else if (expanded) {
            // Toucher le texte déplié le referme, comme il l'a ouvert ; un appui long propose de le copier (comme l'iPhone).
            var copying by remember { mutableStateOf(false) }
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            Column(
                Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState())
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = tr("Replier le texte"),
                        onLongClickLabel = tr("Copier le texte"),
                        onLongClick = { copying = true },
                        onClick = onCollapse,
                    ),
            ) {
                BasicText(work.title, Modifier.fillMaxWidth(), style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)).paragraph())
            }
            if (copying) DinizChoicePanel(
                title = work.title.lineSequence().firstOrNull().orEmpty().take(60),
                choices = listOf(
                    DinizChoice(tr("Copier le texte"), Icons.Outlined.ContentCopy) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(work.title))
                    },
                ),
                onDismiss = { copying = false },
            )
            BasicText(
                tr("moins"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = 0.8f)),
                modifier = Modifier.clickable(role = Role.Button, onClick = onCollapse),
            )
        } else {
            Column(
                modifier = if (isLong) Modifier.clickable(role = Role.Button, onClickLabel = tr("Afficher tout le texte"), onClick = onExpand) else Modifier,
            ) {
                BasicText(
                    work.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)).paragraph(),
                )
                if (isLong) {
                    BasicText(
                        tr("plus"),
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = 0.8f)),
                    )
                }
            }
        }
        // Un remix : l'œuvre d'origine et son artiste, toujours crédités.
        work.remixOf?.let { origin ->
            RemixCreditPill(origin) { if (origin.handle.isNotEmpty()) openProfile.open(origin.handle, ProfileFace.PUBLIC) }
        }
        // Sa naissance, quand l'œuvre a des stories : celles publiées pendant qu'elle se créait.
        app.diniz.core.designsystem.genese.WorkBirthLine(work)
        // La musique de la bibliothèque libre : son crédit, toujours affiché (titre, auteur, licence).
        if (work.musicCredits.isNotEmpty()) {
            BasicText(
                "♪  " + work.musicCredits.joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(
                    color = Color.White.copy(alpha = 0.9f), shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f),
                ),
                modifier = Modifier.semantics { contentDescription = tr("Musique : %1\$s", work.musicCredits.joinToString(", ")) },
            )
        }
        // Le cachet du son à quelqu'un : le toucher ouvre la page du son (l'écouter, l'utiliser). Plusieurs sons : le
        // premier, « + N », et le toucher les montre tous.
        work.soundStamp?.let { stamp ->
            var soundOpen by remember { mutableStateOf(false) }
            val others = work.soundStamps.size - 1
            Row(
                Modifier.heightIn(min = 44.dp)
                    .clickable(role = Role.Button, onClickLabel = if (others > 0) tr("Montre les sons de cette œuvre") else tr("Ouvre la page du son")) { soundOpen = true }
                    .padding(vertical = 8.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (others > 0) tr("Sons : %1\$s", work.soundStamps.joinToString(", ") { it.label }) else tr("Son : %1\$s", stamp.label)
                    },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // La petite pochette du son d'origine.
                if (stamp.coverUrl != null) {
                    coil3.compose.AsyncImage(stamp.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.size(18.dp).clip(RoundedCornerShape(3.dp)))
                } else {
                    BasicText("♪", style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White))
                }
                BasicText(
                    stamp.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (others > 0) {
                    BasicText("+ $others", style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = 0.75f)))
                }
            }
            if (soundOpen) {
                if (others > 0) SoundStampsScreen(work.soundStamps) { soundOpen = false } else SoundScreen(stamp.id) { soundOpen = false }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), verticalAlignment = Alignment.Bottom) {
            BasicText("+ ${work.aura.plus}", style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = Color.White))
            BasicText("− ${work.aura.minus}", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.85f)))
            val today = work.aura.todayPercent
            if (today != null && today != 0.0) {
                BasicText(
                    (if (today > 0) "▲ " else "▼ ") + tr("%1\$s %% aujourd'hui", wholePercent.format(abs(today))),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = DinizTheme.colors.auraTextOnMedia),
                )
            }
            if (work.aura.contested) {
                BasicText(
                    tr("CONTESTÉ"),
                    style = DinizTextStyles.label.copy(color = Color.White),
                    modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.8f)).padding(horizontal = DinizSpacing.sm, vertical = 3.dp),
                )
            }
        }
    }
}

/**
 * Sous l'Aura : Relayer (l'œuvre d'un autre), Partager, Enregistrer, puis « ••• » qui ouvre le panneau. Mon œuvre :
 * ni relais ni enregistrement (elle va déjà à mes abonnés, elle est sur mon profil).
 */
@Composable
private fun Actions(
    work: Work,
    mine: MyWorkAura?,
    onGive: (Int) -> Unit,
    onFull: (MyWorkAura) -> Unit,
    showMore: Boolean,
    moreLabel: String,
    onMore: () -> Unit,
) {
    val relays = LocalRelays.current
    val saves = app.diniz.core.designsystem.saves.LocalSaves.current
    val workShare = LocalWorkShare.current
    val context = LocalContext.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val myHandle = LocalEcho.current?.myHandle.orEmpty()
    val isMine = myHandle.isNotEmpty() && work.creatorHandle == myHandle
    var isSharing by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
        AuraGestureButton(mine = mine, onCommit = onGive, onFull = onFull)
        if (relays != null && !isMine && work.creatorHandle.isNotEmpty() && work.battle == null) {
            val relayed = relays.isRelayed(work.id)
            ActionCircle(Icons.Outlined.Repeat, if (relayed) tr("Ne plus relayer") else tr("Relayer à mes abonnés"), isOn = relayed) {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                relays.toggle(work.id)
            }
        }
        // Partager : « Envoyer à… » de la messagerie ; sans elle, les autres apps du téléphone.
        ActionCircle(Icons.AutoMirrored.Outlined.Send, tr("Partager")) {
            if (workShare != null) {
                isSharing = true
            } else {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, tr("%1\$s sur Diniz\n%2\$s", work.creatorName, work.media.url))
                context.startActivity(android.content.Intent.createChooser(send, tr("Partager")))
            }
        }
        if (saves != null && !isMine) {
            val saved = saves.isSaved(work.id)
            // Enregistrée : le panneau propose de la ranger dans une collection ; un deuxième toucher la retire.
            ActionCircle(
                if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (saved) tr("Retirer des enregistrements") else tr("Enregistrer"),
                isOn = saved,
            ) { saves.toggle(work) }
        }
        if (showMore) ActionCircle(Icons.Filled.MoreHoriz, moreLabel, onClick = onMore)
    }
    if (isSharing && workShare != null) {
        val shared = DinizSharedWork(
            id = work.id, title = work.page?.heading ?: work.title, creatorHandle = work.creatorHandle,
            imageUrl = (if (work.media.kind == MediaKind.VIDEO) work.media.posterUrl else work.media.url)?.ifEmpty { null },
            link = work.media.url.ifEmpty { null },
        )
        workShare(shared) { isSharing = false }
    }
}

/** Bouton rond secondaire de la colonne d'actions : contour fin, icône blanche ; allumé (relayée, enregistrée), plein blanc. */
@Composable
private fun ActionCircle(icon: ImageVector, label: String, isOn: Boolean = false, onClick: () -> Unit) {
    val fill by androidx.compose.animation.animateColorAsState(
        if (isOn) Color.White else Color.Black.copy(alpha = 0.12f), androidx.compose.animation.core.tween(150), label = "fond",
    )
    val tint by androidx.compose.animation.animateColorAsState(
        if (isOn) Color.Black else Color.White, androidx.compose.animation.core.tween(150), label = "icône",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .background(fill, CircleShape)
            .border(1.dp, Color.White.copy(alpha = if (isOn) 0f else 0.25f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Image(rememberVectorPainter(icon), contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(if (isOn) 19.dp else 18.dp))
    }
}

/** Pour toi, au-dessus de l'artiste : « Sami a relayé » ou « Sami a donné de l'aura ». Un toucher ouvre son profil. */
@Composable
private fun SharedByLine(shared: app.diniz.core.domain.WorkSharedBy, onOpen: () -> Unit) {
    val isRelay = shared.kind == app.diniz.core.domain.WorkSharedBy.Kind.RELAY
    val text = if (isRelay) tr("%1\$s a relayé", shared.person.displayName) else tr("%1\$s a donné de l'aura", shared.person.displayName)
    val style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold)
        .copy(color = Color.White.copy(alpha = 0.92f), shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f))
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 28.dp)
            .clickable(role = Role.Button, onClickLabel = tr("Ouvre son profil"), onClick = onOpen)
            .semantics(mergeDescendants = true) {},
    ) {
        Image(
            rememberVectorPainter(if (isRelay) Icons.Outlined.Repeat else Icons.Filled.AutoAwesome), contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.92f)), modifier = Modifier.size(13.dp),
        )
        BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
    }
}

/** Sur une œuvre remixée, sous son texte : « Remix de @artiste · Titre » dans une pastille ; un toucher ouvre le profil d'origine. */
@Composable
private fun RemixCreditPill(origin: app.diniz.core.domain.RemixOrigin, onOpen: () -> Unit) {
    val accent = DinizTheme.colors.auraTextOnMedia
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
            .clickable(role = Role.Button, onClickLabel = tr("Ouvre le profil de l'artiste d'origine"), onClick = onOpen)
            .padding(horizontal = DinizSpacing.md)
            .semantics(mergeDescendants = true) {},
    ) {
        Image(rememberVectorPainter(Icons.Outlined.Autorenew), contentDescription = null, colorFilter = ColorFilter.tint(accent), modifier = Modifier.size(15.dp))
        RemixCreditText(origin, DinizFontSize.body, Modifier.weight(1f, fill = false))
        Image(
            rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * La barre de lecture : on la touche ou on la fait glisser pour aller à un instant (la vidéo s'arrête sous le doigt et
 * reprend au lâcher) ; elle s'épaissit et montre le temps pendant le geste.
 */
@Composable
private fun ProgressBar(
    position: Double, scrub: Double?, duration: Double, onScrub: (Double?) -> Unit, onSeek: (Double) -> Unit, modifier: Modifier = Modifier,
) {
    val target = (scrub ?: position).coerceIn(0.0, 1.0).toFloat()
    // La barre avance en continu entre deux relevés ; au retour à 0 (ou sous le doigt), elle y saute sans glisser.
    var previous by remember { mutableFloatStateOf(target) }
    val shown by animateFloatAsState(
        targetValue = target,
        animationSpec = if (target >= previous && scrub == null) tween(250, easing = LinearEasing) else snap(),
        label = "lecture",
    )
    SideEffect { previous = target }
    val scrubTo by rememberUpdatedState(onScrub)
    val thick = if (scrub == null) 2.dp else 5.dp
    BoxWithConstraints(
        modifier.fillMaxWidth().height(PROGRESS_STRIP)
            // Le geste « retour » d'Android ne part jamais de la barre : y glisser fait avancer la vidéo.
            .systemGestureExclusion()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    scrubTo((down.position.x / size.width).coerceIn(0f, 1f).toDouble())
                    drag(down.id) { change ->
                        change.consume()
                        scrubTo((change.position.x / size.width).coerceIn(0f, 1f).toDouble())
                    }
                    scrubTo(null)
                }
            }
            .semantics {
                contentDescription = tr("Lecture de la vidéo")
                stateDescription = if (duration > 0) tr("%1\$s sur %2\$s", playClock(position * duration), playClock(duration)) else "${(position * 100).toInt()} %"
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(position.toFloat().coerceIn(0f, 1f), 0f..1f)
                setProgress { value ->
                    onSeek(value.toDouble().coerceIn(0.0, 1.0))
                    true
                }
            },
    ) {
        val width = maxWidth
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(thick).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(shown).height(thick).background(Color.White))
        if (scrub != null) {
            Box(
                Modifier.align(Alignment.BottomStart).offset(x = width * shown - 7.dp, y = 4.5.dp).size(14.dp)
                    .background(Color.White, CircleShape),
            )
            if (duration > 0) {
                BasicText(
                    "${playClock(shown * duration)} / ${playClock(duration)}",
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(
                        color = Color.White, shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f),
                    ),
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = (-30).dp),
                )
            }
        }
    }
}

/**
 * Ce que fait un toucher sur l'œuvre quand l'écran qui la montre le décide (au vote d'un duel : revenir aux deux
 * œuvres) ; `null` : le toucher habituel (pause, contrôles).
 */
val LocalWorkPageTap = staticCompositionLocalOf<(() -> Unit)?> { null }

/** La hauteur de la bande où l'on touche la barre de lecture (au-dessus de son trait). */
val PROGRESS_STRIP = 26.dp

private fun playClock(seconds: Double): String {
    val value = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(value / 60, value % 60)
}

@Composable
private fun WhyDialog(text: String, onDismiss: () -> Unit) {
    DinizConfirmPanel(
        title = tr("Pourquoi cette œuvre ?"),
        lines = listOf(DinizConfirmLine(Icons.Outlined.AutoAwesome, text)),
        action = tr("Compris"),
        showsCancel = false,
        onDismiss = onDismiss,
    )
}

private val wholePercent: NumberFormat = NumberFormat.getIntegerInstance(Locale.getDefault())

/** Couleur depuis « #RRGGBB » (couleur dominante d'une œuvre), `null` si vide ou invalide. */
fun parseHexColor(hex: String): Color? {
    val digits = hex.removePrefix("#")
    if (digits.length != 6) return null
    return digits.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}

/**
 * Son d'une publication : en boucle tant qu'elle est active, coupé avec le bouton muet. Un morceau dit où il en est
 * ([onPosition], de 0 à 1) et va à l'instant que montre la barre de lecture ([scrub]) : il s'arrête sous le doigt et
 * reprend au lâcher.
 */
@Composable
private fun PublicationSound(
    url: String,
    isActive: Boolean,
    scrub: Double? = null,
    onPosition: ((Double) -> Unit)? = null,
    onDuration: ((Double) -> Unit)? = null,
    paused: Boolean = false,
    speed: Float = 1f,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    androidx.compose.runtime.DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, isActive, scrub == null, paused) {
        if (!isActive) player.seekTo(0)
        player.playWhenReady = isActive && scrub == null && !paused
    }
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(player, VideoSound.muted) { player.volume = if (VideoSound.muted) 0f else 1f }
    LaunchedEffect(player, scrub) {
        val at = scrub ?: return@LaunchedEffect
        if (player.duration > 0) player.seekTo((at * player.duration).toLong())
    }
    if (onPosition != null) {
        LaunchedEffect(player, isActive) {
            while (isActive) {
                if (player.duration > 0) {
                    onDuration?.invoke(player.duration / 1000.0)
                    onPosition((player.currentPosition.toDouble() / player.duration).coerceIn(0.0, 1.0))
                }
                kotlinx.coroutines.delay(250)
            }
        }
    }
}

/** Marge du bas à respecter par une page d'œuvre affichée en plein écran (visionneuse, sans barre d'onglets). */
val LocalPageBottomInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * Hauteur de la barre d'onglets posée sur la page (fil Général, qui passe dessous) : le texte, la barre de lecture
 * et les points du carrousel restent au-dessus.
 */
val LocalPageBarInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * Hauteur sous la barre de lecture d'une vidéo, quand elle diffère de celle du texte (l'infini : le texte monte
 * au-dessus du portefeuille, la barre reste tout en bas, comme dans le fil) ; `null` : la même que [LocalPageBarInset].
 */
val LocalPageProgressInset = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.unit.Dp?> { null }


/** Une œuvre sensible (permise, mais floutée) : l'avertissement, et « Voir l'œuvre » pour la montrer. */
@Composable
private fun SensitiveVeil(warning: String?, onReveal: () -> Unit) {
    Box(
        // Le voile prend les touchers : rien dessous ne se déclenche tant qu'on n'a pas choisi de voir.
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = 120.dp),
        ) {
            Image(
                rememberVectorPainter(Icons.Outlined.VisibilityOff), null,
                colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(28.dp),
            )
            BasicText(tr("Contenu sensible"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
            BasicText(
                when (warning) {
                    "nudite" -> tr("Cette œuvre montre de la nudité.")
                    "violence" -> tr("Cette œuvre montre des images violentes.")
                    else -> tr("Cette œuvre peut heurter.")
                },
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center),
            )
            BasicText(
                tr("Voir l'œuvre"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textDecoration = TextDecoration.Underline),
                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onReveal).wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}
