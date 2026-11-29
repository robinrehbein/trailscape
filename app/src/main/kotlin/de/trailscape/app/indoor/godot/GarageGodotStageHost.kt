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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.indoor.render.GarageStageFallbackCanvas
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

private const val DEFAULT_STUDIO_ORBIT_DEG = 28f
private const val DRAG_DEG_PER_DP = 0.65f
private const val AUTO_ROTATE_DEG_PER_SEC = 8f
private const val STUDIO_READY_TIMEOUT_MS = 15_000L
private const val ORBIT_COMMAND_INTERVAL_MS = 24L

private enum class StudioCustomizerTab(@StringRes val labelRes: Int) {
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
 * vorliegt, z. B. in Tests), deckt [GarageStageFallbackCanvas] blitzfrei ab.
 */
@Composable
internal fun GarageGodotStageHost(
    avatar: RiderAvatar,
    darkTheme: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onAvatarChange: ((RiderAvatar) -> Unit)? = null,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current.density
    val mainActivity = remember(context) { context.findMainActivity() }
    val ownerToken = remember { Any() }

    var currentAvatar by remember(avatar) { mutableStateOf(avatar) }
    var studioDarkTheme by remember(darkTheme) { mutableStateOf(darkTheme) }
    var orbitDeg by remember { mutableFloatStateOf(DEFAULT_STUDIO_ORBIT_DEG) }
    var autoRotate by remember { mutableStateOf(true) }
    var studioReady by remember { mutableStateOf(false) }
    var studioFailed by remember { mutableStateOf(false) }

    var lastSentAvatar by remember { mutableStateOf<RiderAvatar?>(null) }
    var lastSentOrbit by remember { mutableFloatStateOf(DEFAULT_STUDIO_ORBIT_DEG) }
    var lastSentDark by remember { mutableStateOf(darkTheme) }
    var lastSentAtMs by remember { mutableLongStateOf(0L) }

    val applyAvatar: (RiderAvatar) -> Unit = { updated ->
        currentAvatar = updated
        lastSentAvatar = updated
        GodotWorldBridge.enqueueAvatar(updated)
        onAvatarChange?.invoke(updated)
    }

    StudioSystemBarIcons(darkTheme = studioDarkTheme)

    if (mainActivity != null) {
        DisposableEffect(mainActivity, ownerToken) {
            studioReady = false
            studioFailed = false
            GodotWorldBridge.claimOwner(ownerToken)
            GodotWorldBridge.setListener(
                object : WorldRendererListener {
                    override fun onReady(info: RenderDeviceInfo) {
                        studioReady = true
                        studioFailed = false
                    }

                    override fun onLoading(loadedTiles: Int, neededTiles: Int) = Unit

                    override fun onTileFailed(tileId: String, detail: String) = Unit

                    override fun onStats(stats: RenderStats) = Unit

                    override fun onFailure(failure: RenderFailure, detail: String) {
                        studioFailed = true
                    }
                },
                owner = ownerToken,
            )
            lastSentAvatar = currentAvatar
            lastSentOrbit = orbitDeg
            lastSentDark = studioDarkTheme
            lastSentAtMs = SystemClock.elapsedRealtime()
            GodotWorldBridge.enqueueAvatar(currentAvatar)
            GodotWorldBridge.enqueueGarageMode(
                enabled = true,
                orbitDeg = orbitDeg,
                darkTheme = studioDarkTheme,
            )
            mainActivity.showGodotWorld(garageMode = true, surfaceOwner = ownerToken)
            onDispose {
                GodotWorldBridge.releaseOwner(ownerToken)
                GodotWorldBridge.enqueueGarageMode(enabled = false)
                mainActivity.hideGodotWorld(surfaceOwner = ownerToken)
            }
        }

        LaunchedEffect(mainActivity, studioReady, studioFailed) {
            if (!studioReady && !studioFailed) {
                delay(STUDIO_READY_TIMEOUT_MS)
                studioFailed = true
            }
        }

        LaunchedEffect(mainActivity, avatar) {
            if (avatar != lastSentAvatar) {
                lastSentAvatar = avatar
                GodotWorldBridge.enqueueAvatar(avatar)
            }
        }

        LaunchedEffect(mainActivity, autoRotate, studioReady, studioFailed) {
            if (!autoRotate || !studioReady || studioFailed) return@LaunchedEffect
            var lastTickMs = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(33L)
                val nowMs = SystemClock.elapsedRealtime()
                val dtSec = (nowMs - lastTickMs).coerceIn(0L, 100L) / 1000f
                lastTickMs = nowMs
                orbitDeg = normalizeStudioAngleDeg(orbitDeg + AUTO_ROTATE_DEG_PER_SEC * dtSec)
            }
        }

        LaunchedEffect(mainActivity) {
            snapshotFlow { orbitDeg to studioDarkTheme }
                .collectLatest { (targetDeg, dark) ->
                    val themeChanged = dark != lastSentDark
                    val angleDelta = abs(shortestAngleDeltaDeg(targetDeg, lastSentOrbit))
                    if (!themeChanged && angleDelta < 0.25f) return@collectLatest
                    if (!themeChanged) {
                        val waitMs = ORBIT_COMMAND_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastSentAtMs)
                        if (waitMs > 0L) delay(waitMs)
                    }
                    lastSentOrbit = targetDeg
                    lastSentDark = dark
                    lastSentAtMs = SystemClock.elapsedRealtime()
                    GodotWorldBridge.enqueueGarageMode(
                        enabled = true,
                        orbitDeg = targetDeg,
                        darkTheme = dark,
                    )
                }
        }
    }

    val studioCd = stringResource(R.string.indoor_app_garage_studio_cd)
    val chromeBg = if (studioDarkTheme) Color(0xCC1B222E) else Color(0xE6F7F5F1)
    val chromeContent = if (studioDarkTheme) Color(0xFFF3F6FA) else Color(0xFF1A1C1E)
    val chromeBorder = if (studioDarkTheme) Color(0x33FFFFFF) else Color(0x1F000000)

    Box(modifier = modifier.fillMaxSize()) {
        // Interaktive 360°-Wischgeste ueber die gesamte Buehne (hinter den Knoepfen)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = studioCd }
                .pointerInput(density) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        autoRotate = false
                        orbitDeg = normalizeStudioAngleDeg(orbitDeg - (dragAmount / density) * DRAG_DEG_PER_DP)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            orbitDeg = DEFAULT_STUDIO_ORBIT_DEG
                            autoRotate = true
                        },
                    )
                },
        )

        // Blitzfreier Studio-Uebergang bis Frame 2 von Godot (oder Fallback ohne MainActivity)
        AnimatedVisibility(
            visible = mainActivity == null || !studioReady || studioFailed,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics { },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawGarageStageBackdrop(studioDarkTheme) },
                contentAlignment = Alignment.Center,
            ) {
                GarageStageFallbackCanvas(
                    avatar = currentAvatar,
                    darkTheme = studioDarkTheme,
                    description = "",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 96.dp),
                )
            }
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
                    .clickable(role = Role.Button) { studioDarkTheme = !studioDarkTheme }
                    .semantics { contentDescription = themeCd },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (studioDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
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
                    .clickable(role = Role.Button) {
                        orbitDeg = DEFAULT_STUDIO_ORBIT_DEG
                        autoRotate = true
                    }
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
                isLoading = mainActivity != null && !studioReady && !studioFailed,
                studioFailed = studioFailed,
                chromeBg = chromeBg,
                chromeContent = chromeContent,
                chromeBorder = chromeBorder,
            )

            StudioLiveCustomizerDock(
                avatar = currentAvatar,
                studioDarkTheme = studioDarkTheme,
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
                        .size(40.dp)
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
                                    .heightIn(min = 34.dp)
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
