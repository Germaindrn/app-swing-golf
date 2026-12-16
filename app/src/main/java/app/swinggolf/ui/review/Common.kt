package app.swinggolf.ui.review

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.swinggolf.data.Grade
import app.swinggolf.ui.Label
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Skeleton
import app.swinggolf.ui.Space
import app.swinggolf.ui.StatusNote
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import java.io.File

/**
 * Mesure secondaire, sans carte : label, valeur en 20 sp, précision éventuelle en ink-3.
 * La valeur reste en ink : warn n'a que 3,3:1 sur bg, réservé aux chiffres de 24 px et plus.
 * Un écart est signalé par [StatusNote] (pastille warn + mot), jamais par la couleur seule.
 */
@Composable
fun MetricLine(label: String, value: String, modifier: Modifier = Modifier, grade: Grade = Grade.INFO, detail: String? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = Space.s16)) {
        Label(label)
        Box(Modifier.height(Space.s8))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, Modifier.weight(1f, fill = false), color = Ui.Ink, style = Typo.tabular(Typo.title))
            StatusNote(grade, Modifier.padding(start = Space.s16))
        }
        if (!detail.isNullOrBlank()) {
            Text(detail, Modifier.padding(top = Space.s8), color = Ui.Ink3, style = Typo.body)
        }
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
