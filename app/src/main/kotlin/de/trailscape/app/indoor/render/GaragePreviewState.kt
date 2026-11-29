package de.trailscape.app.indoor.render

/**
 * Lebenszyklus-Zustand der Garagen-3D-Vorschau ohne Android-/Filament-Abhaengigkeiten,
 * damit Initialisierung, erster gerenderter Frame, Pausen und Timeouts direkt auf der
 * JVM getestet werden koennen.
 */
internal enum class GaragePreviewPhase {
    /** Engine oder Flaeche laeuft an; bis zum ersten gueltigen 3D-Frame liegt der Canvas-Fallback vorn. */
    INITIALIZING,

    /** Mindestens ein gueltiges 3D-Bild hat die TextureView erreicht. */
    ACTIVE_3D,

    /** Filament ist ausgefallen, deaktiviert oder hat rechtzeitig kein Bild geliefert: dauerhafter Canvas-Fallback. */
    FALLBACK,
}

/**
 * Verfolgt, ob die 3D-Vorschau ein gueltiges Bild geliefert hat oder der Canvas-Fallback
 * sichtbar bleibt. Die Karte darf dadurch auf keinem Geraet jemals weiss bleiben.
 */
internal class GaragePreviewTracker(
    private val timeoutMs: Long = DEFAULT_FIRST_FRAME_TIMEOUT_MS,
    private val stallTimeoutMs: Long = DEFAULT_FRAME_STALL_TIMEOUT_MS,
    initialFallback: Boolean = false,
) {
    var phase: GaragePreviewPhase = if (initialFallback) GaragePreviewPhase.FALLBACK else GaragePreviewPhase.INITIALIZING
        private set

    val shouldShowFallbackCanvas: Boolean
        get() = phase != GaragePreviewPhase.ACTIVE_3D

    val isFallbackPermanent: Boolean
        get() = phase == GaragePreviewPhase.FALLBACK

    private var attached: Boolean = false
    private var surfaceReady: Boolean = false
    private var paused: Boolean = false
    private var waitStartedAtMs: Long = 0L
    private var accumulatedWaitMs: Long = 0L
    private var stallStartedAtMs: Long = 0L

    fun onAttachAttempt(paused: Boolean, nowMs: Long) {
        if (phase == GaragePreviewPhase.FALLBACK) return
        attached = true
        this.paused = paused
        if (!paused && phase == GaragePreviewPhase.INITIALIZING && waitStartedAtMs == 0L) {
            waitStartedAtMs = nowMs
        }
    }

    fun onSurfaceAvailable(nowMs: Long) {
        if (phase == GaragePreviewPhase.FALLBACK) return
        surfaceReady = true
        if (!paused && phase == GaragePreviewPhase.INITIALIZING && waitStartedAtMs == 0L) {
            waitStartedAtMs = nowMs
        }
    }

    fun onSurfaceDetached() {
        surfaceReady = false
        waitStartedAtMs = 0L
        accumulatedWaitMs = 0L
        stallStartedAtMs = 0L
        if (phase == GaragePreviewPhase.ACTIVE_3D) {
            phase = GaragePreviewPhase.INITIALIZING
        }
    }

    fun onPauseChanged(paused: Boolean, nowMs: Long) {
        if (this.paused == paused) return
        if (paused) {
            if (phase == GaragePreviewPhase.INITIALIZING && waitStartedAtMs > 0L) {
                accumulatedWaitMs += (nowMs - waitStartedAtMs).coerceAtLeast(0L)
                waitStartedAtMs = 0L
            }
            stallStartedAtMs = 0L
        } else if (phase == GaragePreviewPhase.INITIALIZING && attached && waitStartedAtMs == 0L) {
            waitStartedAtMs = nowMs
        }
        this.paused = paused
    }

    fun onFramePresented(nowMs: Long) {
        if (phase == GaragePreviewPhase.FALLBACK || !attached || !surfaceReady || paused) return
        waitStartedAtMs = 0L
        accumulatedWaitMs = 0L
        stallStartedAtMs = 0L
        phase = GaragePreviewPhase.ACTIVE_3D
    }

    fun onFrameMissed(nowMs: Long) {
        if (phase != GaragePreviewPhase.ACTIVE_3D || paused || !attached || !surfaceReady) return
        if (stallStartedAtMs == 0L) {
            stallStartedAtMs = nowMs
        }
    }

    /**
     * Prueft, ob die Vorschau im aktiven Zustand ohne gueltiges Bild haengen geblieben ist.
     * Gibt `true` zurueck, wenn dadurch gerade auf [GaragePreviewPhase.FALLBACK] umgeschaltet wurde.
     */
    fun checkTimeout(nowMs: Long): Boolean {
        if (phase == GaragePreviewPhase.FALLBACK || paused || !attached) return false
        when (phase) {
            GaragePreviewPhase.INITIALIZING -> {
                if (waitStartedAtMs == 0L) return false
                val elapsed = accumulatedWaitMs + (nowMs - waitStartedAtMs).coerceAtLeast(0L)
                if (elapsed >= timeoutMs) {
                    onFailed()
                    return true
                }
            }
            GaragePreviewPhase.ACTIVE_3D -> {
                val start = stallStartedAtMs
                if (start > 0L && (nowMs - start).coerceAtLeast(0L) >= stallTimeoutMs) {
                    onFailed()
                    return true
                }
            }
            GaragePreviewPhase.FALLBACK -> Unit
        }
        return false
    }

    fun remainingInitialTimeoutMs(nowMs: Long): Long? {
        if (phase != GaragePreviewPhase.INITIALIZING || paused || !attached || waitStartedAtMs == 0L) return null
        val elapsed = accumulatedWaitMs + (nowMs - waitStartedAtMs).coerceAtLeast(0L)
        return (timeoutMs - elapsed).coerceAtLeast(0L)
    }

    fun onFailed() {
        phase = GaragePreviewPhase.FALLBACK
        waitStartedAtMs = 0L
        stallStartedAtMs = 0L
    }

    companion object {
        const val DEFAULT_FIRST_FRAME_TIMEOUT_MS = 5_000L
        const val DEFAULT_FRAME_STALL_TIMEOUT_MS = 8_000L
    }
}

/** Konkrete Qualitaets- und Treiberparameter fuer die 3D-Garagenbuehne. */
internal data class GarageStageQualityProfile(
    val shadows: Boolean,
    val softShadows: Boolean,
    val shadowMapSize: Int,
    val postProcessing: Boolean,
    val msaaSamples: Int,
    val fxaa: Boolean,
    val isSoftwareOrEmulator: Boolean,
)

/**
 * Waehlt fuer Hardware-GPUs, Emulatoren/Software-GLES und den sicheren Grafikmodus
 * passende Filament-Optionen, damit MSAA- oder Shader-Fehler auf Emulatoren keine
 * leeren Frames verursachen.
 */
internal object GarageStageQuality {
    private val GLES_MAJOR_REGEX = Regex("""OpenGL\s+ES(?:-CM)?\s+(\d+)""", RegexOption.IGNORE_CASE)

    private val SOFTWARE_OR_EMULATOR_TOKENS = listOf(
        "swiftshader",
        "llvmpipe",
        "softpipe",
        "software",
        "android emulator",
        "goldfish",
        "ranchu",
        "virgl",
        "angle",
        "mesa",
    )

    private val EMULATOR_BUILD_TOKENS = listOf(
        "generic",
        "sdk_gphone",
        "emulator",
        "emu64",
        "goldfish",
        "ranchu",
    )

    fun isOpenGlEs3OrHigher(glVersion: String?): Boolean {
        if (glVersion.isNullOrBlank()) return true
        val major = GLES_MAJOR_REGEX.find(glVersion)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return true
        return major >= 3
    }

    fun isSoftwareOrEmulatorRenderer(
        vendor: String?,
        renderer: String?,
        fingerprint: String? = null,
        hardware: String? = null,
        model: String? = null,
    ): Boolean {
        val glText = listOfNotNull(vendor, renderer).joinToString(" ").lowercase()
        if (SOFTWARE_OR_EMULATOR_TOKENS.any { it in glText }) return true
        val buildText = listOfNotNull(fingerprint, hardware, model).joinToString(" ").lowercase()
        return EMULATOR_BUILD_TOKENS.any { it in buildText }
    }

    fun resolve(
        safeMode: Boolean,
        glVendor: String?,
        glRenderer: String?,
        fingerprint: String? = null,
        hardware: String? = null,
        model: String? = null,
    ): GarageStageQualityProfile {
        val softwareOrEmulator = isSoftwareOrEmulatorRenderer(
            vendor = glVendor,
            renderer = glRenderer,
            fingerprint = fingerprint,
            hardware = hardware,
            model = model,
        )
        return when {
            safeMode -> GarageStageQualityProfile(
                shadows = false,
                softShadows = false,
                shadowMapSize = 512,
                postProcessing = false,
                msaaSamples = 0,
                fxaa = false,
                isSoftwareOrEmulator = softwareOrEmulator,
            )
            softwareOrEmulator -> GarageStageQualityProfile(
                shadows = true,
                softShadows = false,
                shadowMapSize = 1024,
                postProcessing = true,
                msaaSamples = 0,
                fxaa = true,
                isSoftwareOrEmulator = true,
            )
            else -> GarageStageQualityProfile(
                shadows = true,
                softShadows = true,
                shadowMapSize = 1024,
                postProcessing = true,
                msaaSamples = 4,
                fxaa = false,
                isSoftwareOrEmulator = false,
            )
        }
    }
}
