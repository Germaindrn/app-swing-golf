package app.swinggolf.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Space
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui

/**
 * Filtre par club : mêmes règles que le segmenté de DESIGN.md (fond bg, sélection en surface
 * avec contour 1 px ink, pas d'accent), mais chaque option prend la largeur de son texte et la
 * rangée défile horizontalement quand les clubs ne tiennent pas sur la largeur de l'écran.
 */
@Composable
fun ClubFilter(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.s24),
    ) {
        Row(
            Modifier
                .heightIn(min = Touch.min)
                .clip(Radius.pill)
                .background(Ui.Bg)
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { i, text ->
                val on = i == selected
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                Box(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(Radius.pill)
                        .background(if (on) Ui.Surface else Color.Transparent)
                        .border(
                            when {
                                focused -> 2.dp
                                on -> 1.dp
                                else -> 0.dp
                            },
                            when {
                                focused -> Ui.Accent
                                on -> Ui.Ink
                                else -> Color.Transparent
                            },
                            Radius.pill,
                        )
                        .selectable(on, source, indication = androidx.compose.material3.ripple(), role = Role.Tab) { onSelect(i) }
                        .semantics { contentDescription = if (i == 0) "Tous les clubs" else "Club : $text" }
                        .padding(horizontal = Space.s16),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text, color = if (on) Ui.Ink else Ui.Ink2, style = Typo.bodyStrong, maxLines = 1)
                }
            }
        }
    }
}
