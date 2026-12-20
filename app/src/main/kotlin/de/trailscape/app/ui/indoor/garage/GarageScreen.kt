package de.trailscape.app.ui.indoor.garage

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.indoor.godot.GarageGodotInlineViewport
import de.trailscape.app.indoor.godot.GarageGodotSessionEffect
import de.trailscape.app.indoor.godot.GarageGodotSessionState
import de.trailscape.app.indoor.godot.GarageGodotStageHost
import de.trailscape.app.indoor.godot.GodotWorldRenderer
import de.trailscape.app.indoor.godot.computeGarageCameraOffset
import de.trailscape.app.indoor.render.LocalGarage3DPreviewEnabled
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.Eyebrow
import de.trailscape.app.ui.components.LocalFloatingNavigationBarSpace
import de.trailscape.app.ui.components.ScreenHeader
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.indoor.MutedText
import de.trailscape.app.ui.theme.LocalWindowLayoutClass
import de.trailscape.app.ui.theme.ScreenPadding
import de.trailscape.app.ui.theme.TabletCardGap
import de.trailscape.app.ui.theme.TabletScreenPadding
import de.trailscape.app.ui.theme.WindowLayoutClass
import de.trailscape.app.ui.theme.useTwoPaneLayout
import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.FramePattern
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.GarageColor
import de.trailscape.core.garage.GaragePalettes
import de.trailscape.core.garage.GarageProgress
import de.trailscape.core.garage.GarageRequirement
import de.trailscape.core.garage.GarageSlot
import de.trailscape.core.garage.GarageUnlocks
import de.trailscape.core.garage.HelmetStyle
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.WheelStyle

/**
 * # Garage: Fahrer und Rad anpassen (docs/indoor/garage.md)
 *
 * Oben (bzw. auf Tablets quer links fest verankert) das nicht-scrollende
 * Live-3D-Fenster auf der Singleton-Godot-4-Ebene ([GarageGodotInlineViewport])
 * mit nahtlosem Wechsel ins Vollbild-3D-Studio ([GarageGodotStageHost]),
 * darunter bzw. rechts auf deckender Flaeche die Kategorien fuer Raeder, Helme,
 * Kits, Laufraeder, Zubehoer und eigene Farben aus kuratierten Paletten
 * ([GaragePalettes]). Rein kosmetisch.
 *
 * Zustandslos: jede Wahl geht als neuer [RiderAvatar] an [onChange].
 * [progress] kommt spaeter aus den Erfolgen; `null` heisst „alles frei"
 * ([GarageUnlocks]). Gesperrtes zeigt seine Bedingung, nicht nur ein Schloss.
 */
@Composable
fun GarageScreen(
    avatar: RiderAvatar,
    onChange: (RiderAvatar) -> Unit,
    onBack: () -> Unit,
    progress: GarageProgress? = null,
    safeMode: Boolean = false,
    realisticBikePhysics: Boolean = true,
    onRealisticBikePhysicsChange: ((Boolean) -> Unit)? = null,
    dropsBalance: Long? = null,
    onOpenShop: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val layoutClass = LocalWindowLayoutClass.current
    val twoPane = useTwoPaneLayout(layoutClass)
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val godotEnabled = remember(context) { GodotWorldRenderer.isEnabled(context) }
    val godotPreviewAllowed = LocalGarage3DPreviewEnabled.current && godotEnabled
    var godotStudioOpen by rememberSaveable { mutableStateOf(false) }
    val compactScrollState = rememberScrollState()
    val twoPaneScrollState = rememberScrollState()

    val session = remember {
        GarageGodotSessionState(
            initialDarkTheme = darkTheme,
            initialOffsetX = if (twoPane) -0.24f else 0f,
            initialOffsetY = if (twoPane) 0f else 0.25f,
        )
    }
    LaunchedEffect(darkTheme) {
        session.studioDarkTheme = darkTheme
    }

    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var stageBoundsInRoot by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(godotStudioOpen, twoPane, rootSize, stageBoundsInRoot) {
        if (godotStudioOpen) {
            stageBoundsInRoot = Rect.Zero
            session.offsetX = 0f
            session.offsetY = 0f
        } else if (rootSize.width > 0 && rootSize.height > 0 && !stageBoundsInRoot.isEmpty) {
            val (ox, oy) = computeGarageCameraOffset(rootSize = rootSize, stageBoundsInRoot = stageBoundsInRoot)
            session.offsetX = ox
            session.offsetY = oy
        } else {
            session.offsetX = if (twoPane) -0.24f else 0f
            session.offsetY = if (twoPane) 0f else 0.25f
        }
    }

    if (godotPreviewAllowed) {
        GarageGodotSessionEffect(session = session, avatar = avatar)
    }

    if (godotStudioOpen && godotPreviewAllowed) {
        GarageGodotStageHost(
            avatar = avatar,
            darkTheme = darkTheme,
            onClose = { godotStudioOpen = false },
            onAvatarChange = onChange,
            session = session,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val previewCd = stringResource(R.string.garage_preview_cd)
    val showStudioExpandButton = godotPreviewAllowed && !session.studioFailed
    val headerActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (dropsBalance != null && onOpenShop != null) {
            val isDark = MaterialTheme.colorScheme.surface.red * 0.299f +
                MaterialTheme.colorScheme.surface.green * 0.587f +
                MaterialTheme.colorScheme.surface.blue * 0.114f < 0.5f
            val chipInk = if (isDark) Color(0xFF38BDF8) else Color(0xFF075985)
            val shopLabel = stringResource(R.string.indoor_app_garage_shop_chip, dropsBalance)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF0EA5E9).copy(alpha = 0.16f),
                border = BorderStroke(1.dp, Color(0xFF0EA5E9).copy(alpha = 0.50f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClickLabel = shopLabel, onClick = onOpenShop),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = shopLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = chipInk,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    if (twoPane) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rootSize = it },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = TabletScreenPadding)
                    .padding(bottom = 8.dp),
            ) {
                ScreenHeader(
                    title = stringResource(R.string.garage_title),
                    backLabel = stringResource(R.string.indoor_app_action_back),
                    onBack = onBack,
                    actions = headerActions,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                GarageGodotInlineViewport(
                    session = session,
                    godotPreviewAllowed = godotPreviewAllowed,
                    showStudioExpandButton = showStudioExpandButton,
                    description = previewCd,
                    onToggleStudioTheme = { session.studioDarkTheme = !session.studioDarkTheme },
                    onOpenGodotStudio = { godotStudioOpen = true },
                    stageInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start).asPaddingValues(),
                    onStageBoundsChanged = { stageBoundsInRoot = it },
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                    bottomOverlay = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom),
                                )
                                .padding(horizontal = TabletScreenPadding, vertical = 12.dp),
                        ) {
                            BikeSpecsStrip(
                                avatar = avatar,
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                realisticBikePhysics = realisticBikePhysics,
                                onRealisticBikePhysicsChange = onRealisticBikePhysicsChange,
                            )
                        }
                    },
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                )
                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                        .verticalScroll(twoPaneScrollState)
                        .padding(start = TabletCardGap, end = TabletScreenPadding, top = 12.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (safeMode) MutedText(stringResource(R.string.garage_safe_mode_hint))
                    GarageOptionsContent(
                        avatar = avatar,
                        onChange = onChange,
                        progress = progress,
                    )
                }
            }
        }
    } else {
        val horizontalPad = if (layoutClass == WindowLayoutClass.Compact) ScreenPadding else TabletScreenPadding
        val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomSpace = maxOf(LocalFloatingNavigationBarSpace.current, systemBottom)
        val screenHeightDp = LocalConfiguration.current.screenHeightDp
        val compactViewportHeight = when {
            layoutClass == WindowLayoutClass.Medium && screenHeightDp >= 700 -> 340.dp
            screenHeightDp < 560 -> 210.dp
            else -> 270.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rootSize = it },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = horizontalPad, top = horizontalPad, end = horizontalPad),
            ) {
                ScreenHeader(
                    title = stringResource(R.string.garage_title),
                    backLabel = stringResource(R.string.indoor_app_action_back),
                    onBack = onBack,
                    actions = headerActions,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            GarageGodotInlineViewport(
                session = session,
                godotPreviewAllowed = godotPreviewAllowed,
                showStudioExpandButton = showStudioExpandButton,
                description = previewCd,
                onToggleStudioTheme = { session.studioDarkTheme = !session.studioDarkTheme },
                onOpenGodotStudio = { godotStudioOpen = true },
                stageInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues(),
                onStageBoundsChanged = { stageBoundsInRoot = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(compactViewportHeight),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .verticalScroll(compactScrollState)
                    .padding(horizontal = horizontalPad, vertical = 12.dp)
                    .padding(bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BikeSpecsStrip(
                    avatar = avatar,
                    realisticBikePhysics = realisticBikePhysics,
                    onRealisticBikePhysicsChange = onRealisticBikePhysicsChange,
                )
                if (safeMode) MutedText(stringResource(R.string.garage_safe_mode_hint))
                GarageOptionsContent(
                    avatar = avatar,
                    onChange = onChange,
                    progress = progress,
                )
            }
        }
    }
    }
}

@Composable
private fun ColumnScope.GarageOptionsContent(
    avatar: RiderAvatar,
    onChange: (RiderAvatar) -> Unit,
    progress: GarageProgress?,
) {
    var customColorsExpanded by rememberSaveable { mutableStateOf(true) }

    Eyebrow(stringResource(R.string.indoor_app_garage_section_bikes))
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        items(GarageCatalog.BIKES, key = { it.id }) { bike ->
            BikeModelCard(
                bike = bike,
                selected = avatar.bikeModelId == bike.id,
                onClick = { onChange(GarageCatalog.applyBike(avatar, bike)) },
            )
        }
    }

    Eyebrow(stringResource(R.string.indoor_app_garage_section_helmets))
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        items(GarageCatalog.HELMETS, key = { it.id }) { helmet ->
            HelmetModelCard(
                helmet = helmet,
                selected = avatar.helmetModelId == helmet.id,
                onClick = { onChange(GarageCatalog.applyHelmet(avatar, helmet)) },
            )
        }
    }

    Eyebrow(stringResource(R.string.indoor_app_garage_section_jerseys))
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        items(GarageCatalog.JERSEYS, key = { it.id }) { kit ->
            JerseyModelCard(
                kit = kit,
                selected = avatar.jerseyModelId == kit.id,
                onClick = { onChange(GarageCatalog.applyJersey(avatar, kit)) },
            )
        }
    }

    Eyebrow(stringResource(R.string.indoor_app_garage_section_wheels))
    GarageCard {
        FlowRow(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (wheel in GarageCatalog.WHEELS) {
                val selected = avatar.wheelStyle == wheel.style
                FilterChip(
                    selected = selected,
                    onClick = { onChange(GarageCatalog.applyWheelStyle(avatar, wheel.style)) },
                    label = { Text(stringResource(wheelStyleName(wheel.style))) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
            }
        }
    }

    Eyebrow(stringResource(R.string.indoor_app_garage_section_accessories))
    GarageCard {
        FlowRow(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (acc in BikeAccessory.entries) {
                val selected = acc in avatar.accessories
                FilterChip(
                    selected = selected,
                    onClick = { onChange(GarageCatalog.toggleAccessory(avatar, acc)) },
                    label = { Text(stringResource(accessoryName(acc))) },
                    leadingIcon = {
                        Icon(
                            if (selected) Icons.Filled.Check else accessoryIcon(acc),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }
        }
    }

    val toggleCd = stringResource(R.string.indoor_app_garage_colors_toggle_cd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { customColorsExpanded = !customColorsExpanded }
            .semantics { contentDescription = toggleCd }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Eyebrow(stringResource(R.string.indoor_app_garage_section_custom_colors))
        Icon(
            if (customColorsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }

    if (customColorsExpanded) {
        Eyebrow(stringResource(R.string.garage_section_rider))
        GarageCard {
            SkinRow(selected = avatar.skin, onSelect = { onChange(avatar.copy(skin = it)) })
            Divider()
            ColorRow(R.string.garage_slot_helmet, GarageSlot.HELMET, avatar.helmet, progress) { onChange(avatar.copy(helmet = it)) }
        }

        Eyebrow(stringResource(R.string.garage_section_kit))
        GarageCard {
            ColorRow(R.string.garage_slot_jersey, GarageSlot.JERSEY, avatar.jersey, progress) { onChange(avatar.copy(jersey = it)) }
            Divider()
            PatternRow(selected = avatar.pattern, progress = progress, onSelect = { onChange(avatar.copy(pattern = it)) })
            if (avatar.pattern != JerseyPattern.SOLID) {
                Divider()
                ColorRow(R.string.garage_slot_jersey_accent, GarageSlot.JERSEY_ACCENT, avatar.jerseyAccent, progress) {
                    onChange(avatar.copy(jerseyAccent = it))
                }
            }
            Divider()
            ColorRow(R.string.garage_slot_bibs, GarageSlot.BIBS, avatar.bibs, progress) { onChange(avatar.copy(bibs = it)) }
            Divider()
            ColorRow(R.string.garage_slot_shoes, GarageSlot.SHOES, avatar.shoes, progress) { onChange(avatar.copy(shoes = it)) }
        }

        Eyebrow(stringResource(R.string.garage_section_bike))
        GarageCard {
            FramePatternRow(selected = avatar.framePattern, onSelect = { onChange(avatar.copy(framePattern = it)) })
            Divider()
            ColorRow(R.string.garage_slot_frame, GarageSlot.FRAME, avatar.frame, progress) { onChange(avatar.copy(frame = it)) }
            Divider()
            ColorRow(R.string.garage_slot_frame_accent, GarageSlot.FRAME_ACCENT, avatar.frameAccent, progress) {
                onChange(avatar.copy(frameAccent = it))
            }
            Divider()
            ColorRow(R.string.garage_slot_bar_tape, GarageSlot.BAR_TAPE, avatar.barTape, progress) { onChange(avatar.copy(barTape = it)) }
        }
    }

    MutedText(stringResource(R.string.garage_cosmetic_note))
    TrailscapeSecondaryButton(
        onClick = { onChange(RiderAvatar.DEFAULT) },
        enabled = avatar != RiderAvatar.DEFAULT,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.garage_reset_action)) }
}

@Composable
private fun BikeModelCard(
    bike: GarageCatalog.BikeSpec,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(178.dp)
            .heightIn(min = 148.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BikeLiverySwatchBar(bike = bike, modifier = Modifier.weight(1f).height(18.dp))
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
            Text(
                text = bike.brand,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${bike.model} · ${bike.edition}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(
                        text = stringResource(disciplineName(bike.discipline)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = stringResource(
                        R.string.indoor_app_garage_specs_weight_kg,
                        LocalAppFormats.current.decimal(bike.weightKg, 1),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BikeSpecsStrip(
    avatar: RiderAvatar,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    realisticBikePhysics: Boolean = true,
    onRealisticBikePhysicsChange: ((Boolean) -> Unit)? = null,
) {
    val formats = LocalAppFormats.current
    val specs = remember(avatar) { GarageCatalog.effectiveSpecs(avatar) }
    val weightText = stringResource(
        R.string.indoor_app_garage_specs_weight_kg,
        formats.decimal(specs.weightKg, 1),
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = selectedBikeDisplayName(avatar),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = weightText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SpecMiniBar(
                    label = stringResource(R.string.indoor_app_garage_specs_aero),
                    rating = specs.aeroRating,
                    modifier = Modifier.weight(1f),
                )
                SpecMiniBar(
                    label = stringResource(R.string.indoor_app_garage_specs_weight),
                    rating = specs.weightRating,
                    modifier = Modifier.weight(1f),
                )
                SpecMiniBar(
                    label = stringResource(R.string.indoor_app_garage_specs_gravel),
                    rating = specs.gravelRating,
                    modifier = Modifier.weight(1f),
                )
            }
            if (onRealisticBikePhysicsChange != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = realisticBikePhysics,
                            role = Role.Switch,
                            onValueChange = onRealisticBikePhysicsChange,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.indoor_app_physics_toggle_short),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Switch(
                        checked = realisticBikePhysics,
                        onCheckedChange = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpecMiniBar(
    label: String,
    rating: Int,
    modifier: Modifier = Modifier,
) {
    val cd = stringResource(R.string.indoor_app_garage_specs_rating_cd, label, rating)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = cd },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$rating/5",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((rating.coerceIn(1, 5)) / 5f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
internal fun selectedBikeDisplayName(avatar: RiderAvatar): String =
    remember(avatar.bikeModelId) { GarageCatalog.findBike(avatar.bikeModelId) }?.fullDisplayName
        ?: stringResource(R.string.indoor_app_garage_studio_default_bike)

@Composable
internal fun BikeLiverySwatchBar(bike: GarageCatalog.BikeSpec, modifier: Modifier = Modifier) {
    val base = swatchColor(bike.frameHex)
    val accent = swatchColor(bike.frameAccentHex)
    val tertiary = swatchColor(bike.tertiaryHex)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)),
    ) {
        when (bike.framePattern) {
            FramePattern.TERRA_CAMO -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(0.35f).fillMaxHeight().background(base))
                    Box(modifier = Modifier.weight(0.22f).fillMaxHeight().background(Color(0xFFC7B287)))
                    Box(modifier = Modifier.weight(0.25f).fillMaxHeight().background(tertiary))
                    Box(modifier = Modifier.weight(0.18f).fillMaxHeight().background(accent))
                }
            }
            FramePattern.TWO_TONE_FADE -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.horizontalGradient(listOf(base, accent))),
                )
            }
            FramePattern.RACING_STRIPES, FramePattern.CARBON_WEAVE -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(0.62f).fillMaxHeight().background(base))
                    Box(modifier = Modifier.weight(0.22f).fillMaxHeight().background(accent))
                    Box(modifier = Modifier.weight(0.16f).fillMaxHeight().background(base))
                }
            }
            FramePattern.SOLID -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(0.75f).fillMaxHeight().background(base))
                    Box(modifier = Modifier.weight(0.25f).fillMaxHeight().background(accent))
                }
            }
        }
    }
}

@Composable
private fun HelmetModelCard(
    helmet: GarageCatalog.HelmetSpec,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(160.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .background(swatchColor(helmet.defaultColorHex)),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = stringResource(helmetStyleName(helmet.style)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = helmet.brand,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = helmet.model,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun JerseyModelCard(
    kit: GarageCatalog.JerseySpec,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(172.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                JerseyLiverySwatchBar(kit = kit, modifier = Modifier.weight(1f).height(16.dp))
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = kit.brand,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${kit.model} · ${stringResource(patternName(kit.pattern))}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun JerseyLiverySwatchBar(kit: GarageCatalog.JerseySpec, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)),
    ) {
        Box(modifier = Modifier.weight(0.50f).fillMaxHeight().background(swatchColor(kit.baseHex)))
        Box(modifier = Modifier.weight(0.28f).fillMaxHeight().background(swatchColor(kit.accentHex)))
        Box(modifier = Modifier.weight(0.22f).fillMaxHeight().background(swatchColor(kit.tertiaryHex)))
    }
}

@Composable
private fun FramePatternRow(selected: FramePattern, onSelect: (FramePattern) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RowTitle(stringResource(R.string.indoor_app_garage_slot_frame_pattern))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (fp in FramePattern.entries) {
                val isSelected = fp == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(fp) },
                    label = { Text(stringResource(framePatternName(fp))) },
                    leadingIcon = if (isSelected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun GarageCard(content: @Composable () -> Unit) {
    AtlasCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun Divider() = HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

@Composable
private fun RowTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleSmall)
}

/** Hauttoene: ohne Namen und ohne Sperre (sie sind keine Freischaltung). */
@Composable
private fun SkinRow(selected: Int, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RowTitle(stringResource(R.string.garage_slot_skin))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GaragePalettes.SKIN.forEachIndexed { i, srgb ->
                Swatch(
                    color = swatchColor(srgb),
                    name = stringResource(R.string.garage_skin_tone_cd, i + 1),
                    selected = i == selected,
                    lockedHint = null,
                    onClick = { onSelect(i) },
                )
            }
        }
    }
}

@Composable
private fun ColorRow(@StringRes title: Int, slot: GarageSlot, selected: Int, progress: GarageProgress?, onSelect: (Int) -> Unit) {
    val palette = GaragePalettes.forSlot(slot)
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RowTitle(stringResource(title))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Eine gespeicherte Farbe ausserhalb der Palette (etwa aus einer neueren Version) bleibt sichtbar gewaehlt.
            if (palette.none { it.srgb == selected }) {
                Swatch(
                    color = swatchColor(selected),
                    name = stringResource(R.string.garage_color_other, RiderAvatar.hex(selected)),
                    selected = true,
                    lockedHint = null,
                    onClick = {},
                )
            }
            for (c in palette) {
                val unlocked = GarageUnlocks.isUnlocked(c, progress)
                Swatch(
                    color = swatchColor(c.srgb),
                    name = stringResource(colorName(c)),
                    selected = c.srgb == selected,
                    lockedHint = if (unlocked) null else requirementText(GarageUnlocks.color(c)),
                    onClick = { onSelect(c.srgb) },
                )
            }
        }
    }
}

@Composable
private fun PatternRow(selected: JerseyPattern, progress: GarageProgress?, onSelect: (JerseyPattern) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RowTitle(stringResource(R.string.garage_slot_pattern))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in JerseyPattern.entries) {
                val unlocked = GarageUnlocks.isUnlocked(p, progress)
                val name = stringResource(patternName(p))
                val hint = if (unlocked) null else requirementText(GarageUnlocks.pattern(p))
                FilterChip(
                    selected = p == selected,
                    onClick = { onSelect(p) },
                    enabled = unlocked,
                    label = { Text(if (hint == null) name else "$name · $hint") },
                    leadingIcon = if (p == selected || hint != null) {
                        {
                            Icon(
                                if (p == selected) Icons.Filled.Check else Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** Ein Farbfeld (48 dp Tippflaeche), ausgewaehlt mit Haken, gesperrt mit Schloss und Bedingung im Vorlesetext. */
@Composable
private fun Swatch(color: Color, name: String, selected: Boolean, lockedHint: String?, onClick: () -> Unit) {
    val locked = lockedHint != null
    val description = when {
        locked -> stringResource(R.string.garage_option_locked_cd, name, lockedHint)
        selected -> stringResource(R.string.garage_option_selected_cd, name)
        else -> name
    }
    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val mark = if (color.luminance() > 0.5f) Color(0xFF1D1D20) else Color.White
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, enabled = !locked, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .alpha(if (locked) 0.45f else 1f)
                .border(BorderStroke(if (selected) 3.dp else 1.dp, ring), CircleShape)
                .padding(if (selected) 5.dp else 2.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            when {
                locked -> Icon(Icons.Filled.Lock, contentDescription = null, tint = mark, modifier = Modifier.size(16.dp))
                selected -> Icon(Icons.Filled.Check, contentDescription = null, tint = mark, modifier = Modifier.size(18.dp))
            }
        }
    }
}

internal fun swatchColor(srgb: Int): Color = Color(0xFF000000.toInt() or (srgb and 0xFFFFFF))

@Composable
private fun requirementText(req: GarageRequirement): String? = when (req) {
    GarageRequirement.Free -> null
    is GarageRequirement.Level -> stringResource(R.string.garage_locked_level, req.level)
    is GarageRequirement.Badge -> stringResource(R.string.garage_locked_badge, req.number)
}

@StringRes
internal fun patternName(p: JerseyPattern): Int = when (p) {
    JerseyPattern.SOLID -> R.string.garage_pattern_solid
    JerseyPattern.BAND -> R.string.garage_pattern_band
    JerseyPattern.SPLIT -> R.string.garage_pattern_split
    JerseyPattern.FADE -> R.string.garage_pattern_fade
    JerseyPattern.STRIPES -> R.string.garage_pattern_stripes
    JerseyPattern.PRO_STRIPE -> R.string.indoor_app_garage_pattern_pro_stripe
    JerseyPattern.DIAGONAL_BLOCK -> R.string.indoor_app_garage_pattern_diagonal_block
    JerseyPattern.TERRA_CAMO -> R.string.indoor_app_garage_pattern_terra_camo
    JerseyPattern.HI_VIS_REFLEX -> R.string.indoor_app_garage_pattern_hi_vis_reflex
}

@StringRes
private fun framePatternName(fp: FramePattern): Int = when (fp) {
    FramePattern.SOLID -> R.string.indoor_app_garage_frame_pattern_solid
    FramePattern.TERRA_CAMO -> R.string.indoor_app_garage_frame_pattern_terra_camo
    FramePattern.RACING_STRIPES -> R.string.indoor_app_garage_frame_pattern_racing_stripes
    FramePattern.TWO_TONE_FADE -> R.string.indoor_app_garage_frame_pattern_two_tone_fade
    FramePattern.CARBON_WEAVE -> R.string.indoor_app_garage_frame_pattern_carbon_weave
}

@StringRes
private fun disciplineName(d: GarageCatalog.BikeDiscipline): Int = when (d) {
    GarageCatalog.BikeDiscipline.GRAVEL_RACE -> R.string.indoor_app_garage_discipline_gravel_race
    GarageCatalog.BikeDiscipline.AERO_ROAD -> R.string.indoor_app_garage_discipline_aero_road
    GarageCatalog.BikeDiscipline.ROAD_RACE -> R.string.indoor_app_garage_discipline_road_race
    GarageCatalog.BikeDiscipline.GRAVEL -> R.string.indoor_app_garage_discipline_gravel
    GarageCatalog.BikeDiscipline.PRO_ROAD -> R.string.indoor_app_garage_discipline_pro_road
    GarageCatalog.BikeDiscipline.AERO_SPEED -> R.string.indoor_app_garage_discipline_aero_speed
    GarageCatalog.BikeDiscipline.ADVENTURE_GRAVEL -> R.string.indoor_app_garage_discipline_adventure_gravel
    GarageCatalog.BikeDiscipline.TRAIL_GRAVEL -> R.string.indoor_app_garage_discipline_trail_gravel
}

@StringRes
internal fun helmetStyleName(s: HelmetStyle): Int = when (s) {
    HelmetStyle.ROAD -> R.string.indoor_app_garage_helmet_style_road
    HelmetStyle.AERO -> R.string.indoor_app_garage_helmet_style_aero
    HelmetStyle.TRAIL_VISOR -> R.string.indoor_app_garage_helmet_style_trail_visor
}

@StringRes
internal fun wheelStyleName(w: WheelStyle): Int = when (w) {
    WheelStyle.ROAD_35 -> R.string.indoor_app_garage_wheel_road_35
    WheelStyle.AERO_CARBON_60 -> R.string.indoor_app_garage_wheel_aero_carbon_60
    WheelStyle.GRAVEL_TANWALL -> R.string.indoor_app_garage_wheel_gravel_tanwall
    WheelStyle.TRAIL_KNOBBY -> R.string.indoor_app_garage_wheel_trail_knobby
}

@StringRes
internal fun accessoryName(a: BikeAccessory): Int = when (a) {
    BikeAccessory.FRAME_BAG -> R.string.indoor_app_garage_acc_frame_bag
    BikeAccessory.SADDLE_BAG -> R.string.indoor_app_garage_acc_saddle_bag
    BikeAccessory.DUAL_BOTTLES -> R.string.indoor_app_garage_acc_dual_bottles
    BikeAccessory.AERO_BARS -> R.string.indoor_app_garage_acc_aero_bars
    BikeAccessory.RADAR_LIGHT -> R.string.indoor_app_garage_acc_radar_light
    BikeAccessory.MUDGUARDS -> R.string.indoor_app_garage_acc_mudguards
}

internal fun accessoryIcon(a: BikeAccessory): ImageVector = when (a) {
    BikeAccessory.FRAME_BAG -> Icons.Filled.Layers
    BikeAccessory.SADDLE_BAG -> Icons.Filled.FolderZip
    BikeAccessory.DUAL_BOTTLES -> Icons.Filled.WaterDrop
    BikeAccessory.AERO_BARS -> Icons.Filled.Air
    BikeAccessory.RADAR_LIGHT -> Icons.Outlined.LightMode
    BikeAccessory.MUDGUARDS -> Icons.Filled.Build
}

@StringRes
internal fun colorName(c: GarageColor): Int = when (c.id) {
    "red" -> R.string.garage_color_red
    "orange" -> R.string.garage_color_orange
    "yellow" -> R.string.garage_color_yellow
    "lime" -> R.string.garage_color_lime
    "green" -> R.string.garage_color_green
    "teal" -> R.string.garage_color_teal
    "sky" -> R.string.garage_color_sky
    "blue" -> R.string.garage_color_blue
    "navy" -> R.string.garage_color_navy
    "purple" -> R.string.garage_color_purple
    "pink" -> R.string.garage_color_pink
    "white" -> R.string.garage_color_white
    "silver" -> R.string.garage_color_silver
    "grey" -> R.string.garage_color_grey
    "anthracite" -> R.string.garage_color_anthracite
    "black" -> R.string.garage_color_black
    "olive" -> R.string.garage_color_olive
    "brown" -> R.string.garage_color_brown
    "cork" -> R.string.garage_color_cork
    "gold" -> R.string.garage_color_gold
    "copper" -> R.string.garage_color_copper
    else -> R.string.garage_color_unnamed
}
