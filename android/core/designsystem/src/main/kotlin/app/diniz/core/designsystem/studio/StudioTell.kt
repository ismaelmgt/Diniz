package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.i18n.localNumber
import androidx.activity.compose.BackHandler
import app.diniz.core.designsystem.theme.DinizPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RemoveModerator
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizDayCards
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.component.LocalPeopleSearch
import app.diniz.core.designsystem.creation.AltTextPanel
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.CreditDraft
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.Habillage
import app.diniz.core.domain.Person
import app.diniz.core.domain.WorkProtection
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ─── Raconter (C11) ───

/**
 * Raconter : un aperçu de l'œuvre au-dessus du texte ; la première ligne devient le bandeau. Un @ propose la personne, et
 * « La créditer » l'ajoute aux crédits (mentionner n'est pas créditer). Une participation de duel n'a ni crédits ni
 * domaine à choisir : son texte, puis « Suivant » vers l'envoi.
 */
@Composable
internal fun StudioTellStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    val isDuel = session.draft.battleId.isNotEmpty()
    val search = LocalPeopleSearch.current
    val focus = LocalFocusManager.current
    var suggestions by remember { mutableStateOf(emptyList<Person>()) }
    var crediting by remember { mutableStateOf(false) }
    val text = session.draft.text
    // Le mot en cours, s'il commence par @ : on propose les comptes qui correspondent.
    val mention = text.split(' ', '\n').last().takeIf { it.startsWith("@") && it.length >= 2 }?.drop(1)
    LaunchedEffect(mention) {
        if (mention == null || isDuel) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        suggestions = runCatching { search.find(mention) }.getOrDefault(emptyList()).take(3)
    }
    // Le texte est facultatif : seul un morceau sans photo en a besoin, son titre devient l'étiquette du disque.
    val needsText = session.isTrack && session.items.isEmpty()
    val canGoOn = !needsText || text.isNotBlank()
    fun complete(person: Person) {
        val cut = maxOf(text.lastIndexOf(' '), text.lastIndexOf('\n')) + 1
        session.update { it.copy(text = (text.substring(0, cut) + "@" + person.handle + " ").take(2200)) }
        suggestions = emptyList()
    }
    Column(Modifier.fillMaxSize()) {
        StudioBar("‹", tr("Raconter"), tr("Suivant"), enabled = canGoOn, onLeading = onBack) {
            focus.clearFocus()
            onNext()
        }
        StudioSteps(if (isDuel) StudioStep.SHAPE else StudioStep.TELL, isDuel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DinizSpacing.xl)) {
            Column(Modifier.padding(horizontal = DinizSpacing.lg).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                StudioLabel(tr("Ce que verront les gens"))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioWorkCard(session, Modifier.size(150.dp, 188.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f))
                        BasicText(tr("La première ligne devient le bandeau, à la place du titre, dans la typo des œuvres."), style = style)
                        BasicText(tr("Le reste se déplie sur l'œuvre quand on touche le bandeau."), style = style)
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
                    if (text.isEmpty()) {
                        BasicText(
                            if (session.isTrack) tr("Le titre du morceau…") else tr("Un texte, si tu veux…"),
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.4f)),
                        )
                    }
                    BasicTextField(
                        text, { value -> session.update { it.copy(text = value.take(2200)) } },
                        textStyle = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White), cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).semantics { contentDescription = tr("Texte de la publication") },
                    )
                }
                if (suggestions.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().background(Color(0xFF1A1A1D), RoundedCornerShape(12.dp))) {
                        suggestions.forEachIndexed { index, person ->
                            if (index > 0) StudioRule()
                            Row(
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f).clickable(role = Role.Button) { complete(person) },
                                ) {
                                    DinizAvatar(person.avatarUrl, person.displayName, 30.dp, onMedia = true)
                                    Column {
                                        BasicText("@${person.handle}", style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
                                        BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                                    }
                                }
                                if (index == 0 && session.draft.credits.none { it.handle == person.handle }) {
                                    // Un simple mot en semi-gras, comme sur l'iPhone.
                                    BasicText(
                                        tr("La créditer"), style = DinizTextStyles.ui(12.5.sp, FontWeight.SemiBold).copy(color = Color.White),
                                        modifier = Modifier.clickable(role = Role.Button) {
                                            complete(person)
                                            session.update { it.copy(credits = it.credits + CreditDraft(person.handle, "")) }
                                            crediting = true
                                        }.padding(vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val style = DinizTextStyles.ui(11.5.sp).copy(color = Color.White.copy(alpha = 0.45f))
                    BasicText(if (isDuel) "" else tr("Mentionner n'est pas créditer : on te le propose."), style = style, modifier = Modifier.weight(1f))
                    BasicText("${localNumber(text.length)} / ${localNumber(2200)}", style = style)
                }
            }
            if (!isDuel) StudioRow(tr("Crédits"), creditsSummary(session.draft.credits)) { crediting = true }
        }
    }
    if (crediting) StudioCreditsScreen(session) { crediting = false }
}

private fun creditsSummary(credits: List<CreditDraft>): String {
    val named = credits.filter { it.handle.isNotEmpty() }
    if (named.isEmpty()) return tr("Avec qui tu as créé")
    return named.joinToString(", ") { "@" + it.handle + if (it.role.isEmpty()) "" else " · " + it.role }
}

/** L'œuvre telle qu'elle paraîtra, en petit : son premier média (ou sa page, ou son disque), la première ligne en bandeau. */
@Composable
internal fun StudioWorkCard(session: StudioSession, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)).semantics { contentDescription = tr("Aperçu de l'œuvre") },
        contentAlignment = Alignment.BottomStart,
    ) {
        val page = session.draft.page
        val first = session.items.firstOrNull()
        when {
            page != null -> StudioPagePreview(page, "", compact = true)
            session.isTrack -> HabillageView(session.draft.habillage ?: Habillage.PLATINE, first?.preview, null, session.draft.text, false, Modifier.fillMaxSize().padding(6.dp))
            // Avec son filtre, ses réglages et son cadrage : c'est ce que les gens verront.
            first?.preview != null -> EditedPreview(first, session.draft.aspect, session.center.filters, original = false, fills = true)
        }
        val line = session.draft.text.lineSequence().firstOrNull().orEmpty()
        if (line.isNotEmpty() && page == null) {
            BasicText(
                line, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.oeuvre(19.sp).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f)),
                modifier = Modifier.padding(horizontal = 10.dp).padding(bottom = if (session.items.size > 1) 24.dp else 10.dp),
            )
        }
        if (session.items.size > 1) {
            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(minOf(session.items.size, 10)) { StudioDot(it == 0) }
            }
        }
    }
}

// ─── Crédits (C12) ───

private val ROLES get() = listOf(tr("Lumière"), tr("Image"), tr("Son"), tr("Montage"), tr("Texte"))

/**
 * Avec qui tu as créé : une recherche, puis chaque personne avec ses rôles (plusieurs possibles, réunis en
 * « Son · Montage », 40 signes au plus). Le crédit d'un son repris est posé d'office et ne se retire pas.
 */
@Composable
internal fun StudioCreditsScreen(session: StudioSession, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var people by remember { mutableStateOf(emptyList<Person>()) }
    var other by remember { mutableStateOf<Int?>(null) }
    var otherRole by remember { mutableStateOf("") }
    val search = LocalPeopleSearch.current
    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isEmpty()) {
            people = emptyList()
            return@LaunchedEffect
        }
        delay(200)
        people = runCatching { search.find(q) }.getOrDefault(emptyList()).take(5)
    }
    fun close() {
        session.update { it.copy(credits = it.credits.filter { c -> c.handle.isNotEmpty() }) }
        onClose()
    }
    fun add(handle: String) {
        val clean = handle.trim().trim('@', ' ').lowercase()
        query = ""
        if (clean.isEmpty() || session.draft.credits.any { it.handle == clean }) return
        session.update { it.copy(credits = it.credits + CreditDraft(clean, "")) }
    }
    fun toggle(role: String, index: Int) {
        session.update { draft ->
            val credits = draft.credits.toMutableList()
            val credit = credits.getOrNull(index) ?: return@update draft
            val roles = credit.role.split(" · ").filter { it.isNotEmpty() }.toMutableList()
            if (!roles.remove(role)) roles += role
            credits[index] = credit.copy(role = roles.joinToString(" · ").take(40))
            draft.copy(credits = credits)
        }
    }
    StudioFullScreen(onDismiss = ::close) {
        StudioBar("‹", tr("Crédits"), "OK", onLeading = ::close, onTrailing = ::close)
        StudioSteps(StudioStep.TELL)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg)) {
            BasicText(tr("Avec qui tu as créé ?"), style = DinizTextStyles.oeuvre(28.sp).copy(color = Color.White), modifier = Modifier.padding(bottom = 14.dp))
            DarkField(query, { query = it.take(31) }, tr("Cherche un nom ou un @"), onDone = { add(query) })
            people.forEach { person ->
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { add(person.handle) }.padding(vertical = 8.dp),
                ) {
                    DinizAvatar(person.avatarUrl, person.displayName, 30.dp, onMedia = true)
                    Column {
                        BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = Color.White))
                        BasicText("@${person.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            session.draft.credits.forEachIndexed { index, credit ->
                val chosen = credit.role.split(" · ").filter { it.isNotEmpty() }
                Column(Modifier.fillMaxWidth().topRule().padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText("@${credit.handle}", style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.weight(1f))
                        BasicText(tr("attend son accord"), style = DinizTextStyles.ui(12.sp).copy(color = Color.White.copy(alpha = 0.55f)))
                        StudioAction(tr("Retirer")) { session.update { it.copy(credits = it.credits.filterIndexed { k, _ -> k != index }) } }
                    }
                    RoleWords(ROLES + chosen.filter { it !in ROLES }, chosen, onToggle = { toggle(it, index) }, onOther = { other = index })
                    if (other == index) {
                        DarkField(otherRole, { otherRole = it }, tr("Un autre rôle"), onDone = {
                            val role = otherRole.trim()
                            if (role.isNotEmpty()) toggle(role, index)
                            otherRole = ""
                            other = null
                        })
                    }
                }
            }
            session.reusedSoundCredits.forEach { line ->
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().topRule().padding(vertical = 14.dp),
                ) {
                    Image(rememberVectorPainter(Icons.Outlined.Lock), null, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.55f)), modifier = Modifier.size(14.dp))
                    BasicText(line, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White), modifier = Modifier.weight(1f))
                    BasicText(tr("son repris · crédit d'office"), style = DinizTextStyles.ui(12.sp).copy(color = Color.White.copy(alpha = 0.55f)))
                }
            }
            BasicText(
                tr("Chaque personne créditée confirme. Tant qu'elle n'a pas confirmé, son nom s'affiche en attente."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth().topRule().padding(vertical = 16.dp),
            )
        }
    }
}

/** Les rôles d'une personne : des mots qui passent à la ligne, les choisis soulignés ; « Autre… » en écrit un. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleWords(roles: List<String>, chosen: List<String>, onToggle: (String) -> Unit, onOther: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        roles.forEach { role -> Word(role, role in chosen, 12.5.sp) { onToggle(role) } }
        Word(tr("Autre…"), false, 12.5.sp, onOther)
    }
}

/** Un mot qu'on touche : en blanc et souligné s'il est choisi. */
@Composable
private fun Word(title: String, on: Boolean, textSize: androidx.compose.ui.unit.TextUnit, onClick: () -> Unit) {
    BasicText(
        title,
        style = DinizTextStyles.ui(textSize, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.55f)),
        modifier = Modifier.semantics { selected = on }.clickable(role = Role.Button, onClick = onClick)
            .drawBehind { if (on) drawRect(Color.White, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx())) }
            .padding(vertical = 6.dp),
    )
}

/** Un champ sombre du studio : une ligne, son invite, « OK » au clavier. */
@Composable
private fun DarkField(value: String, onChange: (String) -> Unit, prompt: String, onDone: () -> Unit) {
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White)
    Box(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp)).padding(12.dp)) {
        if (value.isEmpty()) BasicText(prompt, style = style.copy(color = Color.White.copy(alpha = 0.4f)))
        BasicTextField(
            value, onChange, singleLine = true, textStyle = style, cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = prompt },
        )
    }
}

private fun Modifier.topRule() = drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }

/** Un écran du studio par-dessus le parcours (Crédits, Programmer) : sombre, plein écran, jamais refermé de lui-même. */
@Composable
internal fun StudioFullScreen(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DinizLayerEffect(DinizLayer.WORK, onDismiss)
        Column(
            Modifier.fillMaxSize().background(StudioBlack).statusBarsPadding().navigationBarsPadding().dismissKeyboardOnSwipeDown(),
            content = content,
        )
    }
}

// ─── Diffuser (C13) ───

/**
 * Diffuser : son domaine (ou Libre), quand (maintenant ou programmée), si les autres peuvent la remixer, et
 * sa protection (réglée dans Paramètres › Protection des œuvres). « Aperçu » montre l'œuvre telle quelle.
 */
@Composable
internal fun StudioShareStep(session: StudioSession, domains: List<ArtDomain>, onBack: () -> Unit, onNext: () -> Unit) {
    var scheduling by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf(false) }
    var protection by remember { mutableStateOf<WorkProtection?>(null) }
    LaunchedEffect(Unit) { protection = runCatching { session.center.repository.protection() }.getOrNull() }
    val draft = session.draft
    Column(Modifier.fillMaxSize()) {
        StudioBar("‹", tr("Diffuser"), tr("Aperçu"), onLeading = onBack, onTrailing = onNext)
        StudioSteps(StudioStep.SHARE)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = DinizSpacing.xl)) {
            val pad = Modifier.padding(horizontal = DinizSpacing.lg)
            val note = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f))
            if (session.reply == null) {
                StudioLabel(tr("Domaine"), pad)
                WordsWrap(domains + listOf(null), draft.salon, { it?.label ?: tr("Libre") }, pad) { salon -> session.update { it.copy(salon = salon) } }
                BasicText(
                    draft.salon?.let { tr("Le Général et ton profil. Son aura compte en %1\$s.", it.label) } ?: tr("Libre : le Général et ton profil seulement."),
                    style = note, modifier = pad.padding(bottom = 14.dp),
                )
                // Avec un domaine : Diniz peut la mettre en duel dans l'arène (ouverte par défaut).
                val salon = draft.salon
                if (salon != null && draft.battleId.isEmpty()) {
                    Row(pad.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(tr("Ouverte aux battles"), style = DinizTextStyles.ui(14.5.sp).copy(color = Color.White), modifier = Modifier.weight(1f))
                        StudioWords(listOf(true, false), draft.battleOpen, { if (it) tr("Oui") else tr("Non") }, { open -> session.update { it.copy(battleOpen = open) } },
                            textSize = DinizFontSize.body, spacing = 16, underlineRow = false)
                    }
                    BasicText(
                        if (draft.battleOpen) tr("Diniz peut la mettre en duel avec une œuvre de ton niveau, en %1\$s. Tu es prévenu avant le vote et tu peux la retirer.", salon.label)
                        else tr("Elle n'entrera jamais en battle."),
                        style = note, modifier = pad.padding(bottom = 14.dp),
                    )
                }
            }
            StudioLabel(tr("Quand"), pad)
            StudioWords(listOf(false, true), draft.scheduledAt != null, { if (it) tr("Programmer") else tr("Maintenant") }, { later ->
                if (later) scheduling = true else session.update { it.copy(scheduledAt = null) }
            }, pad)
            draft.scheduledAt?.let { at ->
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { scheduling = true }.padding(horizontal = DinizSpacing.lg, vertical = 8.dp),
                ) {
                    Glyph(Icons.Outlined.Schedule, 16)
                    BasicText(longDate(at), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White))
                }
            }
            Spacer(Modifier.height(14.dp))
            StudioLabel(tr("Les autres peuvent"), pad)
            Row(pad.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(tr("La remixer"), style = DinizTextStyles.ui(14.5.sp).copy(color = Color.White), modifier = Modifier.weight(1f))
                StudioWords(listOf(true, false), draft.remixOpen, { if (it) tr("Ouvert") else tr("Fermé") }, { open -> session.update { it.copy(remixOpen = open) } },
                    textSize = DinizFontSize.body, spacing = 16, underlineRow = false)
            }
            BasicText(tr("Ouvert : on peut la reprendre dans une nouvelle œuvre, toujours avec ton nom dessus."), style = note, modifier = pad.padding(bottom = 14.dp))
            if (session.ownsSound) OwnSound(session)
            // Seulement quand le serveur dit avoir le registre KHIS Rights : on ne promet pas une protection qu'on n'a pas.
            protection?.takeIf { it.isAvailable }?.let {
                StudioLabel(tr("Protection"), pad)
                ProtectionBlock(it.isEnabled)
            }
            if (draft.page == null) {
                StudioRow(tr("Décrire l'image"), draft.altText.ifEmpty { tr("pour qui ne voit pas") }) { describing = true }
            }
        }
    }
    if (scheduling) {
        StudioScheduleScreen(draft.scheduledAt ?: Instant.now().plusSeconds(3 * 3600), onDone = { at ->
            scheduling = false
            session.update { it.copy(scheduledAt = at) }
        }, onCancel = { scheduling = false })
    }
    if (describing) AltTextPanel(draft.altText, { text -> session.update { it.copy(altText = text) } }) { describing = false }
}

@Composable
private fun ProtectionBlock(on: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg, vertical = 12.dp).semantics(mergeDescendants = true) {},
    ) {
        Glyph(if (on) Icons.Outlined.VerifiedUser else Icons.Outlined.RemoveModerator, 18)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(if (on) tr("Protégée à la publication") else tr("Pas protégée"), style = DinizTextStyles.ui(14.5.sp, FontWeight.SemiBold).copy(color = Color.White))
            BasicText(
                if (on) tr("Son empreinte, son titre et sa date sont enregistrés dans KHIS Rights : la preuve que l'œuvre est à toi, depuis ce jour-là.")
                else tr("La protection de chaque publication est désactivée."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
            )
            BasicText(
                tr("Réglé dans Paramètres › Protection des œuvres"),
                style = DinizTextStyles.ui(12.sp).copy(color = Color.White.copy(alpha = 0.45f)), modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Mon son (une voix, une musique…) : il naît avec l'œuvre, je le nomme, je dis si les autres peuvent le reprendre. */
@Composable
private fun OwnSound(session: StudioSession) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DarkField(session.draft.soundName, { name -> session.update { it.copy(soundName = name.take(80)) } }, tr("Son original"), onDone = {})
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(tr("Utiliser mon son"), style = DinizTextStyles.ui(14.5.sp).copy(color = Color.White), modifier = Modifier.weight(1f))
            StudioWords(listOf(true, false), session.draft.soundOpen, { if (it) tr("Ouvert") else tr("Fermé") }, { open -> session.update { it.copy(soundOpen = open) } },
                textSize = DinizFontSize.body, spacing = 16, underlineRow = false)
        }
        BasicText(
            tr("Ton nom reste sur chaque œuvre qui le reprend. Tu pourras le fermer plus tard : les œuvres déjà publiées restent."),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
        )
    }
}

/** Des mots qui passent à la ligne : tous visibles d'un coup d'œil ; le choisi en blanc, souligné. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> WordsWrap(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { option -> Word(label(option), option == selected, 14.5.sp) { onSelect(option) } }
    }
}

@Composable
private fun Glyph(icon: ImageVector, size: Int, tint: Color = Color.White) =
    Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(size.dp))

/** « Mardi 3 décembre à 14:00 » : seule la première lettre prend la majuscule. */
internal fun longDate(at: Instant): String = inlineDate(at).replaceFirstChar { it.uppercase() }

/** La date au fil d'une phrase, telle que la langue l'écrit (« mardi 3 décembre 14:00 »). */
internal fun inlineDate(at: Instant): String = localPattern("EEEEdMMMMHHmm").withZone(ZoneId.systemDefault()).format(at)

// ─── Programmer (C14) ───

/**
 * Programmer : le jour en cartes, l'heure à la roue, et la phrase qui dit quand elle partira (entre 5 minutes et 30
 * jours). On peut la modifier ou l'annuler jusque-là, depuis Reprendre.
 */
@Composable
internal fun StudioScheduleScreen(initial: Instant, onDone: (Instant) -> Unit, onCancel: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var day by remember { mutableStateOf(initial.atZone(zone).toLocalDate().coerceIn(today, today.plusDays(29))) }
    val start = initial.atZone(zone).toLocalTime()
    var hour by remember { mutableStateOf(start.hour) }
    var minute by remember { mutableStateOf(start.minute) }
    val chosen = day.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant()
    val valid = chosen.isAfter(Instant.now().plusSeconds(300)) && chosen.isBefore(Instant.now().plusSeconds(30L * 24 * 3600))
    BackHandler(onBack = onCancel)
    StudioFullScreen(onDismiss = onCancel) {
        StudioBar("‹", tr("Programmer"), "OK", enabled = valid, onLeading = onCancel) { onDone(chosen) }
        StudioSteps(StudioStep.SHARE)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StudioLabel(tr("Le jour"), Modifier.padding(horizontal = DinizSpacing.lg).padding(bottom = 10.dp))
            val days = remember(today) { (0L until 30L).map { today.plusDays(it) } }
            // Les cartes des jours du design system, en blanc sur noir.
            DinizDayCards(
                days, day, onSelect = { day = it },
                contentPadding = PaddingValues(horizontal = DinizSpacing.lg),
                ink = Color.White, selectedInk = StudioBlack, selectedFill = Color.White, outline = Color.White.copy(alpha = 0.15f),
            )
            StudioLabel(tr("L'heure"), Modifier.padding(horizontal = DinizSpacing.lg).padding(top = 26.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                WheelColumn(24, hour, { "%02d".format(it) }, { hour = it }, tr("Heure"))
                BasicText(":", style = DinizTextStyles.ui(22.sp, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.padding(horizontal = 10.dp))
                WheelColumn(60, minute, { "%02d".format(it) }, { minute = it }, tr("Minutes"))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).padding(top = 10.dp)
                    .background(Color(0xFF161618), RoundedCornerShape(14.dp)).padding(16.dp),
            ) {
                Glyph(Icons.Outlined.Schedule, 18)
                BasicText(
                    tr("Elle partira %1\$s. Tu peux la modifier ou l'annuler jusque-là, depuis Reprendre.", inlineDate(chosen)),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White),
                )
            }
            BasicText(
                tr("De 5 minutes à 30 jours. Les médias continuent de s'envoyer en attendant."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = if (valid) 0.55f else 0.9f)),
                modifier = Modifier.padding(horizontal = DinizSpacing.lg).padding(top = 8.dp),
            )
        }
    }
}

/** Une roue : on la fait tourner, elle s'arrête sur une valeur ; celle du milieu est la choisie. */
@Composable
private fun WheelColumn(count: Int, selected: Int, label: (Int) -> String, onSelect: (Int) -> Unit, description: String) {
    val rowHeight = 38.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, count - 1))
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving) {
                val index = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > rowPx / 2) 1 else 0
                onSelect(index.coerceIn(0, count - 1))
            }
        }
    }
    val centered = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > rowPx / 2) 1 else 0
    Box(Modifier.width(72.dp).height(rowHeight * 5).semantics { contentDescription = "$description, ${label(selected)}" }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(rowHeight).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp)))
        LazyColumn(
            state = state, flingBehavior = rememberSnapFlingBehavior(state),
            contentPadding = PaddingValues(vertical = rowHeight * 2), modifier = Modifier.fillMaxSize(),
        ) {
            items(count) { k ->
                val distance = kotlin.math.abs(k - centered)
                Box(Modifier.fillMaxWidth().height(rowHeight), contentAlignment = Alignment.Center) {
                    BasicText(
                        label(k), style = DinizTextStyles.ui(if (distance == 0) 22.sp else 18.sp, if (distance == 0) FontWeight.SemiBold else FontWeight.Normal)
                            .copy(color = Color.White.copy(alpha = when (distance) { 0 -> 1f; 1 -> 0.5f; else -> 0.25f }), textAlign = TextAlign.Center),
                    )
                }
            }
        }
    }
}

// ─── Aperçu, puis Publier (C15) ───

private enum class Place { FEED, PROFILE }

/**
 * L'aperçu exact, comme dans le fil ou le profil ; en bas, le résumé et « Publier » (ou « Programmer »,
 * « Envoyer » pour un duel). Publier ferme le studio tout de suite : la barre en haut de l'app suit la suite.
 */
@Composable
internal fun StudioPreviewStep(session: StudioSession, onBack: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(Place.FEED) }
    var sending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // La clé de cette demande : la répéter (double appui, réseau coupé) ne publie qu'une fois.
    val key = remember { UUID.randomUUID().toString() }
    val isDuel = session.draft.battleId.isNotEmpty()
    val draft = session.draft
    var describing by remember { mutableStateOf(false) }
    fun send() {
        scope.launch {
            sending = true
            message = null
            session.update { it.copy(credits = it.credits.filter { c -> c.handle.isNotEmpty() }) }
            session.flush()
            try {
                val at = session.draft.scheduledAt
                if (at != null && !isDuel) session.center.schedule(session.draft, at)
                else session.center.publish(session.draft, key, session.items.firstOrNull()?.preview)
                onDone()
            } catch (rejected: DinizFailure.Rejected) {
                message = rejected.message
            } catch (_: Exception) {
                message = tr("Le serveur est injoignable. Ton brouillon est gardé : réessaie dans un instant.")
            }
            sending = false
        }
    }
    // Une image sans description : la demander d'abord, si le rappel est activé (Paramètres › Décrire les images).
    fun publishTapped() {
        val undescribed = session.draft.page == null && session.items.isNotEmpty() && session.draft.altText.isBlank()
        if (DinizPreferences.describeReminder && undescribed) describing = true else send()
    }
    if (describing) {
        AltTextPanel(draft.altText, { text -> session.update { it.copy(altText = text) } }, onPublish = { send() }) { describing = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PreviewContent(session, place)
        // Une page de texte : un voile court en haut, comme dans le fil ; sans lui, la barre blanche se perd sur un papier clair.
        val page = draft.page
        val veil = if (page == null) 0.55f else if (page.isLightPaper) 0.42f else 0.3f
        Box(Modifier.fillMaxWidth().fillMaxHeight(if (page == null) 0.5f else 0.13f).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = veil), Color.Transparent))))
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = DinizSpacing.sm)) {
                BasicText(
                    "‹", style = DinizTextStyles.ui(24.sp).copy(color = Color.White),
                    modifier = Modifier.align(Alignment.CenterStart).clickable(role = Role.Button, onClickLabel = tr("Retour"), onClick = onBack).padding(horizontal = 12.dp, vertical = 8.dp),
                )
                if (!isDuel) {
                    StudioWords(Place.entries, place, { when (it) { Place.FEED -> tr("Fil"); Place.PROFILE -> tr("Profil") } }, { place = it },
                        Modifier.align(Alignment.Center), textSize = 13.5.sp, spacing = 18, underlineRow = false)
                }
            }
            Spacer(Modifier.weight(1f))
            // Le résumé et l'action, sur une feuille sombre en bas.
            Column(
                Modifier.fillMaxWidth().background(StudioBlack, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText(summary(session), style = DinizTextStyles.ui(12.5.sp).copy(color = Color.White.copy(alpha = 0.55f)))
                val ids = session.items.map { it.uploadId }.filter { it.isNotEmpty() } + listOfNotNull(session.sound?.uploadId?.takeIf { it.isNotEmpty() })
                val overall = session.center.uploads.overall(ids)
                if (overall < 1f || !session.isDeclared) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioRing(overall, 14)
                    val done = session.items.count { (if (it.uploadId.isEmpty()) 0f else session.center.uploads.progress(it.uploadId) ?: 1f) >= 1f }
                    BasicText(
                        tr("Envoi des médias · %1\$d sur %2\$d · la publication attendra la fin", done, maxOf(session.items.size, 1)),
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
                    )
                }
                (message ?: session.message)?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color(0xFFB8A4FF))) }
                val ready = session.isDeclared && !sending
                val action = when {
                    isDuel -> tr("Envoyer")
                    draft.scheduledAt != null -> tr("Programmer")
                    else -> tr("Publier")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        action,
                        style = DinizTextStyles.ui(26.sp, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = if (ready) 1f else 0.4f), letterSpacing = (-0.4).sp),
                        modifier = Modifier.clickable(enabled = ready, role = Role.Button) { publishTapped() }.drawBehind { drawRect(Color.White.copy(alpha = if (ready) 1f else 0.4f), Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                            .padding(bottom = 2.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    if (sending) StudioRing(session.center.uploads.overall(ids), 18)
                }
            }
        }
    }
}

@Composable
private fun PreviewContent(session: StudioSession, place: Place) {
    val draft = session.draft
    if (place == Place.PROFILE) {
        // Dans mon profil : la première case de la grille, à côté de mes œuvres.
        Column(Modifier.fillMaxSize().padding(top = 120.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(2) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(3) { column ->
                        val cell = Modifier.weight(1f).aspectRatio(4f / 5f)
                        if (row == 0 && column == 0) StudioWorkCard(session, cell) else Box(cell.background(Color.White.copy(alpha = 0.06f)))
                    }
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val page = draft.page
        val habillage = draft.habillage
        val first = session.items.firstOrNull()
        when {
            // Comme dans le fil : la page en plein écran, sur son papier.
            page != null -> Box(Modifier.fillMaxSize().background(paperColor(page.paper))) {
                StudioPagePreview(page, "", compact = false, Modifier.padding(top = 70.dp, end = 56.dp, bottom = 230.dp))
                // Le son qui accompagne le texte, comme dans le fil.
                StudioPreviewSound(session)
            }
            session.isTrack && habillage != null -> HabillageView(habillage, first?.preview, null, draft.text, true, Modifier.padding(horizontal = 24.dp))
            // Comme dans le fil : la vidéo tourne, le montage se lit, le son s'entend.
            first != null -> StudioPreviewPlayback(session, Modifier.fillMaxSize())
        }
        BasicText(
            draft.text.lineSequence().firstOrNull().orEmpty(),
            style = DinizTextStyles.oeuvre(34.sp).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 2f), 24f)),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 64.dp, bottom = 210.dp),
        )
    }
}

private fun summary(session: StudioSession): String {
    val draft = session.draft
    val first = mutableListOf<String>()
    if (draft.battleId.isNotEmpty()) {
        first += tr("Participation au duel · anonyme jusqu'à la fin du vote")
    } else {
        first += draft.salon?.label ?: tr("Libre")
        first += draft.scheduledAt?.let { inlineDate(it) } ?: tr("maintenant")
    }
    first += when {
        draft.page != null -> tr("un texte")
        session.isTrack -> draft.habillage?.label ?: tr("un morceau")
        else -> trPlural("%1\$d médias", "%1\$d média", session.items.size)
    }
    val lines = mutableListOf(first.joinToString(" · "))
    val credits = draft.credits.filter { it.handle.isNotEmpty() }
    if (credits.isNotEmpty()) {
        val waiting = " " + tr("(attend son accord)")
        lines += tr("Crédits : %1\$s", credits.joinToString(", ") { "@" + it.handle + waiting })
    }
    return lines.joinToString("\n")
}
