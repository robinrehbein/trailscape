package de.trailscape.app.indoor.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.trailscape.core.garage.BikeAccessory
import de.trailscape.core.garage.FramePattern
import de.trailscape.core.garage.GarageCatalog
import de.trailscape.core.garage.HelmetStyle
import de.trailscape.core.garage.JerseyPattern
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.garage.RiderLook
import de.trailscape.core.garage.RiderZone
import de.trailscape.core.garage.WheelStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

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
 * Stilvolle Studio-Vorschau von Fahrer und Rad auf Compose-[Canvas] mit
 * Rahmenfarbe, Rahmen-Akzent, Lenkerband, Trikotmuster, Helm und Lichtverlauf.
 * Wird gezeigt, bis das erste gueltige 3D-Bild bereitsteht oder dauerhaft als
 * 2D-Ersatzansicht — die Garagenkarte bleibt damit nie blank weiss.
 */
@Composable
internal fun GarageStageFallbackCanvas(
    avatar: RiderAvatar,
    darkTheme: Boolean,
    description: String,
    modifier: Modifier = Modifier,
) {
    val zones = RiderLook.zoneColors(avatar)
    val semanticsModifier = if (description.isNotEmpty()) {
        Modifier.semantics { contentDescription = description }
    } else {
        Modifier
    }
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .then(semanticsModifier),
    ) {
        drawGarageStageBackdrop(darkTheme)
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val s = min(size.width / VIEW_W, size.height / VIEW_H)
        val dx = (size.width - VIEW_W * s) / 2f
        val dy = (size.height - VIEW_H * s) / 2f
        withTransform({
            translate(dx, dy)
            scale(s, s, pivot = Offset.Zero)
        }) {
            drawStudioPedestal(darkTheme)
            drawRider(avatar, zones, darkTheme)
        }
    }
}

private const val VIEW_W = 320f
private const val VIEW_H = 200f

private val TIRE = Color(0xFF1C1C1D)
private val RIM = Color(0xFF5A5C61)
private val AERO_CARBON = Color(0xFF21242A)
private val TANWALL = Color(0xFFB28B5C)
private val RIPSTOP = Color(0xFF23262B)
private val BOTTLE_BODY = Color(0xFFE4EAED)
private val SPOKE_LIGHT = Color(0x44404248)
private val SPOKE_DARK = Color(0x55B8BCC6)
private val BLACK = Color(0xFF1D1D20)
private val GLOVE = Color(0xFF202126)
private val SOCK = Color(0xFFEEEEEA)
private val SOLE = Color(0xFF1E1E21)
private val GLASSES = Color(0xFF16181C)

private fun srgb(c: Int): Color = Color(0xFF000000.toInt() or (c and 0xFFFFFF))

private fun Color.darker(k: Float): Color = Color(red * k, green * k, blue * k, alpha)

private fun DrawScope.limb(a: Offset, b: Offset, width: Float, color: Color) =
    drawLine(color, a, b, strokeWidth = width, cap = StrokeCap.Round)

private fun lerp(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun DrawScope.drawStudioPedestal(darkTheme: Boolean) {
    val palette = GarageStageModel.backdropPalette(darkTheme)
    val shadowColor = Color(palette.shadowArgb)
    // Aussenkante und runde Studio-Platte unter den Raedern
    drawOval(
        color = Color(palette.rimArgb),
        topLeft = Offset(30f, 182.5f),
        size = Size(256f, 15.5f),
    )
    drawOval(
        color = Color(palette.pedestalArgb),
        topLeft = Offset(30f, 181f),
        size = Size(256f, 13.5f),
    )
    drawOval(
        color = Color.White.copy(alpha = if (darkTheme) 0.12f else 0.30f),
        topLeft = Offset(30f, 181f),
        size = Size(256f, 13.5f),
        style = Stroke(width = 1.0f),
    )
    // Weiche Kontaktschatten unter den Laufraedern und dem Rahmen
    drawOval(
        color = shadowColor.copy(alpha = if (darkTheme) 0.28f else 0.12f),
        topLeft = Offset(86f, 185.5f),
        size = Size(144f, 7.5f),
    )
    drawOval(
        color = shadowColor,
        topLeft = Offset(46f, 186.5f),
        size = Size(56f, 6.5f),
    )
    drawOval(
        color = shadowColor,
        topLeft = Offset(214f, 186.5f),
        size = Size(56f, 6.5f),
    )
}

private fun DrawScope.drawRider(avatar: RiderAvatar, zones: Map<RiderZone, Int>, darkTheme: Boolean) {
    fun z(zone: RiderZone) = srgb(zones.getValue(zone))
    val skin = z(RiderZone.SKIN)

    // Laufraeder je nach WheelStyle (Road 35, Aero Carbon 60, Gravel Tanwall, Trail Knobby)
    val rear = Offset(74f, 150f)
    val front = Offset(242f, 150f)
    val spokeColor = if (darkTheme) SPOKE_DARK else SPOKE_LIGHT
    for (c in listOf(rear, front)) {
        for (k in 0 until 8) {
            val angle = (2.0 * PI * k / 8.0) + 0.18
            val end = Offset(
                x = c.x + (32f * cos(angle)).toFloat(),
                y = c.y + (32f * sin(angle)).toFloat(),
            )
            drawLine(spokeColor, c, end, strokeWidth = 1.0f)
        }
        when (avatar.wheelStyle) {
            WheelStyle.ROAD_35 -> {
                drawCircle(TIRE, radius = 40f, center = c, style = Stroke(width = 6.5f))
                drawCircle(RIM, radius = 34f, center = c, style = Stroke(width = 2.2f))
            }
            WheelStyle.AERO_CARBON_60 -> {
                drawCircle(TIRE, radius = 40f, center = c, style = Stroke(width = 5.8f))
                drawCircle(AERO_CARBON, radius = 32f, center = c, style = Stroke(width = 7.5f))
                drawCircle(Color(0xFF5A5E68), radius = 35.6f, center = c, style = Stroke(width = 1.1f))
            }
            WheelStyle.GRAVEL_TANWALL -> {
                drawCircle(TIRE, radius = 40.5f, center = c, style = Stroke(width = 4.5f))
                drawCircle(TANWALL, radius = 37.2f, center = c, style = Stroke(width = 4.0f))
                drawCircle(Color(0xFF282B30), radius = 33.6f, center = c, style = Stroke(width = 2.4f))
            }
            WheelStyle.TRAIL_KNOBBY -> {
                drawCircle(TIRE, radius = 40f, center = c, style = Stroke(width = 8.2f))
                for (n in 0 until 16) {
                    val a = 2.0 * PI * n / 16.0
                    val p0 = Offset(c.x + (42.5f * cos(a)).toFloat(), c.y + (42.5f * sin(a)).toFloat())
                    val p1 = Offset(c.x + (45.2f * cos(a)).toFloat(), c.y + (45.2f * sin(a)).toFloat())
                    drawLine(TIRE, p0, p1, strokeWidth = 3.2f, cap = StrokeCap.Round)
                }
                drawCircle(Color(0xFF34373D), radius = 32.5f, center = c, style = Stroke(width = 2.4f))
            }
        }
        drawCircle(BLACK, radius = 4f, center = c)
    }

    // Optionale Schutzbleche
    if (BikeAccessory.MUDGUARDS in avatar.accessories) {
        drawArc(
            color = RIPSTOP,
            startAngle = 152f,
            sweepAngle = 166f,
            useCenter = false,
            topLeft = Offset(rear.x - 45.5f, rear.y - 45.5f),
            size = Size(91f, 91f),
            style = Stroke(width = 3.6f, cap = StrokeCap.Round),
        )
        drawArc(
            color = RIPSTOP,
            startAngle = 200f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(front.x - 45.5f, front.y - 45.5f),
            size = Size(91f, 91f),
            style = Stroke(width = 3.6f, cap = StrokeCap.Round),
        )
    }

    // Fernes Bein (abgedunkelt, hinter dem Rad)
    val hip = Offset(118f, 80f)
    val knee2 = Offset(160f, 118f)
    val ankle2 = Offset(130f, 158f)
    limb(hip, knee2, 20f, z(RiderZone.BIBS).darker(0.7f))
    limb(knee2, ankle2, 13f, skin.darker(0.7f))
    limb(ankle2, Offset(146f, 166f), 9f, z(RiderZone.SHOES).darker(0.7f))

    // Rahmen mit Livery-Muster (Solid, Terra Camo, Racing Stripes, Two-Tone Fade, Carbon Weave)
    val bb = Offset(140f, 152f)
    val seatTop = Offset(124f, 92f)
    val headTop = Offset(212f, 94f)
    val headBottom = Offset(218f, 116f)
    val frame = z(RiderZone.FRAME)
    val frameAccent = z(RiderZone.FRAME_ACCENT)
    val frameTertiary = srgb(GarageCatalog.frameTertiaryHex(avatar))

    if (avatar.framePattern == FramePattern.TWO_TONE_FADE) {
        val fadeBrush = Brush.linearGradient(
            colors = listOf(frameAccent, frame),
            start = Offset(90f, 146f),
            end = Offset(228f, 92f),
        )
        drawLine(fadeBrush, bb, rear, strokeWidth = 5f, cap = StrokeCap.Round)
        drawLine(fadeBrush, seatTop, rear, strokeWidth = 4.5f, cap = StrokeCap.Round)
        drawLine(fadeBrush, bb, seatTop, strokeWidth = 6.5f, cap = StrokeCap.Round)
        drawLine(fadeBrush, seatTop, headTop, strokeWidth = 6f, cap = StrokeCap.Round)
        drawLine(fadeBrush, headBottom, bb, strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(fadeBrush, headTop, headBottom, strokeWidth = 8f, cap = StrokeCap.Round)
        drawLine(fadeBrush, headBottom, front, strokeWidth = 5f, cap = StrokeCap.Round)
    } else {
        limb(bb, rear, 5f, frame)
        limb(seatTop, rear, 4.5f, frame)
        limb(bb, seatTop, 6.5f, frame)
        limb(seatTop, headTop, 6f, frame)
        limb(headBottom, bb, 7f, frame)
        limb(headTop, headBottom, 8f, frame)
        limb(headBottom, front, 5f, frame)

        when (avatar.framePattern) {
            FramePattern.TERRA_CAMO -> {
                val sand = Color(0xFFC7B287)
                val charcoal = frame.darker(0.32f)
                // Organische Camo-Patches entlang Oberrohr, Sitzrohr, Unterrohr & Gabel
                limb(lerp(seatTop, headTop, 0.14f), lerp(seatTop, headTop, 0.34f), 6.2f, sand)
                limb(lerp(seatTop, headTop, 0.42f), lerp(seatTop, headTop, 0.62f), 6.2f, frameTertiary)
                limb(lerp(seatTop, headTop, 0.68f), lerp(seatTop, headTop, 0.84f), 6.2f, charcoal)
                limb(lerp(bb, seatTop, 0.25f), lerp(bb, seatTop, 0.48f), 6.5f, frameTertiary)
                limb(lerp(bb, seatTop, 0.58f), lerp(bb, seatTop, 0.78f), 6.5f, sand)
                limb(lerp(headBottom, bb, 0.08f), lerp(headBottom, bb, 0.24f), 7f, charcoal)
                limb(lerp(headBottom, bb, 0.76f), lerp(headBottom, bb, 0.92f), 7f, frameTertiary)
                limb(lerp(headBottom, front, 0.28f), lerp(headBottom, front, 0.56f), 5.2f, sand)
                limb(lerp(headBottom, bb, 0.32f), lerp(headBottom, bb, 0.66f), 7f, frameAccent)
            }
            FramePattern.RACING_STRIPES -> {
                limb(lerp(seatTop, headTop, 0.25f), lerp(seatTop, headTop, 0.55f), 2.5f, frameAccent)
                limb(lerp(headBottom, bb, 0.28f), lerp(headBottom, bb, 0.70f), 7f, frameAccent)
                limb(lerp(headBottom, front, 0.30f), lerp(headBottom, front, 0.62f), 2.6f, frameAccent)
            }
            FramePattern.CARBON_WEAVE -> {
                val sheen = Color(0x44FFFFFF)
                for (t in listOf(0.2f, 0.4f, 0.6f, 0.8f)) {
                    val pt = lerp(seatTop, headTop, t)
                    drawLine(sheen, pt - Offset(3f, 2.5f), pt + Offset(3f, 2.5f), strokeWidth = 1.5f)
                }
                limb(lerp(seatTop, headTop, 0.32f), lerp(seatTop, headTop, 0.68f), 2.2f, frameAccent)
                limb(lerp(headBottom, bb, 0.30f), lerp(headBottom, bb, 0.70f), 7f, frameAccent)
            }
            FramePattern.SOLID, FramePattern.TWO_TONE_FADE -> {
                limb(lerp(headBottom, bb, 0.3f), lerp(headBottom, bb, 0.7f), 7f, frameAccent)
            }
        }
    }

    // Anbauteile am Rahmen (Flaschen, Rahmentasche, Satteltasche, Radar, Aero-Aufsatz)
    if (BikeAccessory.DUAL_BOTTLES in avatar.accessories) {
        val dtMid = lerp(headBottom, bb, 0.55f)
        drawBottle2D(dtMid + Offset(-5f, -6f), angleDeg = -46f, capColor = frameAccent)
        val stMid = lerp(seatTop, bb, 0.45f)
        drawBottle2D(stMid + Offset(7f, -2f), angleDeg = 16f, capColor = frameAccent)
    }

    if (BikeAccessory.FRAME_BAG in avatar.accessories) {
        val bagPath = Path().apply {
            moveTo(seatTop.x + 6f, seatTop.y + 4f)
            lineTo(headTop.x - 10f, headTop.y + 4f)
            lineTo(headTop.x - 14f, headTop.y + 20f)
            lineTo(seatTop.x + 9f, seatTop.y + 18f)
            close()
        }
        drawPath(bagPath, RIPSTOP)
        drawLine(
            color = frameAccent,
            start = Offset(seatTop.x + 9f, seatTop.y + 8f),
            end = Offset(headTop.x - 12f, headTop.y + 8f),
            strokeWidth = 1.4f,
        )
    }

    // Sattelstuetze, Sattel, Vorbau
    limb(seatTop, Offset(121f, 85f), 4f, BLACK)
    if (BikeAccessory.SADDLE_BAG in avatar.accessories) {
        drawRoundRect(
            color = RIPSTOP,
            topLeft = Offset(98f, 84f),
            size = Size(19f, 9f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
        )
    }
    if (BikeAccessory.RADAR_LIGHT in avatar.accessories) {
        drawRoundRect(
            color = BLACK,
            topLeft = Offset(115f, 89f),
            size = Size(5f, 11f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
        )
        drawCircle(Color(0x55FF2A2A), radius = 4.5f, center = Offset(115.5f, 94.5f))
        drawCircle(Color(0xFFFF2A2A), radius = 2.0f, center = Offset(115.5f, 94.5f))
    }
    limb(Offset(104f, 83f), Offset(134f, 84f), 5f, BLACK)
    limb(headTop, Offset(228f, 89f), 4.5f, BLACK)
    if (BikeAccessory.AERO_BARS in avatar.accessories) {
        limb(Offset(218f, 85f), Offset(229f, 85f), 4f, RIPSTOP)
        limb(Offset(226f, 86f), Offset(250f, 84f), 2.8f, AERO_CARBON)
        limb(Offset(250f, 84f), Offset(257f, 79f), 2.6f, AERO_CARBON)
    }
    // Rennlenker mit Band
    val bar = Path().apply {
        moveTo(228f, 89f)
        cubicTo(238f, 89f, 243f, 96f, 241f, 104f)
        cubicTo(239f, 110f, 233f, 112f, 228f, 110f)
    }
    drawPath(bar, z(RiderZone.BAR_TAPE), style = Stroke(width = 5f, cap = StrokeCap.Round))
    // Kurbel
    drawCircle(BLACK, radius = 7f, center = bb)
    limb(bb, Offset(152f, 166f), 4f, BLACK)

    // Nahes Bein: Hose bis ueber das Knie, Abschluss etwas dunkler, Wade, Socke, Schuh
    val knee = Offset(156f, 110f)
    val ankle = Offset(150f, 150f)
    val bibs = z(RiderZone.BIBS)
    drawCircle(bibs, radius = 15f, center = hip)
    limb(hip, lerp(hip, knee, 0.85f), 21f, bibs)
    limb(lerp(hip, knee, 0.82f), lerp(hip, knee, 0.95f), 20f, bibs.darker(0.7f))
    limb(knee, lerp(knee, ankle, 0.75f), 14f, skin)
    limb(lerp(knee, ankle, 0.72f), ankle, 12f, SOCK)
    limb(ankle, Offset(168f, 156f), 10f, z(RiderZone.SHOES))
    limb(Offset(150f, 159f), Offset(168f, 160f), 3f, SOLE)

    // Oberkoerper: Felder entlang der Wirbelsaeule von der Huefte zur Schulter + Livery-Overlayer
    val shoulder = Offset(194f, 58f)
    drawTorso(hip, shoulder, avatar, zones)

    // Hals und Kopf mit Helm (Road, Aero-Heck, Trail-Visier) und Brille
    val head = Offset(214f, 38f)
    limb(Offset(198f, 55f), Offset(209f, 45f), 10f, skin)
    drawCircle(skin, radius = 12.5f, center = head)
    val helmetColor = z(RiderZone.HELMET)
    if (avatar.helmetStyle == HelmetStyle.AERO) {
        val aeroTail = Path().apply {
            moveTo(head.x - 8f, head.y - 14f)
            lineTo(head.x - 23f, head.y - 5f)
            lineTo(head.x - 10f, head.y + 1f)
            close()
        }
        drawPath(aeroTail, helmetColor)
    }
    drawArc(
        color = helmetColor,
        startAngle = 175f,
        sweepAngle = 195f,
        useCenter = true,
        topLeft = Offset(head.x - 15f, head.y - 17f),
        size = Size(31f, 31f),
    )
    if (avatar.helmetStyle == HelmetStyle.TRAIL_VISOR) {
        limb(Offset(head.x + 11f, head.y - 5f), Offset(head.x + 24f, head.y - 3f), 3.4f, helmetColor)
    }
    limb(Offset(218f, 39f), Offset(226f, 40f), 3f, GLASSES)

    // Arm: Aermel in der Schulterfarbe mit Abschluss, Unterarm, Handschuh am Lenker
    val elbow = Offset(206f, 80f)
    val hand = Offset(232f, 90f)
    limb(lerp(shoulder, elbow, 0.62f), elbow, 10f, skin)
    limb(elbow, hand, 9f, skin)
    limb(shoulder, lerp(shoulder, elbow, 0.55f), 14f, z(RiderZone.JERSEY_YOKE))
    limb(lerp(shoulder, elbow, 0.5f), lerp(shoulder, elbow, 0.62f), 13f, z(RiderZone.JERSEY_TRIM))
    drawCircle(GLOVE, radius = 5.5f, center = hand)
}

private fun DrawScope.drawBottle2D(center: Offset, angleDeg: Float, capColor: Color) {
    withTransform({
        translate(center.x, center.y)
        rotate(angleDeg, pivot = Offset.Zero)
    }) {
        drawRoundRect(
            color = BOTTLE_BODY,
            topLeft = Offset(-4.5f, -9f),
            size = Size(9f, 15f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f, 2.5f),
        )
        drawRoundRect(
            color = capColor,
            topLeft = Offset(-3.5f, -12.5f),
            size = Size(7f, 4f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f, 1.5f),
        )
    }
}

/** Rumpf als Band entlang der Wirbelsaeule, in Feldern quer dazu; Seitenteil am Bauch entlang. */
private fun DrawScope.drawTorso(
    hip: Offset,
    shoulder: Offset,
    avatar: RiderAvatar,
    zones: Map<RiderZone, Int>,
) {
    fun z(zone: RiderZone) = srgb(zones.getValue(zone))
    val d = shoulder - hip
    val len = sqrt(d.x * d.x + d.y * d.y)
    val along = Offset(d.x / len, d.y / len)
    val belly = Offset(-along.y, along.x)
    val back = 15f
    val front = 17f

    fun quad(t0: Float, t1: Float, from: Float, to: Float, color: Color) {
        val a = lerp(hip, shoulder, t0)
        val b = lerp(hip, shoulder, t1)
        val p = Path().apply {
            moveTo(a.x + belly.x * from, a.y + belly.y * from)
            lineTo(b.x + belly.x * from, b.y + belly.y * from)
            lineTo(b.x + belly.x * to, b.y + belly.y * to)
            lineTo(a.x + belly.x * to, a.y + belly.y * to)
            close()
        }
        drawPath(p, color)
    }

    drawCircle(z(RiderZone.BIBS), radius = (back + front) / 2f, center = lerp(hip, shoulder, 0.04f) + belly * ((front - back) / 2f))
    drawCircle(z(RiderZone.JERSEY_YOKE), radius = (back + front) / 2f - 1f, center = lerp(hip, shoulder, 0.9f) + belly * ((front - back) / 2f))

    val fields = listOf(
        0f to RiderZone.JERSEY_TRIM,
        0.06f to RiderZone.JERSEY_LOW,
        0.3f to RiderZone.JERSEY_MID,
        0.5f to RiderZone.JERSEY_BAND,
        0.62f to RiderZone.JERSEY_UP,
        0.8f to RiderZone.JERSEY_YOKE,
        0.96f to RiderZone.JERSEY_TRIM,
    )
    for ((i, f) in fields.withIndex()) {
        val t1 = if (i + 1 < fields.size) fields[i + 1].first else 1f
        quad(f.first, t1 + 0.002f, -back, front, z(f.second))
    }

    val jerseyBase = z(RiderZone.JERSEY_LOW)
    val jerseyAccent = srgb(avatar.jerseyAccent)
    val torsoClip = Path().apply {
        val a = lerp(hip, shoulder, 0.06f)
        val b = lerp(hip, shoulder, 0.96f)
        moveTo(a.x - belly.x * back, a.y - belly.y * back)
        lineTo(b.x - belly.x * back, b.y - belly.y * back)
        lineTo(b.x + belly.x * front, b.y + belly.y * front)
        lineTo(a.x + belly.x * front, a.y + belly.y * front)
        close()
    }

    when (avatar.pattern) {
        JerseyPattern.PRO_STRIPE -> {
            quad(0.45f, 0.56f, -back, front, jerseyAccent)
            quad(0.57f, 0.60f, -back, front, jerseyBase.darker(0.55f))
        }
        JerseyPattern.DIAGONAL_BLOCK -> {
            clipPath(torsoClip) {
                val p0 = lerp(hip, shoulder, 0.30f) - belly * back
                val p1 = lerp(hip, shoulder, 0.72f) + belly * front
                val p2 = lerp(hip, shoulder, 0.98f) + belly * front
                val p3 = lerp(hip, shoulder, 0.98f) - belly * back
                drawPath(
                    Path().apply {
                        moveTo(p0.x, p0.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close()
                    },
                    jerseyAccent,
                )
                drawLine(jerseyBase.darker(0.45f), p0, p1, strokeWidth = 2.5f)
            }
        }
        JerseyPattern.TERRA_CAMO -> {
            val sand = Color(0xFFC7B287)
            val terra = srgb(GarageCatalog.jerseyTertiaryHex(avatar))
            val charcoal = jerseyBase.darker(0.30f)
            clipPath(torsoClip) {
                drawCircle(sand, radius = 11f, center = lerp(hip, shoulder, 0.28f) + belly * 3f)
                drawCircle(terra, radius = 9.5f, center = lerp(hip, shoulder, 0.52f) - belly * 4f)
                drawCircle(charcoal, radius = 8f, center = lerp(hip, shoulder, 0.72f) + belly * 5f)
                drawCircle(sand, radius = 7.5f, center = lerp(hip, shoulder, 0.85f) - belly * 3f)
                drawCircle(jerseyAccent, radius = 4f, center = lerp(hip, shoulder, 0.54f) + belly * 9f)
            }
        }
        JerseyPattern.HI_VIS_REFLEX -> {
            quad(0.36f, 0.66f, -back, front, jerseyAccent)
            quad(0.31f, 0.36f, -back, front, Color(0xFFE8EEF2))
            quad(0.66f, 0.71f, -back, front, Color(0xFFE8EEF2))
        }
        else -> {
            quad(0.06f, 0.72f, front * 0.45f, front, z(RiderZone.JERSEY_SIDE))
        }
    }
}
