package de.trailscape.app.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.core.SurfaceBand
import de.trailscape.core.SurfaceClass
import de.trailscape.core.TrackPoint
import de.trailscape.core.detectPlannedClimbs
import de.trailscape.core.haversineM
import de.trailscape.core.indoor.climb.ClimbCategory
import de.trailscape.core.localGradePctAt
import de.trailscape.core.surfaceAtFraction
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hoehenprofil einer Tour oder einer geplanten Route.
 *
 * ## Kein Port, sondern neu
 * Die Flutter-App hatte auf dem Karten-Screen **kein** Hoehenprofil — sie zeigte
 * nur die Zahl „Hm ↑" in der Statistik-Karte. Diese Darstellung ist also neu
 * und haelt sich an das, was die uebrigen Kennzahlen schon liefern: Distanz auf
 * der X-Achse, Hoehe auf der Y-Achse, dieselben Farben wie die Linie auf der
 * Karte.
 *
 * ## Interaktion
 * Tippen oder Ziehen setzt den Ablesepunkt; die Werte stehen als Text ueber dem
 * Diagramm, und der Punkt wird ueber [onHover] nach oben gereicht — der
 * Karten-Screen setzt dort einen Marker auf die Karte, sodass sich Profil und
 * Karte gegenseitig erklaeren. Loslassen loescht den Punkt wieder.
 *
 * ## Aufloesung
 * Eine lange Tour hat schnell zehntausende Punkte; gezeichnet werden hoechstens
 * [MAX_SAMPLES] Stuetzstellen (gleichmaessig ueber die Punktliste verteilt).
 * Das kostet bei jeder Auswahl einmalig O(n) und danach nichts mehr.
 */
@Composable
internal fun ElevationProfile(
    points: List<TrackPoint>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    onHover: (TrackPoint?) -> Unit = {},
    surfaceBands: List<SurfaceBand> = emptyList(),
) {
    val samples = remember(points) { buildElevationSamples(points) }
    var hoverIndex by remember(samples) { mutableIntStateOf(-1) }

    LaunchedEffect(samples, hoverIndex) {
        onHover(samples.getOrNull(hoverIndex)?.point)
    }

    if (samples.size < 2) {
        Text(
            text = stringResource(R.string.map_elevation_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }

    val formats = LocalAppFormats.current
    val minEle = samples.minOf { it.eleM }
    val maxEle = samples.maxOf { it.eleM }
    val totalKm = samples.last().distanceKm
    val span = max(maxEle - minEle, 1.0)
    val hovered = samples.getOrNull(hoverIndex)

    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    // Der Ring um den Ablesepunkt liegt auf der Karte des Panels, nicht auf den
    // Kacheln — deshalb dieselbe Flaeche wie ihr Panel (`surfaceContainerLow`),
    // damit er auch im Dunkelmodus nicht als greller Fleck wirkt.
    val markerRingColor = MaterialTheme.colorScheme.surfaceContainerLow

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.map_elevation_title),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            val hoverSurfaceText = if (hovered != null && hoverIndex >= 0 && surfaceBands.isNotEmpty() && samples.size >= 2) {
                val frac = hoverIndex.toFloat() / (samples.size - 1).toFloat()
                when (surfaceAtFraction(surfaceBands, frac)) {
                    SurfaceClass.PAVED -> stringResource(R.string.map_elevation_surface_paved)
                    SurfaceClass.UNPAVED -> stringResource(R.string.map_elevation_surface_unpaved)
                    SurfaceClass.UNKNOWN, null -> null
                }
            } else {
                null
            }
            Text(
                text = if (hovered != null) {
                    val gradeStr = hovered.gradePct?.roundToInt()?.let { g ->
                        if (g >= 0) "+$g %" else "$g %"
                    }
                    listOfNotNull(
                        stringResource(R.string.common_value_km, formats.km(hovered.distanceKm)),
                        "${hovered.eleM.roundToInt()} m",
                        gradeStr,
                        hoverSurfaceText,
                    ).joinToString(" · ")
                } else {
                    "${minEle.roundToInt()}–${maxEle.roundToInt()} m"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .padding(top = 4.dp)
                .pointerInput(samples) {
                    detectTapGestures(
                        onPress = { offset ->
                            hoverIndex = indexFor(offset.x, size.width, samples.size)
                            tryAwaitRelease()
                            hoverIndex = -1
                        },
                    )
                }
                .pointerInput(samples) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            hoverIndex = indexFor(offset.x, size.width, samples.size)
                        },
                        onDragEnd = { hoverIndex = -1 },
                        onDragCancel = { hoverIndex = -1 },
                    ) { change, _ ->
                        hoverIndex = indexFor(change.position.x, size.width, samples.size)
                    }
                },
        ) {
            val width = size.width
            val height = size.height
            if (width <= 0f || height <= 0f) return@Canvas

            fun xOf(index: Int): Float =
                if (samples.size < 2) 0f else width * index / (samples.size - 1).toFloat()

            fun yOf(ele: Double): Float =
                (height - ((ele - minEle) / span).toFloat() * height).coerceIn(0f, height)

            // Grundlinie und Mittellinie als leise Orientierung.
            drawLine(gridColor, Offset(0f, height), Offset(width, height), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, height / 2), Offset(width, height / 2), strokeWidth = 1f)

            val area = Path().apply {
                moveTo(0f, height)
                samples.forEachIndexed { index, sample -> lineTo(xOf(index), yOf(sample.eleM)) }
                lineTo(width, height)
                close()
            }
            drawPath(area, color = lineColor.copy(alpha = 0.18f))

            val line = Path().apply {
                samples.forEachIndexed { index, sample ->
                    val x = xOf(index)
                    val y = yOf(sample.eleM)
                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            drawPath(line, color = lineColor, style = Stroke(width = 2.5f))

            if (surfaceBands.isNotEmpty()) {
                val bandH = 4.dp.toPx().coerceAtMost(height * 0.16f)
                val bandTop = height - bandH
                for (band in surfaceBands) {
                    val startX = (band.startFraction.coerceIn(0f, 1f) * width)
                    val endX = (band.endFraction.coerceIn(0f, 1f) * width)
                    val bandWidth = (endX - startX).coerceAtLeast(1f)
                    val color = when (band.surfaceClass) {
                        SurfaceClass.PAVED -> labelColor.copy(alpha = 0.72f)
                        SurfaceClass.UNPAVED -> Color(0xFFD97706)
                        SurfaceClass.UNKNOWN -> gridColor
                    }
                    drawRect(
                        color = color,
                        topLeft = Offset(startX, bandTop),
                        size = Size(bandWidth, bandH),
                    )
                }
            }

            if (hovered != null && hoverIndex >= 0) {
                val x = xOf(hoverIndex)
                val y = yOf(hovered.eleM)
                drawLine(lineColor, Offset(x, 0f), Offset(x, height), strokeWidth = 1.5f)
                drawCircle(markerRingColor, radius = 5.5f, center = Offset(x, y))
                drawCircle(lineColor, radius = 4f, center = Offset(x, y))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.common_value_km, "0"),
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
            Text(
                text = stringResource(R.string.common_value_km, formats.km(totalKm)),
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
        }
    }
}

/** Kompakte Anstiegsvorschau fuer geplante oder generierte Routen. */
@Composable
internal fun RouteClimbsSummary(
    points: List<TrackPoint>,
    modifier: Modifier = Modifier,
) {
    val climbs = remember(points) { detectPlannedClimbs(points) }
    if (climbs.isEmpty()) return
    val top = climbs.maxByOrNull { it.score } ?: climbs.first()
    val formats = LocalAppFormats.current
    val catLabel = when (top.category) {
        ClimbCategory.HC -> "HC"
        ClimbCategory.CAT1 -> "Cat 1"
        ClimbCategory.CAT2 -> "Cat 2"
        ClimbCategory.CAT3 -> "Cat 3"
        ClimbCategory.CAT4 -> "Cat 4"
        ClimbCategory.UNCATEGORIZED -> "↑"
    }
    val summary = if (climbs.size == 1) {
        stringResource(
            R.string.map_planning_climb_badge,
            catLabel,
            formats.km(top.lengthM / 1000.0),
            top.gainM.roundToInt(),
            "%.1f".format(top.avgGradePct),
        )
    } else {
        stringResource(
            R.string.map_planning_climbs_summary,
            climbs.size,
            formats.km(top.lengthM / 1000.0),
            top.gainM.roundToInt(),
            "%.1f".format(top.avgGradePct),
        )
    }
    Text(
        text = summary,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Eine Stuetzstelle des Profils. */
internal data class ElevationSample(
    val distanceKm: Double,
    val eleM: Double,
    val point: TrackPoint,
    val gradePct: Double? = null,
)

private fun indexFor(x: Float, width: Int, count: Int): Int {
    if (count < 2 || width <= 0) return -1
    val fraction = (x / width).coerceIn(0f, 1f)
    return (fraction * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

/**
 * Baut die Stuetzstellen: kumulierte Distanz (Haversine, wie `:core` rechnet)
 * gegen Hoehe. Punkte ohne Hoehe uebernehmen den zuletzt bekannten Wert; hat
 * die Tour gar keine Hoehen, kommt eine leere Liste zurueck.
 */
internal fun buildElevationSamples(points: List<TrackPoint>): List<ElevationSample> {
    if (points.size < 2 || points.none { it.ele != null }) return emptyList()

    val step = max(1, points.size / MAX_SAMPLES)
    val allDistM = DoubleArray(points.size)
    val allEleM = DoubleArray(points.size)
    var distanceM = 0.0
    var lastEle = points.firstOrNull { it.ele != null }?.ele ?: 0.0
    points.forEachIndexed { index, point ->
        if (index > 0) distanceM += haversineM(points[index - 1], point)
        point.ele?.let { lastEle = it }
        allDistM[index] = distanceM
        allEleM[index] = lastEle
    }

    val samples = mutableListOf<ElevationSample>()
    points.forEachIndexed { index, point ->
        if (index % step == 0 || index == points.lastIndex) {
            samples += ElevationSample(
                distanceKm = allDistM[index] / 1000,
                eleM = allEleM[index],
                point = point,
                gradePct = localGradePctAt(allDistM, allEleM, index),
            )
        }
    }
    return samples
}

private const val MAX_SAMPLES = 240
