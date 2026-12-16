package app.swinggolf.ui

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.swinggolf.R
import app.swinggolf.data.Grade
import java.util.Locale

/*
 * Tokens et composants de DESIGN.md (à lire en entier avant de toucher l'UI).
 * Aucun écran ne doit utiliser de couleur, taille, espacement ou rayon qui ne vienne pas d'ici.
 */

/** Palette d'un mode (DESIGN.md §3 : clair par défaut, sombre selon le thème de l'appareil). */
class Palette(
    val bg: Color,
    val surface: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val line: Color,
    val ok: Color,
    val warn: Color,
    val error: Color,
    val dark: Boolean,
)

val LightPalette = Palette(
    bg = Color(0xFFF6F5F2),
    surface = Color(0xFFFCFBF9),
    ink = Color(0xFF232420),
    ink2 = Color(0xFF4A4C46),
    ink3 = Color(0xFF6B6D65),
    line = Color(0xFFE3E1DB),
    ok = Color(0xFF2F7D4F),
    warn = Color(0xFFB7791F),
    error = Color(0xFFB3261E),
    dark = false,
)

/** Mode sombre : fond video-bg, encres claires, statuts éclaircis pour garder ≥ 4,5:1. */
val DarkPalette = Palette(
    bg = Color(0xFF141512),
    surface = Color(0xFF1D1E1A),
    ink = Color(0xFFF6F5F2),
    ink2 = Color(0xFFC9C7C0),
    ink3 = Color(0xFF9C9E95),
    line = Color(0xFF34352F),
    ok = Color(0xFF5DB07E),
    warn = Color(0xFFD49A3C),
    error = Color(0xFFE8675D),
    dark = true,
)

/**
 * Couleurs (DESIGN.md §3). Les neutres et les statuts suivent le thème de l'appareil : ce sont des
 * getters, à relire à chaque usage (ne jamais les copier dans une val). L'accent, la vidéo et tout
 * ce qui se pose sur la vidéo sont identiques dans les deux modes.
 */
object Ui {
    /** Palette courante ; choisie par [SwingGolfTheme] selon le thème système. */
    var palette by mutableStateOf(LightPalette)
        internal set

    val Bg get() = palette.bg
    val Surface get() = palette.surface
    val Ink get() = palette.ink
    val Ink2 get() = palette.ink2
    val Ink3 get() = palette.ink3
    val Line get() = palette.line
    val Ok get() = palette.ok
    val Warn get() = palette.warn
    val Error get() = palette.error
    val isDark get() = palette.dark

    val Accent = Color(0xFFC8431D)
    val AccentPressed = Color(0xFFA93713)
    val OnAccent = Color(0xFFFCFBF9)
    val VideoBg = Color(0xFF141512)
    val Scrim = Color(0x99141512)

    /** Texte et icônes posés sur la vidéo (jamais de blanc pur), dans les deux modes. */
    val OnVideo = Color(0xFFFCFBF9)
    /** Texte secondaire sur la vidéo, sur scrim ou verre. */
    val OnVideo2 = Color(0xFFE3E1DB)
    /** Repères d'alignement : lignes blanches à 60 %. */
    val Guide = OnVideo.copy(alpha = .6f)
    /** Voile sous une feuille ouverte, identique dans les deux modes. */
    val SheetScrim = VideoBg.copy(alpha = .32f)
}

/** Grille de 8 (DESIGN.md §3 Espacement). Marges d'écran : s24. */
object Space {
    val s8 = 8.dp
    val s16 = 16.dp
    val s24 = 24.dp
    val s32 = 32.dp
    val s48 = 48.dp
    val s64 = 64.dp
}

/** Rayons : champs 8, vignettes et feuilles 12, boutons et pastilles en gélule. */
object Radius {
    val field = RoundedCornerShape(8.dp)
    val thumb = RoundedCornerShape(12.dp)
    val sheet = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val pill = CircleShape
}

/** Cibles tactiles : 48 au minimum, 56 pour les actions clés (gants). */
object Touch {
    val min = 48.dp
    val key = 56.dp
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Bricolage = FontFamily(
    variable(R.font.bricolage_grotesque, 500),
    variable(R.font.bricolage_grotesque, 600),
)
val Instrument = FontFamily(
    variable(R.font.instrument_sans, 400),
    variable(R.font.instrument_sans, 500),
    variable(R.font.instrument_sans, 600),
)

/** Niveaux de texte (DESIGN.md §3 Typographie). Les chiffres qui changent sont en tabular-nums. */
object Typo {
    private const val TNUM = "tnum"
    val metric = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 48.sp, lineHeight = 52.sp, fontFeatureSettings = TNUM)
    /** Getter : la couleur ink-2 dépend du mode. */
    val unit get() = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(500), fontSize = 24.sp, lineHeight = 28.sp, color = Ui.Ink2)
    val headline = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 28.sp, lineHeight = 34.sp)
    val title = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 20.sp, lineHeight = 26.sp)
    val body = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(400), fontSize = 16.sp, lineHeight = 24.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight(500))
    val label = TextStyle(fontFamily = Instrument, fontWeight = FontWeight(600), fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.04.em)

    /** Même style, chiffres à chasse fixe (timer, tempo, angles). */
    fun tabular(style: TextStyle) = style.copy(fontFeatureSettings = TNUM)
}

/** Mouvement : 120 ms pour les actions, 240 ms pour écrans et feuilles, easing (0.4, 0, 0.2, 1). */
object Motion {
    const val FAST = 120
    const val SCREEN = 240
    val ease = FastOutSlowInEasing
}

/** Faux si l'utilisateur a coupé les animations dans les réglages système. */
@Composable
fun animationsOn(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
}

/** Animation courte (120 ms), ou immédiate si les animations sont coupées. */
@Composable
fun <T> fast(): TweenSpec<T> = tween(if (animationsOn()) Motion.FAST else 0, easing = Motion.ease)

/** Transition d'écran ou de feuille (240 ms), ou immédiate si les animations sont coupées. */
@Composable
fun <T> slow(): TweenSpec<T> = tween(if (animationsOn()) Motion.SCREEN else 0, easing = Motion.ease)

/** Nombre au format français : virgule décimale. */
fun fmt(value: Double, decimals: Int = 1): String = String.format(Locale.FRANCE, "%.${decimals}f", value)

/**
 * Couleur d'une valeur mesurée : une valeur dans la cible reste en ink, un écart passe en warn.
 * La couleur n'est jamais seule : afficher aussi [statusText].
 */
fun statusColor(g: Grade, onVideo: Boolean = false): Color = when (g) {
    Grade.OK, Grade.INFO -> if (onVideo) Ui.OnVideo else Ui.Ink
    Grade.WARN, Grade.BAD -> Ui.Warn
}

/** Texte qui double la couleur de statut (DESIGN.md §7). Vide quand la valeur est dans la cible. */
fun statusText(g: Grade): String = when (g) {
    Grade.WARN -> "limite"
    Grade.BAD -> "hors cible"
    else -> ""
}

// ---------------------------------------------------------------- Texte

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Ui.Ink3) =
    Text(text.uppercase(Locale.FRANCE), modifier, color = color, style = Typo.label)

/** Chiffre 48 + unité 24, alignés sur la ligne de base. */
@Composable
fun MetricValue(value: String, unit: String?, modifier: Modifier = Modifier, color: Color = Ui.Ink, unitColor: Color = Ui.Ink2) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(value, Modifier.alignByBaseline(), color = color, style = Typo.metric)
        if (unit != null) Text(unit, Modifier.alignByBaseline().padding(start = Space.s8), color = unitColor, style = Typo.unit)
    }
}

/** Séparateur 1 px. */
@Composable
fun HLine(modifier: Modifier = Modifier, color: Color = Ui.Line) =
    Box(modifier.fillMaxWidth().height(1.dp).background(color))

/** Bloc gris aux dimensions réelles de l'élément attendu (chargement). */
@Composable
fun Skeleton(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = Radius.thumb) =
    Box(modifier.clip(shape).background(Ui.Line))

// ---------------------------------------------------------------- Boutons

/**
 * Bouton primaire : un seul par écran. Gère repos, appuyé, focus, désactivé et chargement
 * (le texte laisse la place à un indicateur de 20 px, la largeur ne bouge pas).
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .heightIn(min = Touch.key)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, Radius.pill).padding(4.dp) else Modifier)
            .alpha(if (enabled) 1f else .4f)
            .clip(Radius.pill)
            .background(if (pressed) Ui.AccentPressed else Ui.Accent)
            .clickable(source, null, enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s24),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, Modifier.alpha(if (loading) 0f else 1f), color = Ui.OnAccent, style = Typo.bodyStrong)
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Ui.OnAccent, strokeWidth = 2.dp)
    }
}

/** Bouton secondaire : contour 1 px, sans fond. Sur la vidéo, contour et texte en teinte claire. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onVideo: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val ink = if (onVideo) Ui.OnVideo else Ui.Ink
    Box(
        modifier
            .heightIn(min = Touch.min)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, Radius.pill).padding(4.dp) else Modifier)
            .alpha(if (enabled) 1f else .4f)
            .clip(Radius.pill)
            .background(if (pressed) ink.copy(alpha = .08f) else Color.Transparent)
            .border(1.dp, ink, Radius.pill)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s24),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink, style = Typo.bodyStrong)
    }
}

/** Bouton tertiaire : texte seul, souligné quand on appuie. */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Ui.Ink,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .heightIn(min = Touch.min)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, RoundedCornerShape(8.dp)) else Modifier)
            .alpha(if (enabled) 1f else .4f)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s8),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, style = Typo.bodyStrong.copy(textDecoration = if (pressed) TextDecoration.Underline else null))
    }
}

/**
 * Contrôle secondaire sous forme d'icône Lucide, sans fond ni bordure, cible 48 px.
 * [label] est lu par le lecteur d'écran.
 */
@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = Touch.min,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .size(size)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(if (pressed) tint.copy(alpha = .12f) else Color.Transparent)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .alpha(if (enabled) 1f else .4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/**
 * Segmenté. Par défaut : fond bg, sélection en surface avec contour 1 px ink, pas d'accent.
 * [accentActive] : la valeur active passe en accent (seul cas prévu : la vitesse de lecture, DESIGN.md §4.2).
 * [onVideo] : texte clair, à poser dans un [GlassSurface].
 */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentActive: Boolean = false,
    onVideo: Boolean = false,
    labels: List<String>? = null,
) {
    Row(
        modifier
            .heightIn(min = Touch.min)
            .clip(Radius.pill)
            .background(if (onVideo) Color.Transparent else Ui.Bg)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, text ->
            val on = i == selected
            val bg = when {
                !on -> Color.Transparent
                accentActive -> Ui.Accent
                else -> Ui.Surface
            }
            val fg = when {
                on && accentActive -> Ui.OnAccent
                on -> Ui.Ink
                onVideo -> Ui.OnVideo
                else -> Ui.Ink2
            }
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(Radius.pill)
                    .background(bg)
                    .then(if (on && !accentActive) Modifier.border(1.dp, Ui.Ink, Radius.pill) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics { contentDescription = labels?.getOrNull(i) ?: text }
                    .padding(horizontal = Space.s8),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = fg, style = Typo.tabular(Typo.bodyStrong), maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- Feuille

/**
 * Feuille inférieure : rayon haut 12, poignée 4 × 32, fond surface, fermeture au glissement
 * et par le bouton « Fermer ».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = Radius.sheet,
        containerColor = Ui.Surface,
        contentColor = Ui.Ink,
        tonalElevation = 0.dp,
        scrimColor = Ui.SheetScrim,
        dragHandle = {
            Box(Modifier.padding(top = Space.s8).width(32.dp).height(4.dp).clip(Radius.pill).background(Ui.Line))
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.s24).padding(bottom = Space.s24)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = Typo.title, color = Ui.Ink)
                TextAction("Fermer", onDismiss)
            }
            Box(Modifier.height(Space.s16))
            content()
        }
    }
}

/** Ligne de liste : 72 de haut au minimum, toute la ligne est cliquable, séparateur dessous. */
@Composable
fun ListRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    divider: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = Space.s24, vertical = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s16),
            content = content,
        )
        if (divider) HLine(Modifier.padding(horizontal = Space.s24))
    }
}

/** Ligne de mesure sans carte : label au-dessus, chiffre + unité, statut en texte si écart. */
@Composable
fun MeasureRow(
    label: String,
    value: String,
    unit: String?,
    modifier: Modifier = Modifier,
    grade: Grade = Grade.INFO,
    note: String? = null,
) {
    Column(modifier.fillMaxWidth().padding(vertical = Space.s16)) {
        Label(label)
        Box(Modifier.height(Space.s8))
        Row(verticalAlignment = Alignment.Bottom) {
            MetricValue(value, unit, Modifier.alignByBaseline(), color = statusColor(grade))
            StatusNote(grade, Modifier.alignByBaseline().padding(start = Space.s16))
        }
        if (note != null) Text(note, Modifier.padding(top = Space.s8).widthIn(max = 480.dp), color = Ui.Ink3, style = Typo.body)
    }
}

/**
 * Écart signalé en petit texte : pastille warn de 8 + mot en ink-2. Le warn seul ne tient pas
 * 4,5:1 sur bg clair (3,3:1) : en grand chiffre (≥ 24 px, seuil 3:1) il peut colorer la valeur,
 * en petit texte jamais. Rien n'est affiché quand la valeur est dans la cible.
 */
@Composable
fun StatusNote(grade: Grade, modifier: Modifier = Modifier, onVideo: Boolean = false) {
    val text = statusText(grade)
    if (text.isEmpty()) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Ui.Warn))
        Text(
            text,
            Modifier.padding(start = Space.s8),
            color = if (onVideo) Ui.OnVideo2 else Ui.Ink2,
            style = Typo.bodyStrong,
        )
    }
}
