package de.trailscape.app.ui.map

import de.trailscape.app.ui.map.MapTestStrings.de
import de.trailscape.app.ui.map.MapTestStrings.en
import de.trailscape.core.OutdoorGameLoop
import de.trailscape.core.OutdoorGameState
import de.trailscape.core.OutdoorGameToast
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Reine JVM-Tests fuer die lokalisierten GPS-Status- und Outdoor-RPG-Texte
 * in `MapPanels.kt`, `RideModeScreen.kt` und `OutdoorGameOverlay.kt`.
 */
class OutdoorHudStatusTextTest {

    @Test
    fun `liveRecordingStatusText deckt aktiven Lauf, Warten, Pause und GPS-Ausfall in DE und EN ab`() {
        assertEquals(
            "Aufzeichnung läuft",
            de(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 4, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Recording",
            en(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 4, gpsSilentMinutes = null)),
        )

        assertEquals(
            "Warte auf GPS-Signal …",
            de(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 0, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Waiting for GPS signal …",
            en(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 0, gpsSilentMinutes = null)),
        )

        assertEquals(
            "Kein GPS-Signal (5 min)",
            de(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 4, gpsSilentMinutes = 5)),
        )
        assertEquals(
            "No GPS signal (5 min)",
            en(liveRecordingStatusText(paused = false, autoPaused = false, pointCount = 4, gpsSilentMinutes = 5)),
        )

        // Manuelle Pause ueberstimmt den GPS-Hinweis.
        assertEquals(
            "Pausiert",
            de(liveRecordingStatusText(paused = true, autoPaused = false, pointCount = 0, gpsSilentMinutes = 5)),
        )
        assertEquals(
            "Paused",
            en(liveRecordingStatusText(paused = true, autoPaused = false, pointCount = 0, gpsSilentMinutes = 5)),
        )
        assertEquals(
            "Auto-Pause",
            de(liveRecordingStatusText(paused = true, autoPaused = true, pointCount = 4, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Auto-pause",
            en(liveRecordingStatusText(paused = true, autoPaused = true, pointCount = 4, gpsSilentMinutes = null)),
        )
    }

    @Test
    fun `rideModeStatusUiText deckt aktiven Lauf, Warten, Pause und GPS-Ausfall in DE und EN ab`() {
        assertEquals(
            "Aufzeichnung",
            de(rideModeStatusUiText(paused = false, autoPaused = false, pointCount = 2, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Recording",
            en(rideModeStatusUiText(paused = false, autoPaused = false, pointCount = 2, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Warte auf GPS …",
            de(rideModeStatusUiText(paused = false, autoPaused = false, pointCount = 0, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Waiting for GPS …",
            en(rideModeStatusUiText(paused = false, autoPaused = false, pointCount = 0, gpsSilentMinutes = null)),
        )
        assertEquals(
            "Kein GPS (3 min)",
            de(rideModeStatusUiText(paused = true, autoPaused = true, pointCount = 2, gpsSilentMinutes = 3)),
        )
        assertEquals(
            "No GPS (3 min)",
            en(rideModeStatusUiText(paused = true, autoPaused = true, pointCount = 2, gpsSilentMinutes = 3)),
        )
        assertEquals(
            "Pausiert",
            de(rideModeStatusUiText(paused = true, autoPaused = false, pointCount = 0, gpsSilentMinutes = 3)),
        )
    }

    @Test
    fun `outdoorToastText lokalisiert Gebiets- und Kilometer-Toasts in DE und EN`() {
        val loop = OutdoorGameLoop()
        val areaState = loop.update(
            nowMs = 1_000L,
            lat = 48.137,
            lon = 11.575,
            eleM = 520.0,
            distanceKm = 0.4,
            gradePct = 1.0,
        )
        assertEquals(OutdoorGameToast.NewArea(xp = 25L, areaNumber = 1), areaState.toastEvent)
        assertEquals("+25 XP · Neues Gebiet #1!", de(outdoorToastText(areaState)!!))
        assertEquals("+25 XP · New area #1!", en(outdoorToastText(areaState)!!))

        val kmState = loop.update(
            nowMs = 6_000L,
            lat = 48.137,
            lon = 11.575,
            eleM = 520.0,
            distanceKm = 2.1,
            gradePct = 0.5,
        )
        assertEquals(OutdoorGameToast.DistanceMilestone(xp = 40L, km = 2), kmState.toastEvent)
        assertEquals("+40 XP · 2 km", de(outdoorToastText(kmState)!!))
        assertEquals("+40 XP · 2 km", en(outdoorToastText(kmState)!!))

        assertNull(outdoorToastText(OutdoorGameState()))
    }
}
