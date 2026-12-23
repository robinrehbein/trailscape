package de.trailscape.app.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import de.trailscape.app.ui.UNDO_DELETE_GRACE_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Meldung mit „Rueckgaengig" nach einem schon ausgefuehrten Loeschen — wie bei
 * den Touren (`rides/TourList.kt`), nur dass hier [onUndo] das Objekt wieder
 * einsetzt. [previousJob] wird abgebrochen: Es steht immer nur eine an.
 */
internal fun CoroutineScope.showUndoSnackbar(
    host: SnackbarHostState,
    previousJob: Job?,
    message: String,
    actionLabel: String,
    onUndo: () -> Unit,
): Job {
    previousJob?.cancel()
    return launch {
        val result = withTimeoutOrNull(UNDO_DELETE_GRACE_MS) {
            host.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                duration = SnackbarDuration.Indefinite,
            )
        }
        if (result == SnackbarResult.ActionPerformed) onUndo()
    }
}
