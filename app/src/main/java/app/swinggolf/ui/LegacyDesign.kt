package app.swinggolf.ui

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import app.swinggolf.data.Grade

/* ANCIEN STYLE, en cours de remplacement par Design.kt (DESIGN.md). À supprimer quand plus aucun écran ne s'en sert.

 * Éléments visuels communs : fond noir, cartes gris foncé, verre translucide sur la vidéo,
 * vert pour l'action principale. Tous les écrans s'en servent pour rester cohérents.
 */

val Surface1 = Color(0xFF1C1C1E)
val Surface2 = Color(0xFF2C2C2E)
/** Verre posé sur la vidéo : assez opaque pour rester lisible sur un ciel clair. */
val GlassBg = Color(0xB31C1C1E)
val GlassEdge = Color(0x29FFFFFF)
val Yellow = Color(0xFFFFD60A)
val Blue = Color(0xFF0A84FF)

fun gradeColor(g: Grade) = when (g) {
    Grade.OK -> Green
    Grade.WARN -> Orange
    Grade.BAD -> Red
    Grade.INFO -> Muted
}

/** Dégradés sombres en haut et en bas d'une image, sous les commandes. */
val TopScrim = Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))

/** Carte pleine, pour les écrans sur fond noir. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface1)
            .padding(padding),
        content = content,
    )
}

/** Verre translucide, pour les commandes posées sur la vidéo ou la caméra. */
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(GlassBg)
            .border(0.5.dp, GlassEdge, shape),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(
    text.uppercase(),
    color = Muted,
    fontSize = 12.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.6.sp,
    modifier = modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp),
)

/** Bouton principal pleine largeur, en forme de gélule. */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Green,
    textColor: Color = Color.Black,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(CircleShape)
            .background(if (enabled) color else Surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) textColor else Muted, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Bouton rond avec un symbole (pas de bibliothèque d'icônes). */
@Composable
fun RoundButton(
    symbol: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    background: Color = GlassBg,
    contentColor: Color = Color.White,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .border(0.5.dp, GlassEdge, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (enabled) contentColor else Muted
        // Certaines polices système dessinent ⚙ en émoji couleur : on trace la roue nous-mêmes.
        if (symbol == "⚙") GearIcon(tint, Modifier.size(size * 0.46f))
        else Text(symbol, color = tint, fontSize = (size.value * 0.42f).sp, textAlign = TextAlign.Center)
    }
}

/** Roue crantée monochrome. */
@Composable
fun GearIcon(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2f
        val body = r * 0.70f
        val toothW = r * 0.36f
        repeat(8) { i ->
            rotate(i * 45f, c) {
                drawRoundRect(
                    color,
                    topLeft = androidx.compose.ui.geometry.Offset(c.x - toothW / 2, c.y - r),
                    size = androidx.compose.ui.geometry.Size(toothW, r * 0.5f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(toothW * 0.25f),
                )
            }
        }
        val hole = r * 0.30f
        drawCircle(
            color, (body + hole) / 2f, c,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = body - hole),
        )
    }
}

/** Petite étiquette arrondie ; cliquable si onClick est donné. */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    color: Color = Surface2,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) Color.White else color)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(PaddingValues(horizontal = 14.dp, vertical = 8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Choix exclusif sur une ligne (segments égaux). */
@Composable
fun OldSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface2)
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (i == selected) Color(0xFF636366) else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Ligne de choix qui défile horizontalement (clubs, vitesses…). */
@Composable
fun ChoiceRow(items: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, color: Color = Surface2) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { i, s -> Pill(s, selected = i == selected, color = color, onClick = { onSelect(i) }) }
    }
}

/** Grande valeur avec son libellé, pour les résultats. */
@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier, accent: Color = Color.White) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Surface2)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(value, color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

val Green = Color(0xFF30D158)
val Orange = Color(0xFFFF9F0A)
val Red = Color(0xFFFF453A)
val Muted = Color(0x9EEBEBF5)
