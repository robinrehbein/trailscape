package de.trailscape.app.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.core.OutdoorGameState
import kotlin.math.roundToInt

/**
 * Live-RPG-Overlay fuer die Outdoor-Aufzeichnung auf dem Karten-Screen:
 *  * Schwebende XP- & Fog-of-War-Kachel-Pille (`+XP · +N Gebiete`)
 *  * Boss-Anstieg-Leiste bei steilen Anstiegen (>= 3,5 %)
 *  * Animierter Toast + Soundeffekt bei Gebiets-Eroberung
 */
@Composable
fun OutdoorGameOverlay(
    state: OutdoorGameState,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(state.toastCounter) {
        if (state.toastCounter > 0) {
            IndoorGameAudio.playTileConqueredChime()
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Kompakte XP + Gebiete-Pille
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xD90F172A))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "+${state.sessionXp} XP",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFFC6719),
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "\uD83D\uDDFA\uFE0F +${state.newTilesConquered}",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF38BDF8),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "+${state.sessionDrops} \uD83D\uDCA7",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFE2E8F0),
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Boss-Anstieg-Leiste bei >= 3.5% Steigung
        AnimatedVisibility(
            visible = state.inClimbBoss,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE67F1D1D))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.map_outdoor_climb_boss),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFDE047),
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "+${state.climbGainM.roundToInt()} m · ${"%.1f".format(state.climbGradePct)}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val bossFill = (state.climbGainM / 100.0).toFloat().coerceIn(0.08f, 1f)
                LinearProgressIndicator(
                    progress = { bossFill },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Color(0xFFFDE047),
                    trackColor = Color(0x55FFFFFF),
                )
            }
        }

        // Gebiets-Eroberungs-Toast
        AnimatedVisibility(
            visible = state.recentToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEB15803D))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = state.recentToast.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
