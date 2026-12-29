package app.diniz.feature.messages

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.EmojiNature
import androidx.compose.material.icons.outlined.EmojiObjects
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import kotlinx.coroutines.launch
import org.json.JSONObject

/** La liste des émojis d'Unicode (tools/gen_emojis.py), lue une fois, réduite à ce que ce téléphone sait dessiner. */
internal object EmojiCatalog {
    data class Emoji(val e: String, val t: List<String>?)

    data class Group(val id: String, val emojis: List<Emoji>)

    @Volatile private var cached: List<Group>? = null

    fun groups(context: Context): List<Group> = cached ?: synchronized(this) {
        cached ?: load(context).also { cached = it }
    }

    private fun load(context: Context): List<Group> = runCatching {
        val root = JSONObject(context.assets.open("emojis.json").bufferedReader().use { it.readText() })
        // Ce que la police d'émojis du téléphone dessine vraiment (sinon, des carrés vides).
        val paint = Paint()
        val groups = root.getJSONArray("groups")
        (0 until groups.length()).map { g ->
            val group = groups.getJSONObject(g)
            val items = group.getJSONArray("emojis")
            val emojis = (0 until items.length()).mapNotNull { i ->
                val item = items.getJSONObject(i)
                val emoji = item.getString("e")
                val tones = item.optJSONArray("t")?.let { array -> (0 until array.length()).map { array.getString(it) } }
                Emoji(emoji, tones).takeIf { paint.hasGlyph(emoji) }
            }
            Group(group.getString("id"), emojis)
        }
    }.getOrDefault(emptyList())

    /** L'émoji dans la teinte choisie (0 à 4), s'il en a et que le téléphone la dessine ; sinon tel quel. */
    fun shown(emoji: Emoji, tone: Int, paint: Paint): String {
        val tones = emoji.t ?: return emoji.e
        if (tone !in 0..4) return emoji.e
        return tones[tone].takeIf { paint.hasGlyph(it) } ?: emoji.e
    }
}

private data class EmojiSection(val id: String, val title: String, val emojis: List<String>)

/**
 * Tous les émojis, sans clavier : les récents, puis les catégories d'Unicode ; une teinte de peau choisie une fois
 * s'applique partout. Rien ne s'y écrit : une réaction ne peut être qu'un émoji.
 */
@Composable
internal fun EmojiPanel(onPick: (String) -> Unit) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    // Teinte et récents : des préférences de cet appareil.
    val prefs = remember { context.getSharedPreferences("diniz.reactions", Context.MODE_PRIVATE) }
    var tone by remember { mutableIntStateOf(prefs.getInt("tone", -1)) }
    var recents by remember { mutableStateOf(prefs.getString("recent", "").orEmpty().split('\n').filter { it.isNotEmpty() }) }
    val groups = remember { EmojiCatalog.groups(context) }
    val paint = remember { Paint() }
    val sections = remember(tone, recents) {
        val all = groups.map { group -> EmojiSection(group.id, title(group.id), group.emojis.map { EmojiCatalog.shown(it, tone, paint) }) }
        if (recents.isEmpty()) all else listOf(EmojiSection("recent", tr("Récents"), recents)) + all
    }
    // L'indice, dans la grille, du titre de chaque catégorie : la barre du haut y saute.
    val starts = remember(sections) {
        var index = 0
        sections.associate { section -> (section.id to index).also { index += 1 + section.emojis.size } }
    }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val current by remember(starts) {
        derivedStateOf { starts.entries.lastOrNull { it.value <= grid.firstVisibleItemIndex }?.key ?: sections.firstOrNull()?.id }
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(top = DinizSpacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                tr("Toutes les réactions"), maxLines = 1,
                style = DinizTextStyles.ui(16.sp, FontWeight.SemiBold).copy(color = colors.textPrimary),
                modifier = Modifier.weight(1f),
            )
            listOf("👋", "👋🏻", "👋🏼", "👋🏽", "👋🏾", "👋🏿").forEachIndexed { index, hand ->
                val value = index - 1
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(32.dp)
                        .background(if (tone == value) colors.surfaceRaised else Color.Transparent, CircleShape)
                        .clickable(role = Role.RadioButton) {
                            tone = value
                            prefs.edit().putInt("tone", value).apply()
                        }
                        .semantics { contentDescription = toneName(value); selected = tone == value },
                ) { BasicText(hand, style = DinizTextStyles.ui(20.sp)) }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            sections.forEach { section ->
                val on = current == section.id
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f).heightIn(min = 36.dp)
                        .clickable(role = Role.Tab) { scope.launch { grid.animateScrollToItem(starts[section.id] ?: 0) } }
                        .semantics { contentDescription = section.title; selected = on },
                ) {
                    Image(
                        rememberVectorPainter(icon(section.id)), contentDescription = null,
                        colorFilter = ColorFilter.tint(if (on) colors.textPrimary else colors.textMuted), modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        LazyVerticalGrid(columns = GridCells.Fixed(8), state = grid, modifier = Modifier.fillMaxWidth().height(400.dp)) {
            sections.forEach { section ->
                item(key = "title-${section.id}", span = { GridItemSpan(maxLineSpan) }) {
                    BasicText(
                        section.title.uppercase(),
                        style = DinizTextStyles.label.copy(color = colors.textMuted),
                        modifier = Modifier.padding(vertical = DinizSpacing.sm).semantics { heading() },
                    )
                }
                items(section.emojis, key = { "${section.id}-$it" }) { emoji ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) {
                            val list = (listOf(emoji) + recents.filter { it != emoji }).take(24)
                            prefs.edit().putString("recent", list.joinToString("\n")).apply()
                            recents = list
                            onPick(emoji)
                        }.semantics { contentDescription = tr("Réagir %1\$s", emoji) },
                    ) { BasicText(emoji, style = DinizTextStyles.ui(28.sp)) }
                }
            }
        }
        Spacer(Modifier.height(DinizSpacing.xs))
    }
}

private fun title(id: String): String = when (id) {
    "smileys" -> tr("Visages et émotions")
    "people" -> tr("Personnes")
    "nature" -> tr("Animaux et nature")
    "food" -> tr("Nourriture et boissons")
    "travel" -> tr("Voyages et lieux")
    "activities" -> tr("Activités")
    "objects" -> tr("Objets")
    "symbols" -> tr("Symboles")
    else -> tr("Drapeaux")
}

private fun icon(id: String): ImageVector = when (id) {
    "recent" -> Icons.Outlined.Schedule
    "smileys" -> Icons.Outlined.EmojiEmotions
    "people" -> Icons.Outlined.WavingHand
    "nature" -> Icons.Outlined.EmojiNature
    "food" -> Icons.Outlined.Restaurant
    "travel" -> Icons.Outlined.DirectionsCar
    "activities" -> Icons.Outlined.SportsSoccer
    "objects" -> Icons.Outlined.EmojiObjects
    "symbols" -> Icons.Outlined.FavoriteBorder
    else -> Icons.Outlined.Flag
}

private fun toneName(value: Int): String = when (value) {
    0 -> tr("Peau claire")
    1 -> tr("Peau moyennement claire")
    2 -> tr("Peau mate")
    3 -> tr("Peau moyennement foncée")
    4 -> tr("Peau foncée")
    else -> tr("Sans teinte")
}
