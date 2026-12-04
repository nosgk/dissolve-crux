package com.dissolvecrux.app.ui.gastric3d

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import android.view.TextureView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Lock-free live physics state snapshot bridged from `LivingGastricPhysicsEngine` into the
 * dedicated OpenGL ES 3.0 render thread with zero per-frame allocations.
 */
internal class GastricRenderState {
    @Volatile var timeSec: Float = 0.6f
    @Volatile var clench: Float = 0.18f
    @Volatile var waveAmp: Float = 0.16f
    @Volatile var waveFreq: Float = 0.88f
    @Volatile var fluidLevel: Float = 0.34f
    @Volatile var sloshTilt: Float = 0.0f
    @Volatile var stationPos: Float = 2.0f
    @Volatile var bodyZone: Float = 0.50f
    @Volatile var lookYaw: Float = -0.14f
    @Volatile var lookPitch: Float = -0.06f
    @Volatile var camShakeX: Float = 0.0f
    @Volatile var camShakeY: Float = 0.0f
    @Volatile var camRollRad: Float = 0.0f
    @Volatile var reverbWet: Float = 0.35f
    @Volatile var bubbleActivity: Float = 0.30f
    @Volatile var reducedMotion: Boolean = false
}

/**
 * Compose-friendly `TextureView` hosting a dedicated EGL 1.4 / OpenGL ES 3.0 multi-pass
 * gastroscopy renderer:
 *
 *   Pass 1: 160x320 closed anatomical mucosa mesh -> offscreen `sceneFbo` (Color + Depth)
 *   Copy  : Fast `glBlitFramebuffer` of `sceneColorTex` -> `refractColorTex`
 *   Pass 2: 96x160 dynamic surface-tension meniscus fluid + Voronoi/real foam -> blends over `sceneFbo`
 *   Pass 3: Quarter-res low-threshold specular bright-pass + 2-pass wide Gaussian bloom blur
 *   Pass 4: Endoscopic objective lens post-processing (barrel distortion, vignette, bloom halation,
 *           peripheral lens moisture mist & bokeh water droplets, Filmic ACES tone mapping)
 */
internal class GastricEndoscopyTextureView(
    context: Context,
    private val renderState: GastricRenderState,
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderThread: GastricGlRenderThread? = null
    @Volatile private var hostPaused: Boolean = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun setHostPaused(paused: Boolean) {
        hostPaused = paused
        renderThread?.setPaused(paused)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        stopRenderThread()
        val thread = GastricGlRenderThread(
            appContext = context.applicationContext,
            surfaceTexture = surface,
            initialWidth = width,
            initialHeight = height,
            renderState = renderState,
        ).also {
            it.setPaused(hostPaused)
            it.start()
        }
        renderThread = thread
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onDetachedFromWindow() {
        stopRenderThread()
        super.onDetachedFromWindow()
    }

    private fun stopRenderThread() {
        val thread = renderThread ?: return
        renderThread = null
        thread.requestExitAndWait()
    }
}

private class GastricGlRenderThread(
    private val appContext: Context,
    private val surfaceTexture: SurfaceTexture,
    initialWidth: Int,
    initialHeight: Int,
    private val renderState: GastricRenderState,
) : Thread("GastricEndoscopyGL3") {

    companion object {
        private const val TAG = "GastricGlRenderThread"
        private const val NEAR_PLANE = 0.06f
        private const val FAR_PLANE = 9.0f
        private const val FOV_Y_DEG = 76.0f
    }

    private val lock = Object()
    @Volatile private var running = true
    @Volatile private var paused = false
    @Volatile private var pendingWidth = max(initialWidth, 1)
    @Volatile private var pendingHeight = max(initialHeight, 1)
    @Volatile private var sizeDirty = true

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    // GPU Meshes & PBR Textures
    private var mucosaMesh: GastricMeshBuilder.GpuMesh? = null
    private var fluidMesh: GastricMeshBuilder.GpuMesh? = null
    private var emptyVao: Int = 0
    private var textures: GastricTextureLoader.GastricPbrTextures? = null

    // Compiled GLSL ES 3.00 Shader Programs
    private var mucosaProgram = 0
    private var fluidProgram = 0
    private var bloomExtractProgram = 0
    private var bloomBlurProgram = 0
    private var lensCompositeProgram = 0

    // Cached Uniform Locations
    private var mLocViewProj = -1
    private var mLocTimeAudio = -1
    private var mLocFluidCam = -1
    private var mLocCamPos = -1
    private var mLocCamRight = -1
    private var mLocCamUp = -1
    private var mLocCamForward = -1
    private var mLocReverbWet = -1

    private var fLocViewProj = -1
    private var fLocTimeAudio = -1
    private var fLocFluidCam = -1
    private var fLocCamPos = -1
    private var fLocCamRight = -1
    private var fLocCamUp = -1
    private var fLocCamForward = -1
    private var fLocViewport = -1
    private var fLocNearFar = -1
    private var fLocBubbleAct = -1

    private var beLocTexelSize = -1
    private var bbLocDirection = -1
    private var lcLocViewport = -1
    private var lcLocLensParams = -1

    // Offscreen Render Targets (Scene Color+Depth, Refract Copy, Quarter-Res Bloom Ping-Pong)
    private var rtWidth = 0
    private var rtHeight = 0
    private var bloomWidth = 0
    private var bloomHeight = 0
    private var useHalfFloatColor = false

    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthTex = 0
    private var compositeFbo = 0
    private var compositeColorTex = 0
    private var bloomFboA = 0
    private var bloomTexA = 0
    private var bloomFboB = 0
    private var bloomTexB = 0

    // Pre-allocated camera matrices (zero GC churn per frame)
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)

    fun setPaused(isPaused: Boolean) {
        synchronized(lock) {
            paused = isPaused
            if (!isPaused) lock.notifyAll()
        }
    }

    fun onResize(width: Int, height: Int) {
        synchronized(lock) {
            pendingWidth = max(width, 1)
            pendingHeight = max(height, 1)
            sizeDirty = true
            lock.notifyAll()
        }
    }

    fun requestExitAndWait() {
        synchronized(lock) {
            running = false
            paused = false
            lock.notifyAll()
        }
        try {
            join(1200L)
        } catch (_: InterruptedException) {
            interrupt()
        }
    }

    override fun run() {
        if (!initEgl()) {
            Log.e(TAG, "Failed to initialize EGL / OpenGL ES 3.0 context.")
            releaseEgl()
            return
        }

        try {
            if (!initGlResources()) {
                Log.e(TAG, "Failed to initialize OpenGL ES 3.0 gastric resources.")
                return
            }

            while (running) {
                var w = 0
                var h = 0
                var needResize = false
                var shouldContinue = true
                synchronized(lock) {
                    while (running && paused) {
                        try {
                            lock.wait(200L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                    if (!running) {
                        shouldContinue = false
                    } else {
                        w = pendingWidth
                        h = pendingHeight
                        needResize = sizeDirty
                        sizeDirty = false
                    }
                }
                if (!shouldContinue) break

                if (needResize || w != rtWidth || h != rtHeight) {
                    rebuildFramebuffers(w, h)
                }

                if (rtWidth > 1 && rtHeight > 1 && sceneFbo != 0) {
                    renderFrame(rtWidth, rtHeight)
                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                }

                if (renderState.reducedMotion) {
                    synchronized(lock) {
                        if (running && !sizeDirty) {
                            try {
                                lock.wait(90L)
                            } catch (_: InterruptedException) {
                                // ignore
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error in GastricGlRenderThread", t)
        } finally {
            releaseGlResources()
            releaseEgl()
        }
    }

    // =========================================================================
    // EGL 1.4 + OPENGL ES 3.0 INITIALIZATION
    // =========================================================================

    private fun initEgl(): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false

        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        var ok = EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
        if (!ok) {
            // Fallback for EGL 1.4 drivers that expose ES3 contexts via ES2_BIT config flag
            val fallbackAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            ok = EGL14.eglChooseConfig(eglDisplay, fallbackAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
        }
        if (!ok) return false
        val config = configs[0] ?: return false

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, surfaceAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
        EGL14.eglSwapInterval(eglDisplay, 1)
        return true
    }

    private fun releaseEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    // =========================================================================
    // SHADERS, MESHES, PBR TEXTURES & OFFSCREEN FBO PIPELINE
    // =========================================================================

    private fun initGlResources(): Boolean {
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        useHalfFloatColor = ext.contains("GL_EXT_color_buffer_half_float") || ext.contains("GL_EXT_color_buffer_float")

        mucosaProgram = buildProgram(GastricShaders.MUCOSA_VERT, GastricShaders.MUCOSA_FRAG, "Mucosa")
        fluidProgram = buildProgram(GastricShaders.FLUID_VERT, GastricShaders.FLUID_FRAG, "Fluid")
        bloomExtractProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_EXTRACT_FRAG, "BloomExtract")
        bloomBlurProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_BLUR_FRAG, "BloomBlur")
        lensCompositeProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.LENS_COMPOSITE_FRAG, "LensComposite")

        if (mucosaProgram == 0 || fluidProgram == 0 || bloomExtractProgram == 0 || bloomBlurProgram == 0 || lensCompositeProgram == 0) {
            return false
        }

        // Cache uniform locations & bind fixed texture sampler slots once
        GLES30.glUseProgram(mucosaProgram)
        mLocViewProj = GLES30.glGetUniformLocation(mucosaProgram, "uViewProj")
        mLocTimeAudio = GLES30.glGetUniformLocation(mucosaProgram, "uTimeAudio")
        mLocFluidCam = GLES30.glGetUniformLocation(mucosaProgram, "uFluidCam")
        mLocCamPos = GLES30.glGetUniformLocation(mucosaProgram, "uCamPos")
        mLocCamRight = GLES30.glGetUniformLocation(mucosaProgram, "uCamRight")
        mLocCamUp = GLES30.glGetUniformLocation(mucosaProgram, "uCamUp")
        mLocCamForward = GLES30.glGetUniformLocation(mucosaProgram, "uCamForward")
        mLocReverbWet = GLES30.glGetUniformLocation(mucosaProgram, "uReverbWet")
        GLES30.glUniform1i(GLES30.glGetUniformLocation(mucosaProgram, "uAlbedoTex"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(mucosaProgram, "uNormalTex"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(mucosaProgram, "uHeightTex"), 2)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(mucosaProgram, "uRoughnessTex"), 3)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(mucosaProgram, "uFoamTex"), 4)

        GLES30.glUseProgram(fluidProgram)
        fLocViewProj = GLES30.glGetUniformLocation(fluidProgram, "uViewProj")
        fLocTimeAudio = GLES30.glGetUniformLocation(fluidProgram, "uTimeAudio")
        fLocFluidCam = GLES30.glGetUniformLocation(fluidProgram, "uFluidCam")
        fLocCamPos = GLES30.glGetUniformLocation(fluidProgram, "uCamPos")
        fLocCamRight = GLES30.glGetUniformLocation(fluidProgram, "uCamRight")
        fLocCamUp = GLES30.glGetUniformLocation(fluidProgram, "uCamUp")
        fLocCamForward = GLES30.glGetUniformLocation(fluidProgram, "uCamForward")
        fLocViewport = GLES30.glGetUniformLocation(fluidProgram, "uViewportSize")
        fLocNearFar = GLES30.glGetUniformLocation(fluidProgram, "uNearFar")
        fLocBubbleAct = GLES30.glGetUniformLocation(fluidProgram, "uBubbleActivity")
        GLES30.glUniform1i(GLES30.glGetUniformLocation(fluidProgram, "uSceneColorTex"), 5)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(fluidProgram, "uSceneDepthTex"), 6)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(fluidProgram, "uFoamTex"), 4)

        GLES30.glUseProgram(bloomExtractProgram)
        beLocTexelSize = GLES30.glGetUniformLocation(bloomExtractProgram, "uTexelSize")
        GLES30.glUniform1i(GLES30.glGetUniformLocation(bloomExtractProgram, "uSceneTex"), 0)

        GLES30.glUseProgram(bloomBlurProgram)
        bbLocDirection = GLES30.glGetUniformLocation(bloomBlurProgram, "uDirection")
        GLES30.glUniform1i(GLES30.glGetUniformLocation(bloomBlurProgram, "uInputTex"), 0)

        GLES30.glUseProgram(lensCompositeProgram)
        lcLocViewport = GLES30.glGetUniformLocation(lensCompositeProgram, "uViewportSize")
        lcLocLensParams = GLES30.glGetUniformLocation(lensCompositeProgram, "uLensParams")
        GLES30.glUniform1i(GLES30.glGetUniformLocation(lensCompositeProgram, "uSceneTex"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(lensCompositeProgram, "uBloomTex"), 1)
        GLES30.glUseProgram(0)

        // Upload high-density 160x320 closed gastric cavity + 96x160 dynamic meniscus fluid meshes
        mucosaMesh = GastricMeshBuilder.uploadToGpu(GastricMeshBuilder.buildClosedGastricCavityMesh())
        fluidMesh = GastricMeshBuilder.uploadToGpu(GastricMeshBuilder.buildDynamicFluidMesh())

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        emptyVao = vaos[0]

        // Load all 5 seamless real-gastroscopy PBR textures from assets/textures/
        textures = GastricTextureLoader.loadAll(appContext)
        return true
    }

    private fun rebuildFramebuffers(width: Int, height: Int) {
        releaseFramebuffers()
        rtWidth = max(width, 2)
        rtHeight = max(height, 2)
        bloomWidth = max(rtWidth / 4, 2)
        bloomHeight = max(rtHeight / 4, 2)

        // Try RGBA16F for true HDR pinpoint specular bloom, gracefully falling back to RGBA8
        if (useHalfFloatColor) {
            if (!createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = true)) {
                releaseFramebuffers()
                useHalfFloatColor = false
                createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = false)
            }
        } else {
            createFboSet(rtWidth, rtHeight, bloomWidth, bloomHeight, halfFloat = false)
        }
    }

    private fun createFboSet(w: Int, h: Int, bw: Int, bh: Int, halfFloat: Boolean): Boolean {
        val internalFmt = if (halfFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val dataType = if (halfFloat) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE

        fun allocColorTex(tw: Int, th: Int): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, tw, th, 0, GLES30.GL_RGBA, dataType, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun allocDepthTex(tw: Int, th: Int): Int {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_DEPTH_COMPONENT24,
                tw,
                th,
                0,
                GLES30.GL_DEPTH_COMPONENT,
                GLES30.GL_UNSIGNED_INT,
                null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun makeFbo(colorTex: Int, depthTex: Int): Int {
            val fbos = IntArray(1)
            GLES30.glGenFramebuffers(1, fbos, 0)
            val fbo = fbos[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, colorTex, 0)
            if (depthTex != 0) {
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, depthTex, 0)
            }
            val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            return if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) fbo else 0
        }

        sceneColorTex = allocColorTex(w, h)
        sceneDepthTex = allocDepthTex(w, h)
        sceneFbo = makeFbo(sceneColorTex, sceneDepthTex)

        // Separate color-only composite FBO (no depth attachment!) eliminates any GLES 3.0
        // depth-texture feedback loop when Fluid Pass samples both sceneColorTex and sceneDepthTex.
        compositeColorTex = allocColorTex(w, h)
        compositeFbo = makeFbo(compositeColorTex, 0)

        bloomTexA = allocColorTex(bw, bh)
        bloomFboA = makeFbo(bloomTexA, 0)

        bloomTexB = allocColorTex(bw, bh)
        bloomFboB = makeFbo(bloomTexB, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return sceneFbo != 0 && compositeFbo != 0 && bloomFboA != 0 && bloomFboB != 0
    }

    private fun releaseFramebuffers() {
        val fbos = intArrayOf(sceneFbo, compositeFbo, bloomFboA, bloomFboB).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
        val texs = intArrayOf(sceneColorTex, sceneDepthTex, compositeColorTex, bloomTexA, bloomTexB).filter { it != 0 }.toIntArray()
        if (texs.isNotEmpty()) GLES30.glDeleteTextures(texs.size, texs, 0)
        sceneFbo = 0; compositeFbo = 0; bloomFboA = 0; bloomFboB = 0
        sceneColorTex = 0; sceneDepthTex = 0; compositeColorTex = 0; bloomTexA = 0; bloomTexB = 0
    }

    private fun releaseGlResources() {
        releaseFramebuffers()
        mucosaMesh?.release(); mucosaMesh = null
        fluidMesh?.release(); fluidMesh = null
        if (emptyVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(emptyVao), 0)
            emptyVao = 0
        }
        textures?.release(); textures = null
        listOf(mucosaProgram, fluidProgram, bloomExtractProgram, bloomBlurProgram, lensCompositeProgram)
            .filter { it != 0 }
            .forEach { GLES30.glDeleteProgram(it) }
        mucosaProgram = 0; fluidProgram = 0; bloomExtractProgram = 0; bloomBlurProgram = 0; lensCompositeProgram = 0
    }

    // =========================================================================
    // 4-PASS REALISTIC ENDOSCOPY RENDERING PIPELINE
    // =========================================================================

    private fun renderFrame(w: Int, h: Int) {
        val tex = textures ?: return
        val mMesh = mucosaMesh ?: return
        val fMesh = fluidMesh ?: return

        val timeSec = renderState.timeSec
        val clench = renderState.clench
        val waveAmp = renderState.waveAmp
        val waveFreq = renderState.waveFreq
        val fluidLevel = renderState.fluidLevel
        val sloshTilt = renderState.sloshTilt
        val stationPos = renderState.stationPos
        val bodyZone = renderState.bodyZone
        val lookYaw = renderState.lookYaw
        val lookPitch = renderState.lookPitch
        val shakeX = renderState.camShakeX
        val shakeY = renderState.camShakeY
        val rollRad = renderState.camRollRad
        val reverbWet = renderState.reverbWet
        val bubbleAct = renderState.bubbleActivity

        // Build endoscope camera basis & view-projection matrix (looking down -Z)
        val w2 = (1f - abs(stationPos - 2f)).coerceIn(0f, 1f)
        val camX = shakeX + lookYaw * 0.22f * w2
        val camY = 0.04f + shakeY + lookPitch * 0.16f * w2
        val camZ = 0.0f

        val cp = cos(lookPitch)
        val sp = sin(lookPitch)
        val cy = cos(lookYaw)
        val sy = sin(lookYaw)
        val cr = cos(rollRad)
        val sr = sin(rollRad)

        // Forward vector starts at (0, 0, -1), pitch around X, yaw around Y
        val fwdX = -sy * cp
        val fwdY = sp
        val fwdZ = -cy * cp

        // Unrolled right & up
        val r0x = cy
        val r0y = 0f
        val r0z = -sy
        val u0x = sy * sp
        val u0y = cp
        val u0z = cy * sp

        // Apply subtle handheld endoscope roll around forward axis
        val rightX = r0x * cr + u0x * sr
        val rightY = r0y * cr + u0y * sr
        val rightZ = r0z * cr + u0z * sr
        val upX = -r0x * sr + u0x * cr
        val upY = -r0y * sr + u0y * cr
        val upZ = -r0z * sr + u0z * cr

        val aspect = w.toFloat() / max(h, 1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, FOV_Y_DEG, aspect, NEAR_PLANE, FAR_PLANE)
        Matrix.setLookAtM(
            viewMatrix,
            0,
            camX, camY, camZ,
            camX + fwdX, camY + fwdY, camZ + fwdZ,
            upX, upY, upZ,
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // Bind shared PBR texture slots 0..4 once for passes 1 & 2
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.albedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.normalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.heightTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.roughnessTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.foamTex)

        // ---------------------------------------------------------------------
        // PASS 1: Closed 160x320 Gastric Mucosa Geometry -> sceneFbo
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glClearColor(0.012f, 0.003f, 0.004f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        GLES30.glUseProgram(mucosaProgram)
        GLES30.glUniformMatrix4fv(mLocViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform4f(mLocTimeAudio, timeSec, clench, waveAmp, waveFreq)
        GLES30.glUniform4f(mLocFluidCam, fluidLevel, sloshTilt, stationPos, bodyZone)
        GLES30.glUniform3f(mLocCamPos, camX, camY, camZ)
        GLES30.glUniform3f(mLocCamRight, rightX, rightY, rightZ)
        GLES30.glUniform3f(mLocCamUp, upX, upY, upZ)
        GLES30.glUniform3f(mLocCamForward, fwdX, fwdY, fwdZ)
        GLES30.glUniform1f(mLocReverbWet, reverbWet)
        mMesh.draw()

        // ---------------------------------------------------------------------
        // SNAPSHOT COPY: Blit sceneFbo color -> compositeFbo (zero depth-feedback loop!)
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, sceneFbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, compositeFbo)
        GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)

        // ---------------------------------------------------------------------
        // PASS 2: Dynamic 96x160 Surface-Tension Meniscus Fluid + Bubbly Foam -> compositeFbo
        //         Reads sceneColorTex + sceneDepthTex cleanly with zero FBO feedback loop!
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, compositeFbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneDepthTex)

        GLES30.glUseProgram(fluidProgram)
        GLES30.glUniformMatrix4fv(fLocViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform4f(fLocTimeAudio, timeSec, clench, waveAmp, waveFreq)
        GLES30.glUniform4f(fLocFluidCam, fluidLevel, sloshTilt, stationPos, bodyZone)
        GLES30.glUniform3f(fLocCamPos, camX, camY, camZ)
        GLES30.glUniform3f(fLocCamRight, rightX, rightY, rightZ)
        GLES30.glUniform3f(fLocCamUp, upX, upY, upZ)
        GLES30.glUniform3f(fLocCamForward, fwdX, fwdY, fwdZ)
        GLES30.glUniform2f(fLocViewport, w.toFloat(), h.toFloat())
        GLES30.glUniform2f(fLocNearFar, NEAR_PLANE, FAR_PLANE)
        GLES30.glUniform1f(fLocBubbleAct, bubbleAct)
        fMesh.draw()

        // Unbind scene textures before bloom & lens composite passes
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        // ---------------------------------------------------------------------
        // PASS 3: Quarter-Res Specular Bloom (Extract -> Blur H -> Blur V)
        // ---------------------------------------------------------------------
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(emptyVao)

        // 3a) Bright-pass highlight extract from compositeColorTex -> bloomFboA
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES30.glUseProgram(bloomExtractProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, compositeColorTex)
        GLES30.glUniform2f(beLocTexelSize, 1.0f / w.toFloat(), 1.0f / h.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // 3b) Horizontal wide-radius Gaussian blur: bloomFboA -> bloomFboB
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
        GLES30.glUseProgram(bloomBlurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform2f(bbLocDirection, 1.85f / bloomWidth.toFloat(), 0.0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // 3c) Vertical wide-radius Gaussian blur: bloomFboB -> bloomFboA
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB)
        GLES30.glUniform2f(bbLocDirection, 0.0f, 1.85f / bloomHeight.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // ---------------------------------------------------------------------
        // PASS 4: Endoscopic Objective Lens Post-Processing -> Screen
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(lensCompositeProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, compositeColorTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform2f(lcLocViewport, w.toFloat(), h.toFloat())
        GLES30.glUniform4f(lcLocLensParams, timeSec, fluidLevel, shakeX, shakeY)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
    }

    // =========================================================================
    // SHADER COMPILATION & LINKING
    // =========================================================================

    private fun compileShader(type: Int, source: String, label: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) return 0
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            Log.e(TAG, "Shader compile error [$label]:\n$log")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun buildProgram(vertSrc: String, fragSrc: String, label: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc, "$label.vert")
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc, "$label.frag")
        if (fs == 0) {
            GLES30.glDeleteShader(vs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        if (prog == 0) {
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return 0
        }
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        val linked = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            Log.e(TAG, "Program link error [$label]:\n$log")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }
}
