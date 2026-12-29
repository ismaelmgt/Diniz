package app.diniz.core.designsystem.saves

import app.diniz.core.designsystem.theme.thumbnailUrl

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.DinizChoice
import app.diniz.core.designsystem.component.DinizChoicePanel
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import app.diniz.core.designsystem.component.DinizNamePanel
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.BookmarkBorder
import app.diniz.core.designsystem.component.VideoThumbnail
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.component.WorkViewer
import app.diniz.core.designsystem.component.Label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.SaveCollection
import app.diniz.core.domain.SaveRepository
import app.diniz.core.domain.SavedOverview
import app.diniz.core.domain.Work
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Mes enregistrements : l'état « enregistrée » de chaque œuvre, la collection générale et les collections.
 * Fourni une fois par l'app ; chaque page d'œuvre et l'onglet « Enregistrés » s'en servent.
 */
class SaveCenter(private val repository: SaveRepository, private val scope: CoroutineScope, val gifts: AuraGiftSession) {
    var savedIds by mutableStateOf(emptySet<String>())
        private set
    var overview by mutableStateOf<SavedOverview?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    /** Œuvre dont le panneau « Enregistrer » est ouvert ; affiché par la racine de l'app, au-dessus de tout. */
    var panelWork by mutableStateOf<Work?>(null)
        private set

    /**
     * Signet : enregistrer ouvre le choix d'une collection (toucher à côté la referme, l'œuvre reste dans
     * « Tous mes enregistrements ») ; un deuxième toucher retire, sans rien demander.
     */
    fun toggle(work: Work) {
        if (isSaved(work.id)) unsave(work.id) else openPanel(work)
    }

    /** Ouvre le choix des collections (enregistrement, ou appui long sur le signet). */
    fun openPanel(work: Work) {
        if (!isSaved(work.id)) save(work.id)
        panelWork = work
    }

    fun closePanel() { panelWork = null }

    fun load() = scope.launch { runCatching { repository.savedIds() }.onSuccess { savedIds = it.toSet() } }

    fun isSaved(workId: String) = workId in savedIds

    /** Enregistre l'œuvre dans « Tous mes enregistrements ». */
    fun save(workId: String) = scope.launch {
        savedIds = savedIds + workId
        runCatching { repository.save(workId) }.onFailure { savedIds = savedIds - workId; fail(it) }
    }

    /** Retire l'œuvre de mes enregistrements et de toutes mes collections. */
    fun unsave(workId: String) = scope.launch {
        savedIds = savedIds - workId
        runCatching { repository.unsave(workId) }.onFailure { savedIds = savedIds + workId; fail(it) }
        loadOverview()
    }

    suspend fun collectionsOf(workId: String): Set<String> = runCatching { repository.state(workId).collectionIds }.getOrDefault(emptySet())

    suspend fun loadOverview() {
        runCatching { repository.overview() }.onSuccess { overview = it }
    }

    /** Range l'œuvre dans la collection, ou l'en retire. */
    suspend fun set(workId: String, collection: SaveCollection, isIn: Boolean) {
        runCatching {
            if (isIn) repository.add(workId, collection.id).also { savedIds = savedIds + workId } else repository.remove(workId, collection.id)
        }.onFailure { fail(it) }
        loadOverview()
    }

    suspend fun createCollection(name: String): SaveCollection? {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return null
        return runCatching { repository.createCollection(clean) }.onFailure { fail(it) }.getOrNull().also { loadOverview() }
    }

    suspend fun rename(collection: SaveCollection, name: String) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return
        runCatching { repository.renameCollection(collection.id, clean) }.onFailure { fail(it) }
        loadOverview()
    }

    suspend fun delete(collection: SaveCollection) {
        runCatching { repository.deleteCollection(collection.id) }.onFailure { fail(it) }
        loadOverview()
    }

    /** Œuvres d'une collection ; `null` : « Tous mes enregistrements ». */
    suspend fun works(collection: SaveCollection?): List<Work> = runCatching {
        if (collection != null) repository.collectionWorks(collection.id) else repository.savedWorks()
    }.getOrDefault(emptyList())

    fun clearMessage() { message = null }

    private fun fail(error: Throwable) {
        message = (error as? DinizFailure.Rejected)?.reason ?: tr("Ça n'a pas abouti. Réessaie dans un instant.")
    }
}

val LocalSaves = staticCompositionLocalOf<SaveCenter?> { null }

private fun count(n: Int) = trPlural("%1\$d œuvres", "%1\$d œuvre", n)

/** Vignette d'une œuvre enregistrée : la photo, ou la première image de la vidéo avec le signe lecture. */
@Composable
private fun Cover(url: String?, modifier: Modifier) {
    Box(modifier.background(DinizTheme.colors.surfaceRaised)) {
        when {
            url == null -> Unit
            url.substringAfterLast('.').lowercase() in setOf("mp4", "mov", "m4v") -> VideoThumbnail(url)
            else -> AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Panneau « Enregistrer » : l'œuvre est dans « Tous mes enregistrements » ; on la range aussi dans des collections. */
@Composable
fun SavePanel(center: SaveCenter, work: Work, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var inCollections by remember { mutableStateOf(emptySet<String>()) }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(work.id) {
        center.clearMessage()
        center.loadOverview()
        inCollections = center.collectionsOf(work.id)
    }
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            BasicText(tr("Ajouter à une collection"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary))
            center.overview?.collections.orEmpty().forEach { collection ->
                val on = collection.id in inCollections
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Checkbox) {
                        inCollections = if (on) inCollections - collection.id else inCollections + collection.id
                        scope.launch { center.set(work.id, collection, !on) }
                    }.padding(vertical = 6.dp),
                ) {
                    Cover(collection.covers.firstOrNull(), Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f)) {
                        BasicText(collection.name, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                        Label(count(collection.worksCount))
                    }
                    if (on) Image(rememberVectorPainter(Icons.Filled.CheckCircle), tr("Dans cette collection"), colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp))
                    else Box(Modifier.size(20.dp).border(1.5.dp, colors.textMuted, CircleShape))
                }
            }
            BasicText(
                "+  " + tr("Nouvelle collection"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { naming = true }.padding(vertical = 10.dp),
            )
            center.message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
            Label(tr("Tes enregistrements sont privés : personne d'autre ne les voit, pas même l'auteur."))
        }
    }
    if (naming) DinizNamePanel(
        title = tr("Nouvelle collection"), placeholder = tr("Lumière de nuit…"), action = tr("Créer"),
        onDismiss = { naming = false },
    ) { name ->
        scope.launch {
            center.createCollection(name)?.let { created ->
                center.set(work.id, created, true)
                inCollections = inCollections + created.id
            }
        }
    }
}

/** Onglet « Enregistrés » de son profil (visible par soi seul) : la collection générale, puis les collections. */
@Composable
fun SavedTab() {
    val center = LocalSaves.current ?: return
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf<Pair<Boolean, SaveCollection?>?>(null) }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { center.loadOverview() }
    val overview = center.overview
    val slots = listOf<SavedSlot>(SavedSlot.All) +
        overview?.collections.orEmpty().map { SavedSlot.Collection(it) } + SavedSlot.New
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        slots.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                pair.forEach { slot ->
                    Column(
                        Modifier.weight(1f).clickable(role = Role.Button) {
                            when (slot) {
                                SavedSlot.All -> opened = true to null
                                is SavedSlot.Collection -> opened = true to slot.collection
                                SavedSlot.New -> naming = true
                            }
                        },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        when (slot) {
                            SavedSlot.New -> {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f).border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { BasicText("+", style = DinizTextStyles.ui(DinizFontSize.title).copy(color = colors.textSecondary)) }
                                BasicText(tr("Nouvelle collection"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                            }
                            else -> {
                                val (title, total, covers) = when (slot) {
                                    is SavedSlot.Collection -> Triple(slot.collection.name, slot.collection.worksCount, slot.collection.covers)
                                    else -> Triple(tr("Tous mes enregistrements"), overview?.total ?: 0, overview?.covers.orEmpty())
                                }
                                Column(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    for (r in 0..1) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        for (c in 0..1) Cover(covers.getOrNull(r * 2 + c), Modifier.weight(1f).fillMaxSize())
                                    }
                                }
                                BasicText(title, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                                Label(count(total))
                            }
                        }
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
        Label(tr("Visible par toi seul."))
    }
    if (naming) DinizNamePanel(
        title = tr("Nouvelle collection"), placeholder = tr("Lumière de nuit…"), action = tr("Créer"),
        onDismiss = { naming = false },
    ) { name -> scope.launch { center.createCollection(name) } }
    opened?.let { (_, collection) -> CollectionScreen(center, collection) { opened = null } }
}

/** Une case de l'onglet Enregistrés. */
private sealed interface SavedSlot {
    data object All : SavedSlot
    data class Collection(val collection: SaveCollection) : SavedSlot
    data object New : SavedSlot
}

/** Une collection ouverte, en grille ; « ··· » pour la renommer ou la supprimer. */
@Composable
private fun CollectionScreen(center: SaveCenter, collection: SaveCollection?, onClose: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var works by remember { mutableStateOf<List<Work>?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(collection?.id) { works = center.works(collection) }
    // Son nom à jour (après « Renommer »), comme l'iPhone.
    val current = center.overview?.collections?.firstOrNull { it.id == collection?.id } ?: collection
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Ouverte depuis le panneau des enregistrements, comme sur l'iPhone : refermée après une minute dehors.
        DinizLayerEffect(DinizLayer.TRANSIENT, onClose)
        Column(Modifier.fillMaxSize().background(colors.background).systemBarsPadding().dismissKeyboardOnSwipeDown().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                BasicText(tr("Fermer"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.clickable(role = Role.Button, onClick = onClose).padding(8.dp))
                Box(Modifier.weight(1f))
                if (collection != null) BasicText("···", style = DinizTextStyles.ui(DinizFontSize.title).copy(color = colors.textPrimary), modifier = Modifier.clickable(role = Role.Button, onClickLabel = tr("Plus")) { menu = true }.padding(8.dp))
            }
            Column(Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(current?.name ?: tr("Tous mes enregistrements"), style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary))
                Label(tr("%1\$s · privée", count(works?.size ?: 0)))
            }
            val list = works
            if (list != null && list.isEmpty()) Label(
                if (collection == null) tr("Enregistre une œuvre avec le signet de sa page : elle arrive ici.") else tr("Range ici des œuvres depuis le signet de leur page."),
                Modifier.padding(horizontal = DinizSpacing.xl),
            )
            list.orEmpty().chunked(3).forEach { row ->
                Row(Modifier.padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEach { work ->
                        Box(
                            Modifier.weight(1f).aspectRatio(3f / 4f).background(colors.surfaceRaised)
                                .clickable(role = Role.Button) { viewing = work.id }.semantics { contentDescription = work.title },
                            contentAlignment = Alignment.Center,
                        ) {
                            Cover((work.gallery.firstOrNull() ?: work.media).thumbnailUrl, Modifier.fillMaxSize())
                        }
                    }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        if (menu && collection != null) DinizChoicePanel(
            title = current?.name ?: collection.name,
            choices = listOf(
                DinizChoice(tr("Renommer"), Icons.Outlined.Edit) { renaming = true },
                DinizChoice(tr("Supprimer la collection"), Icons.Outlined.Delete, destructive = true) { deleting = true },
            ),
            onDismiss = { menu = false },
        )
        if (renaming && collection != null) DinizNamePanel(
            title = tr("Renommer la collection"), placeholder = tr("Nom"), action = tr("Renommer"), initial = current?.name ?: collection.name,
            onDismiss = { renaming = false },
        ) { name -> scope.launch { center.rename(collection, name) } }
        if (deleting && collection != null) DinizConfirmPanel(
            title = tr("Supprimer cette collection ?"),
            lines = listOf(DinizConfirmLine(Icons.Outlined.BookmarkBorder, tr("Ses œuvres restent dans « Tous mes enregistrements »."))),
            action = tr("Supprimer"),
            destructive = true,
            onConfirm = { scope.launch { center.delete(collection); onClose() } },
            onDismiss = { deleting = false },
        )
        viewing?.let { start ->
            val giftState by center.gifts.state.collectAsState()
            WorkViewer(
                works = works.orEmpty(), startId = start, gifts = giftState,
                onGive = { work, points -> center.gifts.stage(work, points, 0.0) }, onUndo = center.gifts::undo,
                onProgress = { _, _ -> }, onClose = { viewing = null },
                why = tr("Œuvre de tes enregistrements, visibles par toi seul."),
                onFull = center.gifts::remindFull,
                onRefreshMine = center.gifts::refresh,
            )
        }
    }
}
