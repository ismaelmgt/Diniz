package app.diniz.feature.profile

import app.diniz.core.designsystem.component.DinizLayer
import android.content.Context
import app.diniz.core.domain.tr
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizTextArea
import app.diniz.core.designsystem.component.shownLink
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Account
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.ProfileDraft

/** Modifier le profil : photo, nom, pronoms, présentation et liens. L'identifiant, lui, ne change pas. */
@Composable
internal fun ProfileEditorPanel(
    account: Account,
    isSaving: Boolean,
    message: String?,
    onSave: (ProfileDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    var draft by remember { mutableStateOf(ProfileDraft.of(account)) }
    val links = remember { mutableStateListOf(*account.links.map(::shownLink).toTypedArray()) }
    // Photo choisie : montrée telle quelle ; le serveur la remet dans le bon sens et la recadre en carré de 400 px.
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val upload = uri?.let { readPhoto(context, it) } ?: return@rememberLauncherForActivityResult
        pickedUri = uri
        draft = draft.copy(photo = upload, removesPhoto = false)
    }
    val hasPhoto = pickedUri != null || (account.avatarUrl != null && !draft.removesPhoto)
    val label = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = 2.sp)
    // La modification du profil : jamais refermée d'elle-même.
    DinizBottomPanel(onDismiss = onDismiss, layer = DinizLayer.WORK) {
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            modifier = Modifier.verticalScroll(rememberScrollState()),
        ) {
            BasicText(
                tr("Modifier le profil"),
                style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
            )
            // Photo
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val shown = pickedUri?.toString() ?: account.avatarUrl.takeUnless { draft.removesPhoto }
                DinizAvatar(shown, draft.displayName, 88.dp)
                TextAction(if (hasPhoto) tr("Changer la photo") else tr("Ajouter une photo"), primary = true) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (hasPhoto) {
                    TextAction(tr("Retirer la photo"), primary = false) {
                        pickedUri = null
                        draft = draft.copy(photo = null, removesPhoto = true)
                    }
                }
            }
            Card {
                LabeledField(tr("Nom"), draft.displayName, tr("Ton nom"), KeyboardCapitalization.Words) {
                    draft = draft.copy(displayName = it)
                }
                Divider()
                LabeledField(tr("Pronoms"), draft.pronouns, tr("Facultatif"), KeyboardCapitalization.None) {
                    draft = draft.copy(pronouns = it.take(30))
                }
            }
            BasicText(tr("PRÉSENTATION"), style = label)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                DinizTextArea(
                    draft.bio,
                    { draft = draft.copy(bio = it.take(ProfileDraft.BIO_LIMIT)) },
                    tr("Présentation"),
                    modifier = Modifier.heightIn(min = 96.dp),
                )
                BasicText(
                    "${draft.bio.length} / ${ProfileDraft.BIO_LIMIT}",
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
                )
            }
            BasicText(tr("LIENS · %1\$s AU PLUS", ProfileDraft.LINKS_LIMIT), style = label)
            Card {
                links.forEachIndexed { index, link ->
                    if (index > 0) Divider()
                    LinkRow(link, onChange = { links[index] = it.take(200) }, onRemove = { links.removeAt(index) })
                }
                if (links.size < ProfileDraft.LINKS_LIMIT) {
                    if (links.isNotEmpty()) Divider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { links.add("") }
                            .padding(horizontal = DinizSpacing.md),
                    ) {
                        RowIcon(Icons.Filled.Add, colors.textPrimary)
                        BasicText(
                            tr("Ajouter un lien"),
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary),
                        )
                    }
                }
            }
            BasicText(
                tr("Ton identifiant @%1\$s ne change pas. Pour épingler une œuvre, appui long dessus dans ton atelier.", account.handle),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
            )
            if (message != null) {
                BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
            }
            DinizPrimaryButton(
                if (isSaving) tr("Enregistrement…") else tr("Enregistrer"),
                onClick = {
                    onSave(
                        draft.copy(
                            displayName = draft.displayName.trim(),
                            pronouns = draft.pronouns.trim(),
                            bio = draft.bio.trim(),
                            links = links.map { it.trim() }.filter { it.isNotEmpty() },
                        ),
                    )
                },
                enabled = !isSaving && draft.displayName.isNotBlank(),
            )
        }
    }
}

@Composable
private fun TextAction(title: String, primary: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    BasicText(
        title,
        style = DinizTextStyles.ui(DinizFontSize.body, if (primary) FontWeight.SemiBold else FontWeight.Normal)
            .copy(color = if (primary) colors.textPrimary else colors.textSecondary),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp, horizontal = DinizSpacing.sm),
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(DinizRadius.md)
    Column(
        modifier = Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.border, shape),
    ) { content() }
}

@Composable
private fun Divider() {
    Box(Modifier.padding(start = DinizSpacing.md).fillMaxWidth().height(1.dp).background(DinizTheme.colors.border))
}

@Composable
private fun RowIcon(icon: ImageVector, tint: androidx.compose.ui.graphics.Color) {
    Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(20.dp))
}

@Composable
private fun LabeledField(
    title: String,
    value: String,
    placeholder: String,
    capitalization: KeyboardCapitalization,
    onChange: (String) -> Unit,
) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = DinizSpacing.md),
    ) {
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
            modifier = Modifier.width(92.dp),
        )
        PlainField(value, placeholder, KeyboardOptions(capitalization = capitalization), onChange, Modifier.weight(1f))
    }
}

@Composable
private fun LinkRow(value: String, onChange: (String) -> Unit, onRemove: () -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = DinizSpacing.md),
    ) {
        RowIcon(Icons.Filled.Link, colors.textMuted)
        PlainField(
            value, "monsite.fr",
            KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            onChange, Modifier.weight(1f),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = tr("Retirer ce lien") },
        ) {
            Image(rememberVectorPainter(Icons.Filled.Close), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PlainField(
    value: String,
    placeholder: String,
    keyboard: KeyboardOptions,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DinizTheme.colors
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(colors.textPrimary),
        keyboardOptions = keyboard,
        modifier = modifier.semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) BasicText(placeholder, style = style.copy(color = colors.textMuted))
                inner()
            }
        },
    )
}

/** La photo choisie, remise droite et réduite à 1 200 px de côté, en JPEG (le serveur la recadre en carré de 400 px), comme l'iPhone. */
private fun readPhoto(context: Context, uri: Uri): MediaUpload? = runCatching {
    if (context.contentResolver.getType(uri)?.startsWith("image/") != true) return null
    val bitmap = app.diniz.core.designsystem.studio.StudioLook.decode(context, uri, maxSide = 1200) ?: return null
    val bytes = java.io.ByteArrayOutputStream().use { out ->
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        out.toByteArray()
    }
    MediaUpload(bytes = bytes, filename = "photo.jpg", mimeType = "image/jpeg")
}.getOrNull()
