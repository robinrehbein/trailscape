package de.trailscape.app.ui.indoor.garage

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import de.trailscape.app.indoor.render.GarageStageFallbackCanvas
import de.trailscape.core.garage.RiderAvatar

/**
 * # 2D-Vorschau der Garage
 *
 * Eine gezeichnete Seitenansicht von Fahrer und Rad auf dem Studio-Podest mit
 * Buehnenlichtverlauf und den Farben aller Zonen (`RiderLook.zoneColors`):
 * Trikot samt Muster, dunkle Seitenteile, Hose, Helm, Schuhe, Rahmen mit
 * Akzent, Lenkerband und Haut.
 */
@Composable
fun GaragePreview(
    avatar: RiderAvatar,
    description: String,
    modifier: Modifier = Modifier,
    darkTheme: Boolean? = null,
) {
    val isDark = darkTheme ?: (MaterialTheme.colorScheme.background.luminance() < 0.5f)
    GarageStageFallbackCanvas(
        avatar = avatar,
        darkTheme = isDark,
        description = description,
        modifier = modifier,
    )
}
