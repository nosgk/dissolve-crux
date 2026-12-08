package com.dissolvecrux.app.ui.gastric3d.filament

import com.dissolvecrux.app.ui.gastric3d.GastricDigestionEngine
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-allocation Filament pool driver consuming [GastricDigestionEngine.packBolusRenderData]
 * (`64` particles x `16` floats in SI meters) and driving:
 * - **Opaque boluses** (`RICE_BOLUS`, `MEAL_BOLUS`, `CHYME_GLOB`) in `opaqueScene` via `bolus_opaque`.
 * - **Translucent air-side particles** (`WATER_STREAM`, `COLA_FIZZ`, `ACID_DROPLET`, `CO2_BUBBLE`)
 *   in `fluidScene` via `bolus_translucent` with manual depth-buffer air-side occlusion & near-lens fade.
 */
class GastricBolusInstancer(
    private val scene: GastricFilamentScene,
) {
    private class PooledSlot(
        val targetScene: Scene,
        val matInst: MaterialInstance,
        val variantEntities: IntArray, // mapped by sub-variant index (0..2)
        val meshReferenceRadiusM: Float,
    ) {
        var activeEntity: Int = 0
    }

    private val solidSlots: List<PooledSlot>
    private val chymeSlots: List<PooledSlot>
    private val dropletSlots: List<PooledSlot>

    private val packedScratch = FloatArray(GastricDigestionEngine.BOLUS_BUFFER_FLOATS)
    private val matScratch = FloatArray(16)
    private var isDestroyed: Boolean = false

    private val chymeSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    init {
        solidSlots = buildOpaquePool(
            asset = scene.solidBolusAsset,
            instances = scene.solidBolusPool,
            variantNames = arrayOf("SM_Bolus_Rice_01", "SM_Bolus_Meal_01", "SM_Bolus_Meal_02"),
            refRadiusM = 0.0075f,
        )
        chymeSlots = buildOpaquePool(
            asset = scene.chymeAsset,
            instances = scene.chymePool,
            variantNames = arrayOf("SM_Chyme_Glob_01", "SM_Chyme_Glob_02", "SM_Chyme_FoamRaft_01"),
            refRadiusM = 0.0065f,
        )
        dropletSlots = buildTranslucentPool(
            asset = scene.dropletBubbleAsset,
            instances = scene.dropletBubblePool,
            variantNames = arrayOf("SM_Fluid_Droplet_01", "SM_CO2_Bubble_01"),
            refRadiusM = 0.0035f,
        )

        scene.session.activeSceneDepthTexture()?.let { depthTex ->
            bindDepthTexture(depthTex, scene.session.useLinearDepthFallback)
        }
    }

    /** Re-binds the scene depth texture onto all translucent droplet/bubble material instances after RT resize. */
    fun bindDepthTexture(sceneDepth: Texture, useLinearFallback: Boolean) {
        if (isDestroyed) return
        val sampler = scene.session.nearestClampSampler()
        val linFlag = if (useLinearFallback) 1f else 0f
        val nearM = scene.contract.optics.nearM
        val farM = scene.contract.optics.farM
        for (i in dropletSlots.indices) {
            val mat = dropletSlots[i].matInst
            mat.setParameter("sceneDepthTex", sceneDepth, sampler)
            mat.setParameter("depthConfig", linFlag, nearM, farM, 0.0022f)
        }
    }

    /** Reads the latest lock-free bolus array from [state] and updates all active Filament instances. */
    fun applyFrame(state: GastricRenderState, timeSec: Float) {
        if (isDestroyed) return
        val count: Int
        synchronized(state.bolusLock) {
            count = state.activeBolusCount.coerceIn(0, GastricDigestionEngine.MAX_BOLUS_PARTICLES)
            if (count > 0) {
                state.bolusRenderData.copyInto(
                    destination = packedScratch,
                    destinationOffset = 0,
                    startIndex = 0,
                    endIndex = count * GastricDigestionEngine.BOLUS_INSTANCE_FLOATS,
                )
            }
        }

        var usedSolid = 0
        var usedChyme = 0
        var usedDroplet = 0

        val tm = scene.session.engine.transformManager
        tm.openLocalTransformTransaction()
        try {
            for (i in 0 until count) {
                val base = i * GastricDigestionEngine.BOLUS_INSTANCE_FLOATS
                val px = packedScratch[base + 0]
                val py = packedScratch[base + 1]
                val pz = packedScratch[base + 2]
                val radiusM = packedScratch[base + 3].coerceIn(0.0006f, 0.018f)

                val sr = packedScratch[base + 4].coerceIn(0f, 1f)
                val sg = packedScratch[base + 5].coerceIn(0f, 1f)
                val sb = packedScratch[base + 6].coerceIn(0f, 1f)
                val sa = packedScratch[base + 7].coerceIn(0f, 1f)

                val typeId = packedScratch[base + 8].roundToInt()
                val dissolve = packedScratch[base + 9].coerceIn(0f, 1f)
                val squish = packedScratch[base + 10].coerceIn(0f, 1f)
                val phase = packedScratch[base + 11]

                val tanX = packedScratch[base + 12]
                val tanY = packedScratch[base + 13]
                val tanZ = packedScratch[base + 14]

                // Accurate ~2.2 gamma sRGB -> Linear RGB for physically rich AgX dark-cavity chyme & droplet shading
                val linR = sr * sr * (0.85f + 0.15f * sr)
                val linG = sg * sg * (0.85f + 0.15f * sg)
                val linB = sb * sb * (0.85f + 0.15f * sb)

                val slot: PooledSlot
                val variantIdx: Int
                val tintW: Float
                when (typeId) {
                    2 -> { // RICE_BOLUS
                        if (usedSolid >= solidSlots.size) continue
                        slot = solidSlots[usedSolid++]
                        variantIdx = 0
                        tintW = (0.78f + dissolve * 0.20f).coerceIn(0f, 1f)
                    }
                    3 -> { // MEAL_BOLUS
                        if (usedSolid >= solidSlots.size) continue
                        slot = solidSlots[usedSolid++]
                        variantIdx = 1 + ((phase * 7.0f).toInt() and 1)
                        tintW = (0.76f + dissolve * 0.22f).coerceIn(0f, 1f)
                    }
                    4 -> { // CHYME_GLOB
                        if (usedChyme >= chymeSlots.size) continue
                        slot = chymeSlots[usedChyme++]
                        variantIdx = if (dissolve > 0.80f) 2 else ((phase * 5.0f).toInt() and 1)
                        tintW = 0.94f
                    }
                    6 -> { // CO2_BUBBLE
                        if (usedDroplet >= dropletSlots.size) continue
                        slot = dropletSlots[usedDroplet++]
                        variantIdx = 1
                        tintW = sa.coerceIn(0.22f, 0.82f)
                    }
                    else -> { // WATER_STREAM (0), COLA_FIZZ (1), ACID_DROPLET (5)
                        if (usedDroplet >= dropletSlots.size) continue
                        slot = dropletSlots[usedDroplet++]
                        variantIdx = 0
                        tintW = sa.coerceIn(0.28f, 0.88f)
                    }
                }

                val entity = selectVariantEntity(slot, variantIdx)
                if (entity == 0) continue
                activateSlotEntity(slot, entity)

                val baseScale = (radiusM / slot.meshReferenceRadiusM).coerceIn(0.15f, 3.2f)
                val axialScale = baseScale * (1.0f + squish * 0.65f)
                val radialScale = baseScale * (1.0f - squish * 0.28f).coerceAtLeast(0.45f)

                buildOrientedParticleMatrix(
                    px = px, py = py, pz = pz,
                    tanX = tanX, tanY = tanY, tanZ = tanZ,
                    spinRad = phase + timeSec * 0.35f,
                    radialScale = radialScale,
                    axialScale = axialScale,
                    out = matScratch,
                )
                val tmi = tm.getInstance(entity)
                if (tmi != 0) {
                    tm.setTransform(tmi, matScratch)
                }

                slot.matInst.setParameter("bolusTint", linR, linG, linB, tintW)
                slot.matInst.setParameter("bolusParams", dissolve, squish, timeSec % 1000f, typeId.toFloat())
            }
        } finally {
            tm.commitLocalTransformTransaction()
        }

        deactivateUnusedSlots(solidSlots, usedSolid)
        deactivateUnusedSlots(chymeSlots, usedChyme)
        deactivateUnusedSlots(dropletSlots, usedDroplet)
    }

    /** Detaches active bolus/chyme/droplet entities from scenes BEFORE `scene.destroy()` destroys their FilamentAssets. */
    fun detachFromScenes() {
        deactivateUnusedSlots(solidSlots, 0)
        deactivateUnusedSlots(chymeSlots, 0)
        deactivateUnusedSlots(dropletSlots, 0)
    }

    /** Destroys pooled MaterialInstances AFTER `scene.destroy()` has destroyed all referencing Renderable assets. */
    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        destroyPool(solidSlots)
        destroyPool(chymeSlots)
        destroyPool(dropletSlots)
    }

    private fun buildOpaquePool(
        asset: FilamentAsset?,
        instances: List<FilamentInstance>,
        variantNames: Array<String>,
        refRadiusM: Float,
    ): List<PooledSlot> {
        if (asset == null || instances.isEmpty()) return emptyList()
        val rm = scene.session.engine.renderableManager
        return instances.mapIndexed { idx, inst ->
            val matInst = scene.session.materials.bolusOpaque.createInstance("bolus_opaque_$idx").apply {
                setParameter("chymeBaseColor", scene.chymeBaseColorTex, chymeSampler)
                setParameter("chymeNormal", scene.chymeNormalTex, chymeSampler)
                setParameter("chymeOrm", scene.chymeOrmTex, chymeSampler)
                setParameter("bolusTint", 0.85f, 0.78f, 0.68f, 0.75f)
                setParameter("bolusParams", 0f, 0f, 0f, 2f)
            }
            val variants = resolveInstanceVariantEntities(asset, inst, variantNames)
            bindMaterialToEntities(rm, variants, matInst)
            PooledSlot(scene.session.opaqueScene, matInst, variants, refRadiusM)
        }
    }

    private fun buildTranslucentPool(
        asset: FilamentAsset?,
        instances: List<FilamentInstance>,
        variantNames: Array<String>,
        refRadiusM: Float,
    ): List<PooledSlot> {
        if (asset == null || instances.isEmpty()) return emptyList()
        val rm = scene.session.engine.renderableManager
        return instances.mapIndexed { idx, inst ->
            val matInst = scene.session.materials.bolusTranslucent.createInstance("bolus_trans_$idx").apply {
                setParameter("bolusTint", 0.82f, 0.90f, 0.96f, 0.55f)
                setParameter("bolusParams", 1f, 0f, 0f, 0f)
                setParameter(
                    "depthConfig",
                    if (scene.session.useLinearDepthFallback) 1f else 0f,
                    scene.contract.optics.nearM,
                    scene.contract.optics.farM,
                    0.0022f,
                )
            }
            val variants = resolveInstanceVariantEntities(asset, inst, variantNames)
            bindMaterialToEntities(rm, variants, matInst)
            PooledSlot(scene.session.fluidScene, matInst, variants, refRadiusM)
        }
    }

    private fun resolveInstanceVariantEntities(
        asset: FilamentAsset,
        instance: FilamentInstance,
        variantNames: Array<String>,
    ): IntArray {
        val rm = scene.session.engine.renderableManager
        val entities = instance.entities
        var firstRenderable = 0
        val out = IntArray(variantNames.size)
        for (entity in entities) {
            if (!rm.hasComponent(entity)) continue
            if (firstRenderable == 0) firstRenderable = entity
            val name = asset.getName(entity) ?: continue
            for (v in variantNames.indices) {
                if (name == variantNames[v] || name.startsWith(variantNames[v])) {
                    out[v] = entity
                }
            }
        }
        for (v in out.indices) {
            if (out[v] == 0) out[v] = firstRenderable
        }
        return out
    }

    private fun bindMaterialToEntities(
        rm: com.google.android.filament.RenderableManager,
        entities: IntArray,
        matInst: MaterialInstance,
    ) {
        for (entity in entities) {
            if (entity == 0) continue
            val ri = rm.getInstance(entity)
            if (ri == 0) continue
            val prims = rm.getPrimitiveCount(ri)
            for (p in 0 until prims) {
                rm.setMaterialInstanceAt(ri, p, matInst)
            }
            rm.setCulling(ri, false)
        }
    }

    private fun selectVariantEntity(slot: PooledSlot, variantIdx: Int): Int {
        if (slot.variantEntities.isEmpty()) return 0
        return slot.variantEntities[variantIdx.coerceIn(0, slot.variantEntities.lastIndex)]
    }

    private fun activateSlotEntity(slot: PooledSlot, desiredEntity: Int) {
        if (slot.activeEntity == desiredEntity) return
        if (slot.activeEntity != 0) {
            slot.targetScene.remove(slot.activeEntity)
        }
        slot.targetScene.addEntity(desiredEntity)
        slot.activeEntity = desiredEntity
    }

    private fun deactivateUnusedSlots(slots: List<PooledSlot>, usedCount: Int) {
        for (i in usedCount until slots.size) {
            val slot = slots[i]
            if (slot.activeEntity != 0) {
                slot.targetScene.remove(slot.activeEntity)
                slot.activeEntity = 0
            }
        }
    }

    private fun destroyPool(slots: List<PooledSlot>) {
        val engine = scene.session.engine
        for (i in slots.indices) {
            val slot = slots[i]
            if (slot.activeEntity != 0) {
                slot.targetScene.remove(slot.activeEntity)
                slot.activeEntity = 0
            }
            engine.destroyMaterialInstance(slot.matInst)
        }
    }

    companion object {
        /** Builds a flow-tangent aligned column-major 4x4 transform matrix with radial/axial squish. */
        private fun buildOrientedParticleMatrix(
            px: Float, py: Float, pz: Float,
            tanX: Float, tanY: Float, tanZ: Float,
            spinRad: Float,
            radialScale: Float,
            axialScale: Float,
            out: FloatArray,
        ) {
            // Normalize flow tangent -> local +Y axis
            val tLen = sqrt(tanX * tanX + tanY * tanY + tanZ * tanZ)
            val uyX: Float; val uyY: Float; val uyZ: Float
            if (tLen > 1e-4f) {
                uyX = tanX / tLen; uyY = tanY / tLen; uyZ = tanZ / tLen
            } else {
                uyX = 0f; uyY = 1f; uyZ = 0f
            }

            // Reference axis orthogonal to uy
            val refX = if (abs(uyX) < 0.85f) 1f else 0f
            val refY = if (abs(uyX) < 0.85f) 0f else 1f
            val refZ = 0f

            // ux0 = normalize(cross(ref, uy))
            var ux0X = refY * uyZ - refZ * uyY
            var ux0Y = refZ * uyX - refX * uyZ
            var ux0Z = refX * uyY - refY * uyX
            val uxLen = sqrt(ux0X * ux0X + ux0Y * ux0Y + ux0Z * ux0Z).coerceAtLeast(1e-5f)
            ux0X /= uxLen; ux0Y /= uxLen; ux0Z /= uxLen

            // uz0 = cross(ux0, uy)
            val uz0X = ux0Y * uyZ - ux0Z * uyY
            val uz0Y = ux0Z * uyX - ux0X * uyZ
            val uz0Z = ux0X * uyY - ux0Y * uyX

            // Organic spin around axial tangent uy
            val cs = cos(spinRad)
            val sn = sin(spinRad)
            val uxX = (ux0X * cs + uz0X * sn) * radialScale
            val uxY = (ux0Y * cs + uz0Y * sn) * radialScale
            val uxZ = (ux0Z * cs + uz0Z * sn) * radialScale

            val uzX = (-ux0X * sn + uz0X * cs) * radialScale
            val uzY = (-ux0Y * sn + uz0Y * cs) * radialScale
            val uzZ = (-ux0Z * sn + uz0Z * cs) * radialScale

            out[0] = uxX;              out[4] = uyX * axialScale; out[8]  = uzX; out[12] = px
            out[1] = uxY;              out[5] = uyY * axialScale; out[9]  = uzY; out[13] = py
            out[2] = uxZ;              out[6] = uyZ * axialScale; out[10] = uzZ; out[14] = pz
            out[3] = 0f;               out[7] = 0f;               out[11] = 0f;  out[15] = 1f
        }
    }
}
