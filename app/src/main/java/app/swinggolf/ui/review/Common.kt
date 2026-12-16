package app.swinggolf.ui.review

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import app.swinggolf.data.Grade
import app.swinggolf.ui.Label
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Skeleton
import app.swinggolf.ui.Space
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.statusText
import java.io.File

/**
 * Écrans vidéo à bas clair (ou sombre, selon le thème de l'appareil) : la barre d'état reste sur la vidéo
 * (icônes claires), mais la barre de navigation est sur le fond bg et doit suivre le thème. Rétabli en quittant l'écran.
 */
@Composable
fun LightNavigationBar() {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    val dark = isSystemInDarkTheme()
    // Après l'effet de MainActivity, qui règle les deux barres en clair sur les écrans vidéo.
    LaunchedEffect(window, dark) {
        window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = !dark }
    }
    DisposableEffect(window) {
        onDispose {
            window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = false }
        }
    }
}

/**
 * Mesure secondaire, sans carte : label, valeur en 20 sp, précision éventuelle en ink-3.
 * La valeur reste en ink : warn n'a que 3,3:1 sur bg, réservé aux chiffres de 24 px et plus.
 * Un écart est signalé par [StatusMark] (pastille warn + mot), jamais par la couleur seule.
 */
@Composable
fun MetricLine(label: String, value: String, modifier: Modifier = Modifier, grade: Grade = Grade.INFO, detail: String? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = Space.s16)) {
        Label(label)
        Box(Modifier.height(Space.s8))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, Modifier.weight(1f, fill = false), color = Ui.Ink, style = Typo.tabular(Typo.title))
            StatusMark(grade, Modifier.padding(start = Space.s16))
        }
        if (!detail.isNullOrBlank()) {
            Text(detail, Modifier.padding(top = Space.s8), color = Ui.Ink3, style = Typo.body)
        }
    }
}

/**
 * Copie locale de StatusNote (Design.kt sur main) : pastille warn de 8 dp + le mot du statut en ink-2.
 * Rien quand la valeur est dans la cible. À remplacer par StatusNote à la fusion.
 */
@Composable
fun StatusMark(grade: Grade, modifier: Modifier = Modifier, onVideo: Boolean = false) {
    val text = statusText(grade)
    if (text.isEmpty()) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(Radius.pill).background(Ui.Warn))
        Text(text, Modifier.padding(start = Space.s8), color = if (onVideo) Ui.OnVideo2 else Ui.Ink2, style = Typo.body)
    }
}

/** Chargement : la forme exacte d'une ligne de mesure (label 16, chiffre 52). */
@Composable
fun MeasureSkeleton(big: Boolean = true) {
    Column(Modifier.fillMaxWidth().padding(vertical = Space.s16)) {
        Skeleton(Modifier.width(96.dp).height(16.dp), Radius.field)
        Box(Modifier.height(Space.s8))
        Skeleton(Modifier.width(if (big) 144.dp else 192.dp).height(if (big) 52.dp else 26.dp), Radius.field)
    }
}

/** Partage la vidéo de la prise (FileProvider déclaré dans le manifeste). */
fun shareClip(ctx: Context, file: File) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Partager la prise").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** Écart signé à la française : « +0,3 », « −0,12 ». */
fun signed(v: Double, decimals: Int): String {
    val s = app.swinggolf.ui.fmt(kotlin.math.abs(v), decimals)
    val zero = app.swinggolf.ui.fmt(0.0, decimals)
    return when {
        s == zero -> s
        v > 0 -> "+$s"
        else -> "−$s"
    }
}
