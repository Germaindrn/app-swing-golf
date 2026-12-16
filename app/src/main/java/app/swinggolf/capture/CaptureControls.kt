package app.swinggolf.capture

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Club
import app.swinggolf.ui.GlassSurface
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Skeleton
import app.swinggolf.ui.Space
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.slow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Contrôles posés sur la vidéo de l'écran Enregistrer : verre liquide (DESIGN.md §0), texte et icônes en
 * Ui.OnVideo. Les composants partagés de Design.kt n'ont pas de variante « sur verre » pour un bouton texte
 * ni pour le bouton d'enregistrement : ils sont écrits ici, avec les mêmes états (repos, appuyé, focus,
 * désactivé, chargement).
 */

/** Rotation des icônes et textes qui suit l'appareil, comme un appareil photo (l'activité reste en portrait). */
@Composable
internal fun rememberUiRotation(deviceRotation: Int): State<Float> {
    val target = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(deviceRotation) {
        // Plus court chemin : de 270 à 0, on tourne de 90° et non de 270°.
        val wanted = -deviceRotation.toFloat()
        var d = (wanted - target.floatValue) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        target.floatValue += d
    }
    return animateFloatAsState(target.floatValue, slow(), label = "rotation")
}

/** À poser sur un contrôle : il tourne avec l'appareil, sans recomposer (lu au dessin). */
internal fun Modifier.followDevice(rotation: State<Float>): Modifier = graphicsLayer { rotationZ = rotation.value }

/**
 * Icône sur verre, cible 48. [selected] : contrôle à bascule ; son état est lu par le lecteur d'écran
 * (pour les repères, l'état se voit aussi sur l'image : lignes présentes ou non).
 */
@Composable
internal fun GlassIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .size(Touch.min)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, CircleShape) else Modifier)
            .alpha(if (enabled) 1f else .4f),
    ) {
        GlassSurface(Modifier.matchParentSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (pressed) Ui.OnVideo.copy(alpha = .12f) else Color.Transparent)
                    .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
                    .semantics {
                        contentDescription = label
                        if (selected != null) stateDescription = if (selected) "affichés" else "masqués"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Ui.OnVideo, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * Choix du club, directement sur l'image : une bande de verre qui défile, cible 48 par club.
 * Club choisi : style de sélection du Segmenté (fond surface, contour 1 px ink, texte ink), sans accent.
 */
@Composable
internal fun ClubStrip(selected: Club, onSelect: (Club) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    // À l'ouverture, le club choisi est visible (un club avant lui pour montrer qu'on peut défiler).
    LaunchedEffect(Unit) { list.scrollToItem((selected.ordinal - 1).coerceAtLeast(0)) }
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = Space.s24)) {
        LazyRow(
            state = list,
            userScrollEnabled = enabled,
            contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.semantics { contentDescription = "Club" },
        ) {
            items(Club.entries, key = { it.name }) { club ->
                ClubItem(club, club == selected, enabled) { onSelect(club) }
            }
        }
    }
}

@Composable
private fun ClubItem(club: Club, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val ink = if (on) Ui.Ink else Ui.OnVideo
    Box(
        Modifier
            .heightIn(min = Touch.min)
            .clip(Radius.pill)
            .background(if (on) Ui.Surface else Color.Transparent)
            .then(
                when {
                    focused -> Modifier.border(2.dp, Ui.Accent, Radius.pill)
                    on -> Modifier.border(1.dp, Ui.Ink, Radius.pill)
                    else -> Modifier
                },
            )
            .background(if (pressed) ink.copy(alpha = .12f) else Color.Transparent)
            .selectable(on, source, null, enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = "Club ${club.label}" }
            .padding(horizontal = Space.s16),
        contentAlignment = Alignment.Center,
    ) {
        Text(club.label, color = ink, style = Typo.bodyStrong, maxLines = 1)
    }
}

/** Pastille de texte sur verre. Sans [onClick], simple affichage (timer, statut). */
@Composable
internal fun GlassPill(
    text: String,
    modifier: Modifier = Modifier,
    label: String = text,
    onClick: (() -> Unit)? = null,
    tabular: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(modifier.then(if (focused) Modifier.border(2.dp, Ui.Accent, Radius.pill) else Modifier)) {
        GlassSurface {
            Box(
                Modifier
                    .heightIn(min = Touch.min)
                    .background(if (pressed) Ui.OnVideo.copy(alpha = .12f) else Color.Transparent)
                    .then(
                        if (onClick != null) Modifier.clickable(source, null, role = Role.Button, onClick = onClick)
                        else Modifier,
                    )
                    .semantics { contentDescription = label }
                    .padding(horizontal = Space.s16),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text,
                    color = Ui.OnVideo,
                    style = if (tabular) Typo.tabular(Typo.bodyStrong) else Typo.bodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Le point focal : disque accent de 72. Session armée ou enregistrement en cours, il devient un carré arrondi
 * plus petit (forme et échelle seulement, 240 ms) et un anneau clair garde la taille de la cible.
 * C'est le seul moment fort de l'appli (DESIGN.md §3 Mouvement).
 */
@Composable
internal fun RecordButton(
    active: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val morph by animateFloatAsState(if (active) 1f else 0f, slow(), label = "morph")
    Box(
        modifier
            .size(RECORD + Space.s8)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, CircleShape) else Modifier)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                stateDescription = if (active) "en cours" else "arrêté"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(RECORD).alpha(if (enabled) 1f else .4f), contentAlignment = Alignment.Center) {
            // Anneau : n'apparaît qu'en opacité quand le disque rétrécit.
            Box(Modifier.matchParentSize().graphicsLayer { alpha = morph }.border(2.dp, Ui.OnVideo, CircleShape))
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val s = 1f - (1f - SQUARE_SCALE) * morph
                        scaleX = s
                        scaleY = s
                        // Rayon : demi-côté (disque) vers 16 (carré arrondi), en dp non mis à l'échelle.
                        shape = RoundedCornerShape((RECORD.value / 2f + (16f - RECORD.value / 2f) * morph).dp)
                        clip = true
                    }
                    .background(if (pressed) Ui.AccentPressed else Ui.Accent),
            )
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Ui.OnAccent, strokeWidth = 2.dp)
        }
    }
}

private val RECORD = 72.dp
private const val SQUARE_SCALE = .56f

/** Dernière prise : vignette 48, rayon 12, ouvre la revue. */
@Composable
internal fun LastTake(id: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    // L'analyse écrit une vignette plus tard : on la relit quand elle arrive.
    val version by store.version.collectAsStateWithLifecycle()
    val thumb by produceState<ImageBitmap?>(null, id, version) {
        value = withContext(Dispatchers.IO) { loadThumb(store, id) }
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .size(Touch.min)
            .then(if (focused) Modifier.border(2.dp, Ui.Accent, Radius.thumb) else Modifier)
            .clip(Radius.thumb)
            .clickable(source, null, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = "Revoir la dernière prise" },
    ) {
        val img = thumb
        if (img == null) Skeleton(Modifier.matchParentSize())
        else Image(img, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        if (pressed) Box(Modifier.matchParentSize().background(Ui.Scrim))
    }
}

/** Vignette de l'analyse si elle existe, sinon l'image de l'impact (ou du milieu) lue dans la vidéo. */
private fun loadThumb(store: ClipStore, id: String): ImageBitmap? = runCatching {
    store.thumb(id).takeIf { it.exists() }?.let { f ->
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        return@runCatching BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
    }
    val meta = store.get(id) ?: return@runCatching null
    if (meta.ptsUs.isEmpty()) return@runCatching null
    val at = meta.ptsUs[if (meta.triggerIndex >= 0) meta.triggerIndex else meta.ptsUs.size / 2]
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(store.video(id).absolutePath)
        r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 192, 192)?.asImageBitmap()
    } finally {
        r.release()
    }
}.getOrNull()

/**
 * Niveau du micro avec le seuil de déclenchement : barre 8, trait du seuil 2. Sur fond clair (feuille de réglages).
 * Le niveau n'est lu qu'au dessin : seule la barre est redessinée.
 */
@Composable
internal fun MicMeter(level: State<Float>, threshold: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.height(24.dp)) {
        val barH = 8.dp.toPx()
        val top = (size.height - barH) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(barH / 2)
        drawRoundRect(Ui.Line, Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, barH), r)
        val fill = level.value.coerceIn(0f, 1f)
        if (fill > 0f) drawRoundRect(Ui.Ink2, Offset(0f, top), androidx.compose.ui.geometry.Size(size.width * fill, barH), r)
        val x = size.width * threshold
        drawLine(Ui.Ink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    }
}

/**
 * Repères d'alignement (DESIGN.md §4.1) : lignes 1,5, Ui.Guide, sans animation.
 * Une verticale au centre : la ligne balle–cible quand le téléphone est derrière le joueur, face à la cible
 * (l'analyse attend la balle au milieu). Deux horizontales aux tiers : les pieds au-dessus du tiers bas,
 * la tête sous le tiers haut, pour que le club au sommet reste dans l'image.
 */
@Composable
internal fun AlignmentGrid(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = 1.5.dp.toPx()
        drawLine(Ui.Guide, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), w)
        for (k in 1..2) {
            val y = size.height * k / 3
            drawLine(Ui.Guide, Offset(0f, y), Offset(size.width, y), w)
        }
    }
}

/** Durée de la session affichée par le timer : « 00:07 ». */
internal fun mmss(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}
