package app.swinggolf.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.Club
import app.swinggolf.diag.shutterText
import app.swinggolf.ui.Green
import app.swinggolf.ui.Muted
import app.swinggolf.ui.Orange
import app.swinggolf.ui.Red
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun CaptureScreen(onBack: () -> Unit, onOpenClip: (String) -> Unit, vm: CaptureViewModel = viewModel()) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var cameraGranted by remember { mutableStateOf(ctx.has(Manifest.permission.CAMERA)) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        result[Manifest.permission.CAMERA]?.let { cameraGranted = it }
        result[Manifest.permission.RECORD_AUDIO]?.let(vm::onAudioPermission)
    }
    val requestPermissions = { askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    LaunchedEffect(Unit) {
        if (!cameraGranted || !state.audioAllowed) requestPermissions()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val config = state.config
            when {
                config == null -> Message(state.error.orEmpty(), Red)
                !cameraGranted -> CameraPermission(onAsk = requestPermissions)
                else -> {
                    // L'image du capteur est en paysage et le système la tourne : la vue est donc en hauteur.
                    Box(
                        Modifier.aspectRatio(config.size.height.toFloat() / config.size.width, matchHeightConstraintsFirst = true),
                    ) {
                        CameraPreview(config, vm, Modifier.fillMaxSize())
                        PreviewOverlay(state, vm)
                    }
                }
            }
        }
        if (state.config != null && cameraGranted) {
            ControlPanel(state, vm, onAskAudio = requestPermissions, onBack = onBack, onOpenClip = onOpenClip)
        }
    }
}

@Composable
private fun CameraPreview(config: HsConfig, vm: CaptureViewModel, modifier: Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    // Surface à la bonne taille, gardée pour redémarrer la caméra au retour au premier plan.
    val ready = remember { mutableStateOf<Surface?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> vm.onSurfaceGone()
                Lifecycle.Event.ON_RESUME -> ready.value?.takeIf { it.isValid }?.let(vm::onSurfaceReady)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.onSurfaceGone()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { c ->
            SurfaceView(c).apply {
                keepScreenOn = true
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        // Une session ralenti exige un tampon d'aperçu exactement à la taille de la vidéo.
                        holder.setFixedSize(config.size.width, config.size.height)
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        if (width != config.size.width || height != config.size.height) return
                        ready.value = holder.surface
                        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            vm.onSurfaceReady(holder.surface)
                        }
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        ready.value = null
                        vm.onSurfaceGone()
                    }
                })
            }
        },
    )
}

@Composable
private fun PreviewOverlay(state: CaptureUiState, vm: CaptureViewModel) {
    val live by vm.live.collectAsStateWithLifecycle()
    val config = state.config ?: return
    val firstSwing = state.savedCount == 0

    Box(Modifier.fillMaxSize()) {
        if (firstSwing) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(Color.White.copy(alpha = .3f)),
            )
            Text(
                "Place-toi derrière la balle, face à la cible",
                color = Color.White,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val (text, color) = statusText(state)
            Text(
                text,
                color = color,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = .6f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
            if (live.exposureNs > 0) {
                Text(
                    "${shutterText(live.exposureNs)} · ISO ${live.iso} · ${config.fps} im/s",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }

        state.error?.let { Message(it, Red, Modifier.align(Alignment.Center)) }
    }
}

private fun statusText(s: CaptureUiState): Pair<String, Color> = when (s.status) {
    CaptureStatus.STARTING -> "Démarrage de la caméra…" to Muted
    CaptureStatus.WAITING ->
        (if (s.mode == CaptureMode.AUTO) "En attente d'un swing…" else "Prêt : appuie sur le bouton après ton swing") to Color.White
    CaptureStatus.DETECTED -> "Swing détecté, enregistrement…" to Orange
    CaptureStatus.SAVING -> "Enregistrement…" to Orange
    CaptureStatus.SAVED -> "Swing enregistré ✓ (${s.savedCount})" to Green
    CaptureStatus.FAILED -> "Échec de l'enregistrement, réessaie" to Red
}

@Composable
private fun ControlPanel(
    state: CaptureUiState,
    vm: CaptureViewModel,
    onAskAudio: () -> Unit,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit,
) {
    val config = state.config ?: return
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        Column(
            Modifier
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ModeChoice(state, vm)
            if (!state.audioAllowed) {
                Text(
                    "Le mode auto repère l'impact au son : il faut autoriser le micro. Le mode manuel marche sans.",
                    color = Muted, fontSize = 13.sp,
                )
                OutlinedButton(onClick = onAskAudio) { Text("Autoriser le micro") }
            }

            if (state.mode == CaptureMode.AUTO) {
                SoundSection(state, vm)
            } else {
                val busy = state.status == CaptureStatus.DETECTED || state.status == CaptureStatus.SAVING
                Button(
                    onClick = vm::keepLastSeconds,
                    enabled = state.running && !busy,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Garder les 5 dernières secondes", fontSize = 17.sp) }
            }

            if (config.evRange.lower < config.evRange.upper) {
                Column {
                    Label("Exposition : ${evText(state.ev * config.evStep)}")
                    Slider(
                        value = state.ev.toFloat(),
                        onValueChange = { vm.setEv(it.roundToInt()) },
                        valueRange = config.evRange.lower.toFloat()..config.evRange.upper.toFloat(),
                        steps = config.evRange.upper - config.evRange.lower - 1,
                    )
                    Text("Baisse-la si la balle est floue", color = Muted, fontSize = 13.sp)
                }
            }

            ClubChips(state.club, vm::setClub)
            AnalysisProgress(state.lastClipId)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text("Terminer") }
                state.lastClipId?.let { id ->
                    Button(onClick = { onOpenClip(id) }) { Text("Voir le dernier swing") }
                }
            }
        }
    }
}

@Composable
private fun ModeChoice(state: CaptureUiState, vm: CaptureViewModel) {
    val modes = listOf(CaptureMode.AUTO to "Auto (au son)", CaptureMode.MANUAL to "Manuel")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        modes.forEachIndexed { i, (mode, label) ->
            SegmentedButton(
                selected = state.mode == mode,
                onClick = { vm.setMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                enabled = mode == CaptureMode.MANUAL || state.audioAllowed,
            ) { Text(label) }
        }
    }
}

@Composable
private fun SoundSection(state: CaptureUiState, vm: CaptureViewModel) {
    val level by vm.soundLevel.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Niveau sonore")
        SoundMeter(level, state.threshold)
        Text("Le trait blanc est le seuil : l'impact doit le dépasser.", color = Muted, fontSize = 13.sp)
        Label("Sensibilité : ${state.sensitivity}")
        Slider(
            value = state.sensitivity.toFloat(),
            onValueChange = { vm.setSensitivity(it.roundToInt()) },
            valueRange = 1f..10f,
            steps = 8,
        )
    }
}

/** Barre de niveau sonore, avec le seuil de déclenchement marqué d'un trait. */
@Composable
private fun SoundMeter(level: Float, threshold: Float) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val fill = level.coerceIn(0f, 1f)
        if (fill > 0f) drawRoundRect(if (fill >= threshold) Orange else Green, size = Size(size.width * fill, size.height), cornerRadius = r)
        val x = size.width * threshold
        drawLine(Color.White, Offset(x, -2f), Offset(x, size.height + 2f), strokeWidth = 2.dp.toPx())
    }
}

@Composable
private fun ClubChips(selected: Club, onSelect: (Club) -> Unit) {
    Column {
        Label("Club")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Club.entries.forEach { club ->
                FilterChip(selected = club == selected, onClick = { onSelect(club) }, label = { Text(club.label) })
            }
        }
    }
}

@Composable
private fun AnalysisProgress(clipId: String?) {
    val all by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val p = clipId?.let { all[it] } ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Analyse du dernier swing : ${p.step}", color = Muted, fontSize = 13.sp)
        LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun CameraPermission(onAsk: () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Caméra nécessaire", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Text(
                "L'appli filme ton swing en ralenti et garde les dernières secondes en mémoire. " +
                    "Autorise la caméra pour continuer ; le micro sert à repérer l'impact tout seul.",
                fontSize = 15.sp,
            )
            Button(onClick = onAsk, modifier = Modifier.fillMaxWidth()) { Text("Autoriser") }
        }
    }
}

@Composable
private fun Message(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
        modifier = modifier
            .padding(24.dp)
            .background(Color.Black.copy(alpha = .7f), RoundedCornerShape(14.dp))
            .padding(12.dp),
    )
}

@Composable
private fun Label(text: String) = Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)

/** « −0,7 IL », « +1,0 IL », « 0 IL ». */
private fun evText(il: Double): String =
    if (il == 0.0) "0 IL" else String.format(Locale.FRANCE, "%+.1f IL", il).replace('-', '−')

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
