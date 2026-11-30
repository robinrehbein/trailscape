package de.trailscape.app.indoor.render

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Erlaubt es Tests (oder einer Vorschau ohne GPU), die 3D-Garagenbuehne
 * sauber abzuschalten, sodass direkt der Studio-Platzhalter gezeichnet wird.
 */
val LocalGarage3DPreviewEnabled = compositionLocalOf { true }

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
