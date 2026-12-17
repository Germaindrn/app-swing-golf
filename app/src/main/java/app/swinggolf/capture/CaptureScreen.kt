package app.swinggolf.capture

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.swinggolf.ui.KeepScreenOn
import app.swinggolf.ui.GlassBackdrop
import app.swinggolf.ui.GlassSurface
import app.swinggolf.ui.LocalGlassBackdrop
import app.swinggolf.ui.Lucide
import app.swinggolf.ui.PrimaryButton
import app.swinggolf.ui.Space
import app.swinggolf.ui.TextAction
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.fast
import app.swinggolf.ui.glassSource
import kotlinx.coroutines.delay

/*
 * Écran Enregistrer (DESIGN.md §4.1, verre liquide §0).
 * Un seul point focal : le bouton d'enregistrement. Le reste est en verre sur la vidéo et s'efface
 * (opacité, 120 ms) pendant l'écoute ou l'enregistrement.
 */

@Composable
fun CaptureScreen(onBack: () -> Unit, onOpenClip: (String) -> Unit, vm: CaptureViewModel = viewModel()) {
    KeepScreenOn()
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    // Retour système : arrête d'abord l'écoute ou l'enregistrement, puis quitte.
    BackHandler { if (state.active) vm.toggle() else onBack() }

    var cameraGranted by remember { mutableStateOf(ctx.has(Manifest.permission.CAMERA)) }
    var cameraDenied by rememberSaveable { mutableStateOf(false) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        result[Manifest.permission.CAMERA]?.let {
            cameraGranted = it
            cameraDenied = !it
        }
        result[Manifest.permission.RECORD_AUDIO]?.let(vm::onAudioPermission)
    }
    val requestAll = { askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    val requestAudio = { askPermissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
    LaunchedEffect(Unit) {
        if (!cameraGranted || !state.audioAllowed) requestAll()
    }
    // Retour depuis les réglages Android : la permission a pu changer.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = ctx.has(Manifest.permission.CAMERA)
                vm.onAudioPermission(ctx.has(Manifest.permission.RECORD_AUDIO))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val backdrop = remember { GlassBackdrop() }
    val deviceRotation by vm.deviceRotation.collectAsStateWithLifecycle()
    val rotation = rememberUiRotation(deviceRotation)

    CompositionLocalProvider(LocalGlassBackdrop provides backdrop, LocalContentColor provides Ui.OnVideo) {
        Box(Modifier.fillMaxSize().background(Ui.VideoBg)) {
            val config = state.config
            when {
                config == null -> StatePane(
                    text = "Ce téléphone ne filme pas en ralenti (120 i/s au moins) pour les applis : l'analyse du swing n'est pas possible ici.",
                    action = "Retour",
                    onAction = onBack,
                    onBack = onBack,
                )
                !cameraGranted -> {
                    // Refus définitif : la fenêtre système ne s'ouvre plus, seuls les réglages Android le permettent.
                    val blocked = cameraDenied && !ctx.shouldAsk(Manifest.permission.CAMERA)
                    StatePane(
                        text = "La caméra n'est pas autorisée : impossible de filmer vos swings. " +
                            if (blocked) "Autorisez-la dans les réglages Android de l'appli." else "Autorisez-la pour continuer.",
                        action = if (blocked) "Ouvrir les réglages" else "Autoriser la caméra",
                        onAction = if (blocked) ({ ctx.openAppSettings() }) else requestAll,
                        onBack = onBack,
                    )
                }
                else -> CameraLayout(config, state, vm, rotation, backdrop, onAskAudio = requestAudio, onBack = onBack, onOpenClip = onOpenClip)
            }
        }
    }
}

@Composable
private fun CameraLayout(
    config: HsConfig,
    state: CaptureUiState,
    vm: CaptureViewModel,
    rotation: State<Float>,
    backdrop: GlassBackdrop,
    onAskAudio: () -> Unit,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit,
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val active = state.active
    // Les autres contrôles s'effacent pendant l'écoute ou l'enregistrement : opacité seule, 120 ms.
    val others by animateFloatAsState(if (active) 0f else 1f, fast(), label = "controles")
    val othersOn = !active

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Bande libre sous l'aperçu : la rangée du bouton s'y centre si elle y tient, sinon elle se pose sur la vidéo.
        val density = LocalDensity.current
        val topInset = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
        val navInset = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
        val previewH = maxWidth * config.size.width.toFloat() / config.size.height
        val band = maxHeight - topInset - previewH - navInset
        val bottomGap = if (band >= ROW_H) (band - ROW_H) / 2 else Space.s24

        // Le capteur filme en paysage et la TextureView applique la rotation : l'aperçu est en portrait,
        // pleine largeur, au ratio exact de la vidéo (jamais étiré), collé sous la barre d'état.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .fillMaxWidth()
                .aspectRatio(config.size.height.toFloat() / config.size.width),
        ) {
            CameraPreview(vm, backdrop, Modifier.fillMaxSize().glassSource(backdrop))
            if (state.grid) AlignmentGrid(Modifier.fillMaxSize())
        }

        // Haut : retour à gauche ; repères, cadence et réglages à droite. Le timer prend la place pendant la session.
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .fillMaxWidth()
                .padding(horizontal = Space.s24, vertical = Space.s16)
                .graphicsLayer { alpha = others },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            GlassIcon(Lucide.X, "Fermer la caméra", onBack, Modifier.followDevice(rotation), enabled = othersOn)
            Spacer(Modifier.weight(1f))
            GlassIcon(
                Lucide.Grid3x3,
                "Repères d'alignement",
                { vm.setGrid(!state.grid) },
                Modifier.followDevice(rotation),
                selected = state.grid,
                enabled = othersOn,
            )
            FpsControl(state, vm, Modifier.followDevice(rotation), othersOn)
            GlassIcon(Lucide.Settings2, "Réglages de prise", { showSettings = true }, Modifier.followDevice(rotation), enabled = othersOn)
        }
        if (active) {
            Timer(
                state.activeSinceMs,
                Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = Space.s16)
                    .followDevice(rotation),
            )
        }

        // Bas : message (aide, statut ou erreur), clubs, puis la rangée dernière prise | bouton | mode.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .fillMaxWidth()
                .padding(bottom = bottomGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(horizontal = Space.s24)) { Message(state, vm, onBack) }
            Spacer(Modifier.height(Space.s16))
            ClubStrip(
                selected = state.club,
                onSelect = vm::setClub,
                enabled = othersOn,
                modifier = Modifier.graphicsLayer { alpha = others },
            )
            Spacer(Modifier.height(Space.s16))
            Box(Modifier.fillMaxWidth().height(ROW_H).padding(horizontal = Space.s24), contentAlignment = Alignment.Center) {
                val last = state.lastClipId
                if (last != null) {
                    LastTake(
                        last,
                        onOpen = { if (othersOn) onOpenClip(last) },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .graphicsLayer { alpha = others }
                            .followDevice(rotation),
                    )
                }
                if (state.error != CaptureError.CAMERA) {
                    val auto = state.mode == CaptureMode.AUTO
                    RecordButton(
                        active = active,
                        label = when {
                            auto && state.armed -> "Arrêter l'écoute de l'impact"
                            auto -> "Écouter l'impact et enregistrer chaque swing"
                            state.recording -> "Arrêter l'enregistrement"
                            else -> "Démarrer l'enregistrement"
                        },
                        onClick = vm::toggle,
                        enabled = state.running && !(auto && !state.audioAllowed),
                        loading = !state.running,
                    )
                }
                ModeSwitch(
                    auto = state.mode == CaptureMode.AUTO,
                    onSelect = { auto ->
                        when {
                            !auto -> vm.setMode(CaptureMode.MANUAL)
                            state.audioAllowed -> vm.setMode(CaptureMode.AUTO)
                            else -> onAskAudio()
                        }
                    },
                    enabled = othersOn,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer { alpha = others },
                )
            }
        }
    }

    if (showSettings) {
        CaptureSettingsSheet(config, state, vm, onAskAudio, onDismiss = { showSettings = false })
    }
}

/** Mode en texte : « Auto » ou « Manuel » ; un appui passe à l'autre (comme la cadence). */
@Composable
private fun ModeSwitch(auto: Boolean, onSelect: (Boolean) -> Unit, enabled: Boolean, modifier: Modifier) {
    val name = if (auto) "Auto" else "Manuel"
    GlassPill(
        name,
        modifier,
        label = "Mode $name${if (auto) ", au son de l'impact" else ""}. Passer en ${if (auto) "Manuel" else "Auto"}",
        onClick = if (enabled) ({ onSelect(!auto) }) else null,
    )
}

/** Hauteur de la rangée du bouton d'enregistrement (72 + anneau de focus). */
private val ROW_H = 80.dp

/** Cadence en texte : ne propose que ce que le téléphone tient ; un appui passe à la suivante. */
@Composable
private fun FpsControl(state: CaptureUiState, vm: CaptureViewModel, modifier: Modifier, enabled: Boolean) {
    val fps = state.config?.fps ?: return
    val options = state.fpsOptions
    val next = options.getOrNull((options.indexOf(fps) + 1) % options.size.coerceAtLeast(1))
    val canSwitch = enabled && next != null && next != fps
    GlassPill(
        "$fps i/s",
        modifier,
        label = if (next != null && next != fps) "Cadence $fps images par seconde. Passer à $next" else "Cadence $fps images par seconde",
        onClick = if (canSwitch) ({ vm.setFps(next!!) }) else null,
        tabular = true,
    )
}

/** Timer de session en haut : mm:ss, chiffres à chasse fixe. */
@Composable
private fun Timer(sinceMs: Long, modifier: Modifier) {
    val elapsed by produceState(0L, sinceMs) {
        while (true) {
            value = SystemClock.elapsedRealtime() - sinceMs
            delay(250)
        }
    }
    val text = mmss(elapsed)
    GlassPill(text, modifier, label = "Durée $text", tabular = true)
}

/** Une seule ligne au-dessus du bouton : erreur, sinon statut, sinon l'aide (affichée une fois). */
@Composable
private fun Message(state: CaptureUiState, vm: CaptureViewModel, onBack: () -> Unit) {
    when {
        state.error == CaptureError.CAMERA -> Notice(
            "La caméra n'a pas pu démarrer : une autre appli l'utilise peut-être. Fermez-la puis réessayez.",
            primary = "Réessayer",
            onAction = vm::retry,
        )
        state.error == CaptureError.STORAGE -> Notice(
            "Stockage presque plein : ce swing n'a pas pu être enregistré. Libérez de l'espace ou supprimez d'anciennes prises.",
            action = "Voir mes prises",
            onAction = onBack,
        )
        statusText(state) != null -> GlassPill(statusText(state)!!)
        state.showHint && state.running -> Notice(
            "Posez le téléphone à hauteur de hanche, 3 m derrière la balle et face à la cible, puis appuyez sur le bouton rouge.",
            onTap = vm::dismissHint,
        )
        // Garde la hauteur : le bouton ne saute pas quand un statut apparaît.
        else -> Spacer(Modifier.height(48.dp))
    }
}

/** Statut court sur verre ; le texte porte l'information, jamais la couleur seule. */
private fun statusText(s: CaptureUiState): String? = when (s.status) {
    CaptureStatus.DETECTED -> "Impact entendu"
    CaptureStatus.SAVING -> "Enregistrement…"
    CaptureStatus.SAVED -> "Swing enregistré"
    CaptureStatus.FAILED -> if (s.error == CaptureError.STORAGE) null else "Swing non enregistré, réessayez"
    CaptureStatus.WAITING -> if (s.armed) "À l'écoute de l'impact" else null
    CaptureStatus.STARTING -> null
}

/** Message de plusieurs mots sur verre (rayon 12) : ce qui s'est passé + quoi faire, une seule action. */
@Composable
private fun Notice(
    text: String,
    action: String? = null,
    primary: String? = null,
    onAction: () -> Unit = {},
    onTap: (() -> Unit)? = null,
) {
    GlassSurface(
        Modifier
            .fillMaxWidth()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .semantics { contentDescription = text },
        cornerRadius = 12.dp,
    ) {
        Column(Modifier.padding(Space.s16)) {
            Text(text, color = Ui.OnVideo, style = Typo.body)
            if (primary != null) {
                Spacer(Modifier.height(Space.s16))
                PrimaryButton(primary, onAction, Modifier.fillMaxWidth())
            } else if (action != null) {
                Spacer(Modifier.height(Space.s8))
                TextAction(action, onAction, color = Ui.OnVideo)
            }
        }
    }
}

/** États sans caméra (permission, pas de ralenti) : texte en bas à gauche + une action, sur video-bg. */
@Composable
private fun StatePane(text: String, action: String, onAction: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        GlassIcon(Lucide.X, "Fermer la caméra", onBack, Modifier.align(Alignment.TopStart).padding(Space.s24))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.s24)) {
            Text(text, Modifier.widthIn(max = 480.dp), color = Ui.OnVideo, style = Typo.body)
            Spacer(Modifier.height(Space.s24))
            PrimaryButton(action, onAction, Modifier.fillMaxWidth())
        }
    }
}

/** Intervalle entre deux copies du fond de verre pendant le réglage (≈ 60 i/s). */
private const val GLASS_SETUP_MS = 16L
/** Pendant l'écoute ou l'enregistrement (≈ 30 i/s, une image sur 8 à 240 i/s). */
private const val GLASS_FILMING_MS = 33L

@Composable
private fun CameraPreview(vm: CaptureViewModel, backdrop: GlassBackdrop, modifier: Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    // Surface gardée pour redémarrer la caméra au retour au premier plan.
    val ready = remember { mutableStateOf<Pair<Surface, SurfaceTexture>?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> vm.onSurfaceGone()
                Lifecycle.Event.ON_RESUME -> ready.value?.takeIf { it.first.isValid }?.let { vm.onSurfaceReady(it.first, it.second) }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.onSurfaceGone()
            backdrop.clear()
        }
    }

    // TextureView et non SurfaceView : le tampon de la caméra est en paysage (1920×1080) alors que la vue
    // est en portrait ; une SurfaceView l'écrase dans un rectangle trop étroit (constaté sur Honor).
    // La TextureView applique la rotation donnée par la caméra puis remplit exactement la vue (9:16).
    AndroidView(
        modifier = modifier,
        factory = { c ->
            val view = TextureView(c)
            view.keepScreenOn = true
            view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    val surface = Surface(st)
                    ready.value = surface to st
                    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        vm.onSurfaceReady(surface, st)
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                    vm.state.value.config?.let { st.setDefaultBufferSize(it.size.width, it.size.height) }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    ready.value?.first?.release()
                    ready.value = null
                    backdrop.clear()
                    vm.onSurfaceGone()
                    return true
                }

                // Fond du verre : 60 copies/s pendant le réglage (le verre suit le mouvement), 30 pendant
                // l'écoute ou l'enregistrement, où presque tous les contrôles sont masqués. Mesuré sur Honor :
                // 2,5 ms par copie, la cadence filmée (231,5 i/s) ne bouge pas dans les deux cas.
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                    val s = vm.state.value
                    backdrop.onFrame(view, if (s.armed || s.recording) GLASS_FILMING_MS else GLASS_SETUP_MS)
                }
            }
            view
        },
    )
}

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Faux après un refus définitif (« Ne plus demander ») : la fenêtre système ne s'ouvre plus. */
private fun Context.shouldAsk(permission: String) =
    (this as? Activity)?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } ?: true

private fun Context.openAppSettings() {
    startActivity(
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
