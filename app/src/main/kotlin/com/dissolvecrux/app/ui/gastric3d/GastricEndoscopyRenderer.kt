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
import com.dissolvecrux.app.ui.gastric3d.anatomy.AnatVec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Compose-friendly `TextureView` hosting a dedicated EGL 1.4 / OpenGL ES 3.0 multi-pass
 * clinical gastroscopy renderer:
 *
 *   Pass 1: Watertight asymmetric 3D J-stomach mucosa (+ conditional retroflexed dark endoscope shaft)
 *           -> offscreen `sceneFbo` (Color + 24-bit Depth)
 *   Copy  : Fast `glBlitFramebuffer` of `sceneColorTex` -> `compositeColorTex`
 *   Pass 2: Gravity-locked strictly horizontal clear mucus lake -> blends over `compositeFbo`
 *           reading `sceneColorTex` + `sceneDepthTex` with zero FBO feedback loop
 *   Pass 3: Quarter-res gentle biological specular bloom (extract + H/V separable Gaussian blur)
 *   Pass 4: Square 1:1 clinical rounded-octagon endoscopic objective composite + filmic tone map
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

    /** Wakes the GL thread immediately (e.g. after returning from Fullscreen modal). */
    fun requestImmediateRefresh() {
        renderThread?.requestImmediateRefresh()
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

    // GPU Meshes & 8-Texture Histological PBR Atlas
    private var mucosaMesh: GastricMeshBuilder.GpuMesh? = null
    private var scopeMesh: GastricMeshBuilder.GpuMesh? = null
    private var fluidMesh: GastricMeshBuilder.GpuMesh? = null
    private var bolusMesh: GastricMeshBuilder.InstancedGpuMesh? = null
    private var emptyVao: Int = 0
    private var textures: GastricTextureLoader.GastricPbrTextures? = null

    // Compiled GLSL ES 3.00 Shader Programs
    private var mucosaProgram = 0
    private var bolusProgram = 0
    private var fluidProgram = 0
    private var bloomExtractProgram = 0
    private var bloomBlurProgram = 0
    private var lensCompositeProgram = 0

    // Cached Uniform Locations — Pass 1a (Mucosa & Retroflexed Scope)
    private var mLocViewProj = -1
    private var mLocTimeAudio = -1
    private var mLocMotility = -1
    private var mLocFluidInfo = -1
    private var mLocPeristalsis = -1
    private var mLocCardiaWave = -1
    private var mLocFluidChem = -1
    private var mLocCamPos = -1
    private var mLocCamRight = -1
    private var mLocCamUp = -1
    private var mLocCamForward = -1

    // Cached Uniform Locations — Pass 1b (Instanced 3D Bolus / Chyme / Stream / CO2 Bubbles)
    private var bLocViewProj = -1
    private var bLocTimeAudio = -1
    private var bLocFluidInfo = -1
    private var bLocCamPos = -1
    private var bLocCamRight = -1
    private var bLocCamUp = -1
    private var bLocCamForward = -1

    // Cached Uniform Locations — Pass 2 (Gravity-Locked Dynamic Digestive Mucus Lake)
    private var fLocViewProj = -1
    private var fLocTimeAudio = -1
    private var fLocFluidInfo = -1
    private var fLocFluidChem = -1
    private var fLocFluidFlow = -1
    private var fLocCamPos = -1
    private var fLocCamRight = -1
    private var fLocCamUp = -1
    private var fLocCamForward = -1
    private var fLocViewport = -1
    private var fLocNearFar = -1
    private var fLocBubbleAct = -1

    // Pre-allocated zero-GC instanced bolus staging buffers
    private val bolusLocalCopy = FloatArray(
        GastricMeshBuilder.MAX_BOLUS_PARTICLES * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS,
    )
    private val bolusInstanceBuf: FloatBuffer = ByteBuffer
        .allocateDirect(GastricMeshBuilder.MAX_BOLUS_PARTICLES * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    @Volatile private var immediateRefreshRequested = true

    // Cached Uniform Locations — Passes 3 & 4 (Bloom & Clinical Lens Composite)
    private var beLocTexelSize = -1
    private var bbLocDirection = -1
    private var lcLocViewport = -1
    private var lcLocLensParams = -1

    // Offscreen Render Targets (Scene Color+Depth, Composite Copy, Quarter-Res Bloom Ping-Pong)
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

    // Smoothly damped camera pose for silky wall-preset switches inside Gastric Body
    private var hasSmoothedPose = false
    private var smoothEye = AnatVec3(0f, 0f, 0f)
    private var smoothFwd = AnatVec3(0f, 0f, 1f)
    private var smoothUp = AnatVec3(0f, 1f, 0f)
    private var lastFrameNanos = 0L

    fun setPaused(isPaused: Boolean) {
        synchronized(lock) {
            paused = isPaused
            if (!isPaused) {
                immediateRefreshRequested = true
                hasSmoothedPose = false // Snap immediately on resume / fullscreen return (zero stale drift!)
                lock.notifyAll()
            }
        }
    }

    fun requestImmediateRefresh() {
        synchronized(lock) {
            immediateRefreshRequested = true
            lock.notifyAll()
        }
    }

    fun onResize(width: Int, height: Int) {
        synchronized(lock) {
            pendingWidth = max(width, 1)
            pendingHeight = max(height, 1)
            sizeDirty = true
            immediateRefreshRequested = true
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
            join(1500L)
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

                val wasImmediate = immediateRefreshRequested
                immediateRefreshRequested = false
                if (renderState.reducedMotion && !wasImmediate) {
                    synchronized(lock) {
                        if (running && !sizeDirty && !immediateRefreshRequested) {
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
    // SHADERS, MESHES, 8-TEXTURE HISTOLOGICAL ATLAS & OFFSCREEN FBO PIPELINE
    // =========================================================================

    private fun initGlResources(): Boolean {
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        useHalfFloatColor = ext.contains("GL_EXT_color_buffer_half_float") || ext.contains("GL_EXT_color_buffer_float")

        mucosaProgram = buildProgram(GastricShaders.MUCOSA_VERT, GastricShaders.MUCOSA_FRAG, "Mucosa")
        bolusProgram = buildProgram(GastricShaders.BOLUS_VERT, GastricShaders.BOLUS_FRAG, "Bolus")
        fluidProgram = buildProgram(GastricShaders.FLUID_VERT, GastricShaders.FLUID_FRAG, "Fluid")
        bloomExtractProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_EXTRACT_FRAG, "BloomExtract")
        bloomBlurProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.BLOOM_BLUR_FRAG, "BloomBlur")
        lensCompositeProgram = buildProgram(GastricShaders.POST_VERT, GastricShaders.LENS_COMPOSITE_FRAG, "LensComposite")

        if (mucosaProgram == 0 || bolusProgram == 0 || fluidProgram == 0 || bloomExtractProgram == 0 || bloomBlurProgram == 0 || lensCompositeProgram == 0) {
            return false
        }

        // Cache uniform locations & bind fixed texture sampler slots once (strictly matching Contract #8 & #50)
        GLES30.glUseProgram(mucosaProgram)
        mLocViewProj = GLES30.glGetUniformLocation(mucosaProgram, "uViewProj")
        mLocTimeAudio = GLES30.glGetUniformLocation(mucosaProgram, "uTimeAudio")
        mLocMotility = GLES30.glGetUniformLocation(mucosaProgram, "uMotility")
        mLocFluidInfo = GLES30.glGetUniformLocation(mucosaProgram, "uFluidInfo")
        mLocPeristalsis = GLES30.glGetUniformLocation(mucosaProgram, "uPeristalsis")
        mLocCardiaWave = GLES30.glGetUniformLocation(mucosaProgram, "uCardiaWave")
        mLocFluidChem = GLES30.glGetUniformLocation(mucosaProgram, "uFluidChem")
        mLocCamPos = GLES30.glGetUniformLocation(mucosaProgram, "uCamPos")
        mLocCamRight = GLES30.glGetUniformLocation(mucosaProgram, "uCamRight")
        mLocCamUp = GLES30.glGetUniformLocation(mucosaProgram, "uCamUp")
        mLocCamForward = GLES30.glGetUniformLocation(mucosaProgram, "uCamForward")
        setSamplerIfPresent(mucosaProgram, "uAlbedoTex", 0)
        setSamplerIfPresent(mucosaProgram, "uNormalTex", 1)
        setSamplerIfPresent(mucosaProgram, "uHeightTex", 2)
        setSamplerIfPresent(mucosaProgram, "uRoughnessTex", 3)
        setSamplerIfPresent(mucosaProgram, "uFoamTex", 4)
        setSamplerIfPresent(mucosaProgram, "uAntrumAlbedoTex", 7)
        setSamplerIfPresent(mucosaProgram, "uEsophagusAlbedoTex", 8)
        setSamplerIfPresent(mucosaProgram, "uDuodenumAlbedoTex", 9)

        GLES30.glUseProgram(bolusProgram)
        bLocViewProj = GLES30.glGetUniformLocation(bolusProgram, "uViewProj")
        bLocTimeAudio = GLES30.glGetUniformLocation(bolusProgram, "uTimeAudio")
        bLocFluidInfo = GLES30.glGetUniformLocation(bolusProgram, "uFluidInfo")
        bLocCamPos = GLES30.glGetUniformLocation(bolusProgram, "uCamPos")
        bLocCamRight = GLES30.glGetUniformLocation(bolusProgram, "uCamRight")
        bLocCamUp = GLES30.glGetUniformLocation(bolusProgram, "uCamUp")
        bLocCamForward = GLES30.glGetUniformLocation(bolusProgram, "uCamForward")

        GLES30.glUseProgram(fluidProgram)
        fLocViewProj = GLES30.glGetUniformLocation(fluidProgram, "uViewProj")
        fLocTimeAudio = GLES30.glGetUniformLocation(fluidProgram, "uTimeAudio")
        fLocFluidInfo = GLES30.glGetUniformLocation(fluidProgram, "uFluidInfo")
        fLocFluidChem = GLES30.glGetUniformLocation(fluidProgram, "uFluidChem")
        fLocFluidFlow = GLES30.glGetUniformLocation(fluidProgram, "uFluidFlow")
        fLocCamPos = GLES30.glGetUniformLocation(fluidProgram, "uCamPos")
        fLocCamRight = GLES30.glGetUniformLocation(fluidProgram, "uCamRight")
        fLocCamUp = GLES30.glGetUniformLocation(fluidProgram, "uCamUp")
        fLocCamForward = GLES30.glGetUniformLocation(fluidProgram, "uCamForward")
        fLocViewport = GLES30.glGetUniformLocation(fluidProgram, "uViewportSize")
        fLocNearFar = GLES30.glGetUniformLocation(fluidProgram, "uNearFar")
        fLocBubbleAct = GLES30.glGetUniformLocation(fluidProgram, "uBubbleActivity")
        setSamplerIfPresent(fluidProgram, "uFoamTex", 4)
        setSamplerIfPresent(fluidProgram, "uSceneColorTex", 5)
        setSamplerIfPresent(fluidProgram, "uSceneDepthTex", 6)

        GLES30.glUseProgram(bloomExtractProgram)
        beLocTexelSize = GLES30.glGetUniformLocation(bloomExtractProgram, "uTexelSize")
        setSamplerIfPresent(bloomExtractProgram, "uSceneTex", 0)

        GLES30.glUseProgram(bloomBlurProgram)
        bbLocDirection = GLES30.glGetUniformLocation(bloomBlurProgram, "uDirection")
        setSamplerIfPresent(bloomBlurProgram, "uInputTex", 0)

        GLES30.glUseProgram(lensCompositeProgram)
        lcLocViewport = GLES30.glGetUniformLocation(lensCompositeProgram, "uViewportSize")
        lcLocLensParams = GLES30.glGetUniformLocation(lensCompositeProgram, "uLensParams")
        setSamplerIfPresent(lensCompositeProgram, "uSceneTex", 0)
        setSamplerIfPresent(lensCompositeProgram, "uBloomTex", 1)
        GLES30.glUseProgram(0)

        // Upload cached immutable CPU meshes into this EGL context (<2 ms on Inline <-> Fullscreen toggle!)
        mucosaMesh = GastricMeshBuilder.uploadMucosaMesh(GastricMeshBuilder.getCachedMucosaMesh())
        scopeMesh = GastricMeshBuilder.uploadMucosaMesh(GastricMeshBuilder.getCachedScopeMesh())
        fluidMesh = GastricMeshBuilder.uploadFluidMesh(GastricMeshBuilder.getCachedFluidMesh())
        bolusMesh = GastricMeshBuilder.uploadInstancedBolusMesh(GastricMeshBuilder.getCachedBolusMesh())

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        emptyVao = vaos[0]

        // Load all 8 multi-zone histological PBR textures from assets/textures/
        textures = GastricTextureLoader.loadAll(appContext)
        return true
    }

    private fun setSamplerIfPresent(program: Int, name: String, unit: Int) {
        val loc = GLES30.glGetUniformLocation(program, name)
        if (loc >= 0) GLES30.glUniform1i(loc, unit)
    }

    private fun rebuildFramebuffers(width: Int, height: Int) {
        releaseFramebuffers()
        rtWidth = max(width, 2)
        rtHeight = max(height, 2)
        bloomWidth = max(rtWidth / 4, 2)
        bloomHeight = max(rtHeight / 4, 2)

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

        // Color-only composite FBO prevents GLES 3.0 depth-texture feedback loop during Fluid Pass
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
        scopeMesh?.release(); scopeMesh = null
        fluidMesh?.release(); fluidMesh = null
        bolusMesh?.release(); bolusMesh = null
        if (emptyVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(emptyVao), 0)
            emptyVao = 0
        }
        textures?.release(); textures = null
        listOf(mucosaProgram, bolusProgram, fluidProgram, bloomExtractProgram, bloomBlurProgram, lensCompositeProgram)
            .filter { it != 0 }
            .forEach { GLES30.glDeleteProgram(it) }
        mucosaProgram = 0; bolusProgram = 0; fluidProgram = 0
        bloomExtractProgram = 0; bloomBlurProgram = 0; lensCompositeProgram = 0
    }

    // =========================================================================
    // 4-PASS CLINICAL WHITE-LIGHT ENDOSCOPY PIPELINE
    // =========================================================================

    private fun renderFrame(w: Int, h: Int) {
        val tex = textures ?: return
        val mMesh = mucosaMesh ?: return
        val fMesh = fluidMesh ?: return

        val timeSec = renderState.timeSec
        val audioEnv = renderState.audioEnvelope.coerceIn(0f, 1f)
        val rugaeAmp = renderState.rugaeAmplitude.coerceIn(0f, 1f)
        val rugaeContraction = renderState.rugaeContraction.coerceIn(0f, 1f)
        val periPhase = renderState.peristalsisPhase
        val periWaveS = renderState.peristalsisWaveS.coerceIn(0.15f, 0.90f)
        val periWaveStr = renderState.peristalsisWaveStrength.coerceIn(0f, 1f)
        val cardiaAperture = renderState.cardiaAperture.coerceIn(0.05f, 1f)
        val esoWaveU = renderState.esophagusWaveU.coerceIn(0f, 1f)
        val esoWaveStr = renderState.esophagusWaveStrength.coerceIn(0f, 1f)
        val cavityDistension = renderState.cavityDistension.coerceIn(0f, 0.28f)
        val audioBeatPulse = renderState.audioBeatPulse.coerceIn(0f, 1f)
        val pylorusAperture = renderState.pylorusAperture.coerceIn(0f, 1f)
        val clench = renderState.clench.coerceIn(0f, 1f)
        val waveFreq = renderState.waveFreq
        val reverbWet = renderState.reverbWet.coerceIn(0f, 1f)
        val fluidLevel = renderState.fluidLevel.coerceIn(0f, 1f)
        val rawFluidY = renderState.fluidLevelY
        val fluidLevelY = if (rawFluidY.isFinite()) {
            rawFluidY.coerceIn(GastricMeshBuilder.MIN_FLUID_LEVEL_Y, GastricMeshBuilder.MAX_FLUID_LEVEL_Y)
        } else {
            GastricMeshBuilder.computeFluidLevelY(fluidLevel)
        }
        val fluidTintR = renderState.fluidColorTintR.coerceIn(0f, 1f)
        val fluidTintG = renderState.fluidColorTintG.coerceIn(0f, 1f)
        val fluidTintB = renderState.fluidColorTintB.coerceIn(0f, 1f)
        val fluidTurbidity = renderState.fluidTurbidity.coerceIn(0f, 1f)
        val fluidCarbonation = renderState.fluidCarbonation.coerceIn(0f, 1f)
        val fluidEmptyingFlow = renderState.fluidEmptyingFlow.coerceIn(0f, 1f)
        val sloshTilt = renderState.sloshTilt.coerceIn(-0.16f, 0.16f)
        val stationPos = renderState.stationPos.coerceIn(0f, 5f)
        val bodyZone = renderState.bodyZone.coerceIn(0f, 1f)
        val shakeX = renderState.camShakeX
        val shakeY = renderState.camShakeY
        val bubbleAct = renderState.bubbleActivity.coerceIn(0f, 1f)

        // Compute target off-center 3D endoscopic camera pose and softly damp wall-preset changes
        val targetPose = GastricCameraRig.evaluateLivePose(renderState)
        val nowNs = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((nowNs - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
        lastFrameNanos = nowNs

        val camEye: AnatVec3
        val camFwd: AnatVec3
        val camUp: AnatVec3
        val camRight: AnatVec3
        if (!hasSmoothedPose || renderState.reducedMotion || (targetPose.eye - smoothEye).length() > 1.35f) {
            smoothEye = targetPose.eye
            smoothFwd = targetPose.forward
            smoothUp = targetPose.up
            hasSmoothedPose = true
            camEye = targetPose.eye
            camFwd = targetPose.forward
            camRight = targetPose.right
            camUp = targetPose.up
        } else {
            val alpha = (1f - kotlin.math.exp(-dt * 12f)).coerceIn(0.05f, 1f)
            smoothEye = smoothEye * (1f - alpha) + targetPose.eye * alpha
            smoothFwd = (smoothFwd * (1f - alpha) + targetPose.forward * alpha).normalized()
            val rawUp = (smoothUp * (1f - alpha) + targetPose.up * alpha).normalized()
            camRight = smoothFwd.cross(rawUp).normalized()
            camUp = camRight.cross(smoothFwd).normalized()
            smoothUp = camUp
            camEye = smoothEye
            camFwd = smoothFwd
        }

        val aspect = w.toFloat() / max(h, 1).toFloat()
        Matrix.perspectiveM(
            projMatrix,
            0,
            GastricCameraRig.FOV_Y_DEG,
            aspect,
            GastricCameraRig.NEAR_PLANE,
            GastricCameraRig.FAR_PLANE,
        )
        Matrix.setLookAtM(
            viewMatrix,
            0,
            camEye.x, camEye.y, camEye.z,
            camEye.x + camFwd.x, camEye.y + camFwd.y, camEye.z + camFwd.z,
            camUp.x, camUp.y, camUp.z,
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // Bind all 8 multi-zone histological PBR textures to their exact contract units (0..4, 7..9)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.albedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.normalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.heightTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.roughnessTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.foamTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE7); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.antrumAlbedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE8); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.esophagusAlbedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE9); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.duodenumAlbedoTex)

        // ---------------------------------------------------------------------
        // PASS 1: 3D Asymmetric J-Stomach Mucosa + Optional Retroflexed Scope -> sceneFbo
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glClearColor(0.024f, 0.010f, 0.010f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        GLES30.glUseProgram(mucosaProgram)
        GLES30.glUniformMatrix4fv(mLocViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform4f(mLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
        GLES30.glUniform4f(mLocMotility, pylorusAperture, clench, waveFreq, reverbWet)
        GLES30.glUniform4f(mLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
        if (mLocPeristalsis >= 0) GLES30.glUniform4f(mLocPeristalsis, periWaveS, periWaveStr, cavityDistension, rugaeContraction)
        if (mLocCardiaWave >= 0) GLES30.glUniform4f(mLocCardiaWave, cardiaAperture, esoWaveU, esoWaveStr, audioBeatPulse)
        if (mLocFluidChem >= 0) GLES30.glUniform4f(mLocFluidChem, fluidTintR, fluidTintG, fluidTintB, fluidTurbidity)
        GLES30.glUniform3f(mLocCamPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(mLocCamRight, camRight.x, camRight.y, camRight.z)
        GLES30.glUniform3f(mLocCamUp, camUp.x, camUp.y, camUp.z)
        GLES30.glUniform3f(mLocCamForward, camFwd.x, camFwd.y, camFwd.z)
        mMesh.draw()

        // Draw dark flexible retroflexed endoscope insertion shaft emerging from Cardia during Fundus J-turn
        if (targetPose.scopeVisible) {
            scopeMesh?.draw()
        }

        // ---------------------------------------------------------------------
        // PASS 1b: Instanced 3D Bolus / Chyme / Liquid Stream / CO2 Bubbles -> sceneFbo
        //          Depth test+write ON so streams in air occlude fluid, submerged food/chyme refracts
        //          beneath Pass 2 fluid, and boluses depth-clip cleanly through Cardia & Pylorus!
        // ---------------------------------------------------------------------
        val bMesh = bolusMesh
        if (bMesh != null && bolusProgram != 0) {
            var bolusCount = 0
            synchronized(renderState.bolusLock) {
                bolusCount = renderState.activeBolusCount.coerceIn(0, GastricMeshBuilder.MAX_BOLUS_PARTICLES)
                if (bolusCount > 0) {
                    System.arraycopy(
                        renderState.bolusRenderData,
                        0,
                        bolusLocalCopy,
                        0,
                        bolusCount * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS,
                    )
                }
            }
            if (bolusCount > 0) {
                bolusInstanceBuf.position(0)
                bolusInstanceBuf.put(bolusLocalCopy, 0, bolusCount * GastricMeshBuilder.BOLUS_INSTANCE_FLOATS)
                bolusInstanceBuf.position(0)

                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthMask(true)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
                GLES30.glFrontFace(GLES30.GL_CCW)

                GLES30.glUseProgram(bolusProgram)
                if (bLocViewProj >= 0) GLES30.glUniformMatrix4fv(bLocViewProj, 1, false, viewProjMatrix, 0)
                if (bLocTimeAudio >= 0) GLES30.glUniform4f(bLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
                if (bLocFluidInfo >= 0) GLES30.glUniform4f(bLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
                if (bLocCamPos >= 0) GLES30.glUniform3f(bLocCamPos, camEye.x, camEye.y, camEye.z)
                if (bLocCamRight >= 0) GLES30.glUniform3f(bLocCamRight, camRight.x, camRight.y, camRight.z)
                if (bLocCamUp >= 0) GLES30.glUniform3f(bLocCamUp, camUp.x, camUp.y, camUp.z)
                if (bLocCamForward >= 0) GLES30.glUniform3f(bLocCamForward, camFwd.x, camFwd.y, camFwd.z)
                bMesh.drawInstanced(bolusInstanceBuf, bolusCount)
            }
        }

        // ---------------------------------------------------------------------
        // SNAPSHOT COPY: Blit sceneFbo color -> compositeFbo (zero depth-feedback loop!)
        // ---------------------------------------------------------------------
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, sceneFbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, compositeFbo)
        GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)

        // ---------------------------------------------------------------------
        // PASS 2: Strictly Horizontal Gravity-Locked Clear Mucus Lake -> compositeFbo
        //         Reads sceneColorTex(5) + sceneDepthTex(6) cleanly for exact 3D wall intersection!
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
        GLES30.glUniform4f(fLocTimeAudio, timeSec, audioEnv, rugaeAmp, periPhase)
        GLES30.glUniform4f(fLocFluidInfo, fluidLevelY, fluidLevel, stationPos, bodyZone)
        if (fLocFluidChem >= 0) GLES30.glUniform4f(fLocFluidChem, fluidTintR, fluidTintG, fluidTintB, fluidTurbidity)
        if (fLocFluidFlow >= 0) GLES30.glUniform4f(fLocFluidFlow, fluidCarbonation, fluidEmptyingFlow, sloshTilt, audioBeatPulse)
        GLES30.glUniform3f(fLocCamPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(fLocCamRight, camRight.x, camRight.y, camRight.z)
        GLES30.glUniform3f(fLocCamUp, camUp.x, camUp.y, camUp.z)
        GLES30.glUniform3f(fLocCamForward, camFwd.x, camFwd.y, camFwd.z)
        GLES30.glUniform2f(fLocViewport, w.toFloat(), h.toFloat())
        GLES30.glUniform2f(fLocNearFar, GastricCameraRig.NEAR_PLANE, GastricCameraRig.FAR_PLANE)
        GLES30.glUniform1f(fLocBubbleAct, bubbleAct)
        fMesh.draw()

        // Unbind scene textures before bloom & lens composite passes
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        // ---------------------------------------------------------------------
        // PASS 3: Quarter-Res Gentle Biological Specular Bloom (Extract -> H -> V)
        // ---------------------------------------------------------------------
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(emptyVao)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES30.glUseProgram(bloomExtractProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, compositeColorTex)
        GLES30.glUniform2f(beLocTexelSize, 1.0f / w.toFloat(), 1.0f / h.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
        GLES30.glUseProgram(bloomBlurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform2f(bbLocDirection, 1.85f / bloomWidth.toFloat(), 0.0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glUseProgram(bloomBlurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB)
        GLES30.glUniform2f(bbLocDirection, 0.0f, 1.85f / bloomHeight.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // ---------------------------------------------------------------------
        // PASS 4: Square 1:1 Clinical Rounded-Octagon Endoscopic Lens Composite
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
