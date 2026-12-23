package de.trailscape.app.ui.more

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import de.trailscape.app.R
import de.trailscape.app.data.AppServices
import de.trailscape.app.data.BackupRestoreResult
import de.trailscape.app.data.ErfolgeStore
import de.trailscape.app.data.trailscapePrefs
import de.trailscape.app.i18n.UiText
import de.trailscape.app.indoor.ClimbBestStore
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.UNREADABLE_FILE_MESSAGE
import de.trailscape.app.ui.components.TrailscapePrimaryButton
import de.trailscape.app.ui.components.TrailscapeSecondaryButton
import de.trailscape.app.ui.withCause
import de.trailscape.core.BackupData
import de.trailscape.core.DiagEvent
import de.trailscape.core.DiagLog
import de.trailscape.core.FormatException
import de.trailscape.core.backupFileName
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * „Daten & Backup"-Karte — Port von `_buildDataBackupCard()` (und den
 * zugehoerigen `_exportBackup`/`_importBackup`/`_importGpxFile`-Methoden) aus
 * `lib/screens/more_screen.dart`, erweitert um FIT- und Archiv-Import (kein
 * Dart-Vorbild — siehe `:core`, `Fit.kt`/`BulkImport.kt`).
 *
 * Nutzt das Storage Access Framework statt `file_picker`/`share_plus`: Export
 * geht ueber [ActivityResultContracts.CreateDocument] (Nutzerin waehlt den
 * Speicherort direkt, kein Zwischenschritt ueber ein Share-Sheet noetig),
 * Import ueber [ActivityResultContracts.OpenDocument]. Der Datei-Import
 * („Touren importieren", Mehrfachauswahl) ist dieselbe Aktion wie im Verlauf
 * (siehe `ui/ActivityImportAction.kt`).
 *
 * ## Archiv-Import
 * „Archiv importieren (ZIP)" ist die Aktion aus `ArchiveImportAction.kt`
 * ([rememberArchiveImportAction]); Ablauf und die Entscheidung gegen einen
 * Abbrechen-Knopf stehen dort.
 *
 * Die Aktions-Buttons tragen inzwischen Icons (anders als vorher: `:app` band
 * damals nur `material-icons-core` ein, dessen kleiner Symbolsatz weder ein
 * Save- noch ein Routen-Symbol enthielt). Seit `material-icons-extended`
 * eingebunden ist, stehen beide zur Verfuegung.
 *
 * Der Inhalt der Seite „Backup" der Einstellungen (siehe
 * `MoreScreen.kt`).
 *
 * ## Letzte Sicherung
 * Ein erfolgreicher Export merkt sich seinen Zeitpunkt ([lastBackupAt]); die
 * Listenzeile zeigt daraus „Zuletzt: 12.9." oder — in der Warnfarbe — „Noch
 * nie gesichert". Die App ist local-first: Ohne Sync-Server ist diese Datei
 * die einzige Kopie der Touren ausserhalb des Telefons.
 */
@Composable
fun BackupCardContent(appViewModel: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                writeBackupFile(context, uri, appViewModel)
                setLastBackupAt(context, System.currentTimeMillis())
                appViewModel.showMessage(UiText.Res(R.string.more_backup_exported_status))
            } catch (e: Exception) {
                // Verstaendlicher Satz zuerst, technische Ursache nur in
                // Klammern — siehe ui/ErrorText.kt.
                appViewModel.showMessage(
                    withCause(context.getString(R.string.more_backup_write_error), e),
                )
            } finally {
                busy = false
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Nicht im Scope der Karte: Wer waehrend des Imports weiterblaettert
        // oder das Geraet dreht, soll ihn weder abbrechen noch das Ergebnis
        // verpassen. Der Anbieter wird deshalb ueber den App-Context geoeffnet.
        val resolver = context.applicationContext.contentResolver
        val readError = context.getString(R.string.more_backup_read_error)
        appViewModel.viewModelScope.launch {
            busy = true
            try {
                val result = appViewModel.restoreBackupRides {
                    resolver.openInputStream(uri) ?: throw FormatException(UNREADABLE_FILE_MESSAGE)
                }
                val data = result.data
                if (data == null) {
                    DiagLog.shared.log(
                        DiagEvent.BACKUP_IMPORT_FAILED,
                        count = result.savedIds.size.toLong(),
                        error = result.error,
                    )
                    appViewModel.showMessage(backupImportAbortedMessage(result, readError))
                    return@launch
                }
                DiagLog.shared.log(DiagEvent.BACKUP_IMPORT_OK, count = result.savedIds.size.toLong())
                val rest = runCatching { restoreBesidesRides(appViewModel, data) }
                rest.exceptionOrNull()?.let { error ->
                    if (error is CancellationException) throw error
                    DiagLog.shared.log(DiagEvent.BACKUP_IMPORT_FAILED, error = error)
                }
                val message = backupImportMessage(
                    imported = result.savedIds.size,
                    skipped = result.alreadyPresent,
                    profileRestored = rest.isSuccess && data.profile != null,
                    unreadable = result.unreadable,
                )
                appViewModel.showMessage(
                    if (rest.isSuccess) message else UiText.Res(R.string.more_backup_imported_rest_failed, listOf(message)),
                )
            } finally {
                busy = false
            }
        }
    }

    // Der Tour-Import (GPX/FIT und ZIP-Archive) liegt seit dem Umbau nach der
    // Seitenkarte allein im Verlauf („+"): Touren kommen dort hinein, wo sie
    // danach liegen. Diese Seite ist nur noch das Backup.
    SettingsHint(stringResource(R.string.more_backup_hint))
    Spacer(modifier = Modifier.height(8.dp))
    // Ehrlicher Hinweis statt Modal-Dialog: Die Export-Datei ist bewusst
    // unverschluesseltes Klartext-JSON (lesbar, importierbar, zukunftssicher) —
    // aber genau deshalb muss hier stehen, was drinsteckt, BEVOR jemand sie
    // per Mail oder Cloud weiterreicht. Siehe PRIVACY.md, Abschnitt 7.
    SettingsHint(stringResource(R.string.more_backup_privacy_hint))
    Spacer(modifier = Modifier.height(12.dp))

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TrailscapePrimaryButton(
            onClick = { exportLauncher.launch(backupFileName(LocalDate.now())) },
            enabled = !busy,
        ) {
            Icon(
                Icons.Filled.Save,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.more_backup_export_action))
        }
        TrailscapeSecondaryButton(
            onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
            enabled = !busy,
        ) {
            Icon(
                Icons.Filled.Upload,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.more_backup_import_action))
        }
    }

    if (busy) {
        Spacer(modifier = Modifier.height(12.dp))
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        )
    }
}

/** Uebernimmt alles ausser den Touren; wirft, wenn sich etwas nicht speichern liess. */
private suspend fun restoreBesidesRides(appViewModel: AppViewModel, data: BackupData) {
    data.profile?.let { appViewModel.setProfile(it) }
    data.yearGoal?.let { appViewModel.restoreYearGoal(it) }
    // Bestzeiten an Anstiegen (Indoor-Bergwertung): je Anstieg gewinnt die schnellere Zeit.
    withContext(Dispatchers.IO) { ClimbBestStore.merge(AppServices.keyValueStore, data.climbBests) }
    // Erfolge: zusammengefuehrt, nie ueberschrieben (`docs/erfolge.md`).
    data.progress?.let { ErfolgeStore.shared.restore(it) }
    data.avatar?.let { appViewModel.restoreAvatar(it) }
    // Raeder, Notizen, eigene Workouts, Spielstand: fuellt nur, was hier fehlt.
    appViewModel.restoreBackupExtras(data.extras)
}

/**
 * Die Meldung nach einem Backup-Import: „3 Touren importiert, 1 übersprungen
 * · 1 nicht lesbar · Profil übernommen". Die Zahl der Touren bestimmt die
 * Pluralform; die uebrigen Teile haengen hinten an, wenn es sie gibt.
 */
internal fun backupImportMessage(
    imported: Int,
    skipped: Int,
    profileRestored: Boolean,
    unreadable: Int = 0,
): UiText {
    var message: UiText = if (skipped > 0) {
        UiText.Plural(R.plurals.more_backup_imported_skipped_count, imported, listOf(imported, skipped))
    } else {
        UiText.Plural(R.plurals.more_backup_imported_count, imported)
    }
    if (unreadable > 0) {
        message = UiText.Res(R.string.more_backup_imported_with_unreadable, listOf(message, unreadable))
    }
    return if (profileRestored) UiText.Res(R.string.more_backup_imported_with_profile, listOf(message)) else message
}

/**
 * Die Meldung nach einem abgebrochenen Import. Sind schon Touren gespeichert,
 * nennt sie deren Zahl; sonst sagt sie, woran es lag.
 *
 * @param readError Satz fuer „Datei nicht lesbar", an den die Ursache kommt.
 */
internal fun backupImportAbortedMessage(result: BackupRestoreResult, readError: String): UiText {
    val saved = result.savedIds.size
    val error = result.error
    return when {
        result.saveFailed && saved > 0 -> UiText.Plural(R.plurals.more_backup_partial_save_count, saved)
        result.saveFailed -> UiText.Res(R.string.more_backup_save_error)
        saved > 0 -> UiText.Plural(R.plurals.more_backup_partial_read_count, saved)
        error is OutOfMemoryError -> UiText.Res(R.string.more_backup_memory_error)
        error is FormatException -> UiText.Plain(error.message ?: UNREADABLE_FILE_MESSAGE)
        else -> UiText.Plain(withCause(readError, error))
    }
}

/**
 * Schreibt das Backup-JSON **streamend** in das vom SAF gewaehlte Ziel: Tour
 * fuer Tour ueber [AppViewModel.writeBackup] geladen und geschrieben — der
 * Gesamtdump entsteht nie als ein String im Speicher (frueher hielt
 * `buildBackupJson` bei grossen Bestaenden hunderte MB fest). Laeuft auf
 * [Dispatchers.IO].
 */
private suspend fun writeBackupFile(
    context: Context,
    uri: Uri,
    appViewModel: AppViewModel,
) = withContext(Dispatchers.IO) {
    context.contentResolver.openOutputStream(uri)?.use { stream ->
        java.io.BufferedWriter(java.io.OutputStreamWriter(stream, Charsets.UTF_8)).use { writer ->
            appViewModel.writeBackup(writer)
        }
    } ?: throw IllegalStateException(context.getString(R.string.more_backup_file_write_error))
}

/** Schluessel des Zeitpunkts der letzten erfolgreichen Sicherung (Long, Epoch-ms). */
internal const val PREF_LAST_BACKUP_AT = "trailscape.backup.lastExportAtMs"

/** Wann zuletzt erfolgreich ein Backup exportiert wurde, oder `null` = noch nie. */
internal fun lastBackupAt(context: Context): LocalDateTime? {
    val prefs = trailscapePrefs(context)
    if (!prefs.contains(PREF_LAST_BACKUP_AT)) return null
    return LocalDateTime.ofInstant(
        Instant.ofEpochMilli(prefs.getLong(PREF_LAST_BACKUP_AT, 0L)),
        ZoneId.systemDefault(),
    )
}

/** Merkt sich den Zeitpunkt einer erfolgreichen Sicherung (siehe Karten-KDoc). */
private fun setLastBackupAt(context: Context, epochMs: Long) {
    trailscapePrefs(context).edit().putLong(PREF_LAST_BACKUP_AT, epochMs).apply()
}
