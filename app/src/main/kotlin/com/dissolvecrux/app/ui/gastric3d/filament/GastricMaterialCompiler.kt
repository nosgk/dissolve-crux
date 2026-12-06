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
 * Holds all compiled Filament 1.75.1 [Material] objects owned by [GastricFilamentSession].
 */
class CompiledGastricMaterials(
    val stomachMucosa: Material,
    val gastricFluid: Material,
    val bolusOpaque: Material,
    val bolusTranslucent: Material,
    val lensEndoscope: Material,
    val sceneBackdrop: Material,
    val linearDepthEncode: Material,
) {
    fun destroy(engine: Engine) {
        engine.destroyMaterial(stomachMucosa)
        engine.destroyMaterial(gastricFluid)
        engine.destroyMaterial(bolusOpaque)
        engine.destroyMaterial(bolusTranslucent)
        engine.destroyMaterial(lensEndoscope)
        engine.destroyMaterial(sceneBackdrop)
        engine.destroyMaterial(linearDepthEncode)
    }
}

/**
 * Programmatic Filament 1.75.1 [MaterialBuilder] compiler with deterministic atomic `.filamat`
 * disk caching under `context.cacheDir/filament_materials/`.
 *
 * Compiles ONLY the active [Engine.Backend] (`VULKAN` or `OPENGL`) on cache miss, then immediately
 * invokes [MaterialBuilder.shutdown] to release native compiler memory.
 */
object GastricMaterialCompiler {
    private const val TAG = "GastricMatCompiler"
    private const val CACHE_DIR_NAME = "filament_materials"
    private const val SHADER_ABI_REV = "f1811_v1"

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
                        .specularAntiAliasingVariance(0.18f)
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
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "timeAudio")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "peristalsisParams")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "sphincterParams")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "fluidChem")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.HIGH, "scopeLight0")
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
                lensEndoscope = loadOrCompile("lens_endoscope", LENS_FRAG) { b ->
                    b.shading(Shading.UNLIT)
                        .blending(BlendingMode.OPAQUE)
                        .vertexDomain(VertexDomain.DEVICE)
                        .depthWrite(false)
                        .depthCulling(false)
                        .culling(CullingMode.NONE)
                        .require(VertexAttribute.UV0)
                        .samplerParameter(SamplerType.SAMPLER_2D, SamplerFormat.FLOAT, ParameterPrecision.DEFAULT, "compositeTex")
                        .uniformParameter(UniformType.FLOAT4, ParameterPrecision.MEDIUM, "lensParams")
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

    // 1. Stomach Mucosa: post-skinning/morph Tier-3 displacement strictly gated by vc.g (0 on Fundus/Esophagus)
    private const val MUCOSA_VERT = """
        void materialVertex(inout MaterialVertexInputs material) {
            vec4 vc = material.color;
            vec2 anat = material.uv1;
            material.vAnatMasks = vc;
            material.vAnatParam = vec4(anat, 0.0, 0.0);

            float t = materialParams.timeAudio.x;
            float rugaeAmp = materialParams.timeAudio.z;
            float beat = materialParams.timeAudio.w;
            float waveS = materialParams.peristalsisParams.x;
            float waveStr = materialParams.peristalsisParams.y;
            float wavePhase = materialParams.peristalsisParams.z;

            // Hard physiological invariant: vc.g == 0.0 throughout Esophagus (s < 0) and Fundus (s <= 0.21)
            float mobility = vc.g * step(0.215, anat.x);
            float dWave = (anat.x - waveS) / 0.095;
            float waveBell = exp(-dWave * dWave) * waveStr * mobility;
            float fineRipple = sin(anat.x * 26.0 - wavePhase * 1.4 + anat.y * 6.28318) * (0.00045 + 0.00055 * rugaeAmp);
            float beatMicro = sin(t * 7.5 + anat.x * 18.0) * beat * 0.00035;
            float dispM = (fineRipple + beatMicro) * mobility - waveBell * 0.0012;
            material.worldPosition.xyz += normalize(material.worldNormal) * dispM;
        }
    """

    private const val MUCOSA_FRAG = """
        vec3 blendNormalRNM(vec3 n1, vec3 n2, float w) {
            vec3 d = normalize(mix(vec3(0.0, 0.0, 1.0), n2, clamp(w, 0.0, 1.0)));
            return normalize(vec3(n1.xy + d.xy, n1.z * d.z));
        }

        void material(inout MaterialInputs material) {
            vec2 uv0 = getUV0();
            vec4 vc = variable_vAnatMasks;
            float sArc = variable_vAnatParam.x;

            vec3 nMaster = texture(materialParams_masterNormal, uv0).xyz * 2.0 - 1.0;
            vec2 detailUv = uv0 * 14.0;
            vec3 nMucosa = texture(materialParams_detailMucosaNormal, detailUv).xyz * 2.0 - 1.0;
            vec3 nVilli = texture(materialParams_detailVilliNormal, uv0 * 22.0).xyz * 2.0 - 1.0;

            float villiMask = smoothstep(0.75, 0.98, vc.a);
            float mucosaDetailW = mix(0.28, 0.16, smoothstep(0.55, 0.72, vc.a)) * (1.0 - villiMask);
            vec3 nDetail = mix(nMucosa, nVilli, villiMask);
            float detailStrength = mix(mucosaDetailW, 0.42, villiMask);
            vec3 nCombined = blendNormalRNM(nMaster, nDetail, detailStrength);

            // Wet mucus film clearCoat normal is smoother than underlying micro-textured mucosa
            material.normal = nCombined;
            material.clearCoatNormal = normalize(mix(vec3(0.0, 0.0, 1.0), nMaster, 0.42));
            prepareMaterial(material);

            vec3 albedo = texture(materialParams_masterBaseColor, uv0).rgb;
            vec3 orm = texture(materialParams_masterOrm, uv0).rgb;
            vec4 thickCoat = texture(materialParams_masterThicknessCoat, uv0);
            vec3 capMask = texture(materialParams_detailCapillaryMask, detailUv * 0.75).rgb;

            // Subtle anatomical vascularity & crevice darkening (zero neon red)
            float vesselMask = clamp(thickCoat.a * 0.65 + capMask.r * 0.35 * (1.0 - villiMask), 0.0, 1.0);
            vec3 venuleTint = vec3(0.32, 0.06, 0.07);
            albedo = mix(albedo, albedo * 0.76 + venuleTint * 0.24, vesselMask * 0.26);

            // Slight moist mucus film deepening near dependent fluid pool
            float fluidY = materialParams.fluidChem.w; // turbidity/wet cue
            float wetBoost = clamp(0.08 + capMask.g * 0.14 + fluidY * 0.06, 0.0, 0.25);

            material.baseColor = vec4(albedo, 1.0);
            material.metallic = 0.0;
            material.reflectance = 0.48;
            material.roughness = clamp(orm.g * (1.0 - wetBoost * 0.18), 0.18, 0.85);
            material.ambientOcclusion = clamp(orm.r, 0.18, 1.0);

            // Wet mucosal clearCoat (IOR ~1.335 mucus film, lower weight & rougher on velvety Duodenum)
            material.clearCoat = clamp(thickCoat.g * (1.0 + wetBoost * 0.15), 0.0, 1.0);
            material.clearCoatRoughness = clamp(thickCoat.b, 0.045, 0.24);

            // Exposure-coupled (emissive.w = 1.0) dual-channel coaxial hemoglobin SSS driven by ThicknessCoat.r
            vec3 worldPos = getWorldPosition();
            vec3 camPos = getWorldCameraPosition();
            vec3 toCam = camPos - worldPos;
            float dist = length(toCam);
            vec3 V = toCam / max(dist, 1e-5);
            vec3 N = getWorldNormalVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float wrapL = clamp((ndotv + 0.55) / 1.55, 0.0, 1.0);
            float alcAtten = (1.0 / (1.0 + dist * dist * 16.0)) / (1.0 + 0.55 * exp(-dist * dist * 450.0));
            float thinness = 1.0 - clamp(thickCoat.r, 0.0, 1.0);
            float ridgeGlow = mix(0.45, 1.0, vc.b);
            vec3 deepHemo = vec3(0.58, 0.095, 0.085);
            vec3 shallowRose = vec3(0.84, 0.34, 0.28);
            vec3 sssRgb = mix(deepHemo, shallowRose, thinness * 0.65) * (0.14 + 0.34 * thinness) * wrapL * ridgeGlow * alcAtten;
            // Suppress SSS slightly in pale squamous esophagus & velvety duodenum
            float sssZone = mix(0.68, 1.0, step(0.0, sArc)) * (1.0 - villiMask * 0.32);
            material.emissive = vec4(sssRgb * sssZone, 1.0);
        }
    """

    // 2. Gastric Fluid: Reverse-Z / R16F linear-depth unprojection, capillary meniscus & Beer-Lambert optics
    private const val FLUID_FRAG = """
        highp float sampleLinearMucosaDepth(highp vec2 screenUv, highp vec2 rtUv) {
            highp float raw = texture(materialParams_sceneDepthTex, rtUv).r;
            if (materialParams.depthConfig.x > 0.5) {
                return (raw > 0.0005) ? raw : materialParams.depthConfig.z;
            }
            if (raw <= 1e-5) {
                return materialParams.depthConfig.z;
            }
            highp float ndcZ = raw * 2.0 - 1.0;
            highp vec4 clipPos = vec4(screenUv * 2.0 - 1.0, ndcZ, 1.0);
            highp vec4 viewPos = getViewFromClipMatrix() * clipPos;
            return -(viewPos.z / max(abs(viewPos.w), 1e-6));
        }

        void material(inout MaterialInputs material) {
            float t = materialParams.timeAudio.x;
            float env = materialParams.timeAudio.y;
            float carb = materialParams.fluidDynamics.z;
            float flow = materialParams.fluidDynamics.w;

            vec2 uv = getUV0() * 3.5;
            vec2 flowDir = vec2(0.04, 0.09) * (1.0 + flow * 2.2);
            vec3 nA = texture(materialParams_fluidNormalTex, uv + flowDir * t).xyz * 2.0 - 1.0;
            vec3 nB = texture(materialParams_fluidNormalTex, uv * 1.45 - flowDir.yx * t * 0.8 + vec2(0.31, 0.67)).xyz * 2.0 - 1.0;
            float rippleAmp = 0.14 + env * 0.16 + carb * 0.18;
            vec3 nRipple = normalize(vec3((nA.xy + nB.xy) * rippleAmp, 1.0));
            material.normal = nRipple;
            prepareMaterial(material);

            highp vec2 screenUv = getNormalizedViewportCoord().xy;
            highp vec2 rtUv = uvToRenderTargetUV(screenUv);
            highp vec4 fragView = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            highp float zFluid = -fragView.z;
            highp float zMucosa = sampleLinearMucosaDepth(screenUv, rtUv);
            highp float subDepth = zMucosa - zFluid;
            if (subDepth <= 0.00005) {
                discard;
            }

            // Refracted background sample from View 1 HDR RT_Scene
            vec2 refractOff = nRipple.xy * clamp(subDepth * 0.85, 0.0, 0.012);
            vec2 refractRtUv = uvToRenderTargetUV(clamp(screenUv + refractOff, vec2(0.002), vec2(0.998)));
            vec3 bgHdr = texture(materialParams_sceneColorTex, refractRtUv).rgb;

            vec3 fluidTint = materialParams.fluidChem.rgb;
            float turbidity = clamp(materialParams.fluidChem.a, 0.05, 0.85);
            vec3 sigma = mix(vec3(2.8, 3.6, 4.4), (vec3(1.0) - fluidTint * 0.85) * 42.0 + vec3(4.0), turbidity);
            vec3 transmittance = exp(-sigma * clamp(subDepth, 0.0, 0.12));
            vec3 scatterCol = fluidTint * mix(vec3(0.36, 0.34, 0.32), vec3(0.68, 0.54, 0.42), turbidity);
            vec3 refracted = bgHdr * transmittance + scatterCol * (vec3(1.0) - transmittance) * (0.28 + turbidity * 0.65);

            // Luminous capillary wetting meniscus (1.8-2.5 mm band along mucosal wall contact)
            float meniscusH = max(materialParams.depthConfig.w, 0.0022);
            float meniscus = smoothstep(meniscusH, 0.00012, subDepth) * smoothstep(0.00004, 0.00035, subDepth);
            float foamSample = texture(materialParams_fluidFoamTex, uv * 1.6 + vec2(t * 0.02, -t * 0.03)).r;
            float edgeFoam = meniscus * (0.35 + 0.65 * foamSample) * (0.45 + carb * 0.75 + turbidity * 0.35);

            // Schlick Fresnel intracavity reflection (water/mucus IOR 1.335 -> F0 ~ 0.021)
            vec3 N = getWorldNormalVector();
            vec3 V = getWorldViewVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float fresnel = 0.021 + 0.979 * pow(1.0 - ndotv, 5.0);
            vec3 cavityRefl = vec3(0.34, 0.17, 0.17);

            vec3 finalRgb = mix(refracted, cavityRefl, fresnel * 0.55);
            finalRgb = mix(finalRgb, vec3(0.95, 0.93, 0.90), clamp(edgeFoam * 0.65, 0.0, 0.82));
            finalRgb += vec3(0.92, 0.88, 0.86) * meniscus * 0.24;

            float alpha = clamp(smoothstep(0.00005, 0.0006, subDepth), 0.0, 1.0);
            material.baseColor = vec4(finalRgb * alpha, alpha);
            material.roughness = mix(0.04, 0.28, clamp(edgeFoam, 0.0, 1.0));
            material.metallic = 0.0;
            material.reflectance = 0.52;
            material.clearCoat = 1.0 - clamp(edgeFoam * 0.7, 0.0, 0.7);
            material.clearCoatRoughness = 0.025;
            material.emissive = vec4(finalRgb * alpha * 0.55, 1.0);
        }
    """

    // 3. Opaque Bolus & Chyme (RICE_BOLUS, MEAL_BOLUS, CHYME_GLOB)
    private const val BOLUS_OPAQUE_FRAG = """
        void material(inout MaterialInputs material) {
            vec2 uv = getUV0();
            material.normal = texture(materialParams_chymeNormal, uv).xyz * 2.0 - 1.0;
            prepareMaterial(material);

            vec3 baseTex = texture(materialParams_chymeBaseColor, uv).rgb;
            vec3 orm = texture(materialParams_chymeOrm, uv).rgb;
            vec3 tint = materialParams.bolusTint.rgb;
            float wetness = clamp(materialParams.bolusTint.a, 0.2, 1.0);
            float dissolve = clamp(materialParams.bolusParams.x, 0.0, 1.0);

            vec3 albedo = mix(baseTex * tint * 1.15, tint * 0.92, dissolve * 0.45);
            material.baseColor = vec4(albedo, 1.0);
            material.metallic = 0.0;
            material.reflectance = 0.45;
            material.roughness = clamp(mix(orm.g, 0.36, wetness * 0.45), 0.20, 0.78);
            material.ambientOcclusion = clamp(orm.r, 0.25, 1.0);
            material.clearCoat = wetness * 0.88;
            material.clearCoatRoughness = mix(0.14, 0.055, wetness);
        }
    """

    // 4. Translucent Air-Side Particles (WATER_STREAM, COLA_FIZZ, ACID_DROPLET, CO2_BUBBLE)
    private const val BOLUS_TRANSLUCENT_FRAG = """
        highp float sampleMucosaZ(highp vec2 screenUv, highp vec2 rtUv) {
            highp float raw = texture(materialParams_sceneDepthTex, rtUv).r;
            if (materialParams.depthConfig.x > 0.5) {
                return (raw > 0.0005) ? raw : materialParams.depthConfig.z;
            }
            if (raw <= 1e-5) {
                return materialParams.depthConfig.z;
            }
            highp float ndcZ = raw * 2.0 - 1.0;
            highp vec4 viewPos = getViewFromClipMatrix() * vec4(screenUv * 2.0 - 1.0, ndcZ, 1.0);
            return -(viewPos.z / max(abs(viewPos.w), 1e-6));
        }

        void material(inout MaterialInputs material) {
            prepareMaterial(material);

            highp vec2 screenUv = getNormalizedViewportCoord().xy;
            highp vec2 rtUv = uvToRenderTargetUV(screenUv);
            highp vec4 fragView = getViewFromWorldMatrix() * vec4(getWorldPosition(), 1.0);
            highp float zFrag = -fragView.z;
            highp float zMucosa = sampleMucosaZ(screenUv, rtUv);
            if (zFrag > zMucosa + 0.0003) {
                discard;
            }

            float camDist = length(getWorldCameraPosition() - getWorldPosition());
            float nearFade = smoothstep(0.0035, 0.0080, camDist);
            if (nearFade <= 0.01) {
                discard;
            }

            vec3 N = getWorldNormalVector();
            vec3 V = getWorldViewVector();
            float ndotv = clamp(dot(N, V), 0.0, 1.0);
            float fresnel = 0.04 + 0.96 * pow(1.0 - ndotv, 4.0);
            float rimSpec = pow(1.0 - ndotv, 2.4);

            vec3 tint = materialParams.bolusTint.rgb;
            float baseAlpha = clamp(materialParams.bolusTint.a, 0.12, 0.88);
            float alpha = clamp((baseAlpha * 0.55 + fresnel * 0.65) * nearFade, 0.0, 0.92);
            vec3 rgb = mix(tint, vec3(0.98, 0.97, 0.95), rimSpec * 0.65);

            material.baseColor = vec4(rgb * alpha, alpha);
            material.roughness = 0.05;
            material.metallic = 0.0;
            material.reflectance = 0.62;
            material.clearCoat = 1.0;
            material.clearCoatRoughness = 0.02;
            material.emissive = vec4(vec3(0.95, 0.93, 0.91) * rimSpec * 0.28 * alpha, 1.0);
        }
    """

    // 5. Endoscope Optical Lens Composite: 1:1 Rounded-Octagon SDF, Barrel Warp, Radial CA, Vignette & Dither
    private const val LENS_FRAG = """
        void material(inout MaterialInputs material) {
            prepareMaterial(material);
            vec2 uv = getUV0();
            vec2 p = uv * 2.0 - 1.0;
            float r2 = dot(p, p);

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

            // Radial chromatic aberration (0.0012 * r^2)
            float ca = materialParams.lensParams.z * r2;
            vec2 uvR = uvToRenderTargetUV(clamp(pWarp * (1.0 + ca) * 0.5 + 0.5, vec2(0.001), vec2(0.999)));
            vec2 uvG = uvToRenderTargetUV(clamp(pWarp * 0.5 + 0.5, vec2(0.001), vec2(0.999)));
            vec2 uvB = uvToRenderTargetUV(clamp(pWarp * (1.0 - ca) * 0.5 + 0.5, vec2(0.001), vec2(0.999)));

            vec3 col = vec3(
                texture(materialParams_compositeTex, uvR).r,
                texture(materialParams_compositeTex, uvG).g,
                texture(materialParams_compositeTex, uvB).b
            );

            // Optical port vignette + subtle 8-bit de-banding dither
            float vig = 1.0 - clamp(r2 * materialParams.lensParams.y, 0.0, 0.42);
            float dither = (fract(sin(dot(uv * 1024.0 + materialParams.lensParams.x, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
            vec3 outCol = mix(vec3(0.012, 0.008, 0.010), col * vig + dither, mask);
            material.baseColor = vec4(max(outCol, vec3(0.0)), 1.0);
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
