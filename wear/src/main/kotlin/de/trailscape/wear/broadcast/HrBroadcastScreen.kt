package de.trailscape.wear.broadcast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import de.trailscape.core.formatDuration
import de.trailscape.wear.R
import de.trailscape.wear.ui.theme.AccentGreen
import de.trailscape.wear.ui.theme.LiveActionButtonSize
import de.trailscape.wear.ui.theme.MutedText
import kotlinx.coroutines.delay

/**
 * Minimaler Vollbild-Schirm waehrend des eigenstaendigen BLE-Pulssendens:
 * Bluetooth-Status (inkl. Uhrenname im Pairing-Zustand) oben, grosser Puls
 * samt Laufzeit/Akku in der Mitte, zweistufiger Stop-Knopf unten (Schutz
 * gegen versehentliche Schweiss-Taps mitten im Zwift-Training).
 */
@Composable
fun HrBroadcastScreen() {
    val context = LocalContext.current
    val phase by HeartRateBroadcastStatus.phase.collectAsStateWithLifecycle()
    val bpm by HeartRateBroadcastStatus.aktuelleHfBpm.collectAsStateWithLifecycle()
    val sensorKontakt by HeartRateBroadcastStatus.sensorKontakt.collectAsStateWithLifecycle()
    val sensorVeraltet by HeartRateBroadcastStatus.sensorVeraltet.collectAsStateWithLifecycle()
    val geraeteAnzahl by HeartRateBroadcastStatus.verbundeneGeraeteAnzahl.collectAsStateWithLifecycle()
    val geraetName by HeartRateBroadcastStatus.verbundenesGeraetName.collectAsStateWithLifecycle()
    val eigenerName by HeartRateBroadcastStatus.eigenerGeraeteName.collectAsStateWithLifecycle()
    val dauerSekunden by HeartRateBroadcastStatus.dauerSekunden.collectAsStateWithLifecycle()
    val akkuProzent by HeartRateBroadcastStatus.akkuProzent.collectAsStateWithLifecycle()
    val fehler by HeartRateBroadcastStatus.fehler.collectAsStateWithLifecycle()

    if (phase == HeartRateBroadcastStatus.Phase.FEHLER) {
        BroadcastFehlerScreen(
            fehler = fehler,
            onZurueck = { HeartRateBroadcastStatus.zurueckZumStart() },
        )
        return
    }

    var stopBestaetigen by remember { mutableStateOf(false) }
    LaunchedEffect(stopBestaetigen) {
        if (stopBestaetigen) {
            delay(STOP_BESTAETIGUNG_MS)
            stopBestaetigen = false
        }
    }

    val verbunden = phase == HeartRateBroadcastStatus.Phase.VERBUNDEN
    val statusText = when (phase) {
        HeartRateBroadcastStatus.Phase.STARTET -> stringResource(R.string.wear_hr_status_starting)
        HeartRateBroadcastStatus.Phase.VERBUNDEN -> when {
            geraeteAnzahl > 1 -> stringResource(R.string.wear_hr_status_connected_multi, geraeteAnzahl)
            !geraetName.isNullOrBlank() -> stringResource(R.string.wear_hr_status_connected_named, geraetName!!)
            else -> stringResource(R.string.wear_hr_status_connected)
        }

        else -> stringResource(R.string.wear_hr_status_waiting)
    }

    val hinweisText = when {
        sensorVeraltet -> stringResource(R.string.wear_hr_acquiring)
        sensorKontakt == false -> stringResource(R.string.wear_hr_no_contact)
        else -> stringResource(R.string.wear_hr_unit_bpm)
    }

    val akku = akkuProzent
    val akkuText = akku?.let { stringResource(R.string.wear_battery_pct, it) }
    val metaZeile = buildString {
        if (dauerSekunden > 0L) {
            append(formatDuration(dauerSekunden.toInt()))
        }
        if (akkuText != null) {
            if (isNotEmpty()) append(" · ")
            append(akkuText)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 22.dp, bottom = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 30.dp),
            ) {
                Icon(
                    imageVector = if (verbunden) Icons.Filled.BluetoothConnected else Icons.Filled.Bluetooth,
                    contentDescription = null,
                    tint = if (verbunden) AccentGreen else MutedText,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = statusText,
                    color = if (verbunden) AccentGreen else MutedText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (phase == HeartRateBroadcastStatus.Phase.WARTET && !eigenerName.isNullOrBlank()) {
                Text(
                    text = eigenerName!!,
                    color = MutedText.copy(alpha = 0.78f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 1.dp),
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = bpm?.toString() ?: "–",
                color = if (bpm != null) AccentGreen else MutedText,
                fontSize = 64.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )

            Text(
                text = hinweisText,
                color = if (sensorKontakt == false || sensorVeraltet) Color(0xFFFBBF24) else MutedText,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )

            if (metaZeile.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = metaZeile,
                    color = MutedText.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        }

        if (stopBestaetigen) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .height(LiveActionButtonSize)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFB91C1C))
                    .clickable(role = Role.Button) {
                        stopBestaetigen = false
                        HeartRateBroadcastStatus.stop(context)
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
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .size(LiveActionButtonSize)
                    .clip(CircleShape)
                    .background(MutedText.copy(alpha = 0.18f))
                    .clickable(role = Role.Button) { stopBestaetigen = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Stop,
                    contentDescription = stringResource(R.string.wear_stop_cd),
                    tint = MutedText,
                )
            }
        }
    }
}

@Composable
private fun BroadcastFehlerScreen(
    fehler: String?,
    onZurueck: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = fehler.orEmpty(),
            color = MutedText,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .size(LiveActionButtonSize)
                .clip(CircleShape)
                .background(MutedText.copy(alpha = 0.18f))
                .clickable(role = Role.Button, onClick = onZurueck),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.wear_back_to_start_cd),
                tint = Color.White,
            )
        }
    }
}

private const val STOP_BESTAETIGUNG_MS = 3_000L
