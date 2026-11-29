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
    val mainActivity = remember(context) { context.findFragmentActivity() as? MainActivity }

    if (mainActivity == null) {
        Box(modifier = modifier.fillMaxSize().background(Color(0xFF0E1726)))
        return
    }

    DisposableEffect(mainActivity) {
        mainActivity.showGodotWorld()
        onDispose {
            mainActivity.hideGodotWorld()
        }
    }

    // Transparente Flaeche: die dauerhaft im Fenster eingehaengte Godot-4-SurfaceView
    // liegt direkt dahinter, sodass kein zweiter onDetachedFromWindow/GL-Reset passiert.
    Box(modifier = modifier.fillMaxSize())
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var cur: Context? = this
    while (cur is ContextWrapper) {
        if (cur is FragmentActivity) return cur
        cur = cur.baseContext
    }
    return null
}
