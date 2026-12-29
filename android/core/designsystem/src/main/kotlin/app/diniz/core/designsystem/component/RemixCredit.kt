package app.diniz.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizFonts
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.RemixOrigin
import app.diniz.core.domain.tr

/** « Remix de @artiste · Titre » : le crédit d'un remix, sur l'œuvre comme dans le montage. Il ne s'enlève pas. */
private fun remixCredit(origin: RemixOrigin, titleSize: TextUnit): AnnotatedString = buildAnnotatedString {
    append(tr("Remix de "))
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("@${origin.handle}") }
    if (origin.title.isNotEmpty()) append(" · ")
    withStyle(SpanStyle(fontFamily = DinizFonts.oeuvre, fontSize = titleSize)) { append(origin.title) }
}

/** Le crédit d'un remix sur une ligne, blanc (il se pose sur l'œuvre). */
@Composable
fun RemixCreditText(origin: RemixOrigin, size: TextUnit = DinizFontSize.body, modifier: Modifier = Modifier) {
    BasicText(
        remixCredit(origin, (size.value + 2).sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = DinizTextStyles.ui(size).copy(color = Color.White),
        modifier = modifier,
    )
}

/** En haut du montage d'un remix : à qui est l'original, et que son nom restera sur la publication. */
@Composable
fun RemixMontageBanner(origin: RemixOrigin, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val text = buildAnnotatedString {
        append(remixCredit(origin, DinizFontSize.body))
        append(tr(". Son nom reste sur ta publication."))
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .padding(horizontal = DinizSpacing.lg)
            .fillMaxWidth()
            .background(colors.aura.copy(alpha = 0.16f), shape)
            .border(1.dp, colors.auraTextOnMedia.copy(alpha = 0.35f), shape)
            .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm)
            .semantics(mergeDescendants = true) {},
    ) {
        Image(
            rememberVectorPainter(Icons.Outlined.Autorenew), contentDescription = null,
            colorFilter = ColorFilter.tint(colors.auraTextOnMedia), modifier = Modifier.padding(top = 1.dp).size(15.dp),
        )
        BasicText(text, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White))
    }
}
