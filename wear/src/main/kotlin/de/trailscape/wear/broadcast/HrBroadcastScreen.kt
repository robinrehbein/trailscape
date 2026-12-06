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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import de.trailscape.wear.R
import de.trailscape.wear.ui.theme.AccentGreen
import de.trailscape.wear.ui.theme.LiveActionButtonSize
import de.trailscape.wear.ui.theme.MutedText

/**
 * Minimaler Vollbild-Schirm waehrend des eigenstaendigen BLE-Pulssendens:
 * Bluetooth-Status oben, grosser Puls in der Mitte, runder Stop-Knopf unten.
 */
@Composable
fun HrBroadcastScreen() {
    val context = LocalContext.current
    val phase by HeartRateBroadcastStatus.phase.collectAsStateWithLifecycle()
    val bpm by HeartRateBroadcastStatus.aktuelleHfBpm.collectAsStateWithLifecycle()
    val sensorKontakt by HeartRateBroadcastStatus.sensorKontakt.collectAsStateWithLifecycle()
    val geraetName by HeartRateBroadcastStatus.verbundenesGeraetName.collectAsStateWithLifecycle()
    val fehler by HeartRateBroadcastStatus.fehler.collectAsStateWithLifecycle()

    if (phase == HeartRateBroadcastStatus.Phase.FEHLER) {
        BroadcastFehlerScreen(
            fehler = fehler,
            onZurueck = { HeartRateBroadcastStatus.zurueckZumStart() },
        )
        return
    }

    val verbunden = phase == HeartRateBroadcastStatus.Phase.VERBUNDEN
    val statusText = when (phase) {
        HeartRateBroadcastStatus.Phase.STARTET -> stringResource(R.string.wear_hr_status_starting)
        HeartRateBroadcastStatus.Phase.VERBUNDEN -> {
            if (!geraetName.isNullOrBlank()) {
                stringResource(R.string.wear_hr_status_connected_named, geraetName!!)
            } else {
                stringResource(R.string.wear_hr_status_connected)
            }
        }

        else -> stringResource(R.string.wear_hr_status_waiting)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 18.dp, bottom = 58.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            ) {
                Icon(
                    imageVector = if (verbunden) Icons.Filled.BluetoothConnected else Icons.Filled.Bluetooth,
                    contentDescription = null,
                    tint = if (verbunden) AccentGreen else MutedText,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = statusText,
                    color = if (verbunden) AccentGreen else MutedText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = bpm?.toString() ?: "–",
                color = if (bpm != null) AccentGreen else MutedText,
                fontSize = 68.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )

            Text(
                text = if (sensorKontakt == false) {
                    stringResource(R.string.wear_hr_no_contact)
                } else {
                    stringResource(R.string.wear_hr_unit_bpm)
                },
                color = MutedText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .size(LiveActionButtonSize)
                .clip(CircleShape)
                .background(MutedText.copy(alpha = 0.18f))
                .clickable(role = Role.Button) { HeartRateBroadcastStatus.stop(context) },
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

@Composable
private fun BroadcastFehlerScreen(
    fehler: String?,
    onZurueck: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 24.dp),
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
