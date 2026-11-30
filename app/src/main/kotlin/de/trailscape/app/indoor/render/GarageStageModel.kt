package de.trailscape.app.indoor.render

import de.trailscape.core.garage.RiderLook

/**
 * # Studio-Farben fuer die 3D-Garagen-Buehne
 *
 * Liefert die abgestimmten Studio-Farben fuer das helle und dunkle
 * Atlas-Theme sowie den Verlauf des Studio-Platzhalters ([drawGarageStageBackdrop]).
 */
internal object GarageStageModel {
    data class GarageStudioLook(
        val skyLinear: FloatArray,
        val pedestalLinear: FloatArray,
        val rimLinear: FloatArray,
    )

    /** sRGB-Farben (`0xAARRGGBB`) fuer den Studio-Verlauf und das Podest im Compose-Fallback. */
    data class StudioBackdropPalette(
        val topArgb: Int,
        val bottomArgb: Int,
        val spotlightArgb: Int,
        val pedestalArgb: Int,
        val rimArgb: Int,
        val shadowArgb: Int,
    )

    fun studioLook(darkTheme: Boolean): GarageStudioLook = if (darkTheme) {
        GarageStudioLook(
            skyLinear = floatArrayOf(0.011f, 0.014f, 0.020f),
            pedestalLinear = floatArrayOf(0.028f, 0.034f, 0.045f, 1f),
            rimLinear = floatArrayOf(0.060f, 0.070f, 0.090f, 1f),
        )
    } else {
        GarageStudioLook(
            skyLinear = floatArrayOf(0.81f, 0.77f, 0.71f),
            pedestalLinear = floatArrayOf(0.72f, 0.68f, 0.62f, 1f),
            rimLinear = floatArrayOf(0.55f, 0.52f, 0.47f, 1f),
        )
    }

    /** Leitet aus [studioLook] passende Studio-Verlaufs- und Podestfarben in sRGB ab. */
    fun backdropPalette(darkTheme: Boolean): StudioBackdropPalette {
        val look = studioLook(darkTheme)
        val topScale = if (darkTheme) 1.35f else 1.04f
        val bottomScale = if (darkTheme) 0.72f else 0.86f
        val spotScale = if (darkTheme) 3.1f else 1.18f
        return StudioBackdropPalette(
            topArgb = linearToArgb(look.skyLinear, topScale),
            bottomArgb = linearToArgb(look.skyLinear, bottomScale),
            spotlightArgb = linearToArgb(look.skyLinear, spotScale),
            pedestalArgb = linearToArgb(look.pedestalLinear, 1f),
            rimArgb = linearToArgb(look.rimLinear, 1f),
            shadowArgb = if (darkTheme) 0x52000000 else 0x29000000,
        )
    }

    private fun linearToArgb(linear: FloatArray, scale: Float): Int {
        fun ch(v: Float): Int {
            val s = RiderLook.linearToSrgb((v * scale).toDouble().coerceIn(0.0, 1.0))
            return (s * 255.0 + 0.5).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(linear[0]) shl 16) or (ch(linear[1]) shl 8) or ch(linear[2])
    }
}
