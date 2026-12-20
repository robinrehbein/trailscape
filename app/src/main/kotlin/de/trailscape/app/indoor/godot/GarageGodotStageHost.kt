package de.trailscape.app.indoor.godot

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.indoor.render.GarageStageStatusBackdrop
import de.trailscape.app.indoor.render.GarageStageStatusContent
import de.trailscape.app.indoor.render.drawGarageStageBackdrop
import de.trailscape.app.ui.indoor.garage.BikeLiverySwatchBar
import de.trailscape.app.ui.indoor.garage.JerseyLiverySwatchBar
import de.trailscape.app.ui.indoor.garage.accessoryIcon
import de.trailscape.app.ui.indoor.garage.accessoryName
import de.trailscape.app.ui.indoor.garage.helmetStyleName
import de.trailscape.app.ui.indoor.garage.patternName
import de.trailscape.app.ui.indoor.garage.selectedBikeDisplayName
import de.trailscape.app.ui.indoor.garage.swatchColor
import de.trailscape.app.ui.indoor.garage.wheelStyleName
import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.indoor.world.RenderDeviceInfo
import de.trailscape.core.indoor.world.RenderFailure
import de.trailscape.core.indoor.world.RenderStats
import de.trailscape.core.indoor.world.WorldRendererListener
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.tan
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

internal const val DEFAULT_STUDIO_ORBIT_DEG = 28f
private const val DRAG_DEG_PER_DP = 0.65f
private const val AUTO_ROTATE_DEG_PER_SEC = 8f
private const val STUDIO_READY_TIMEOUT_MS = 15_000L
private const val ORBIT_COMMAND_INTERVAL_MS = 24L

private data class StudioChromePalette(
    val bg: Color,
    val content: Color,
    val border: Color,
)

private fun studioChromePalette(darkTheme: Boolean): StudioChromePalette = StudioChromePalette(
    bg = if (darkTheme) Color(0xCC1B222E) else Color(0xE6F7F5F1),
    content = if (darkTheme) Color(0xFFF3F6FA) else Color(0xFF1A1C1E),
    border = if (darkTheme) Color(0x33FFFFFF) else Color(0x1F000000),
)

private data class GarageCameraSnapshot(
    val orbitDeg: Float,
    val darkTheme: Boolean,
    val offsetX: Float,
    val offsetY: Float,
)

/**
 * Gemeinsamer Live-Zustand fuer die eingebettete 3D-Garagenbuehne und das
 * Vollbild-3D-Studio, damit beim Umschalten weder Godot neu startet noch ein
 * Besitzerwechsel flackert.
 */
@Stable
internal class GarageGodotSessionState(
    initialDarkTheme: Boolean,
    initialOrbitDeg: Float = DEFAULT_STUDIO_ORBIT_DEG,
    initialOffsetX: Float = 0f,
    initialOffsetY: Float = 0f,
) {
    val ownerToken: Any = Any()
    var studioDarkTheme by mutableStateOf(initialDarkTheme)
    var orbitDeg by mutableFloatStateOf(initialOrbitDeg)
    var autoRotate by mutableStateOf(true)
    var studioReady by mutableStateOf(false)
    var studioFailed by mutableStateOf(false)
    var offsetX by mutableFloatStateOf(initialOffsetX)
    var offsetY by mutableFloatStateOf(initialOffsetY)

    var lastSentAvatar by mutableStateOf<RiderAvatar?>(null)
    var lastSentOrbit by mutableFloatStateOf(initialOrbitDeg)
    var lastSentDark by mutableStateOf(initialDarkTheme)
    var lastSentOffsetX by mutableFloatStateOf(initialOffsetX)
    var lastSentOffsetY by mutableFloatStateOf(initialOffsetY)
    var lastSentAtMs by mutableLongStateOf(0L)

    fun resetCamera() {
        orbitDeg = DEFAULT_STUDIO_ORBIT_DEG
        autoRotate = true
    }
}

/**
 * Steuert den Lebenszyklus der Godot-`GARAGE_MODE`-Sitzung genau einmal pro
 * geoeffneter Garage (geteilt zwischen eingebettetem Viewport und Vollbild-Studio).
 */
@Composable
internal fun GarageGodotSessionEffect(
    session: GarageGodotSessionState,
    avatar: RiderAvatar,
) {
    val context = LocalContext.current
    val mainActivity = remember(context) { context.findMainActivity() }
    if (mainActivity == null) return

    DisposableEffect(mainActivity, session.ownerToken) {
        session.studioReady = false
        session.studioFailed = false
        GodotWorldBridge.claimOwner(session.ownerToken)
        GodotWorldBridge.setListener(
            object : WorldRendererListener {
                override fun onReady(info: RenderDeviceInfo) {
                    session.studioReady = true
                    session.studioFailed = false
                }

                override fun onLoading(loadedTiles: Int, neededTiles: Int) = Unit

                override fun onTileFailed(tileId: String, detail: String) = Unit

                override fun onStats(stats: RenderStats) = Unit

                override fun onFailure(failure: RenderFailure, detail: String) {
                    session.studioFailed = true
                }
            },
            owner = session.ownerToken,
        )
        session.lastSentAvatar = avatar
        session.lastSentOrbit = session.orbitDeg
        session.lastSentDark = session.studioDarkTheme
        session.lastSentOffsetX = session.offsetX
        session.lastSentOffsetY = session.offsetY
        session.lastSentAtMs = SystemClock.elapsedRealtime()
        GodotWorldBridge.enqueueAvatar(avatar)
        GodotWorldBridge.enqueueGarageMode(
            enabled = true,
            orbitDeg = session.orbitDeg,
            darkTheme = session.studioDarkTheme,
            offsetX = session.offsetX,
            offsetY = session.offsetY,
        )
        mainActivity.showGodotWorld(garageMode = true, surfaceOwner = session.ownerToken)
        onDispose {
            GodotWorldBridge.releaseOwner(session.ownerToken)
            GodotWorldBridge.enqueueGarageMode(enabled = false)
            mainActivity.hideGodotWorld(surfaceOwner = session.ownerToken)
        }
    }

    LaunchedEffect(mainActivity, session.studioReady, session.studioFailed) {
        if (!session.studioReady && !session.studioFailed) {
            delay(STUDIO_READY_TIMEOUT_MS)
            session.studioFailed = true
        }
    }

    LaunchedEffect(mainActivity, avatar) {
        if (avatar != session.lastSentAvatar) {
            session.lastSentAvatar = avatar
            GodotWorldBridge.enqueueAvatar(avatar)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(mainActivity, lifecycleOwner, session.autoRotate, session.studioReady, session.studioFailed) {
        if (!session.autoRotate || !session.studioReady || session.studioFailed) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastTickMs = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(50L)
                val nowMs = SystemClock.elapsedRealtime()
                val dtSec = (nowMs - lastTickMs).coerceIn(0L, 120L) / 1000f
                lastTickMs = nowMs
                session.orbitDeg = normalizeStudioAngleDeg(session.orbitDeg + AUTO_ROTATE_DEG_PER_SEC * dtSec)
            }
        }
    }

    LaunchedEffect(mainActivity) {
        snapshotFlow {
            GarageCameraSnapshot(
                orbitDeg = session.orbitDeg,
                darkTheme = session.studioDarkTheme,
                offsetX = session.offsetX,
                offsetY = session.offsetY,
            )
        }.collectLatest { target ->
            val immediateChange = target.darkTheme != session.lastSentDark ||
                abs(target.offsetX - session.lastSentOffsetX) > 0.005f ||
                abs(target.offsetY - session.lastSentOffsetY) > 0.005f
            val angleDelta = abs(shortestAngleDeltaDeg(target.orbitDeg, session.lastSentOrbit))
            if (!immediateChange && angleDelta < 0.25f) return@collectLatest
            if (!immediateChange) {
                val waitMs = ORBIT_COMMAND_INTERVAL_MS - (SystemClock.elapsedRealtime() - session.lastSentAtMs)
                if (waitMs > 0L) delay(waitMs)
            }
            session.lastSentOrbit = target.orbitDeg
            session.lastSentDark = target.darkTheme
            session.lastSentOffsetX = target.offsetX
            session.lastSentOffsetY = target.offsetY
            session.lastSentAtMs = SystemClock.elapsedRealtime()
            GodotWorldBridge.enqueueGarageMode(
                enabled = true,
                orbitDeg = target.orbitDeg,
                darkTheme = target.darkTheme,
                offsetX = target.offsetX,
                offsetY = target.offsetY,
            )
        }
    }
}

/**
 * Berechnet den normalisierten Kamera-Versatz `(offsetX, offsetY)` fuer
 * `world_controller.gd`, damit der 3D-Fahrer mittig im sichtbaren
 * Garagen-Ausschnitt statt in der verdeckten Bildschirmhaelfte erscheint.
 */
internal fun computeGarageCameraOffset(
    rootSize: IntSize,
    stageBoundsInRoot: Rect,
): Pair<Float, Float> {
    if (rootSize.width <= 0 || rootSize.height <= 0 || stageBoundsInRoot.isEmpty) {
        return 0f to 0f
    }
    val w = rootSize.width.toFloat()
    val h = rootSize.height.toFloat()
    val centerXFrac = (stageBoundsInRoot.center.x / w).coerceIn(0f, 1f)
    val centerYFrac = (stageBoundsInRoot.center.y / h).coerceIn(0f, 1f)
    val dxFromCenter = centerXFrac - 0.5f
    val dyFromCenter = 0.5f - centerYFrac

    val aspect = (w / h).coerceIn(0.35f, 2.5f)
    val halfTanV = tan(Math.toRadians(21.0)).toFloat()
    val cosPitch = cos(Math.toRadians(14.0)).toFloat()

    val offsetX = (dxFromCenter * 2f * halfTanV * aspect / 0.95f).coerceIn(-0.45f, 0.45f)
    val offsetY = (dyFromCenter * 2f * halfTanV / (0.65f * cosPitch)).coerceIn(-0.45f, 0.45f)
    return offsetX to offsetY
}

/**
 * Nicht-scrollendes Live-3D-Fenster fuer die Garagen-Ansicht auf der
 * Singleton-Godot-4-Ebene. Zeigt waehrend des Ladens oder ohne Engine einen
 * ruhigen Studio-Verlauf ohne 2D-Radfahrerzeichnung.
 */
@Composable
internal fun GarageGodotInlineViewport(
    session: GarageGodotSessionState,
    godotPreviewAllowed: Boolean,
    showStudioExpandButton: Boolean,
    description: String,
    onToggleStudioTheme: () -> Unit,
    onOpenGodotStudio: () -> Unit,
    modifier: Modifier = Modifier,
    stageInsets: PaddingValues = PaddingValues(0.dp),
    onStageBoundsChanged: ((Rect) -> Unit)? = null,
    bottomOverlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val mainActivity = remember(context) { context.findMainActivity() }
    val isStudioLive = godotPreviewAllowed && mainActivity != null && session.studioReady && !session.studioFailed
    val isUnavailable = !godotPreviewAllowed || session.studioFailed
    val chrome = studioChromePalette(session.studioDarkTheme)
    val canInteract = godotPreviewAllowed && !session.studioFailed

    Box(modifier = modifier) {
        val semanticsModifier = if (description.isNotEmpty()) {
            Modifier.semantics { contentDescription = description }
        } else {
            Modifier
        }
        val gestureModifier = if (canInteract) {
            Modifier
                .pointerInput(session, density) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        session.autoRotate = false
                        session.orbitDeg = normalizeStudioAngleDeg(
                            session.orbitDeg - (dragAmount / density) * DRAG_DEG_PER_DP,
                        )
                    }
                }
                .pointerInput(session) {
                    detectTapGestures(onDoubleTap = { session.resetCamera() })
                }
        } else {
            Modifier
        }

        // Transparentes Interaktionsfeld ueber die gesamte Buehne
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(semanticsModifier)
                .then(gestureModifier),
        )

        // Studio-Verlauf + Hinweis, bis Godot bereit ist (oder falls 3D aus/nicht verfuegbar ist)
        AnimatedVisibility(
            visible = !isStudioLive,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawGarageStageBackdrop(session.studioDarkTheme) },
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(stageInsets),
                    contentAlignment = Alignment.Center,
                ) {
                    GarageStageStatusContent(
                        darkTheme = session.studioDarkTheme,
                        isLoading = !isUnavailable,
                        message = stringResource(
                            if (isUnavailable) {
                                R.string.garage_preview_fallback_hint
                            } else {
                                R.string.indoor_app_garage_studio_loading
                            },
                        ),
                    )
                }
                if (bottomOverlay != null) {
                    Spacer(modifier = Modifier.height(104.dp))
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Offener Buehnenbereich (dient als Zielrahmen fuer den Godot-Kamera-Versatz)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        onStageBoundsChanged?.invoke(coords.boundsInRoot())
                    }
                    .padding(stageInsets),
            ) {
                if (canInteract) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val themeCd = stringResource(R.string.indoor_app_garage_studio_theme_cd)
                        Surface(
                            color = chrome.bg,
                            contentColor = chrome.content,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, chrome.border),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onToggleStudioTheme)
                                .semantics { contentDescription = themeCd },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (session.studioDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        if (showStudioExpandButton) {
                            Surface(
                                color = chrome.bg,
                                contentColor = chrome.content,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, chrome.border),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onOpenGodotStudio)
                                    .heightIn(min = 48.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.ViewInAr,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.indoor_app_garage_studio_action),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (isStudioLive) {
                    Surface(
                        color = chrome.bg,
                        contentColor = chrome.content,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, chrome.border),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.garage_preview_hint),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (bottomOverlay != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures { } },
                    content = bottomOverlay,
                )
            }
        }
    }
}

private enum class StudioCustomizerTab(@param:StringRes val labelRes: Int) {
    BIKES(R.string.indoor_app_garage_studio_tab_bikes),
    HELMETS(R.string.indoor_app_garage_studio_tab_helmets),
    KITS(R.string.indoor_app_garage_studio_tab_kits),
    WHEELS(R.string.indoor_app_garage_studio_tab_wheels),
    GEAR(R.string.indoor_app_garage_studio_tab_gear),
}

/**
 * Vollbild-3D-Studio-Ansicht der Garage auf der Singleton-Godot-4-Ebene in [MainActivity].
 *
 * Zeigt denselben `rider.glb`-Fahrer samt Trikot, Helm und Beleuchtung wie in der
 * Indoor-3D-Welt auf einem Studio-Drehteller — ohne SurfaceView-Scroll-Clipping-Artefakte.
 * Ueber das schwebende Customizer-Dock am unteren Rand koennen Rad, Helm, Kit, Laufradsatz
 * und Zubehoer live im Studio gewechselt werden.
 * Bis Godot die ersten Studio-Frames gerendert hat (oder wenn keine [MainActivity]
 * vorliegt, z. B. in Tests), deckt ein ruhiger Studio-Verlauf blitzfrei ab.
 */
@Composable
internal fun GarageGodotStageHost(
    avatar: RiderAvatar,
    darkTheme: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onAvatarChange: ((RiderAvatar) -> Unit)? = null,
    session: GarageGodotSessionState? = null,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current.density
    val mainActivity = remember(context) { context.findMainActivity() }

    val activeSession = if (session != null) {
        session
    } else {
        val ownSession = remember { GarageGodotSessionState(initialDarkTheme = darkTheme) }
        LaunchedEffect(darkTheme) {
            ownSession.studioDarkTheme = darkTheme
        }
        GarageGodotSessionEffect(session = ownSession, avatar = avatar)
        ownSession
    }

    var currentAvatar by remember(avatar) { mutableStateOf(avatar) }

    val applyAvatar: (RiderAvatar) -> Unit = { updated ->
        currentAvatar = updated
        activeSession.lastSentAvatar = updated
        GodotWorldBridge.enqueueAvatar(updated)
        onAvatarChange?.invoke(updated)
    }

    StudioSystemBarIcons(darkTheme = activeSession.studioDarkTheme)

    val studioCd = stringResource(R.string.indoor_app_garage_studio_cd)
    val chrome = studioChromePalette(activeSession.studioDarkTheme)
    val chromeBg = chrome.bg
    val chromeContent = chrome.content
    val chromeBorder = chrome.border

    Box(modifier = modifier.fillMaxSize()) {
        // Interaktive 360°-Wischgeste ueber die gesamte Buehne (hinter den Knoepfen)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = studioCd }
                .pointerInput(activeSession, density) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        activeSession.autoRotate = false
                        activeSession.orbitDeg = normalizeStudioAngleDeg(
                            activeSession.orbitDeg - (dragAmount / density) * DRAG_DEG_PER_DP,
                        )
                    }
                }
                .pointerInput(activeSession) {
                    detectTapGestures(
                        onDoubleTap = { activeSession.resetCamera() },
                    )
                },
        )

        // Blitzfreier Studio-Uebergang bis Frame 2 von Godot (oder Fallback ohne MainActivity)
        AnimatedVisibility(
            visible = mainActivity == null || !activeSession.studioReady || activeSession.studioFailed,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics { },
        ) {
            GarageStageStatusBackdrop(
                darkTheme = activeSession.studioDarkTheme,
                isLoading = mainActivity != null && !activeSession.studioReady && !activeSession.studioFailed,
                message = null,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Schwebende Kopfzeile oben
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = chromeBg,
                contentColor = chromeContent,
                shape = CircleShape,
                border = BorderStroke(1.dp, chromeBorder),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClose)
                    .heightIn(min = 48.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.indoor_app_action_close),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Surface(
                color = chromeBg,
                contentColor = chromeContent,
                shape = CircleShape,
                border = BorderStroke(1.dp, chromeBorder),
            ) {
                Text(
                    text = stringResource(R.string.indoor_app_garage_studio_title),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            val themeCd = stringResource(R.string.indoor_app_garage_studio_theme_cd)
            Surface(
                color = chromeBg,
                contentColor = chromeContent,
                shape = CircleShape,
                border = BorderStroke(1.dp, chromeBorder),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        activeSession.studioDarkTheme = !activeSession.studioDarkTheme
                    }
                    .semantics { contentDescription = themeCd },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (activeSession.studioDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            val resetCd = stringResource(R.string.indoor_app_garage_studio_reset_cd)
            Surface(
                color = chromeBg,
                contentColor = chromeContent,
                shape = CircleShape,
                border = BorderStroke(1.dp, chromeBorder),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { activeSession.resetCamera() }
                    .semantics { contentDescription = resetCd },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.CenterFocusStrong,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        // Schwebender Bedienhinweis & Live-Customizer-Dock unten
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .widthIn(max = 700.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StudioStatusHintPill(
                isLoading = mainActivity != null && !activeSession.studioReady && !activeSession.studioFailed,
                studioFailed = activeSession.studioFailed,
                chromeBg = chromeBg,
                chromeContent = chromeContent,
                chromeBorder = chromeBorder,
            )

            StudioLiveCustomizerDock(
                avatar = currentAvatar,
                studioDarkTheme = activeSession.studioDarkTheme,
                chromeContent = chromeContent,
                chromeBorder = chromeBorder,
                onApplyAvatar = applyAvatar,
            )
        }
    }
}

@Composable
private fun StudioStatusHintPill(
    isLoading: Boolean,
    studioFailed: Boolean,
    chromeBg: Color,
    chromeContent: Color,
    chromeBorder: Color,
) {
    Surface(
        color = chromeBg,
        contentColor = chromeContent,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, chromeBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = chromeContent,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.indoor_app_garage_studio_loading),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                studioFailed -> {
                    Text(
                        text = stringResource(R.string.indoor_app_garage_studio_failed),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = stringResource(R.string.indoor_app_garage_studio_hint),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioLiveCustomizerDock(
    avatar: RiderAvatar,
    studioDarkTheme: Boolean,
    chromeContent: Color,
    chromeBorder: Color,
    onApplyAvatar: (RiderAvatar) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    var activeTab by rememberSaveable { mutableStateOf(StudioCustomizerTab.BIKES) }

    val formats = LocalAppFormats.current
    val specs = remember(avatar) { GarageCatalog.effectiveSpecs(avatar) }
    val weightText = stringResource(
        R.string.indoor_app_garage_specs_weight_kg,
        formats.decimal(specs.weightKg, 1),
    )
    val bikeTitle = selectedBikeDisplayName(avatar)

    val dockBg = if (studioDarkTheme) Color(0xD9151B24) else Color(0xECF7F5F1)
    val dockSecondary = if (studioDarkTheme) Color(0xFFB5C0CE) else Color(0xFF575B64)
    val dockAccent = if (studioDarkTheme) Color(0xFF6BD69C) else Color(0xFF1B6B46)
    val dockOnAccent = if (studioDarkTheme) Color(0xFF00391D) else Color(0xFFFFFFFF)
    val dockWeightContent = if (studioDarkTheme) dockAccent else Color(0xFF135034)
    val dockChipBg = if (studioDarkTheme) Color(0x22FFFFFF) else Color(0x10000000)
    val dockChipSelectedBg = if (studioDarkTheme) Color(0x366BD69C) else Color(0x221B6B46)

    Surface(
        color = dockBg,
        contentColor = chromeContent,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, chromeBorder),
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Kopfzeile: ausgewaehltes Rad + effektives Gewicht + Ein-/Ausklapp-Knopf
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = bikeTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = chromeContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = dockAccent.copy(alpha = if (studioDarkTheme) 0.20f else 0.14f),
                    border = BorderStroke(1.dp, dockAccent.copy(alpha = 0.48f)),
                ) {
                    Text(
                        text = weightText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = dockWeightContent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                val toggleCd = stringResource(
                    if (expanded) R.string.indoor_app_garage_studio_collapse_cd
                    else R.string.indoor_app_garage_studio_expand_cd,
                )
                Surface(
                    shape = CircleShape,
                    color = dockChipBg,
                    contentColor = chromeContent,
                    border = BorderStroke(1.dp, chromeBorder),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .semantics { contentDescription = toggleCd },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (expanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        for (tab in StudioCustomizerTab.entries) {
                            val selected = tab == activeTab
                            Surface(
                                shape = CircleShape,
                                color = if (selected) dockAccent else dockChipBg,
                                contentColor = if (selected) dockOnAccent else chromeContent,
                                border = if (selected) null else BorderStroke(1.dp, chromeBorder),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .selectable(
                                        selected = selected,
                                        role = Role.Tab,
                                        onClick = { activeTab = tab },
                                    ),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    StudioTabOptionsRow(
                        activeTab = activeTab,
                        avatar = avatar,
                        dockSecondary = dockSecondary,
                        dockAccent = dockAccent,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onApplyAvatar = onApplyAvatar,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioTabOptionsRow(
    activeTab: StudioCustomizerTab,
    avatar: RiderAvatar,
    dockSecondary: Color,
    dockAccent: Color,
    chromeContent: Color,
    chromeBorder: Color,
    dockChipBg: Color,
    dockChipSelectedBg: Color,
    onApplyAvatar: (RiderAvatar) -> Unit,
) {
    val formats = LocalAppFormats.current
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        when (activeTab) {
            StudioCustomizerTab.BIKES -> {
                items(GarageCatalog.BIKES, key = { it.id }) { bike ->
                    val selected = avatar.bikeModelId == bike.id
                    StudioOptionChip(
                        selected = selected,
                        toggleable = false,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockAccent = dockAccent,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onClick = { onApplyAvatar(GarageCatalog.applyBike(avatar, bike)) },
                        modifier = Modifier.width(172.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BikeLiverySwatchBar(bike = bike, modifier = Modifier.weight(1f).height(10.dp))
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = dockAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        val bikeWeight = stringResource(
                            R.string.indoor_app_garage_specs_weight_kg,
                            formats.decimal(bike.weightKg, 1),
                        )
                        Text(
                            text = bike.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${bike.edition} · $bikeWeight",
                            style = MaterialTheme.typography.labelSmall,
                            color = dockSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            StudioCustomizerTab.HELMETS -> {
                items(GarageCatalog.HELMETS, key = { it.id }) { helmet ->
                    val selected = avatar.helmetModelId == helmet.id
                    StudioOptionChip(
                        selected = selected,
                        toggleable = false,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockAccent = dockAccent,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onClick = { onApplyAvatar(GarageCatalog.applyHelmet(avatar, helmet)) },
                        modifier = Modifier.width(156.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, chromeBorder, CircleShape)
                                    .background(swatchColor(helmet.defaultColorHex)),
                            )
                            Text(
                                text = stringResource(helmetStyleName(helmet.style)),
                                style = MaterialTheme.typography.labelSmall,
                                color = dockSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = dockAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = helmet.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            StudioCustomizerTab.KITS -> {
                items(GarageCatalog.JERSEYS, key = { it.id }) { kit ->
                    val selected = avatar.jerseyModelId == kit.id
                    StudioOptionChip(
                        selected = selected,
                        toggleable = false,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockAccent = dockAccent,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onClick = { onApplyAvatar(GarageCatalog.applyJersey(avatar, kit)) },
                        modifier = Modifier.width(164.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            JerseyLiverySwatchBar(kit = kit, modifier = Modifier.weight(1f).height(10.dp))
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = dockAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = kit.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(patternName(kit.pattern)),
                            style = MaterialTheme.typography.labelSmall,
                            color = dockSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            StudioCustomizerTab.WHEELS -> {
                items(GarageCatalog.WHEELS, key = { it.style.name }) { wheel ->
                    val selected = avatar.wheelStyle == wheel.style
                    StudioOptionChip(
                        selected = selected,
                        toggleable = false,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockAccent = dockAccent,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onClick = { onApplyAvatar(GarageCatalog.applyWheelStyle(avatar, wheel.style)) },
                        modifier = Modifier.widthIn(min = 148.dp, max = 188.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(wheelStyleName(wheel.style)),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = dockAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = stringResource(
                                R.string.indoor_app_garage_studio_wheel_meta,
                                wheel.rimDepthMm,
                                wheel.tireWidthMm,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = dockSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            StudioCustomizerTab.GEAR -> {
                items(BikeAccessory.entries, key = { it.name }) { acc ->
                    val selected = acc in avatar.accessories
                    StudioOptionChip(
                        selected = selected,
                        toggleable = true,
                        chromeContent = chromeContent,
                        chromeBorder = chromeBorder,
                        dockAccent = dockAccent,
                        dockChipBg = dockChipBg,
                        dockChipSelectedBg = dockChipSelectedBg,
                        onClick = { onApplyAvatar(GarageCatalog.toggleAccessory(avatar, acc)) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                if (selected) Icons.Filled.Check else accessoryIcon(acc),
                                contentDescription = null,
                                tint = if (selected) dockAccent else chromeContent,
                                modifier = Modifier.size(16.dp),
                            )
                            Column {
                                Text(
                                    text = stringResource(accessoryName(acc)),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.indoor_app_garage_studio_acc_weight,
                                        GarageCatalog.accessoryWeightGrams(acc),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dockSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioOptionChip(
    selected: Boolean,
    toggleable: Boolean,
    chromeContent: Color,
    chromeBorder: Color,
    dockAccent: Color,
    dockChipBg: Color,
    dockChipSelectedBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val interactionModifier = if (toggleable) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    }
    Surface(
        shape = shape,
        color = if (selected) dockChipSelectedBg else dockChipBg,
        contentColor = chromeContent,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) dockAccent else chromeBorder),
        modifier = modifier
            .clip(shape)
            .then(interactionModifier),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun StudioSystemBarIcons(darkTheme: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, darkTheme) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !darkTheme
        controller?.isAppearanceLightNavigationBars = !darkTheme
        onDispose {
            if (prevStatus != null) controller.isAppearanceLightStatusBars = prevStatus
            if (prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun normalizeStudioAngleDeg(deg: Float): Float {
    if (!deg.isFinite()) return DEFAULT_STUDIO_ORBIT_DEG
    val mod = ((deg + 180f) % 360f + 360f) % 360f - 180f
    return if (mod == 180f) -180f else mod
}

private fun shortestAngleDeltaDeg(target: Float, current: Float): Float {
    val diff = ((target - current + 180f) % 360f + 360f) % 360f - 180f
    return if (diff == 180f) -180f else diff
}
