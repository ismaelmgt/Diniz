package app.diniz.core.designsystem.creation

import android.Manifest
import app.diniz.core.domain.tr
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Un média du téléphone, tel que la galerie de DINIZ le montre. */
internal data class GalleryItem(val uri: Uri, val isVideo: Boolean, val durationMs: Long, val album: String)

/** Autorisations de lecture des photos et vidéos, selon la version d'Android. */
internal fun mediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** Accès complet, limité (Android 14 : « photos sélectionnées ») ou aucun. */
internal enum class Access { FULL, LIMITED, NONE }

internal fun access(context: Context): Access {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_IMAGES) -> Access.FULL
        Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> Access.FULL
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.LIMITED
        else -> Access.NONE
    }
}

/** Les 300 derniers photos et vidéos du téléphone, du plus récent au plus ancien. */
internal suspend fun loadGallery(context: Context): List<GalleryItem> = withContext(Dispatchers.IO) {
    val collection = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.Video.VideoColumns.DURATION, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
    )
    val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)" // i18n: requête
    val args = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
    val items = mutableListOf<GalleryItem>()
    runCatching {
        context.contentResolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor -> // i18n: requête
            val id = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val type = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val duration = cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
            val album = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext() && items.size < 300) {
                val video = cursor.getInt(type) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                items += GalleryItem(
                    ContentUris.withAppendedId(base, cursor.getLong(id)), video,
                    if (duration >= 0) cursor.getLong(duration) else 0L,
                    if (album >= 0) cursor.getString(album).orEmpty() else "",
                )
            }
        }
    }
    items
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * La galerie dans l'app : grille des photos et vidéos récentes, un numéro d'ordre par média choisi,
 * choix de l'album. Sans autorisation, on peut toujours passer par la galerie du téléphone.
 */
@Composable
internal fun InAppGallery(
    chosen: List<Uri>,
    maxMedia: Int,
    onToggle: (GalleryItem) -> Unit,
    onSystemPicker: () -> Unit,
    /** Ouvre l'appareil (`true` : vidéo) ; `null` sans appareil photo. */
    onCamera: ((Boolean) -> Unit)?,
    /** La publication est complète : l'appareil est grisé. */
    cameraFull: Boolean,
    modifier: Modifier = Modifier,
    /** Les médias proposés (les images seules pour une image, les vidéos pour un film) ; tous par défaut. */
    filter: (GalleryItem) -> Boolean = { true },
    /** À droite de l'album, à la place de « Galerie du téléphone » et « Appareil » (que l'écran propose déjà). */
    trailing: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(access(context)) }
    var items by remember { mutableStateOf(emptyList<GalleryItem>()) }
    var album by remember { mutableStateOf<String?>(null) }
    var choosingAlbum by remember { mutableStateOf(false) }
    var choosingCamera by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { state = access(context) }
    LaunchedEffect(Unit) { if (state == Access.NONE) ask.launch(mediaPermissions()) }
    LaunchedEffect(state) { if (state != Access.NONE) items = loadGallery(context) }
    val albums = items.map { it.album }.filter { it.isNotBlank() }.distinct()
    val shown = items.filter { (album == null || it.album == album) && filter(it) }
    Column(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
        ) {
            BasicText(
                (album ?: tr("Récents")) + "  ▾",
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(enabled = albums.isNotEmpty(), role = Role.Button, onClickLabel = tr("Choisir un album")) { choosingAlbum = true }
                    .padding(vertical = 6.dp),
            )
            if (trailing != null) trailing() else BasicText(
                tr("Galerie du téléphone"),
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White),
                modifier = Modifier.background(Color.White.copy(alpha = 0.12f), CircleShape).clickable(role = Role.Button, onClick = onSystemPicker)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            if (onCamera != null && trailing == null) Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.alpha(if (cameraFull) 0.4f else 1f).background(Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(enabled = !cameraFull, role = Role.Button) { choosingCamera = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Image(
                    rememberVectorPainter(Icons.Outlined.PhotoCamera), null,
                    colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(16.dp),
                )
                BasicText(tr("Appareil"), style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White))
            }
        }
        when {
            state == Access.NONE -> Column(
                Modifier.fillMaxWidth().padding(DinizSpacing.xl), verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    tr("Autorise Diniz à voir tes photos et vidéos pour les choisir ici. Tu peux aussi passer par la galerie du téléphone."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)),
                )
                BasicText(
                    tr("Autoriser l'accès"),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.Black),
                    modifier = Modifier.background(Color.White, CircleShape).clickable(role = Role.Button) { ask.launch(mediaPermissions()) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            else -> {
                if (state == Access.LIMITED) BasicText(
                    tr("Accès limité à quelques photos · Gérer"),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
                    modifier = Modifier.padding(horizontal = DinizSpacing.lg).clickable(role = Role.Button) { ask.launch(mediaPermissions()) }.padding(vertical = 4.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4), modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(shown, key = { it.uri.toString() }) { item ->
                        val order = chosen.indexOf(item.uri)
                        Box(
                            Modifier.aspectRatio(1f).background(Color.White.copy(alpha = 0.06f))
                                .semantics { selected = order >= 0; contentDescription = if (item.isVideo) tr("Vidéo %1\$s", clock(item.durationMs)) else tr("Photo") }
                                .clickable(role = Role.Checkbox) { onToggle(item) },
                        ) {
                            AsyncImage(item.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(if (order >= 0) 0.55f else 1f))
                            if (item.isVideo) BasicText(
                                clock(item.durationMs),
                                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                            )
                            if (maxMedia > 1) Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                                    .then(if (order >= 0) Modifier.background(Color.White, CircleShape) else Modifier.border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)),
                            ) {
                                if (order >= 0) BasicText("${order + 1}", style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = Color.Black))
                            }
                        }
                    }
                }
            }
        }
    }
    // La création est toujours sombre : ses panneaux aussi.
    app.diniz.core.designsystem.theme.DinizTheme(darkTheme = true) {
        if (choosingCamera && onCamera != null) DinizBottomPanel(onDismiss = { choosingCamera = false }) {
            listOf(false to tr("Prendre une photo"), true to tr("Filmer une vidéo")).forEach { (isVideo, label) ->
                BasicText(
                    label,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { choosingCamera = false; onCamera(isVideo) }
                        .padding(vertical = 10.dp),
                )
            }
        }
        if (choosingAlbum) DinizBottomPanel(onDismiss = { choosingAlbum = false }) {
            (listOf<String?>(null) + albums).forEach { name ->
                BasicText(
                    name ?: tr("Récents"),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, if (name == album) FontWeight.SemiBold else FontWeight.Normal)
                        .copy(color = app.diniz.core.designsystem.theme.DinizTheme.colors.textPrimary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { album = name; choosingAlbum = false }.padding(vertical = 10.dp),
                )
            }
        }
    }
}
