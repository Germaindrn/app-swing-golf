package app.swinggolf.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.swinggolf.data.ClipStore
import app.swinggolf.ui.Label
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Skeleton
import app.swinggolf.ui.ListRow
import app.swinggolf.ui.Space
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import kotlin.math.roundToInt

/** Titre de séance : la date, puis la plage horaire et le nombre de swings en ink-3. */
@Composable
fun SessionHeader(s: Session, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Space.s24).semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(Space.s16),
    ) {
        Text(dayLabel(s.endMs), Modifier.alignByBaseline(), color = Ui.Ink, style = Typo.title)
        Text(sessionDetail(s), Modifier.alignByBaseline().weight(1f, fill = false), color = Ui.Ink3, style = Typo.tabular(Typo.body))
    }
}

/** Ligne compacte : vignette 96 de large, club et heure, puis tempo ou état de l'analyse. */
@Composable
fun SwingRow(c: HomeClip, store: ClipStore?, version: Int, onOpen: (String) -> Unit, divider: Boolean) {
    val title = "${c.club.label} · ${timeLabel(c.createdMs)}"
    val detail = swingDetail(c)
    ListRow(
        // La ligne cliquable fusionne déjà ses textes : le lecteur d'écran lit « Fer 7 · 19:20, tempo 3,1 : 1 ».
        onClick = { onOpen(c.id) },
        divider = divider,
    ) {
        SwingThumb(store, c.id, version, Modifier.width(96.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
            DetailText(detail, if (c.summary == null || c.progress != null) Ui.Ink3 else Ui.Ink2)
        }
    }
}

/**
 * Gros plan sur le dernier swing : image pleine largeur en 16:9 et ses valeurs clés
 * (seulement celles qui sont mesurées).
 */
@Composable
fun HeroSwing(c: HomeClip, store: ClipStore?, version: Int, onOpen: (String) -> Unit) {
    val title = "${c.club.label} · ${timeLabel(c.createdMs)}"
    val s = c.summary
    val values = buildList {
        if (c.progress == null && s != null && s.status != "error") {
            s.tempo?.let { add("Tempo" to tempoText(it)) }
            s.carryM?.let { add("Carry" to "${it.roundToInt()}${NBSP}m") }
            s.ballKmh?.let { add("Balle" to "$it${NBSP}km/h") }
        }
    }
    // État de l'analyse ou mesure manquante, en texte simple.
    val note = when {
        !c.read && c.progress == null -> ""
        c.progress != null || s == null || s.status == "error" -> swingDetail(c)
        s.status == "no_ball" -> "balle non suivie"
        values.isEmpty() -> swingDetail(c)
        else -> null
    }
    val spoken = buildString {
        append("Dernier swing, ").append(title)
        values.forEach { (k, v) -> append(", ").append(k.lowercase()).append(' ').append(v) }
        note?.takeIf { it.isNotEmpty() }?.let { append(", ").append(it) }
        append(". Ouvrir le swing.")
    }
    val widthPx = with(LocalDensity.current) { (LocalConfiguration.current.screenWidthDp.dp - Space.s48).roundToPx() }

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = { onOpen(c.id) })
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(horizontal = Space.s24, vertical = Space.s8),
    ) {
        SwingThumb(store, c.id, version, Modifier.fillMaxWidth(), sharpWidth = widthPx)
        Box(Modifier.height(Space.s16))
        Text(title, color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
        if (values.isNotEmpty()) {
            Box(Modifier.height(Space.s16))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s32)) {
                values.forEach { (k, v) ->
                    Column {
                        Label(k)
                        Text(v, color = Ui.Ink, style = Typo.tabular(Typo.title))
                    }
                }
            }
        }
        if (note != null) {
            Box(Modifier.height(Space.s8))
            DetailText(note, Ui.Ink2)
        }
    }
}

/** Ligne de détail ; pendant la lecture des analyses, un skeleton de la hauteur d'une ligne de texte. */
@Composable
private fun DetailText(text: String, color: androidx.compose.ui.graphics.Color) {
    if (text.isEmpty()) {
        Box(Modifier.height(Space.s24), contentAlignment = Alignment.Center) {
            Skeleton(Modifier.width(Space.s64 * 2).height(Space.s16), Radius.field)
        }
    } else {
        Text(text, color = color, style = Typo.tabular(Typo.body))
    }
}

/** Le reste d'une ancienne séance est replié : une action texte le déplie. */
@Composable
fun MoreRow(hidden: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s16), verticalAlignment = Alignment.CenterVertically) {
        app.swinggolf.ui.TextAction("Voir les $hidden autres swings", onClick, color = Ui.Ink2)
    }
}
