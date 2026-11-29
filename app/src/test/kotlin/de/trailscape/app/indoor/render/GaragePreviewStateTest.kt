package de.trailscape.app.indoor.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GaragePreviewStateTest {

    @Test
    fun `Vorschau zeigt waehrend Initialisierung den Fallback und wechselt erst nach erstem gueltigem Frame auf 3D`() {
        val tracker = GaragePreviewTracker(timeoutMs = 5_000L, stallTimeoutMs = 8_000L)
        assertEquals(GaragePreviewPhase.INITIALIZING, tracker.phase)
        assertTrue(tracker.shouldShowFallbackCanvas)
        assertFalse(tracker.isFallbackPermanent)

        tracker.onAttachAttempt(paused = false, nowMs = 100L)
        assertTrue(tracker.shouldShowFallbackCanvas, "vor Surface noch kein 3D")

        tracker.onSurfaceAvailable(nowMs = 150L)
        assertTrue(tracker.shouldShowFallbackCanvas, "vor erstem Frame bleibt der Fallback sichtbar")
        assertFalse(tracker.isFallbackPermanent)

        tracker.onFramePresented(nowMs = 220L)
        assertEquals(GaragePreviewPhase.ACTIVE_3D, tracker.phase)
        assertFalse(tracker.shouldShowFallbackCanvas)
        assertFalse(tracker.isFallbackPermanent)
        assertNull(tracker.remainingInitialTimeoutMs(nowMs = 220L))
    }

    @Test
    fun `Oberflaechenverlust blendet Fallback wieder ein bis auf der neuen Flaeche ein Frame kommt`() {
        val tracker = GaragePreviewTracker()
        tracker.onAttachAttempt(paused = false, nowMs = 0L)
        tracker.onSurfaceAvailable(nowMs = 10L)
        tracker.onFramePresented(nowMs = 50L)
        assertFalse(tracker.shouldShowFallbackCanvas)

        tracker.onSurfaceDetached()
        assertEquals(GaragePreviewPhase.INITIALIZING, tracker.phase)
        assertTrue(tracker.shouldShowFallbackCanvas)
        assertFalse(tracker.isFallbackPermanent)

        tracker.onSurfaceAvailable(nowMs = 100L)
        assertTrue(tracker.shouldShowFallbackCanvas)
        tracker.onFramePresented(nowMs = 140L)
        assertFalse(tracker.shouldShowFallbackCanvas)
    }

    @Test
    fun `Start-Timeout ohne Frame schaltet dauerhaft auf Fallback, Pause zaehlt nicht mit`() {
        val tracker = GaragePreviewTracker(timeoutMs = 3_000L, stallTimeoutMs = 5_000L)
        tracker.onAttachAttempt(paused = false, nowMs = 1_000L)
        tracker.onSurfaceAvailable(nowMs = 1_100L)

        // 1_500 ms warten, dann fuer 10_000 ms pausieren: darf nicht ausloesen.
        assertFalse(tracker.checkTimeout(nowMs = 2_500L))
        assertEquals(1_500L, assertNotNull(tracker.remainingInitialTimeoutMs(nowMs = 2_500L)))

        tracker.onPauseChanged(paused = true, nowMs = 2_500L)
        assertNull(tracker.remainingInitialTimeoutMs(nowMs = 12_500L))
        assertFalse(tracker.checkTimeout(nowMs = 12_500L))
        assertFalse(tracker.isFallbackPermanent)

        // Nach Fortsetzen bleiben noch 1_500 ms uebrig.
        tracker.onPauseChanged(paused = false, nowMs = 12_500L)
        assertEquals(1_500L, assertNotNull(tracker.remainingInitialTimeoutMs(nowMs = 12_500L)))
        assertFalse(tracker.checkTimeout(nowMs = 13_900L))
        assertTrue(tracker.checkTimeout(nowMs = 14_000L))

        assertEquals(GaragePreviewPhase.FALLBACK, tracker.phase)
        assertTrue(tracker.shouldShowFallbackCanvas)
        assertTrue(tracker.isFallbackPermanent)

        // Nach dauerhaftem Ausfall schaltet auch ein spaetes Frame-Signal nicht mehr um.
        tracker.onFramePresented(nowMs = 14_100L)
        assertEquals(GaragePreviewPhase.FALLBACK, tracker.phase)
        assertTrue(tracker.isFallbackPermanent)
    }

    @Test
    fun `Dauerhaft haengende beginFrame-Aufrufe im aktiven 3D-Betrieb schalten nach Stall-Timeout um`() {
        val tracker = GaragePreviewTracker(timeoutMs = 2_000L, stallTimeoutMs = 4_000L)
        tracker.onAttachAttempt(paused = false, nowMs = 0L)
        tracker.onSurfaceAvailable(nowMs = 10L)
        tracker.onFramePresented(nowMs = 30L)
        assertEquals(GaragePreviewPhase.ACTIVE_3D, tracker.phase)

        tracker.onFrameMissed(nowMs = 1_000L)
        assertFalse(tracker.checkTimeout(nowMs = 4_500L))

        // Ein einzelnes gerendertes Bild setzt den Stall-Zaehler zurueck.
        tracker.onFramePresented(nowMs = 4_600L)
        assertFalse(tracker.checkTimeout(nowMs = 6_000L))

        // Erneuter kompletter Stillstand fuer >= 4_000 ms loest Fallback aus.
        tracker.onFrameMissed(nowMs = 6_100L)
        assertFalse(tracker.checkTimeout(nowMs = 10_099L))
        assertTrue(tracker.checkTimeout(nowMs = 10_100L))
        assertEquals(GaragePreviewPhase.FALLBACK, tracker.phase)
        assertTrue(tracker.isFallbackPermanent)
    }

    @Test
    fun `Deaktivierte 3D-Vorschau startet sofort im dauerhaften Fallback`() {
        val tracker = GaragePreviewTracker(initialFallback = true)
        assertEquals(GaragePreviewPhase.FALLBACK, tracker.phase)
        assertTrue(tracker.shouldShowFallbackCanvas)
        assertTrue(tracker.isFallbackPermanent)
    }

    @Test
    fun `GLES-Pruefung und Qualitaetsprofil schuetzen Emulatoren und Safe-Mode vor MSAA-Ausfaellen`() {
        assertTrue(GarageStageQuality.isOpenGlEs3OrHigher("OpenGL ES 3.2 v1.r38"))
        assertTrue(GarageStageQuality.isOpenGlEs3OrHigher("OpenGL ES 3.0 SwiftShader"))
        assertTrue(GarageStageQuality.isOpenGlEs3OrHigher(null))
        assertFalse(GarageStageQuality.isOpenGlEs3OrHigher("OpenGL ES 2.0"))

        assertTrue(
            GarageStageQuality.isSoftwareOrEmulatorRenderer(
                vendor = "Google Inc.",
                renderer = "ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (LLVM 16.0.0)))",
            ),
        )
        assertTrue(
            GarageStageQuality.isSoftwareOrEmulatorRenderer(
                vendor = "Android",
                renderer = "Android Emulator OpenGL ES Translator (Apple M3 Max)",
            ),
        )
        assertTrue(
            GarageStageQuality.isSoftwareOrEmulatorRenderer(
                vendor = "ARM",
                renderer = "Mali-G710",
                fingerprint = "google/sdk_gphone64_arm64/emu64a:16/...",
                hardware = "ranchu",
            ),
        )
        assertFalse(
            GarageStageQuality.isSoftwareOrEmulatorRenderer(
                vendor = "Qualcomm",
                renderer = "Adreno (TM) 750",
                fingerprint = "samsung/e3qxxx/...",
                hardware = "qcom",
                model = "SM-S928B",
            ),
        )

        val hw = GarageStageQuality.resolve(
            safeMode = false,
            glVendor = "Qualcomm",
            glRenderer = "Adreno (TM) 750",
            fingerprint = "samsung/e3q",
            hardware = "qcom",
        )
        assertEquals(4, hw.msaaSamples)
        assertTrue(hw.shadows)
        assertTrue(hw.softShadows)
        assertTrue(hw.postProcessing)
        assertFalse(hw.isSoftwareOrEmulator)

        val emu = GarageStageQuality.resolve(
            safeMode = false,
            glVendor = "Google",
            glRenderer = "SwiftShader",
        )
        assertEquals(0, emu.msaaSamples)
        assertTrue(emu.fxaa)
        assertTrue(emu.shadows)
        assertFalse(emu.softShadows)
        assertTrue(emu.postProcessing)
        assertTrue(emu.isSoftwareOrEmulator)

        val safe = GarageStageQuality.resolve(
            safeMode = true,
            glVendor = "Qualcomm",
            glRenderer = "Adreno (TM) 750",
        )
        assertEquals(0, safe.msaaSamples)
        assertFalse(safe.fxaa)
        assertFalse(safe.shadows)
        assertFalse(safe.postProcessing)
    }
}
