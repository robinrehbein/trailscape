package de.trailscape.app.indoor.render

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.ToneMapper
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.Animator
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import de.trailscape.core.garage.RiderAvatar
import de.trailscape.core.indoor.sky.SkyIrradiance
import de.trailscape.core.indoor.sky.SkyRgb
import de.trailscape.core.indoor.world.RenderTiers
import de.trailscape.core.indoor.world.WorldModels
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * # Eigenstaendige 3D-Studio-Buehne fuer die Garage
 *
 * Zeichnet `rider.glb` (oder den eingebauten `AvatarModel`) auf einem runden
 * Podest in eine [TextureView], damit die Vorschau sauber in einer abgerundeten
 * Karte scrollt. Alles, was Filament beruehrt, bleibt streng auf dem Hauptthread
 * und wird beim Verlassen der Garage ueber [destroy] vollstaendig freigegeben.
 *
 * Scheitert das Erzeugen oder Zeichnen (z. B. fehlendes OpenGL ES 3.0 oder
 * Testumgebung ohne native Bibliotheken), setzt die Klasse [failed] = `true`,
 * raeumt auf und der Aufrufer zeigt die gezeichnete 2D-Vorschau.
 */
internal class GarageStageRenderer(
    context: Context,
    private val safeMode: Boolean,
) {
    private val appContext = context.applicationContext ?: context
    private val mainHandler = Handler(Looper.getMainLooper())
    private val orbit = GarageOrbitCamera()
    private val previewTracker = GaragePreviewTracker()

    var failed: Boolean by mutableStateOf(false)
        private set

    var firstFrameRendered: Boolean by mutableStateOf(false)
        private set

    private var currentAvatar: RiderAvatar = RiderAvatar.DEFAULT
    private var darkTheme: Boolean = false
    private var paused: Boolean = false
    private var destroyed: Boolean = false
    private var qualityProfile: GarageStageQualityProfile = GarageStageQuality.resolve(safeMode, null, null)

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var cameraEntity: Int = 0
    private var camera: Camera? = null
    private var keyLightEntity: Int = 0
    private var fillLightEntity: Int = 0
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private var colorGrading: ColorGrading? = null
    private var materialProvider: UbershaderProvider? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var swapChain: SwapChain? = null

    private var uiHelper: UiHelper? = null
    private var textureView: TextureView? = null
    private var viewportW: Int = 0
    private var viewportH: Int = 0

    private var rawRiderGlb: ByteArray? = null
    private var riderStage: RiderStageAsset? = null
    private var pedestalAsset: FilamentAsset? = null
    private var appliedDarkTheme: Boolean? = null

    private var frameScheduled: Boolean = false
    private var lastFrameNs: Long = 0L
    private var submittedFrameCount: Int = 0
    private var textureFrameUpdated: Boolean = false
    private var crankPhase: Double = 0.0
    private var wheelPhase: Double = 0.0

    private val watchdogRunnable = Runnable {
        if (destroyed || failed) return@Runnable
        if (previewTracker.checkTimeout(SystemClock.elapsedRealtime())) {
            markFailed()
        } else {
            scheduleWatchdogIfNeeded()
        }
    }

    private fun syncComposeState() {
        failed = previewTracker.isFallbackPermanent
        firstFrameRendered = !previewTracker.shouldShowFallbackCanvas
    }

    fun setAvatar(avatar: RiderAvatar) {
        if (destroyed || failed) return
        if (currentAvatar == avatar && riderStage != null) return
        currentAvatar = avatar
        val asset = riderStage ?: return
        if (safeMode) {
            // Sicherer Modus: nie Materialparameter zur Laufzeit setzen, sondern GLB neu laden.
            reloadRider()
        } else {
            runCatching { RiderTint.apply(asset.asset, avatar) }
                .onFailure { markFailed() }
        }
    }

    fun setDarkTheme(dark: Boolean) {
        if (destroyed || failed) return
        if (darkTheme == dark && appliedDarkTheme == dark) return
        darkTheme = dark
        if (engine != null && appliedDarkTheme != dark) {
            runCatching { applyStudioTheme(dark) }
                .onFailure { markFailed() }
        }
    }

    fun onDrag(deltaXDp: Float) {
        orbit.onDrag(deltaXDp)
    }

    fun resetCamera() {
        orbit.reset()
    }

    fun setPaused(paused: Boolean) {
        this.paused = paused
        previewTracker.onPauseChanged(paused = paused, nowMs = SystemClock.elapsedRealtime())
        if (paused) {
            cancelWatchdog()
        } else {
            scheduleWatchdogIfNeeded()
        }
        updateLoop()
    }

    fun attach(tv: TextureView): Boolean {
        if (destroyed || failed) return false
        return try {
            if (textureView === tv && uiHelper != null) return true
            detach()
            ensureEngine()
            val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
                // CONFIG_TRANSPARENT + setOpaque(false) passt zu SurfaceTextures RGBA_8888
                // und laesst die Studio-Ersatzansicht sauber hinter der TextureView erscheinen.
                isOpaque = false
                renderCallback = surfaceCallback
            }
            uiHelper = helper
            textureView = tv
            refreshDisplayRate(tv)
            if (tv.width > 0 && tv.height > 0) {
                resizeViewport(tv.width, tv.height)
            }
            helper.attachTo(tv)
            installTextureUpdateHook(tv)
            if (tv.width > 0 && tv.height > 0 && (viewportW != tv.width || viewportH != tv.height)) {
                resizeViewport(tv.width, tv.height)
            }
            val now = SystemClock.elapsedRealtime()
            previewTracker.onAttachAttempt(paused = paused, nowMs = now)
            if (tv.isAvailable && swapChain != null) {
                previewTracker.onSurfaceAvailable(now)
            }
            syncComposeState()
            scheduleWatchdogIfNeeded()
            updateLoop()
            true
        } catch (_: Throwable) {
            markFailed()
            false
        }
    }

    fun detach(tv: TextureView) {
        if (tv === textureView) detach()
    }

    fun detach() {
        cancelWatchdog()
        stopLoop()
        runCatching {
            uiHelper?.let { h ->
                h.renderCallback = null
                h.detach()
            }
        }
        destroySwapChain(wait = true)
        submittedFrameCount = 0
        textureFrameUpdated = false
        previewTracker.onSurfaceDetached()
        syncComposeState()
        uiHelper = null
        textureView = null
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        cancelWatchdog()
        runCatching { mainHandler.removeCallbacksAndMessages(null) }
        detach()
        teardownFilament()
    }

    // -----------------------------------------------------------------------
    // Aufbau & Szene
    // -----------------------------------------------------------------------

    private fun ensureEngine() {
        if (engine != null) return
        val gl = runCatching { GlProbe.query() }.getOrNull()
        check(GarageStageQuality.isOpenGlEs3OrHigher(gl?.version)) {
            "OpenGL ES 3.0 nicht verfuegbar: ${gl?.version.orEmpty()}"
        }
        qualityProfile = GarageStageQuality.resolve(
            safeMode = safeMode,
            glVendor = gl?.vendor,
            glRenderer = gl?.renderer,
            fingerprint = Build.FINGERPRINT,
            hardware = Build.HARDWARE,
            model = Build.MODEL,
        )
        FilamentCore.ensureNativeLoaded()
        val eng = Engine.create(Engine.Backend.OPENGL)
        engine = eng
        val ren = eng.createRenderer()
        renderer = ren
        val scn = eng.createScene()
        scene = scn
        val vw = eng.createView()
        view = vw
        val camE = EntityManager.get().create()
        cameraEntity = camE
        val cam = eng.createCamera(camE)
        camera = cam
        vw.scene = scn
        vw.camera = cam
        cam.setExposure(SkyModel.APERTURE, SkyModel.SHUTTER_S, SkyModel.ISO)

        if (qualityProfile.postProcessing) {
            runCatching {
                val cg = ColorGrading.Builder()
                    .toneMapper(ToneMapper.PBRNeutralToneMapper())
                    .build(eng)
                colorGrading = cg
                vw.colorGrading = cg
            }
        }
        applyViewQuality(vw, qualityProfile)

        setupLights(eng, scn, qualityProfile)

        val provider = UbershaderProvider(eng)
        materialProvider = provider
        assetLoader = AssetLoader(eng, provider, EntityManager.get())
        resourceLoader = ResourceLoader(eng)

        applyStudioTheme(darkTheme)
        loadRider()
    }

    private fun applyViewQuality(vw: View, profile: GarageStageQualityProfile) {
        vw.blendMode = View.BlendMode.OPAQUE
        vw.setShadowingEnabled(profile.shadows)
        vw.isPostProcessingEnabled = profile.postProcessing
        if (profile.shadows) {
            runCatching {
                vw.setShadowType(View.ShadowType.PCF)
                if (profile.softShadows) {
                    vw.softShadowOptions = vw.softShadowOptions.apply {
                        penumbraScale = 1.6f
                        penumbraRatioScale = 1.0f
                    }
                }
            }
        }
        val msaa = profile.msaaSamples > 1 && runCatching {
            vw.multiSampleAntiAliasingOptions = vw.multiSampleAntiAliasingOptions.apply {
                enabled = true
                sampleCount = profile.msaaSamples
            }
        }.isSuccess
        if (!msaa) {
            runCatching {
                vw.multiSampleAntiAliasingOptions = vw.multiSampleAntiAliasingOptions.apply {
                    enabled = false
                }
            }
        }
        vw.antiAliasing = when {
            msaa -> View.AntiAliasing.NONE
            profile.postProcessing && profile.fxaa -> View.AntiAliasing.FXAA
            else -> View.AntiAliasing.NONE
        }
    }

    private fun setupLights(eng: Engine, scn: Scene, profile: GarageStageQualityProfile) {
        val key = EntityManager.get().create()
        keyLightEntity = key
        val keyBuilder = LightManager.Builder(LightManager.Type.SUN)
            .color(1.0f, 0.98f, 0.95f)
            .intensity(95_000f)
            .direction(-0.45f, -0.78f, -0.43f)
            .castShadows(profile.shadows)
            .sunAngularRadius(2.0f)
        if (profile.shadows) {
            keyBuilder.shadowOptions(
                LightManager.ShadowOptions().apply {
                    mapSize = profile.shadowMapSize
                    shadowCascades = 1
                    cascadeSplitPositions = RenderTiers.cascadeSplits(1, 8.0)
                    shadowFar = 8.0f
                    shadowFarHint = 8.0f
                    shadowNearHint = 1f
                    stable = true
                },
            )
        }
        keyBuilder.build(eng, key)
        scn.addEntity(key)

        val fill = EntityManager.get().create()
        fillLightEntity = fill
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.90f, 0.94f, 1.0f)
            .intensity(28_000f)
            .direction(0.60f, -0.40f, 0.60f)
            .castShadows(false)
            .build(eng, fill)
        scn.addEntity(fill)

        val studioSh = SkyIrradiance.sh(
            zenith = SkyRgb(0.85, 0.88, 0.94),
            horizon = SkyRgb(0.75, 0.78, 0.82),
            ground = SkyRgb(0.32, 0.30, 0.28),
            steps = 32,
        )
        val ibl = IndirectLight.Builder()
            .radiance(3, studioSh)
            .intensity(26_000f)
            .build(eng)
        indirectLight = ibl
        scn.indirectLight = ibl
    }

    private fun applyStudioTheme(dark: Boolean) {
        val eng = engine ?: return
        val scn = scene ?: return
        val look = GarageStageModel.studioLook(dark)

        renderer?.let { ren ->
            ren.clearOptions = ren.clearOptions.apply {
                clear = true
                discard = true
                clearColor = doubleArrayOf(
                    look.skyLinear[0].toDouble(),
                    look.skyLinear[1].toDouble(),
                    look.skyLinear[2].toDouble(),
                    1.0,
                )
            }
        }

        val oldSky = skybox
        val newSky = Skybox.Builder()
            .color(look.skyLinear[0], look.skyLinear[1], look.skyLinear[2], 1f)
            .build(eng)
        scn.skybox = newSky
        skybox = newSky
        oldSky?.let { runCatching { eng.destroySkybox(it) } }

        val oldPedestal = pedestalAsset
        val newPedestal = loadGlbAsset(GarageStageModel.buildPedestalGlb(dark))
        applyAssetShadows(eng, newPedestal, cast = false, receive = qualityProfile.shadows)
        scn.addEntities(newPedestal.entities)
        pedestalAsset = newPedestal
        oldPedestal?.let { destroyGlbAsset(it) }

        appliedDarkTheme = dark
    }

    private fun loadRider() {
        val eng = engine ?: return
        val scn = scene ?: return
        val assetBytes = rawRiderGlb ?: readRiderModel(appContext, WorldModels.RIDER)
        if (assetBytes != null) {
            val prepared = RiderTint.prepare(assetBytes, currentAvatar, safeMode)
            val loaded = runCatching { loadGlbAsset(prepared) }.getOrNull()
            if (loaded != null) {
                rawRiderGlb = assetBytes
                if (!safeMode) {
                    RiderTint.apply(loaded, currentAvatar)
                }
                applyAssetShadows(eng, loaded, cast = qualityProfile.shadows, receive = qualityProfile.shadows)
                scn.addEntities(loaded.entities)
                riderStage = RiderStageAsset(loaded)
                return
            }
        }

        val proceduralBase = AvatarModel.buildGlb()
        val preparedFallback = RiderTint.prepare(proceduralBase, currentAvatar, safeMode)
        val fallbackAsset = loadGlbAsset(preparedFallback)
        if (!safeMode) {
            RiderTint.apply(fallbackAsset, currentAvatar)
        }
        applyAssetShadows(eng, fallbackAsset, cast = qualityProfile.shadows, receive = qualityProfile.shadows)
        scn.addEntities(fallbackAsset.entities)
        rawRiderGlb = proceduralBase
        riderStage = RiderStageAsset(fallbackAsset)
    }

    private fun reloadRider() {
        val old = riderStage
        riderStage = null
        old?.let { destroyGlbAsset(it.asset) }
        runCatching { loadRider() }
            .onFailure { markFailed() }
    }

    private fun loadGlbAsset(bytes: ByteArray): FilamentAsset {
        val loader = assetLoader ?: error("AssetLoader fehlt")
        val res = resourceLoader ?: error("ResourceLoader fehlt")
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes)
            flip()
            GlbPatch.neutralizeSpecular(this)
        }
        val asset = loader.createAsset(buf) ?: error("gltfio konnte Garagenmodell nicht lesen")
        return try {
            res.loadResources(asset)
            asset.releaseSourceData()
            asset
        } catch (t: Throwable) {
            runCatching { loader.destroyAsset(asset) }
            throw t
        }
    }

    private fun destroyGlbAsset(asset: FilamentAsset) {
        runCatching { scene?.removeEntities(asset.entities) }
        runCatching { assetLoader?.destroyAsset(asset) }
    }

    private fun applyAssetShadows(eng: Engine, asset: FilamentAsset, cast: Boolean, receive: Boolean) {
        val rm = eng.renderableManager
        for (e in asset.renderableEntities) {
            val ri = rm.getInstance(e)
            if (ri != 0) {
                rm.setCastShadows(ri, cast)
                rm.setReceiveShadows(ri, receive)
            }
        }
    }

    // -----------------------------------------------------------------------
    // Zeichenflaeche & Bildschleife
    // -----------------------------------------------------------------------

    private fun refreshDisplayRate(tv: TextureView) {
        val ren = renderer ?: return
        val hz = runCatching { tv.display?.refreshRate }.getOrNull()
            ?: (if (Build.VERSION.SDK_INT >= 30) runCatching { tv.context.display.refreshRate }.getOrNull() else null)
            ?: runCatching {
                @Suppress("DEPRECATION")
                (tv.context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.refreshRate
            }.getOrNull()
        if (hz != null && hz > 1f) {
            ren.displayInfo = ren.displayInfo.apply { refreshRate = hz }
        }
    }

    private fun installTextureUpdateHook(tv: TextureView) {
        val delegate = tv.surfaceTextureListener ?: return
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                delegate.onSurfaceTextureAvailable(surface, width, height)
                refreshDisplayRate(tv)
                if (width > 0 && height > 0) {
                    runCatching { resizeViewport(width, height) }
                }
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                delegate.onSurfaceTextureSizeChanged(surface, width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean =
                delegate.onSurfaceTextureDestroyed(surface)

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                delegate.onSurfaceTextureUpdated(surface)
                onTextureFrameUpdated()
            }
        }
    }

    private fun onTextureFrameUpdated() {
        if (destroyed || failed || textureFrameUpdated || submittedFrameCount <= 0) return
        textureFrameUpdated = true
        mainHandler.post {
            if (destroyed || failed || swapChain == null) return@post
            previewTracker.onFramePresented(SystemClock.elapsedRealtime())
            syncComposeState()
            cancelWatchdog()
        }
    }

    private fun createSwapChain(surface: Surface, flags: Long) {
        val eng = engine ?: return
        if (!surface.isValid) return
        destroySwapChain(wait = true)
        val sc = runCatching { eng.createSwapChain(surface, flags) }.getOrElse {
            if (flags != SwapChainFlags.CONFIG_DEFAULT) {
                eng.createSwapChain(surface, SwapChainFlags.CONFIG_DEFAULT)
            } else {
                throw it
            }
        }
        if (!eng.isValidSwapChain(sc)) {
            runCatching { eng.destroySwapChain(sc) }
            error("SwapChain fuer Garage ungueltig")
        }
        swapChain = sc
        runCatching {
            sc.setFrameCompletedCallback(mainHandler) {
                if (!destroyed && !failed && swapChain === sc && !firstFrameRendered) {
                    textureView?.postInvalidateOnAnimation()
                }
            }
        }
    }

    private fun destroySwapChain(wait: Boolean) {
        val eng = engine ?: return
        val sc = swapChain ?: return
        swapChain = null
        runCatching { eng.destroySwapChain(sc) }
        if (wait) runCatching { eng.flushAndWait() }
    }

    private fun resizeViewport(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        viewportW = width
        viewportH = height
        view?.viewport = Viewport(0, 0, width, height)
        val aspect = width.toDouble() / height.toDouble()
        camera?.setProjection(GarageOrbitCamera.FOV_DEG, aspect, NEAR_M, FAR_M, Camera.Fov.VERTICAL)
    }

    private val surfaceCallback = object : UiHelper.RendererCallback {
        override fun onNativeWindowChanged(surface: Surface) {
            try {
                val h = uiHelper ?: return
                createSwapChain(surface, h.swapChainFlags)
                if (swapChain != null) {
                    previewTracker.onSurfaceAvailable(SystemClock.elapsedRealtime())
                    syncComposeState()
                    scheduleWatchdogIfNeeded()
                }
                updateLoop()
            } catch (_: Throwable) {
                markFailed()
            }
        }

        override fun onDetachedFromSurface() {
            stopLoop()
            destroySwapChain(wait = true)
            submittedFrameCount = 0
            textureFrameUpdated = false
            previewTracker.onSurfaceDetached()
            syncComposeState()
            cancelWatchdog()
        }

        override fun onResized(width: Int, height: Int) {
            try {
                if (width <= 0 || height <= 0) return
                runCatching { engine?.flushAndWait() }
                resizeViewport(width, height)
            } catch (_: Throwable) {
                markFailed()
            }
        }
    }

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        frameScheduled = false
        if (destroyed || failed || paused || swapChain == null) return@FrameCallback
        try {
            stepAndRender(frameTimeNanos)
            if (!failed) {
                scheduleNextFrame()
            }
        } catch (_: Throwable) {
            markFailed()
        }
    }

    private fun updateLoop() {
        if (!destroyed && !failed && !paused && swapChain != null) {
            scheduleNextFrame()
        } else {
            stopLoop()
        }
    }

    private fun scheduleNextFrame() {
        if (frameScheduled) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopLoop() {
        lastFrameNs = 0L
        if (!frameScheduled) return
        frameScheduled = false
        runCatching { Choreographer.getInstance().removeFrameCallback(frameCallback) }
    }

    private fun scheduleWatchdogIfNeeded() {
        cancelWatchdog()
        if (destroyed || failed) return
        val delayMs = previewTracker.remainingInitialTimeoutMs(SystemClock.elapsedRealtime()) ?: return
        mainHandler.postDelayed(watchdogRunnable, delayMs)
    }

    private fun cancelWatchdog() {
        mainHandler.removeCallbacks(watchdogRunnable)
    }

    private fun stepAndRender(frameTimeNanos: Long) {
        val eng = engine ?: return
        val ren = renderer ?: return
        val vw = view ?: return
        val sc = swapChain ?: return
        val cam = camera ?: return
        if (!eng.isValidSwapChain(sc)) {
            markFailed()
            return
        }
        if (viewportW <= 0 || viewportH <= 0) {
            textureView?.let { tv ->
                if (tv.width > 0 && tv.height > 0) {
                    resizeViewport(tv.width, tv.height)
                }
            }
            if (viewportW <= 0 || viewportH <= 0) return
        }

        val dt = if (lastFrameNs == 0L) 0.016 else ((frameTimeNanos - lastFrameNs) / 1_000_000_000.0).coerceIn(0.0, 0.05)
        lastFrameNs = frameTimeNanos

        orbit.tick(dt)
        crankPhase = (crankPhase + dt * PEDAL_REV_PER_SEC) % 1.0
        wheelPhase = (wheelPhase + dt * WHEEL_REV_PER_SEC) % 1.0
        riderStage?.animate(crankPhase, wheelPhase)

        val pose = orbit.pose(viewportW.toDouble() / viewportH.toDouble())
        cam.lookAt(pose.eye.x, pose.eye.y, pose.eye.z, pose.target.x, pose.target.y, pose.target.z, pose.up.x, pose.up.y, pose.up.z)

        val nowMs = SystemClock.elapsedRealtime()
        if (ren.beginFrame(sc, frameTimeNanos)) {
            ren.render(vw)
            ren.endFrame()
            submittedFrameCount++
        } else {
            previewTracker.onFrameMissed(nowMs)
        }
        if (previewTracker.checkTimeout(nowMs)) {
            markFailed()
        }
    }

    private fun markFailed() {
        if (failed) return
        previewTracker.onFailed()
        syncComposeState()
        detach()
        teardownFilament()
    }

    private fun teardownFilament() {
        val eng = engine ?: return
        engine = null
        riderStage?.let { destroyGlbAsset(it.asset) }
        riderStage = null
        pedestalAsset?.let { destroyGlbAsset(it) }
        pedestalAsset = null
        runCatching { scene?.skybox = null }
        runCatching { scene?.indirectLight = null }
        skybox?.let { runCatching { eng.destroySkybox(it) } }
        skybox = null
        indirectLight?.let { runCatching { eng.destroyIndirectLight(it) } }
        indirectLight = null
        if (keyLightEntity != 0) {
            runCatching { scene?.removeEntity(keyLightEntity) }
            runCatching { eng.lightManager.destroy(keyLightEntity) }
            runCatching { EntityManager.get().destroy(keyLightEntity) }
            keyLightEntity = 0
        }
        if (fillLightEntity != 0) {
            runCatching { scene?.removeEntity(fillLightEntity) }
            runCatching { eng.lightManager.destroy(fillLightEntity) }
            runCatching { EntityManager.get().destroy(fillLightEntity) }
            fillLightEntity = 0
        }
        colorGrading?.let { runCatching { eng.destroyColorGrading(it) } }
        colorGrading = null
        runCatching { resourceLoader?.destroy() }
        resourceLoader = null
        runCatching { assetLoader?.destroy() }
        assetLoader = null
        materialProvider?.let { mp ->
            runCatching { mp.destroyMaterials() }
            runCatching { mp.destroy() }
        }
        materialProvider = null
        if (cameraEntity != 0) {
            runCatching { eng.destroyCameraComponent(cameraEntity) }
            runCatching { EntityManager.get().destroy(cameraEntity) }
            cameraEntity = 0
        }
        camera = null
        view?.let { runCatching { eng.destroyView(it) } }
        view = null
        scene?.let { runCatching { eng.destroyScene(it) } }
        scene = null
        renderer?.let { runCatching { eng.destroyRenderer(it) } }
        renderer = null
        runCatching { eng.destroy() }
    }

    private class RiderStageAsset(val asset: FilamentAsset) {
        private val animator: Animator? = runCatching { asset.instance.animator }.getOrNull()
        private val pedalIndex: Int
        private val rollIndex: Int
        private val pedalDuration: Float
        private val rollDuration: Float

        init {
            var p = -1
            var r = -1
            val a = animator
            if (a != null) {
                val count = runCatching { a.animationCount }.getOrDefault(0)
                for (i in 0 until count) {
                    when (runCatching { a.getAnimationName(i) }.getOrNull()) {
                        WorldModels.ANIM_PEDAL -> p = i
                        WorldModels.ANIM_ROLL -> r = i
                    }
                }
            }
            pedalIndex = p
            rollIndex = r
            pedalDuration = if (p >= 0) runCatching { a!!.getAnimationDuration(p) }.getOrDefault(1f) else 1f
            rollDuration = if (r >= 0) runCatching { a!!.getAnimationDuration(r) }.getOrDefault(1f) else 1f
        }

        fun animate(crankPhase: Double, wheelPhase: Double) {
            val a = animator ?: return
            if (pedalIndex >= 0) a.applyAnimation(pedalIndex, (crankPhase * pedalDuration).toFloat().coerceIn(0f, pedalDuration))
            if (rollIndex >= 0) a.applyAnimation(rollIndex, (wheelPhase * rollDuration).toFloat().coerceIn(0f, rollDuration))
            if (pedalIndex >= 0 || rollIndex >= 0) a.updateBoneMatrices()
        }
    }

    private companion object {
        const val NEAR_M = 0.15
        const val FAR_M = 25.0
        const val PEDAL_REV_PER_SEC = 0.90
        const val WHEEL_REV_PER_SEC = 2.80
    }
}
