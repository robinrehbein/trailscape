package de.trailscape.app.ui.more

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.trailscape.app.R
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.i18n.UiText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.ui.components.OneUiDialog
import de.trailscape.app.reminder.ReminderScheduler
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.components.NoticeBox
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.map.hasNotificationPermission
import de.trailscape.app.ui.theme.LocalSignalColors
import de.trailscape.core.ReminderSettings
import de.trailscape.core.reminderNudgeAfterDays
import java.time.LocalTime

/**
 * Einstellungen der lokalen Erinnerungen — drei Anlaesse, jeder einzeln
 * abschaltbar, ab Werk alle aus.
 *
 * Kein Vorbild im Dart-Original: Die Flutter-App hatte keinerlei geplante
 * Hintergrundarbeit. Was die Schalter ausloesen, steht in
 * [de.trailscape.app.reminder.ReminderScheduler]; **was** dann gemeldet wird,
 * entscheidet `:core` ([de.trailscape.core.dueReminder]).
 *
 * ## Zwei Uhrzeiten, drei Schalter
 * Der Anstupser bekommt bewusst keine eigene Uhrzeit — er haengt an der
 * Morgen-Uhrzeit der Tageseinheit (siehe
 * [ReminderSettings.dailySessionTime]). Eine dritte Zeitangabe fuer eine
 * Meldung, die ohnehin nur alle paar Tage kommt, waere Bedienflaeche ohne
 * Gewinn. Die Uhrzeit bleibt deshalb auch dann bedienbar, wenn nur der
 * Anstupser eingeschaltet ist.
 *
 * ## Die Berechtigung wird hier angefragt
 * Ab Android 13 braucht jede Benachrichtigung `POST_NOTIFICATIONS`. Bisher
 * fragte nur der Start einer Aufzeichnung danach (`ui/map`) — wer nie
 * aufzeichnete, konnte die Erinnerungen einschalten und bekam nie eine. Der
 * Hinweis samt Knopf unten holt die Freigabe deshalb dort, wo sie gebraucht
 * wird; das Muster stammt aus [OfflineRoutingCardContent], die es fuer die
 * Ortung ebenso macht.
 *
 * ## Speichern und Umplanen in einem Schritt
 * Jede Aenderung geht sofort an [AppViewModel.setReminderSettings] (Speichern)
 * **und** an [ReminderScheduler.reschedule] (naechster Termin) — mit demselben
 * Wert, nicht ueber einen erneuten Lesevorgang. Es gibt keinen
 * „Speichern"-Knopf: Ein Schalter, der erst nach einer Bestaetigung gilt, ist
 * in einer Einstellungsliste eine Falle.
 *
 * Der Inhalt der Seite „Erinnerungen" der Einstellungen (siehe
 * `MoreScreen.kt`); deren Listenzeile nennt, was gerade eingeschaltet ist.
 */
@Composable
fun ReminderCardContent(appViewModel: AppViewModel) {
    val context = LocalContext.current
    val settings by appViewModel.reminderSettings.collectAsStateWithLifecycle()

    // Welche der beiden Uhrzeiten gerade im Dialog steht; `null` = kein Dialog.
    var editingName by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = editingName?.let { name -> ReminderTime.entries.firstOrNull { it.name == name } }

    // Eigener Zustand statt eines direkten Aufrufs im Rumpf: Die Antwort des
    // Systemdialogs loest von sich aus keine Recomposition aus — ohne diesen
    // Wert bliebe der Hinweis auch nach dem Erlauben stehen.
    var permissionGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted || hasNotificationPermission(context)
        if (!granted) {
            appViewModel.showMessage(UiText.Res(R.string.more_reminder_permission_denied_status))
        }
    }

    fun apply(next: ReminderSettings) {
        appViewModel.setReminderSettings(next)
        ReminderScheduler.reschedule(context, next)
    }

    SettingsHint(stringResource(R.string.more_reminder_hint))
    Spacer(modifier = Modifier.height(8.dp))

    SettingsSwitchRow(
        title = stringResource(R.string.more_reminder_daily_title),
        subtitle = stringResource(R.string.more_reminder_daily_hint),
        checked = settings.dailySessionEnabled,
        onCheckedChange = { apply(settings.copy(dailySessionEnabled = it)) },
    )
    ReminderTimeRow(
        label = stringResource(R.string.more_reminder_daily_time_label),
        time = settings.dailySessionTime,
        enabled = settings.dailySessionEnabled || settings.nudgeEnabled,
        onClick = { editingName = ReminderTime.DAILY.name },
    )

    // Haarlinie zwischen den drei Anlassen (One-UI-Einstellungsliste):
    // Schalter und zugehoerige Uhrzeit bilden eine Gruppe und bleiben
    // ungetrennt.
    HorizontalDivider()

    SettingsSwitchRow(
        title = stringResource(R.string.more_reminder_weekly_title),
        subtitle = stringResource(R.string.more_reminder_weekly_hint),
        checked = settings.weeklyReviewEnabled,
        onCheckedChange = { apply(settings.copy(weeklyReviewEnabled = it)) },
    )
    ReminderTimeRow(
        label = stringResource(R.string.more_reminder_weekly_time_label),
        time = settings.weeklyReviewTime,
        enabled = settings.weeklyReviewEnabled,
        onClick = { editingName = ReminderTime.WEEKLY.name },
    )

    HorizontalDivider()

    SettingsSwitchRow(
        title = stringResource(R.string.more_reminder_nudge_title),
        subtitle = pluralStringResource(
            R.plurals.more_reminder_nudge_hint_count,
            reminderNudgeAfterDays,
            reminderNudgeAfterDays,
        ),
        checked = settings.nudgeEnabled,
        onCheckedChange = { apply(settings.copy(nudgeEnabled = it)) },
    )

    // Ein Schalter, der sich einschalten laesst und danach nichts tut, ist
    // eine Falle — und die Benachrichtigungs-Berechtigung war die einzige
    // der App, die nirgends dort angefragt wurde, wo man sie braucht (sie
    // kam nur nebenbei beim Start einer Aufzeichnung). Deshalb steht hier
    // derselbe Anfrageknopf wie in `OfflineRoutingCard` bei der Ortung:
    // erklaeren, was fehlt, und es an Ort und Stelle erledigen.
    if (settings.anyEnabled && !permissionGranted) {
        Spacer(modifier = Modifier.height(12.dp))
        NoticeBox(
            icon = Icons.Filled.Info,
            color = LocalSignalColors.current.warning,
            text = stringResource(R.string.more_reminder_permission_notice),
        )
        Spacer(modifier = Modifier.height(8.dp))
        TrailscapePrimaryButton(
            onClick = {
                // Ab Android 13 gibt es die Laufzeit-Berechtigung; darunter
                // sind Benachrichtigungen ohne Nachfrage erlaubt und der
                // Zweig hier wird nie erreicht (siehe
                // `hasNotificationPermission`).
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        ) { Text(stringResource(R.string.more_reminder_permission_action)) }
    }

    editing?.let { target ->
        val initial = when (target) {
            ReminderTime.DAILY -> settings.dailySessionTime
            ReminderTime.WEEKLY -> settings.weeklyReviewTime
        }
        ReminderTimeDialog(
            initial = initial,
            onDismiss = { editingName = null },
            onConfirm = { picked ->
                editingName = null
                apply(
                    when (target) {
                        ReminderTime.DAILY -> settings.copy(dailySessionTime = picked)
                        ReminderTime.WEEKLY -> settings.copy(weeklyReviewTime = picked)
                    },
                )
            },
        )
    }
}

/** Welche der beiden Uhrzeiten gerade bearbeitet wird. */
private enum class ReminderTime { DAILY, WEEKLY }

/** Zeile „Uhrzeit … 07:00" — die Zeit selbst ist der Knopf zum Dialog. */
@Composable
private fun ReminderTimeRow(
    label: String,
    time: LocalTime,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClick, enabled = enabled) {
            Text(text = LocalAppFormats.current.time(time))
        }
    }
}

/**
 * Uhrzeit-Dialog. Bewusst [TimeInput] (Ziffernfelder) statt der runden
 * Uhr-Auswahl: Der Dialog steht in einer Liste von Einstellungen, und die
 * Uhr braucht im Dialog mehr Hoehe, als auf kleinen Geraeten
 * uebrig ist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimeDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )

    OneUiDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.more_reminder_time_dialog_title)) },
        text = { TimeInput(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.more_reminder_time_dialog_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) }
        },
    )
}
