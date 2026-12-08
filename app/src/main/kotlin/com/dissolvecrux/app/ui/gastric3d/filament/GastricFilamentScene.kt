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
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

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
    val mucusStrandAsset: FilamentAsset?
    val solidBolusAsset: FilamentAsset?
    val chymeAsset: FilamentAsset?
    val dropletBubbleAsset: FilamentAsset?

    val solidBolusPool: List<FilamentInstance>
    val chymePool: List<FilamentInstance>
    val dropletBubblePool: List<FilamentInstance>

    val mucosaMatInst: MaterialInstance
    val fluidMatInst: MaterialInstance
    private val mucusStrandMatInst: MaterialInstance?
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
    private var lastAppliedFovDeg: Float = GastricCameraRig.FOV_Y_DEG
    private var isDestroyed: Boolean = false

    // 90 FPS texture bandwidth optimization: trilinear on repeating detail maps, 2x aniso on hero master maps
    private val repeatDetailSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    private val clampAnisoSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    ).apply { anisotropy = 2.0f }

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
        // Prefer lacy RGBA saliva-bubble texture (alpha carries bubble rings), falling back cleanly if absent
        val fluidFoamTex = loadTextureOrSolid(
            assets,
            "textures/foam_bubble.png",
            false,
            0x38F4F2EE,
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
            setParameter("detailMucosaNormal", detailMucosaNorm, repeatDetailSampler)
            setParameter("detailVilliNormal", detailVilliNorm, repeatDetailSampler)
            setParameter("detailCapillaryMask", detailCapMask, repeatDetailSampler)
            setParameter("detailFoamTex", fluidFoamTex, repeatDetailSampler)
            setParameter("timeAudio", 0f, 0.15f, 0.2f, 0f)
            setParameter("peristalsisParams", if (contract.isV2) 0.25f else 0.45f, 0.2f, 0f, 1.0f)
            setParameter("sphincterParams", 0.65f, 0.22f, 0.0f, 0.65f)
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
            // Safe init default for shared livingMotion uniform (driven every frame by GastricDeformationDriver)
            setParameter("livingMotion", 0f, 0.18f, 0f, 0.5f)
        }

        fluidMatInst = session.materials.gastricFluid.createInstance("gastric_fluid_inst").apply {
            setParameter("fluidNormalTex", fluidNormalTex, repeatDetailSampler)
            setParameter("fluidFoamTex", fluidFoamTex, repeatDetailSampler)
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
            setParameter("livingMotion", 0f, 0.18f, 0f, 0.5f)
        }

        // Load runtime .glb models (black Fundus endoscope shaft permanently disabled for pure unobstructed dome view!)
        val lumenBuf = readAssetToDirectBuffer(assets, "models/SM_Stomach_Lumen_Runtime.glb")
        val lumenBaseNormalQuats = lumenBuf?.let { extractGlbBaseNormalQuats(it) }
        lumenAsset = lumenBuf?.let { createAssetFromBuffer(it, "models/SM_Stomach_Lumen_Runtime.glb") }?.also { asset ->
            if (lumenBaseNormalQuats != null) {
                populateMorphTargetBaseNormalQuats(asset, lumenBaseNormalQuats)
            }
            bindMaterialToAllPrimitives(asset.renderableEntities, mucosaMatInst)
            session.opaqueScene.addEntities(asset.entities)
        }
        shaftAsset = null
        fluidAsset = loadSingleGlb(assets, "models/SM_Gastric_FluidLake_Dynamic.glb")?.also { asset ->
            bindMaterialToAllPrimitives(asset.renderableEntities, fluidMatInst, disableCulling = true)
            session.fluidScene.addEntities(asset.entities)
        }

        // Optional translucent glistening mucus-bridge strands (SM_Mucus_Strands.glb) — null-safe when not bundled
        val loadedStrands = loadOptionalGlb(assets, "models/SM_Mucus_Strands.glb")
        if (loadedStrands != null) {
            val strandMat = session.materials.mucusStrand.createInstance("mucus_strand_inst").apply {
                setParameter("timeAudio", 0f, 0.15f, 0.2f, 0f)
                setParameter("fluidChem", 0.88f, 0.90f, 0.92f, 0.08f)
                setParameter(
                    "depthConfig",
                    if (session.useLinearDepthFallback) 1f else 0f,
                    contract.optics.nearM,
                    contract.optics.farM,
                    0.0022f,
                )
                setParameter("livingMotion", 0f, 0.18f, 0f, 0.5f)
            }
            bindMaterialToAllPrimitives(loadedStrands.renderableEntities, strandMat, disableCulling = true)
            session.fluidScene.addEntities(loadedStrands.entities)
            mucusStrandAsset = loadedStrands
            mucusStrandMatInst = strandMat
            Log.i(TAG, "Loaded optional SM_Mucus_Strands.glb (${loadedStrands.renderableEntities.size} renderables)")
        } else {
            mucusStrandAsset = null
            mucusStrandMatInst = null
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

    /** Re-binds offscreen `RT_Scene` color and depth textures onto the fluid & mucus strand shaders after resize. */
    fun bindOffscreenTextures(sceneColor: Texture, sceneDepth: Texture, useLinearFallback: Boolean) {
        if (isDestroyed) return
        val linFlag = if (useLinearFallback) 1f else 0f
        fluidMatInst.setParameter("sceneColorTex", sceneColor, session.linearClampSampler())
        fluidMatInst.setParameter("sceneDepthTex", sceneDepth, session.nearestClampSampler())
        fluidMatInst.setParameter(
            "depthConfig",
            linFlag,
            contract.optics.nearM,
            contract.optics.farM,
            0.0022f,
        )
        mucusStrandMatInst?.let { mat ->
            mat.setParameter("sceneDepthTex", sceneDepth, session.nearestClampSampler())
            mat.setParameter(
                "depthConfig",
                linFlag,
                contract.optics.nearM,
                contract.optics.farM,
                0.0022f,
            )
        }
    }

    /** Zero-alloc uniform sync for optional `SM_Mucus_Strands.glb` (no-op when not bundled). */
    fun updateMucusStrandUniforms(
        timeSec: Float,
        audioEnv: Float,
        rugaeAmp: Float,
        hrPulse: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        turbidity: Float,
    ) {
        val mat = mucusStrandMatInst ?: return
        if (isDestroyed) return
        mat.setParameter("timeAudio", timeSec, audioEnv, rugaeAmp, hrPulse)
        mat.setParameter("fluidChem", tintR, tintG, tintB, turbidity)
    }

    /**
     * Zero-alloc camera & dual coaxial 5800 K LED update with authentic endoscopic near-field ALC:
     * walls pressing within `< 1.5 cm` genuinely brighten and subtly blanch at wet peaks,
     * mid-distance (`2-5 cm`) renders rich blood-perfused contrast, and deep cavities (`> 6-9 cm`)
     * plunge naturally into dark plum-black.
     */
    fun updateCameraAndLights(pose: GastricCameraRig.CameraPose, stationPos: Float = 2.0f) {
        if (isDestroyed) return
        if (kotlin.math.abs(pose.fovYDeg - lastAppliedFovDeg) > 0.02f) {
            lastAppliedFovDeg = pose.fovYDeg
            session.camera.setProjection(
                pose.fovYDeg.toDouble(),
                1.0,
                contract.optics.nearM.toDouble(),
                contract.optics.farM.toDouble(),
                com.google.android.filament.Camera.Fov.VERTICAL,
            )
        }
        session.camera.lookAt(
            pose.eye.x.toDouble(), pose.eye.y.toDouble(), pose.eye.z.toDouble(),
            pose.target.x.toDouble(), pose.target.y.toDouble(), pose.target.z.toDouble(),
            pose.up.x.toDouble(), pose.up.y.toDouble(), pose.up.z.toDouble(),
        )

        val off = contract.optics.ledOffsetVec
        val lx = pose.eye.x - pose.right.x * off.x + pose.up.x * off.y + pose.forward.x * off.z
        val ly = pose.eye.y - pose.right.y * off.x + pose.up.y * off.y + pose.forward.y * off.z
        val lz = pose.eye.z - pose.right.z * off.x + pose.up.z * off.y + pose.forward.z * off.z

        val rx = pose.eye.x + pose.right.x * off.x + pose.up.x * off.y + pose.forward.x * off.z
        val ry = pose.eye.y + pose.right.y * off.x + pose.up.y * off.y + pose.forward.y * off.z
        val rz = pose.eye.z + pose.right.z * off.x + pose.up.z * off.y + pose.forward.z * off.z

        // Calibrated endoscopic near-field ALC: tames extreme <6mm blowout while letting close walls
        // (<1.5 cm) genuinely brighten & subtly blanch at peaks, and cavernous Body/Fundus stay vivid!
        val clearanceM = contract.wallClearanceM(pose.eye).coerceIn(0.003f, 0.095f)
        val alcGain = 1.0f / (1.0f + 0.85f * exp(-clearanceM * clearanceM * 1800.0f))
        // Smooth 7-station Hermite zone illumination curve (0=Cardia .. 6=Duodenum):
        // preserves photorealistic Fundus/Body (1.30/1.38) while taming narrow Cardia/Pylorus/Duodenum overexposure!
        val st = stationPos.coerceIn(0f, 6f)
        val i0 = st.toInt().coerceIn(0, 5)
        val frac = (st - i0).coerceIn(0f, 1f)
        val smoothT = frac * frac * (3f - 2f * frac)
        val zoneGain = STATION_ZONE_GAINS[i0] + (STATION_ZONE_GAINS[i0 + 1] - STATION_ZONE_GAINS[i0]) * smoothT
        val intensityCandela = BASE_LED_CANDELA * alcGain * zoneGain

        updateLedPairRaw(opaqueLedEntities, lx, ly, lz, rx, ry, rz, pose.forward.x, pose.forward.y, pose.forward.z, intensityCandela)
        updateLedPairRaw(fluidLedEntities, lx, ly, lz, rx, ry, rz, pose.forward.x, pose.forward.y, pose.forward.z, intensityCandela)
    }

    /** Temporarily swaps the stomach lumen material to `linear_depth_encode` for View 1b R16F fallback. */
    fun setLinearDepthPassOverride(enabled: Boolean) {
        if (isDestroyed) return
        val asset = lumenAsset ?: return
        bindMaterialToAllPrimitives(asset.renderableEntities, if (enabled) linearDepthMatInst else mucosaMatInst)
    }

    /** Black endoscope shaft permanently disabled so Fundus stays a pure unobstructed first-person dome view. */
    fun updateJTurnShaftVisibility(@Suppress("UNUSED_PARAMETER") visibility: Float) {
        // Intentionally disabled (no black shaft in Fundus)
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
        mucusStrandAsset?.let {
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
        mucusStrandMatInst?.let { engine.destroyMaterialInstance(it) }
        engine.destroyMaterialInstance(shaftMatInst)
        engine.destroyMaterialInstance(linearDepthMatInst)
        for (tex in ownedTextures) {
            engine.destroyTexture(tex)
        }
        ownedTextures.clear()
    }

    private fun createDualCoaxialLeds(scene: com.google.android.filament.Scene): IntArray {
        // Wide-angle Olympus GIF-H190 light-guide beam matched to 104 deg FOV (56 deg inner / 78 deg outer, 36 cm falloff)
        val innerRad = (56.0 * PI / 180.0).toFloat()
        val outerRad = (78.0 * PI / 180.0).toFloat()
        return IntArray(2) {
            val entity = session.entityManager.create()
            LightManager.Builder(LightManager.Type.FOCUSED_SPOT)
                .color(1.00f, 0.985f, 0.975f) // 5800 K Olympus GIF-H190 white-light LED
                .intensityCandela(BASE_LED_CANDELA)
                .falloff(0.36f)
                .spotLightCone(innerRad, outerRad)
                .castShadows(false)
                .build(session.engine, entity)
            scene.addEntity(entity)
            entity
        }
    }

    private fun updateLedPairRaw(
        entities: IntArray,
        lx: Float, ly: Float, lz: Float,
        rx: Float, ry: Float, rz: Float,
        dx: Float, dy: Float, dz: Float,
        candela: Float,
    ) {
        val lm = session.engine.lightManager
        val i0 = lm.getInstance(entities[0])
        if (i0 != 0) {
            lm.setPosition(i0, lx, ly, lz)
            lm.setDirection(i0, dx, dy, dz)
            lm.setIntensityCandela(i0, candela)
        }
        val i1 = lm.getInstance(entities[1])
        if (i1 != 0) {
            lm.setPosition(i1, rx, ry, rz)
            lm.setDirection(i1, dx, dy, dz)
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
        return createAssetFromBuffer(buf, path)
    }

    private fun createAssetFromBuffer(buf: ByteBuffer, path: String): FilamentAsset? {
        val asset = session.assetLoader.createAsset(buf)
        if (asset == null) {
            Log.w(TAG, "Failed to parse glb asset: $path")
            return null
        }
        session.resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        return asset
    }

    /**
     * Parses `meshes[0].primitives[0].attributes.NORMAL` (`VEC3 float32`) directly from a glTF 2.0
     * binary `.glb` buffer and packs each unit normal into Filament's exact `short4` quaternion
     * (`toTangentFrame(q, n)` -> `(n_i - baseN) == 0`).
     *
     * Workaround for Filament 1.81.1 `gltfio` allocating `MorphTargetBuffer` with `hasTangents=true`
     * and zeroed `short4(0,0,0,0)` on `POSITION`-only morph targets (which unpacks to `(0,0,+1)` and
     * flips `+Z`-facing lumen normals dark whenever morph weights are non-zero).
     */
    private fun extractGlbBaseNormalQuats(glbBuf: ByteBuffer): Pair<Int, ShortArray>? = runCatching {
        val buf = glbBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        buf.rewind()
        if (buf.remaining() < 28) return null
        val magic = buf.int
        val version = buf.int
        buf.int // total length
        if (magic != 0x46546C67 || version != 2) return null

        val jsonLen = buf.int
        val jsonType = buf.int
        if (jsonType != 0x4E4F534A || jsonLen <= 0 || buf.remaining() < jsonLen) return null
        val jsonBytes = ByteArray(jsonLen)
        buf.get(jsonBytes)

        if (buf.remaining() < 8) return null
        val binLen = buf.int
        val binType = buf.int
        if (binType != 0x004E4942 || binLen <= 0 || buf.remaining() < binLen) return null
        val binStart = buf.position()

        val root = JSONObject(String(jsonBytes, Charsets.UTF_8))
        val attrs = root.getJSONArray("meshes")
            .getJSONObject(0)
            .getJSONArray("primitives")
            .getJSONObject(0)
            .getJSONObject("attributes")
        if (!attrs.has("NORMAL")) return null

        val accIdx = attrs.getInt("NORMAL")
        val accessor = root.getJSONArray("accessors").getJSONObject(accIdx)
        if (accessor.optString("type") != "VEC3" || accessor.optInt("componentType") != 5126) return null
        val vCount = accessor.getInt("count")
        val bvIdx = accessor.getInt("bufferView")
        val bv = root.getJSONArray("bufferViews").getJSONObject(bvIdx)
        val byteOffset = bv.optInt("byteOffset", 0) + accessor.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", 12).coerceAtLeast(12)
        if (vCount <= 0 || byteOffset < 0 || byteOffset + (vCount - 1) * stride + 12 > binLen) return null

        val quats = ShortArray(vCount * 4)
        for (v in 0 until vCount) {
            val pos = binStart + byteOffset + v * stride
            var nx = buf.getFloat(pos)
            var ny = buf.getFloat(pos + 4)
            var nz = buf.getFloat(pos + 8)
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                nx /= len
                ny /= len
                nz /= len
            } else {
                nx = 0f
                ny = 0f
                nz = 1f
            }

            val qx: Float
            val qy: Float
            val qz: Float
            val qw: Float
            if (nz >= -0.999999f) {
                val s = sqrt(2f * (1f + nz))
                qx = -ny / s
                qy = nx / s
                qz = 0f
                qw = 0.5f * s
            } else {
                qx = 1f
                qy = 0f
                qz = 0f
                qw = 0f
            }

            val out = v * 4
            quats[out + 0] = (qx * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
            quats[out + 1] = (qy * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
            quats[out + 2] = (qz * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
            quats[out + 3] = (qw * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
        }
        vCount to quats
    }.onFailure { err ->
        Log.w(TAG, "Failed to extract base normal quats from lumen GLB: ${err.message}")
    }.getOrNull()

    /** Uploads base normal quaternions to every morph target tangent slice so `(n_i - baseN) == 0`. */
    private fun populateMorphTargetBaseNormalQuats(asset: FilamentAsset, normalData: Pair<Int, ShortArray>) {
        val (vCount, quats) = normalData
        val rm = session.engine.renderableManager
        for (entity in asset.renderableEntities) {
            val ri = rm.getInstance(entity)
            if (ri == 0) continue
            val mtb = rm.getMorphTargetBuffer(ri) ?: continue
            if (!mtb.hasTangents()) continue
            if (mtb.vertexCount != vCount) {
                Log.w(TAG, "MorphTargetBuffer vertexCount=${mtb.vertexCount} != GLB NORMAL count=$vCount; skipping quat fill")
                continue
            }
            for (t in 0 until mtb.count) {
                mtb.setTangentsAt(session.engine, t, quats, vCount, 0)
            }
            Log.i(TAG, "Populated MorphTargetBuffer base normal quats (verts=$vCount, targets=${mtb.count}, hasTangents=${mtb.hasTangents()})")
        }
    }

    private fun loadOptionalGlb(assets: AssetManager, path: String): FilamentAsset? {
        val buf = readAssetToDirectBuffer(assets, path, quiet = true) ?: return null
        val asset = session.assetLoader.createAsset(buf) ?: return null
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

    private fun readAssetToDirectBuffer(assets: AssetManager, path: String, quiet: Boolean = false): ByteBuffer? = runCatching {
        assets.open(path).use { stream ->
            val bytes = stream.readBytes()
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                flip()
            }
        }
    }.getOrElse {
        if (!quiet) {
            Log.w(TAG, "Runtime asset not bundled yet (skipping cleanly): $path")
        }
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
        private const val BASE_LED_CANDELA = 9.0f
        // Per-station LED gain: [Cardia, Fundus, Body, Angulus, Antrum, Pylorus, Duodenum]
        private val STATION_ZONE_GAINS = floatArrayOf(0.18f, 1.32f, 1.38f, 0.95f, 0.68f, 0.36f, 0.36f)
        const val SOLID_POOL_SIZE = 24
        const val CHYME_POOL_SIZE = 20
        const val DROPLET_POOL_SIZE = 32
    }
}
