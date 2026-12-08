package com.dissolvecrux.app.ui.gastric3d.filament

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.Surface
import android.view.TextureView
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderTarget
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.ToneMapper
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent long-lived Google Filament 1.75.1 rendering session shared seamlessly between the
 * inline rack viewport and `GastricFullscreenDialog`.
 *
 * Owns the single [Engine], [Renderer], [AssetLoader], compiled materials, 3-band SH plum-rose
 * intracavity [IndirectLight], AgX [ColorGrading], 3-View frame graph (`OpaqueAnatomyView` ->
 * `FluidAndBloomView` -> `EndoscopeLensView`), and capped offscreen [RenderTarget]s (`640x640`
 * inline / `960x960` fullscreen). Inline <-> Fullscreen transitions call [attachSurface] /
 * [detachSurface] to swap ONLY the active [SwapChain] (`< 5 ms`, zero reload hitch).
 */
class GastricFilamentSession private constructor(
    val appContext: Context,
) {
    val engine: Engine
    val renderer: Renderer
    val entityManager: EntityManager
    val ubershaderProvider: UbershaderProvider
    val assetLoader: AssetLoader
    val resourceLoader: ResourceLoader
    val materials: CompiledGastricMaterials

    // 3-View Frame Graph + optional View 1b linear-depth fallback
    val opaqueScene: Scene
    val fluidScene: Scene
    val lensScene: Scene
    val opaqueView: View
    val fluidBloomView: View
    val lensView: View
    val depthFallbackView: View

    val cameraEntity: Int
    val camera: Camera
    val lensCameraEntity: Int
    val lensCamera: Camera

    val colorGrading: ColorGrading
    val indirectLight: IndirectLight
    val skybox: Skybox

    private val uiHelper: UiHelper
    private var attachedView: TextureView? = null
    private var swapChain: SwapChain? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0

    // Offscreen RenderTargets (90 FPS capped: 512 inline / 720 fullscreen + dynamic resolution scaling)
    var currentRtSize: Int = INLINE_RT_SIZE
        private set
    private var targetBaseRtSize: Int = INLINE_RT_SIZE
    private var adaptiveScaleStep: Int = 0 // 0=base, 1=-15%, 2=-25%
    private var slowFrameStreak: Int = 0
    private var fastFrameStreak: Int = 0
    private var lastFrameStartNs: Long = 0L
    @Volatile var rollingFrameMs: Float = 8.0f
        private set
    @Volatile var rollingFps: Float = 90.0f
        private set
    @Volatile var lastGpuSubmitMs: Float = 2.0f
        private set
    private var rtSceneColor: Texture? = null
    private var rtSceneDepth: Texture? = null
    private var rtScene: RenderTarget? = null
    private var rtLinearDepthTex: Texture? = null
    private var rtLinearDepth: RenderTarget? = null
    private var rtCompositeColor: Texture? = null
    private var rtCompositeDepth: Texture? = null
    private var rtComposite: RenderTarget? = null

    /** True when the device/driver requires View 1b `R16F` linear-depth fallback instead of `DEPTH32F` sampling. */
    var useLinearDepthFallback: Boolean = false
        private set

    // Fullscreen triangle geometry + material instances for View 2 backdrop & View 3 optical lens
    private val fsVertexBuffer: VertexBuffer
    private val fsIndexBuffer: IndexBuffer
    private val backdropEntity: Int
    private val backdropMatInst: MaterialInstance
    private val lensEntity: Int
    private val lensMatInst: MaterialInstance

    // Samplers for offscreen pass bindings (initialized after Filament.init() in init block)
    private val linearClampSampler: TextureSampler
    private val nearestClampSampler: TextureSampler

    private var refCount: Int = 1
    @Volatile var isDestroyed: Boolean = false
        private set

    private var onRenderTargetsRecreated: ((Texture, Texture, Boolean) -> Unit)? = null

    init {
        ensureLibrariesInitialized()
        linearClampSampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.CLAMP_TO_EDGE,
        )
        nearestClampSampler = TextureSampler(
            TextureSampler.MinFilter.NEAREST,
            TextureSampler.MagFilter.NEAREST,
            TextureSampler.WrapMode.CLAMP_TO_EDGE,
        )
        engine = createBestEngine(appContext)
        renderer = engine.createRenderer()
        entityManager = EntityManager.get()
        ubershaderProvider = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, ubershaderProvider, entityManager)
        resourceLoader = ResourceLoader(engine, true)
        materials = GastricMaterialCompiler.compileAll(appContext, engine)

        useLinearDepthFallback = !Texture.isTextureFormatSupported(engine, Texture.InternalFormat.DEPTH32F)
        Log.i(TAG, "Filament 1.81.1 started on backend=${engine.backend}, linearDepthFallback=$useLinearDepthFallback")

        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = doubleArrayOf(0.004, 0.0015, 0.0025, 1.0)
            discard = true
        }

        // Rich warm crimson-plum intracavity 3-band SH bounce (~1500 lm/m² so deep chambers &
        // V-crevices stay authentically moody while mid-cavity walls remain vividly blood-perfused)
        indirectLight = IndirectLight.Builder()
            .irradiance(3, GASTRIC_PLUM_ROSE_SH)
            .intensity(1500f)
            .build(engine)

        skybox = Skybox.Builder()
            .color(0.006f, 0.002f, 0.003f, 1.0f)
            .build(engine)

        colorGrading = ColorGrading.Builder()
            .toneMapper(ToneMapper.Agx(ToneMapper.Agx.AgxLook.NONE))
            .contrast(1.06f)
            .saturation(1.15f)
            .vibrance(0.14f)
            .build(engine)

        // Perspective endoscopy camera (104 deg 1:1, near 2 mm, far 80 cm) + screen-space lens camera
        cameraEntity = entityManager.create()
        camera = engine.createCamera(cameraEntity).apply {
            setProjection(
                GastricCameraRig.FOV_Y_DEG.toDouble(),
                1.0,
                GastricCameraRig.NEAR_PLANE_M.toDouble(),
                GastricCameraRig.FAR_PLANE_M.toDouble(),
                Camera.Fov.VERTICAL,
            )
            setExposure(4.0f, 1.0f / 60.0f, 100.0f)
        }
        lensCameraEntity = entityManager.create()
        lensCamera = engine.createCamera(lensCameraEntity)

        opaqueScene = engine.createScene().apply {
            this.indirectLight = this@GastricFilamentSession.indirectLight
            this.skybox = this@GastricFilamentSession.skybox
        }
        fluidScene = engine.createScene().apply {
            this.indirectLight = this@GastricFilamentSession.indirectLight
        }
        lensScene = engine.createScene()

        // View 1: OpaqueAnatomyView -> RT_Scene (RGBA16F + DEPTH32F, 90 FPS: runtime SSAO disabled in favor of warm baked AO+SSS!)
        opaqueView = engine.createView().apply {
            setName("OpaqueAnatomyView")
            scene = opaqueScene
            setCamera(this@GastricFilamentSession.camera)
            isPostProcessingEnabled = false
            setShadowingEnabled(false)
            antiAliasing = View.AntiAliasing.NONE
            ambientOcclusionOptions = View.AmbientOcclusionOptions().apply {
                enabled = false
            }
            dynamicResolutionOptions = View.DynamicResolutionOptions().apply {
                // Keep offscreen RT_Scene 1:1 with viewport so scene_backdrop & gastric_fluid UVs stay aligned
                enabled = false
                minScale = 1.0f
                maxScale = 1.0f
            }
        }

        // View 1b: Optional linear-depth encoder (R16F meters)
        depthFallbackView = engine.createView().apply {
            setName("LinearDepthFallbackView")
            scene = opaqueScene
            setCamera(this@GastricFilamentSession.camera)
            isPostProcessingEnabled = false
            setShadowingEnabled(false)
            antiAliasing = View.AntiAliasing.NONE
        }

        // View 2: FluidAndBloomView -> RT_Composite (RGBA8, AgX ToneMapper + lightweight 3-level specular micro-halation Bloom)
        fluidBloomView = engine.createView().apply {
            setName("FluidAndBloomView")
            scene = fluidScene
            setCamera(this@GastricFilamentSession.camera)
            isPostProcessingEnabled = true
            setShadowingEnabled(false)
            colorGrading = this@GastricFilamentSession.colorGrading
            bloomOptions = View.BloomOptions().apply {
                enabled = true
                strength = 0.16f
                threshold = true
                highlight = 24.0f
                levels = 3
                resolution = 256
                quality = View.QualityLevel.LOW
            }
            antiAliasing = View.AntiAliasing.NONE
            dithering = View.Dithering.NONE
        }

        // View 3: EndoscopeLensView -> Active SwapChain (Rounded-Octagon SDF, Barrel Warp, Radial CA)
        lensView = engine.createView().apply {
            setName("EndoscopeLensView")
            scene = lensScene
            setCamera(lensCamera)
            isPostProcessingEnabled = false
            setShadowingEnabled(false)
            antiAliasing = View.AntiAliasing.NONE
        }

        // Shared fullscreen triangle mesh (NDC clip-space [-1,3] covers entire [0,1] UV with 3 verts)
        val (vb, ib) = buildFullscreenTriangleBuffers(engine)
        fsVertexBuffer = vb
        fsIndexBuffer = ib

        backdropMatInst = materials.sceneBackdrop.createInstance()
        backdropEntity = createFullscreenEntity(backdropMatInst, priority = 0)
        fluidScene.addEntity(backdropEntity)

        lensMatInst = materials.lensEndoscope.createInstance().apply {
            setParameter("lensParams", 0f, 0.18f, 0.0012f, 1.0f)
        }
        lensEntity = createFullscreenEntity(lensMatInst, priority = 0)
        lensScene.addEntity(lensEntity)

        rebuildRenderTargets(INLINE_RT_SIZE)

        uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
            isOpaque = true
            renderCallback = object : UiHelper.RendererCallback {
                override fun onNativeWindowChanged(surface: Surface) {
                    if (isDestroyed) return
                    swapChain?.let { engine.destroySwapChain(it) }
                    swapChain = engine.createSwapChain(surface, getSwapChainFlags())
                    Log.i(TAG, "SwapChain created on native window (flags=${getSwapChainFlags()})")
                }

                override fun onDetachedFromSurface() {
                    if (isDestroyed) return
                    swapChain?.let {
                        engine.destroySwapChain(it)
                        engine.flushAndWait()
                    }
                    swapChain = null
                    Log.i(TAG, "SwapChain detached from surface")
                }

                override fun onResized(width: Int, height: Int) {
                    if (isDestroyed) return
                    surfaceWidth = width.coerceAtLeast(1)
                    surfaceHeight = height.coerceAtLeast(1)
                    lensView.viewport = Viewport(0, 0, surfaceWidth, surfaceHeight)
                    Log.i(TAG, "Surface resized to ${surfaceWidth}x${surfaceHeight}")
                }
            }
        }
    }

    /** Registers a callback invoked whenever offscreen color/depth textures are created or resized. */
    fun setRenderTargetListener(listener: ((sceneColor: Texture, sceneDepth: Texture, linearDepth: Boolean) -> Unit)?) {
        onRenderTargetsRecreated = listener
        val color = rtSceneColor ?: return
        val depth = activeSceneDepthTexture() ?: return
        listener?.invoke(color, depth, useLinearDepthFallback)
    }

    fun activeSceneColorTexture(): Texture? = rtSceneColor
    fun activeSceneDepthTexture(): Texture? = if (useLinearDepthFallback) rtLinearDepthTex else rtSceneDepth
    fun linearClampSampler(): TextureSampler = linearClampSampler
    fun nearestClampSampler(): TextureSampler = nearestClampSampler

    /** Attaches a [TextureView] by swapping ONLY the [SwapChain] (`< 5 ms`, zero asset reload). */
    fun attachSurface(textureView: TextureView, isFullscreen: Boolean) {
        if (isDestroyed) return
        val desiredBase = if (isFullscreen) FULLSCREEN_RT_SIZE else INLINE_RT_SIZE
        targetBaseRtSize = desiredBase
        val desiredRt = computeAdaptiveRtSize(desiredBase, adaptiveScaleStep)
        if (desiredRt != currentRtSize) {
            rebuildRenderTargets(desiredRt)
        }
        if (attachedView === textureView) return
        if (attachedView != null) {
            uiHelper.detach()
        }
        attachedView = textureView
        uiHelper.attachTo(textureView)
    }

    /** Detaches only if [textureView] is the currently active surface host. */
    fun detachSurface(textureView: TextureView) {
        if (isDestroyed) return
        if (attachedView !== textureView) return
        uiHelper.detach()
        attachedView = null
    }

    /** Executes the 90 FPS 3-view Filament frame graph with rolling frame-time tracking & adaptive RT scaling. */
    fun renderFrame(
        frameTimeNanos: Long,
        timeSec: Float,
        transitionVignetteBoost: Float = 0f,
        onToggleLinearDepthPass: ((Boolean) -> Unit)? = null,
        onPrepareFrame: (GastricFilamentSession) -> Unit,
    ): Boolean {
        val sc = swapChain ?: return false
        if (isDestroyed || !uiHelper.isReadyToRender || surfaceWidth <= 0 || surfaceHeight <= 0) return false

        val cpuStartNs = System.nanoTime()
        if (lastFrameStartNs != 0L) {
            val deltaMs = ((cpuStartNs - lastFrameStartNs) * 1e-6f).coerceIn(1.0f, 100.0f)
            rollingFrameMs += (deltaMs - rollingFrameMs) * 0.12f
            rollingFps = (1000f / rollingFrameMs.coerceAtLeast(1f)).coerceIn(10f, 144f)
        }
        lastFrameStartNs = cpuStartNs

        onPrepareFrame(this)
        val vig = (0.18f + transitionVignetteBoost.coerceIn(0f, 0.16f))
        lensMatInst.setParameter("lensParams", timeSec % 1000f, vig, 0.0012f, 1.0f)

        if (!renderer.beginFrame(sc, frameTimeNanos)) return false
        renderer.render(opaqueView)
        if (useLinearDepthFallback) {
            onToggleLinearDepthPass?.invoke(true)
            renderer.render(depthFallbackView)
            onToggleLinearDepthPass?.invoke(false)
        }
        renderer.render(fluidBloomView)
        renderer.render(lensView)
        renderer.endFrame()

        val submitMs = ((System.nanoTime() - cpuStartNs) * 1e-6f).coerceIn(0.1f, 50.0f)
        lastGpuSubmitMs += (submitMs - lastGpuSubmitMs) * 0.15f

        // Lightweight dynamic resolution scaling if sustained frame budget exceeds 10.5 ms (target 90 FPS <= 10 ms)
        if (lastGpuSubmitMs > 10.5f && adaptiveScaleStep < 2) {
            slowFrameStreak++
            fastFrameStreak = 0
            if (slowFrameStreak >= 24) {
                slowFrameStreak = 0
                adaptiveScaleStep++
                val nextRt = computeAdaptiveRtSize(targetBaseRtSize, adaptiveScaleStep)
                if (nextRt != currentRtSize) {
                    Log.i(TAG, "90 FPS dynamic RT scale down -> ${nextRt}px (submit=${"%.1f".format(lastGpuSubmitMs)}ms)")
                    rebuildRenderTargets(nextRt)
                }
            }
        } else if (lastGpuSubmitMs < 6.5f && adaptiveScaleStep > 0) {
            fastFrameStreak++
            slowFrameStreak = 0
            if (fastFrameStreak >= 120) {
                fastFrameStreak = 0
                adaptiveScaleStep--
                val nextRt = computeAdaptiveRtSize(targetBaseRtSize, adaptiveScaleStep)
                if (nextRt != currentRtSize) {
                    Log.i(TAG, "90 FPS dynamic RT scale up -> ${nextRt}px (submit=${"%.1f".format(lastGpuSubmitMs)}ms)")
                    rebuildRenderTargets(nextRt)
                }
            }
        } else {
            slowFrameStreak = 0
            fastFrameStreak = 0
        }
        return true
    }

    private fun computeAdaptiveRtSize(basePx: Int, step: Int): Int {
        val factor = when (step) {
            0 -> 1.0f
            1 -> 0.85f
            else -> 0.72f
        }
        val raw = (basePx * factor).toInt()
        val aligned = (raw / 16) * 16
        return aligned.coerceIn(MIN_ADAPTIVE_RT_SIZE, FULLSCREEN_RT_SIZE)
    }

    fun retain(): GastricFilamentSession {
        refCount++
        return this
    }

    fun release() {
        refCount--
        if (refCount <= 0) {
            destroy()
        }
    }

    private fun rebuildRenderTargets(sizePx: Int) {
        destroyRenderTargets()
        currentRtSize = sizePx.coerceIn(256, FULLSCREEN_RT_SIZE)
        val vp = Viewport(0, 0, currentRtSize, currentRtSize)

        val sceneColor = Texture.Builder()
            .width(currentRtSize).height(currentRtSize).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA16F)
            .usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE)
            .build(engine)
        val sceneDepth = Texture.Builder()
            .width(currentRtSize).height(currentRtSize).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(if (useLinearDepthFallback) Texture.InternalFormat.DEPTH24 else Texture.InternalFormat.DEPTH32F)
            .usage(
                if (useLinearDepthFallback) Texture.Usage.DEPTH_ATTACHMENT
                else Texture.Usage.DEPTH_ATTACHMENT or Texture.Usage.SAMPLEABLE,
            )
            .build(engine)
        rtSceneColor = sceneColor
        rtSceneDepth = sceneDepth
        rtScene = RenderTarget.Builder()
            .texture(RenderTarget.AttachmentPoint.COLOR, sceneColor)
            .texture(RenderTarget.AttachmentPoint.DEPTH, sceneDepth)
            .build(engine)
        opaqueView.renderTarget = rtScene
        opaqueView.viewport = vp

        if (useLinearDepthFallback) {
            val linTex = Texture.Builder()
                .width(currentRtSize).height(currentRtSize).levels(1)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(Texture.InternalFormat.R16F)
                .usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE)
                .build(engine)
            rtLinearDepthTex = linTex
            rtLinearDepth = RenderTarget.Builder()
                .texture(RenderTarget.AttachmentPoint.COLOR, linTex)
                .texture(RenderTarget.AttachmentPoint.DEPTH, sceneDepth)
                .build(engine)
            depthFallbackView.renderTarget = rtLinearDepth
            depthFallbackView.viewport = vp
        }

        val compColor = Texture.Builder()
            .width(currentRtSize).height(currentRtSize).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE)
            .build(engine)
        val compDepth = Texture.Builder()
            .width(currentRtSize).height(currentRtSize).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.DEPTH24)
            .usage(Texture.Usage.DEPTH_ATTACHMENT)
            .build(engine)
        rtCompositeColor = compColor
        rtCompositeDepth = compDepth
        rtComposite = RenderTarget.Builder()
            .texture(RenderTarget.AttachmentPoint.COLOR, compColor)
            .texture(RenderTarget.AttachmentPoint.DEPTH, compDepth)
            .build(engine)
        fluidBloomView.renderTarget = rtComposite
        fluidBloomView.viewport = vp

        backdropMatInst.setParameter("sceneColorTex", sceneColor, linearClampSampler)
        lensMatInst.setParameter("compositeTex", compColor, linearClampSampler)
        activeSceneDepthTexture()?.let { depthTex ->
            onRenderTargetsRecreated?.invoke(sceneColor, depthTex, useLinearDepthFallback)
        }
    }

    private fun destroyRenderTargets() {
        val hadTargets = rtScene != null || rtLinearDepth != null || rtComposite != null
        opaqueView.renderTarget = null
        depthFallbackView.renderTarget = null
        fluidBloomView.renderTarget = null
        if (hadTargets) {
            engine.flushAndWait()
        }
        rtScene?.let { engine.destroyRenderTarget(it) }; rtScene = null
        rtLinearDepth?.let { engine.destroyRenderTarget(it) }; rtLinearDepth = null
        rtComposite?.let { engine.destroyRenderTarget(it) }; rtComposite = null
        rtSceneColor?.let { engine.destroyTexture(it) }; rtSceneColor = null
        rtSceneDepth?.let { engine.destroyTexture(it) }; rtSceneDepth = null
        rtLinearDepthTex?.let { engine.destroyTexture(it) }; rtLinearDepthTex = null
        rtCompositeColor?.let { engine.destroyTexture(it) }; rtCompositeColor = null
        rtCompositeDepth?.let { engine.destroyTexture(it) }; rtCompositeDepth = null
    }

    private fun createFullscreenEntity(matInst: MaterialInstance, priority: Int): Int {
        val entity = entityManager.create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 10f, 10f, 10f))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, fsVertexBuffer, fsIndexBuffer, 0, 3)
            .material(0, matInst)
            .culling(false)
            .receiveShadows(false)
            .castShadows(false)
            .priority(priority)
            .build(engine, entity)
        return entity
    }

    private fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        synchronized(SESSION_LOCK) {
            if (activeSession === this) activeSession = null
        }
        onRenderTargetsRecreated = null
        uiHelper.detach()
        attachedView = null
        swapChain?.let { engine.destroySwapChain(it) }; swapChain = null
        destroyRenderTargets()

        fluidScene.remove(backdropEntity)
        lensScene.remove(lensEntity)
        engine.destroyEntity(backdropEntity)
        engine.destroyEntity(lensEntity)
        entityManager.destroy(backdropEntity)
        entityManager.destroy(lensEntity)
        engine.destroyMaterialInstance(backdropMatInst)
        engine.destroyMaterialInstance(lensMatInst)
        engine.destroyVertexBuffer(fsVertexBuffer)
        engine.destroyIndexBuffer(fsIndexBuffer)

        engine.destroyView(opaqueView)
        engine.destroyView(depthFallbackView)
        engine.destroyView(fluidBloomView)
        engine.destroyView(lensView)
        engine.destroyScene(opaqueScene)
        engine.destroyScene(fluidScene)
        engine.destroyScene(lensScene)
        engine.destroyCameraComponent(cameraEntity)
        engine.destroyCameraComponent(lensCameraEntity)
        entityManager.destroy(cameraEntity)
        entityManager.destroy(lensCameraEntity)
        engine.destroyIndirectLight(indirectLight)
        engine.destroySkybox(skybox)
        engine.destroyColorGrading(colorGrading)

        materials.destroy(engine)
        resourceLoader.destroy()
        assetLoader.destroy()
        ubershaderProvider.destroyMaterials()
        ubershaderProvider.destroy()
        engine.destroyRenderer(renderer)
        engine.destroy()
        Log.i(TAG, "GastricFilamentSession destroyed cleanly")
    }

    companion object {
        private const val TAG = "GastricFilamentSession"
        const val INLINE_RT_SIZE: Int = 512
        const val FULLSCREEN_RT_SIZE: Int = 720
        const val MIN_ADAPTIVE_RT_SIZE: Int = 416

        private val libsInitialized = AtomicBoolean(false)
        private val SESSION_LOCK = Any()
        private var activeSession: GastricFilamentSession? = null

        /** Acquires or retains the single persistent [GastricFilamentSession] for Inline <-> Fullscreen sharing. */
        fun acquire(context: Context): GastricFilamentSession = synchronized(SESSION_LOCK) {
            ensureLibrariesInitialized()
            val existing = activeSession
            if (existing != null && !existing.isDestroyed) {
                existing.retain()
            } else {
                GastricFilamentSession(context.applicationContext).also { activeSession = it }
            }
        }

        private fun ensureLibrariesInitialized() {
            if (libsInitialized.compareAndSet(false, true)) {
                Filament.init()
                Gltfio.init()
                Utils.init()
            }
        }

        private fun isLikelyEmulator(): Boolean {
            val fp = Build.FINGERPRINT.lowercase()
            val model = Build.MODEL.lowercase()
            val hw = Build.HARDWARE.lowercase()
            val prod = Build.PRODUCT.lowercase()
            return fp.contains("generic") || fp.contains("emulator") ||
                model.contains("emulator") || model.contains("sdk_gphone") ||
                hw.contains("goldfish") || hw.contains("ranchu") ||
                prod.contains("sdk") || prod.contains("emulator")
        }

        private fun createBestEngine(context: Context): Engine {
            if (com.dissolvecrux.app.BuildConfig.DEBUG) {
                val override = runCatching {
                    java.io.File(context.cacheDir, "force_backend.txt")
                        .takeIf { it.isFile }
                        ?.readText()
                        ?.trim()
                        ?.lowercase()
                }.getOrNull()
                if (override == "vulkan") {
                    Log.i(TAG, "Debug backend override -> VULKAN")
                    return Engine.Builder().backend(Engine.Backend.VULKAN).build()
                } else if (override == "opengl") {
                    Log.i(TAG, "Debug backend override -> OPENGL")
                    return Engine.Builder().backend(Engine.Backend.OPENGL).build()
                }
            }
            val tryVulkan = !isLikelyEmulator() && Build.SUPPORTED_64_BIT_ABIS.any { it.contains("arm64") }
            if (tryVulkan) {
                runCatching {
                    return Engine.Builder().backend(Engine.Backend.VULKAN).build()
                }.onFailure { err ->
                    Log.w(TAG, "Vulkan init failed, falling back to OpenGL ES 3: ${err.message}")
                }
            }
            return Engine.Builder().backend(Engine.Backend.OPENGL).build()
        }

        private fun buildFullscreenTriangleBuffers(engine: Engine): Pair<VertexBuffer, IndexBuffer> {
            // Interleaved [posX, posY, posZ, u, v] for 3-vertex fullscreen clip triangle
            val verts = floatArrayOf(
                -1f, -1f, 0f, 0f, 0f,
                 3f, -1f, 0f, 2f, 0f,
                -1f,  3f, 0f, 0f, 2f,
            )
            val vbBuf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).apply {
                asFloatBuffer().put(verts)
            }
            val vb = VertexBuffer.Builder()
                .vertexCount(3)
                .bufferCount(1)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 20)
                .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, 20)
                .build(engine)
            vb.setBufferAt(engine, 0, vbBuf)

            val ibBuf = ByteBuffer.allocateDirect(6).order(ByteOrder.nativeOrder()).apply {
                asShortBuffer().put(shortArrayOf(0, 1, 2))
            }
            val ib = IndexBuffer.Builder()
                .indexCount(3)
                .bufferType(IndexBuffer.Builder.IndexType.USHORT)
                .build(engine)
            ib.setBuffer(engine, ibBuf)
            return vb to ib
        }

        // 3-band SH warm crimson-rose intracavity bounce radiance (blood-perfused warmth, never muddy gray-brown)
        private val GASTRIC_PLUM_ROSE_SH = floatArrayOf(
            0.195f, 0.056f, 0.058f,   // L00 (warm crimson-plum ambient base)
            0.022f, 0.007f, 0.007f,   // L1-1 (+Y slightly warmer Lesser/Antrum bounce)
            -0.012f, -0.004f, -0.004f, // L10
            0.014f, 0.004f, 0.004f,   // L11
            0.005f, 0.002f, 0.002f,   // L2-2
            -0.004f, -0.001f, -0.002f, // L2-1
            0.008f, 0.003f, 0.003f,   // L20
            0.003f, 0.001f, 0.001f,   // L21
            0.004f, 0.001f, 0.001f,   // L22
        )
    }
}
