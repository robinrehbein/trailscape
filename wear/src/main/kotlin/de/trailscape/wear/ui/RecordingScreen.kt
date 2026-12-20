package de.trailscape.wear.ui

import android.content.Context
import android.os.BatteryManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import de.trailscape.core.ZielZeile
import de.trailscape.core.formatDuration
import de.trailscape.core.i18n.AppLanguage
import de.trailscape.core.i18n.formatDecimal
import de.trailscape.core.i18n.formatDistanceKm
import de.trailscape.core.i18n.languageOfTag
import de.trailscape.core.zielZeile
import de.trailscape.core.zielZeileZahl
import de.trailscape.wear.R
import de.trailscape.wear.broadcast.HeartRateBroadcastStatus
import de.trailscape.wear.broadcast.HrBroadcastScreen
import de.trailscape.wear.comm.PhoneLink
import de.trailscape.wear.comm.WearRideSync
import de.trailscape.wear.record.RecordingStatus
import de.trailscape.wear.record.WearRideStore
import de.trailscape.wear.ui.theme.AccentGreen
import de.trailscape.wear.ui.theme.LiveActionButtonSize
import de.trailscape.wear.ui.theme.MutedText
import de.trailscape.wear.ui.theme.OnAccentGreen
import de.trailscape.wear.ui.theme.StartButtonSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Top-level Bildschirm: waehlt anhand von [RecordingStatus.phase], was zu
 * sehen ist. Rund gedacht (Watch Ultra): jeder Zustand ist eine einzige,
 * feste Flaeche ohne Scrollen — bei zwei Bildschirmen und wenigen Werten gibt
 * es nichts, wofuer eine Liste noetig waere. Dark-Ground und eine einzige
 * Akzentfarbe ([AccentGreen]) ueberall, keine Erklaertexte: Rams, nicht
 * Dashboard.
 *
 * ## Gestartet von der Uhr ODER vom Telefon
 * Diese Funktion fragt nirgends, wer die Aufzeichnung ausgeloest hat — sie
 * zeichnet ausschliesslich [RecordingStatus] nach. Kommt der Start-Befehl vom
 * Telefon (ueber [de.trailscape.wear.comm.CommandListenerService]), wechselt
 * dieselbe [RecordingStatus.phase] genauso wie bei einem Tipp auf dieser Uhr —
 * und dieser Bildschirm wechselt automatisch mit.
 */
@Composable
fun RecordingScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val phase by RecordingStatus.phase.collectAsStateWithLifecycle()
    val bericht by RecordingStatus.bericht.collectAsStateWithLifecycle()
    val fehler by RecordingStatus.fehler.collectAsStateWithLifecycle()
    val broadcastPhase by HeartRateBroadcastStatus.phase.collectAsStateWithLifecycle()

    val benoetigteRechte = remember { benoetigteRechte() }
    var rechteVollstaendig by remember { mutableStateOf(alleErteilt(context, benoetigteRechte)) }
    var startNachRechten by rememberSaveable { mutableStateOf(false) }
    val rechteAnfragen = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        rechteVollstaendig = alleErteilt(context, benoetigteRechte)
        val sollStarten = startNachRechten
        startNachRechten = false
        // Die Faehigkeitsabfrage selbst braucht keine Berechtigung, aber
        // Health Services antwortet erst nach der Freigabe zuverlaessig.
        scope.launch {
            RecordingStatus.ladeFaehigkeiten(context)
            if (sollStarten && rechteVollstaendig && RecordingStatus.bericht.value?.radfahrenUnterstuetzt == true) {
                RecordingStatus.start(context)
            }
        }
    }

    val benoetigteBroadcastRechte = remember { benoetigteBroadcastRechte() }
    val zwingendeBroadcastRechte = remember { zwingendeBroadcastRechte() }
    var broadcastRechteVollstaendig by remember {
        mutableStateOf(alleErteilt(context, zwingendeBroadcastRechte))
    }
    val broadcastRechteAnfragen = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        broadcastRechteVollstaendig = alleErteilt(context, zwingendeBroadcastRechte)
        if (broadcastRechteVollstaendig) {
            HeartRateBroadcastStatus.start(context)
        }
    }

    LaunchedEffect(Unit) {
        RecordingStatus.ladeFaehigkeiten(context)
    }

    LifecycleResumeEffect(Unit) {
        val aktuell = alleErteilt(context, benoetigteRechte)
        if (aktuell != rechteVollstaendig) {
            rechteVollstaendig = aktuell
            scope.launch { RecordingStatus.ladeFaehigkeiten(context) }
        }
        val aktuellBroadcast = alleErteilt(context, zwingendeBroadcastRechte)
        if (aktuellBroadcast != broadcastRechteVollstaendig) {
            broadcastRechteVollstaendig = aktuellBroadcast
        }
        onPauseOrDispose { }
    }

    // `remember(context)` haelt den Flow (und seinen CapabilityClient-
    // Zuhoerer) ueber Rekompositionen hinweg am Leben — ohne das wuerde jede
    // Rekomposition dieses Bildschirms einen neuen Zuhoerer anmelden.
    val telefonFluss = remember(context) { PhoneLink.verbindungsFluss(context) }
    val telefonVerbunden by telefonFluss.collectAsStateWithLifecycle(initialValue = false)

    val rideStore = remember(context) { WearRideStore.instance(context) }
    val lokaleTouren by rideStore.summaries.collectAsStateWithLifecycle()
    var historieOffen by rememberSaveable { mutableStateOf(false) }

    // Sobald das gekoppelte Telefon wieder erreichbar ist, alle eigenstaendig
    // auf der Uhr gespeicherten Touren still nachsynchronisieren.
    LaunchedEffect(telefonVerbunden, lokaleTouren.size) {
        if (telefonVerbunden && lokaleTouren.any { !it.synced }) {
            WearRideSync.synchronisiereAlle(context)
        }
    }

    val sprache = spracheDerKonfiguration()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            phase == RecordingStatus.Phase.VORBEREITEN -> VorbereitenScreen()

            phase == RecordingStatus.Phase.LAEUFT ||
                phase == RecordingStatus.Phase.PAUSIERT
            -> LiveScreen(context = context, phase = phase)

            phase == RecordingStatus.Phase.BEENDET -> EndeScreen()

            broadcastPhase != HeartRateBroadcastStatus.Phase.INAKTIV -> HrBroadcastScreen()

            historieOffen -> WearHistoryScreen(
                telefonVerbunden = telefonVerbunden,
                sprache = sprache,
                onZurueck = { historieOffen = false },
            )

            else -> StartScreen(
                telefonVerbunden = telefonVerbunden,
                kannStarten = bericht == null || bericht?.radfahrenUnterstuetzt == true || !rechteVollstaendig,
                tourenAnzahl = lokaleTouren.size,
                fehler = fehler,
                onStart = {
                    when {
                        !rechteVollstaendig -> {
                            startNachRechten = true
                            rechteAnfragen.launch(benoetigteRechte)
                        }
                        bericht == null -> scope.launch { RecordingStatus.ladeFaehigkeiten(context) }
                        bericht?.radfahrenUnterstuetzt == true -> RecordingStatus.start(context)
                    }
                },
                onBlePuls = {
                    if (!broadcastRechteVollstaendig) {
                        broadcastRechteAnfragen.launch(benoetigteBroadcastRechte)
                    } else {
                        HeartRateBroadcastStatus.start(context)
                    }
                },
                onHistorie = { historieOffen = true },
            )
        }
    }
}

/**
 * Startbildschirm: ein grosser runder Start-Knopf, darunter die stille
 * Telefon-Verbindungszeile. Kein Fliesstext — fehlende Berechtigungen fragt
 * derselbe Knopf ab (der Systemdialog erklaert sich selbst), statt dass diese
 * App es vorher in Worten ankuendigt.
 *
 * Einzige Ausnahme ist die Zeile unter „Telefon getrennt": Gespeichert wird
 * eine Tour auf dem Telefon, nicht auf der Uhr. Ohne diesen Hinweis bliebe
 * der Weg fuer Fahrten ohne Telefon (Samsung Health aufzeichnen lassen,
 * Trailscape importiert spaeter ueber Health Connect) eine versteckte
 * Funktion, die nur im README steht.
 */
@Composable
private fun StartScreen(
    telefonVerbunden: Boolean,
    kannStarten: Boolean,
    tourenAnzahl: Int,
    fehler: String?,
    onStart: () -> Unit,
    onBlePuls: () -> Unit,
    onHistorie: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 14.dp, bottom = 22.dp, start = 18.dp, end = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        RundKnopf(
            durchmesser = 80.dp,
            hintergrund = if (kannStarten) AccentGreen else MutedText.copy(alpha = 0.25f),
            onClick = onStart,
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.wear_start_cd),
                tint = if (kannStarten) OnAccentGreen else Color.White,
                modifier = Modifier.size(40.dp),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringResource(
                if (telefonVerbunden) R.string.wear_phone_connected_status else R.string.wear_phone_disconnected_status,
            ),
            color = MutedText,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
        if (!telefonVerbunden) {
            Text(
                text = stringResource(R.string.wear_no_phone_hint),
                color = MutedText,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        val bleCd = stringResource(R.string.wear_hr_button_cd)
        val historieCd = stringResource(R.string.wear_history_button_cd)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MutedText.copy(alpha = 0.16f))
                    .clickable(role = Role.Button, onClick = onBlePuls)
                    .semantics { contentDescription = bleCd }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = AccentGreen,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.wear_hr_button_label),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MutedText.copy(alpha = 0.16f))
                    .clickable(role = Role.Button, onClick = onHistorie)
                    .semantics { contentDescription = historieCd }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                val label = stringResource(R.string.wear_history_button_label)
                Text(
                    text = if (tourenAnzahl > 0) "$label · $tourenAnzahl" else label,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }

        fehler?.let {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = it,
                color = MutedText,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
        }
    }
}

/** GPS/HF waermen vor (`prepareExercise`) — ein stiller Ring, kein Fortschrittstext. */
@Composable
private fun VorbereitenScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/**
 * Live-Bildschirm: Herzfrequenz gross und mittig — das ist der Grund, diesen
 * Wert am Handgelenk und nicht nur auf dem Telefon abzulesen — darunter Zeit,
 * Distanz und Tempo kompakt in einer Zeile. Pause/Weiter und
 * Beenden liegen als zwei runde 48-dp-Knoepfe am unteren Bogen, weit genug
 * auseinander, um sie auf dem Rad ohne hinzusehen sicher zu treffen.
 *
 * Darunter, wenn das Telefon einen Ziel-Snapshot mitschickt, die Zielzeile
 * („Noch 12 km bis zum Wochenziel", Regeln in `core/…/LiveZiel.kt`), klein in
 * der Akzentfarbe. Vibriert wird beim Erreichen nicht: Die Uhr-App nutzt
 * bisher keine Vibration, und ein erstes Summen mitten in der Fahrt waere eine
 * neue Art Meldung, keine Zeile.
 */
@Composable
private fun LiveScreen(context: Context, phase: RecordingStatus.Phase) {
    val laufzeitMs by RecordingStatus.laufzeitMs.collectAsStateWithLifecycle()
    val distanzKm by RecordingStatus.distanzKm.collectAsStateWithLifecycle()
    val tempoKmh by RecordingStatus.tempoKmh.collectAsStateWithLifecycle()
    val hf by RecordingStatus.letzteHfBpm.collectAsStateWithLifecycle()
    val hoehenmeterM by RecordingStatus.hoehenmeterM.collectAsStateWithLifecycle()
    val zielSnapshot by RecordingStatus.zielSnapshot.collectAsStateWithLifecycle()
    val sprache = spracheDerKonfiguration()
    val ziel = remember(zielSnapshot, distanzKm) { zielZeile(zielSnapshot, distanzKm) }

    var stopBestaetigen by remember { mutableStateOf(false) }
    LaunchedEffect(stopBestaetigen) {
        if (stopBestaetigen) {
            delay(3_000L)
            stopBestaetigen = false
        }
    }

    // Uhrzeit + Akku fuer eigenstaendige Ausfahrten ohne Handy im Blick.
    var uhrzeit by remember { mutableStateOf("") }
    var akkuProzent by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(context) {
        val zeitFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            akkuProzent = runCatching {
                context.getSystemService(BatteryManager::class.java)
                    ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    ?.takeIf { it in 0..100 }
            }.getOrNull()
            uhrzeit = zeitFormat.format(Date())
            delay(30_000L)
        }
    }
    val uhrzeitUndAkku = if (uhrzeit.isNotEmpty() && akkuProzent != null) {
        "$uhrzeit · ${stringResource(R.string.wear_battery_pct, akkuProzent!!)}"
    } else {
        uhrzeit
    }
    val pausiert = phase == RecordingStatus.Phase.PAUSIERT

    Box(modifier = Modifier.fillMaxSize()) {
        if (uhrzeitUndAkku.isNotEmpty()) {
            Text(
                text = uhrzeitUndAkku,
                color = MutedText.copy(alpha = 0.8f),
                fontSize = 11.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp, start = 36.dp, end = 36.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 26.dp, bottom = 64.dp, start = 14.dp, end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (pausiert) {
                Text(
                    text = stringResource(R.string.wear_paused_label),
                    color = Color(0xFFFBBF24),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = hf?.toString() ?: "–",
                    color = if (pausiert) MutedText else AccentGreen,
                    fontSize = if (zielSnapshot != null || hoehenmeterM > 0 || pausiert) 50.sp else 58.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = if (pausiert) MutedText else AccentGreen,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = stringResource(R.string.wear_hr_unit_bpm),
                        color = MutedText,
                        fontSize = 10.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatDuration((laufzeitMs / 1000).toInt()),
                    color = if (pausiert) MutedText else Color.White,
                    fontSize = 14.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                Text(
                    text = stringResource(R.string.wear_value_km, formatDistanceKm(distanzKm, sprache)),
                    color = if (pausiert) MutedText else Color.White,
                    fontSize = 14.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                Text(
                    text = stringResource(R.string.wear_value_kmh, formatTempo(tempoKmh, sprache)),
                    color = if (pausiert) MutedText else Color.White,
                    fontSize = 14.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hoehenmeterM > 0) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.wear_ascent_value, hoehenmeterM),
                    color = MutedText,
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            ziel?.let { zeile ->
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = zielText(zeile, sprache),
                    color = AccentGreen,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!stopBestaetigen) {
                RundKnopf(
                    durchmesser = LiveActionButtonSize,
                    hintergrund = AccentGreen,
                    onClick = {
                        if (phase == RecordingStatus.Phase.PAUSIERT) {
                            RecordingStatus.fortsetzen(context)
                        } else {
                            RecordingStatus.pausieren(context)
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (phase == RecordingStatus.Phase.PAUSIERT) {
                            Icons.Filled.PlayArrow
                        } else {
                            Icons.Filled.Pause
                        },
                        contentDescription = stringResource(
                            if (phase == RecordingStatus.Phase.PAUSIERT) {
                                R.string.wear_resume_cd
                            } else {
                                R.string.wear_pause_cd
                            },
                        ),
                        tint = OnAccentGreen,
                    )
                }

                RundKnopf(
                    durchmesser = LiveActionButtonSize,
                    hintergrund = MutedText.copy(alpha = 0.18f),
                    onClick = { stopBestaetigen = true },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = stringResource(R.string.wear_stop_cd),
                        tint = MutedText,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .height(LiveActionButtonSize)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFB91C1C))
                        .clickable(role = Role.Button) {
                            stopBestaetigen = false
                            RecordingStatus.stop(context)
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.wear_hr_stop_confirm),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * Die Zielzeile in der Sprache der Uhr: Zahl aus `:core` ([zielZeileZahl]),
 * Satz aus den Uhr-Ressourcen. Kein Text vom Telefon — anders als die
 * Abschlusszeilen folgt sie deshalb der Uhrsprache.
 */
@Composable
private fun zielText(zeile: ZielZeile, sprache: AppLanguage): String {
    val zahl = zielZeileZahl(zeile, sprache).orEmpty()
    return when (zeile) {
        is ZielZeile.WochenzielRest -> stringResource(R.string.wear_live_goal_week_rest, zahl)
        ZielZeile.WochenzielGeschafft -> stringResource(R.string.wear_live_goal_week_done)
        is ZielZeile.BestweiteRest -> stringResource(R.string.wear_live_goal_best_rest, zahl)
        ZielZeile.NeueBestweite -> stringResource(R.string.wear_live_goal_best_done)
    }
}

/**
 * Kurzer Abschluss: Endstand, ein Knopf zurueck zum Start.
 *
 * Hat das Telefon die Tour gespeichert und gemeldet, was sie gebracht hat
 * ([RecordingStatus.abschlussZeilen], hoechstens zwei fertige Saetze in der
 * Sprache der Telefon-App), stehen diese unter dem Endstand — klein, je
 * hoechstens zwei Zeilen, ohne Ueberschrift: Die Saetze sagen selbst, was sie
 * sind („Neue Bestweite: …"). Ohne Zeilen sieht der Bildschirm aus wie zuvor.
 * Weg sind sie mit „Zurueck zum Start" bzw. dem naechsten Start.
 */
@Composable
private fun EndeScreen() {
    val laufzeitMs by RecordingStatus.laufzeitMs.collectAsStateWithLifecycle()
    val distanzKm by RecordingStatus.distanzKm.collectAsStateWithLifecycle()
    val abschlussZeilen by RecordingStatus.abschlussZeilen.collectAsStateWithLifecycle()
    val lokal by RecordingStatus.lokaleZusammenfassung.collectAsStateWithLifecycle()
    val sprache = spracheDerKonfiguration()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 24.dp, bottom = 24.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = formatDuration(lokal?.durationS ?: (laufzeitMs / 1000).toInt()),
            color = Color.White,
            fontSize = 24.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        val endDistanz = lokal?.distanceKm ?: distanzKm
        Text(
            text = stringResource(R.string.wear_value_km, formatDistanceKm(endDistanz, sprache)),
            color = MutedText,
            fontSize = 15.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )

        if (lokal != null) {
            val detailParts = buildList {
                if (lokal!!.avgSpeedKmh > 0.0) {
                    add(stringResource(R.string.wear_value_kmh, formatDecimal(lokal!!.avgSpeedKmh, 1, sprache)))
                }
                if (lokal!!.ascentM > 0) {
                    add(stringResource(R.string.wear_ascent_value, lokal!!.ascentM))
                }
            }
            val avgHr = lokal!!.avgHrBpm
            if (detailParts.isNotEmpty() || avgHr != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (detailParts.isNotEmpty()) {
                        Text(
                            text = detailParts.joinToString(" · "),
                            color = Color.White,
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (avgHr != null) {
                        if (detailParts.isNotEmpty()) {
                            Text(text = " · ", color = MutedText, fontSize = 12.sp)
                        }
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = AccentGreen,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = avgHr.toString(),
                            color = Color.White,
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.wear_saved_on_watch),
                color = AccentGreen,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }

        if (abschlussZeilen.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            abschlussZeilen.forEach { zeile ->
                Text(
                    text = zeile,
                    color = Color.White,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(if (abschlussZeilen.isEmpty() && lokal == null) 18.dp else 10.dp))

        RundKnopf(
            durchmesser = LiveActionButtonSize,
            hintergrund = AccentGreen,
            onClick = { RecordingStatus.zurueckZumStart() },
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(R.string.wear_back_to_start_cd),
                tint = OnAccentGreen,
            )
        }
    }
}

/**
 * Ein runder, farbig gefuellter Knopf.
 *
 * Bewusst von Hand aus `Box`/`clip`/`background`/`clickable` gebaut statt
 * `androidx.wear.compose.material3.Button`/`IconButton`: Diese App braucht an
 * genau drei Stellen einen perfekten Kreis in einer fest vorgegebenen Farbe
 * (Start-Knopf, Pause/Weiter, Beenden) — mit dieser kleinen, selbst
 * kontrollierten Bauform ist das direkter als drei mal die Farb-Parameter
 * einer fremden Komponente zu treffen.
 */
@Composable
private fun RundKnopf(
    durchmesser: Dp,
    hintergrund: Color,
    onClick: () -> Unit,
    inhalt: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(durchmesser)
            .clip(CircleShape)
            .background(hintergrund)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        inhalt()
    }
}

/**
 * Die Sprache, in der die Ressourcen dieses Bildschirms gerade antworten —
 * aus der Konfiguration, die der Override aus [de.trailscape.wear.WearLocale]
 * bereits traegt. So passen Zahlformat (Komma/Punkt) und Texte immer
 * zusammen.
 */
@Composable
private fun spracheDerKonfiguration(): AppLanguage {
    val locale = LocalConfiguration.current.locales[0] ?: return AppLanguage.EN
    return languageOfTag(locale.toLanguageTag())
}

/** Tempo mit einer Nachkommastelle im Zahlformat der [sprache], „–" ohne Wert. */
internal fun formatTempo(kmh: Double?, sprache: AppLanguage): String =
    kmh?.let { formatDecimal(it, 1, sprache) } ?: "–"
