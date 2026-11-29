package de.trailscape.app.ui.map

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.trailscape.app.R
import de.trailscape.app.data.OfflineRoutingFiles
import de.trailscape.app.i18n.LocalAppFormats
import de.trailscape.app.routing.SegmentDownloads
import de.trailscape.app.ui.more.offlineMapsSummary
import de.trailscape.app.ui.theme.tabular
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

private const val BYTES_PER_MIB = 1024.0 * 1024.0

/**
 * Aggregated local storage usage for cached offline map tiles and BRouter routing segments.
 */
data class OfflineStorageSummary(
    val totalBytes: Long,
    val fileCount: Int,
    val regionCount: Int = 0,
) {
    /** Total size in MiB (1024-byte steps matching Android storage display). */
    val totalMb: Double get() = totalBytes / BYTES_PER_MIB

    /** Combined count of offline map regions and cached routing/tile files. */
    val totalItems: Int get() = regionCount + fileCount
}

/**
 * Pure-Kotlin helper that walks [cacheDirs] and computes total cached bytes and file count.
 *
 * Safely skips non-existent paths and deduplicates canonical paths so shared or repeated
 * directory references are never double-counted. Call on [Dispatchers.IO] from UI code.
 */
fun computeOfflineStorageSummary(cacheDirs: Iterable<File>): OfflineStorageSummary {
    var totalBytes = 0L
    var fileCount = 0
    val seenPaths = HashSet<String>()

    fun visitFile(file: File) {
        if (!file.isFile) return
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        if (seenPaths.add(key)) {
            totalBytes += file.length().coerceAtLeast(0L)
            fileCount++
        }
    }

    for (root in cacheDirs) {
        if (!root.exists()) continue
        if (root.isFile) {
            visitFile(root)
        } else if (root.isDirectory) {
            root.walkTopDown()
                .filter { it.isFile }
                .forEach(::visitFile)
        }
    }

    return OfflineStorageSummary(totalBytes = totalBytes, fileCount = fileCount)
}

/** Vararg convenience overload for [computeOfflineStorageSummary]. */
fun computeOfflineStorageSummary(vararg cacheDirs: File): OfflineStorageSummary =
    computeOfflineStorageSummary(cacheDirs.asList())

/**
 * Loads combined offline storage stats (MapLibre offline regions + tile DB + BRouter segments)
 * off the main thread via [Dispatchers.IO].
 */
internal suspend fun loadOfflineStorageSummary(context: Context): OfflineStorageSummary {
    val appContext = context.applicationContext
    val mapRegionsSummary = runCatching { offlineMapsSummary(appContext) }.getOrNull()
    return withContext(Dispatchers.IO) {
        val segmentsSummary = computeOfflineStorageSummary(
            listOf(OfflineRoutingFiles.segmentDir(appContext)),
        )
        val mapFilesSummary = computeOfflineStorageSummary(
            listOf(
                File(appContext.filesDir, "offline-styles"),
                File(appContext.filesDir, "mbgl-offline.db"),
                File(appContext.filesDir, "mbgl-offline.db-wal"),
                File(appContext.filesDir, "mbgl-offline.db-shm"),
            ),
        )
        val mapBytes = maxOf(mapRegionsSummary?.second ?: 0L, mapFilesSummary.totalBytes)
        OfflineStorageSummary(
            totalBytes = mapBytes + segmentsSummary.totalBytes,
            fileCount = segmentsSummary.fileCount,
            regionCount = mapRegionsSummary?.first ?: 0,
        )
    }
}

/**
 * Compact summary card displaying used offline storage for map tiles and BRouter segments
 * along with a clear local-only status notice.
 */
@Composable
fun OfflineStorageSummaryCardContent(
    refreshKey: Int = 0,
) {
    val context = LocalContext.current
    val formats = LocalAppFormats.current
    val segmentStatus by remember(context) {
        runCatching { SegmentDownloads.statusFlow(context) }.getOrNull() ?: emptyFlow()
    }.collectAsStateWithLifecycle(initialValue = null)

    var summary by remember { mutableStateOf<OfflineStorageSummary?>(null) }

    LaunchedEffect(
        refreshKey,
        segmentStatus?.finished,
        segmentStatus?.fileName,
    ) {
        summary = runCatching { loadOfflineStorageSummary(context) }
            .getOrDefault(OfflineStorageSummary(totalBytes = 0L, fileCount = 0))
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        val current = summary
        if (current == null) {
            Text(
                text = stringResource(R.string.map_offline_storage_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val sizeLabel = formats.bytes(current.totalBytes)
                ?: stringResource(R.string.map_offline_storage_zero_mb)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = pluralStringResource(
                        R.plurals.map_offline_storage_summary_count,
                        current.totalItems,
                        sizeLabel,
                        current.totalItems,
                    ),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.map_offline_storage_local_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
