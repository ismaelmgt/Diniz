package app.diniz.core.designsystem.echo

import app.diniz.core.designsystem.theme.thumbnailUrl

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizPinPanel
import app.diniz.core.designsystem.component.DinizPinMark
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import app.diniz.core.designsystem.component.DinizLayerEffect
import androidx.activity.compose.BackHandler
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import app.diniz.core.designsystem.component.AuraUndoBanner
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.LocalOpenProfile
import app.diniz.core.designsystem.component.ProfileOpener
import app.diniz.core.designsystem.component.LocalPageBarInset
import app.diniz.core.designsystem.component.LocalPageProgressInset
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.designsystem.component.VideoThumbnail
import app.diniz.core.designsystem.component.WorkPage
import app.diniz.core.designsystem.component.LocalVideosSuspended
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.designsystem.theme.InfiniteAutoFork
import app.diniz.core.designsystem.theme.InfiniteAutoPath
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import app.diniz.core.designsystem.component.shrinkToClose
import app.diniz.core.designsystem.component.PROGRESS_STRIP
import app.diniz.core.designsystem.component.parseHexColor
import app.diniz.core.designsystem.creation.CreationFlow
import app.diniz.core.designsystem.creation.CreationReply
import app.diniz.core.designsystem.label.icon
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.EchoCard
import app.diniz.core.domain.EchoGalleryItem
import app.diniz.core.domain.EchoRepository
import app.diniz.core.domain.EchoWork
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkAura
import app.diniz.core.domain.WorkMedia
import coil3.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * L'écho, partagé par toute l'app : répondre à une œuvre (depuis sa page ou le portefeuille), l'ouvrir dans l'écho,
 * et mes échos enregistrés, rangés à part des œuvres (catégorie Échos de l'onglet Enregistrés).
 */
class EchoCenter(
    private val repository: EchoRepository,
    private val scope: CoroutineScope,
    giveAura: GiveAura,
    loadMyWorkAura: LoadMyWorkAura,
    private val loadDomains: suspend () -> List<ArtDomain>,
    private val loadMyHandle: suspend () -> String?,
) {
    var isSending by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    /** Arts proposés pour une réponse. */
    var domains by mutableStateOf(emptyList<ArtDomain>())
        private set
    /** Mon identifiant : dans un portefeuille, mes réponses montrent tout de suite le sens de mon don en cours. */
    var myHandle by mutableStateOf<String?>(null)
        private set
    /** Augmente à chaque réponse publiée et à chaque don accepté : les écrans de l'écho se rechargent. */
    var changes by mutableIntStateOf(0)
        private set
    /** Aura mise à jour après un don dans l'écho (l'œuvre affichée la montre sans attendre un rechargement). */
    private var auras by mutableStateOf(emptyMap<String, WorkAura>())

    /** Don d'aura sur les œuvres ouvertes dans l'écho ; mon don de départ quand je réponds. */
    val gifts = AuraGiftSession(giveAura, loadMyWorkAura, scope) { id, aura ->
        // Don accepté : l'aura affichée suit, et l'écho se recharge (le sens de mes réponses a pu changer).
        auras = auras + (id to aura)
        changes++
    }

    /** Augmente à chaque suite publiée : mon atelier se recharge (l'œuvre continuée montre alors son Infinite). */
    var replies by mutableIntStateOf(0)
        private set
    private val published = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)
    /** Chaque suite publiée : l'œuvre continuée, puis la nouvelle suite (la visionneuse de mon profil ouvre son Infinite). */
    val publishedReplies: SharedFlow<Pair<String, String>> = published.asSharedFlow()

    /** Une réponse publiée par le parcours de création : mon don sur l'œuvre visée et l'écho se rechargent. */
    fun replied(workId: String, contentId: String = "") {
        gifts.refresh(workId)
        changes++
        replies++
        if (contentId.isNotEmpty()) published.tryEmit(workId to contentId)
    }

    /** L'œuvre telle qu'à l'écran : avec son aura à jour si je viens de lui en donner. */
    fun shown(work: Work): Work = auras[work.id]?.let { work.copy(aura = it) } ?: work

    fun load() = scope.launch {
        if (domains.isEmpty()) domains = runCatching { loadDomains() }.getOrDefault(emptyList())
        // Relu à chaque session : après un changement de compte, « mes œuvres » ne sont plus celles de l'ancien.
        runCatching { loadMyHandle() }.getOrNull()?.let { myHandle = it }
    }

    suspend fun mothers() = repository.mothers()

    suspend fun gallery() = repository.gallery()

    suspend fun work(id: String) = repository.work(id)

    /** Le plan du fil auquel appartient cette œuvre. */
    suspend fun thread(id: String) = repository.thread(id)

    /** La section Échos d'un profil : ses fils (vide si elle est réservée à ses abonnés). */
    suspend fun echoes(handle: String) = runCatching { repository.echoes(handle) }.getOrDefault(emptyList())

    fun clearMessage() {
        message = null
    }

    private fun fail(error: Throwable) {
        message = (error as? DinizFailure.Rejected)?.reason ?: tr("Ça n'a pas abouti. Réessaie dans un instant.")
    }
}

/** L'écho de l'app ; `null` hors de l'app connectée (le bouton Écho des pages d'œuvre disparaît). */
val LocalEcho = staticCompositionLocalOf<EchoCenter?> { null }

private val CARD_WIDTH = 84.dp
private const val CARD_RATIO = 116f / 86f
private val CARD_HEIGHT = CARD_WIDTH * CARD_RATIO
/** Ce que les cartes du portefeuille montrent au-dessus du bord : le reste est coupé. */
private val CARD_VISIBLE = 92.dp
private val CARD_SHAPE = RoundedCornerShape(12.dp)

/** Hauteur du portefeuille en bas de la page (cartes et marges). */
val ECHO_WALLET_HEIGHT = CARD_VISIBLE + 18.dp

/** Vignette d'une œuvre de l'écho : la photo, ou la première image de la vidéo. */
@Composable
internal fun EchoThumb(media: WorkMedia, modifier: Modifier = Modifier) {
    Box(modifier.background(parseHexColor(media.dominantColorHex) ?: Color.White.copy(alpha = 0.08f))) {
        if (media.kind == MediaKind.VIDEO) {
            VideoThumbnail(media.thumbnailUrl, Modifier.fillMaxSize())
        } else {
            AsyncImage(media.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Une réponse en vignette : son œuvre, son écusson, son art et le nom de son auteur. Rien d'autre. */
@Composable
internal fun EchoCardView(card: EchoCard, modifier: Modifier = Modifier, showsName: Boolean = true, hidden: Dp = 0.dp) {
    Box(
        modifier.shadow(10.dp, CARD_SHAPE).clip(CARD_SHAPE).border(1.dp, Color.White.copy(alpha = 0.18f), CARD_SHAPE)
            .semantics(mergeDescendants = true) {
                contentDescription = card.domain?.let { tr("Suite, %1\$s, de %2\$s", it.label, card.creatorName) } ?: tr("Suite, de %1\$s", card.creatorName)
            },
    ) {
        EchoThumb(card.media, Modifier.fillMaxSize())
        if (showsName) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.4f)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
            BasicText(
                card.creatorName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                // Dans le portefeuille, le bas de la carte est coupé : le nom reste au-dessus de la coupe.
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp + hidden),
            )
        }
        card.domain?.let {
            Image(
                rememberVectorPainter(it.icon), null, colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(12.dp),
            )
        }
    }
}

/**
 * Le portefeuille d'une œuvre, comme un livre ouvert en bas de l'écran : à gauche, l'œuvre qu'elle continue, inclinée
 * comme une page déjà tournée (la toucher, c'est revenir à elle) ; « Continuer » pour son auteur seulement ; à droite,
 * ses suites, inclinées dans l'autre sens comme les pages à venir, qui se chevauchent. Les cartes sortent du bas de
 * l'écran, coupées par la barre de lecture, et défilent de côté.
 */
@Composable
fun EchoWallet(
    echo: EchoWork,
    onMother: () -> Unit,
    onAnswer: () -> Unit,
    onReply: (EchoCard) -> Unit,
    modifier: Modifier = Modifier,
    /** L'œuvre est à moi : « Continuer » ouvre une nouvelle suite. */
    canContinue: Boolean = false,
) {
    // Le fil est plein : la carte « Fil complet » touchée montre pourquoi, quatre secondes, au-dessus des cartes.
    var showsBlock by remember(echo.id) { mutableStateOf(false) }
    LaunchedEffect(showsBlock) {
        if (showsBlock) {
            kotlinx.coroutines.delay(4_000)
            showsBlock = false
        }
    }
    Box(modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().height(ECHO_WALLET_HEIGHT).clipToBounds().horizontalScroll(rememberScrollState())
            .padding(start = DinizSpacing.xl, end = DinizSpacing.xl, top = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        echo.mother?.let {
            MotherCard(
                it, onMother,
                // La page déjà tournée : inclinée vers la gauche.
                Modifier.padding(end = 14.dp).graphicsLayer {
                    rotationY = -30f
                    transformOrigin = TransformOrigin(1f, 0.5f)
                    cameraDistance = 6f * density
                },
            )
        }
        if (canContinue) {
            AnswerCard(
                isFull = echo.continueBlock.isNotEmpty(),
                reason = echo.continueBlock,
                onClick = if (echo.continueBlock.isEmpty()) onAnswer else ({ showsBlock = true }),
                modifier = Modifier.padding(end = if (echo.replies.isEmpty()) 0.dp else 12.dp),
            )
        }
        // Elles se chevauchent : un espacement négatif (une marge ne peut pas l'être).
        if (echo.replies.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-46).dp)) {
        echo.replies.forEachIndexed { index, card ->
            EchoCardView(
                card,
                Modifier.zIndex((echo.replies.size - index).toFloat())
                    // Les pages à venir : inclinées dans l'autre sens, la plus récente devant.
                    .graphicsLayer {
                        rotationY = 24f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        cameraDistance = 6f * density
                    }
                    .size(CARD_WIDTH, CARD_HEIGHT)
                    .clickable(role = Role.Button) { onReply(card) },
                hidden = CARD_HEIGHT - CARD_VISIBLE,
            )
        }
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = showsBlock && echo.continueBlock.isNotEmpty(),
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-44).dp).padding(horizontal = DinizSpacing.xl),
    ) {
        BasicText(
            echo.continueBlock,
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            modifier = Modifier.background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm),
        )
    }
    }
}

/** L'œuvre qu'elle continue, à gauche : un voile plus sombre et un chevron disent qu'elle ramène en arrière. */
@Composable
private fun MotherCard(card: EchoCard, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.shadow(8.dp, CARD_SHAPE).size(CARD_WIDTH, CARD_HEIGHT).clip(CARD_SHAPE).border(1.dp, Color.White.copy(alpha = 0.7f), CARD_SHAPE)
            .clickable(role = Role.Button, onClickLabel = tr("Revenir à l'œuvre que celle-ci continue"), onClick = onClick),
    ) {
        EchoThumb(card.media, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.1f)))))
        Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
            Image(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowLeft), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
        }
    }
}

/** « Continuer » ; « Fil complet », atténuée, quand le plafond du fil est atteint (la toucher dit pourquoi). */
@Composable
private fun AnswerCard(isFull: Boolean, reason: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = Color.White.copy(alpha = if (isFull) 0.55f else 1f)
    Column(
        modifier.size(CARD_WIDTH, CARD_HEIGHT).background(Color.Black.copy(alpha = 0.3f), CARD_SHAPE)
            .drawBehind {
                drawRoundRect(
                    Color.White.copy(alpha = 0.6f), cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClickLabel = if (isFull) reason else tr("Continuer cette œuvre"), onClick = onClick)
            .padding(bottom = CARD_HEIGHT - CARD_VISIBLE),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Image(rememberVectorPainter(Icons.Outlined.AllInclusive), null, colorFilter = ColorFilter.tint(ink), modifier = Modifier.size(22.dp))
        BasicText(
            if (isFull) tr("Fil complet") else tr("Continuer"),
            style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = ink),
        )
    }
}

/** Hauteur de la ligne de l'Infinite sous l'aura : la page remonte son texte d'autant. */
val ECHO_THREAD_LINE_HEIGHT = 24.dp

/** Sous une de mes œuvres qui a déjà son Infinite, juste sous l'aura : « ∞ 2 suites › », qui mène au fil. */
@Composable
fun EchoThreadLine(workId: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val center = LocalEcho.current
    // Le nombre de suites du fil, toutes variantes comprises ; relu à chaque suite publiée (ici ou plus loin dans le fil).
    var suites by remember(workId) { mutableStateOf<Int?>(null) }
    var counted by remember(workId) { mutableStateOf(false) }
    LaunchedEffect(workId, center?.replies) {
        if (center != null) runCatching { center.thread(workId) }.onSuccess { plan -> suites = plan.nodes.count { it.parentId.isNotEmpty() } }
        counted = true
    }
    val label = suites?.takeIf { it > 0 }?.let { trPlural("%1\$d suites", "%1\$d suite", it) } ?: tr("Infinite")
    val shown by androidx.compose.animation.core.animateFloatAsState(if (counted) 1f else 0f, label = "suites")
    app.diniz.core.designsystem.i18n.DinizFixedLayout {
        Row(modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl)) {
            Row(
                Modifier.height(ECHO_THREAD_LINE_HEIGHT)
                    .clickable(role = Role.Button, onClickLabel = tr("Voir l'Infinite de cette œuvre"), onClick = onOpen)
                    .semantics { contentDescription = tr("Voir l'Infinite de cette œuvre") + if (counted) ", $label" else "" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(rememberVectorPainter(Icons.Outlined.AllInclusive), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
                BasicText(
                    label, maxLines = 1,
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = Color.White),
                    modifier = Modifier.graphicsLayer { alpha = shown },
                )
                Image(
                    rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                    colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.7f)), modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * La section Échos d'un profil : ses fils de l'infini, une pile par œuvre de départ, comme dans la galerie. Les fils
 * épinglés ([pinned], leur œuvre de départ) viennent en tête, dans l'ordre choisi, avec leur repère ; sur mon profil,
 * [onPin] épingle ou désépingle d'un appui long.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EchoProfileSection(
    handle: String,
    isMine: Boolean,
    modifier: Modifier = Modifier,
    pinned: List<String> = emptyList(),
    onPin: ((String) -> Unit)? = null,
) {
    val center = LocalEcho.current ?: return
    var piles by remember(handle) { mutableStateOf<List<EchoGalleryItem>?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    var pinning by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(handle, center.changes) { piles = center.echoes(handle) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val list = piles
        if (list != null && list.isEmpty()) {
            BasicText(
                if (isMine) tr("Tes fils arriveront ici : ouvre une de tes œuvres et touche Continuer.") else tr("Aucun fil pour l'instant."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textSecondary),
                modifier = Modifier.padding(top = DinizSpacing.md),
            )
        }
        val all = list.orEmpty()
        val ordered = pinned.mapNotNull { id -> all.firstOrNull { it.card.id == id } } + all.filter { it.card.id !in pinned }
        ordered.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg)) {
                row.forEach { pile ->
                    val isPinned = pile.card.id in pinned
                    Box(
                        Modifier.weight(1f).combinedClickable(
                            role = Role.Button,
                            onClickLabel = tr("Ouvre le fil dans Infinite"),
                            onLongClickLabel = if (onPin != null) (if (isPinned) tr("Désépingler") else tr("Épingler en haut")) else null,
                            onLongClick = if (onPin != null) ({ pinning = pile.card.id }) else null,
                        ) { opened = pile.card.id },
                    ) {
                        EchoGalleryPileView(pile, Modifier.fillMaxWidth())
                        // Sur la carte du dessus, sous les suites qui dépassent.
                        if (isPinned) DinizPinMark(Modifier.align(Alignment.TopStart).padding(top = if (pile.under.isNotEmpty()) 16.dp else 0.dp))
                    }
                }
                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    opened?.let { EchoViewer(it) { opened = null } }
    pinning?.let { id ->
        DinizPinPanel(isPinned = id in pinned, onDismiss = { pinning = null }) { onPin?.invoke(id) }
    }
}

/**
 * Une chaîne de l'écho qu'on parcourt : toucher une réponse du portefeuille y entre (elle arrive par la droite),
 * toucher la mère y revient (elle revient par la gauche), et ainsi de suite à chaque niveau.
 */
@Stable
class EchoChainState(start: EchoWork, private val center: EchoCenter, private val scope: CoroutineScope) {
    val path = mutableStateListOf(start)
    /** Dernier mouvement : vers une réponse (`true`) ou vers la mère (`false`), pour le sens de la transition. */
    var forward by mutableStateOf(true)
        private set
    private var loading = false

    val current: EchoWork get() = path.last()
    val canGoBack: Boolean get() = path.size > 1 || current.mother != null

    /**
     * Un glissé vers la droite parti de [x] ferme-t-il le fil ? Seulement depuis son œuvre de départ (plus loin, le bord
     * gauche remonte d'abord à la mère) ; et quand l'œuvre a plusieurs images, depuis le bord gauche (sinon il les feuillette).
     */
    fun closes(x: Dp): Boolean = !canGoBack && (current.work.gallery.size <= 1 || x < 40.dp)

    fun open(card: EchoCard) {
        if (loading) return
        loading = true
        scope.launch {
            runCatching { center.work(card.id) }.onSuccess {
                forward = true
                path.add(it)
            }
            loading = false
        }
    }

    /** Revenir à la mère : celle d'où l'on vient, ou celle de l'œuvre ouverte directement (profil, enregistrés). */
    fun back() {
        if (path.size > 1) {
            forward = false
            path.removeAt(path.lastIndex)
            refreshCurrent()
            return
        }
        val mother = current.mother ?: return
        if (loading) return
        loading = true
        scope.launch {
            runCatching { center.work(mother.id) }.onSuccess {
                forward = false
                path.clear()
                path.add(it)
            }
            loading = false
        }
    }

    /**
     * Aller droit à une œuvre du fil (depuis le plan ou le fil d'Ariane). Une œuvre déjà parcourue y ramène ; une autre
     * ouvre le fil à cet endroit, et revenir en arrière remonte à l'œuvre qu'elle continue.
     */
    fun jump(id: String) {
        if (id == current.id || loading) return
        loading = true
        scope.launch {
            runCatching { center.work(id) }.onSuccess { echo ->
                forward = current.path.none { it.id == id }
                val index = path.indexOfFirst { it.id == id }
                if (index >= 0) {
                    while (path.size > index + 1) path.removeAt(path.lastIndex)
                    path[index] = echo
                } else {
                    path.clear()
                    path.add(echo)
                }
            }
            loading = false
        }
    }

    /** Recharge l'œuvre affichée : une réponse vient d'y arriver, ou son aura a changé. */
    fun refreshCurrent() {
        scope.launch { runCatching { center.work(current.id) }.onSuccess { path[path.lastIndex] = it } }
    }
}

/**
 * Une chaîne de l'écho à l'écran : l'œuvre en grand, et en bas son portefeuille. Le retour du téléphone, ou un glissé
 * depuis le bord gauche, revient à la mère.
 * [barInset] : hauteur de ce qui couvre le bas de l'écran (barre d'onglets ou barre de navigation).
 * [onChainEnd] : au bout du fil (défilement automatique), le fil suivant, si l'écran qui l'accueille en a un.
 */
@Composable
fun EchoChainView(
    chain: EchoChainState,
    isActive: Boolean,
    barInset: Dp,
    modifier: Modifier = Modifier,
    onChainEnd: (() -> Unit)? = null,
) {
    val center = LocalEcho.current ?: return
    val openProfile = LocalOpenProfile.current
    val giftState by center.gifts.state.collectAsState()
    var answering by remember { mutableStateOf(false) }
    var showsMap by remember { mutableStateOf(false) }
    val echo = chain.current
    LaunchedEffect(echo.id) { center.gifts.refresh(echo.id) }
    // Un don accepté ou une réponse publiée : l'œuvre affichée se recharge (sens des réponses, portefeuille).
    LaunchedEffect(center.changes) { if (center.changes > 0) chain.refreshCurrent() }
    BackHandler(enabled = isActive && chain.canGoBack) { chain.back() }
    // Défilement automatique (Paramètres › Lecture et données) : ce qu'il a déjà montré (jamais rejoué) et les chemins
    // qui restent (« Tous les chemins »). Toucher l'écran met en pause jusqu'à l'œuvre suivante.
    val autoOn = DinizPreferences.infiniteAuto
    val seen = remember(chain) { mutableSetOf<String>() }
    val pending = remember(chain) { mutableListOf<EchoCard>() }
    var autoPaused by remember(chain) { mutableStateOf(false) }
    var advancedFrom by remember(chain) { mutableStateOf<String?>(null) }
    val suspended = LocalVideosSuspended.current
    val chainEnd by rememberUpdatedState(onChainEnd)
    val autoRunning = autoOn && isActive && !autoPaused && !suspended
    // L'œuvre suivante : en surface, le fil suivant ; en profondeur, la suite choisie aux embranchements, jusqu'à la
    // longueur réglée. Une œuvre déjà vue n'est jamais rejouée.
    val advance: () -> Unit = advance@{
        val current = chain.current
        seen.add(current.id)
        val length = DinizPreferences.infiniteLength
        if (DinizPreferences.infinitePath != InfiniteAutoPath.DEPTH || (length != 0 && seen.size >= length)) {
            chainEnd?.invoke()
            return@advance
        }
        // Les suites, de la plus ancienne (la première créée) à la plus récente.
        val suites = current.replies.reversed().filter { it.id !in seen }
        when (DinizPreferences.infiniteFork) {
            InfiniteAutoFork.ARTIST -> suites.firstOrNull()?.let(chain::open) ?: chainEnd?.invoke()
            InfiniteAutoFork.RECENT -> suites.lastOrNull()?.let(chain::open) ?: chainEnd?.invoke()
            InfiniteAutoFork.ALL -> {
                // En profondeur d'abord ; au bout d'une branche, on saute à la suivante sans rejouer le tronc.
                pending.addAll(suites.reversed())
                while (pending.isNotEmpty()) {
                    val next = pending.removeAt(pending.lastIndex)
                    if (next.id in seen) continue
                    if (current.replies.any { it.id == next.id }) chain.open(next) else chain.jump(next.id)
                    return@advance
                }
                chainEnd?.invoke()
            }
        }
    }
    LaunchedEffect(echo.id) { autoPaused = false }
    // Une photo (ou un texte) reste le temps choisi, autant de fois qu'elle a d'images (trois au plus) ; une vidéo, jusqu'au bout.
    LaunchedEffect(echo.id, autoRunning) {
        if (!autoRunning || echo.work.media.kind == MediaKind.VIDEO) return@LaunchedEffect
        kotlinx.coroutines.delay(DinizPreferences.autoScrollPhotoSeconds * 1_000L * echo.work.gallery.size.coerceIn(1, 3))
        advance()
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(
        modifier.fillMaxSize().clipToBounds()
            .then(if (autoOn) Modifier.echoTapObserver { autoPaused = !autoPaused } else Modifier)
            // Comme partout : glisser depuis le bord gauche revient en arrière (ici, à la mère) ; jamais depuis la barre
            // de lecture, tout en bas.
            .echoEdgeBack(
                enabled = chain.canGoBack,
                barHeight = with(density) { (barInset + PROGRESS_STRIP + 12.dp).toPx() },
                onBack = chain::back,
            ),
    ) {
        AnimatedContent(
            targetState = echo,
            contentKey = { it.id },
            transitionSpec = {
                val direction = if (chain.forward) 1 else -1
                slideInHorizontally { it * direction } togetherWith slideOutHorizontally { -it * direction }
            },
            label = "écho", // i18n: nom d'animation
        ) { shown ->
            // Le texte monte au-dessus du portefeuille ; la barre de lecture reste tout en bas, comme dans le fil, et le
            // portefeuille remonte juste au-dessus de sa bande de toucher (dessous, il prenait le doigt).
            CompositionLocalProvider(
                LocalPageBarInset provides barInset + ECHO_WALLET_HEIGHT + PROGRESS_STRIP,
                LocalPageProgressInset provides barInset,
            ) {
                WorkPage(
                    work = center.shown(shown.work),
                    isActive = isActive,
                    mine = giftState.given(shown.id),
                    onProgress = { ratio ->
                        // Une vidéo arrivée au bout : la suite, une seule fois.
                        if (autoRunning && shown.id == chain.current.id && ratio >= 0.985 && advancedFrom != shown.id) {
                            advancedFrom = shown.id
                            advance()
                        }
                    },
                    onGive = { center.gifts.stage(shown.work, it, 1.0) },
                    onFull = center.gifts::remindFull,
                    onCreator = shown.work.creatorHandle.takeIf { it.isNotEmpty() }?.let { handle -> { openProfile.open(handle, ProfileFace.PUBLIC) } },
                    isInInfinite = true,
                )
            }
        }
        EchoWallet(
            echo,
            onMother = chain::back,
            onAnswer = { answering = true },
            onReply = chain::open,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = barInset + PROGRESS_STRIP + 3.dp),
            // « Continuer » : seulement pour l'artiste, sur ses propres œuvres.
            canContinue = center.myHandle != null && center.myHandle == echo.work.creatorHandle,
        )
        if (echo.path.isNotEmpty()) {
            // À droite du bouton retour (ou de la croix), à sa hauteur.
            EchoMapPill(
                onMap = { showsMap = true },
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 56.dp, top = 11.dp),
            )
        }
    }
    if (answering) EchoReplyFlow(center, echo.work, onReplied = { chain.refreshCurrent() }) { answering = false }
    if (showsMap) EchoThreadMap(echo.id, echo.id, onOpen = chain::jump) { showsMap = false }
}

/** Une œuvre de l'écho ouverte en plein écran (depuis un profil ou les échos enregistrés), dans sa chaîne. */
@Composable
fun EchoViewer(startId: String, onDismiss: () -> Unit) {
    val center = LocalEcho.current ?: return
    val scope = rememberCoroutineScope()
    var chain by remember(startId) { mutableStateOf<EchoChainState?>(null) }
    var failed by remember(startId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(startId, attempt) {
        failed = false
        runCatching { center.work(startId) }
            .onSuccess { chain = EchoChainState(it, center, scope) }
            .onFailure { failed = true }
    }
    val giftState by center.gifts.state.collectAsState()
    // Un profil ouvert d'ici (l'artiste, qui a donné de l'aura) : l'œuvre se referme d'abord, sinon la page du compte
    // s'ouvrirait dessous, cachée (une mention, une œuvre partagée en message…).
    val outerProfile = LocalOpenProfile.current
    val openProfile = remember(outerProfile, onDismiss) {
        ProfileOpener { handle, face ->
            onDismiss()
            outerProfile.open(handle, face)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Un fil Infinite ouvert : refermé après un quart d'heure dehors.
        DinizLayerEffect(DinizLayer.READING, onDismiss)
        CompositionLocalProvider(LocalEcho provides center, LocalOpenProfile provides openProfile) {
            // Comme une œuvre ouverte depuis un profil : un glissé vers la droite la ferme. Dans un fil, le retour remonte
            // d'abord à l'œuvre d'avant ; au départ du fil (ou sans fil), le glissé ferme.
            Box(Modifier.fillMaxSize().shrinkToClose(canStart = { point -> chain?.closes(point.x) ?: true }, onClose = onDismiss).background(Color.Black)) {
                val current = chain
                when {
                    current != null -> EchoChainView(current, isActive = true, barInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                    failed -> DinizTheme(darkTheme = true) { DinizLoadFailure(tr("Impossible d'ouvrir cette œuvre"), onRetry = { attempt++ }) }
                }
                Box(Modifier.statusBarsPadding().fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) {
                    AuraUndoBanner(giftState, onUndo = center.gifts::undo)
                }
                // Revenir au profil d'un coup, même dix suites plus loin (le retour, lui, remonte d'une œuvre à la fois).
                Box(
                    Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 8.dp).size(44.dp)
                        .clickable(role = Role.Button, onClickLabel = tr("Revenir"), onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(38.dp).background(Color.Black.copy(alpha = 0.42f), CircleShape), contentAlignment = Alignment.Center) {
                        Image(
                            rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowLeft), tr("Revenir"),
                            colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Continuer une de mes œuvres dans l'infini : le même parcours que créer (brouillon gardé sur le serveur, envoi en fond,
 * retouches en réglages), sans texte ; son art au choix. Seul l'auteur continue son œuvre.
 */
@Composable
fun EchoReplyFlow(center: EchoCenter, work: Work, onReplied: (EchoWork) -> Unit = {}, onDismiss: () -> Unit) {
    LaunchedEffect(work.id) { if (center.domains.isEmpty()) center.load() }
    val publications = app.diniz.core.designsystem.studio.LocalPublications.current ?: return
    // La première ligne du titre ; vide sans texte (le studio dit alors « ton œuvre »).
    val subject = work.title.lineSequence().firstOrNull().orEmpty().take(60).trim()
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        app.diniz.core.designsystem.studio.PublicationStudio(
            publications, center.domains,
            reply = app.diniz.core.designsystem.studio.StudioReply(work.id, subject),
            onClose = onDismiss,
        )
    }
}

/**
 * Une pile de la galerie de l'écho : l'œuvre mère dessus (avec son art), ses réponses qui dépassent derrière ;
 * dessous, son titre, son auteur et le nombre d'échos, le chemin des arts et l'aura de la mère.
 */
@Composable
fun EchoGalleryPileView(item: EchoGalleryItem, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val stacked = item.under.isNotEmpty()
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier.fillMaxWidth().padding(top = if (stacked) 16.dp else 0.dp, end = if (stacked) 12.dp else 0.dp, bottom = 6.dp)
                .aspectRatio(150f / 172f),
        ) {
            item.under.take(3).withIndex().reversed().forEach { (index, media) ->
                EchoThumb(
                    media,
                    Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 1f)
                        rotationZ = 2.2f * (index + 1)
                        translationX = 4.dp.toPx() * (index + 1)
                        translationY = -5.dp.toPx() * (index + 1)
                    }.shadow(5.dp, CARD_SHAPE).clip(CARD_SHAPE),
                )
            }
            Box(Modifier.fillMaxSize().shadow(8.dp, CARD_SHAPE).clip(CARD_SHAPE)) {
                EchoThumb(item.card.media, Modifier.fillMaxSize())
                item.card.domain?.let { domain ->
                    Row(
                        Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(rememberVectorPainter(domain.icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(12.dp))
                        BasicText(domain.label, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White))
                    }
                }
            }
        }
        BasicText(
            item.title.ifEmpty { item.card.creatorName },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.oeuvre(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
        )
        BasicText(
            pileCaption(item),
            maxLines = 2,
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item.arts.forEachIndexed { index, art ->
                if (index > 0) BasicText("›", style = DinizTextStyles.ui(DinizFontSize.label).copy(color = colors.textMuted))
                if (art != null) {
                    Image(rememberVectorPainter(art.icon), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(12.dp))
                } else {
                    Box(Modifier.size(10.dp).border(1.dp, colors.textMuted, CircleShape))
                }
            }
            Spacer(Modifier.weight(1f))
            BasicText("✦", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.auraText))
            BasicText("${item.aura.plus}", style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.textPrimary))
        }
    }
}

/** « Ana · 3 suites · 2 chemins · il y a 2 h » : l'auteur, la taille du fil, ses variantes et sa dernière suite. */
private fun pileCaption(item: EchoGalleryItem): String {
    val parts = mutableListOf(item.card.creatorName, trPlural("%1\$d suites", "%1\$d suite", item.echoes))
    if (item.paths > 1) parts += "${item.paths}\u00A0chemins"
    // Espaces insécables : « il y a 1 min » ne se coupe jamais en fin de ligne.
    item.lastAt?.let { parts += sinceFr(it).replace(' ', '\u00A0') }
    return parts.joinToString(" · ")
}

/** « à l'instant », « il y a 5 min », « il y a 3 h », « il y a 2 j », puis la date : en français, quelle que soit la langue du téléphone. */
private fun sinceFr(at: Instant): String {
    val minutes = Duration.between(at, Instant.now()).toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> tr("à l'instant")
        minutes < 60 -> tr("il y a %1\$s min", minutes)
        minutes < 24 * 60 -> tr("il y a %1\$s h", minutes / 60)
        minutes < 7 * 24 * 60 -> tr("il y a %1\$s j", minutes / (24 * 60))
        else -> localPattern("dMMM").withZone(ZoneId.systemDefault()).format(at)
    }
}

/**
 * Une pile de l'accueil d'Infinite, en grille de trois : l'œuvre de départ debout, ses deux dernières suites ouvertes
 * en éventail derrière elle ; dessous, son titre (ou son artiste, sans titre) et la taille du fil.
 */
@Composable
fun EchoFanPileView(item: EchoGalleryItem, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val suites = trPlural("%1\$d\u00A0suites", "%1\$d\u00A0suite", item.echoes)
    val spoken = buildList {
        if (item.title.isNotEmpty()) add(item.title)
        add(item.card.creatorName)
        add(suites)
        if (item.paths > 1) add(trPlural("%1\$d chemins", "%1\$d chemin", item.paths))
    }.joinToString(", ")
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // La place des cartes, plus une marge au-dessus pour l'éventail.
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f / (FAN_SHARE * CARD_RATIO + 0.08f))) {
            val width = maxWidth * FAN_SHARE
            val card = Modifier.align(Alignment.BottomCenter).size(width, width * CARD_RATIO)
            // Les suites pivotent sur le bas, comme une main de cartes : la plus récente à droite, la suivante à gauche.
            item.under.take(FAN_ANGLES.size).withIndex().reversed().forEach { (index, media) ->
                EchoThumb(
                    media,
                    card.graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        rotationZ = FAN_ANGLES[index]
                    }.shadow(4.dp, shape).clip(shape),
                )
            }
            EchoThumb(item.card.media, card.shadow(4.dp, shape).clip(shape))
        }
        Spacer(Modifier.height(DinizSpacing.sm - 2.dp))
        if (item.title.isEmpty()) {
            BasicText(
                item.card.creatorName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
        } else {
            BasicText(
                item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.oeuvre((DinizFontSize.bodyLarge.value + 1).sp).copy(color = colors.textPrimary),
            )
        }
        // Le nombre de suites reste entier ; c'est le nom qui cède (« Ismaël Mainga… · 6 Fortsetzungen »).
        val caption = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)
        Row {
            if (item.title.isNotEmpty()) {
                BasicText("${item.card.creatorName} · ", maxLines = 1, overflow = TextOverflow.Ellipsis, style = caption, modifier = Modifier.weight(1f, fill = false))
            }
            BasicText(suites, maxLines = 1, softWrap = false, style = caption)
        }
    }
}

/** Les cartes d'une pile en éventail prennent cette part de sa largeur. */
private const val FAN_SHARE = 0.64f

/** L'inclinaison des suites d'une pile en éventail, de la plus récente à la suivante. */
private val FAN_ANGLES = listOf(9f, -9f)

/**
 * Un toucher sur le fil, vu sans être pris : l'œuvre garde ses propres touchers (pause d'une vidéo, carrousel), le
 * défilement automatique bascule entre pause et reprise. Un glissé ne compte pas.
 */
private fun Modifier.echoTapObserver(onTap: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var moved = false
        var released = false
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                if (!change.pressed) {
                    released = true
                    break
                }
            }
        }
        if (released && !moved) onTap()
    }
}

/**
 * Glisser depuis le bord gauche (moins de 28) vers la droite, franchement (plus de 80, sans monter ni descendre de plus
 * de 80) : [onBack]. Vu sans être pris, comme sur l'iPhone ; jamais depuis la barre de lecture ([barHeight], en bas).
 */
private fun Modifier.echoEdgeBack(enabled: Boolean, barHeight: Float, onBack: () -> Unit): Modifier = if (!enabled) {
    this
} else {
    pointerInput(barHeight) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x >= 28.dp.toPx() || down.position.y > size.height - barHeight) return@awaitEachGesture
            var last = down.position
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                last = change.position
                if (!change.pressed) break
            }
            val moved = last - down.position
            if (moved.x > 80.dp.toPx() && kotlin.math.abs(moved.y) < 80.dp.toPx()) onBack()
        }
    }
}
