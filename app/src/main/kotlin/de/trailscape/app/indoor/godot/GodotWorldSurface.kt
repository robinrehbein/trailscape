package de.trailscape.app.indoor.godot

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import de.trailscape.app.MainActivity
import de.trailscape.app.R
import de.trailscape.app.ui.theme.LocalCockpitColors
import kotlinx.coroutines.delay

internal const val GODOT_WORLD_READY_TIMEOUT_MS = 8_000L
internal const val GODOT_LOADING_BACKDROP_TAG = "godot_loading_backdrop"

private val SplashBaseColor = Color(0xFF0F141C)

/**
 * Steuert die im [MainActivity]-Fenster liegende Godot-4-Ebene (`GodotFragment`)
 * hinter dem Compose-HUD und blendet den Engine-Start mit einem ruhigen
 * Lade-Hintergrund ueber, bis die erste 3D-Szene bereit ist.
 *
 * Wenn keine [MainActivity] vorliegt (z. B. in Robolectric-Tests oder
 * Vorschauen), wird sauber eine dunkle Platzhalterflaeche gezeichnet, ohne
 * native Bibliotheken anzufassen.
 */
@Composable
internal fun GodotWorldSurface(
    renderer: GodotWorldRenderer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mainActivity = remember(context) { context.findMainActivity() }

    var timedOut by remember(renderer) { mutableStateOf(false) }
    LaunchedEffect(renderer, renderer.worldReady, renderer.failure) {
        if (!renderer.worldReady && renderer.failure == null) {
            timedOut = false
            delay(GODOT_WORLD_READY_TIMEOUT_MS)
            timedOut = true
        } else {
            timedOut = false
        }
    }

    if (mainActivity != null) {
        DisposableEffect(mainActivity, renderer) {
            mainActivity.showGodotWorld(surfaceOwner = renderer)
            onDispose {
                mainActivity.hideGodotWorld(surfaceOwner = renderer)
            }
        }
    }

    val showLoadingBackdrop = !renderer.worldReady && renderer.failure == null && !timedOut

    // Transparente Flaeche bei echter MainActivity: die dauerhaft im Fenster eingehaengte
    // Godot-4-SurfaceView liegt direkt dahinter, sodass kein zweiter GL-Reset passiert.
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (mainActivity == null) {
                    Modifier.background(SplashBaseColor)
                } else {
                    Modifier
                },
            ),
    ) {
        GodotLoadingBackdrop(
            visible = showLoadingBackdrop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun GodotLoadingBackdrop(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val cockpit = LocalCockpitColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 150)),
        exit = fadeOut(animationSpec = tween(durationMillis = 420)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag(GODOT_LOADING_BACKDROP_TAG)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            SplashBaseColor,
                            cockpit.background,
                            SplashBaseColor,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp,
                    color = cockpit.action,
                    trackColor = cockpit.border,
                )
                Text(
                    text = stringResource(R.string.indoor_app_godot_loading),
                    style = MaterialTheme.typography.titleSmall,
                    color = cockpit.inkMuted,
                )
            }
        }
    }
}

internal fun Context.findMainActivity(): MainActivity? {
    var cur: Context? = this
    while (cur != null) {
        if (cur is MainActivity) return cur
        cur = (cur as? ContextWrapper)?.baseContext
    }
    return null
}
