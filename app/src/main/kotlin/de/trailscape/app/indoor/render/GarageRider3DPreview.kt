package de.trailscape.app.indoor.render

import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.trailscape.app.R
import de.trailscape.core.garage.RiderAvatar

/**
 * Erlaubt es Tests (oder einer Vorschau ohne GPU), die 3D-Garagenbuehne
 * sauber abzuschalten, sodass direkt der Studio-Platzhalter gezeichnet wird.
 */
val LocalGarage3DPreviewEnabled = compositionLocalOf { true }

/**
 * Interaktive 3D-Vorschau von Fahrer und Rad in der Garage (`rider.glb`).
 *
 * Waagerechtes Wischen dreht das Modell um 360°, Doppeltippen setzt die
 * Ansicht zurueck. Bis das erste gueltige 3D-Bild gezeichnet ist — sowie
 * falls Filament nicht verfuegbar ist — liegt ein ruhiger Studio-Verlauf
 * samt Statushinweis ueber der Flaeche.
 */
@Composable
fun GarageRider3DPreview(
    avatar: RiderAvatar,
    safeMode: Boolean,
    darkTheme: Boolean,
    description: String,
    modifier: Modifier = Modifier,
    onFallbackChanged: (Boolean) -> Unit = {},
    fallback: @Composable (Modifier) -> Unit = { fallbackModifier ->
        GarageStageStatusBackdrop(
            darkTheme = darkTheme,
            isLoading = false,
            message = stringResource(R.string.garage_preview_fallback_hint),
            modifier = fallbackModifier,
        )
    },
) {
    val semanticsModifier = if (description.isNotEmpty()) {
        Modifier.semantics { contentDescription = description }
    } else {
        Modifier
    }

    if (!LocalGarage3DPreviewEnabled.current) {
        LaunchedEffect(Unit) { onFallbackChanged(true) }
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .drawBehind { drawGarageStageBackdrop(darkTheme) }
                .then(semanticsModifier),
        ) {
            fallback(Modifier.fillMaxSize())
        }
        return
    }

    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val renderer = remember(context, safeMode) {
        GarageStageRenderer(context, safeMode).apply {
            setAvatar(avatar)
            setDarkTheme(darkTheme)
        }
    }

    DisposableEffect(renderer) {
        onDispose { renderer.destroy() }
    }

    DisposableEffect(lifecycleOwner, renderer) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> renderer.setPaused(false)
                Lifecycle.Event.ON_STOP -> renderer.setPaused(true)
                else -> Unit
            }
        }
        renderer.setPaused(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(renderer, avatar) {
        renderer.setAvatar(avatar)
    }
    LaunchedEffect(renderer, darkTheme) {
        renderer.setDarkTheme(darkTheme)
    }
    LaunchedEffect(renderer, renderer.failed) {
        onFallbackChanged(renderer.failed)
    }

    if (renderer.failed) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .drawBehind { drawGarageStageBackdrop(darkTheme) }
                .then(semanticsModifier),
        ) {
            fallback(Modifier.fillMaxSize())
        }
        return
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .drawBehind { drawGarageStageBackdrop(darkTheme) }
            .then(semanticsModifier)
            .pointerInput(renderer, density) {
                detectHorizontalDragGestures { _, dragAmount ->
                    renderer.onDrag(dragAmount / density)
                }
            }
            .pointerInput(renderer) {
                detectTapGestures(onDoubleTap = { renderer.resetCamera() })
            },
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also { tv -> renderer.attach(tv) }
            },
            onRelease = { tv -> renderer.detach(tv) },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = !renderer.firstFrameRendered,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics { },
        ) {
            GarageStageStatusBackdrop(
                darkTheme = darkTheme,
                isLoading = true,
                message = stringResource(R.string.indoor_app_garage_studio_loading),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Ruhige Studio-Ueberblendung ohne 2D-Radfahrerzeichnung fuer Lade- und
 * Ausfallzustaende der 3D-Garagenbuehne.
 */
@Composable
internal fun GarageStageStatusBackdrop(
    darkTheme: Boolean,
    isLoading: Boolean,
    message: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .drawBehind { drawGarageStageBackdrop(darkTheme) },
        contentAlignment = Alignment.Center,
    ) {
        GarageStageStatusContent(
            darkTheme = darkTheme,
            isLoading = isLoading,
            message = message,
        )
    }
}

@Composable
internal fun GarageStageStatusContent(
    darkTheme: Boolean,
    isLoading: Boolean,
    message: String?,
    modifier: Modifier = Modifier,
) {
    val pillBg = if (darkTheme) Color(0xCC1B222E) else Color(0xE6F7F5F1)
    val pillContent = if (darkTheme) Color(0xFFF3F6FA) else Color(0xFF1A1C1E)
    val pillBorder = if (darkTheme) Color(0x33FFFFFF) else Color(0x1F000000)

    if (message == null) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = modifier.size(34.dp),
                strokeWidth = 3.dp,
                color = pillContent,
            )
        } else {
            Icon(
                Icons.Outlined.ViewInAr,
                contentDescription = null,
                tint = pillContent.copy(alpha = 0.55f),
                modifier = modifier.size(44.dp),
            )
        }
    } else {
        Surface(
            color = pillBg,
            contentColor = pillContent,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, pillBorder),
            modifier = modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 340.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = pillContent,
                    )
                } else {
                    Icon(
                        Icons.Outlined.ViewInAr,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Start,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
