package app.swinggolf.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.swinggolf.capture.CaptureViewModel.Companion.AFTER_US
import app.swinggolf.capture.CaptureViewModel.Companion.BEFORE_US
import app.swinggolf.capture.CaptureViewModel.Companion.MANUAL_US
import app.swinggolf.data.Club
import app.swinggolf.diag.shutterText
import app.swinggolf.ui.BigButton
import app.swinggolf.ui.BottomScrim
import app.swinggolf.ui.ChoiceRow
import app.swinggolf.ui.Glass
import app.swinggolf.ui.GlassBg
import app.swinggolf.ui.Green
import app.swinggolf.ui.Muted
import app.swinggolf.ui.Orange
import app.swinggolf.ui.Panel
import app.swinggolf.ui.Red
import app.swinggolf.ui.RoundButton
import app.swinggolf.ui.OldSegmented
import app.swinggolf.ui.Surface2
import app.swinggolf.ui.TopScrim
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

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val config = state.config
        when {
            config == null -> StateMessage(
                title = "Ralenti indisponible",
                text = "${state.error.orEmpty()}. L'analyse du swing a besoin d'une vidéo filmée à 120 im/s au moins.",
                action = "Retour",
                onAction = onBack,
            )
            !cameraGranted -> StateMessage(
                title = "Caméra nécessaire",
                text = "L'appli filme ton swing au ralenti et garde en mémoire les dernières secondes. " +
                    "Le micro sert à repérer l'impact tout seul. " +
                    "Si aucune fenêtre ne s'ouvre, autorise la caméra dans les réglages Android de l'appli.",
                action = "Autoriser la caméra",
                onAction = requestPermissions,
                onBack = onBack,
            )
            else -> CameraLayout(config, state, vm, onAskAudio = requestPermissions, onBack = onBack, onOpenClip = onOpenClip)
        }
    }
}

@Composable
private fun CameraLayout(
    config: HsConfig,
    state: CaptureUiState,
    vm: CaptureViewModel,
    onAskAudio: () -> Unit,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit,
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        // Le capteur filme en paysage et le système tourne l'image : l'aperçu est en portrait,
        // pleine largeur, collé sous la barre d'état. Les commandes se posent dessus.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .fillMaxWidth()
                .aspectRatio(config.size.height.toFloat() / config.size.width),
        ) {
            CameraPreview(config, vm, Modifier.fillMaxSize())
            if (state.savedCount == 0) {
                // Repère de cadrage : la ligne balle–cible passe au milieu de l'image.
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxHeight(.5f)
                        .width(1.dp)
                        .background(Color.White.copy(alpha = .35f)),
                )
            }
        }

        val error = state.error
        if (error != null) {
            StateMessage(
                title = "Caméra indisponible",
                text = "$error\n\nFerme les autres applis qui utilisent la caméra puis reviens ici : elle redémarrera toute seule.",
                action = "Retour",
                onAction = onBack,
                modifier = Modifier.background(Color.Black.copy(alpha = .85f)),
            )
        } else {
            TopBar(state, config, vm, onBack, Modifier.align(Alignment.TopCenter))
            BottomControls(
                config = config,
                state = state,
                vm = vm,
                showSettings = showSettings,
                onToggleSettings = { showSettings = !showSettings },
                onAskAudio = onAskAudio,
                onOpenClip = onOpenClip,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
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

    // TextureView et non SurfaceView : le tampon de la caméra est en paysage (1920×1080) alors que la vue
    // est en portrait ; une SurfaceView l'écrase dans un rectangle trop étroit (constaté sur Honor).
    // La TextureView applique la rotation donnée par la caméra puis remplit exactement la vue (9:16).
    AndroidView(
        modifier = modifier,
        factory = { c ->
            TextureView(c).apply {
                keepScreenOn = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        // Une session ralenti exige un tampon d'aperçu exactement à la taille de la vidéo.
                        st.setDefaultBufferSize(config.size.width, config.size.height)
                        val surface = Surface(st)
                        ready.value = surface
                        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            vm.onSurfaceReady(surface)
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        st.setDefaultBufferSize(config.size.width, config.size.height)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        ready.value?.release()
                        ready.value = null
                        vm.onSurfaceGone()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
    )
}

@Composable
private fun TopBar(state: CaptureUiState, config: HsConfig, vm: CaptureViewModel, onBack: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(TopScrim)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton("✕", onBack)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            StatusPill(state)
        }
        LiveReadout(vm, config.fps)
    }
}

@Composable
private fun StatusPill(state: CaptureUiState) {
    val (text, color) = statusOf(state)
    val pulse = rememberInfiniteTransition(label = "pouls")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = .3f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pouls",
    )
    Glass(shape = CircleShape) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    // Lu au dessin seulement : la pulsation ne recompose pas l'écran.
                    .graphicsLayer { alpha = if (state.status == CaptureStatus.WAITING) pulseAlpha else 1f }
                    .background(color, CircleShape),
            )
            Text(
                text,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun statusOf(s: CaptureUiState): Pair<String, Color> = when (s.status) {
    CaptureStatus.STARTING -> "Démarrage…" to Muted
    CaptureStatus.WAITING -> (if (s.mode == CaptureMode.AUTO) "Prêt · à l'écoute" else "Prêt") to Green
    CaptureStatus.DETECTED -> "Swing détecté…" to Orange
    CaptureStatus.SAVING -> "Enregistrement…" to Orange
    CaptureStatus.SAVED -> "Swing enregistré ✓" to Green
    CaptureStatus.FAILED -> "Échec, réessaie" to Red
}

/** Cadence, temps de pose et ISO : collectés ici pour ne recomposer que ce petit bloc à chaque image. */
@Composable
private fun LiveReadout(vm: CaptureViewModel, fps: Int) {
    val live by vm.live.collectAsStateWithLifecycle()
    Column(horizontalAlignment = Alignment.End) {
        Text("$fps im/s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (live.exposureNs > 0) {
            Text(
                "${shutterText(live.exposureNs)} · ISO ${live.iso}",
                color = Color.White.copy(alpha = .8f),
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BottomControls(
    config: HsConfig,
    state: CaptureUiState,
    vm: CaptureViewModel,
    showSettings: Boolean,
    onToggleSettings: () -> Unit,
    onAskAudio: () -> Unit,
    onOpenClip: (String) -> Unit,
    modifier: Modifier,
) {
    val auto = state.mode == CaptureMode.AUTO
    val hasEv = config.evRange.lower < config.evRange.upper
    // En manuel sans réglage d'exposition, il n'y a rien à régler.
    val canSet = hasEv || auto

    Column(
        modifier
            .fillMaxWidth()
            .background(BottomScrim)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.savedCount == 0) FramingHint(auto, Modifier.align(Alignment.CenterHorizontally))
        if (showSettings && canSet) SettingsCard(config, state, vm, hasEv)
        AnalysisLine(state.lastClipId)

        OldSegmented(
            options = listOf("Auto (son)", "Manuel"),
            selected = if (auto) 0 else 1,
            onSelect = { i ->
                when {
                    i == 1 -> vm.setMode(CaptureMode.MANUAL)
                    state.audioAllowed -> vm.setMode(CaptureMode.AUTO)
                    else -> onAskAudio()
                }
            },
        )
        if (!state.audioAllowed) {
            Text(
                "Le mode auto repère l'impact au son : touche « Auto (son) » pour autoriser le micro.",
                color = Muted,
                fontSize = 12.sp,
            )
        }

        ChoiceRow(
            items = Club.entries.map { it.label },
            selected = state.club.ordinal,
            onSelect = { vm.setClub(Club.entries[it]) },
            color = GlassBg,
        )

        // Rangée façon appareil photo : réglages à gauche, déclencheur ou micro au centre, dernier swing à droite.
        Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
            if (canSet) {
                RoundButton(
                    "⚙",
                    onToggleSettings,
                    Modifier.align(Alignment.CenterStart),
                    size = 48.dp,
                    background = if (showSettings) Color.White else GlassBg,
                    contentColor = if (showSettings) Color.Black else Color.White,
                )
            }
            if (auto) {
                MicMeter(vm, state.threshold, Modifier.padding(horizontal = 64.dp))
            } else {
                val busy = state.status == CaptureStatus.DETECTED || state.status == CaptureStatus.SAVING
                Shutter(enabled = state.running && !busy, busy = busy, onClick = vm::keepLastSeconds)
            }
            state.lastClipId?.let { id ->
                LastSwingTile(state.savedCount, onClick = { onOpenClip(id) }, modifier = Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun FramingHint(auto: Boolean, modifier: Modifier) {
    Glass(modifier, RoundedCornerShape(14.dp)) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Place-toi derrière la balle, face à la cible",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            if (auto) {
                Text(
                    "Le clip garde ${secs(BEFORE_US)} s avant l'impact et ${secs(AFTER_US)} s après",
                    color = Color.White.copy(alpha = .75f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(config: HsConfig, state: CaptureUiState, vm: CaptureViewModel, hasEv: Boolean) {
    Glass(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (hasEv) {
                SliderSetting(
                    label = "Exposition",
                    value = evText(state.ev * config.evStep),
                    current = state.ev.toFloat(),
                    range = config.evRange.lower.toFloat()..config.evRange.upper.toFloat(),
                    steps = config.evRange.upper - config.evRange.lower - 1,
                    onChange = { vm.setEv(it.roundToInt()) },
                    tip = "Baisse-la si la balle est floue",
                )
            }
            if (state.mode == CaptureMode.AUTO) {
                SliderSetting(
                    label = "Sensibilité",
                    value = "${state.sensitivity}",
                    current = state.sensitivity.toFloat(),
                    range = 1f..10f,
                    steps = 8,
                    onChange = { vm.setSensitivity(it.roundToInt()) },
                    tip = "Le trait blanc du micro est le seuil : l'impact doit le dépasser",
                )
            }
        }
    }
}

@Composable
private fun SliderSetting(
    label: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    tip: String,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(value, color = Color.White, fontSize = 14.sp)
        }
        Slider(
            value = current,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Green,
                inactiveTrackColor = Color.White.copy(alpha = .25f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(tip, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun AnalysisLine(clipId: String?) {
    val all by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val p = clipId?.let { all[it] } ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Analyse du dernier swing · ${p.step}",
            color = Color.White.copy(alpha = .85f),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = { p.fraction },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            color = Green,
            trackColor = Color.White.copy(alpha = .2f),
        )
    }
}

/** Niveau sonore sur une ligne, avec le seuil de déclenchement marqué d'un trait blanc. */
@Composable
private fun MicMeter(vm: CaptureViewModel, threshold: Float, modifier: Modifier) {
    // Le niveau n'est lu qu'au dessin : seule la barre est redessinée.
    val level = vm.soundLevel.collectAsStateWithLifecycle()
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Micro", color = Color.White.copy(alpha = .85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.weight(1f).height(12.dp)) {
            val barH = 6.dp.toPx()
            val top = (size.height - barH) / 2
            val r = CornerRadius(barH / 2)
            drawRoundRect(Color.White.copy(alpha = .25f), Offset(0f, top), Size(size.width, barH), r)
            val fill = level.value.coerceIn(0f, 1f)
            if (fill > 0f) {
                drawRoundRect(if (fill >= threshold) Orange else Green, Offset(0f, top), Size(size.width * fill, barH), r)
            }
            val x = size.width * threshold
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** Déclencheur façon appareil photo : anneau blanc, disque plein ; orange pendant l'enregistrement. */
@Composable
private fun Shutter(enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick)
                .border(4.dp, Color.White, CircleShape)
                .padding(9.dp)
                .background(
                    when {
                        busy -> Orange
                        enabled -> Color.White
                        else -> Color.White.copy(alpha = .35f)
                    },
                    CircleShape,
                ),
        )
        Text(
            "Garder les ${secs(MANUAL_US)} dernières s",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Vignette du dernier swing, avec le nombre de swings gardés en pastille. */
@Composable
private fun LastSwingTile(count: Int, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier) {
        Glass(Modifier.size(64.dp).clip(shape).clickable(onClick = onClick), shape) {
            Text(
                "Dernier\nswing ›",
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Text(
            "$count",
            color = Color.Black,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 6.dp, y = (-6).dp)
                .background(Green, CircleShape)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** Écran d'état (erreur, permission) : carte centrée sur fond noir. */
@Composable
private fun StateMessage(
    title: String,
    text: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    Box(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Panel(padding = 20.dp) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(text, color = Muted, fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(20.dp))
            BigButton(action, onAction)
            if (onBack != null) {
                Spacer(Modifier.height(10.dp))
                BigButton("Retour", onBack, color = Surface2, textColor = Color.White)
            }
        }
    }
}

/** « 5 », « 2,5 » : durée en secondes à partir de microsecondes. */
private fun secs(us: Long): String =
    if (us % 1_000_000 == 0L) "${us / 1_000_000}" else String.format(Locale.FRANCE, "%.1f", us / 1e6)

/** « −0,7 IL », « +1,0 IL », « 0 IL ». */
private fun evText(il: Double): String =
    if (il == 0.0) "0 IL" else String.format(Locale.FRANCE, "%+.1f IL", il).replace('-', '−')

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
