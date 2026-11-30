package de.trailscape.app.indoor.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GarageStageModelTest {

    @Test
    fun `Studio-Look unterscheidet Hell- und Dunkelmodus deutlich`() {
        val light = GarageStageModel.studioLook(darkTheme = false)
        val dark = GarageStageModel.studioLook(darkTheme = true)
        assertTrue(light.skyLinear[0] > 0.5f)
        assertTrue(dark.skyLinear[0] < 0.05f)
        assertTrue(light.pedestalLinear[0] > dark.pedestalLinear[0])
    }

    @Test
    fun `Backdrop-Palette liefert undurchsichtige sRGB-Farben mit Lichtverlauf fuer hell und dunkel`() {
        val light = GarageStageModel.backdropPalette(darkTheme = false)
        val dark = GarageStageModel.backdropPalette(darkTheme = true)

        for (p in listOf(light, dark)) {
            assertEquals(0xFF, (p.topArgb ushr 24) and 0xFF)
            assertEquals(0xFF, (p.bottomArgb ushr 24) and 0xFF)
            assertEquals(0xFF, (p.spotlightArgb ushr 24) and 0xFF)
            assertEquals(0xFF, (p.pedestalArgb ushr 24) and 0xFF)
            assertEquals(0xFF, (p.rimArgb ushr 24) and 0xFF)
            assertTrue(p.spotlightArgb != p.bottomArgb, "Lichtkegel hebt sich vom unteren Verlauf ab")
        }
        val lightRed = (light.topArgb ushr 16) and 0xFF
        val darkRed = (dark.topArgb ushr 16) and 0xFF
        assertTrue(lightRed > 180 && darkRed < 60, "light=$lightRed dark=$darkRed")
    }
}
