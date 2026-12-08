package com.dissolvecrux.app.ui.gastric3d.filament

import android.content.Context
import android.util.Log
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.filamat.MaterialBuilder.BlendingMode
import com.google.android.filament.filamat.MaterialBuilder.CullingMode
import com.google.android.filament.filamat.MaterialBuilder.Optimization
import com.google.android.filament.filamat.MaterialBuilder.ParameterPrecision
import com.google.android.filament.filamat.MaterialBuilder.Platform
import com.google.android.filament.filamat.MaterialBuilder.SamplerFormat
import com.google.android.filament.filamat.MaterialBuilder.SamplerType
import com.google.android.filament.filamat.MaterialBuilder.Shading
import com.google.android.filament.filamat.MaterialBuilder.TargetApi
import com.google.android.filament.filamat.MaterialBuilder.UniformType
import com.google.android.filament.filamat.MaterialBuilder.Variable
import com.google.android.filament.filamat.MaterialBuilder.VertexAttribute
import com.google.android.filament.filamat.MaterialBuilder.VertexDomain
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Holds all compiled Filament 1.81.1 [Material] objects owned by [GastricFilamentSession].
 */
class CompiledGastricMaterials(
    val stomachMucosa: Material,
    val gastricFluid: Material,
    val bolusOpaque: Material,
    val bolusTranslucent: Material,
    val mucusStrand: Material,
    val lensEndoscope: Material,
    val sceneBackdrop: Material,
    val linearDepthEncode: Material,
) {
    fun destroy(engine: Engine) {
        engine.destroyMaterial(stomachMucosa)
        engine.destroyMaterial(gastricFluid)
        engine.destroyMaterial(bolusOpaque)
        engine.destroyMaterial(bolusTranslucent)
        engine.destroyMaterial(mucusStrand)
        engine.destroyMaterial(lensEndoscope)
        engine.destroyMaterial(sceneBackdrop)
        engine.destroyMaterial(linearDepthEncode)
    }
}

/**
 * Programmatic Filament 1.81.1 [MaterialBuilder] compiler with deterministic atomic `.filamat`
 * disk caching under `context.cacheDir/filament_materials/`.
 *
 * Compiles ONLY the active [Engine.Backend] (`VULKAN` or `OPENGL`) on cache miss, then immediately
 * invokes [MaterialBuilder.shutdown] to release native compiler memory.
 */
object GastricMaterialCompiler {
    private const val TAG = "GastricMatCompiler"
    private const val CACHE_DIR_NAME = "filament_materials"
    private const val SHADER_ABI_REV = "f1811_v8_calibrated_r2"

    fun compileAll(context: Context, engine: Engine): CompiledGastricMaterials {
        val targetApi = if (engine.backend == Engine.Backend.VULKAN) TargetApi.VULKAN else TargetApi.OPENGL
        val backendTag = if (targetApi == TargetApi.VULKAN) "vk" else "gl"
        val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

        var filamatInitialized = false
        fun ensureFilamat() {
            if (!filamatInitialized) {
                MaterialBuilder.init()
                filamatInitialized = true
            }
        }

        fun loadOrCompile(name: String, fingerprint: String, configure: (MaterialBuilder) -> Unit): Material {
            val hash8 = sha256Hex8("$SHADER_ABI_REV|$backendTag|$name|$fingerprint")
            val cacheFile = File(cacheDir, "${name}_${backendTag}_${hash8}.filamat")
            val cachedBytes = readCacheIfValid(cacheFile)
            if (cachedBytes != null) {
                val buf = ByteBuffer.allocateDirect(cachedBytes.size).apply {
                    put(cachedBytes)
                    flip()
                }
                return Material.Builder().payload(buf, buf.remaining()).build(engine)
            }

            ensureFilamat()
            val t0 = System.nanoTime()
            val builder = MaterialBuilder()
                .name(name)
                .platform(Platform.MOBILE)
                .targetApi(targetApi)
                .optimization(Optimization.PERFORMANCE)
                .flipUV(false)
            configure(builder)

            val pkg = builder.build()
            check(pkg.isValid()) { "Filament MaterialBuilder failed to compile '$name' ($backendTag)" }
            val compiledBuf = pkg.buffer
            val bytes = ByteArray(compiledBuf.remaining())
            compiledBuf.get(bytes)
            compiledBuf.rewind()
            writeCacheAtomic(cacheFile, bytes)
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            Log.i(TAG, "Compiled '$name' ($backendTag) in ${elapsedMs}ms (${bytes.size} bytes)")
            return Material.Builder().payload(compiledBuf, compiledBuf.remaining()).build(engine)
        }

        return try {
            CompiledGastricMaterials(
                stomachMucosa = loadOrCompile("stomach_mucosa", MUCOSA_VERT + MUCOSA_FRAG) { b ->
                    b.shading(Shading.LIT)
                        .blending(BlendingMode.OPAQUE)
                        .culling(CullingMode.BACK)
                        .specularAntiAliasing(true)
                        .specularAntiAliasingVariance(0.20f)
                        .specularAntiAliasingThreshold(0.22f)
                        .require(VertexAttribute.UV0)
                        .require(VertexAttribute.UV1)
                        .require(VertexAttribute.COLOR)
                        .variable(Variable.CUSTOM0, "vAnatMasks")
                        .variable(Variable.CUSTOM1, "vAnatParam")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "masterBaseColor")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "masterNormal")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "masterOrm")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "masterThicknessCoat")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "detailMucosaNormal")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "detailVilliNormal")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "detailCapillaryMask")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "detailFoamTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "timeAudio")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "peristalsisParams")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "sphincterParams")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "fluidChem")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "fluidDynamics")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "scopeLight0")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "anatGates")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "livingMotion")
                        .materialVertex(MUCOSA_VERT)
                        .material(MUCOSA_FRAG)
                },
                gastricFluid = loadOrCompile("gastric_fluid", FLUID_FRAG) { b ->
                    b.shading(Shading.LIT)
                        .blending(BlendingMode.TRANSPARENT)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.NONE)
                        .specularAntiAliasing(true)
                        .specularAntiAliasingVariance(0.12f)
                        .specularAntiAliasingThreshold(0.16f)
                        .require(VertexAttribute.UV0)
                        .require(VertexAttribute.COLOR)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.HIGH, "sceneColorTex")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.HIGH, "sceneDepthTex")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "fluidNormalTex")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "fluidFoamTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "timeAudio")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "fluidChem")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "fluidDynamics")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "depthConfig")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "livingMotion")
                        .material(FLUID_FRAG)
                },
                bolusOpaque = loadOrCompile("bolus_opaque", BOLUS_OPAQUE_FRAG) { b ->
                    b.shading(Shading.LIT)
                        .blending(BlendingMode.OPAQUE)
                        .culling(CullingMode.BACK)
                        .specularAntiAliasing(true)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "chymeBaseColor")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "chymeNormal")
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "chymeOrm")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "bolusTint")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "bolusParams")
                        .material(BOLUS_OPAQUE_FRAG)
                },
                bolusTranslucent = loadOrCompile("bolus_translucent", BOLUS_TRANSLUCENT_FRAG) { b ->
                    b.shading(Shading.LIT)
                        .blending(BlendingMode.TRANSPARENT)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.BACK)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.HIGH, "sceneDepthTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "bolusTint")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "bolusParams")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "depthConfig")
                        .material(BOLUS_TRANSLUCENT_FRAG)
                },
                mucusStrand = loadOrCompile("mucus_strand", MUCUS_STRAND_VERT + MUCUS_STRAND_FRAG) { b ->
                    b.shading(Shading.LIT)
                        .blending(BlendingMode.TRANSPARENT)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.NONE)
                        .specularAntiAliasing(true)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.HIGH, "sceneDepthTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "timeAudio")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "fluidChem")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "depthConfig")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "livingMotion")
                        .materialVertex(MUCUS_STRAND_VERT)
                        .material(MUCUS_STRAND_FRAG)
                },
                lensEndoscope = loadOrCompile("lens_endoscope", LENS_FRAG) { b ->
                    b.shading(Shading.UNLIT)
                        .blending(BlendingMode.OPAQUE)
                        .vertexDomain(VertexDomain.DEVICE)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.NONE)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "compositeTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "lensParams")
                        .material(LENS_FRAG)
                },
                sceneBackdrop = loadOrCompile("scene_backdrop", BACKDROP_FRAG) { b ->
                    b.shading(Shading.UNLIT)
                        .blending(BlendingMode.OPAQUE)
                        .vertexDomain(VertexDomain.DEVICE)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.NONE)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.HIGH, "sceneColorTex")
                        .material(BACKDROP_FRAG)
                },
                linearDepthEncode = loadOrCompile("linear_depth_encode", LINEAR_DEPTH_FRAG) { b ->
                    b.shading(Shading.UNLIT)
                        .blending(BlendingMode.OPAQUE)
                        .depthWrite(true)
                        .depthCulling(true)
                        .culling(CullingMode.BACK)
                        .material(LINEAR_DEPTH_FRAG)
                },
            )
        } finally {
            if (filamatInitialized) {
                MaterialBuilder.shutdown()
            }
        }
    }

    private fun readCacheIfValid(file: File): ByteArray? = runCatching {
        if (!file.isFile || file.length() < 64L) return null
        file.readBytes()
    }.getOrNull()

    private fun writeCacheAtomic(target: File, bytes: ByteArray) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) tmp.delete()
        }.onFailure { err ->
            Log.w(TAG, "Cache write skipped for ${target.name}: ${err.message}")
        }
    }

    private fun sha256Hex8(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return buildString(8) {
            for (i in 0 until 4) {
                val v = digest[i].toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }

    // =========================================================================
    // 1. STOMACH & DUODENUM MUCOSA — VISCERAL LIVING-FLESH ENDOSCOPY SHADER
    //    - Vertex: Unrestrained 3-part oblique dual-wave peristalsis (primary + relay),
    //      antral systole squeeze, asymmetric diaphragmatic breathing dome heave,
    //      double-peak cardiac pulse, writhing Body rugae, & 10-12 cpm duodenal accordion,
    //      with accurate analytical tangent-space normal slopes (+N = inward lumen constriction).
    //    - Fragment: Deep dark-cavity AO (0.14..1.0), exponential depth darkening (#060203),
    //      organic hyperemic perfusion mottling, pinpoint dual-LED wet clearcoat glints
    //      with micro-ripple normal breakup, supraline clinging saliva micro-foam, & strictly
    //      lit/occluded hemoglobin SSS (emissive.w = 0.0).
    // =========================================================================
    private const val MUCOSA_VERT = """
        void materialVertex(inout MaterialVertexInputs material) {
            vec4 vc = material.color;
            vec2 anat = material.uv1;
            material.vAnatMasks = vc;

            highp float t = mod(materialParams.timeAudio.x, 628.3185);
            float audioEma = clamp(materialParams.timeAudio.y, 0.0, 1.6);
            float rugaeAmp = clamp(materialParams.timeAudio.z, 0.0, 1.6);
            float hrPulse  = clamp(materialParams.timeAudio.w, -1.0, 1.0);

            highp float waveS = materialParams.peristalsisParams.x;
            float waveStr     = clamp(materialParams.peristalsisParams.y, 0.0, 2.0);
            highp float wavePhase = mod(materialParams.peristalsisParams.z, 628.3185);
            float motionScale = clamp(materialParams.peristalsisParams.w, 0.0, 2.5);

            highp float peristalsisStartS = materialParams.anatGates.x;
            highp float pylQuiescentS = materialParams.anatGates.y;
            highp float duodStartS = materialParams.anatGates.z;
            highp float duodPhase = mod(materialParams.anatGates.w, 628.3185);

            // Shared livingMotion uniform: x=breathPhaseWave(-1..+1), y=secondaryWaveS, z=antralSystole(0..1), w=duodSurge(0..1)
            float breathWave = clamp(materialParams.livingMotion.x, -1.0, 1.0);
            highp float secWaveS = materialParams.livingMotion.y;
            float antralSystole = clamp(materialParams.livingMotion.z, 0.0, 1.2);
            float duodSurge = clamp(materialParams.livingMotion.w, 0.0, 1.2);

            float theta = anat.y * 6.2831853;
            float foldMask = clamp(vc.r, 0.0, 1.0);
            float ridgeCrest = clamp(vc.b, 0.0, 1.0);

            // Hard physiological gates: traveling gastric peristalsis strictly 0 in Esophagus, Fundus, & Pyloric barrier
            float gMob = vc.g * step(peristalsisStartS, anat.x) * step(anat.x, pylQuiescentS);
            float isStomachWall = step(0.0, anat.x) * step(anat.x, pylQuiescentS);
            float antrumMask = smoothstep(0.34, 0.43, anat.x) * (1.0 - smoothstep(0.495, pylQuiescentS, anat.x));
            float dMob = vc.g * smoothstep(duodStartS, duodStartS + 0.024, anat.x);

            // (A) 3-PART OBLIQUE TRAVELING PERISTALTIC WAVES (PRIMARY + SECONDARY RELAY)
            //     In SM_Stomach_Lumen_Runtime.glb, unit worldNormal points INWARD toward centerline:
            //     +dispM = inward muscular constriction, -dispM = outward elastic dilation/bulge!
            float warpArg1 = theta + 0.55 + wavePhase * 0.24;
            float warpArg2 = 2.0 * theta - 0.85 - wavePhase * 0.17;
            float obliqueWarp = 0.014 * sin(warpArg1) + 0.008 * cos(warpArg2);
            float dWarpDth = 0.014 * cos(warpArg1) - 0.016 * sin(warpArg2);
            highp float sWarped = anat.x + obliqueWarp;

            // Asymmetric 2-lobe elliptical + 3-lobe cloverleaf muscular wall squeezing
            float lobePh2 = 2.0 * theta + 0.65 + wavePhase * 0.36 + anat.x * 6.2;
            float lobePh3 = 3.0 * theta - 1.05 - wavePhase * 0.28 + anat.x * 8.4;
            float asymLobe = 0.58 * cos(lobePh2) + 0.42 * cos(lobePh3);
            float dAsymDth = -1.16 * sin(lobePh2) - 1.26 * sin(lobePh3);
            float dAsymDs  = -3.596 * sin(lobePh2) - 3.528 * sin(lobePh3);
            float lobeMul  = 0.76 + 0.34 * asymLobe;

            float waveSigma = mix(0.056, 0.036, antrumMask);
            float invSigma = 1.0 / waveSigma;
            float basePinchAmp = mix(0.0044, 0.0062, antrumMask) * (0.42 + 0.58 * waveStr) * min(motionScale, 2.0) * gMob;

            // Primary wave: leading outward bulge + deep inward constriction + trailing viscoelastic rebound
            float d1 = (sWarped - waveS) * invSigma;
            float d1Ahead = d1 - 1.55;
            float d1Behind = d1 + 1.60;
            float c1 = exp(-d1 * d1);
            float a1 = exp(-d1Ahead * d1Ahead * 0.60);
            float b1 = exp(-d1Behind * d1Behind * 0.55);
            float w1Disp = basePinchAmp * (c1 * lobeMul - a1 * 0.50 - b1 * 0.38);
            float dc1Ds = (-2.0 * d1 * invSigma) * c1;
            float da1Ds = (-1.20 * d1Ahead * invSigma) * a1;
            float db1Ds = (-1.10 * d1Behind * invSigma) * b1;
            float dw1Ds = basePinchAmp * (dc1Ds * lobeMul + c1 * 0.34 * dAsymDs - da1Ds * 0.50 - db1Ds * 0.38);
            float dw1Dth = basePinchAmp * ((dc1Ds * lobeMul - da1Ds * 0.50 - db1Ds * 0.38) * dWarpDth + c1 * 0.34 * dAsymDth);

            // Secondary trailing relay wave (livingMotion.y) so a new wave is always rolling down Body -> Antrum
            float secActive = step(peristalsisStartS + 0.005, secWaveS) * step(secWaveS, pylQuiescentS);
            float d2 = (sWarped - secWaveS) * invSigma;
            float d2Ahead = d2 - 1.55;
            float d2Behind = d2 + 1.60;
            float c2 = exp(-d2 * d2);
            float a2 = exp(-d2Ahead * d2Ahead * 0.60);
            float b2 = exp(-d2Behind * d2Behind * 0.55);
            float secAmp = basePinchAmp * 0.76 * secActive;
            float w2Disp = secAmp * (c2 * lobeMul - a2 * 0.46 - b2 * 0.34);
            float dc2Ds = (-2.0 * d2 * invSigma) * c2;
            float da2Ds = (-1.20 * d2Ahead * invSigma) * a2;
            float db2Ds = (-1.10 * d2Behind * invSigma) * b2;
            float dw2Ds = secAmp * (dc2Ds * lobeMul + c2 * 0.34 * dAsymDs - da2Ds * 0.46 - db2Ds * 0.34);
            float dw2Dth = secAmp * ((dc2Ds * lobeMul - da2Ds * 0.46 - db2Ds * 0.34) * dWarpDth + c2 * 0.34 * dAsymDth);

            // Continuous asymmetric rolling wave train along Body -> Antrum
            float trainPh = sWarped * 24.0 - wavePhase * 1.45 - t * 0.45 + 0.35 * sin(theta);
            float trainSin = sin(trainPh);
            float trainCos = cos(trainPh);
            float trainAmp = (0.00115 + 0.00145 * audioEma + 0.00085 * antrumMask) * min(motionScale, 2.0) * gMob;
            // Sharpen inward squeeze relative to outward swell
            float trainShape = trainSin + 0.22 * (trainSin * trainSin - 0.5);
            float dTrainDph = trainCos * (1.0 + 0.44 * trainSin);
            float trainDisp = trainShape * trainAmp;
            float dTrainDs = dTrainDph * 24.0 * trainAmp;
            float dTrainDth = dTrainDph * (24.0 * dWarpDth + 0.35 * cos(theta)) * trainAmp;

            // (B) TERMINAL ANTRAL SYSTOLE & PRE-PYLORIC CONVERGING SQUEEZE (livingMotion.z)
            float dSys = (anat.x - 0.468) / 0.034;
            float sysBell = exp(-dSys * dSys) * antralSystole * min(motionScale, 2.0) * gMob;
            float sysCushPh = 4.0 * theta + 0.45 + wavePhase * 0.20;
            float sysCush = 0.74 + 0.26 * cos(sysCushPh);
            float sysDisp = sysBell * 0.0044 * sysCush;
            float dSysDs = (-2.0 * dSys / 0.034) * sysBell * 0.0044 * sysCush;
            float dSysDth = sysBell * 0.0044 * (-1.04 * sin(sysCushPh));

            // (C) PHASE-SHIFTED WRITHING RUGAE UNDULATION ON BODY FOLD CRESTS + CARDIAC PULSE
            float meander = 0.42 * sin(anat.x * 18.0 + t * 0.32) + 0.22 * cos(anat.x * 29.0 - t * 0.24);
            float dMeanderDs = 0.42 * 18.0 * cos(anat.x * 18.0 + t * 0.32) - 0.22 * 29.0 * sin(anat.x * 29.0 - t * 0.24);
            float rugPhA = 7.0 * theta + meander - wavePhase * 0.65;
            float rugPhB = 10.0 * theta - meander * 0.75 + anat.x * 11.5 - wavePhase * 0.45;
            float rugWave = 0.58 * sin(rugPhA) + 0.42 * cos(rugPhB);
            float rugAmpM = (0.00095 + 0.00185 * audioEma + 0.00110 * rugaeAmp) * (0.35 + 0.65 * ridgeCrest) * min(motionScale, 2.0) * foldMask * gMob;
            float rugDisp = rugWave * rugAmpM;
            float dRugDs = (0.58 * cos(rugPhA) * dMeanderDs - 0.42 * sin(rugPhB) * (-0.75 * dMeanderDs + 11.5)) * rugAmpM;
            float dRugDth = (0.58 * 7.0 * cos(rugPhA) - 0.42 * 10.0 * sin(rugPhB)) * rugAmpM;

            // Asymmetric diaphragmatic respiratory radial compression + double-peak aortic cardiac pulse
            // Continuous 3D world-space Cardia collar guard guarantees zero weld seam discontinuity!
            float cardiaSafe = smoothstep(0.015, 0.036, length(material.worldPosition.xyz - vec3(-0.0190, -0.0069, -0.0651)));
            float domeRadialWeight = smoothstep(0.42, 0.06, anat.x) * smoothstep(0.18, 0.245, vc.a) * step(anat.x, pylQuiescentS) * cardiaSafe;
            float breathRadial = breathWave * 0.0016 * domeRadialWeight * min(motionScale, 1.8);
            float cardiacPulse = hrPulse * 0.00085 * (0.45 + 0.55 * domeRadialWeight) * min(motionScale, 1.8) * isStomachWall * cardiaSafe;

            // Continuous 3D world-position dome heave weight (zero discontinuity across welded Cardia/Esophagus collar!)
            float domeHeaveWeight = smoothstep(-0.17, -0.07, material.worldPosition.z)
                                  * smoothstep(0.085, -0.01, material.worldPosition.z)
                                  * smoothstep(0.045, -0.02, material.worldPosition.y);

            // (D) UNRESTRAINED 10-12 CPM DUODENAL ACCORDION SEGMENTATION (livingMotion.w = duodSurge)
            float duodDrive = (0.42 + 0.85 * duodSurge + 0.42 * materialParams.fluidDynamics.w + 0.32 * audioEma) * min(motionScale, 2.2) * dMob;
            float dSegPh1 = anat.x * 46.0 - duodPhase * 2.20;
            float dSegPh2 = anat.x * 74.0 - duodPhase * 3.05 + theta * 2.0;
            float dSegWave = sin(dSegPh1) * 0.78 + cos(dSegPh2) * 0.22;
            float dSegAmp = 0.00135 * duodDrive;
            float dDispRaw = dSegWave * dSegAmp;
            float dDispM = clamp(dDispRaw, -0.0022, 0.0024);
            float dDuodDs = (cos(dSegPh1) * 46.0 * 0.78 - sin(dSegPh2) * 74.0 * 0.22) * dSegAmp;
            float dDuodDth = (-sin(dSegPh2) * 2.0 * 0.22) * dSegAmp;

            // Safe anti-self-intersection regional clamp harmonizing with v4 Tier-1 bones + Tier-2 morphs
            float gDispRaw = w1Disp + w2Disp + trainDisp + sysDisp + rugDisp + breathRadial + cardiacPulse;
            float gDispM = clamp(gDispRaw, -0.0065, 0.0085);
            float dispM = gDispM + dDispM;

            // Analytical tangent-space normal slopes (B aligns with +s, T aligns with +theta):
            // Scale by approximate arc lengths (0.68 m total axial span, local circumference ~0.032 m stomach / 0.014 m duod)
            float totalDs = dw1Ds + dw2Ds + dTrainDs + dSysDs + dRugDs + dDuodDs;
            float totalDth = dw1Dth + dw2Dth + dTrainDth + dSysDth + dRugDth + dDuodDth;
            float invArcS = mix(1.48, 2.15, step(duodStartS, anat.x));
            float invRadTh = mix(24.0, 52.0, step(duodStartS, anat.x));
            float slopeS  = clamp(totalDs * invArcS, -0.68, 0.68);
            float slopeTh = clamp(totalDth * invRadTh, -0.58, 0.58);
            material.vAnatParam = vec4(anat, slopeS, slopeTh);

            vec3 wn = material.worldNormal;
            float wnLen = length(wn);
            if (wnLen > 1e-5) {
                material.worldPosition.xyz += (wn / wnLen) * dispM;
            }
            // Asymmetric diaphragmatic breathing vertical heave gently presses/lifts the upper Fundus/Body dome
            material.worldPosition.y -= breathWave * 0.0040 * domeHeaveWeight * min(motionScale, 1.8);
        }
    """

    private const val MUCOSA_FRAG = """
        float hash21M(vec2 p) {
            p = fract(p * vec2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float vnoise2M(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            float a = hash21M(i);
            float b = hash21M(i + vec2(1.0, 0.0));
            float c = hash21M(i + vec2(0.0, 1.0));
            float d = hash21M(i + vec2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        vec3 blendNormalRNM(vec3 n1, vec3 n2, float w) {
            vec3 d = normalize(mix(vec3(0.0, 0.0, 1.0), n2, clamp(w, 0.0, 1.0)));
            return normalize(vec3(n1.xy + d.xy, max(n1.z, 0.08) * max(d.z, 0.08)));
        }

        void material(inout MaterialInputs material) {
            vec2 uv0 = getUV0();
            vec4 vc = variable_vAnatMasks;
            float sArc = variable_vAnatParam.x;
            float waveSlopeS  = variable_vAnatParam.z;
            float waveSlopeTh = variable_vAnatParam.w;
            highp float t = mod(materialParams.timeAudio.x, 628.3185);

            // 6-band Col_AnatMask.A optical classification:
            // 0.00 = Esophagus squamous, 0.25 = Gastric rugae, 0.50 = Angulus/Antrum/Pylorus,
            // 0.75 = D1 Smooth Bulb, 0.92 = D2-D4 Kerckring plush villi, 1.00 = Major/Minor Papilla
            float esophMask = 1.0 - smoothstep(0.06, 0.18, vc.a);
            float smoothGastricMask = smoothstep(0.36, 0.48, vc.a) * (1.0 - smoothstep(0.58, 0.68, vc.a));
            float duodAllMask = smoothstep(0.62, 0.72, vc.a);
            float d2VilliMask = smoothstep(0.82, 0.90, vc.a);
            float papillaMask = smoothstep(0.95, 0.99, vc.a);

            // Pyloric ring tension flattening: folds relax as pylorus opens, plump deeply when closing
            float pylOpen = clamp(materialParams.sphincterParams.x, 0.0, 1.0);
            float dPyl = (sArc - 0.5205) / 0.022;
            float pylZone = exp(-(dPyl * dPyl)) * step(0.45, sArc);
            float pylFlatten = pylZone * smoothstep(0.35, 0.92, pylOpen);

            vec3 nMaster = texture(materialParams_masterNormal, uv0).xyz * 2.0 - 1.0;
            nMaster = normalize(mix(nMaster, vec3(0.0, 0.0, 1.0), pylFlatten * 0.34));

            vec2 detailUv = uv0 * 14.0;
            vec3 nMucosa = texture(materialParams_detailMucosaNormal, detailUv).xyz * 2.0 - 1.0;
            vec3 nVilli = texture(materialParams_detailVilliNormal, uv0 * 28.0).xyz * 2.0 - 1.0;

            // High-frequency wet mucus micro-ripple breakup -> shatters flat polygon speculars into crisp beaded glints!
            vec2 microUv = uv0 * 36.0 + fract(vec2(0.004, -0.003) * materialParams.timeAudio.x);
            vec3 nMicroWet = texture(materialParams_detailMucosaNormal, microUv).xyz * 2.0 - 1.0;

            float gastricDetailW = mix(0.28, 0.20, max(smoothGastricMask, esophMask * 0.85));
            float duodDetailW = mix(mix(0.24, 0.36, d2VilliMask), 0.26, papillaMask);
            vec3 nDuodDetail = mix(nVilli, nMucosa, papillaMask * 0.45);
            vec3 nDetail = mix(nMucosa, nDuodDetail, duodAllMask);
            float detailStrength = mix(gastricDetailW, duodDetailW, duodAllMask);
            vec3 nCombined = blendNormalRNM(nMaster, nDetail, detailStrength);
            nCombined = blendNormalRNM(nCombined, nMicroWet, mix(0.14, 0.03, duodAllMask));

            // Analytical GPU wave-slope normal flow -> wet specular glints visibly sweep across every living wave!
            // v4 GLB tangent basis (60d9776): T aligns with +theta (dot=+0.98), B aligns with +s (dot=+0.91)
            vec3 nDynamic = normalize(vec3(nCombined.x - waveSlopeTh, nCombined.y - waveSlopeS, max(nCombined.z, 0.14)));
            material.normal = nDynamic;
            prepareMaterial(material);

            vec3 albedo = texture(materialParams_masterBaseColor, uv0).rgb;
            vec3 orm = texture(materialParams_masterOrm, uv0).rgb;
            vec4 thickCoat = texture(materialParams_masterThicknessCoat, uv0);
            vec3 capMask = texture(materialParams_detailCapillaryMask, detailUv * 0.75).rgb;

            // View & coaxial distance geometry in exact SI meters
            vec3 worldPos = getWorldPosition();
            vec3 camPos = getWorldCameraPosition();
            vec3 toCam = camPos - worldPos;
            float dist = length(toCam);
            vec3 V = toCam / max(dist, 1e-5);
            vec3 N = getWorldNormalVector();
            vec3 Ng = getWorldGeometricNormalVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float geoNdotv = clamp(dot(Ng, V), 0.0, 1.0);
            highp vec4 viewPos = getViewFromWorldMatrix() * vec4(worldPos, 1.0);
            float spotCos = clamp(-viewPos.z / max(length(viewPos.xyz), 1e-4), 0.0, 1.0);
            float spotCone = smoothstep(0.22, 0.62, spotCos);

            // Vivid living blood-perfused coral-salmon-rose warmth (eliminates muddy gray-brown under AgX!)
            albedo *= mix(vec3(1.12, 0.96, 0.92), vec3(1.14, 0.94, 0.86), duodAllMask * (1.0 - papillaMask * 0.35));

            // Organic mucosal hyperemic perfusion mottling (breaks up latex uniformity on smooth Antrum & Bulb!)
            float mottleMacro = vnoise2M(uv0 * 22.0 + vec2(1.7, 3.1));
            float mottleFine  = vnoise2M(uv0 * 64.0 + vec2(7.3, 2.9));
            float hyperemia = (mottleMacro * 0.65 + mottleFine * 0.35) - 0.5;
            vec3 blushPatch = mix(vec3(0.90, 0.76, 0.74), vec3(1.12, 0.98, 0.94), smoothstep(-0.35, 0.38, hyperemia));
            albedo *= mix(vec3(1.0), blushPatch, mix(0.42, 0.60, max(smoothGastricMask, duodAllMask * 0.75)));

            // Subtle anatomical capillary & deep venule network (authentic living perfused mucosa)
            float vesselMask = clamp(thickCoat.a * 0.75 + capMask.r * 0.42 * (1.0 - duodAllMask * 0.55), 0.0, 1.0);
            vec3 venuleTint = vec3(0.32, 0.055, 0.058);
            albedo = mix(albedo, albedo * 0.72 + venuleTint * 0.28, vesselMask * mix(0.30, 0.20, duodAllMask));

            // Sculptural crevice AO calibrated for v4 raytraced ORM (0.09..0.97) + warm crimson-rose shadow tinting
            float crestFactor = smoothstep(0.05, 0.85, vc.b);
            float aoRaw = orm.r * mix(0.76, 1.06, crestFactor);
            float pylClosure = (1.0 - pylOpen) * pylZone * (1.0 - vc.b);
            float ao = clamp(pow(max(aoRaw, 0.001), 1.18) * (1.0 - pylClosure * 0.52), 0.20, 1.0);

            float creviceDepth = clamp(1.0 - ao, 0.0, 1.0);
            vec3 gastricCreviceTint = vec3(0.44, 0.105, 0.115);
            vec3 duodCreviceTint    = vec3(0.50, 0.165, 0.115);
            vec3 deepCreviceTint = mix(gastricCreviceTint, duodCreviceTint, duodAllMask);
            albedo = mix(albedo, albedo * deepCreviceTint + deepCreviceTint * 0.05, creviceDepth * 0.48);

            // Deep rosette crease blush when pyloric sphincter contracts closed (matching 幽门闭合.png)
            albedo = mix(albedo, albedo * vec3(0.58, 0.26, 0.28), clamp(pylClosure * 0.65, 0.0, 0.54));

            // Supraline wetting band & clinging lacy white saliva micro-foam in wet rugae valleys
            float inBasin = step(0.0, sArc) * (1.0 - smoothstep(0.42, 0.49, sArc)) * (1.0 - esophMask);
            float hAboveFluid = worldPos.y - materialParams.fluidDynamics.x;
            float wetBand = exp(-max(hAboveFluid, 0.0) * 85.0) * smoothstep(-0.008, 0.001, hAboveFluid) * inBasin;
            float submerged = smoothstep(0.0015, -0.005, hAboveFluid) * inBasin;
            albedo *= mix(1.0, 0.84, clamp(wetBand * 0.72 + submerged * 0.42, 0.0, 0.78));

            float fluidTurb = materialParams.fluidChem.w;
            vec4 clingTap = texture(materialParams_detailFoamTex, uv0 * 24.0 + fract(vec2(0.003, -0.002) * materialParams.timeAudio.x));
            float valleyPocket = (1.0 - smoothstep(0.08, 0.45, vc.b)) * (0.35 + 0.65 * vc.r);
            float clingFoam = clingTap.a * valleyPocket * wetBand * (1.0 - submerged) * (0.48 + 0.38 * fluidTurb);
            albedo = mix(albedo, vec3(0.88, 0.89, 0.91), clamp(clingFoam * 0.62, 0.0, 0.52));

            // Calibrated deep-cavity attenuation: keeps 0..8.2 cm chambers vivid while >10-16 cm tunnels
            // & open pyloric lumen plunge organically into dark plum-black #060203!
            float depthAtten = exp(-max(dist - 0.082, 0.0) * 7.5);
            vec3 deepVoidTint = vec3(0.010, 0.0025, 0.0035);
            albedo = mix(deepVoidTint, albedo, depthAtten);

            // Wet mucus surface reflectance & roughness
            float wetBoost = clamp(0.14 + capMask.g * 0.18 + fluidTurb * 0.06 + wetBand * 0.35, 0.0, 0.55)
                           * (1.0 - duodAllMask * 0.45);
            material.baseColor = vec4(albedo, 1.0);
            material.metallic = 0.0;
            material.reflectance = mix(0.52, 0.40, duodAllMask * (1.0 - papillaMask * 0.35));
            material.roughness = clamp(orm.g * (0.86 - wetBoost * 0.22) + clingFoam * 0.22, 0.18, 0.78);
            material.ambientOcclusion = ao * mix(0.45, 1.0, depthAtten);

            // Crisp pinpoint / beaded dual-LED wet mucus clearcoat film:
            // Fixed grazing guard avoids 1px silhouette darkening ONLY at <14 deg grazing while preserving curved fold glints!
            float clearCoatGrazingGuard = smoothstep(0.04, 0.24, geoNdotv) * smoothstep(0.02, 0.16, ndotv);
            float coatDepthGuard = mix(0.24, 1.0, depthAtten);
            float gastricCoat = clamp(mix(0.68, 1.0, thickCoat.g) * (0.90 + wetBoost * 0.24), 0.0, 1.0);
            float duodCoat = clamp(mix(0.38, 0.74, thickCoat.g * mix(0.86, 1.0, papillaMask)) * (0.72 + 0.28 * vc.b), 0.0, 0.80);
            material.clearCoat = mix(gastricCoat, duodCoat, duodAllMask) * clearCoatGrazingGuard * coatDepthGuard * (1.0 - clingFoam * 0.65);

            // Crisp gastric pinpoint glints (0.026..0.074); softer velvety duodenal coat (0.068..0.115) eliminates villi speckle!
            float gastricCoatRough = clamp(mix(0.026, 0.074, clamp(thickCoat.b * 2.4, 0.0, 1.0)) - wetBand * 0.010, 0.025, 0.076);
            float duodCoatRough = clamp(mix(0.068, 0.115, clamp(thickCoat.b * 2.4, 0.0, 1.0)) * mix(1.0, 0.78, papillaMask), 0.062, 0.125);
            material.clearCoatRoughness = mix(gastricCoatRough, duodCoatRough, duodAllMask);

            // Strictly-lit, crevice-occluded, distance-attenuated living hemoglobin SSS (emissive.w = 0.0 = post-exposure HDR):
            // Warm juicy living-flesh translucency on lit crests; zero self-glow in dark valleys or deep tunnels!
            float thinness = 1.0 - clamp(thickCoat.r, 0.0, 1.0);
            float ridgeGlow = mix(0.28, 1.0, crestFactor);
            float wrapFacing = clamp((ndotv + 0.35) / 1.35, 0.0, 1.0);
            float sssDist = (1.0 / (1.0 + dist * dist * 165.0)) * depthAtten * depthAtten;
            // Warm translucent blush when wet folds press within < 2.2 cm of the LED lens
            float nearPressGlow = 1.0 + 0.55 * exp(-dist * dist * 2200.0) * crestFactor;
            vec3 deepHemo = mix(vec3(0.68, 0.12, 0.10), vec3(0.62, 0.19, 0.12), duodAllMask);
            vec3 shallowCoral = mix(vec3(0.96, 0.40, 0.32), vec3(0.88, 0.46, 0.32), duodAllMask);
            vec3 sssTint = mix(deepHemo, shallowCoral, thinness * 0.60);
            float sssZone = mix(1.0, 0.68, max(esophMask, 1.0 - step(-0.081, sArc))) * mix(1.0, 0.80, duodAllMask * (1.0 - crestFactor * 0.35));
            vec3 sssHdr = sssTint * (0.075 + 0.165 * thinness) * wrapFacing * ridgeGlow * spotCone * (ao * ao) * sssDist * nearPressGlow * sssZone;
            material.emissive = vec4(sssHdr, 0.0);
        }
    """

    // =========================================================================
    // 2. GASTRIC FLUID LAKE — CRYSTAL-CLEAR / PALE-AMBER TRANSLUCENT MUCUS + LACY SALIVA FOAM
    //    - Fixes blood-red jelly bug: refracted HDR background (already post-exposure from View 1)
    //      passes cleanly through material.emissive (w=0.0, auto-premultiplied by color.a by Filament),
    //      while ONLY diffuse turbid chyme & lacy white saliva foam populate material.baseColor!
    //    - Driven by livingMotion (breath + antralSystole), audio, carbonation & emptying flow.
    // =========================================================================
    private const val FLUID_FRAG = """
        float hash21F(vec2 p) {
            p = fract(p * vec2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float vnoise2F(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash21F(i), hash21F(i + vec2(1.0, 0.0)), u.x),
                mix(hash21F(i + vec2(0.0, 1.0)), hash21F(i + vec2(1.0, 1.0)), u.x),
                u.y
            );
        }

        float fbm2F(vec2 p) {
            return 0.62 * vnoise2F(p) + 0.28 * vnoise2F(p * 2.05 + vec2(7.1, 4.3)) + 0.10 * vnoise2F(p * 4.1 + vec2(13.2, 9.5));
        }

        highp float sampleLinearMucosaDepth(highp vec2 rtUv) {
            highp float raw = texture(materialParams_sceneDepthTex, rtUv).r;
            if (materialParams.depthConfig.x > 0.5) {
                return (raw > 0.0005) ? raw : materialParams.depthConfig.z;
            }
            if (raw <= 1e-5) {
                return materialParams.depthConfig.z;
            }
            highp mat4 p = getViewFromClipMatrix();
            highp float viewZ = (raw * p[2].z + p[3].z) / max(raw * p[2].w + p[3].w, 1.0 / 16777216.0);
            return max(-viewZ, materialParams.depthConfig.y);
        }

        void material(inout MaterialInputs material) {
            highp float t = mod(materialParams.timeAudio.x, 1000.0);
            float env = clamp(materialParams.timeAudio.y, 0.0, 1.5);
            float slosh = abs(materialParams.fluidDynamics.y);
            float carb = clamp(materialParams.fluidDynamics.z, 0.0, 1.0);
            float flow = clamp(materialParams.fluidDynamics.w, 0.0, 1.0);
            float breath = abs(clamp(materialParams.livingMotion.x, -1.0, 1.0));
            float antralSys = clamp(materialParams.livingMotion.z, 0.0, 1.0);
            float agitation = clamp(env * 0.55 + carb * 0.65 + flow * 0.65 + breath * 0.35 + antralSys * 0.65 + slosh * 12.0, 0.0, 1.6);

            vec2 uv = getUV0() * 4.2;
            highp vec2 flowDir = vec2(0.045, 0.11) * (1.0 + flow * 2.4 + antralSys * 0.8);
            vec2 flowOffA = fract(flowDir * t);
            vec2 flowOffB = fract(vec2(-flowDir.y, flowDir.x) * t * 0.82);
            vec3 nA = texture(materialParams_fluidNormalTex, uv + flowOffA).xyz * 2.0 - 1.0;
            vec3 nB = texture(materialParams_fluidNormalTex, uv * 1.55 - flowOffB + vec2(0.31, 0.67)).xyz * 2.0 - 1.0;

            // Dynamic procedural micro-capillary ripples coupled to breathing, peristalsis & slosh
            vec2 worldXZ = getWorldPosition().xz * 75.0;
            float capX = sin(worldXZ.x * 1.8 + worldXZ.y * 1.2 - t * (2.6 + flow * 2.5)) * 0.5
                       + cos(worldXZ.x * 3.1 - worldXZ.y * 2.4 + t * 3.4) * 0.5;
            float capY = cos(worldXZ.x * 2.1 - worldXZ.y * 1.7 - t * (2.9 + breath * 1.4)) * 0.5
                       + sin(worldXZ.x * 2.8 + worldXZ.y * 3.3 - t * 3.1) * 0.5;
            float rippleAmp = 0.18 + 0.18 * agitation;
            vec2 microSlope = vec2(capX, capY) * (0.045 + 0.065 * agitation);
            vec3 nRipple = normalize(vec3((nA.xy + nB.xy) * rippleAmp + microSlope, 1.0));
            material.normal = nRipple;
            prepareMaterial(material);

            highp vec2 screenUv = getNormalizedViewportCoord().xy;
            highp vec2 rtUv = uvToRenderTargetUV(screenUv);
            highp vec4 fragView = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            highp float zFluid = -fragView.z;
            highp float zMucosa = sampleLinearMucosaDepth(rtUv);
            highp float subDepth = zMucosa - zFluid;
            if (subDepth <= 0.00005) {
                discard;
            }

            // Depth-guarded refracted background sample from View 1 HDR RT_Scene (prevents dry-wall bleed!)
            vec2 refractOff = nRipple.xy * clamp(subDepth * 0.95 + 0.001, 0.0, 0.015);
            highp vec2 refractScreenUv = clamp(screenUv + refractOff, vec2(0.002), vec2(0.998));
            highp vec2 refractRtUv = uvToRenderTargetUV(refractScreenUv);
            highp float zMucosaRef = sampleLinearMucosaDepth(refractRtUv);
            highp vec2 safeRtUv = (zMucosaRef >= zFluid - 0.0005) ? refractRtUv : rtUv;
            vec3 bgHdr = texture(materialParams_sceneColorTex, safeRtUv).rgb;

            // Authentic optical Beer-Lambert absorption (clear pale-neutral fasting mucus <-> cola <-> creamy chyme!)
            vec3 fluidTint = clamp(materialParams.fluidChem.rgb, vec3(0.04), vec3(1.0));
            float turbidity = clamp(materialParams.fluidChem.a, 0.04, 0.88);
            float tintLuma = dot(fluidTint, vec3(0.299, 0.587, 0.114));
            float colaFactor = clamp(carb * 0.85 + smoothstep(0.56, 0.28, tintLuma) * 0.60, 0.0, 1.0);

            // Clear fasting gastric juice: low pale-straw absorption -> refracted rugae stay sharp, NEVER blood-red!
            vec3 clearSigma  = vec3(1.05, 1.30, 1.95);
            vec3 colaSigma   = vec3(9.5, 24.0, 48.0);
            vec3 turbidSigma = (vec3(1.0) - fluidTint * 0.82) * 38.0 + vec3(9.0);
            float turbidBlend = smoothstep(0.10, 0.65, turbidity);
            vec3 sigma = mix(mix(clearSigma, turbidSigma, turbidBlend), colaSigma, colaFactor * 0.85);
            vec3 transmittance = exp(-sigma * clamp(subDepth, 0.0, 0.12));
            float opacityFrac = clamp(1.0 - dot(transmittance, vec3(0.30, 0.45, 0.25)), 0.0, 0.95);

            // Coaxial distance & spotlight falloff matching MUCOSA_FRAG calibrated dark-cavity optics
            float camDist = length(getWorldCameraPosition() - getWorldPosition());
            float spotCos = clamp(-fragView.z / max(length(fragView.xyz), 1e-4), 0.0, 1.0);
            float spotCone = smoothstep(0.22, 0.62, spotCos);
            float fluidDepthAtten = exp(-max(camDist - 0.082, 0.0) * 7.5);

            // Lacy white translucent saliva & CO2 bubble foam along meniscus shoreline & wave rafts
            vec2 flowWarp = vec2(
                vnoise2F(worldXZ * 0.14 + vec2(t * 0.08, 0.0)) - 0.5,
                vnoise2F(worldXZ * 0.14 + vec2(4.1, -t * 0.07)) - 0.5
            ) * (0.14 + 0.10 * agitation);
            vec2 foamUvA = uv * 1.45 + flowWarp + vec2(t * 0.015, -t * 0.022);
            vec2 foamUvB = uv * 2.35 - flowWarp * 0.72 + vec2(-t * 0.012, t * 0.016);
            vec4 fTapA = texture(materialParams_fluidFoamTex, foamUvA);
            vec4 fTapB = texture(materialParams_fluidFoamTex, foamUvB);
            // foam_bubble.png stores crisp bubble rings in alpha; safely handle solid fallback too
            float ringA = (fTapA.a < 0.995) ? fTapA.a : clamp((fTapA.r - 0.91) * 14.0, 0.0, 1.0);
            float ringB = (fTapB.a < 0.995) ? fTapB.a : clamp((fTapB.r - 0.91) * 14.0, 0.0, 1.0);
            float texFoam = clamp(max(ringA * 0.92, ringB * 0.72) + ringA * ringB * 0.30, 0.0, 1.0);

            float meniscusH = max(materialParams.depthConfig.w, 0.0020);
            float shoreFoamBand = smoothstep(meniscusH * 3.8, 0.00018, subDepth) * smoothstep(0.00005, 0.00045, subDepth);
            float openRaft = smoothstep(0.50, 0.84, fbm2F(worldXZ * 0.18 + vec2(-t * 0.04, t * 0.05)))
                           * (0.26 + 0.34 * turbidity + 0.22 * agitation);
            float fizzRaft = carb * (0.55 + 0.45 * fbm2F(worldXZ * 0.32 + vec2(0.0, t * 0.35)));
            float foamCluster = clamp(shoreFoamBand * 0.95 + openRaft + fizzRaft, 0.0, 1.0);
            float foamWeight = clamp(foamCluster * (0.18 + 0.95 * texFoam) * smoothstep(0.00005, 0.00055, subDepth), 0.0, mix(0.76, 0.92, carb));

            // Delicate capillary wetting meniscus rim highlight right along wall contact line (feathered cleanly to 0 at discard edge!)
            float mDiff = (subDepth - meniscusH * 0.55) / (meniscusH * 0.58);
            float meniscusRim = exp(-(mDiff * mDiff)) * smoothstep(0.00005, 0.00038, subDepth);

            // Schlick Fresnel dark-cavity reflection (water/mucus IOR 1.335 -> F0 ~ 0.021)
            vec3 N = getWorldNormalVector();
            vec3 V = getWorldViewVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float omv = max(1.0 - ndotv, 0.0);
            float omv2 = omv * omv;
            float fresnel = 0.021 + 0.979 * (omv2 * omv2 * omv);

            // Physically clean split between post-exposure HDR refraction (emissive.w = 0.0)
            // and LED-lit diffuse surface matter (foam + turbid chyme suspension in baseColor):
            vec3 refractedHdr = bgHdr * transmittance * (1.0 - foamWeight * 0.82);
            // Warm cola thin-edge backlit amber glow
            refractedHdr += vec3(0.18, 0.065, 0.012) * colaFactor * exp(-subDepth * 42.0) * spotCone * fluidDepthAtten;
            // Moody plum-rose cavity Fresnel reflection scaled by lighting & depth (NEVER flat bright red!)
            vec3 cavityReflHdr = vec3(0.075, 0.036, 0.042) * (0.18 + 0.82 * spotCone) * fluidDepthAtten;
            refractedHdr = mix(refractedHdr, cavityReflHdr, fresnel * 0.36 * (1.0 - foamWeight));
            // Subtle wet capillary meniscus highlight
            refractedHdr += vec3(0.24, 0.23, 0.22) * meniscusRim * (0.28 + 0.72 * fresnel) * spotCone * fluidDepthAtten * (1.0 - foamWeight * 0.5);

            // Diffuse LED-lit surface albedo: near-zero for clear fasting water, creamy/amber for chyme/cola, bright pearl-white for lacy foam!
            // Gentle near-lens (<2.5 cm) damping prevents heavy-fed turbid fluid/foam from blowing out to a white glare bar.
            float nearFluidDamp = mix(0.32, 1.0, smoothstep(0.008, 0.032, camDist));
            vec3 foamTint = mix(vec3(0.92, 0.93, 0.95), vec3(0.84, 0.66, 0.46), colaFactor * 0.68);
            vec3 suspAlbedo = fluidTint * mix(0.03, 0.64, smoothstep(0.10, 0.72, turbidity)) * mix(1.0, 0.42, colaFactor);
            vec3 surfaceDiffuse = suspAlbedo * opacityFrac * (1.0 - foamWeight) + foamTint * foamWeight;
            surfaceDiffuse *= fluidDepthAtten * nearFluidDamp;

            float edgeAlpha = clamp(smoothstep(0.00005, 0.00090, subDepth), 0.0, 1.0);
            float alpha = clamp(max(edgeAlpha, max(meniscusRim * 0.55, foamWeight * 0.92)), 0.0, 1.0);

            // Premultiplied baseColor for BlendingMode.TRANSPARENT; emissive is NOT premultiplied because Filament multiplies by color.a!
            material.baseColor = vec4(surfaceDiffuse * alpha, alpha);
            material.metallic = 0.0;
            material.reflectance = mix(0.58, 0.32, foamWeight);
            material.roughness = mix(0.026, 0.34, foamWeight);
            material.clearCoat = (1.0 - foamWeight * 0.72) * smoothstep(0.04, 0.22, ndotv) * mix(0.25, 1.0, fluidDepthAtten);
            material.clearCoatRoughness = mix(0.018, 0.085, foamWeight);
            material.emissive = vec4(refractedHdr, 0.0);
        }
    """

    // =========================================================================
    // 3. OPAQUE BOLUS & CHYME (RICE_BOLUS, MEAL_BOLUS, CHYME_GLOB)
    //    Matched dark-cavity distance attenuation + glistening pinpoint wet mucus glaze!
    // =========================================================================
    private const val BOLUS_OPAQUE_FRAG = """
        void material(inout MaterialInputs material) {
            vec2 uv = getUV0();
            material.normal = texture(materialParams_chymeNormal, uv).xyz * 2.0 - 1.0;
            prepareMaterial(material);

            vec3 baseTex = texture(materialParams_chymeBaseColor, uv).rgb;
            vec3 orm = texture(materialParams_chymeOrm, uv).rgb;
            vec3 tint = materialParams.bolusTint.rgb;
            float wetness = clamp(materialParams.bolusTint.a, 0.25, 1.0);
            float dissolve = clamp(materialParams.bolusParams.x, 0.0, 1.0);

            vec3 worldPos = getWorldPosition();
            vec3 toCam = getWorldCameraPosition() - worldPos;
            float dist = length(toCam);
            vec3 V = toCam / max(dist, 1e-5);
            vec3 N = getWorldNormalVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            highp vec4 viewPos = getViewFromWorldMatrix() * vec4(worldPos, 1.0);
            float spotCos = clamp(-viewPos.z / max(length(viewPos.xyz), 1e-4), 0.0, 1.0);
            float spotCone = smoothstep(0.22, 0.62, spotCos);

            // Match MUCOSA_FRAG calibrated dark-cavity attenuation so distant chyme never floats brightly in black lumens!
            float depthAtten = exp(-max(dist - 0.082, 0.0) * 7.5);
            vec3 albedo = mix(baseTex * tint * 1.12, tint * 0.94, dissolve * 0.42);
            albedo = mix(vec3(0.008, 0.002, 0.003), albedo, depthAtten);

            float ao = clamp(pow(max(orm.r, 0.001), 1.35), 0.16, 1.0);
            material.baseColor = vec4(albedo, 1.0);
            material.metallic = 0.0;
            material.reflectance = 0.50;
            material.roughness = clamp(mix(orm.g, 0.28, wetness * 0.52), 0.16, 0.72);
            material.ambientOcclusion = ao * mix(0.32, 1.0, depthAtten);
            material.clearCoat = clamp(wetness * 0.96, 0.45, 1.0) * smoothstep(0.04, 0.24, ndotv) * mix(0.20, 1.0, depthAtten);
            material.clearCoatRoughness = mix(0.072, 0.026, wetness);

            // Subtle translucent starchy/creamy mucus edge scatter (strictly lit & depth-gated, emissive.w = 0.0)
            float edgeSss = pow(max(1.0 - ndotv, 0.0001), 2.2) * (0.45 + 0.55 * dissolve);
            vec3 chymeSss = tint * 0.055 * edgeSss * spotCone * ao * (depthAtten * depthAtten) / (1.0 + dist * dist * 600.0);
            material.emissive = vec4(chymeSss, 0.0);
        }
    """

    // =========================================================================
    // 4. TRANSLUCENT AIR-SIDE PARTICLES (WATER_STREAM, COLA_FIZZ, ACID_DROPLET, CO2_BUBBLE)
    //    Fixed emissive.w = 0.0 rim sparkle + dark-cavity distance attenuation!
    // =========================================================================
    private const val BOLUS_TRANSLUCENT_FRAG = """
        highp float sampleMucosaZ(highp vec2 rtUv) {
            highp float raw = texture(materialParams_sceneDepthTex, rtUv).r;
            if (materialParams.depthConfig.x > 0.5) {
                return (raw > 0.0005) ? raw : materialParams.depthConfig.z;
            }
            if (raw <= 1e-5) {
                return materialParams.depthConfig.z;
            }
            highp mat4 p = getViewFromClipMatrix();
            highp float viewZ = (raw * p[2].z + p[3].z) / max(raw * p[2].w + p[3].w, 1.0 / 16777216.0);
            return max(-viewZ, materialParams.depthConfig.y);
        }

        void material(inout MaterialInputs material) {
            prepareMaterial(material);

            highp vec2 screenUv = getNormalizedViewportCoord().xy;
            highp vec2 rtUv = uvToRenderTargetUV(screenUv);
            highp vec4 fragView = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            highp float zFrag = -fragView.z;
            highp float zMucosa = sampleMucosaZ(rtUv);
            if (zFrag > zMucosa + 0.0003) {
                discard;
            }

            float camDist = length(getWorldCameraPosition() - getWorldPosition());
            float nearFade = smoothstep(0.0030, 0.0075, camDist);
            if (nearFade <= 0.01) {
                discard;
            }

            float spotCos = clamp(-fragView.z / max(length(fragView.xyz), 1e-4), 0.0, 1.0);
            float spotCone = smoothstep(0.22, 0.62, spotCos);
            float depthAtten = exp(-max(camDist - 0.082, 0.0) * 7.5);

            vec3 N = getWorldNormalVector();
            vec3 V = getWorldViewVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float omv = max(1.0 - ndotv, 0.0);
            float omv2 = omv * omv;
            float fresnel = 0.03 + 0.97 * (omv2 * omv2);
            float rimSpec = pow(max(1.0 - ndotv, 0.0001), 2.6);

            vec3 tint = materialParams.bolusTint.rgb;
            float baseAlpha = clamp(materialParams.bolusTint.a, 0.14, 0.88);
            float alpha = clamp((baseAlpha * 0.48 + fresnel * 0.70) * nearFade, 0.0, 0.92);
            vec3 rgb = mix(tint, vec3(0.98, 0.97, 0.96), rimSpec * 0.68) * depthAtten;

            material.baseColor = vec4(rgb * alpha, alpha);
            material.roughness = 0.03;
            material.metallic = 0.0;
            material.reflectance = 0.68;
            material.clearCoat = 1.0 * mix(0.25, 1.0, depthAtten);
            material.clearCoatRoughness = 0.018;
            // Post-exposure HDR rim sparkle (auto-premultiplied by color.a by Filament, gated by cone & depth)
            vec3 rimGlow = vec3(0.32, 0.31, 0.30) * rimSpec * spotCone * depthAtten / (1.0 + camDist * camDist * 500.0);
            material.emissive = vec4(rimGlow, 0.0);
        }
    """

    // =========================================================================
    // 5. OPTIONAL LIVING MUCUS STRANDS (SM_Mucus_Strands.glb)
    //    Translucent glistening saliva/mucus filaments spanning fold crevices
    //    (inspired by 胃角2.png & 食糜1.png) with gentle breathing sway & wet highlights.
    // =========================================================================
    private const val MUCUS_STRAND_VERT = """
        void materialVertex(inout MaterialVertexInputs material) {
            highp float t = mod(materialParams.timeAudio.x, 628.3185);
            float audioEnv = clamp(materialParams.timeAudio.y, 0.0, 1.5);
            float rawBreath = clamp(materialParams.livingMotion.x, -1.0, 1.0);
            float breath = (abs(rawBreath) > 0.001) ? rawBreath : sin(t * 1.396);
            // Mid-strand sag/sway anchored cleanly at UV0.x endpoints (0 and 1 stay pinned to walls!)
            float u = material.uv0.x;
            float midWeight = sin(clamp(u, 0.0, 1.0) * 3.14159265);
            float sway = (0.0012 * breath + 0.0008 * sin(t * 2.1 + u * 6.283) * (0.4 + audioEnv)) * midWeight;
            material.worldPosition.y -= sway;
            material.worldPosition.x += 0.0005 * cos(t * 1.6 + u * 3.14159) * midWeight;
        }
    """

    private const val MUCUS_STRAND_FRAG = """
        highp float sampleMucosaDepthStrand(highp vec2 rtUv) {
            highp float raw = texture(materialParams_sceneDepthTex, rtUv).r;
            if (materialParams.depthConfig.x > 0.5) {
                return (raw > 0.0005) ? raw : materialParams.depthConfig.z;
            }
            if (raw <= 1e-5) {
                return materialParams.depthConfig.z;
            }
            highp mat4 p = getViewFromClipMatrix();
            highp float viewZ = (raw * p[2].z + p[3].z) / max(raw * p[2].w + p[3].w, 1.0 / 16777216.0);
            return max(-viewZ, materialParams.depthConfig.y);
        }

        void material(inout MaterialInputs material) {
            prepareMaterial(material);

            highp vec2 screenUv = getNormalizedViewportCoord().xy;
            highp vec2 rtUv = uvToRenderTargetUV(screenUv);
            highp vec4 fragView = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            highp float zFrag = -fragView.z;
            highp float zMucosa = sampleMucosaDepthStrand(rtUv);
            if (zFrag > zMucosa + 0.0004) {
                discard;
            }

            float camDist = length(getWorldCameraPosition() - getWorldPosition());
            float nearFade = smoothstep(0.0032, 0.0080, camDist);
            if (nearFade <= 0.01) {
                discard;
            }

            float spotCos = clamp(-fragView.z / max(length(fragView.xyz), 1e-4), 0.0, 1.0);
            float spotCone = smoothstep(0.22, 0.62, spotCos);
            float depthAtten = exp(-max(camDist - 0.082, 0.0) * 7.5);

            vec3 N = getWorldNormalVector();
            vec3 V = getWorldViewVector();
            float ndotv = abs(dot(N, V));
            float omv = max(1.0 - ndotv, 0.0001);
            float fresnel = 0.03 + 0.97 * pow(omv, 3.4);
            float rimGlint = pow(omv, 4.2);

            // Softly taper anchor ends into wet mucosa + subtle saliva micro-beading along strand UV0.x
            float u = clamp(getUV0().x, 0.0, 1.0);
            float endTaper = smoothstep(0.0, 0.09, u) * smoothstep(1.0, 0.91, u);
            float microBead = 0.78 + 0.22 * sin(u * 38.0 + mod(materialParams.timeAudio.x, 628.3185) * 0.45);

            // Ultra-delicate glass-clear wet saliva thread: low core alpha + crisp grazing Fresnel edge glint (NEVER an opaque white rod!)
            vec3 baseTint = mix(vec3(0.88, 0.80, 0.82), materialParams.fluidChem.rgb, 0.22);
            float alpha = clamp((0.065 + 0.48 * fresnel * microBead) * endTaper * nearFade, 0.0, 0.58);

            material.baseColor = vec4(baseTint * 0.46 * depthAtten * alpha, alpha);
            material.metallic = 0.0;
            material.reflectance = 0.72;
            material.roughness = 0.025;
            material.clearCoat = 1.0 * mix(0.25, 1.0, depthAtten);
            material.clearCoatRoughness = 0.016;
            vec3 sheenHdr = vec3(0.96, 0.93, 0.94) * (0.04 + 0.26 * rimGlint) * microBead * spotCone * depthAtten / (1.0 + camDist * camDist * 450.0);
            material.emissive = vec4(sheenHdr, 0.0);
        }
    """

    // =========================================================================
    // 6. ENDOSCOPE OPTICAL LENS COMPOSITE:
    //    Rounded-Octagon SDF, Barrel Warp, Radial CA, Optical Vignette,
    //    Micro-Wet Highlight Halation, Subtle Out-of-Focus Edge Micro-Droplet Bokeh,
    //    & Dark-Cavity CMOS Sensor Grain + FP16-Safe IGN Dither!
    // =========================================================================
    private const val LENS_FRAG = """
        float dropletBokehRing(vec2 p, vec2 center, float radius) {
            float d = length(p - center);
            float rNorm = d / max(radius, 0.001);
            // Soft translucent out-of-focus droplet disc with slightly brighter optical diffraction ring
            float body = smoothstep(1.06, 0.68, rNorm) * 0.42;
            float dr = (rNorm - 0.86) / 0.15;
            float rim  = exp(-(dr * dr)) * 0.58;
            return clamp(body + rim, 0.0, 1.0);
        }

        void material(inout MaterialInputs material) {
            prepareMaterial(material);
            vec2 uv = getUV0();
            vec2 p = uv * 2.0 - 1.0;
            float r2 = dot(p, p);
            highp float timeSec = materialParams.lensParams.x;

            // Inverse barrel distortion: r * (1 + 0.068*r^2 + 0.015*r^4)
            float warp = 1.0 + 0.068 * r2 + 0.015 * r2 * r2;
            vec2 pWarp = p * warp;

            // Exact 1:1 rounded-octagon clinical endoscope aperture SDF
            vec2 ap = abs(p);
            float dBox = max(ap.x, ap.y) - 0.955;
            float dDiag = (ap.x + ap.y) * 0.70710678 - 1.148;
            float cornerRound = 0.058;
            float sdf = length(max(vec2(dBox, dDiag) + cornerRound, 0.0))
                      + min(max(dBox, dDiag) + cornerRound, 0.0) - cornerRound;
            float mask = 1.0 - smoothstep(-0.008, 0.012, sdf);

            // Radial chromatic aberration
            float ca = materialParams.lensParams.z * r2;
            vec2 baseUv = pWarp * 0.5 + 0.5;
            vec2 uvR = uvToRenderTargetUV(clamp(pWarp * (1.0 + ca) * 0.5 + 0.5, vec2(0.001), vec2(0.999)));
            vec2 uvG = uvToRenderTargetUV(clamp(baseUv, vec2(0.001), vec2(0.999)));
            vec2 uvB = uvToRenderTargetUV(clamp(pWarp * (1.0 - ca) * 0.5 + 0.5, vec2(0.001), vec2(0.999)));

            vec3 col = vec3(
                texture(materialParams_compositeTex, uvR).r,
                texture(materialParams_compositeTex, uvG).g,
                texture(materialParams_compositeTex, uvB).b
            );

            // Lightweight 4-tap highlight micro-halation polish around crisp wet pinpoint speculars
            float tapOff = 0.0032;
            vec3 h0 = texture(materialParams_compositeTex, uvToRenderTargetUV(clamp(baseUv + vec2( tapOff,  tapOff), vec2(0.002), vec2(0.998)))).rgb;
            vec3 h1 = texture(materialParams_compositeTex, uvToRenderTargetUV(clamp(baseUv + vec2(-tapOff,  tapOff), vec2(0.002), vec2(0.998)))).rgb;
            vec3 h2 = texture(materialParams_compositeTex, uvToRenderTargetUV(clamp(baseUv + vec2( tapOff, -tapOff), vec2(0.002), vec2(0.998)))).rgb;
            vec3 h3 = texture(materialParams_compositeTex, uvToRenderTargetUV(clamp(baseUv + vec2(-tapOff, -tapOff), vec2(0.002), vec2(0.998)))).rgb;
            vec3 haloAvg = 0.25 * (h0 + h1 + h2 + h3);
            float haloLuma = dot(haloAvg, vec3(0.2126, 0.7152, 0.0722));
            float haloKnee = smoothstep(0.74, 0.99, haloLuma);
            col += haloAvg * (haloKnee * 0.14);

            // Very subtle translucent out-of-focus lens-edge micro-droplet bokeh (inspired by 幽门准备闭合.png / 胃角4.png)
            float drift = sin(timeSec * 0.18) * 0.004;
            float b1 = dropletBokehRing(p, vec2(-0.80,  0.22 + drift), 0.068);
            float b2 = dropletBokehRing(p, vec2( 0.76,  0.66 - drift), 0.056);
            float b3 = dropletBokehRing(p, vec2( 0.81, -0.34 + drift * 0.7), 0.050);
            float bokehMask = clamp(b1 + b2 * 0.85 + b3 * 0.75, 0.0, 1.0);
            if (bokehMask > 0.002) {
                float localLuma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                // Droplet bokeh catches soft cool-milky reflected cavity light, fading gently in pitch dark
                vec3 bokehCol = mix(vec3(0.56, 0.52, 0.54), col * 1.15 + vec3(0.18, 0.16, 0.18), 0.45);
                float bokehVis = bokehMask * (0.032 + 0.055 * smoothstep(0.03, 0.35, localLuma));
                col = mix(col, bokehCol, clamp(bokehVis, 0.0, 0.095));
            }

            // Authentic endoscopic optical port vignette + gentle fiber-optic bezel falloff (no crushed corners!)
            float vig = 1.0 - clamp(r2 * materialParams.lensParams.y, 0.0, 0.36);
            float bezelFeather = smoothstep(0.012, -0.055, sdf);
            col *= vig * mix(0.80, 1.0, bezelFeather);

            // Fine dark-cavity endoscopic CMOS sensor grain (stronger in shadows like real medical video) + 8-bit IGN dither
            highp vec2 fc = mod(gl_FragCoord.xy + vec2(timeSec * 5.588238, timeSec * 11.176476), 1024.0);
            highp float ign = fract(52.9829189 * fract(dot(fc, vec2(0.06711056, 0.00583715))));
            highp float ignC = fract(52.9829189 * fract(dot(fc + vec2(17.3, 31.7), vec2(0.06711056, 0.00583715))));
            float outLuma = dot(col, vec3(0.2126, 0.7152, 0.0722));
            float shadowGain = (1.0 - smoothstep(0.04, 0.42, outLuma)) * 0.016 + 0.0035;
            vec3 cmosGrain = vec3(ign - 0.5) * shadowGain + vec3(ignC - 0.5, 0.0, 0.5 - ignC) * (shadowGain * 0.25);
            float dither = (ign - 0.5) / 255.0;

            vec3 outCol = mix(vec3(0.004, 0.0015, 0.0025), col + cmosGrain + dither, mask);
            material.baseColor = vec4(clamp(outCol, vec3(0.0), vec3(1.0)), 1.0);
        }
    """

    // Helper A: HDR Backdrop quad inside View 2 (copies RT_Scene.color before fluid & AgX/Bloom)
    private const val BACKDROP_FRAG = """
        void material(inout MaterialInputs material) {
            prepareMaterial(material);
            vec2 rtUv = uvToRenderTargetUV(getUV0());
            material.baseColor = vec4(texture(materialParams_sceneColorTex, rtUv).rgb, 1.0);
        }
    """

    // Helper B: View 1b fallback linear camera-space depth encoder (R16F meters)
    private const val LINEAR_DEPTH_FRAG = """
        void material(inout MaterialInputs material) {
            prepareMaterial(material);
            highp vec4 viewPos = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            material.baseColor = vec4(max(-viewPos.z, 0.0), 0.0, 0.0, 1.0);
        }
    """
}
