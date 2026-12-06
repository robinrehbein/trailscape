package de.trailscape.app.ui.indoor

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import de.trailscape.app.R
import de.trailscape.app.ui.prepareShareDirectory
import de.trailscape.core.FitEncoder
import de.trailscape.core.indoor.ErgWorkout
import de.trailscape.core.indoor.LibraryWorkout
import de.trailscape.core.indoor.WorkoutCodec
import de.trailscape.core.safeFileName
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Schreibt ein strukturiertes Workout als standardkonforme `.fit`-Workout-Datei
 * (fuer Garmin Edge / Wahoo / Hammerhead) in [dir]. Reiner JVM-Helfer.
 */
internal fun writeFitWorkoutFile(
    dir: File,
    title: String,
    workout: ErgWorkout,
    ftpW: Double,
    createdAtMs: Long = System.currentTimeMillis(),
): File {
    val file = File(dir, "${safeFileName(title)}.fit")
    file.writeBytes(FitEncoder.encodeFitWorkout(workout = workout, ftpW = ftpW, createdAtMs = createdAtMs))
    return file
}

/**
 * Schreibt ein strukturiertes Workout als Zwift-Workout-XML (`.zwo`) in [dir].
 * Reiner JVM-Helfer.
 */
internal fun writeZwoWorkoutFile(
    dir: File,
    workout: LibraryWorkout,
    german: Boolean = true,
): File {
    val file = File(dir, "${safeFileName(workout.title(german))}.zwo")
    file.writeText(WorkoutCodec.toZwo(workout = workout, german = german), Charsets.UTF_8)
    return file
}

/** Teilt ein Workout als `.fit`-Datei ueber das System-Share-Sheet. */
internal suspend fun shareFitWorkout(
    context: Context,
    title: String,
    workout: ErgWorkout,
    ftpW: Double,
) {
    val uri = withContext(Dispatchers.IO) {
        val dir = prepareShareDirectory(context.cacheDir)
        val file = writeFitWorkoutFile(dir = dir, title = title, workout = workout, ftpW = ftpW)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    launchWorkoutShareChooser(context, uri, mimeType = "application/octet-stream", title = "$title.fit")
}

/** Teilt ein Workout als `.zwo`-Datei (Zwift-XML) ueber das System-Share-Sheet. */
internal suspend fun shareZwoWorkout(
    context: Context,
    workout: LibraryWorkout,
    german: Boolean,
) {
    val title = workout.title(german)
    val uri = withContext(Dispatchers.IO) {
        val dir = prepareShareDirectory(context.cacheDir)
        val file = writeZwoWorkoutFile(dir = dir, workout = workout, german = german)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    launchWorkoutShareChooser(context, uri, mimeType = "application/xml", title = "$title.zwo")
}

private fun launchWorkoutShareChooser(
    context: Context,
    uri: android.net.Uri,
    mimeType: String,
    title: String,
) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TITLE, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, context.getString(R.string.indoor_app_workouts_share_chooser)),
    )
}
