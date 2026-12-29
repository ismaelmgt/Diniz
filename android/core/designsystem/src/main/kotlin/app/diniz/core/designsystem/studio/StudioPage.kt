package app.diniz.core.designsystem.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizFonts
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.TextPage
import app.diniz.core.domain.tr
import java.time.LocalDate

private enum class PageTool { WRITE, LAYOUT, PAPER }

/** Le champ de la page à rendre actif, une fois la page affichée. */
private enum class PageFocus { HEADING, BODY }

/** Autant de pages qu'un carrousel a de médias. */
private const val PAGES_LIMIT = 10

/**
 * Un texte (C10) : un poème, une page, mis en forme ; ou plusieurs pages, qui se liront comme un carrousel (autant
 * qu'un carrousel a de médias). On l'écrit sur la page elle-même ; la mise en page (Page, Grand titre, Citation,
 * Manuscrit) et le papier (les six de DINIZ) se choisissent en dessous et valent pour toutes les pages. Le texte reste
 * un vrai texte : lisible par tous, cherchable, traduisible.
 */
@Composable
internal fun StudioPageStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    var tool by remember { mutableStateOf(PageTool.WRITE) }
    // La page qu'on écrit.
    var index by remember { mutableIntStateOf(0) }
    var pendingFocus by remember { mutableStateOf<PageFocus?>(null) }
    val focus = LocalFocusManager.current
    val heading = remember { FocusRequester() }
    val body = remember { FocusRequester() }
    // Un son peut accompagner le texte, joué pendant qu'on le lit : le même que sur des photos.
    val music = rememberStudioMusic(session)
    val pages = session.draft.pages.ifEmpty { listOf(TextPage()) }
    val at = index.coerceIn(0, pages.lastIndex)
    val page = pages[at]

    /** Le titre ou le texte de la page qu'on écrit. */
    fun update(change: (TextPage) -> TextPage) = session.update { draft ->
        val all = draft.pages.ifEmpty { listOf(TextPage()) }
        val target = index.coerceIn(0, all.lastIndex)
        draft.copy(pages = all.mapIndexed { i, it -> if (i == target) change(it) else it })
    }

    /** La mise en page et le papier : les mêmes pour toutes les pages, pour que le texte se lise d'un seul tenant. */
    fun updateAll(change: (TextPage) -> TextPage) = session.update { draft ->
        draft.copy(pages = draft.pages.ifEmpty { listOf(TextPage()) }.map(change))
    }

    fun focusOn(target: TextPage) {
        pendingFocus = if (target.heading.isEmpty()) PageFocus.HEADING else PageFocus.BODY
    }

    /** Aller à une page ; en écriture, le curseur la suit. */
    fun go(target: Int) {
        if (target !in pages.indices) return
        index = target
        if (tool == PageTool.WRITE) focusOn(pages[target])
    }

    /** Une page de plus, après celle qu'on écrit : même mise en page, même papier. */
    fun addPage() {
        if (pages.size >= PAGES_LIMIT) return
        session.update { it.copy(pages = pages.toMutableList().apply { add(at + 1, TextPage(layout = page.layout, paper = page.paper)) }) }
        index = at + 1
        tool = PageTool.WRITE
        pendingFocus = PageFocus.BODY
    }

    /** Enlève la page qu'on écrit (sans confirmation) ; il en reste toujours une. */
    fun removePage() {
        if (pages.size <= 1) return
        val remaining = pages.toMutableList().apply { removeAt(at) }
        session.update { it.copy(pages = remaining) }
        index = at.coerceAtMost(remaining.lastIndex)
    }

    /** Les pages restées vides ne partent pas. */
    fun dropEmptyPages() {
        val written = pages.filter { it.isWritten }
        session.update { it.copy(pages = written.ifEmpty { listOf(pages.first()) }) }
        index = 0
    }

    Column(Modifier.fillMaxSize()) {
        StudioBar("‹", tr("Un texte"), tr("Suivant"), enabled = pages.any { it.isWritten }, onLeading = onBack) {
            focus.clearFocus()
            dropEmptyPages()
            onNext()
        }
        StudioSteps(StudioStep.SHAPE, isDuel = session.draft.battleId.isNotEmpty())
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Au-dessus de la page, calés sur ses bords : la pastille du son posé (à gauche) et la note qui ouvre la musique
            // (à droite), comme sur l'aperçu des photos, sans rien cacher de ce qu'on écrit.
            Row(Modifier.padding(top = 6.dp).width(300.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                StudioMusicPill(music, session)
                Spacer(Modifier.weight(1f))
                MusicNote({
                    focus.clearFocus()
                    music.openFromNote(session)
                })
            }
            // Une page neuve à chaque changement : ses champs repartent de son propre texte.
            key(at) {
                EditablePage(page, ::update, heading, body, Modifier.size(300.dp, 375.dp))
            }
            PageStrip(pages.size, at, onGo = ::go, onAdd = ::addPage, onRemove = ::removePage)
            when (tool) {
                PageTool.WRITE -> BasicText(
                    tr("Touche le titre ou le texte de la page pour écrire."),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                )
                PageTool.LAYOUT -> Column(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioLabel(tr("Mise en page"))
                    StudioWords(TextPage.Layout.entries, page.layout, ::layoutLabel, { value -> updateAll { it.copy(layout = value) } }, textSize = 13.5.sp, spacing = 18)
                }
                PageTool.PAPER -> Column(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioLabel(tr("Papier"))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextPage.PAPERS.forEach { paper ->
                            val on = page.paper == paper
                            Box(
                                Modifier.size(40.dp)
                                    .border(2.dp, if (on) Color.White else Color.Transparent, CircleShape)
                                    .padding(3.dp)
                                    .background(paperColor(paper), CircleShape)
                                    .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                    .semantics { selected = on; contentDescription = tr("Papier") }
                                    .clickable(role = Role.Button) { updateAll { it.copy(paper = paper) } },
                            )
                        }
                    }
                }
            }
            BasicText(
                tr("Écrit dans les deux polices de Diniz. Le texte reste un vrai texte : lisible par tous, cherchable, traduisible."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg),
            )
        }
        StudioWords(
            PageTool.entries, tool,
            { when (it) { PageTool.WRITE -> tr("Écrire"); PageTool.LAYOUT -> tr("Mise en page"); PageTool.PAPER -> tr("Papier") } },
            { picked ->
                tool = picked
                if (picked == PageTool.WRITE) focusOn(page) else focus.clearFocus()
            },
            Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp), spacing = 26, underlineRow = false,
        )
    }
    LaunchedEffect(Unit) { if (!page.isWritten) pendingFocus = PageFocus.HEADING }
    // Le champ demandé, une fois la page (éventuellement nouvelle) composée.
    LaunchedEffect(at, pendingFocus) {
        when (pendingFocus) {
            PageFocus.HEADING -> runCatching { heading.requestFocus() }
            PageFocus.BODY -> runCatching { body.requestFocus() }
            null -> Unit
        }
        pendingFocus = null
    }
}

/**
 * Les pages du texte, en une ligne qui tient toujours dans la largeur de la page : ‹ « 3 / 9 » › pour aller d'une page
 * à l'autre, « + Page » pour en ajouter une après celle-ci, « Retirer » pour enlever celle qu'on écrit.
 */
@Composable
private fun PageStrip(count: Int, current: Int, onGo: (Int) -> Unit, onAdd: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.width(300.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        StripArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Page précédente"), enabled = current > 0) { onGo(current - 1) }
        BasicText(
            "${current + 1} / $count",
            style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textAlign = TextAlign.Center, fontFeatureSettings = "tnum"),
            maxLines = 1,
            modifier = Modifier.widthIn(min = 44.dp).clearAndSetSemantics { contentDescription = tr("Page %1\$s sur %2\$s", current + 1, count) },
        )
        StripArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Page suivante"), enabled = current < count - 1) { onGo(current + 1) }
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        if (count < PAGES_LIMIT) {
            Box(
                Modifier.height(32.dp)
                    .clip(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    .clickable(role = Role.Button, onClick = onAdd)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(tr("+ Page"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = Color.White), maxLines = 1, softWrap = false)
            }
        }
        if (count > 1) {
            Box(
                Modifier.heightIn(min = 32.dp)
                    .clearAndSetSemantics { contentDescription = tr("Retirer la page %1\$s", current + 1); role = Role.Button }
                    .clickable(role = Role.Button, onClick = onRemove)
                    .padding(start = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(tr("Retirer"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.6f)), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Une flèche du sélecteur de pages : estompée quand on ne peut pas aller plus loin. */
@Composable
private fun StripArrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp)
            .alpha(if (enabled) 1f else 0.25f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(22.dp))
    }
}

private fun layoutLabel(layout: TextPage.Layout) = when (layout) {
    TextPage.Layout.PAGE -> tr("Page")
    TextPage.Layout.TITRE -> tr("Grand titre")
    TextPage.Layout.CITATION -> tr("Citation")
    TextPage.Layout.MANUSCRIT -> tr("Manuscrit")
}

internal fun paperColor(paper: Long) = Color(0xFF000000 or paper)

internal fun inkColor(page: TextPage) = if (page.isLightPaper) Color(0xFF16140F) else Color(0xFFF2EEE6)

/** La police du titre d'une page, selon sa mise en page ; [compact] : la moitié (vignettes). */
internal fun pageHeadingStyle(layout: TextPage.Layout, compact: Boolean): TextStyle {
    val scale = if (compact) 0.5f else 1f
    return when (layout) {
        TextPage.Layout.TITRE -> DinizTextStyles.oeuvre(46.sp * scale)
        TextPage.Layout.CITATION -> DinizTextStyles.ui(13.sp * scale)
        TextPage.Layout.MANUSCRIT -> TextStyle(fontFamily = DinizFonts.manuscrit, fontSize = 30.sp * scale)
        TextPage.Layout.PAGE -> DinizTextStyles.oeuvre(30.sp * scale)
    }
}

/** La police du texte d'une page, selon sa mise en page. */
internal fun pageBodyStyle(layout: TextPage.Layout, compact: Boolean): TextStyle {
    val scale = if (compact) 0.5f else 1f
    return when (layout) {
        TextPage.Layout.CITATION -> DinizTextStyles.oeuvre(24.sp * scale)
        TextPage.Layout.MANUSCRIT -> TextStyle(fontFamily = DinizFonts.manuscrit, fontSize = 20.sp * scale)
        else -> DinizTextStyles.ui(13.5.sp * scale).copy(lineHeight = (13.5f * scale + (if (compact) 2f else 6f)).sp)
    }
}

/** La page elle-même, où l'on écrit : son titre et son texte, dans sa mise en page et sur son papier. */
@Composable
private fun EditablePage(page: TextPage, update: ((TextPage) -> TextPage) -> Unit, heading: FocusRequester, body: FocusRequester, modifier: Modifier) {
    val ink = inkColor(page)
    val centered = page.layout == TextPage.Layout.CITATION
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier.shadow(15.dp).background(paperColor(page.paper)).padding(horizontal = 30.dp, vertical = 34.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (centered) Spacer(Modifier.weight(1f))
        PageField(page.heading, { value -> update { it.copy(heading = value.take(TextPage.HEADING_LIMIT)) } }, tr("Un titre"), pageHeadingStyle(page.layout, false), ink, align, heading)
        PageField(page.body, { value -> update { it.copy(body = value.take(TextPage.BODY_LIMIT)) } }, tr("Le texte de la page"), pageBodyStyle(page.layout, false), ink, align, body)
        Spacer(Modifier.weight(1f))
        BasicText(
            "@" + tr("toi").uppercase() + " · " + LocalDate.now().year,
            style = DinizTextStyles.ui(11.sp).copy(color = ink.copy(alpha = 0.55f), letterSpacing = 1.4.sp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PageField(value: String, onChange: (String) -> Unit, prompt: String, style: TextStyle, ink: Color, align: TextAlign, focus: FocusRequester) {
    Box(Modifier.fillMaxWidth()) {
        if (value.isEmpty()) BasicText(prompt, style = style.copy(color = ink.copy(alpha = 0.35f), textAlign = align), modifier = Modifier.fillMaxWidth())
        BasicTextField(
            value, onChange, textStyle = style.copy(color = ink, textAlign = align), cursorBrush = SolidColor(ink),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = prompt },
        )
    }
}

/** Une page dessinée en vrai texte (aperçus) : la même mise en page que l'image de couverture du serveur. */
@Composable
internal fun StudioPagePreview(page: TextPage, signature: String, compact: Boolean, modifier: Modifier = Modifier) {
    val ink = inkColor(page)
    val centered = page.layout == TextPage.Layout.CITATION
    Column(
        modifier.fillMaxSize().background(paperColor(page.paper)).padding(if (compact) 12.dp else 30.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp),
    ) {
        if (centered) {
            Spacer(Modifier.weight(1f))
            BasicText("« ${page.body} »", style = pageBodyStyle(page.layout, compact).copy(color = ink, textAlign = TextAlign.Center))
            if (page.heading.isNotEmpty()) BasicText(page.heading, style = pageHeadingStyle(page.layout, compact).copy(color = ink))
        } else {
            if (page.heading.isNotEmpty()) BasicText(page.heading, style = pageHeadingStyle(page.layout, compact).copy(color = ink))
            BasicText(page.body, style = pageBodyStyle(page.layout, compact).copy(color = ink))
        }
        Spacer(Modifier.weight(1f))
        if (signature.isNotEmpty()) BasicText(signature.uppercase(), style = DinizTextStyles.ui(if (compact) 7.sp else 11.sp).copy(color = ink.copy(alpha = 0.55f)))
    }
}
