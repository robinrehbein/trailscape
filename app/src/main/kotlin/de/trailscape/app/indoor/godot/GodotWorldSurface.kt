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
@Composable
internal fun GodotWorldSurface(
    renderer: GodotWorldRenderer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val containerId = remember { View.generateViewId() }
    val fragmentTag = remember(containerId) { "trailscape_godot_$containerId" }

    if (activity == null) {
        Box(modifier = modifier.fillMaxSize().background(Color(0xFF0E1726)))
        return
    }

    DisposableEffect(activity, fragmentTag) {
        onDispose {
            runCatching {
                val fm = activity.supportFragmentManager
                val existing = fm.findFragmentByTag(fragmentTag)
                if (existing != null && !fm.isStateSaved) {
                    fm.beginTransaction().remove(existing).commitAllowingStateLoss()
                }
                (activity as? MainActivity)?.attachGodot(null)
            }
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                id = containerId
                post {
                    runCatching {
                        val fm = activity.supportFragmentManager
                        if (fm.findFragmentByTag(fragmentTag) == null && !fm.isStateSaved) {
                            val frag = GodotFragment()
                            fm.beginTransaction()
                                .replace(containerId, frag, fragmentTag)
                                .commitAllowingStateLoss()
                            fm.executePendingTransactions()
                            (activity as? MainActivity)?.attachGodot(frag.godot)
                        }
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
