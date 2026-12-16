package app.swinggolf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/**
 * Comparer deux prises (DESIGN.md §4.4). [refId] null : choisir la référence dans une feuille.
 * À écrire.
 */
@Composable
fun CompareScreen(clipId: String, refId: String?, onBack: () -> Unit, onPickRef: (String) -> Unit) {
    BackHandler(onBack = onBack)
}
