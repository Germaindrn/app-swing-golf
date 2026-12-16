package app.swinggolf.ui.review

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.swinggolf.ui.GlassSurface
import app.swinggolf.ui.IconAction
import app.swinggolf.ui.Lucide
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Space
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui

/** Icône sur la vidéo, dans un disque de verre de 48 dp. */
@Composable
fun GlassIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassSurface(modifier.size(Touch.min)) {
        IconAction(icon, label, onClick, tint = Ui.OnVideo)
    }
}

/**
 * Pastille de verre à bascule (calques Tracé, Corps). Active : coche + texte plein ;
 * inactive : texte seul en teinte secondaire. L'état ne repose pas sur la couleur seule.
 */
@Composable
fun GlassToggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit, description: String, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    GlassSurface(modifier.then(if (focused) Modifier.border(2.dp, Ui.Accent, Radius.pill) else Modifier)) {
        Row(
            Modifier
                .heightIn(min = Touch.min)
                .toggleable(checked, source, null, role = Role.Switch, onValueChange = onChange)
                .semantics { contentDescription = description }
                .padding(start = if (checked) Space.s8 else Space.s16, end = Space.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            if (checked) Icon(Lucide.Check, null, Modifier.size(24.dp), tint = Ui.OnVideo)
            Text(
                text,
                color = if (checked) Ui.OnVideo else Ui.OnVideo2,
                style = Typo.bodyStrong.copy(textDecoration = if (pressed) TextDecoration.Underline else null),
            )
        }
    }
}

/** Étiquette de verre, non interactive (« Cette prise », « Référence »). */
@Composable
fun GlassTag(text: String, modifier: Modifier = Modifier) {
    // Une seule ligne, quitte à déborder d'une vidéo étroite (portrait à côté d'un paysage).
    GlassSurface(modifier.wrapContentWidth(Alignment.Start, unbounded = true)) {
        Box(Modifier.padding(horizontal = Space.s16, vertical = Space.s8)) {
            Text(text, color = Ui.OnVideo, style = Typo.bodyStrong, maxLines = 1, softWrap = false)
        }
    }
}
