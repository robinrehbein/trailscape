package de.trailscape.app.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalCoreTexts
import de.trailscape.app.ui.TrainingInsights
import de.trailscape.app.ui.components.AtlasCard
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.theme.CardPadding
import de.trailscape.core.formatHours
import de.trailscape.core.weeklyLoadCapText
import kotlin.math.roundToInt

/**
 * Karte „Belastung dieser Woche": Wochenlast, Zielwert (Last-Budget, Stunden)
 * und Empfehlung zur Entlastungswoche.
 *
 * ## Warum nicht „Diese Woche"
 * So hiess einmal auch die Wochenkarte der Startseite — und die zeigte etwas
 * anderes: gefahrene gegen geplante **Kilometer** der Planwoche (heute steckt
 * das in `PlanOutlookCard`, `ui/today/TodayCards.kt`). Hier geht es um
 * **Last** (7-Tage-Summe, Zielwert, Deload), also um eine ganz andere Zahl. Der
 * Titel nennt deshalb, worum es geht, statt eine Zeitspanne zu benennen, die
 * beide teilen.
 *
 * ## Ihr Platz: eine Ebene tiefer, unter „Alle Werte"
 * Seit dem Redesign „Klartext" (`docs/design/prototyp-klartext.html`) steht
 * sie nicht mehr im Trainings-Tab selbst, sondern im Blatt „Deine Form"
 * ([FormSheet]) hinter „Alle Werte": Wochenlast, Zielwert und
 * Entlastungswoche sind Detailwerte, die man nachschlaegt, nicht die
 * Tagesauskunft. Verloren geht nichts.
 *
 * Port von `_buildWeekCard` (`lib/screens/training_screen.dart`).
 *
 * [onOpenMore] wird nur fuer den Zeitbudget-Hinweis gebraucht: Das
 * Dart-Original nennt dort nur den „Mehr-Tab" im Text, ohne eigene Aktion.
 * Da [de.trailscape.app.ui.AppViewModel.requestTab] genau dafuer existiert
 * (und der Auftrag explizit „requestTab zu Mehr/Karte" als Beispiel nennt),
 * ist der Hinweistext hier zusaetzlich antippbar — bewusste, kleine
 * Verbesserung ueber das Original hinaus, der Text selbst bleibt identisch.
 */
@Composable
fun WeekCard(insights: TrainingInsights, onOpenMore: () -> Unit) {
    val coreTexts = LocalCoreTexts.current
    val theme = MaterialTheme.colorScheme
    val deload = insights.deload
    val target = insights.weeklyTarget
    val reference = insights.fourWeekMeanWeeklyLoad
    val weeklyHours = insights.profile.weeklyHours

    var budgetText: String? = null
    var budgetClickable = false
    if (target != null && !deload.recommended) {
        val hours = formatHours(target.estimatedHours, coreTexts)
        // Die Umrechnung Last → Stunden unterstellt eine gemischte Woche
        // (≈ 58 Last je Fahrstunde, siehe `weeklyLoadPerHour` in :core) und
        // haengt ausserdem an derselben geschaetzten Schwellenleistung wie die
        // Lastwerte selbst. Beides gehoert in den Satz, sonst liest sich die
        // Zahl wie eine Planvorgabe.
        if (weeklyHours != null && weeklyHours > 0) {
            budgetText = stringResource(
                R.string.training_week_budget_hint,
                hours,
                formatHours(weeklyHours, coreTexts),
            )
        } else {
            budgetText = stringResource(R.string.training_week_budget_missing_hint, hours)
            budgetClickable = true
        }
    }

    var deloadText: String = deload.detail
    if (deload.recommended && reference != null && reference > 0) {
        val low = (reference * (1 - deload.volumeReductionHigh)).roundToInt()
        val high = (reference * (1 - deload.volumeReductionLow)).roundToInt()
        deloadText = stringResource(
            R.string.training_week_deload_range,
            deload.detail,
            low,
            high,
            reference.roundToInt(),
        )
    }

    AtlasCard {
        Column(modifier = Modifier.padding(CardPadding)) {
            Text(stringResource(R.string.training_week_title), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FigureText(
                    insights.weeklyLoad.roundToInt().toString(),
                    stringResource(R.string.training_week_load_label),
                )
                if (reference != null) {
                    FigureText(reference.roundToInt().toString(), stringResource(R.string.training_week_average_label))
                }
                if (target != null && !deload.recommended) {
                    FigureText(
                        target.weeklyLoad.roundToInt().toString(),
                        stringResource(R.string.training_week_target_label),
                        color = trainingGood,
                    )
                    FigureText(
                        stringResource(R.string.common_value_hours, formatHours(target.estimatedHours, coreTexts)),
                        if (weeklyHours != null && weeklyHours > 0) {
                            stringResource(R.string.training_week_time_budget_label, formatHours(weeklyHours, coreTexts))
                        } else {
                            stringResource(R.string.training_week_time_estimated_label)
                        },
                    )
                }
            }

            if (budgetText != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = budgetText,
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.onSurfaceVariant,
                    modifier = if (budgetClickable) {
                        Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onOpenMore)
                    } else {
                        Modifier
                    },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            NoticeBox(
                icon = if (deload.recommended) TrainingWarningIcon else Icons.Outlined.CheckCircle,
                color = if (deload.recommended) trainingWarning else trainingGood,
                // `deload.title` kommt aus `:core` und sagt im Nicht-Fall noch
                // „Kein Deload nötig" — ein Anglizismus, den `:core` (Tests,
                // andere Aufrufer) nicht verlieren soll. Der Ja-Fall dort
                // heisst bereits „Entlastungswoche empfohlen"; wir spiegeln
                // dieselbe Uebersetzung hier lokal ueber das Flag, ohne den
                // Text zu parsen.
                title = if (deload.recommended) deload.title else stringResource(R.string.training_week_no_deload_title),
                text = deloadText,
            )

            for (trigger in deload.triggers) {
                Text(
                    text = "· $trigger",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            for (warning in deload.warnings) {
                Text(
                    text = "· $warning",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (target != null && !deload.recommended) {
                for (cap in target.caps) {
                    Text(
                        text = "· ${weeklyLoadCapText(cap, target, coreTexts)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}
