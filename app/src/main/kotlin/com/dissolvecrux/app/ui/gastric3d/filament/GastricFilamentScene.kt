package com.dissolvecrux.app.ui.gastric3d.filament

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.dissolvecrux.app.ui.gastric3d.GastricCameraRig
import com.dissolvecrux.app.ui.gastric3d.anatomy.AnatVec3
import com.dissolvecrux.app.ui.gastric3d.anatomy.GastricAnatomyContract
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp

/**
 * Loads and manages the 6 runtime `.glb` models, Tier-1 sRGB/Linear textures,
 * `SM_Stomach_Centerline_Spline.json` anatomy contract, dual coaxial `5800 K` camera-parented
 * endoscopic LEDs with near-field ALC, and conditional J-turn shaft visibility.
 *
 * Gracefully tolerates missing runtime `.glb`/texture assets (logging a clean warning without
 * crashing) so pre-asset debug builds and headless tests remain 100% resilient.
 */
class GastricFilamentScene(
    val session: GastricFilamentSession,
) {
    val contract: GastricAnatomyContract

    val lumenAsset: FilamentAsset?
    val shaftAsset: FilamentAsset?
    val fluidAsset: FilamentAsset?
    val solidBolusAsset: FilamentAsset?
    val chymeAsset: FilamentAsset?
    val dropletBubbleAsset: FilamentAsset?

    val solidBolusPool: List<FilamentInstance>
    val chymePool: List<FilamentInstance>
    val dropletBubblePool: List<FilamentInstance>

    val mucosaMatInst: MaterialInstance
    val fluidMatInst: MaterialInstance
    private val shaftMatInst: MaterialInstance
    private val linearDepthMatInst: MaterialInstance

    // Chyme textures exposed for GastricBolusInstancer per-instance material creation
    val chymeBaseColorTex: Texture
    val chymeNormalTex: Texture
    val chymeOrmTex: Texture

    val hasRuntimeLumenMesh: Boolean
        get() = lumenAsset != null

    private val ownedTextures = ArrayList<Texture>(16)
    private val opaqueLedEntities: IntArray
    private val fluidLedEntities: IntArray
    private var shaftInScene: Boolean = false
    private var isDestroyed: Boolean = false

    private val repeatAnisoSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    ).apply { anisotropy = 4.0f }

    private val clampAnisoSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    ).apply { anisotropy = 4.0f }

    init {
        val assets = session.appContext.assets
        contract = loadAnatomyContract(assets)

        // Load Tier-1 textures with strict sRGB vs Linear format & non-premultiplied RGBA decoding
        val masterBase = loadTextureOrSolid(assets, "textures/T_Stomach_Master_BaseColor.webp", true, 0xFFBA7E78.toInt())
        val masterNormal = loadTextureOrSolid(assets, "textures/T_Stomach_Master_Normal.png", false, 0xFF8080FF.toInt())
        val masterOrm = loadTextureOrSolid(assets, "textures/T_Stomach_Master_ORM.png", false, 0xFFFF7300.toInt())
        val masterThickCoat = loadTextureOrSolid(assets, "textures/T_Stomach_Master_ThicknessCoat.png", false, 0x0080E614)
        val detailMucosaNorm = loadTextureOrSolid(assets, "textures/T_Stomach_Detail_Mucosa_Normal.png", false, 0xFF8080FF.toInt())
        val detailVilliNorm = loadTextureOrSolid(assets, "textures/T_Stomach_Detail_Villi_Normal.png", false, 0xFF8080FF.toInt())
        val detailCapMask = loadTextureOrSolid(assets, "textures/T_Stomach_Detail_Capillary_Mask.png", false, 0xFF004000.toInt())

        chymeBaseColorTex = loadTextureOrSolid(
            assets,
            "textures/T_Stomach_Chyme_BaseColor.webp",
            true,
            0xFFC9B596.toInt(),
            altPath = "textures/T_Stomach_Chyme_BaseColor.png",
        )
        chymeNormalTex = loadTextureOrSolid(assets, "textures/T_Stomach_Chyme_Normal.png", false, 0xFF8080FF.toInt())
        chymeOrmTex = loadTextureOrSolid(assets, "textures/T_Stomach_Chyme_ORM.png", false, 0xFFFF8C00.toInt())

        val fluidNormalTex = loadTextureOrSolid(assets, "textures/T_Stomach_GastricFluid_Normal.png", false, 0xFF8080FF.toInt())
        val fluidFoamTex = loadTextureOrSolid(
            assets,
            "textures/T_Stomach_GastricFluid_FoamBaseColor.webp",
            false,
            0xFFEBE8E2.toInt(),
            altPath = "textures/T_Stomach_GastricFluid_FoamBaseColor.png",
        )

        val shaftBaseTex = loadTextureOrSolid(assets, "textures/T_Endoscope_Shaft_BaseColor.png", true, 0xFF14161A.toInt())
        val shaftNormalTex = loadTextureOrSolid(assets, "textures/T_Endoscope_Shaft_Normal.png", false, 0xFF8080FF.toInt())
        val shaftOrmTex = loadTextureOrSolid(assets, "textures/T_Endoscope_Shaft_ORM.png", false, 0xFFFF3D00.toInt())

        shaftMatInst = session.materials.bolusOpaque.createInstance("endoscope_shaft_inst").apply {
            setParameter("chymeBaseColor", shaftBaseTex, clampAnisoSampler)
            setParameter("chymeNormal", shaftNormalTex, clampAnisoSampler)
            setParameter("chymeOrm", shaftOrmTex, clampAnisoSampler)
            setParameter("bolusTint", 0.87f, 0.87f, 0.87f, 0.74f) // 1.0x exact albedo, clearCoat ~0.65
            setParameter("bolusParams", 0f, 0f, 0f, 0f)
        }
        linearDepthMatInst = session.materials.linearDepthEncode.createInstance("linear_depth_inst")

        mucosaMatInst = session.materials.stomachMucosa.createInstance("stomach_mucosa_inst").apply {
            setParameter("masterBaseColor", masterBase, clampAnisoSampler)
            setParameter("masterNormal", masterNormal, clampAnisoSampler)
            setParameter("masterOrm", masterOrm, clampAnisoSampler)
            setParameter("masterThicknessCoat", masterThickCoat, clampAnisoSampler)
            setParameter("detailMucosaNormal", detailMucosaNorm, repeatAnisoSampler)
            setParameter("detailVilliNormal", detailVilliNorm, repeatAnisoSampler)
            setParameter("detailCapillaryMask", detailCapMask, repeatAnisoSampler)
            setParameter("timeAudio", 0f, 0.15f, 0.2f, 0f)
            setParameter("peristalsisParams", if (contract.isV2) 0.25f else 0.45f, 0.2f, 0f, 0.15f)
            setParameter("sphincterParams", 0.65f, 0.22f, 0.85f, 0f)
            setParameter("fluidChem", 0.88f, 0.90f, 0.92f, 0.08f)
            setParameter("fluidDynamics", contract.landmarks.fastingFluidY, 0f, 0f, 0f)
            val led = contract.optics.ledOffsetVec
            setParameter("scopeLight0", led.x, led.y, led.z, 0f)
            val duodGateStart = if (contract.isV2) 0.5400f else (contract.landmarks.pylorusS + 0.020f)
            setParameter(
                "anatGates",
                contract.effectivePeristalsisStartS,
                contract.effectivePylorusQuiescentStartS,
                duodGateStart,
                0f,
            )
        }

        fluidMatInst = session.materials.gastricFluid.createInstance("gastric_fluid_inst").apply {
            setParameter("fluidNormalTex", fluidNormalTex, repeatAnisoSampler)
            setParameter("fluidFoamTex", fluidFoamTex, repeatAnisoSampler)
            setParameter("timeAudio", 0f, 0.15f, 0.2f, 0f)
            setParameter("fluidChem", 0.88f, 0.90f, 0.92f, 0.08f)
            setParameter("fluidDynamics", contract.landmarks.fastingFluidY, 0f, 0f, 0f)
            setParameter(
                "depthConfig",
                if (session.useLinearDepthFallback) 1f else 0f,
                contract.optics.nearM,
                contract.optics.farM,
                0.0022f,
            )
        }

        // Load all 6 canonical .glb models from assets/models/
        lumenAsset = loadSingleGlb(assets, "models/SM_Stomach_Lumen_Runtime.glb")?.also { asset ->
            bindMaterialToAllPrimitives(asset.renderableEntities, mucosaMatInst)
            session.opaqueScene.addEntities(asset.entities)
        }
        shaftAsset = loadSingleGlb(assets, "models/SM_Endoscope_Shaft_JTurn.glb")?.also { asset ->
            bindMaterialToAllPrimitives(asset.renderableEntities, shaftMatInst)
        }
        fluidAsset = loadSingleGlb(assets, "models/SM_Gastric_FluidLake_Dynamic.glb")?.also { asset ->
            bindMaterialToAllPrimitives(asset.renderableEntities, fluidMatInst, disableCulling = true)
            session.fluidScene.addEntities(asset.entities)
        }

        val (solidAsset, solidList) = loadInstancedGlb(assets, "models/SM_Bolus_SolidFood_Set.glb", SOLID_POOL_SIZE)
        solidBolusAsset = solidAsset
        solidBolusPool = solidList

        val (chymeLoaded, chymeList) = loadInstancedGlb(assets, "models/SM_Chyme_Cluster_Set.glb", CHYME_POOL_SIZE)
        chymeAsset = chymeLoaded
        chymePool = chymeList

        val (dropAsset, dropList) = loadInstancedGlb(assets, "models/SM_Fluid_DropletBubble.glb", DROPLET_POOL_SIZE)
        dropletBubbleAsset = dropAsset
        dropletBubblePool = dropList

        // Create dual coaxial 5800 K medical LED spotlights for opaque & fluid scenes
        opaqueLedEntities = createDualCoaxialLeds(session.opaqueScene)
        fluidLedEntities = createDualCoaxialLeds(session.fluidScene)

        // Bind offscreen sceneColor & sceneDepth textures immediately
        session.activeSceneColorTexture()?.let { colorTex ->
            session.activeSceneDepthTexture()?.let { depthTex ->
                bindOffscreenTextures(colorTex, depthTex, session.useLinearDepthFallback)
            }
        }
    }

    /** Re-binds offscreen `RT_Scene` color and depth textures onto the fluid shader after resize. */
    fun bindOffscreenTextures(sceneColor: Texture, sceneDepth: Texture, useLinearFallback: Boolean) {
        if (isDestroyed) return
        fluidMatInst.setParameter("sceneColorTex", sceneColor, session.linearClampSampler())
        fluidMatInst.setParameter("sceneDepthTex", sceneDepth, session.nearestClampSampler())
        fluidMatInst.setParameter(
            "depthConfig",
            if (useLinearFallback) 1f else 0f,
            contract.optics.nearM,
            contract.optics.farM,
            0.0022f,
        )
    }

    /** Updates camera projection/pose and parented dual coaxial 5800 K LEDs with clinical near-field ALC. */
    fun updateCameraAndLights(pose: GastricCameraRig.CameraPose) {
        if (isDestroyed) return
        session.camera.lookAt(
            pose.eye.x.toDouble(), pose.eye.y.toDouble(), pose.eye.z.toDouble(),
            pose.target.x.toDouble(), pose.target.y.toDouble(), pose.target.z.toDouble(),
            pose.up.x.toDouble(), pose.up.y.toDouble(), pose.up.z.toDouble(),
        )

        val off = contract.optics.ledOffsetVec
        val ledLeft = pose.eye - pose.right * off.x + pose.up * off.y + pose.forward * off.z
        val ledRight = pose.eye + pose.right * off.x + pose.up * off.y + pose.forward * off.z

        // Clinical near-field ALC over 3..30 mm preventing mucosal specular blowout at close stations
        val clearanceM = contract.wallClearanceM(pose.eye).coerceIn(0.003f, 0.080f)
        val alcGain = 1.0f / (1.0f + 0.55f * exp(-clearanceM * clearanceM * 450.0f))
        val intensityCandela = BASE_LED_CANDELA * alcGain

        updateLedPair(opaqueLedEntities, ledLeft, ledRight, pose.forward, intensityCandela)
        updateLedPair(fluidLedEntities, ledLeft, ledRight, pose.forward, intensityCandela)
    }

    /** Temporarily swaps the stomach lumen material to `linear_depth_encode` for View 1b R16F fallback. */
    fun setLinearDepthPassOverride(enabled: Boolean) {
        if (isDestroyed) return
        val asset = lumenAsset ?: return
        bindMaterialToAllPrimitives(asset.renderableEntities, if (enabled) linearDepthMatInst else mucosaMatInst)
    }

    /** Shows `SM_Endoscope_Shaft_JTurn` strictly near retroflexed J-turn Fundus inspection (`> 0.02f`). */
    fun updateJTurnShaftVisibility(visibility: Float) {
        if (isDestroyed) return
        val asset = shaftAsset ?: return
        val shouldShow = visibility > 0.02f
        if (shouldShow == shaftInScene) return
        if (shouldShow) {
            session.opaqueScene.addEntities(asset.entities)
        } else {
            session.opaqueScene.removeEntities(asset.entities)
        }
        shaftInScene = shouldShow
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        val engine = session.engine

        if (shaftInScene) {
            shaftAsset?.let { session.opaqueScene.removeEntities(it.entities) }
            shaftInScene = false
        }
        lumenAsset?.let {
            session.opaqueScene.removeEntities(it.entities)
            session.assetLoader.destroyAsset(it)
        }
        shaftAsset?.let { session.assetLoader.destroyAsset(it) }
        fluidAsset?.let {
            session.fluidScene.removeEntities(it.entities)
            session.assetLoader.destroyAsset(it)
        }
        solidBolusAsset?.let { session.assetLoader.destroyAsset(it) }
        chymeAsset?.let { session.assetLoader.destroyAsset(it) }
        dropletBubbleAsset?.let { session.assetLoader.destroyAsset(it) }

        destroyLedPair(session.opaqueScene, opaqueLedEntities)
        destroyLedPair(session.fluidScene, fluidLedEntities)

        engine.destroyMaterialInstance(mucosaMatInst)
        engine.destroyMaterialInstance(fluidMatInst)
        engine.destroyMaterialInstance(shaftMatInst)
        engine.destroyMaterialInstance(linearDepthMatInst)
        for (tex in ownedTextures) {
            engine.destroyTexture(tex)
        }
        ownedTextures.clear()
    }

    private fun createDualCoaxialLeds(scene: com.google.android.filament.Scene): IntArray {
        val innerRad = (46.0 * PI / 180.0).toFloat()
        val outerRad = (65.0 * PI / 180.0).toFloat()
        return IntArray(2) {
            val entity = session.entityManager.create()
            LightManager.Builder(LightManager.Type.FOCUSED_SPOT)
                .color(1.00f, 0.985f, 0.975f) // 5800 K Olympus GIF-H190 white-light LED
                .intensityCandela(BASE_LED_CANDELA)
                .falloff(0.45f)
                .spotLightCone(innerRad, outerRad)
                .castShadows(false)
                .build(session.engine, entity)
            scene.addEntity(entity)
            entity
        }
    }

    private fun updateLedPair(
        entities: IntArray,
        leftPos: AnatVec3,
        rightPos: AnatVec3,
        dir: AnatVec3,
        candela: Float,
    ) {
        val lm = session.engine.lightManager
        val i0 = lm.getInstance(entities[0])
        if (i0 != 0) {
            lm.setPosition(i0, leftPos.x, leftPos.y, leftPos.z)
            lm.setDirection(i0, dir.x, dir.y, dir.z)
            lm.setIntensityCandela(i0, candela)
        }
        val i1 = lm.getInstance(entities[1])
        if (i1 != 0) {
            lm.setPosition(i1, rightPos.x, rightPos.y, rightPos.z)
            lm.setDirection(i1, dir.x, dir.y, dir.z)
            lm.setIntensityCandela(i1, candela)
        }
    }

    private fun destroyLedPair(scene: com.google.android.filament.Scene, entities: IntArray) {
        for (e in entities) {
            scene.remove(e)
            session.engine.destroyEntity(e)
            session.entityManager.destroy(e)
        }
    }

    private fun bindMaterialToAllPrimitives(
        renderables: IntArray,
        matInst: MaterialInstance,
        disableCulling: Boolean = false,
    ) {
        val rm = session.engine.renderableManager
        for (entity in renderables) {
            val ri = rm.getInstance(entity)
            if (ri == 0) continue
            val primCount = rm.getPrimitiveCount(ri)
            for (p in 0 until primCount) {
                rm.setMaterialInstanceAt(ri, p, matInst)
            }
            if (disableCulling) {
                rm.setCulling(ri, false)
            }
        }
    }

    private fun loadAnatomyContract(assets: AssetManager): GastricAnatomyContract = runCatching {
        assets.open("anatomy/SM_Stomach_Centerline_Spline.json").bufferedReader().use { reader ->
            GastricAnatomyContract.parseJson(reader.readText())
        }
    }.getOrElse { err ->
        Log.w(TAG, "Using compile-time GastricAnatomyContract.DEFAULT (${err.message})")
        GastricAnatomyContract.DEFAULT
    }

    private fun loadSingleGlb(assets: AssetManager, path: String): FilamentAsset? {
        val buf = readAssetToDirectBuffer(assets, path) ?: return null
        val asset = session.assetLoader.createAsset(buf)
        if (asset == null) {
            Log.w(TAG, "Failed to parse glb asset: $path")
            return null
        }
        session.resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        return asset
    }

    private fun loadInstancedGlb(
        assets: AssetManager,
        path: String,
        poolCount: Int,
    ): Pair<FilamentAsset?, List<FilamentInstance>> {
        val buf = readAssetToDirectBuffer(assets, path) ?: return null to emptyList()
        val instances = arrayOfNulls<FilamentInstance>(poolCount)
        val asset = session.assetLoader.createInstancedAsset(buf, instances)
        if (asset == null) {
            Log.w(TAG, "Failed to parse instanced glb asset: $path")
            return null to emptyList()
        }
        session.resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        return asset to instances.filterNotNull()
    }

    private fun readAssetToDirectBuffer(assets: AssetManager, path: String): ByteBuffer? = runCatching {
        assets.open(path).use { stream ->
            val bytes = stream.readBytes()
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                flip()
            }
        }
    }.getOrElse {
        Log.w(TAG, "Runtime asset not bundled yet (skipping cleanly): $path")
        null
    }

    private fun loadTextureOrSolid(
        assets: AssetManager,
        path: String,
        isSrgb: Boolean,
        fallbackArgb: Int,
        altPath: String? = null,
    ): Texture {
        val bitmap = decodeBitmapUnpremultiplied(assets, path)
            ?: altPath?.let { decodeBitmapUnpremultiplied(assets, it) }
        if (bitmap != null) {
            try {
                return uploadBitmapToTexture(bitmap, isSrgb)
            } finally {
                bitmap.recycle()
            }
        }
        Log.w(TAG, "Using solid fallback texture for missing asset: $path")
        return createSolidTexture(fallbackArgb, isSrgb)
    }

    private fun decodeBitmapUnpremultiplied(assets: AssetManager, path: String): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPremultiplied = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        assets.open(path).use { stream -> BitmapFactory.decodeStream(stream, null, opts) }
    }.getOrNull()

    private fun uploadBitmapToTexture(bitmap: Bitmap, isSrgb: Boolean): Texture {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val maxDim = maxOf(w, h)
        val mipLevels = (32 - Integer.numberOfLeadingZeros(maxDim)).coerceAtLeast(1)
        val format = if (isSrgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8

        val tex = Texture.Builder()
            .width(w).height(h).levels(mipLevels)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(format)
            .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
            .build(session.engine)

        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        bitmap.copyPixelsToBuffer(buf)
        buf.flip()
        tex.setImage(
            session.engine,
            0,
            Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE),
        )
        tex.generateMipmaps(session.engine)
        ownedTextures.add(tex)
        return tex
    }

    private fun createSolidTexture(argb: Int, isSrgb: Boolean): Texture {
        val r = ((argb ushr 16) and 0xFF).toByte()
        val g = ((argb ushr 8) and 0xFF).toByte()
        val b = (argb and 0xFF).toByte()
        val a = ((argb ushr 24) and 0xFF).toByte()
        val buf = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder())
        repeat(16) {
            buf.put(r).put(g).put(b).put(a)
        }
        buf.flip()
        val tex = Texture.Builder()
            .width(4).height(4).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(if (isSrgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
            .build(session.engine)
        tex.setImage(
            session.engine,
            0,
            Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE),
        )
        ownedTextures.add(tex)
        return tex
    }

    companion object {
        private const val TAG = "GastricFilamentScene"
        private const val BASE_LED_CANDELA = 1.65f
        const val SOLID_POOL_SIZE = 24
        const val CHYME_POOL_SIZE = 20
        const val DROPLET_POOL_SIZE = 32
    }
}
