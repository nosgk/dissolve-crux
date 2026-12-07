package com.dissolvecrux.app.ui.gastric3d.filament

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState

/**
 * Ref-counted persistent Filament 1.75.1 runtime bundle tying together the single
 * [GastricFilamentSession], loaded [GastricFilamentScene], [GastricDeformationDriver],
 * [GastricFluidController], and [GastricBolusInstancer].
 *
 * Retained across Inline <-> `GastricFullscreenDialog` toggles so switching surfaces swaps ONLY
 * the active [com.google.android.filament.SwapChain] (`< 5 ms`, zero asset/texture reload).
 */
class GastricFilamentRuntime private constructor(
    context: Context,
) {
    val session: GastricFilamentSession = GastricFilamentSession.acquire(context)
    val scene: GastricFilamentScene = GastricFilamentScene(session)
    val deformationDriver: GastricDeformationDriver = GastricDeformationDriver(scene)
    val fluidController: GastricFluidController = GastricFluidController(scene)
    val bolusInstancer: GastricBolusInstancer = GastricBolusInstancer(scene)

    private var refCount: Int = 1
    @Volatile var isDestroyed: Boolean = false
        private set

    init {
        session.setRenderTargetListener { sceneColor, sceneDepth, useLinearFallback ->
            if (!isDestroyed) {
                scene.bindOffscreenTextures(sceneColor, sceneDepth, useLinearFallback)
                bolusInstancer.bindDepthTexture(sceneDepth, useLinearFallback)
            }
        }
    }

    fun attachSurface(view: TextureView, isFullscreen: Boolean) {
        if (!isDestroyed) {
            session.attachSurface(view, isFullscreen)
        }
    }

    fun detachSurface(view: TextureView) {
        if (!isDestroyed) {
            session.detachSurface(view)
        }
    }

    /** Executes one 90 FPS Filament frame using zero-alloc reusable deformation buffers. */
    fun renderLiveFrame(frameTimeNanos: Long, renderState: GastricRenderState): Boolean {
        if (isDestroyed) return false
        val contract = scene.contract
        val pose = GastricCameraRig.evaluateLivePose(renderState, contract)
        val frame = renderState.buildDeformationFrame(contract, reuseBuffers = true)

        return session.renderFrame(
            frameTimeNanos = frameTimeNanos,
            timeSec = renderState.timeSec,
            transitionVignetteBoost = renderState.transitionVignetteBoost,
            onToggleLinearDepthPass = { enabled -> scene.setLinearDepthPassOverride(enabled) },
        ) {
            scene.updateCameraAndLights(pose, renderState.stationPos)
            deformationDriver.applyFrame(frame)
            fluidController.applyFrame(frame)
            bolusInstancer.applyFrame(renderState, renderState.timeSec)
        }
    }

    fun retain(): GastricFilamentRuntime {
        refCount++
        return this
    }

    fun release() {
        refCount--
        if (refCount <= 0) {
            destroy()
        }
    }

    private fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        synchronized(RUNTIME_LOCK) {
            if (activeRuntime === this) activeRuntime = null
        }
        session.setRenderTargetListener(null)
        bolusInstancer.detachFromScenes()
        scene.destroy()
        bolusInstancer.destroy()
        session.release()
        Log.i(TAG, "GastricFilamentRuntime released cleanly")
    }

    companion object {
        private const val TAG = "GastricFilamentRuntime"
        private val RUNTIME_LOCK = Any()
        private var activeRuntime: GastricFilamentRuntime? = null

        fun acquire(context: Context): GastricFilamentRuntime = synchronized(RUNTIME_LOCK) {
            val existing = activeRuntime
            if (existing != null && !existing.isDestroyed) {
                existing.retain()
            } else {
                GastricFilamentRuntime(context.applicationContext).also { activeRuntime = it }
            }
        }
    }
}

/**
 * Android [TextureView] hosting the persistent Google Filament 1.75.1 gastric endoscopy pipeline
 * with a vsync-locked 60 fps [Choreographer] loop synchronized to [GastricRenderState].
 */
class GastricFilamentTextureView(
    context: Context,
    private val renderState: GastricRenderState,
    private val isFullscreen: Boolean = false,
) : TextureView(context) {

    private var runtime: GastricFilamentRuntime? = null
    private var choreographerRunning: Boolean = false
    private var hostPaused: Boolean = false
    private var lastReducedMotionFrameNs: Long = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning || hostPaused) return
            val rt = runtime
            if (rt != null && !rt.isDestroyed) {
                val shouldDraw = if (renderState.reducedMotion) {
                    val elapsedNs = frameTimeNanos - lastReducedMotionFrameNs
                    if (elapsedNs >= REDUCED_MOTION_INTERVAL_NS || lastReducedMotionFrameNs == 0L) {
                        lastReducedMotionFrameNs = frameTimeNanos
                        true
                    } else {
                        false
                    }
                } else {
                    true
                }
                if (shouldDraw) {
                    runCatching {
                        rt.renderLiveFrame(frameTimeNanos, renderState)
                    }.onFailure { err ->
                        Log.e(TAG, "Filament renderFrame error", err)
                    }
                }
            }
            if (choreographerRunning && !hostPaused) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    init {
        isOpaque = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val rt = runtime ?: runCatching {
            GastricFilamentRuntime.acquire(context)
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize Filament runtime", err)
        }.getOrNull()
        runtime = rt
        rt?.attachSurface(this, isFullscreen)
        if (!hostPaused) {
            startFrameLoop()
        }
    }

    override fun onDetachedFromWindow() {
        stopFrameLoop()
        runtime?.detachSurface(this)
        runtime?.release()
        runtime = null
        super.onDetachedFromWindow()
    }

    fun setHostPaused(paused: Boolean) {
        if (hostPaused == paused) return
        hostPaused = paused
        if (paused) {
            stopFrameLoop()
        } else if (isAttachedToWindow) {
            startFrameLoop()
        }
    }

    fun requestImmediateRefresh() {
        if (!hostPaused && isAttachedToWindow) {
            lastReducedMotionFrameNs = 0L
            startFrameLoop()
        }
    }

    private fun startFrameLoop() {
        if (choreographerRunning) return
        choreographerRunning = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!choreographerRunning) return
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    companion object {
        private const val TAG = "GastricFilamentView"
        private const val REDUCED_MOTION_INTERVAL_NS = 66_000_000L // ~15 fps under reduced motion
    }
}

/**
 * Compose viewport host wrapping [GastricFilamentTextureView] with lifecycle pause/resume handling.
 * Used identically by both the inline rack monitor (`isFullscreen = false`) and
 * `GastricFullscreenDialog` (`isFullscreen = true`) sharing one persistent [GastricFilamentRuntime].
 */
@Composable
internal fun GastricFilamentViewportHost(
    renderState: GastricRenderState,
    isFullscreen: Boolean,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var filamentViewRef by remember { mutableStateOf<GastricFilamentTextureView?>(null) }

    DisposableEffect(lifecycleOwner, filamentViewRef) {
        val targetView = filamentViewRef
        if (targetView == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        targetView.setHostPaused(false)
                        targetView.requestImmediateRefresh()
                    }
                    Lifecycle.Event.ON_PAUSE -> targetView.setHostPaused(true)
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                targetView.setHostPaused(true)
            }
        }
    }

    AndroidView(
        factory = { context ->
            GastricFilamentTextureView(
                context = context,
                renderState = renderState,
                isFullscreen = isFullscreen,
            ).also { view ->
                view.isClickable = false
                view.isFocusable = false
                filamentViewRef = view
                view.requestImmediateRefresh()
            }
        },
        modifier = modifier,
        onRelease = { view ->
            view.setHostPaused(true)
            if (filamentViewRef === view) filamentViewRef = null
        },
    )
}
