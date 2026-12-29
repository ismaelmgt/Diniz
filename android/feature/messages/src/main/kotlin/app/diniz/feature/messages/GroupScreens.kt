package app.diniz.feature.messages

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import android.text.TextUtils
import android.view.View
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraSparkle
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizSwitch
import app.diniz.core.designsystem.i18n.localNumber
import app.diniz.core.designsystem.studio.StudioLook
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.domain.ChatAura
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatGroupDraft
import app.diniz.core.domain.ChatMember
import app.diniz.core.domain.ChatMemberRole
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.ChatWriteAsk
import app.diniz.core.domain.ChatWriteMode
import app.diniz.core.domain.ChatWriteRequest
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.Person
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import coil3.compose.AsyncImage
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Les groupes animés : leur créateur décide qui écrit ; les autres lisent, donnent leur aura aux messages et peuvent
// demander la parole (comme l'iPhone, GroupScreens.swift).

/**
 * Sous le nom d'un groupe, dans la boîte : « Groupe · Sami K. et 2 autres écrivent · 1 240 », « Groupe · tu l'animes ·
 * 58 » ; un groupe où tout le monde écrit : « Groupe · 5 membres ».
 */
internal fun groupLine(conversation: ChatConversation): String {
    val members = trPlural("Groupe · %1\$d membres", "Groupe · %1\$d membre", conversation.memberCount)
    if (!conversation.isAnimated) return members
    val count = localNumber(conversation.memberCount)
    if (conversation.isOwner) return tr("Groupe · tu l'animes · %1\$s", count)
    val writers = conversation.writers
    val owner = isolated(writers.firstOrNull()?.person?.displayName ?: return members)
    val others = writers.size - 1
    if (others == 0) return tr("Groupe · %1\$s écrit · %2\$s", owner, count)
    return trPlural("Groupe · %2\$s et %1\$d autres écrivent · %3\$s", "Groupe · %2\$s et %1\$d autre écrit · %3\$s", others, owner, count)
}

/**
 * Un nom dans une phrase d'une langue écrite de droite à gauche : isolé (U+2068…U+2069) pour garder son propre sens,
 * comme le fait le serveur ; sinon son point final (« Yanis B. ») passe au mauvais bout de la ligne.
 */
private fun isolated(text: String): String =
    if (TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_RTL) "\u2068$text\u2069" else text

// ---------------------------------------------------------------- qui écrit : les trois réglages

/** Les trois réglages « Qui écrit », en lignes à cocher ; celui qui est choisi porte le point. */
@Composable
internal fun WriteModeCard(selection: ChatWriteMode, showsDetail: Boolean = true, onPick: (ChatWriteMode) -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
        ChatWriteMode.entries.forEachIndexed { index, mode ->
            val on = mode == selection
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(mode) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(mode.label, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                    if (showsDetail) BasicText(mode.detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(20.dp).border(2.dp, if (on) colors.textPrimary else colors.textMuted.copy(alpha = 0.55f), CircleShape),
                ) {
                    if (on) Box(Modifier.size(10.dp).background(colors.textPrimary, CircleShape))
                }
            }
            if (index < ChatWriteMode.entries.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surfaceRaised))
        }
    }
}

/** Le titre d'une section, en petites capitales espacées. */
@Composable
private fun GroupSectionTitle(text: String) {
    BasicText(
        text.uppercase(Locale.getDefault()),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = DinizTheme.colors.textMuted, letterSpacing = 0.6.sp),
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/** Un champ du formulaire : fond plein, sans filet ; [lines] > 1, il grandit avec le texte. */
@Composable
private fun GroupField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    size: TextUnit,
    lines: Int = 1,
    modifier: Modifier = Modifier,
) {
    val colors = DinizTheme.colors
    val style = DinizTextStyles.ui(size).copy(color = colors.textPrimary).paragraph()
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = lines == 1,
        maxLines = lines,
        textStyle = style,
        cursorBrush = SolidColor(colors.textPrimary),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default,
        ),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box(
                contentAlignment = if (lines == 1) Alignment.CenterStart else Alignment.TopStart,
                modifier = Modifier.fillMaxWidth().heightIn(min = if (lines == 1) 48.dp else 66.dp)
                    .background(colors.surface, RoundedCornerShape(DinizRadius.md))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (value.isEmpty()) BasicText(placeholder, Modifier.fillMaxWidth(), style = style.copy(color = colors.textMuted))
                inner()
            }
        },
    )
}

// ---------------------------------------------------------------- nouveau : un message, ou un groupe

private enum class NewKind { MESSAGE, GROUP }

/** Le crayon de la boîte : écrire à quelqu'un, ou créer un groupe (son nom, quelques mots, sa photo, qui y écrit). */
@Composable
internal fun NewConversationPanel(viewModel: MessagesViewModel, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(NewKind.MESSAGE) }
    val chosen = remember { mutableStateListOf<Person>() }
    var groupTitle by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var writeMode by remember { mutableStateOf(ChatWriteMode.CREATOR) }
    var photo by remember { mutableStateOf<MediaUpload?>(null) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    /** Une action qui ouvre la conversation ; elle rend `null` si c'est fait, sinon ce qui l'a empêché. */
    fun work(action: suspend () -> String?) {
        if (working) return
        working = true
        scope.launch {
            notice = action()
            working = false
            if (notice == null) onDismiss()
        }
    }

    // Une conversation qu'on prépare : jamais refermée d'elle-même.
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true, layer = DinizLayer.WORK) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(top = DinizSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    BasicText(
                        tr("Fermer"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                        modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(vertical = 8.dp),
                    )
                }
                BasicText(tr("Nouveau"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (kind == NewKind.MESSAGE) {
                        val ready = chosen.isNotEmpty() && !working
                        BasicText(
                            tr("Discuter"),
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = if (ready) colors.textPrimary else colors.textMuted),
                            modifier = Modifier.clickable(enabled = ready, role = Role.Button) {
                                work { viewModel.startWith(chosen.map { it.handle }, groupTitle.trim()) }
                            }.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            DinizSwitch(
                options = NewKind.entries,
                selected = kind,
                label = { if (it == NewKind.MESSAGE) tr("Message") else tr("Groupe") },
                modifier = Modifier.padding(bottom = DinizSpacing.sm),
            ) {
                kind = it
                notice = null
            }
            when (kind) {
                NewKind.MESSAGE -> {
                    PeoplePicker(chosen, groupTitle, { groupTitle = it }, allowsGroupTitle = true)
                    notice?.let { NoticeLine(it) }
                }
                NewKind.GROUP -> {
                    GroupPhotoPicker(photoUri) { uri, upload ->
                        photoUri = uri
                        photo = upload
                    }
                    GroupField(title, { title = it.take(80) }, tr("Nom du groupe"), 16.sp)
                    GroupField(about, { about = it.take(300) }, tr("De quoi on parle ici"), DinizFontSize.bodyLarge, lines = 4)
                    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(top = 10.dp)) {
                        GroupSectionTitle(tr("Qui écrit"))
                        WriteModeCard(writeMode, showsDetail = false) { writeMode = it }
                    }
                    notice?.let { NoticeLine(it) }
                    // Le bouton suit les champs : avec le clavier ouvert ou sur un petit écran, il ne les cache jamais.
                    DinizPrimaryButton(
                        tr("Créer le groupe"),
                        onClick = { work { viewModel.createGroup(ChatGroupDraft(title.trim(), about.trim(), photo, writeMode)) } },
                        enabled = title.isNotBlank() && !working,
                        modifier = Modifier.padding(top = DinizSpacing.sm),
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeLine(text: String) {
    BasicText(text, Modifier.fillMaxWidth(), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.auraText))
}

/** La photo du groupe : un carré arrondi en pointillés tant qu'il n'y en a pas ; le toucher ouvre les photos du téléphone. */
@Composable
private fun GroupPhotoPicker(photo: Uri?, onPicked: (Uri, MediaUpload) -> Unit) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val upload = withContext(Dispatchers.IO) { readGroupPhoto(context, uri) }
            if (upload != null) onPicked(uri, upload)
        }
    }
    val shape = RoundedCornerShape(24.dp)
    val label = if (photo == null) tr("Photo du groupe") else tr("Changer la photo")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .clickable(role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .clearAndSetSemantics { contentDescription = label; role = Role.Button },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(84.dp).clip(shape).then(
                if (photo == null) {
                    val line = colors.textMuted.copy(alpha = 0.55f)
                    Modifier.drawBehind {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                        drawRoundRect(line, cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(width = 2.dp.toPx(), pathEffect = dash))
                    }
                } else {
                    Modifier
                },
            ),
        ) {
            if (photo != null) {
                AsyncImage(photo, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Image(rememberVectorPainter(Icons.Outlined.Image), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(26.dp))
            }
        }
        BasicText(label, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
    }
}

/** La photo choisie, remise droite et réduite à 1 200 px de côté, en JPEG (que le serveur accepte), comme l'iPhone. */
private fun readGroupPhoto(context: Context, uri: Uri): MediaUpload? = runCatching {
    val bitmap = StudioLook.decode(context, uri, maxSide = 1200) ?: return null
    val bytes = ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        out.toByteArray()
    }
    MediaUpload(bytes = bytes, filename = "photo.jpg", mimeType = "image/jpeg")
}.getOrNull()

// ---------------------------------------------------------------- qui écrit

/** « Qui écrit » : le créateur d'un groupe règle qui y écrit, retire la parole, et répond à ceux qui la demandent. */
@Composable
internal fun GroupWritersPage(thread: ThreadState, viewModel: MessagesViewModel, onBack: () -> Unit, onOpenProfile: (String) -> Unit) {
    val colors = DinizTheme.colors
    val conversation = thread.conversation ?: return
    BackHandler(onBack = onBack)
    // Les demandes se relisent quand leur nombre change (une nouvelle arrive pendant que la page est ouverte).
    LaunchedEffect(conversation.writeRequests, conversation.writeMode) { viewModel.loadWriteRequests() }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm, vertical = DinizSpacing.xs),
        ) {
            IconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("Retour"), onClick = onBack)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(tr("Qui écrit"), style = DinizTextStyles.ui(20.sp, FontWeight.Bold).copy(color = colors.textPrimary))
                BasicText(
                    "${conversation.title} · " + trPlural("%1\$d membres", "%1\$d membre", conversation.memberCount),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                )
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.sm, bottom = DinizSpacing.xxl),
        ) {
            WriteModeCard(conversation.writeMode) { mode -> if (mode != conversation.writeMode) viewModel.setWriteMode(mode) }
            thread.notice?.let { BasicText(it, Modifier.padding(horizontal = 4.dp), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
            if (conversation.isAnimated) Writers(conversation, viewModel, onOpenProfile)
            if (conversation.writeMode == ChatWriteMode.CHOSEN && thread.writeRequests.isNotEmpty()) {
                WriteRequests(thread.writeRequests, viewModel, onOpenProfile)
            }
        }
    }
}

@Composable
private fun Writers(conversation: ChatConversation, viewModel: MessagesViewModel, onOpenProfile: (String) -> Unit) {
    val colors = DinizTheme.colors
    val writers = conversation.writers
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        GroupSectionTitle(tr("Ils écrivent · %1\$d", writers.size))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
            writers.forEachIndexed { index, member ->
                WriterRow(member, conversation.writeMode, onOpenProfile) { viewModel.setWriter(member.person.handle, false) }
                if (index < writers.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surfaceRaised))
            }
        }
    }
}

@Composable
private fun WriterRow(member: ChatMember, mode: ChatWriteMode, onOpenProfile: (String) -> Unit, onRemove: () -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.weight(1f).heightIn(min = 58.dp)
                .clickable(enabled = !member.isMe, role = Role.Button) { onOpenProfile(member.person.handle) },
        ) {
            DinizAvatar(member.person.avatarUrl, member.person.displayName, 36.dp)
            BasicText(
                if (member.isMe) tr("%1\$s (toi)", member.person.displayName) else member.person.displayName,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
            )
        }
        if (member.role == ChatMemberRole.OWNER) {
            BasicText(tr("Créateur"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
        } else if (mode == ChatWriteMode.CHOSEN) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onRemove),
            ) {
                BasicText(tr("Retirer la parole"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            }
        }
    }
}

@Composable
private fun WriteRequests(asks: List<ChatWriteRequest>, viewModel: MessagesViewModel, onOpenProfile: (String) -> Unit) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        GroupSectionTitle(tr("Demandent à écrire · %1\$d", asks.size))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
            asks.forEachIndexed { index, ask ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpenProfile(ask.person.handle) },
                    ) {
                        DinizAvatar(ask.person.avatarUrl, ask.person.displayName, 36.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BasicText(ask.person.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                            // La phrase de la personne, telle qu'elle l'a écrite, entre guillemets.
                            BasicText(
                                "« ${ask.sentence} »", Modifier.fillMaxWidth(),
                                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary).paragraph(),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(start = 48.dp)) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { viewModel.answer(ask, true) },
                        ) {
                            BasicText(
                                tr("Donner la parole"),
                                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.onPrimary),
                                modifier = Modifier.background(colors.textPrimary, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { viewModel.answer(ask, false) },
                        ) {
                            BasicText(
                                tr("Non"),
                                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                                modifier = Modifier.border(1.dp, colors.border, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (index < asks.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surfaceRaised))
            }
        }
    }
}

// ---------------------------------------------------------------- lire un groupe animé

/**
 * Le bas d'un groupe où je n'écris pas : je le lis, je donne mon aura, et je peux demander la parole quand son créateur
 * la donne.
 */
@Composable
internal fun GroupReaderFooter(conversation: ChatConversation, viewModel: MessagesViewModel) {
    val colors = DinizTheme.colors
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).padding(top = DinizSpacing.md),
        ) {
            BasicText(
                tr("Tu lis ce groupe.\nAppui long sur un message : ton aura."), Modifier.weight(1f),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, lineHeight = 18.sp),
            )
            if (conversation.writeMode == ChatWriteMode.CHOSEN) {
                val style = DinizTextStyles.ui((DinizFontSize.body.value + 1).sp, FontWeight.Medium)
                if (conversation.myWriteAsk == ChatWriteAsk.PENDING) {
                    BasicText(tr("Demande envoyée"), Modifier.padding(horizontal = DinizSpacing.lg), style = style.copy(color = colors.textMuted))
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { asking = true },
                    ) {
                        BasicText(
                            tr("Demander à écrire"),
                            style = style.copy(color = colors.textPrimary),
                            modifier = Modifier.background(colors.surface, CircleShape).border(1.dp, colors.border, CircleShape)
                                .padding(horizontal = DinizSpacing.lg, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
    if (asking) {
        AskToWritePanel(
            owner = conversation.writers.firstOrNull()?.person?.displayName ?: conversation.title,
            onSend = { viewModel.askToWrite(it) },
        ) { asking = false }
    }
}

/** « Demander à écrire » : une phrase, que seul le créateur du groupe lit. */
@Composable
private fun AskToWritePanel(owner: String, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    var sentence by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(tr("Demander à écrire"), style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp))
            BasicText(
                tr("Une phrase pour %1\$s : pourquoi tu veux écrire ici. Personne d'autre ne la lit.", owner),
                style = DinizTextStyles.ui((DinizFontSize.body.value + 1).sp).copy(color = colors.textSecondary),
            )
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                GroupField(sentence, { sentence = it.take(ASK_LIMIT) }, tr("Ta phrase"), DinizFontSize.bodyLarge, lines = 4, modifier = Modifier.focusRequester(focus))
                BasicText(
                    "${sentence.length} / $ASK_LIMIT", Modifier.fillMaxWidth(),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted, textAlign = TextAlign.End, fontFamily = FontFamily.Monospace),
                )
            }
            DinizPrimaryButton(
                tr("Envoyer"),
                onClick = {
                    onSend(sentence.trim())
                    onDismiss()
                },
                enabled = sentence.isNotBlank(),
            )
        }
    }
}

private const val ASK_LIMIT = 140

// ---------------------------------------------------------------- l'aura d'un message

/** Sous un message d'un groupe : l'aura qu'il a reçue. */
@Composable
internal fun MessageAuraLine(aura: ChatAura, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val label = tr("Aura : %1\$d", aura.total)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.padding(horizontal = 2.dp).clearAndSetSemantics { contentDescription = label },
    ) {
        AuraSparkle(10.dp, brush = SolidColor(colors.auraText))
        BasicText(
            if (aura.total < 0) "− ${localNumber(abs(aura.total))}" else localNumber(aura.total),
            style = DinizTextStyles.ui(DinizFontSize.caption, if (aura.mine == 0) FontWeight.Normal else FontWeight.SemiBold).copy(color = colors.auraText),
        )
    }
}

/**
 * En tête des actions d'un message d'un groupe : mon aura sur lui, de −5 à +5, un point à la fois. Les crans sont ceux
 * du bouton Aura des œuvres : verts en positif, rouges en négatif (remplis à l'envers).
 */
@Composable
internal fun MessageAuraControl(message: ChatMessage, viewModel: MessagesViewModel) {
    val colors = DinizTheme.colors
    val haptics = LocalHapticFeedback.current
    // Le message tel qu'il est maintenant (mon don change pendant que le panneau est ouvert).
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val current = thread?.messages?.firstOrNull { it.id == message.id } ?: message
    val given = current.aura.mine
    val give: (Int) -> Unit = { points ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        // 0 : je reprends mon aura.
        viewModel.giveAura(current, points.takeIf { it != 0 })
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).background(colors.surface, RoundedCornerShape(DinizRadius.md))
            .padding(horizontal = DinizSpacing.sm),
    ) {
        AuraStep(Icons.Outlined.Remove, tr("Un point d'aura de moins"), enabled = given > -AURA_CAP) { give(given - 1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(
                if (given == 0) tr("Ton aura") else tr("Ton aura : %1\$s", (if (given > 0) "+ " else "− ") + localNumber(abs(given))),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = if (given == 0) colors.textPrimary else colors.auraText),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.clearAndSetSemantics {}) {
                repeat(AURA_CAP) { index ->
                    val lit = if (given < 0) index >= AURA_CAP - abs(given) else index < given
                    val fill = if (lit) Brush.horizontalGradient(if (given < 0) DinizGradient.negative else DinizGradient.positive) else SolidColor(colors.border)
                    Box(Modifier.size(width = 22.dp, height = 4.dp).background(fill, CircleShape))
                }
            }
        }
        AuraStep(Icons.Outlined.Add, tr("Un point d'aura de plus"), enabled = given < AURA_CAP) { give(given + 1) }
    }
}

private const val AURA_CAP = 5

@Composable
private fun AuraStep(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(Modifier.size(40.dp).background(colors.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
        }
    }
}

/** La photo d'un groupe : un carré arrondi (un rond dit « une personne ») ; sans photo, les initiales de son nom. */
@Composable
internal fun GroupAvatar(title: String, photoUrl: String?, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val words = title.split(" ").filter { it.isNotEmpty() }
    val letters = listOfNotNull(words.firstOrNull(), words.lastOrNull()?.takeIf { words.size > 1 }).mapNotNull { it.firstOrNull() }
    val initials = if (letters.isEmpty()) "·" else letters.joinToString("").uppercase(Locale.getDefault())
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(colors.surfaceRaised).clearAndSetSemantics {},
    ) {
        BasicText(initials, style = DinizTextStyles.ui((size.value * 0.31f).coerceAtLeast(11f).sp, FontWeight.SemiBold).copy(color = colors.textSecondary))
        if (photoUrl != null) AsyncImage(photoUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
