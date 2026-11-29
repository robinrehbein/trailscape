package de.trailscape.app.ui.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.UiText
import de.trailscape.app.i18n.asString
import de.trailscape.app.ui.components.ActionTileRow
import de.trailscape.app.ui.components.HoldToEndButton
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.components.TileAction
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.app.ui.theme.LocalAtlasColors
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.app.ui.theme.OverlayCardPaddingVertical
import de.trailscape.app.ui.theme.OverlayGap
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.Ride
import de.trailscape.core.RideHighlight
import de.trailscape.core.TrackPoint
import de.trailscape.core.ZielZeile
import de.trailscape.core.formatDuration
import kotlin.math.roundToInt

/**
 * Die Bedienflaechen, die auf der Karte liegen: Live-Leiste der Aufzeichnung,
 * Statistik-Karte der ausgewaehlten Tour, Downloadanzeige, der stehende
 * Standort-Hinweis ([LocationPermissionNotice]) und die kleinen Knoepfe am
 * oberen Rand. (Das Navigations-HUD hat seine eigene Datei,
 * `NavigationHud.kt`.)
 *
 * Flaechen, Formen und **Tinte** erben das One-UI-Theme (`MaterialTheme`,
 * heller/dunkler Modus): Die Karten bringen Rundung (26 dp) und
 * `surfaceContainerLow` vom `Card`-Slot mit, die Knopfformen die Pille von
 * `shapes.small`, Text und Symbole auf Kartenflaechen `primary`/`error` aus
 * dem Schema. Als **schwebende** Container ueber der Karte tragen sie seit
 * dem One-UI-8.5/9-Look einen weichen Drop-Shadow — nur eingelassene Listen
 * (Startseite, Mehr, Training) sind flach; das ist kein Widerspruch, sondern
 * genau die Trennung, die One UI zwischen schwebenden und eingelassenen
 * Flaechen macht. Die drei festen Farben aus `MapColors.kt` liegen
 * ausschliesslich auf den Kacheln (Spuren, Markierungen) und als Fuellung
 * aktivierter Bedienelemente — nie als Text auf einer Theme-Flaeche, deren
 * Kontrast im Dunkelmodus niemand garantiert.
 *
 * Bewusst anders als das Flutter-Original: Dort war jedes Panel in
 * `AnimatedSwitcher`/`AnimatedContainer` verpackt und jeder Zahlenwechsel
 * animiert. Hier bleibt es bei einfachen, ruhigen Karten — Compose animiert
 * Sichtbarkeit ueber `AnimatedVisibility` im Screen, und eine Kennzahl, die
 * sich im Sekundentakt hereinschiebt, ist auf dem Rad eher unruhig als schoen.
 */

/** Ein grosser Wert mit Beschriftung (`_Metric` im Original), mit automatischer Schriftanpassung gegen Abschneiden. */
@Composable
internal fun Metric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val valueStyle = (if (big) {
        MaterialTheme.typography.headlineSmall
    } else {
        MaterialTheme.typography.titleMedium
    }).tabular()
    val maxValueSp = if (big) 24.sp else 16.sp
    val minValueSp = if (big) 13.sp else 11.sp
    Column(modifier = modifier) {
        BasicText(
            text = label,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 9.sp,
                maxFontSize = 12.sp,
                stepSize = 1.sp,
            ),
            style = labelStyle.copy(
                lineHeight = TextUnit.Unspecified,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        BasicText(
            text = value,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(
                minFontSize = minValueSp,
                maxFontSize = maxValueSp,
                stepSize = 1.sp,
            ),
            style = valueStyle.copy(
                lineHeight = TextUnit.Unspecified,
                color = LocalContentColor.current,
            ),
        )
    }
}

/**
 * Live-Leiste waehrend der Aufzeichnung.
 *
 * Die Werte kommen unveraendert aus dem
 * [de.trailscape.app.record.RecordingRepository]; nur die Hoehenmeter rechnet
 * der Screen selbst aus den bisherigen Punkten.
 *
 * ## Pause und Beenden: mindestens 48 dp
 * [NeutralButton] und [DangerButton] sind wie jeder Contained-Knopf der App
 * 48 dp hoch — dieselbe Material-Mindestflaeche, die die Karte selbst schon
 * beim Tippen auf einen Wegpunkt einhaelt (siehe `WAYPOINT_TOUCH_RADIUS_DP`
 * in `MapScreen.kt`). Kleiner darf hier nichts werden: Getroffen wird waehrend
 * der Fahrt, nicht erst danach.
 *
 * ## Einstieg in den Fahrmodus
 * Der Knopf „Fahrmodus" bekommt eine eigene Zeile ueber Pause/Beenden statt
 * eines Platzes in einer der bestehenden Zeilen. Die Kopfzeile ist auf einem
 * 360-dp-Geraet mit Zustandstext und Punktzahl bereits voll, und ein dritter
 * Knopf in der unteren Zeile haette alle drei auf ein Drittel der Breite
 * gedrueckt — ausgerechnet „Beenden" waere damit schmaler und schwerer zu
 * treffen geworden.
 *
 * Startet die Aufzeichnung durch eine Nutzeraktion in dieser Sitzung, ist
 * der Fahrmodus schon offen, bevor diese Leiste ueberhaupt zu sehen ist
 * (siehe `runRecording()` in `MapScreen.kt`) — die Leiste ist dann der
 * Rueckweg von dort, nicht der Einstieg. Der Knopf bleibt trotzdem: Er ist der
 * einzige Weg zurueck in den Fahrmodus, wenn die Fahrerin ihn selbst
 * verlassen hat (`onClose` in `RideModeScreen.kt`), oder wenn die
 * Aufzeichnung schon lief, bevor dieser Screen ueberhaupt neu aufgebaut wurde
 * — etwa nach einem Neustart der App bei laufendem Vordergrunddienst, wo
 * kein `rideMode = true` je gesetzt wurde.
 */
@Composable
internal fun LiveRecordingCard(
    speedKmh: Double?,
    distanceKm: Double,
    elapsedS: Int,
    ascentM: Double,
    pointCount: Int,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onOpenRideMode: () -> Unit,
    modifier: Modifier = Modifier,
    // Ob die laufende Pause eine Auto-Pause ist — nur fuer die Statuszeile,
    // Bedienung wie bei einer manuellen Pause.
    autoPaused: Boolean = false,
    // Die Zielzeile („Noch 12 km bis zum Wochenziel", `LiveZielZeile.kt`),
    // `null` = keine.
    zielZeile: ZielZeile? = null,
    // Minuten anhaltender GPS-Stille (>= 3 min), `null` = GPS aktiv oder pausiert.
    gpsSilentMinutes: Int? = null,
) {
    val formats = LocalAppFormats.current
    val gpsIssue = (gpsSilentMinutes != null && (!paused || autoPaused)) || (!paused && pointCount == 0)
    val statusColor = if (gpsIssue) LocalSignalColors.current.caution else MaterialTheme.colorScheme.error
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        border = BorderStroke(1.dp, LocalAtlasColors.current.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = CardPadding,
                vertical = OverlayCardPaddingVertical,
            ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RecordDot(color = statusColor, size = 12.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = liveRecordingStatusText(paused, autoPaused, pointCount, gpsSilentMinutes).asString(),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = pluralStringResource(R.plurals.map_live_points_count, pointCount, pointCount),
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Metric(
                    modifier = Modifier.weight(1f),
                    big = true,
                    value = speedKmh?.let { formats.decimal(it, 1) } ?: "–",
                    label = "km/h",
                )
                Metric(
                    modifier = Modifier.weight(1f),
                    big = true,
                    value = formats.km(distanceKm),
                    label = "km",
                )
                Metric(
                    modifier = Modifier.weight(1f),
                    big = true,
                    value = formatDuration(elapsedS),
                    label = stringResource(R.string.map_live_time_label),
                )
                Metric(
                    modifier = Modifier.weight(1f),
                    big = true,
                    value = "${ascentM.roundToInt()}",
                    label = stringResource(R.string.map_live_ascent_label),
                )
            }
            if (zielZeile != null) {
                Spacer(Modifier.height(6.dp))
                LiveZielZeile(zielZeile)
            }
            Spacer(Modifier.height(8.dp))
            TrailscapePrimaryButton(
                onClick = onOpenRideMode,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Filled.Fullscreen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.map_live_ride_mode_action),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row {
                TrailscapeSecondaryButton(
                    onClick = onTogglePause,
                    modifier = Modifier.weight(1f),
                ) {
                    if (paused) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            Icons.Filled.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (paused) {
                            stringResource(R.string.map_live_resume_action)
                        } else {
                            stringResource(R.string.map_live_pause_action)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(OverlayGap))
                // Frueher beendete dieser Knopf die Aufzeichnung ohne jede
                // Rueckfrage; jetzt derselbe Halte-Knopf wie im Cockpit.
                HoldToEndButton(
                    onEnd = onStop,
                    label = stringResource(R.string.map_live_end_action),
                    holdHint = stringResource(R.string.map_live_end_hold_hint),
                    icon = Icons.Filled.Stop,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * Das Blatt der ausgewaehlten Tour — angedockt wie alle Kartenblaetter.
 *
 * Eingeklappt: Name, Datum, die vier Kennzahlen und die Aktionen — alles,
 * was man fuer „nochmal fahren, teilen, loeschen" braucht. Hochgewischt
 * kommen Hoehenprofil und die uebrigen Werte (Abstieg, Bewegungszeit,
 * Puls) dazu. Frueher stand das Profil immer offen auf einer schwebenden
 * Karte und nahm der Strecke auf der Karte ein Drittel des Bildes.
 *
 * @param highlights die zwei, drei Dinge, die diese Tour gebracht hat
 *   (`RideHighlights.kt`) — nur direkt nach der Fahrt nicht leer. Sie stehen
 *   zwischen Kennzahlen und Aktionen, damit sie ohne Hochwischen sichtbar sind.
 * @param onOpenDetails oeffnet die Detailansicht mit „Was die Tour gebracht
 *   hat"; `null` blendet die Kachel aus. Nur fuer gefahrene Touren.
 * @param expanded Stufe des Blatts — bleibt beim Aufrufer.
 * @param onHoverPoint meldet den im Hoehenprofil abgelesenen Punkt nach oben,
 *   damit der Screen ihn auf der Karte markieren kann.
 */
@Composable
internal fun RideCard(
    ride: Ride,
    navigating: Boolean,
    onNavigate: () -> Unit,
    highlights: List<RideHighlight> = emptyList(),
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onOpenDetails: (() -> Unit)? = null,
    onClose: () -> Unit,
    onHoverPoint: (TrackPoint?) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    inSidePanel: Boolean = false,
    bodyMaxHeight: Dp = 320.dp,
) {
    val stats = ride.stats
    val formats = LocalAppFormats.current
    val ascentLabel = stringResource(R.string.map_ride_card_ascent_label)
    val descentLabel = stringResource(R.string.map_ride_card_descent_label)
    val durationLabel = stringResource(R.string.map_ride_card_duration_label)
    val headMetrics = if (ride.planned) {
        val estMin = estimatedDurationMinutes(stats.distanceKm)
        val estText = if (estMin >= 60) {
            "~${estMin / 60}:${(estMin % 60).toString().padStart(2, '0')}"
        } else {
            "~${estMin}m"
        }
        listOf(
            formats.km(stats.distanceKm) to "km",
            "${stats.ascentM.roundToInt()}" to ascentLabel,
            "${stats.descentM.roundToInt()}" to descentLabel,
            estText to durationLabel,
        )
    } else {
        listOf(
            formats.km(stats.distanceKm) to "km",
            formatDuration(stats.durationS) to durationLabel,
            (stats.avgSpeedKmh?.let { formats.decimal(it, 1) } ?: "–") to
                stringResource(R.string.map_ride_card_avg_speed_label),
            "${stats.ascentM.roundToInt()}" to ascentLabel,
        )
    }
    // Hochgewischt nur Werte, die es gibt.
    val movingLabel = stringResource(R.string.map_ride_card_moving_label)
    val avgHrLabel = stringResource(R.string.map_ride_card_avg_hr_label)
    val maxHrLabel = stringResource(R.string.map_ride_card_max_hr_label)
    val moreMetrics = if (ride.planned) {
        emptyList()
    } else {
        listOfNotNull(
            "${stats.descentM.roundToInt()}" to descentLabel,
            stats.movingTimeS?.let { formatDuration(it) to movingLabel },
            stats.avgHrBpm?.let { "$it" to avgHrLabel },
            stats.maxHrBpm?.let { "$it" to maxHrLabel },
        )
    }
    SwipeableSheet(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = modifier,
        bottomInset = bottomInset,
        inSidePanel = inSidePanel,
        peek = {
            // Rechts 8 dp statt [CardPadding]: der Schliessen-IconButton
            // bringt seinen eigenen Beruehrungsrand mit — dasselbe
            // Zugestaendnis wie in der Tourenkarte des Touren-Tabs.
            Column(
                modifier = Modifier.padding(
                    start = CardPadding,
                    end = 8.dp,
                    bottom = OverlayCardPaddingVertical,
                ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ride.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (ride.planned) {
                                stringResource(R.string.map_ride_card_planned_date, formats.dateFull(ride.createdAt))
                            } else {
                                formats.dateFull(ride.createdAt)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.map_ride_card_close_cd))
                    }
                }
                Spacer(Modifier.height(4.dp))
                MetricRow(
                    metrics = headMetrics,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Spacer(Modifier.height(12.dp))
                // Was die Tour gebracht hat — ueber den Aktionen, im Kopf des
                // Blatts: Gleich nach dem Stopp ist das die Antwort, die man
                // sucht, und sie soll nicht hinter einem Wisch oder Tipp liegen.
                if (highlights.isNotEmpty()) {
                    RideHighlightsBlock(highlights, Modifier.padding(end = 8.dp))
                    Spacer(Modifier.height(12.dp))
                }
                // Dieselbe Ordnung wie im Tourdetail (`ui/rides/RideDetailScreen.kt`):
                // oben die Hauptaktion gefuellt ueber die volle Breite, darunter
                // die Nebenaktionen als beschriftete Kacheln in derselben
                // Reihenfolge — Teilen vor Loeschen, das Destruktive ganz
                // aussen. Frueher standen hier zwei nackte Symbole neben dem
                // Knopf; ein Muelleimer ohne Wort ist genau die Art versteckter
                // Funktion, die die App nicht haben will. „Auf der Karte
                // zeigen" fehlt hier naturgemaess, „Umbenennen" bleibt dem
                // Detail vorbehalten: Das Blatt soll niedrig bleiben, damit die
                // Karte darueber sichtbar ist. Das Detail selbst ist aber ueber
                // „Auswertung" erreichbar — dieses Blatt ist das erste, was man
                // nach dem Beenden einer Aufzeichnung sieht. Die kurze Antwort
                // auf „Was hat die Tour gebracht?" steht darueber
                // ([RideHighlightsBlock]), die ganze im Detail.
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    TrailscapePrimaryButton(
                        onClick = onNavigate,
                        enabled = !navigating,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (!navigating) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = when {
                                navigating -> stringResource(R.string.map_ride_card_navigating_label)
                                ride.planned -> stringResource(R.string.map_ride_card_start_action)
                                else -> stringResource(R.string.map_ride_card_ride_again_action)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val detailsLabel = stringResource(R.string.map_ride_card_details_action)
                    val detailsCd = stringResource(R.string.map_ride_card_details_cd)
                    ActionTileRow(
                        actions = listOfNotNull(
                            onOpenDetails?.takeIf { !ride.planned }?.let {
                                TileAction(
                                    detailsLabel,
                                    Icons.Filled.Insights,
                                    contentDescription = detailsCd,
                                    onClick = it,
                                )
                            },
                            TileAction(
                                stringResource(R.string.map_ride_card_share_action),
                                Icons.Filled.Share,
                                contentDescription = stringResource(
                                    if (ride.planned) R.string.map_ride_card_share_route_cd else R.string.map_ride_card_share_cd,
                                ),
                                onClick = onShare,
                            ),
                            TileAction(
                                stringResource(R.string.map_ride_card_delete_action),
                                Icons.Filled.Delete,
                                destructive = true,
                                contentDescription = stringResource(R.string.map_ride_card_delete_cd),
                                onClick = onDelete,
                            ),
                        ),
                        // Das Blatt ist selbst eine Karte — siehe [ActionTile].
                        onCard = true,
                    )
                }
            }
        },
        body = {
            Column(
                modifier = Modifier
                    .then(
                        if (inSidePanel) {
                            Modifier
                        } else {
                            Modifier
                                .heightIn(max = bodyMaxHeight)
                                .verticalScroll(rememberScrollState())
                        },
                    )
                    .padding(
                        start = CardPadding,
                        end = CardPadding,
                        bottom = OverlayCardPaddingVertical,
                    ),
            ) {
                if (ride.points.size >= 2) {
                    RoutePolylinePreview(
                        points = ride.points,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.height(12.dp))
                    ElevationProfile(
                        points = ride.points,
                        lineColor = MaterialTheme.colorScheme.primary,
                        onHover = onHoverPoint,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (moreMetrics.isNotEmpty()) MetricRow(metrics = moreMetrics)
            }
        },
    )
}

/** Kennzahlen gleich breit nebeneinander (Wert, Beschriftung). */
@Composable
private fun MetricRow(metrics: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        metrics.forEach { (value, label) ->
            Metric(modifier = Modifier.weight(1f), value = value, label = label)
        }
        // Weniger als vier Werte: Die Spalten bleiben so breit wie in der
        // vollen Zeile, damit alle Blaetter auf derselben Flucht stehen.
        repeat(4 - metrics.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Statuszeile der Live-Leiste inkl. GPS-Warte-/Ausfallhinweis. */
internal fun liveRecordingStatusText(
    paused: Boolean,
    autoPaused: Boolean,
    pointCount: Int,
    gpsSilentMinutes: Int?,
): UiText = when {
    gpsSilentMinutes != null && (!paused || autoPaused) ->
        UiText.Res(R.string.map_live_status_no_gps, listOf(gpsSilentMinutes))
    paused && autoPaused -> UiText.Res(R.string.map_live_status_auto_paused)
    paused -> UiText.Res(R.string.map_live_status_paused)
    pointCount == 0 -> UiText.Res(R.string.map_live_status_waiting_gps)
    else -> UiText.Res(R.string.map_live_status_recording)
}

// Die fruehere `NavigationCard` („X km übrig / Beenden") ist durch das
// Navigations-HUD ersetzt (siehe `NavigationHud.kt`): Pfeil und Distanz zur
// naechsten Kurve, Restdistanz mit Restzeit, Lautsprecher und Beenden.

/** Fortschritt des Offline-Downloads (`_DownloadProgress` im Original). */
@Composable
internal fun DownloadProgressCard(
    done: Long,
    total: Long,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        border = BorderStroke(1.dp, LocalAtlasColors.current.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = CardPadding,
                vertical = OverlayCardPaddingVertical,
            ),
        ) {
            // „Kartendaten" statt „Kacheln": Beim Vektor-Stil zaehlen Schriften
            // und Symbole mit (siehe `OfflineDownloadProgress`).
            Text(
                text = stringResource(R.string.map_download_progress_status, "$done/$total"),
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(6.dp))
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

/**
 * Stehender Hinweis auf der Karte fuer eine Standort-Entscheidung, die eine
 * Handlung braucht — verweigerte Freigabe oder „Ungefähr“ statt „Genau“ beim
 * Aufzeichnen (siehe `MapScreen.kt`: `locationDeniedAction`,
 * `impreciseLocationNotice`).
 *
 * Beide liefen bis hierher als 4-Sekunden-Snackbar durch
 * [de.trailscape.app.ui.AppViewModel.messages] — und waren verschwunden,
 * bevor irgendeine Entscheidung fiel: Die Ablehnung blieb Ablehnung, „Genau“
 * blieb ungewaehlt, die Nutzerin sah eine Zeile, die schon wieder weg war,
 * wenn sie reagieren wollte. Das ist genau die Regel, die der Touren-Tab beim
 * Undo-Loeschen schon gefunden hat (siehe `TourList.kt`): Snackbar nur fuer
 * Bestaetigungen, alles mit Handlungsbedarf wird ein stehender Zustand an der
 * Stelle des Geschehens mit der Aktion daneben — hier auf der Karte, wo die
 * verweigerte Aktion ausgeloest wurde.
 *
 * Die `caution`-Signalfarbe (nicht `danger`): Eine verweigerte Freigabe ist
 * kein Fehler der App, sondern eine noch offene Entscheidung der Nutzerin —
 * „Erneut fragen" fragt einfach noch einmal.
 *
 * @param onRetry loest denselben `withPermissions`-Pfad mit der gemerkten
 *   Absicht noch einmal aus. Liegt die Freigabe danach vor, raeumt der
 *   Aufrufer den zugehoerigen Zustand ab und diese Karte verschwindet von
 *   selbst — sie fragt selbst nie nach dem Berechtigungsstatus.
 */
@Composable
internal fun LocationPermissionNotice(
    text: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val signals = LocalSignalColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        border = BorderStroke(1.dp, LocalAtlasColors.current.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(
                start = CardPadding,
                top = OverlayCardPaddingVertical,
                end = 8.dp,
                bottom = OverlayCardPaddingVertical,
            ),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                NoticeBox(
                    icon = Icons.Filled.Info,
                    color = signals.caution,
                    text = text,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.map_notice_close_cd))
                }
            }
            TextButton(
                onClick = onRetry,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.map_notice_retry_action))
            }
        }
    }
}

// --------------------------------------------------------------- Bedienteile

// `MapPillButton` und `MapCircleButton` sind mit der oberen Knopfreihe
// entfallen: Suche, „Route planen", Kartenstil und Offline wohnen jetzt in den
// Stufen des einen unteren Blatts (siehe `ExploreSheet.kt` und
// [MapSheetStage]).

/**
 * Runder Knopf „Meine Position", 56 dp wie frueher der Aufnahmeknopf an
 * dieser Stelle (der mit der Fuehrung „Eine Leiste" in den schwebenden
 * REC-Knopf der Navigationshuelle umgezogen ist,
 * `ui/components/RecCapsuleButton.kt`).
 *
 * Er ist zugleich die Anzeige und der Rueckweg fuer „Karte folgt mir": Solange
 * die Karte der eigenen Position folgt, ist er gefuellt gruen; sobald die
 * Nutzerin die Karte selbst verschoben hat (etwa um beim Navigieren
 * vorauszuschauen), wird er blass — ein Tipp holt sie zurueck und schaltet das
 * Folgen wieder ein. Vorher zog es die Karte spaetestens nach zwei Sekunden
 * kommentarlos zurueck, und ein Schalter dafuer fehlte ganz.
 */
@Composable
internal fun LocateButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    following: Boolean = true,
) {
    // Derselbe runde Kartenknopf wie der Ebenen-Knopf darueber (Fuehrung
    // „Klartext"): weiss, 48 dp, gleicher Schatten. Der Zustand „Karte folgt
    // mir" steckt allein in der Symbolfarbe (gruen) und nicht in einer
    // zweiten, gefuellten Knopfform.
    Surface(
        onClick = onClick,
        modifier = modifier.size(MapCircleButtonSize),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, LocalAtlasColors.current.cardBorder),
        shadowElevation = MapCircleButtonElevation,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.MyLocation,
                contentDescription = if (following) {
                    stringResource(R.string.map_locate_following_cd)
                } else {
                    stringResource(R.string.map_locate_not_following_cd)
                },
                tint = if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Kleiner Punkt — dient der Live-Leiste als „Aufzeichnung läuft"-Indikator. */
@Composable
private fun RecordDot(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        drawCircle(color = color)
    }
}

/** Groesse und Schatten der runden Kartenknoepfe (Standort, Ebenen). */
internal val MapCircleButtonSize = 48.dp
internal val MapCircleButtonElevation = 3.dp

/**
 * Bruecke fuer Bestandscode ausserhalb von `ui/map/` (z. B. `ReadyToRideDialog.kt`),
 * delegiert direkt auf [TrailscapePrimaryButton].
 */
@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: @Composable (() -> Unit)? = null,
) {
    TrailscapePrimaryButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
