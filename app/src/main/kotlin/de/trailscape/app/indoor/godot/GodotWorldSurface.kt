package de.trailscape.app.indoor.godot

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import de.trailscape.app.MainActivity
import org.godotengine.godot.GodotFragment

/**
 * Bettet das Godot-4-[GodotFragment] ueber eine [FragmentContainerView] direkt
 * in die Compose-Oberflaeche ein (hinter dem Zwift-HUD).
 *
 * Wenn keine [FragmentActivity] vorliegt (z. B. in Robolectric-Tests oder
 * Vorschauen), wird sauber eine dunkle Platzhalterflaeche gezeichnet, ohne
 * native Bibliotheken anzufassen.
 */
private const val GODOT_FRAGMENT_TAG = "trailscape_godot_singleton"
private const val GODOT_CONTAINER_ID = 0x54534744 // "TSGD"

@Composable
internal fun GodotWorldSurface(
    renderer: GodotWorldRenderer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    if (activity == null) {
        Box(modifier = modifier.fillMaxSize().background(Color(0xFF0E1726)))
        return
    }

    DisposableEffect(activity) {
        onDispose {
            runCatching {
                val fm = activity.supportFragmentManager
                val existing = fm.findFragmentByTag(GODOT_FRAGMENT_TAG)
                if (existing != null && !existing.isDetached && !fm.isStateSaved) {
                    // Detach statt Remove: haelt die native Godot-4-Engine im Prozess am Leben
                    // fuer spaetere Fahrten, ohne einen zweiten onInitNativeLayer-Absturz auszuloesen.
                    fm.beginTransaction().detach(existing).commitAllowingStateLoss()
                }
            }
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                id = GODOT_CONTAINER_ID
                post {
                    runCatching {
                        val fm = activity.supportFragmentManager
                        if (!fm.isStateSaved) {
                            val existing = fm.findFragmentByTag(GODOT_FRAGMENT_TAG) as? GodotFragment
                            val frag = if (existing != null) {
                                if (existing.isDetached) {
                                    fm.beginTransaction().attach(existing).commitAllowingStateLoss()
                                    fm.executePendingTransactions()
                                }
                                existing
                            } else {
                                GodotFragment().also { created ->
                                    fm.beginTransaction()
                                        .replace(GODOT_CONTAINER_ID, created, GODOT_FRAGMENT_TAG)
                                        .commitAllowingStateLoss()
                                    fm.executePendingTransactions()
                                }
                            }
                            (activity as? MainActivity)?.attachGodot(frag.godot)
                        }
                    }.onFailure { err ->
                        GodotWorldBridge.onFailure("INTERNAL", "Godot init failed: ${err.message ?: err.javaClass.simpleName}")
                    }
                }
            }
        },
    )
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var cur: Context? = this
    while (cur is ContextWrapper) {
        if (cur is FragmentActivity) return cur
        cur = cur.baseContext
    }
    return null
}
