package de.trailscape.app.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.UiText
import de.trailscape.app.i18n.asString
import de.trailscape.app.indoor.IndoorGameAudio
import de.trailscape.app.ui.theme.tabular
import de.trailscape.core.OutdoorGameState
import de.trailscape.core.OutdoorGameToast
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
    // Der Zustand ueberlebt den Tab-Wechsel: Was beim Erscheinen schon gezaehlt
    // war, ist erklungen und darf bei der Rueckkehr nicht noch einmal klingen.
    var gehoerterToast by remember { mutableIntStateOf(state.toastCounter) }
    LaunchedEffect(state.toastCounter) {
        val neu = state.toastCounter > gehoerterToast
        gehoerterToast = state.toastCounter
        // Ohne sichtbaren Toast (nachgerechnete Punkte) kein Ton.
        if (neu && state.toastEvent != null) {
            IndoorGameAudio.playTileConqueredChime()
        }
    }

    val formats = LocalAppFormats.current
    val pillCd = stringResource(
        R.string.map_outdoor_pill_cd,
        state.sessionXp,
        state.newTilesConquered,
        state.sessionDrops,
    )
    val toastText = outdoorToastText(state)?.asString()

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Kompakte XP + Gebiete-Pille
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xE60F172A))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp)
                .clearAndSetSemantics { contentDescription = pillCd },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "+${state.sessionXp} XP",
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = Color(0xFFFC6719),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Text(
                text = "\uD83D\uDDFA\uFE0F +${state.newTilesConquered}",
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = Color(0xFF38BDF8),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text(
                text = "+${state.sessionDrops} \uD83D\uDCA7",
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = Color(0xFFE2E8F0),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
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
                    .widthIn(max = 320.dp)
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xEB7F1D1D))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.map_outdoor_climb_boss),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFDE047),
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "+${state.climbGainM.roundToInt()} m · ${formats.decimal(state.climbGradePct, 1)}%",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall.tabular(),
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
            visible = toastText != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEB15803D))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = toastText.orEmpty(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Loest den strukturierten Outdoor-Toast lokalisiert auf (getestet ohne Compose). */
internal fun outdoorToastText(state: OutdoorGameState): UiText? = when (val event = state.toastEvent) {
    is OutdoorGameToast.NewArea ->
        UiText.Res(R.string.map_outdoor_toast_new_area, listOf(event.xp, event.areaNumber))
    is OutdoorGameToast.DistanceMilestone ->
        UiText.Res(R.string.map_outdoor_toast_km, listOf(event.xp, event.km))
    null -> state.recentToast?.takeIf { it.isNotBlank() }?.let { UiText.Plain(it) }
}
