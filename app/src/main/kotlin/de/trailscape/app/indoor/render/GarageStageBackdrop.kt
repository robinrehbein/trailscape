package de.trailscape.app.indoor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.max

/**
 * Zeichnet den Studio-Hintergrundverlauf der Garage (helles Steinweiss oder
 * dunkles Schiefergrau mit weichem Lichtkegel), abgestimmt auf [GarageStageModel].
 */
internal fun DrawScope.drawGarageStageBackdrop(darkTheme: Boolean) {
    val palette = GarageStageModel.backdropPalette(darkTheme)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(palette.topArgb), Color(palette.bottomArgb)),
        ),
    )
    val radius = max(size.width, size.height) * 0.65f
    if (radius > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(palette.spotlightArgb).copy(alpha = if (darkTheme) 0.78f else 0.62f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.50f, size.height * 0.38f),
                radius = radius,
            ),
        )
    }
}
