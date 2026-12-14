package com.dissolvecrux.app.ui.gastric3d

/**
 * Phase 3 Clinical / Moody Silky-Flesh OpenGL ES 3.00 (`#version 300 es`) shader suite for
 * living 3D gastroscopy and interactive coupled digestion inside an asymmetric J-shaped stomach:
 *
 * 1. `MUCOSA_VERT` + `MUCOSA_FRAG` (Pass 1a):
 *    - Consumes the watertight 22-float asymmetric 3D J-stomach + Esophagus/Cardia manifold and
 *      retroflexed scope shaft (`loc 0..5`: `aPosition`, `aNormal`, `aTangent`, `aInwardAndUV`,
 *      `aAnatomy`, `aHistology`).
 *    - **STRICT Non-Peristaltic Fundus (`corpusActive = smoothstep(0.20, 0.28, axialS)`)**:
 *      Fundus cerebriform grooved dome (`s < 0.20`) NEVER undergoes phasic peristalsis or rugae
 *      wiggling — only slow calm vagovagal tonic accommodation (`cavityDistension`).
 *    - **Irregular Living Muscular Narrowing & Expansion (`s >= 0.22`)**: Body->Antrum walls
 *      deform with domain-warped oblique traveling waves, asymmetric 2-/3-lobe harmonic pinching
 *      (~28-38% lumen narrowing at peak constriction), and complementary outward rebound expansion
 *      (+11-17% dilation ahead/behind the pinch), with analytical tangent-frame normal recomputation.
 *    - **Natural Desaturated Rosy-Flesh Palette (`HSV S ≈ 22%-38%`) & ZERO Voronoi Scales**:
 *      Moody desaturated plum-sepia-rose shadows (`#361B20`–`#4A2528`), sculptural interlacing
 *      grooved valleys (`沟谷状` + `肌肉交错`) across Fundus & Body, silky smooth undulating muscle
 *      + hair-thin branching vessels on Angle/Lesser/Antrum/Pylorus (`antrum_albedo.a` broad muscle
 *      swell, zero cobblestone), translucent silky blush-rose Esophagus across a soft organic wavy
 *      Z-line into fleshy Cardia pleats, and pale silky rosy-blush crescentic-folded Duodenum
 *      inside Pylorus (zero charred brown dartboard).
 *    - **Silky Wet Mucus Film Specular Ribbons + Soft Peachy-Rose Volumetric SSS**: Clean broad
 *      supple sheen + smooth curved liquid specular ribbons hugging fold crests & muscular swells.
 *
 * 2. `BOLUS_VERT` + `BOLUS_FRAG` (Pass 1b):
 *    - Hardware-instanced (`glVertexAttribDivisor = 1`, `loc 0..5`, up to 64 active particles)
 *      3D swallowed streams, rice/meal boluses, dissolving chyme globs, acid droplets, and CO2
 *      bubbles with Cardia/Pylorus squish elongation, near-lens discard/fade (`camDist < 0.24`),
 *      wet mucus glaze, and matched moody lighting & depth fog.
 *
 * 3. `FLUID_VERT` + `FLUID_FRAG` (Pass 2):
 *    - Strictly horizontal gravity-locked digestive pool (`y = uFluidInfo.x`) with audio slosh,
 *      capillary ripples, caudal emptying flow, dynamic chemistry (`uFluidChem`, `uFluidFlow`),
 *      screen-space refraction, moody plum-rose cavity Fresnel reflection, luminous meniscus rim,
 *      and lacy white saliva/CO2 foam.
 *
 * 4. `POST_VERT` + `BLOOM_EXTRACT_FRAG` + `BLOOM_BLUR_FRAG` + `LENS_COMPOSITE_FRAG` (Passes 3-4):
 *    - Quarter-res soft wet specular halation + square 1:1 clinical rounded-octagon optical mask
 *      with hue-preserving desaturated filmic tone curve (zero neon red saturation inflation).
 */
internal object GastricShaders {

    /**
     * Shared deterministic procedural noise helpers (strict GLSL ES 3.00 float precision).
     */
    private const val SHARED_NOISE_GLSL = """
const float PI = 3.14159265359;
const float TWO_PI = 6.28318530718;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float vnoise3(vec3 p) {
    float iz = floor(p.z);
    float fz = p.z - iz;
    fz = fz * fz * (3.0 - 2.0 * fz);
    float a = vnoise2(p.xy + vec2(iz * 19.19, iz * 37.41));
    float b = vnoise2(p.xy + vec2((iz + 1.0) * 19.19, (iz + 1.0) * 37.41));
    return mix(a, b, fz);
}

float fbm2(vec2 p) {
    float s = 0.0;
    s += 0.62 * vnoise2(p);
    s += 0.28 * vnoise2(p * 2.03 + vec2(7.3, 4.1));
    s += 0.10 * vnoise2(p * 4.07 + vec2(13.1, 9.7));
    return s;
}
"""

    // =========================================================================
    // 1. MUCOSA & RETROFLEXED SCOPE VERTEX SHADER (PASS 1a)
    //    (NON-PERISTALTIC FUNDUS + IRREGULAR BODY/ANTRUM NARROWING & EXPANSION)
    // =========================================================================
    val MUCOSA_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aTangent;      // xyz = unit axial tangent (+s), w = localRadius
layout(location = 3) in vec4 aInwardAndUV;  // xyz = unit radial vector toward centerline C(s), w = theta [0, 2pi]
layout(location = 4) in vec4 aAnatomy;      // x=axialS, y=rugaeWeight, z=rugaeCrest/DuodenumCrest, w=pylorusMask
layout(location = 5) in vec4 aHistology;    // x=zLineCoord, y=antrumWeight, z=duodenumWeight, w=scopeFlag

uniform mat4 uViewProj;
uniform vec4 uTimeAudio;   // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uMotility;    // x=pylorusAperture(0..1), y=clench, z=waveFreq, w=reverbWet
uniform vec4 uFluidInfo;   // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone
uniform vec4 uPeristalsis; // x=peristalsisWaveS, y=peristalsisWaveStrength, z=cavityDistension, w=rugaeContraction
uniform vec4 uCardiaWave;  // x=cardiaAperture, y=esophagusWaveU, z=esophagusWaveStrength, w=audioBeatPulse
uniform sampler2D uHeightTex;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vAxialTangent;
out vec3 vThetaTangent;
out vec3 vRestPos;
out vec3 vRestNormal;
out vec2 vCosSinTheta;
out vec4 vAnatomy;   // x=axialS, y=rugaeWeight, z=dynamicCrest(0..1), w=pylorusMask
out vec4 vHistology; // x=zLineCoord, y=antrumWeight, z=duodenumWeight, w=scopeFlag
out vec4 vDynamics;  // x=sssThickness, y=pylorusRosetteCrest, z=peristalsisPinchSignal, w=cardiaLesSqueeze

$SHARED_NOISE_GLSL

void main() {
    float theta = aInwardAndUV.w;
    float cT = cos(theta);
    float sT = sin(theta);
    vec3 N0 = (length(aNormal) > 1e-5) ? normalize(aNormal) : vec3(0.0, 1.0, 0.0);

    vec3 T_ax_raw = aTangent.xyz - N0 * dot(aTangent.xyz, N0);
    vec3 T_axial = (length(T_ax_raw) > 1e-4)
        ? normalize(T_ax_raw)
        : normalize(cross(N0, (abs(N0.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0)));
    vec3 T_theta = normalize(cross(N0, T_axial));

    // Rigid retroflexed endoscope insertion shaft (zero mucosal deformation)
    if (aHistology.w > 0.5) {
        vWorldPos = aPosition;
        vWorldNormal = N0;
        vAxialTangent = T_axial;
        vThetaTangent = T_theta;
        vRestPos = aPosition;
        vRestNormal = N0;
        vCosSinTheta = vec2(cT, sT);
        vAnatomy = aAnatomy;
        vHistology = aHistology;
        vDynamics = vec4(0.0, 0.0, 0.0, 0.0);
        gl_Position = uViewProj * vec4(aPosition, 1.0);
        return;
    }

    float timeSec       = uTimeAudio.x;
    float audioEnv      = clamp(uTimeAudio.y, 0.0, 1.0);
    float rugaeAmp      = clamp(uTimeAudio.z, 0.0, 1.0);
    float periPhase     = uTimeAudio.w;

    float aperture      = clamp(uMotility.x, 0.0, 1.0);
    float clench        = clamp(uMotility.y, 0.0, 1.0);
    float closure       = 1.0 - aperture;

    float wavePosS      = clamp(uPeristalsis.x, 0.15, 0.90);
    float waveStrength  = clamp(uPeristalsis.y, 0.0, 1.0);
    float cavityDistend = clamp(uPeristalsis.z, 0.0, 0.28);
    float rugaeContract = clamp(uPeristalsis.w, 0.0, 1.0);

    float cardiaAper    = clamp(uCardiaWave.x, 0.05, 1.0);
    float esoWaveU      = clamp(uCardiaWave.y, 0.0, 1.0);
    float esoWaveStr    = clamp(uCardiaWave.z, 0.0, 1.0);
    float beatPulse     = clamp(uCardiaWave.w, 0.0, 1.0);

    float axialS        = aAnatomy.x;
    float localR        = max(aTangent.w, 0.025);
    float poleSmooth    = smoothstep(0.03, 0.11, localR);
    float rugaeW        = clamp(aAnatomy.y, 0.0, 1.0) * poleSmooth;
    float baseCrest     = clamp(aAnatomy.z, 0.0, 1.0);
    float pylorusMask   = clamp(aAnatomy.w, 0.0, 1.0);
    float antrumW       = clamp(aHistology.y, 0.0, 1.0);
    float duodW         = clamp(aHistology.z, 0.0, 1.0);

    vec3 inwardDir = (length(aInwardAndUV.xyz) > 1e-4) ? normalize(aInwardAndUV.xyz) : N0;

    // Approximate centerline arc-length scale (world units per unit axialS along J-stomach)
    const float AXIAL_ARC_SCALE = 8.4;

    // STRICT PHYSIOLOGICAL NON-PERISTALTIC FUNDUS GATE:
    // ICC pacemaker originates in upper/mid corpus (s >= 0.26); Fundus grooved dome & collar (s <= 0.26)
    // stay strictly 0.0 for all phasic rugae motion and traveling peristaltic waves (only calm tonic distension)!
    float corpusActive = smoothstep(0.26, 0.34, axialS);

    // -------------------------------------------------------------------------
    // 0) DISTAL ESOPHAGUS PERISTALSIS & CARDIA (LES) SPHINCTER DYNAMICS
    //    Strictly gated by smoothstep(0.0, 0.09, esoU) -> 0.0 at welded collar!
    // -------------------------------------------------------------------------
    float esoInward = 0.0;
    float dEsoDs = 0.0;
    float dEsoDt = 0.0;
    float lesSqueezeSignal = 0.0;

    if (axialS < -0.0005) {
        float esoU = clamp(-axialS / 0.30, 0.0, 1.0);
        float esoCollarGuard = smoothstep(0.0, 0.09, esoU) * smoothstep(0.95, 0.78, esoU);

        float dLes = (esoU - 0.16) / 0.11;
        float lesGauss = exp(-(dLes * dLes)) * esoCollarGuard;
        float lesClose = clamp(1.0 - cardiaAper, 0.0, 0.95);
        float lesDilate = smoothstep(0.55, 1.0, cardiaAper);

        float lesRadial = (localR - 0.032) * (0.42 * lesClose - 0.15 * lesDilate) * lesGauss;
        float remEsoR = max(localR - lesRadial, 0.032);
        // Organic asymmetric fleshy LES cushion convergence
        float lesPleatArg = 5.0 * theta + 0.35 * sin(2.0 * theta) + 0.30;
        float lesPleat = 0.5 + 0.5 * cos(lesPleatArg);
        float lesPleatAmp = 0.14 * remEsoR * lesClose * lesGauss;
        float lesPleatDisp = (lesPleat - 0.38) * lesPleatAmp;

        // Propagating esophageal swallowing peristaltic squeeze ring advancing toward Cardia
        float dWaveU = (esoU - esoWaveU) / 0.13;
        float esoWaveEnv = exp(-(dWaveU * dWaveU)) * esoWaveStr * esoCollarGuard;
        float esoWaveDisp = esoWaveEnv * (0.28 * localR);

        float esoBeat = beatPulse * 0.028 * localR * esoCollarGuard;

        esoInward = clamp(lesRadial + lesPleatDisp + esoWaveDisp + esoBeat, -0.18 * localR, max(localR - 0.025, 0.0));
        float dLesDu = (-2.0 * dLes / 0.11) * lesGauss;
        float dWaveDu = (-2.0 * dWaveU / 0.13) * esoWaveEnv;
        dEsoDs = ((localR - 0.032) * (0.42 * lesClose - 0.15 * lesDilate) * dLesDu + 0.28 * localR * dWaveDu) * (-1.0 / 0.30);
        dEsoDt = (-2.5 * sin(lesPleatArg) * (1.0 + 0.14 * cos(2.0 * theta))) * lesPleatAmp;
        lesSqueezeSignal = clamp(lesGauss * lesClose * 0.85 + esoWaveEnv * 0.95, 0.0, 1.0);
    }

    // -------------------------------------------------------------------------
    // 1) VAGOVAGAL RECEPTIVE RELAXATION / CALM TONIC CAVITY DISTENSION
    //    Applies gently to Fundus & Body volume accommodation (ZERO-TEAR at Cardia collar!)
    // -------------------------------------------------------------------------
    float distendGuard = smoothstep(1.2, 3.0, aHistology.x)
                       * smoothstep(0.02, 0.12, axialS)
                       * (1.0 - smoothstep(0.56, 0.74, axialS));
    float distendOutward = cavityDistend * localR * 0.72 * distendGuard;

    // -------------------------------------------------------------------------
    // 2) SCULPTURAL INTERLACING GROOVES (`沟谷状`):
    //    - Static sculptural VTF height relief across Fundus & Body
    //    - Phasic rugae heaving & interlacing fold shifting STRICTLY gated by corpusActive (0 on Fundus!)
    // -------------------------------------------------------------------------
    float rugaeDisp = 0.0;
    float dRugaeDs = 0.0;
    float dRugaeDt = 0.0;
    float rugaeCrestBoost = 0.0;

    if (rugaeW > 0.002) {
        // Static sculptural VTF height relief enriches both Fundus cerebriform valleys & Body grooves
        vec2 hUV = vec2((theta / TWO_PI) * 3.0, axialS * 5.2);
        float h0 = textureLod(uHeightTex, hUV, 1.0).r;
        float hU = textureLod(uHeightTex, hUV + vec2(0.012, 0.0), 1.0).r;
        float hV = textureLod(uHeightTex, hUV + vec2(0.0, 0.012), 1.0).r;
        float staticTexAmp = (0.026 + 0.016 * rugaeAmp * corpusActive) * min(localR, 1.22) * rugaeW;
        float texDisp = (h0 - 0.5) * staticTexAmp;

        rugaeDisp = texDisp;
        dRugaeDs = ((hV - h0) / 0.012) * 5.2 * staticTexAmp;
        dRugaeDt = ((hU - h0) / 0.012) * (3.0 / TWO_PI) * staticTexAmp;

        // Phasic audio-reactive rugae heaving & oblique interlacing fold shift ONLY on Body (corpusActive > 0)!
        if (corpusActive > 0.001) {
            float travelArg = axialS * 14.0 - periPhase * 0.90 + 0.65 * sT + 0.35 * cT;
            float travelWave = sin(travelArg);
            float dTravelDs = 14.0 * cos(travelArg);
            float dTravelDt = (0.65 * cT - 0.35 * sT) * cos(travelArg);

            float crestSigned = baseCrest - 0.36;
            float heaveAmp = (0.042 + 0.115 * rugaeAmp + 0.080 * rugaeContract + 0.050 * beatPulse)
                           * min(localR, 1.20) * corpusActive;
            float primaryHeave = rugaeW * crestSigned * heaveAmp * (0.55 + 0.45 * travelWave);

            // Interlacing oblique muscular fold shift synchronized with audio rhythm (strictly 2pi-periodic!)
            float slowShift = timeSec * 0.16;
            float meander = 0.32 * sin(axialS * 16.0 + 0.50 * cT + slowShift)
                          + 0.16 * cos(axialS * 26.0 - 0.40 * sT - slowShift * 0.7);
            float dMeanderDs = 0.32 * 16.0 * cos(axialS * 16.0 + 0.50 * cT + slowShift)
                             - 0.16 * 26.0 * sin(axialS * 26.0 - 0.40 * sT - slowShift * 0.7);
            float phA = 8.0 * theta + meander;
            float phB = 11.0 * theta - meander * 0.78 + axialS * 9.5;
            float interlace = 0.55 * (0.5 + 0.5 * cos(phA)) + 0.45 * (0.5 + 0.5 * cos(phB));
            float dInterDt = -2.20 * sin(phA) - 2.475 * sin(phB);
            float dInterDs = -0.275 * sin(phA) * dMeanderDs - 0.225 * sin(phB) * (-0.78 * dMeanderDs + 9.5);

            float secAmp = (0.015 + 0.030 * rugaeAmp + 0.020 * rugaeContract) * localR * rugaeW * corpusActive;
            float secondaryWave = (interlace - 0.48) * secAmp;

            rugaeDisp += primaryHeave + secondaryWave;
            dRugaeDs += rugaeW * crestSigned * heaveAmp * 0.45 * dTravelDs + dInterDs * secAmp;
            dRugaeDt += rugaeW * crestSigned * heaveAmp * 0.45 * dTravelDt + dInterDt * secAmp;
            rugaeCrestBoost = rugaeW * corpusActive * clamp(
                (rugaeAmp * 0.20 + rugaeContract * 0.15 + beatPulse * 0.12) * (0.5 + 0.5 * travelWave)
                + (interlace - 0.48) * 0.18,
                -0.14,
                0.28
            );
        }
    }

    // Strict anti-self-intersection clamp for fold-scale rugae undulation (<= 20% localR)
    float maxSafeRugae = 0.20 * localR;
    float safeRugaeInward = clamp(rugaeDisp, -0.08 * localR, maxSafeRugae);

    // -------------------------------------------------------------------------
    // 3) DRAMATIC IRREGULAR PERISTALTIC NARROWING & EXPANSION (BODY -> ANTRUM)
    //    Strictly gated by corpusActive (0.0 on Fundus!) & Cardia collar guard!
    //    Continuous asymmetric traveling squeeze-and-bulge wave train + primary
    //    digestion constriction visibly narrows (~28-40% pinch) & expands (+14-24%)!
    // -------------------------------------------------------------------------
    float periInward = 0.0;
    float dPeriDs = 0.0;
    float dPeriDt = 0.0;
    float periPinchSignal = 0.0;

    float periZoneGuard = corpusActive
                        * smoothstep(0.862, 0.805, axialS)
                        * smoothstep(1.2, 2.8, aHistology.x);
    if (periZoneGuard > 0.002) {
        // Oblique domain-warped axial wave front (living non-circular peristaltic front!)
        float warpArg1 = theta + 0.55 + periPhase * 0.22;
        float warpArg2 = 2.0 * theta - 0.85 - periPhase * 0.16;
        float obliqueWarp = 0.026 * sin(warpArg1) + 0.015 * cos(warpArg2);
        float dWarpDt = 0.026 * cos(warpArg1) - 0.030 * sin(warpArg2);

        float sWarped = axialS + obliqueWarp;
        float waveSigma = mix(0.088, 0.058, antrumW);
        float dWave = (sWarped - wavePosS) / waveSigma;
        float constrictEnv = exp(-(dWave * dWave));
        float dConstrictDs = (-2.0 * dWave / waveSigma) * constrictEnv;

        // Complementary outward elastic rebound expansion ahead & behind the narrowing pinch!
        float dAhead = dWave - 1.65;
        float dBehind = dWave + 1.65;
        float aheadExp = exp(-(dAhead * dAhead * 0.55));
        float behindExp = exp(-(dBehind * dBehind * 0.55));
        float expandEnv = aheadExp * 0.72 + behindExp * 0.58;
        float dExpandDs = (aheadExp * (-1.10 * dAhead) * 0.72 + behindExp * (-1.10 * dBehind) * 0.58) / waveSigma;

        // Asymmetric 2-lobe elliptical + 3-lobe cloverleaf muscular wall squeezing (tiles 11 & 12!)
        float lobePh2 = 2.0 * theta + 0.70 + periPhase * 0.42 + timeSec * 0.35 + axialS * 5.4;
        float lobePh3 = 3.0 * theta - 1.05 - periPhase * 0.32 - timeSec * 0.24 + axialS * 7.8;
        float asymLobe = 0.56 * cos(lobePh2) + 0.44 * cos(lobePh3);
        float dAsymDt = -1.12 * sin(lobePh2) - 1.32 * sin(lobePh3);
        float dAsymDs = -3.024 * sin(lobePh2) - 3.432 * sin(lobePh3);

        // Continuous irregular traveling peristaltic squeeze-and-bulge wave train across Body -> Antrum
        // Guarantees dramatic narrowing & outward rebound visible within any 3-5s window!
        float trainPhase = sWarped * 13.5 - periPhase * 1.45 - timeSec * (0.95 + 0.55 * audioEnv);
        float trainSin = sin(trainPhase);
        float trainCos = cos(trainPhase);
        const float TRAIN_K = 13.5;

        float posPinch = max(0.0, trainSin);
        float negDilate = max(0.0, -trainSin);
        float pinchShape = pow(posPinch + 1e-4, 1.6) - pow(1e-4, 1.6);
        float dPinchDph = (trainSin > 0.0) ? (1.6 * pow(posPinch + 1e-4, 0.6) * trainCos) : 0.0;
        float dilateShape = negDilate;
        float dDilateDph = (trainSin < 0.0) ? (-trainCos) : 0.0;

        float trainDrive = 0.58 + 0.42 * audioEnv + 0.24 * beatPulse + 0.22 * waveStrength;
        float trainPinchAmp = mix(0.24, 0.27, antrumW) * trainDrive;
        float trainDilateAmp = mix(0.15, 0.13, antrumW) * trainDrive;
        float trainLobeMod = 0.68 + 0.38 * asymLobe;
        float trainDilateMod = 0.85 - 0.22 * asymLobe;
        float trainDisp = pinchShape * trainPinchAmp * trainLobeMod - dilateShape * trainDilateAmp * trainDilateMod;

        float dTrainDph = dPinchDph * trainPinchAmp * trainLobeMod - dDilateDph * trainDilateAmp * trainDilateMod;
        float dTrainDLobe = pinchShape * trainPinchAmp * 0.38 + dilateShape * trainDilateAmp * 0.22;
        float dTrainDs = dTrainDph * TRAIN_K + dTrainDLobe * dAsymDs;
        float dTrainDt = dTrainDph * TRAIN_K * dWarpDt + dTrainDLobe * dAsymDt;

        float drive = clamp(0.32 + 0.68 * waveStrength, 0.28, 1.0) * (0.86 + 0.26 * beatPulse + 0.14 * clench);
        float baseNarrow = mix(0.20, 0.28, antrumW) * drive;
        float narrowProfile = baseNarrow * (0.76 + 0.34 * asymLobe);
        float expandProfile = 0.145 * drive * expandEnv;

        float rawPeri = (constrictEnv * narrowProfile - expandProfile + trainDisp) * localR * periZoneGuard;
        // Clamp whole-lumen narrowing (up to 40% pinch) and outward expansion (up to +24% dilation) safely!
        periInward = clamp(rawPeri, -0.24 * localR, 0.40 * localR);

        float dRawDs = (dConstrictDs * narrowProfile + constrictEnv * baseNarrow * 0.34 * dAsymDs
                      - 0.145 * drive * dExpandDs
                      + dTrainDs) * localR * periZoneGuard;
        float dRawDt = (dConstrictDs * dWarpDt * narrowProfile + constrictEnv * baseNarrow * 0.34 * dAsymDt
                      - 0.145 * drive * dExpandDs * dWarpDt
                      + dTrainDt) * localR * periZoneGuard;

        dPeriDs = dRawDs;
        dPeriDt = dRawDt;
        periPinchSignal = clamp((constrictEnv * drive + pinchShape * trainDrive * 0.65) * (0.72 + 0.28 * max(0.0, asymLobe)), 0.0, 1.0);
    }

    // -------------------------------------------------------------------------
    // 4) COMPLETE PYLORIC SPHINCTER OPEN / CLOSE + FLESHY ROSETTE FOLDS
    //    aperture = 1.0 -> smooth open ring exposing silky crescentic Duodenum
    //    aperture = 0.0 -> complete concentric closure to r ≈ 0.008 fleshy rosette
    // -------------------------------------------------------------------------
    float radialSphincter = 0.0;
    float dSphincterDs = 0.0;
    float rosetteRadial = 0.0;
    float dRosetteDt = 0.0;
    float rosetteAxialPuff = 0.0;
    float rosetteFoldVis = 0.0;
    float remR = localR;

    if (pylorusMask > 0.001) {
        const float PYLORUS_S = 0.855;
        const float PYLORUS_SIGMA = 0.038;
        const float MIN_CLOSED_R = 0.008;

        float maxCloseDisp = max(localR - MIN_CLOSED_R, 0.0);
        radialSphincter = maxCloseDisp * closure * pylorusMask;
        remR = max(localR - radialSphincter, MIN_CLOSED_R);

        float dsPyl = axialS - PYLORUS_S;
        float dMaskDs = (-2.0 * dsPyl / (PYLORUS_SIGMA * PYLORUS_SIGMA)) * pylorusMask;
        dSphincterDs = maxCloseDisp * closure * dMaskDs;

        float rosetteDrive = smoothstep(0.08, 0.92, closure);
        if (rosetteDrive > 0.001) {
            float pAng1 = 7.0 * theta + 0.32 * sin(2.0 * theta) + 0.18 * sin(axialS * 42.0);
            float pAng2 = 11.0 * theta - 0.24 * cos(3.0 * theta);
            float pleatWave = 0.68 * (0.5 + 0.5 * cos(pAng1)) + 0.32 * (0.5 + 0.5 * cos(pAng2));
            float dPleatDt = -0.34 * sin(pAng1) * (7.0 + 0.64 * cos(2.0 * theta))
                             -0.16 * sin(pAng2) * (11.0 + 0.72 * sin(3.0 * theta));

            float shoulderEnv = pylorusMask * smoothstep(0.010, 0.13, remR);
            float pleatAmp = 0.24 * remR * rosetteDrive * shoulderEnv;
            rosetteRadial = (pleatWave - 0.36) * pleatAmp;
            dRosetteDt = dPleatDt * pleatAmp;

            float antralSide = 1.0 - smoothstep(-0.01, 0.055, dsPyl);
            rosetteAxialPuff = (pleatWave - 0.28) * 0.050 * rosetteDrive * pylorusMask * antralSide;
            rosetteFoldVis = rosetteDrive * pylorusMask * pleatWave;
        }
    }

    // Combine Esophagus + (Rugae + Irregular Peristalsis - Calm Distension) + Pyloric Sphincter
    float mucosaScale = 1.0 - pylorusMask * 0.85;
    float bodyTotalInward = clamp(safeRugaeInward + periInward - distendOutward, -0.34 * localR, 0.46 * localR);
    float totalInward = (axialS < -0.0005)
        ? esoInward
        : (bodyTotalInward * mucosaScale + radialSphincter + rosetteRadial);
    totalInward = min(totalInward, max(localR - 0.010, 0.0));
    float finalRemR = max(localR - totalInward, 0.045);

    vec3 displacedPos = aPosition + inwardDir * totalInward - T_axial * rosetteAxialPuff;

    // -------------------------------------------------------------------------
    // 5) ANALYTICAL TANGENT-FRAME NORMAL RECOMPUTATION (SILKY SMOOTH, ZERO FACETING)
    // -------------------------------------------------------------------------
    float dInwardDs = (axialS < -0.0005)
        ? dEsoDs
        : ((dRugaeDs + dPeriDs) * mucosaScale + dSphincterDs);
    float dInwardDt = (axialS < -0.0005)
        ? dEsoDt
        : ((dRugaeDt + dPeriDt) * mucosaScale + dRosetteDt);

    float slopeS = clamp(dInwardDs / AXIAL_ARC_SCALE, -1.50, 1.50);
    float slopeT = clamp(dInwardDt / max(min(remR, finalRemR), 0.055), -1.50, 1.50);

    vec3 smoothN = normalize(N0 - T_axial * slopeS - T_theta * slopeT);
    if (dot(smoothN, N0) < 0.14) {
        smoothN = normalize(mix(N0, smoothN, 0.65));
    }

    vec3 outTax = T_axial - smoothN * dot(T_axial, smoothN);
    outTax = (length(outTax) > 1e-4) ? normalize(outTax) : T_axial;
    vec3 outTth = normalize(cross(smoothN, outTax));

    // Preserve baked 3D smooth-wall billows (Angle/Antrum), Duodenum crescentic crests, and Body/Fundus grooves!
    float bodyAntrumCrest = clamp(
        baseCrest + rugaeCrestBoost * rugaeW
        + periPinchSignal * 0.24
        + (rosetteFoldVis - 0.35 * closure * pylorusMask) * 0.46,
        0.0,
        1.0
    );
    float dynCrest = mix(bodyAntrumCrest, baseCrest, duodW);
    dynCrest = (axialS < -0.0005) ? clamp(baseCrest + lesSqueezeSignal * 0.16, 0.0, 1.0) : dynCrest;

    float sssThickness = clamp(
        rugaeW * smoothstep(0.26, 0.90, dynCrest) * 0.85
        + duodW * smoothstep(0.32, 0.90, dynCrest) * 0.68
        + periPinchSignal * 0.42
        + rosetteFoldVis * 0.50
        + 0.22,
        0.0,
        1.0
    );

    vWorldPos = displacedPos;
    vWorldNormal = smoothN;
    vAxialTangent = outTax;
    vThetaTangent = outTth;
    vRestPos = aPosition;
    vRestNormal = N0;
    vCosSinTheta = vec2(cT, sT);
    vAnatomy = vec4(axialS, rugaeW, dynCrest, pylorusMask);
    vHistology = aHistology;
    vDynamics = vec4(sssThickness, rosetteFoldVis, periPinchSignal, lesSqueezeSignal);

    gl_Position = uViewProj * vec4(displacedPos, 1.0);
}
"""

    // =========================================================================
    // 2. MUCOSA & RETROFLEXED SCOPE FRAGMENT SHADER (PASS 1a)
    //    (DESATURATED SILKY ROSY-FLESH + MOODY PLUM SHADOWS + ZERO VORONOI SCALES)
    // =========================================================================
    val MUCOSA_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vAxialTangent;
in vec3 vThetaTangent;
in vec3 vRestPos;
in vec3 vRestNormal;
in vec2 vCosSinTheta;
in vec4 vAnatomy;   // x=axialS, y=rugaeWeight, z=dynamicCrest(0..1), w=pylorusMask
in vec4 vHistology; // x=zLineCoord, y=antrumWeight, z=duodenumWeight, w=scopeFlag
in vec4 vDynamics;  // x=sssThickness, y=pylorusRosetteCrest, z=peristalsisPinchSignal, w=cardiaLesSqueeze

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec4 uTimeAudio;   // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uMotility;    // x=pylorusAperture(0..1), y=clench, z=waveFreq, w=reverbWet
uniform vec4 uFluidInfo;   // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone
uniform vec4 uPeristalsis; // x=peristalsisWaveS, y=peristalsisWaveStrength, z=cavityDistension, w=rugaeContraction
uniform vec4 uCardiaWave;  // x=cardiaAperture, y=esophagusWaveU, z=esophagusWaveStrength, w=audioBeatPulse
uniform vec4 uFluidChem;   // x=fluidTintR, y=fluidTintG, z=fluidTintB, w=fluidTurbidity

uniform sampler2D uAlbedoTex;          // Unit 0: Desaturated rosy-flesh grooved Body/Fundus (S≈29%)
uniform sampler2D uNormalTex;          // Unit 1: Plump meandering interlacing grooved folds normal
uniform sampler2D uHeightTex;          // Unit 2: Deep sculptural grooved valley height
uniform sampler2D uRoughnessTex;       // Unit 3: Silky wet-mucus roughness [0.14..0.42]
uniform sampler2D uFoamTex;            // Unit 4: Lacy translucent white saliva + CO2 foam RGBA
uniform sampler2D uAntrumAlbedoTex;    // Unit 7: RGBA (RGB=silky rosy-peach + fine capillaries, A=broad muscle swell)
uniform sampler2D uEsophagusAlbedoTex; // Unit 8: RGBA (RGB=translucent blush-rose + hair-thin vessels, A=fleshy pleats)
uniform sampler2D uDuodenumAlbedoTex;  // Unit 9: RGBA (RGB=pale silky rosy-blush + vessels, A=soft crescentic cushions)

layout(location = 0) out vec4 fragColor;

$SHARED_NOISE_GLSL

vec3 triplanarWeights(vec3 n) {
    vec3 w = pow(abs(n) + 0.001, vec3(4.0));
    return w / (w.x + w.y + w.z);
}

vec3 sampleTriplanarColor(sampler2D tex, vec3 p, vec3 w, float scale) {
    vec3 cx = texture(tex, p.yz * scale).rgb;
    vec3 cy = texture(tex, p.xz * scale).rgb;
    vec3 cz = texture(tex, p.xy * scale).rgb;
    return cx * w.x + cy * w.y + cz * w.z;
}

vec4 sampleTriplanarRgba(sampler2D tex, vec3 p, vec3 w, float scale) {
    vec4 cx = texture(tex, p.yz * scale);
    vec4 cy = texture(tex, p.xz * scale);
    vec4 cz = texture(tex, p.xy * scale);
    return cx * w.x + cy * w.y + cz * w.z;
}

float sampleTriplanarScalar(sampler2D tex, vec3 p, vec3 w, float scale) {
    float sx = texture(tex, p.yz * scale).r;
    float sy = texture(tex, p.xz * scale).r;
    float sz = texture(tex, p.xy * scale).r;
    return sx * w.x + sy * w.y + sz * w.z;
}

// Whiteout Triplanar Normal Mapping for seamless polar caps and organic muscular relief
vec3 sampleTriplanarNormal(sampler2D normTex, vec3 p, vec3 restN, vec3 worldN, vec3 w, float scale, float strength) {
    vec3 tnx = texture(normTex, p.yz * scale).xyz * 2.0 - 1.0;
    vec3 tny = texture(normTex, p.xz * scale).xyz * 2.0 - 1.0;
    vec3 tnz = texture(normTex, p.xy * scale).xyz * 2.0 - 1.0;

    tnx.xy *= strength;
    tny.xy *= strength;
    tnz.xy *= strength;

    vec3 sn = sign(restN + 1e-5);
    vec3 nx = vec3(worldN.x, worldN.y + tnx.x * sn.x, worldN.z + tnx.y);
    vec3 ny = vec3(worldN.x + tny.x, worldN.y, worldN.z + tny.y * sn.y);
    vec3 nz = vec3(worldN.x + tnz.x * sn.z, worldN.y + tnz.y, worldN.z);

    return normalize(nx * w.x + ny * w.y + nz * w.z);
}

// GGX Microfacet Specular with Smith-Schlick Visibility (silky supple wet mucus film)
float ggxSpec(float ndh, float ndv, float ndl, float rough) {
    float a = max(rough * rough, 0.0012);
    float a2 = a * a;
    float denom = ndh * ndh * (a2 - 1.0) + 1.0;
    float D = a2 / (PI * denom * denom + 1e-5);
    float k = (rough + 1.0);
    k = (k * k) * 0.125;
    float gv = ndv / (ndv * (1.0 - k) + k + 1e-5);
    float gl = ndl / (ndl * (1.0 - k) + k + 1e-5);
    return (D * gv * gl) / max(4.0 * ndv * ndl, 0.003);
}

void main() {
    float timeSec      = uTimeAudio.x;
    float aperture     = clamp(uMotility.x, 0.0, 1.0);
    float reverbWet    = clamp(uMotility.w, 0.0, 1.0);
    float fluidLevelY  = uFluidInfo.x;
    float fluidLevel   = clamp(uFluidInfo.y, 0.0, 1.0);
    float fluidTurb    = clamp(uFluidChem.w, 0.0, 1.0);
    vec3  fluidTintLin = pow(max(uFluidChem.rgb, vec3(0.01)), vec3(2.2));

    vec3 geomN = normalize(vWorldNormal);
    if (!gl_FrontFacing) {
        geomN = -geomN;
    }

    // Coaxial dual-LED soft neutral clinical illumination
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.032 + uCamUp * 0.022 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.032 - uCamUp * 0.018 + uCamForward * 0.015;

    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);

    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    // Moody clinical inverse-square falloff (3.5x-5.5x crest-to-valley depth + calm near-field ALC)
    float nearFloor1 = 0.50 * exp(-d1 * d1 * 2.0);
    float nearFloor2 = 0.50 * exp(-d2 * d2 * 2.0);
    float atten1 = 1.54 / (0.82 + 0.34 * d1 + 0.76 * d1 * d1 + nearFloor1);
    float atten2 = 0.62 / (0.86 + 0.36 * d2 + 0.78 * d2 * d2 + nearFloor2);
    vec3 ledTint = vec3(1.00, 0.985, 0.978);

    // =========================================================================
    // A) RETROFLEXED ENDOSCOPE INSERTION TUBE (MATTE-SATIN BIOPOLYMER SHEATH)
    // =========================================================================
    if (vHistology.w > 0.5) {
        vec3 N = geomN;
        float ndv = max(dot(N, V), 0.001);
        float ndl1 = max(dot(N, L1), 0.0);
        float ndl2 = max(dot(N, L2), 0.0);
        vec3 H1 = normalize(L1 + V);
        vec3 H2 = normalize(L2 + V);
        float ndh1 = max(dot(N, H1), 0.0);
        float ndh2 = max(dot(N, H2), 0.0);

        float shaftS = vAnatomy.x;
        float ringMod = fract(shaftS * 5.0);
        float depthRing = smoothstep(0.03, 0.015, abs(ringMod - 0.5)) * smoothstep(0.06, 0.14, shaftS);
        vec3 polymerAlbedo = mix(vec3(0.018, 0.020, 0.026), vec3(0.24, 0.25, 0.28), depthRing * 0.65);

        float oneMinusNdv = max(0.0, 1.0 - ndv);
        float fres = 0.04 + 0.96 * pow(oneMinusNdv, 5.0);
        float satinSpec1 = ggxSpec(ndh1, ndv, max(ndl1, 0.04), 0.28) * fres * ndl1;
        float satinSpec2 = ggxSpec(ndh2, ndv, max(ndl2, 0.04), 0.28) * fres * ndl2;
        float wetCoat1 = ggxSpec(ndh1, ndv, max(ndl1, 0.04), 0.10) * fres * ndl1 * 0.35;

        // Soft moody plum-rose intracavity rim bounce illuminating scope tube silhouette
        vec3 cavityBounce = vec3(0.20, 0.11, 0.12) * (0.16 + 0.32 * pow(oneMinusNdv, 2.2));
        vec3 scopeCol = polymerAlbedo * (0.22 + (ndl1 * atten1 + ndl2 * atten2) * ledTint)
                      + vec3(0.95, 0.96, 0.98) * min((satinSpec1 + wetCoat1) * atten1 + satinSpec2 * atten2, 1.10)
                      + cavityBounce * (0.45 / (1.0 + 0.24 * d1 * d1));

        fragColor = vec4(max(scopeCol, vec3(0.0)), 1.0);
        return;
    }

    // =========================================================================
    // B) SEAM-FREE ANATOMICAL UV (U=theta, V=axialS) + POLAR TRIPLANAR BLEND
    // =========================================================================
    vec2 cs = normalize(vCosSinTheta);
    float theta = atan(cs.y, cs.x);

    vec2 dcs_dx = dFdx(cs);
    vec2 dcs_dy = dFdy(cs);
    float dTheta_dx = cs.x * dcs_dx.y - cs.y * dcs_dx.x;
    float dTheta_dy = cs.x * dcs_dy.y - cs.y * dcs_dy.x;

    float axialS      = vAnatomy.x;
    float rugaeW      = clamp(vAnatomy.y, 0.0, 1.0);
    float dynCrest    = clamp(vAnatomy.z, 0.0, 1.0);
    float pylorusMask = clamp(vAnatomy.w, 0.0, 1.0);
    float antrumW     = clamp(vHistology.y, 0.0, 1.0);
    float duodW       = clamp(vHistology.z, 0.0, 1.0);
    float sssThick    = clamp(vDynamics.x, 0.0, 1.0);
    float rosetteFold = clamp(vDynamics.y, 0.0, 1.0);
    float periPinch   = clamp(vDynamics.z, 0.0, 1.0);
    float lesSqueeze  = clamp(vDynamics.w, 0.0, 1.0);

    const float U_REP = 3.0;
    const float V_SCALE = 5.2;
    vec2 anatUV = vec2((theta / TWO_PI) * U_REP, axialS * V_SCALE);
    vec2 dAnat_dx = vec2(dTheta_dx * (U_REP / TWO_PI), dFdx(axialS * V_SCALE));
    vec2 dAnat_dy = vec2(dTheta_dy * (U_REP / TWO_PI), dFdy(axialS * V_SCALE));

    vec3 restN = normalize(vRestNormal);
    vec3 triW = triplanarWeights(restN);

    float isEsophNear = 1.0 - smoothstep(1.2, 2.5, vHistology.x);
    float nearFundusPole = (1.0 - isEsophNear) * (1.0 - smoothstep(0.02, 0.14, abs(axialS)));
    float nearDuodPole = smoothstep(0.93, 0.99, axialS);
    float poleTriBlend = clamp(max(nearFundusPole, nearDuodPole), 0.0, 1.0);

    vec3 T_ax = normalize(vAxialTangent - geomN * dot(vAxialTangent, geomN));
    vec3 T_th = normalize(cross(geomN, T_ax));

    // =========================================================================
    // C) 4 DESATURATED SILKY HISTOLOGICAL ZONES (ZERO VORONOI COBBLESTONE SCALES!)
    // =========================================================================

    // 1) Organic Fine-Scalloped Wavy Z-Line (Squamocolumnar Junction, tiles 04/05 — NO 3-petal clover!)
    float zWave = 0.024 * sin(theta * 4.0 + 0.5)
                + 0.018 * cos(theta * 6.0 - 0.8)
                + 0.013 * sin(theta * 8.0 + 1.3)
                + 0.008 * cos(theta * 11.0 - 0.4)
                + 0.014 * (vnoise2(cs * 4.5 + vec2(1.9, 2.7)) - 0.5);
    float zSigned = vHistology.x - zWave;
    // Soft biological squamocolumnar blend (fine undulating mucosa, not flat 3-petal stencil!)
    float esophMask = 1.0 - smoothstep(-0.032, 0.032, zSigned);
    float zRimU = zSigned / 0.040;
    float zRim = exp(-(zRimU * zRimU)) * (1.0 - smoothstep(1.2, 2.6, abs(vHistology.x)));

    // 2) ZONE ANGLE / LESSER / ANTRUM / PYLORUS (`uAntrumAlbedoTex` RGBA — SILKY FLESH, 0 VORONOI!)
    //    Keep exact integer U_REP = 3.0 on .x so theta = ±PI wraps with ZERO UV seam!
    vec2 antrumUV = vec2(anatUV.x, anatUV.y * 1.05);
    vec2 dAnt_dx  = vec2(dAnat_dx.x, dAnat_dx.y * 1.05);
    vec2 dAnt_dy  = vec2(dAnat_dy.x, dAnat_dy.y * 1.05);
    vec4 antrumTapAnat = textureGrad(uAntrumAlbedoTex, antrumUV, dAnt_dx, dAnt_dy);
    float antrumTriMix = clamp(max(poleTriBlend, isEsophNear * (1.0 - esophMask)), 0.0, 1.0);
    vec4 antrumTap = antrumTapAnat;
    if (antrumTriMix > 0.001) {
        vec4 antrumTapTri = sampleTriplanarRgba(uAntrumAlbedoTex, vRestPos, triW, 0.56);
        antrumTap = mix(antrumTapAnat, antrumTapTri, antrumTriMix);
    }
    vec3 antrumBaseLin = pow(max(antrumTap.rgb, vec3(0.002)), vec3(2.2));

    // Wide-offset silky muscle-swell normal (broad undulating liquid ribbons, ZERO gritty scale bumps!)
    float aH0 = antrumTap.a;
    float aHU = textureGrad(uAntrumAlbedoTex, antrumUV + vec2(0.0080, 0.0), dAnt_dx, dAnt_dy).a;
    float aHV = textureGrad(uAntrumAlbedoTex, antrumUV + vec2(0.0, 0.0080), dAnt_dx, dAnt_dy).a;
    vec2 muscleSwellSlope = vec2(aH0 - aHU, aH0 - aHV) * 3.0 * (1.0 - antrumTriMix * 0.55);
    vec3 antrumSmoothN = normalize(geomN + T_th * muscleSwellSlope.x + T_ax * muscleSwellSlope.y);
    // Gentle silky muscular pillow tone combining texture swell + baked 3D smooth-wall billows
    float billowRelief = clamp(dynCrest * 0.52 + aH0 * 0.48, 0.0, 1.0);
    float swellTone = mix(0.86, 1.08, smoothstep(0.16, 0.84, billowRelief));

    // 3) ZONE FUNDUS & BODY: Sculptural Interlacing Grooved Valleys (`沟谷状` + `肌肉交错`)
    //    Natural desaturated rosy-flesh (S≈29%) with moody plum-sepia valleys (tiles 07-13!)
    vec3 smoothBodyLin = antrumBaseLin * vec3(0.94, 0.88, 0.89) * swellTone;
    float rugaeTexBlend = smoothstep(0.05, 0.36, rugaeW);
    vec3 bodyAlbedo = smoothBodyLin;
    float texHeight = aH0;
    float texRough = 0.25;
    vec3 bodyN = antrumSmoothN;
    if (rugaeTexBlend > 0.001 || (antrumW < 0.999 && duodW < 0.999 && esophMask < 0.999)) {
        vec3 bodyAlbAnat = textureGrad(uAlbedoTex, anatUV, dAnat_dx, dAnat_dy).rgb;
        vec3 bodyAlbSrgb = (poleTriBlend > 0.001)
            ? mix(bodyAlbAnat, sampleTriplanarColor(uAlbedoTex, vRestPos, triW, 0.52), poleTriBlend)
            : bodyAlbAnat;
        vec3 bodyTexLin = pow(max(bodyAlbSrgb, vec3(0.002)), vec3(2.2));
        bodyAlbedo = mix(smoothBodyLin, bodyTexLin, rugaeTexBlend);

        float hAnat = textureGrad(uHeightTex, anatUV, dAnat_dx, dAnat_dy).r;
        float rawTexH = (poleTriBlend > 0.001)
            ? mix(hAnat, sampleTriplanarScalar(uHeightTex, vRestPos, triW, 0.52), poleTriBlend)
            : hAnat;
        // Subtle multi-scale domain-warped 3D interlacing groove accent breaking any straight-line regularity
        vec3 wP = vRestPos * 1.55;
        float warpN = vnoise3(wP + vec3(2.1, 4.7, 1.3)) * 1.8;
        float crossGroove = 0.5 + 0.5 * sin(wP.z * 3.8 + wP.x * 2.9 + warpN) * cos(wP.y * 3.4 - wP.x * 2.5 - warpN * 0.7);
        texHeight = mix(aH0, clamp(rawTexH * 0.82 + crossGroove * 0.18, 0.0, 1.0), rugaeTexBlend);

        // Silky wet-mucus roughness [0.14..0.42] from Phase 3 mucosa_roughness.png
        float roughAnat = textureGrad(uRoughnessTex, anatUV, dAnat_dx, dAnat_dy).r;
        float roughResolved = (poleTriBlend > 0.001)
            ? mix(roughAnat, sampleTriplanarScalar(uRoughnessTex, vRestPos, triW, 0.52), poleTriBlend)
            : roughAnat;
        texRough = clamp(roughResolved, 0.14, 0.42);

        if (rugaeTexBlend > 0.001) {
            // Sculptural interlacing grooved fold normal (smooth pillowy grooves, zero high-freq grit!)
            vec3 tnAnat = textureGrad(uNormalTex, anatUV, dAnat_dx, dAnat_dy).xyz * 2.0 - 1.0;
            float rugaeNormStr = mix(0.20, 0.86, smoothstep(0.04, 0.36, rugaeW));
            vec3 bodyNormAnat = normalize(T_th * (tnAnat.x * rugaeNormStr) + T_ax * (tnAnat.y * rugaeNormStr) + geomN * max(tnAnat.z, 0.24));
            vec3 bodyNormResolved = (poleTriBlend > 0.001)
                ? mix(bodyNormAnat, sampleTriplanarNormal(uNormalTex, vRestPos, restN, geomN, triW, 0.52, rugaeNormStr), poleTriBlend)
                : bodyNormAnat;
            bodyN = normalize(mix(antrumSmoothN, bodyNormResolved, rugaeTexBlend));
        }
    }

    // Moody desaturated plum-sepia-rose inter-groove valleys (#381C20) vs supple rosy-flesh crowns!
    float relief = clamp(dynCrest * 0.72 + texHeight * 0.28, 0.0, 1.0);
    vec3 valleyTint = bodyAlbedo * vec3(0.56, 0.41, 0.45);
    vec3 crownTint  = bodyAlbedo * vec3(1.08, 1.03, 1.02);
    vec3 bodyColor  = mix(valleyTint, crownTint, smoothstep(0.08, 0.84, relief));

    // Soft dusky-rose fleshy Cardia transition below wavy Z-line (tiles 04/05 — NOT saturated crimson!)
    float cardiaGastricBand = smoothstep(0.0, 0.06, zSigned) * (1.0 - smoothstep(0.28, 0.98, zSigned));
    bodyColor = mix(bodyColor, bodyColor * vec3(0.95, 0.85, 0.86), cardiaGastricBand * 0.45);

    // 4) ZONE ANGLE / ANTRUM / PYLORUS: Silky Supple Rosy-Peach Flesh + Broad Muscular Contours (tiles 14-18!)
    float softBlush = (antrumW > 0.001) ? ((fbm2(vRestPos.xz * 1.45 + vRestPos.xy * 1.15) - 0.5) * 0.08) : 0.0;
    vec3 antrumColor = antrumBaseLin * (1.0 + softBlush) * swellTone;

    // Subtle organic muscular tension shading across irregular peristaltic pinching waves
    float antralWaveRegion = smoothstep(0.56, 0.68, axialS) * smoothstep(0.855, 0.77, axialS);
    vec3 periTroughTint = vec3(0.86, 0.76, 0.78);
    vec3 periCrestTint  = vec3(1.05, 1.01, 1.00);
    antrumColor *= mix(vec3(1.0), mix(periTroughTint, periCrestTint, periPinch), antralWaveRegion * 0.52);

    // Soft fleshy dusky plum-rose converging pleats ONLY when pyloric sphincter contracts closed (tile 18!)
    float closure = 1.0 - aperture;
    float rosetteGroove = clamp(closure * pylorusMask * (1.0 - rosetteFold), 0.0, 1.0);
    float flCrease = clamp(0.5 + 0.5 * sin(16.0 * theta + 0.35 * sin(3.0 * theta)), 0.0, 1.0);
    float fineLipCrease = flCrease * flCrease * flCrease * closure * smoothstep(0.26, 0.92, pylorusMask);
    float totalPylCrease = clamp(rosetteGroove * 0.88 + fineLipCrease * 0.26, 0.0, 1.0);
    antrumColor *= mix(vec3(1.0), vec3(0.60, 0.42, 0.45), totalPylCrease * 0.84);
    vec3 antrumN = normalize(antrumSmoothN + T_th * (cos(16.0 * theta) * closure * smoothstep(0.32, 0.92, pylorusMask) * 0.12));

    // 5) ZONE DUODENUM / SMALL INTESTINE (inside Pylorus): Pale Silky Rosy-Blush Crescentic Folds (tiles 19/20!)
    //    Keep exact integer U_REP = 3.0 on .x so theta = ±PI wraps with ZERO UV seam!
    vec2 duodUV = vec2(anatUV.x, anatUV.y * 0.95);
    vec2 dDuod_dx = vec2(dAnat_dx.x, dAnat_dx.y * 0.95);
    vec2 dDuod_dy = vec2(dAnat_dy.x, dAnat_dy.y * 0.95);
    float dH0 = 0.5;
    vec3 duodN = geomN;
    float crescentRelief = 0.5;
    vec3 duodColor = vec3(0.0);
    if (duodW > 0.001) {
        vec4 duodTapAnat = textureGrad(uDuodenumAlbedoTex, duodUV, dDuod_dx, dDuod_dy);
        vec4 duodTap = (poleTriBlend > 0.001)
            ? mix(duodTapAnat, sampleTriplanarRgba(uDuodenumAlbedoTex, vRestPos, triW, 0.65), poleTriBlend)
            : duodTapAnat;
        vec3 duodBaseLin = pow(max(duodTap.rgb, vec3(0.002)), vec3(2.2));

        // Smooth undulating fleshy crescentic cushion normal from duodenum_albedo.a (zero sandy gravel!)
        dH0 = duodTap.a;
        float dHU = textureGrad(uDuodenumAlbedoTex, duodUV + vec2(0.0080, 0.0), dDuod_dx, dDuod_dy).a;
        float dHV = textureGrad(uDuodenumAlbedoTex, duodUV + vec2(0.0, 0.0080), dDuod_dx, dDuod_dy).a;
        vec2 duodSlope = vec2(dH0 - dHU, dH0 - dHV) * 3.2 * (1.0 - poleTriBlend * 0.45);
        duodN = normalize(geomN + T_th * duodSlope.x + T_ax * duodSlope.y);

        // Overlapping pale silky rosy-blush crescentic folds receding into soft cool-rose depth!
        crescentRelief = clamp(dynCrest * 0.76 + dH0 * 0.24, 0.0, 1.0);
        vec3 duodCrevice = duodBaseLin * vec3(0.58, 0.46, 0.50);
        vec3 duodCrown   = duodBaseLin * vec3(1.08, 1.04, 1.04);
        duodColor        = mix(duodCrevice, duodCrown, smoothstep(0.12, 0.85, crescentRelief));
    }

    // 6) ZONE ESOPHAGUS (outside Cardia): Silky Translucent Blush-Rose Columns + Cushion Depth (tiles 02-06!)
    vec2 esophUV = vec2((theta / TWO_PI) * 2.0, vHistology.x * 1.9);
    vec2 dEsoph_dx = vec2(dTheta_dx * (2.0 / TWO_PI), dFdx(vHistology.x * 1.9));
    vec2 dEsoph_dy = vec2(dTheta_dy * (2.0 / TWO_PI), dFdy(vHistology.x * 1.9));
    float eH0 = 0.5;
    vec3 esophN = geomN;
    float esophRelief = 0.5;
    vec3 esophColor = vec3(0.0);
    if (esophMask > 0.001) {
        vec4 esophTap = textureGrad(uEsophagusAlbedoTex, esophUV, dEsoph_dx, dEsoph_dy);
        vec3 esophBaseLin = pow(max(esophTap.rgb, vec3(0.002)), vec3(2.2));

        // Sculpted longitudinal column & Cardia/LES cushion normal + 3D relief shading (high tonal contrast!)
        eH0 = esophTap.a;
        float eHU = textureGrad(uEsophagusAlbedoTex, esophUV + vec2(0.0055, 0.0), dEsoph_dx, dEsoph_dy).a;
        float eHV = textureGrad(uEsophagusAlbedoTex, esophUV + vec2(0.0, 0.0055), dEsoph_dx, dEsoph_dy).a;
        vec2 esophSlope = vec2(eH0 - eHU, eH0 - eHV) * 3.15;
        esophN = normalize(geomN + T_th * esophSlope.x + T_ax * esophSlope.y);

        esophRelief = clamp(dynCrest * 0.62 + eH0 * 0.38, 0.0, 1.0);
        vec3 esophCrevice = esophBaseLin * vec3(0.56, 0.42, 0.46);
        vec3 esophCrown   = esophBaseLin * vec3(1.10, 1.05, 1.05);
        esophColor        = mix(esophCrevice, esophCrown, smoothstep(0.10, 0.84, esophRelief));
        // Soft dusky plum-rose crease shading when fleshy Cardia/LES pleats converge
        esophColor *= mix(1.0, 0.72, lesSqueeze * (1.0 - dynCrest) * 0.78);
    }

    // Blend all 4 zones seamlessly across organic boundaries
    float gastricAntrumMix = clamp(antrumW, 0.0, 1.0);
    float gastricDuodMix   = clamp(duodW, 0.0, 1.0);

    vec3 mucosaAlbedo = mix(bodyColor, antrumColor, gastricAntrumMix);
    mucosaAlbedo = mix(mucosaAlbedo, duodColor, gastricDuodMix);
    mucosaAlbedo = mix(mucosaAlbedo, esophColor, esophMask);
    // Subtle natural muted dusky-rose SCJ blush right along the organic wavy Z-line (never neon red!)
    mucosaAlbedo = mix(mucosaAlbedo, mucosaAlbedo * vec3(0.95, 0.80, 0.82), zRim * 0.34);

    // Subtle blanching on tight peristaltic constriction crest
    float bodyPeriBlanch = periPinch * (1.0 - gastricAntrumMix) * (1.0 - gastricDuodMix) * (1.0 - esophMask);
    mucosaAlbedo = mix(mucosaAlbedo, mucosaAlbedo * vec3(1.05, 1.00, 1.00), bodyPeriBlanch * 0.14);

    vec3 N = normalize(mix(bodyN, antrumN, gastricAntrumMix));
    N = normalize(mix(N, duodN, gastricDuodMix));
    N = normalize(mix(N, esophN, esophMask));

    // Silky supple wet-mucus roughness across all 4 zones (smooth broad sheen + glossy liquid ribbons!)
    float antrumRough = mix(0.18, 0.31, aH0);
    float duodRough   = mix(0.19, 0.33, dH0);
    float esophRough  = mix(0.17, 0.29, eH0);
    float baseRough   = mix(texRough, antrumRough, gastricAntrumMix * 0.85);
    baseRough = mix(baseRough, duodRough, gastricDuodMix);
    baseRough = mix(baseRough, esophRough, esophMask);

    // =========================================================================
    // D) SUPRALINE WETTING, DIGESTIVE FLUID FILM COATING & LACY FROTH
    // =========================================================================
    float inPoolAnatomy = smoothstep(-0.02, 0.04, axialS)
                        * smoothstep(0.64, 0.50, axialS)
                        * smoothstep(0.6, 1.4, vHistology.x)
                        * (1.0 - gastricDuodMix);
    float hAboveFluid = vWorldPos.y - fluidLevelY;
    float wetBand = exp(-max(hAboveFluid, 0.0) * 7.2) * smoothstep(-0.08, 0.01, hAboveFluid) * inPoolAnatomy;
    float submergedFlag = smoothstep(0.015, -0.04, hAboveFluid) * inPoolAnatomy;

    float wetDarken = clamp(wetBand * 0.62 + submergedFlag * 0.40, 0.0, 0.74);
    mucosaAlbedo *= mix(1.0, 0.84, wetDarken);
    mucosaAlbedo = mix(mucosaAlbedo, mucosaAlbedo * mix(vec3(1.0), fluidTintLin * 1.15, 0.45), wetDarken * fluidTurb * 0.52);

    // Lacy white translucent saliva/mucus micro-foam clinging softly in wet grooved valleys (tiles 10/11/14!)
    float inCrevice = (1.0 - smoothstep(0.08, 0.46, relief)) * (0.25 + 0.75 * rugaeW);
    vec4 foamTap = texture(uFoamTex, vRestPos.xz * 1.50 + vec2(timeSec * 0.008, -timeSec * 0.006));
    float wallFrothPatch = smoothstep(0.56, 0.86, vnoise3(vRestPos * 3.6 + vec3(1.2, 0.4, 2.7))) * 0.26;
    float clingFoam = foamTap.a * clamp(inCrevice * wetBand * (0.45 + 0.55 * fluidLevel) + wallFrothPatch * wetBand * 0.62, 0.0, 0.88) * (1.0 - submergedFlag) * (1.0 - nearFundusPole * 0.85);

    // =========================================================================
    // E) MOODY DESATURATED VOLUMETRIC SSS + DEEP GROOVE AO + SILKY WET RIBBONS
    // =========================================================================
    float ndv = max(dot(N, V), 0.001);
    float rawNdl1 = dot(N, L1);
    float rawNdl2 = dot(N, L2);
    float ndl1 = max(rawNdl1, 0.0);
    float ndl2 = max(rawNdl2, 0.0);

    // Sculptural crevice AO: deep moody grooved valleys on Fundus/Body (0.26), Duodenum (0.38), & Esophagus columns (0.52)
    float bodyAo = mix(0.26, 1.0, smoothstep(0.05, 0.78, relief));
    float antrumAo = (1.0 - totalPylCrease * 0.58) * mix(0.92, 1.0, smoothstep(0.14, 0.86, aH0)) * (1.0 - (1.0 - periPinch) * 0.10 * antralWaveRegion);
    float duodAo = mix(0.38, 1.0, smoothstep(0.10, 0.82, crescentRelief));
    float esophAo = mix(0.52, 1.0, smoothstep(0.08, 0.82, esophRelief)) * (1.0 - lesSqueeze * (1.0 - dynCrest) * 0.38);

    float valleyAo = mix(bodyAo, antrumAo, gastricAntrumMix);
    valleyAo = mix(valleyAo, duodAo, gastricDuodMix);
    valleyAo = mix(valleyAo, esophAo, esophMask);

    // Refined desaturated peachy-rose volumetric SSS (translucent supple flesh, ZERO neon crimson!)
    vec3 wrapRGB = mix(vec3(0.46, 0.31, 0.29), vec3(0.44, 0.34, 0.33), esophMask * 0.7 + gastricDuodMix * 0.7);
    vec3 wrap1 = clamp((vec3(rawNdl1) + wrapRGB) / (vec3(1.0) + wrapRGB), 0.0, 1.0);
    vec3 wrap2 = clamp((vec3(rawNdl2) + wrapRGB) / (vec3(1.0) + wrapRGB), 0.0, 1.0);

    vec3 sssTint = mix(vec3(0.84, 0.46, 0.44), vec3(0.88, 0.56, 0.52), gastricAntrumMix * 0.55 + gastricDuodMix * 0.65 + esophMask * 0.75);
    float oneMinusNdv = max(0.0, 1.0 - ndv);
    float grazingRim = pow(oneMinusNdv, 2.5) * (0.26 + 0.74 * sssThick);
    float b1 = (rawNdl1 - 0.08) / 0.40;
    float b2 = (rawNdl2 - 0.08) / 0.40;
    float band1 = exp(-(b1 * b1));
    float band2 = exp(-(b2 * b2));
    vec3 sss1 = sssTint * (band1 * 0.11 + grazingRim * 0.13 * wrap1.r) * (0.48 + 0.52 * sssThick);
    vec3 sss2 = sssTint * (band2 * 0.08 + grazingRim * 0.10 * wrap2.r) * (0.48 + 0.52 * sssThick);

    vec3 diff1 = mucosaAlbedo * mix(vec3(ndl1), wrap1, 0.60) + sss1;
    vec3 diff2 = mucosaAlbedo * mix(vec3(ndl2), wrap2, 0.60) + sss2;

    // Silky Smooth Wet-Mucus Specular Ribbons with Curvature Specular Anti-Aliasing (ZERO zigzag ticks!)
    float wetFilmBoost = 0.94 + reverbWet * 0.20 + wetBand * 0.50;
    float roughBase = clamp(baseRough - wetBand * 0.06, 0.16, 0.38);

    // Screen-space normal curvature variance widens specular on sharp rugae ridges (eliminates zigzag aliasing!)
    vec3 dNdx = dFdx(N);
    vec3 dNdy = dFdy(N);
    float normalVar = clamp(max(dot(dNdx, dNdx), dot(dNdy, dNdy)), 0.0, 0.25);
    float specAaRough = sqrt(normalVar) * 0.38;
    float poleSpecCalm = 1.0 - nearFundusPole * 0.72;

    // Gentle low-frequency liquid mucus film swell keeps curved specular ribbons silky & continuous (tiles 01/15/19!)
    vec3 liquidFilmSwell = (vec3(
        vnoise3(vRestPos * 4.2 + vec3(timeSec * 0.04, 0.0, 0.0)),
        vnoise3(vRestPos * 4.2 + vec3(3.7, timeSec * 0.035, 1.9)),
        vnoise3(vRestPos * 4.2 + vec3(7.1, 1.5, -timeSec * 0.035))
    ) - 0.5) * 0.024 * (1.0 - nearFundusPole * 0.65);
    vec3 coatN = normalize(N + liquidFilmSwell);

    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);
    float cNdv = max(dot(coatN, V), 0.001);
    float cNdl1 = max(dot(coatN, L1), 0.0);
    float cNdl2 = max(dot(coatN, L2), 0.0);
    float cNdh1 = max(dot(coatN, H1), 0.0);
    float cNdh2 = max(dot(coatN, H2), 0.0);

    // Mucus film IOR ≈ 1.35 -> F0 ≈ 0.024
    float fresBase = 0.024 + (1.0 - 0.024) * pow(oneMinusNdv, 4.8);
    float fresCoat = 0.024 + (1.0 - 0.024) * pow(max(0.0, 1.0 - cNdv), 4.8);

    // Layer 1: Supple broad silky wet-flesh sheen (tiles 01 & 15)
    float closeCalm = mix(1.0, 0.66, gastricAntrumMix * smoothstep(1.20, 0.35, d1));
    float aaBroadRough = clamp(roughBase + specAaRough * 0.45, 0.16, 0.46);
    float broad1 = ggxSpec(ndh1, ndv, max(ndl1, 0.05), aaBroadRough) * fresBase * ndl1 * 0.25 * closeCalm;
    float broad2 = ggxSpec(ndh2, ndv, max(ndl2, 0.05), aaBroadRough) * fresBase * ndl2 * 0.20 * closeCalm;

    // Layer 2: Clean silky curved liquid specular ribbons hugging fold crests & muscular pillows (zero zigzag!)
    float coatRough = clamp(mix(0.095, 0.165, roughBase) - wetBand * 0.016 + specAaRough, 0.088, 0.28);
    float mucusPoolRibbon = smoothstep(0.26, 0.78, vnoise3(vRestPos * 3.8 + vec3(1.1, 2.7, timeSec * 0.025)));
    float coat1 = ggxSpec(cNdh1, cNdv, max(cNdl1, 0.04), coatRough) * (0.36 + 0.78 * fresCoat) * cNdl1 * 0.120 * poleSpecCalm;
    float coat2 = ggxSpec(cNdh2, cNdv, max(cNdl2, 0.04), coatRough) * (0.36 + 0.78 * fresCoat) * cNdl2 * 0.085 * poleSpecCalm;
    float ribbonAaDamp = 1.0 / (1.0 + normalVar * 28.0);
    float liquidRibbon = (pow(cNdh1, 76.0) * cNdl1 + pow(cNdh2, 76.0) * cNdl2 * 0.72)
                       * (0.45 + 0.75 * mucusPoolRibbon) * ribbonAaDamp * poleSpecCalm;

    vec3 spec1 = vec3(1.0, 0.96, 0.96) * broad1 + vec3(1.0, 0.985, 0.99) * min((coat1 + liquidRibbon * 0.42) * wetFilmBoost, 1.05);
    vec3 spec2 = vec3(1.0, 0.96, 0.96) * broad2 + vec3(1.0, 0.985, 0.99) * min(coat2 * wetFilmBoost, 0.64);

    // Moody desaturated plum-sepia-rose intracavity bounce (tile 01 / Fury mood — NEVER bloody red!)
    float bounceFalloff = 0.34 + 0.66 / (1.0 + 0.24 * d1 * d1);
    vec3 bounceTint = mix(vec3(0.092, 0.052, 0.058), vec3(0.090, 0.064, 0.072), gastricDuodMix + esophMask * 0.75);
    vec3 intracavityBounce = mucosaAlbedo * bounceTint * valleyAo * bounceFalloff;

    // Soft cool-rose beam illumination into open Duodenum (highlights overlapping pale rosy crescentic folds!)
    float duodDepthDecay = exp(-max(d1 - 0.95, 0.0) * 0.58);
    float duodOpenBeam = gastricDuodMix * smoothstep(0.08, 0.62, aperture) * duodDepthDecay;
    vec3 duodFill = mucosaAlbedo * vec3(0.24, 0.20, 0.21) * duodOpenBeam * valleyAo * (0.45 + 0.55 * ndv);

    vec3 color = intracavityBounce
               + duodFill
               + (diff1 * valleyAo + spec1) * ledTint * atten1
               + (diff2 * valleyAo + spec2) * ledTint * atten2;

    // Composite lacy translucent white saliva/mucus foam in wet crevices
    vec3 foamCol = pow(max(foamTap.rgb, vec3(0.02)), vec3(2.2)) * vec3(0.96, 0.97, 0.99) * (0.12 + 0.88 * (atten1 + atten2 * 0.5)) * ledTint;
    color = mix(color, foamCol, clamp(clingFoam * 0.70, 0.0, 0.66));

    // Moody desaturated plum-sepia cavity depth darkening in deep curved bends & receding intestine
    float farFade = smoothstep(2.10, 6.40, d1);
    vec3 deepCavityCol = mix(vec3(0.018, 0.009, 0.012), vec3(0.022, 0.013, 0.017), gastricDuodMix);
    color = mix(color, deepCavityCol, farFade * 0.76);

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
"""

    // =========================================================================
    // 3. INSTANCED 3D BOLUS / CHYME / LIQUID STREAM / CO2 BUBBLE VERTEX SHADER
    //    (PASS 1b: HARDWARE INSTANCING loc 0..5, VOLUME-PRESERVING SQUISH)
    // =========================================================================
    val BOLUS_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;    // unit sphere vertex (div 0)
layout(location = 1) in vec3 aNormal;      // unit sphere normal (div 0)
layout(location = 2) in vec4 aInstPosRad;  // x,y,z world pos, w=radius (div 1)
layout(location = 3) in vec4 aInstColor;   // r,g,b,a sRGB 0..1 (div 1)
layout(location = 4) in vec4 aInstParams;  // x=kindId(0..6), y=dissolve(0..1), z=squish(0..1), w=phase(rad) (div 1)
layout(location = 5) in vec4 aInstAxisS;   // xyz=flow tangent, w=axialS (div 1)

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vLocalPos;
out vec4 vColor;
out vec4 vParams; // x=kindId, y=dissolve, z=squish, w=phase

$SHARED_NOISE_GLSL

void main() {
    float timeSec  = uTimeAudio.x;
    float audioEnv = clamp(uTimeAudio.y, 0.0, 1.0);

    vec3  center   = aInstPosRad.xyz;
    float radius   = max(aInstPosRad.w, 0.002);
    float kindId   = aInstParams.x;
    float dissolve = clamp(aInstParams.y, 0.0, 1.0);
    float squish   = clamp(aInstParams.z, 0.0, 1.0);
    float phase    = aInstParams.w;

    vec3 p = normalize(aPosition);
    vec3 n = normalize(aNormal);

    vec3 fwd = (length(aInstAxisS.xyz) > 1e-4) ? normalize(aInstAxisS.xyz) : vec3(0.0, -1.0, 0.0);
    vec3 upRef = (abs(fwd.y) < 0.92) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 sideA = normalize(cross(upRef, fwd));
    vec3 sideB = normalize(cross(fwd, sideA));

    float lumpAmp = 0.0;
    float lumpFreq = 3.2;
    if (kindId > 1.5 && kindId < 2.5) {
        lumpAmp = mix(0.24, 0.07, dissolve);
        lumpFreq = 4.6;
    } else if (kindId > 2.5 && kindId < 3.5) {
        lumpAmp = mix(0.28, 0.09, dissolve);
        lumpFreq = 3.1;
    } else if (kindId > 3.5 && kindId < 4.5) {
        lumpAmp = 0.14 + 0.05 * audioEnv;
        lumpFreq = 2.4;
    } else if (kindId < 1.5 || (kindId > 4.5 && kindId < 5.5)) {
        lumpAmp = 0.08 + 0.04 * audioEnv;
        lumpFreq = 2.2;
    } else {
        lumpAmp = 0.045 + 0.025 * audioEnv;
        lumpFreq = 2.0;
    }

    vec3 seedOff = vec3(sin(phase) * 3.1, cos(phase * 1.37) * 3.1, sin(phase * 0.73) * 3.1);
    float wobbleT = timeSec * (kindId > 5.5 ? 6.5 : 2.6) + phase;
    float h0 = (vnoise3(p * lumpFreq + seedOff + vec3(0.0, wobbleT * 0.25, 0.0)) - 0.5) * 2.0
             + 0.35 * sin(p.x * 5.0 + wobbleT) * cos(p.y * 4.0 - wobbleT * 0.8);
    float eps = 0.08;
    float hx = (vnoise3((p + vec3(eps, 0.0, 0.0)) * lumpFreq + seedOff + vec3(0.0, wobbleT * 0.25, 0.0)) - 0.5) * 2.0;
    float hy = (vnoise3((p + vec3(0.0, eps, 0.0)) * lumpFreq + seedOff + vec3(0.0, wobbleT * 0.25, 0.0)) - 0.5) * 2.0;
    float hz = (vnoise3((p + vec3(0.0, 0.0, eps)) * lumpFreq + seedOff + vec3(0.0, wobbleT * 0.25, 0.0)) - 0.5) * 2.0;
    vec3 gradH = vec3(hx - h0, hy - h0, hz - h0) / eps;
    vec3 tangGrad = gradH - n * dot(gradH, n);

    float dispScale = 1.0 + clamp(h0 * lumpAmp, -0.30, 0.34);
    vec3 lumpyPos = p * dispScale;
    vec3 lumpyNorm = normalize(n - tangGrad * (lumpAmp * 0.55));

    float streamBoost = (kindId < 1.5 || (kindId > 4.5 && kindId < 5.5)) ? 0.45 : 0.0;
    float stretchAxis = (kindId > 5.5) ? (1.0 - 0.08 * sin(wobbleT)) : (1.0 + (squish * 0.95 + streamBoost) * (1.0 - dissolve * 0.15));
    float radialScale = 1.0 / sqrt(max(stretchAxis, 0.35));

    float cF = dot(lumpyPos, fwd);
    float cA = dot(lumpyPos, sideA);
    float cB = dot(lumpyPos, sideB);
    vec3 squishedLocal = fwd * (cF * stretchAxis) + sideA * (cA * radialScale) + sideB * (cB * radialScale);

    float nF = dot(lumpyNorm, fwd) / max(stretchAxis, 0.25);
    float nA = dot(lumpyNorm, sideA) / max(radialScale, 0.25);
    float nB = dot(lumpyNorm, sideB) / max(radialScale, 0.25);
    vec3 worldN = normalize(fwd * nF + sideA * nA + sideB * nB);

    vec3 worldPos = center + squishedLocal * radius;

    vWorldPos = worldPos;
    vWorldNormal = worldN;
    vLocalPos = p;
    vColor = aInstColor;
    vParams = aInstParams;

    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    // =========================================================================
    // 4. INSTANCED 3D BOLUS / CHYME / LIQUID STREAM / CO2 BUBBLE FRAGMENT SHADER
    //    (PASS 1b: NEAR-LENS DISCARD + WET MUCUS GLAZE + MATCHED MOODY LIGHTING)
    // =========================================================================
    val BOLUS_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vLocalPos;
in vec4 vColor;
in vec4 vParams; // x=kindId(0..6), y=dissolve(0..1), z=squish(0..1), w=phase(rad)

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone

layout(location = 0) out vec4 fragColor;

$SHARED_NOISE_GLSL

void main() {
    vec3 toCam = uCamPos - vWorldPos;
    float camDist = length(toCam);
    if (!gl_FrontFacing || camDist < 0.24) discard;

    float timeSec  = uTimeAudio.x;
    float kindId   = vParams.x;
    float dissolve = clamp(vParams.y, 0.0, 1.0);
    float phase    = vParams.w;

    vec3 N = normalize(vWorldNormal);
    vec3 V = toCam / max(camDist, 0.001);

    // Matched coaxial dual-LED moody clinical illumination (identical to MUCOSA_FRAG!)
    vec3 lightPos1 = uCamPos + uCamRight * 0.032 + uCamUp * 0.022 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.032 - uCamUp * 0.018 + uCamForward * 0.015;
    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);
    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    float nearFloor1 = 0.50 * exp(-d1 * d1 * 2.0);
    float nearFloor2 = 0.50 * exp(-d2 * d2 * 2.0);
    float atten1 = 1.54 / (0.82 + 0.34 * d1 + 0.76 * d1 * d1 + nearFloor1);
    float atten2 = 0.62 / (0.86 + 0.36 * d2 + 0.78 * d2 * d2 + nearFloor2);
    float attenTot = atten1 + atten2 * 0.55;
    vec3 ledTint = vec3(1.00, 0.985, 0.978);

    vec3 baseLin = pow(max(vColor.rgb, vec3(0.004)), vec3(2.2));
    float baseAlpha = clamp(vColor.a, 0.0, 1.0);

    vec3 pTex = vLocalPos * 5.2 + vec3(phase * 1.7, phase * 0.9, -phase * 1.3);
    float nGrain = vnoise3(pTex * 2.4);
    float nChunk = vnoise3(pTex * 1.15 + vec3(3.7, 1.9, 5.1));

    if (kindId > 1.5 && kindId < 4.5) {
        float detailStr = (kindId < 2.5) ? mix(0.28, 0.09, dissolve)
                        : ((kindId < 3.5) ? mix(0.34, 0.11, dissolve) : 0.12);
        vec3 nPert = (vec3(
            vnoise3(pTex * 3.1 + vec3(0.4, 0.0, 0.0)),
            vnoise3(pTex * 3.1 + vec3(0.0, 0.4, 0.0)),
            vnoise3(pTex * 3.1 + vec3(0.0, 0.0, 0.4))
        ) - 0.5) * detailStr;
        N = normalize(N + nPert);
    }

    float ndv = max(dot(N, V), 0.001);
    float oneMinusNdv = max(0.0, 1.0 - ndv);
    float fres = 0.03 + 0.97 * pow(oneMinusNdv, 4.2);

    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float rawNdl1 = dot(N, L1);
    float rawNdl2 = dot(N, L2);
    float ndl1 = max(rawNdl1, 0.0);
    float ndl2 = max(rawNdl2, 0.0);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);

    vec3 color = vec3(0.0);
    float outAlpha = baseAlpha;

    if (kindId > 5.5) {
        // 6) CO2_BUBBLE: Crystal-clear hollow glassy gas sphere with bright Fresnel shell + twin pinpoints
        vec3 rimGlow = mix(vec3(0.88, 0.94, 0.98), baseLin * 1.35, 0.35) * (0.25 + 0.95 * attenTot);
        float pin = (pow(ndh1, 220.0) * atten1 + pow(ndh2, 220.0) * atten2) * 1.85;
        color = rimGlow * (0.35 + 1.10 * fres) + ledTint * min(pin, 2.2);
        outAlpha = clamp(baseAlpha * (0.14 + 0.86 * pow(oneMinusNdv, 1.65) + min(pin * 0.45, 0.65)), 0.08, 0.92);
    } else if (kindId < 0.5 || (kindId > 4.5 && kindId < 5.5)) {
        // 0) WATER_STREAM & 5) ACID_DROPLET: Sparkling translucent wet liquid beads
        float wrap = clamp((rawNdl1 + 0.45) / 1.45, 0.0, 1.0);
        vec3 liquidCol = baseLin * (0.28 + 0.72 * wrap) * attenTot;
        vec3 cavityRim = vec3(0.55, 0.42, 0.44) * fres * 0.40 * attenTot;
        float spec = (pow(ndh1, 180.0) * atten1 + pow(ndh2, 180.0) * atten2) * 1.55;
        color = liquidCol + cavityRim + ledTint * min(spec, 1.85);
        outAlpha = clamp(baseAlpha * (0.42 + 0.52 * fres + min(spec * 0.30, 0.40)), 0.28, 0.92);
    } else if (kindId < 1.5) {
        // 1) COLA_FIZZ: Translucent dark caramel-amber fizzy cola glob with warm golden backlit glow
        float backGlow = pow(oneMinusNdv, 2.0) * 0.65 + 0.25;
        vec3 caramelCore = mix(baseLin * 0.45, vec3(0.58, 0.24, 0.05), backGlow);
        float fizzSpark = smoothstep(0.66, 0.92, vnoise3(pTex * 4.5 + vec3(0.0, timeSec * 1.8, 0.0)));
        float spec = (pow(ndh1, 160.0) * atten1 + pow(ndh2, 160.0) * atten2) * 1.45;
        color = caramelCore * (0.18 + 0.88 * attenTot)
              + vec3(0.92, 0.76, 0.54) * fizzSpark * 0.32 * attenTot
              + ledTint * min(spec, 1.75);
        outAlpha = clamp(baseAlpha * (0.68 + 0.30 * fres), 0.55, 0.96);
    } else {
        // 2) RICE_BOLUS, 3) MEAL_BOLUS, 4) CHYME_GLOB: Wet mucus-coated digesting food & creamy chyme
        vec3 foodAlbedo = baseLin;
        if (kindId < 2.5) {
            float grainBump = smoothstep(0.22, 0.82, nGrain);
            foodAlbedo *= mix(0.84, 1.12, grainBump);
            foodAlbedo = mix(foodAlbedo, vec3(0.74, 0.62, 0.48), dissolve * 0.52);
        } else if (kindId < 3.5) {
            float chunkVar = mix(0.72, 1.16, nChunk * 0.65 + nGrain * 0.35);
            foodAlbedo *= chunkVar;
            foodAlbedo = mix(foodAlbedo, vec3(0.58, 0.42, 0.28), dissolve * 0.56);
        } else {
            foodAlbedo *= mix(0.88, 1.10, nChunk);
        }

        float wrap1 = clamp((rawNdl1 + 0.52) / 1.52, 0.0, 1.0);
        float wrap2 = clamp((rawNdl2 + 0.52) / 1.52, 0.0, 1.0);
        vec3 cavityAmb = foodAlbedo * vec3(0.12, 0.082, 0.088) * (0.35 + 0.65 / (1.0 + 0.24 * d1 * d1));
        vec3 diff = foodAlbedo * (mix(ndl1, wrap1, 0.55) * atten1 + mix(ndl2, wrap2, 0.55) * atten2) * ledTint;

        float wetGlaze = (pow(ndh1, 140.0) * atten1 + pow(ndh2, 140.0) * atten2 * 0.80) * (0.45 + 0.85 * fres);
        float broadSheen = (pow(ndh1, 22.0) * atten1 + pow(ndh2, 22.0) * atten2) * fres * 0.26;
        vec3 rimBounce = vec3(0.36, 0.22, 0.24) * pow(oneMinusNdv, 2.5) * attenTot * 0.26;

        color = cavityAmb + diff + rimBounce + ledTint * min(wetGlaze + broadSheen, 1.30);
        outAlpha = clamp(baseAlpha * mix(1.0, 0.84, dissolve * 0.45), 0.45, 1.0);
    }

    // Match mucosa moody desaturated plum-sepia cavity depth fog
    float farFade = smoothstep(2.10, 6.40, d1);
    color = mix(color, vec3(0.018, 0.009, 0.012), farFade * 0.76);

    // Smooth near-lens fade prevents swallowed boluses from slicing the Cardia objective glass
    outAlpha *= smoothstep(0.24, 0.38, camDist);

    fragColor = vec4(max(color, vec3(0.0)), outAlpha);
}
"""

    // =========================================================================
    // 5. DYNAMIC GRAVITY-LOCKED DIGESTIVE FLUID VERTEX SHADER (PASS 2)
    //    (HORIZONTAL PLANE y = uFluidInfo.x + AUDIO SLOSH + EMPTYING FLOW RIPPLES)
    // =========================================================================
    val FLUID_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec4 aFluidPosUV; // x=worldX, y=0.0(flat), z=worldZ, w=shorelineHint(0..1)

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone
uniform vec4 uFluidFlow; // x=fluidCarbonation, y=fluidEmptyingFlow, z=fluidSloshTilt, w=audioBeatPulse

out vec3 vWorldPos;
out vec3 vWorldNormal;
out float vShoreHint;

void main() {
    float t           = uTimeAudio.x;
    float audioEnv    = clamp(uTimeAudio.y, 0.0, 1.0);
    float baseY       = uFluidInfo.x;
    float carbonation = clamp(uFluidFlow.x, 0.0, 1.0);
    float emptyFlow   = clamp(uFluidFlow.y, 0.0, 1.0);
    float sloshTilt   = clamp(uFluidFlow.z, -0.14, 0.14);
    float beatPulse   = clamp(uFluidFlow.w, 0.0, 1.0);

    vec2 p = aFluidPosUV.xz;

    float sloshOffset = clamp(p.x * sloshTilt * 0.22, -0.024, 0.024);

    float amp = 0.0024 + 0.0052 * audioEnv + 0.0034 * beatPulse + 0.0026 * carbonation;
    float flowAdvect = t * (2.15 + 3.60 * emptyFlow);
    float arg1 = p.x * 7.2 + p.y * 5.4 - flowAdvect;
    float arg2 = p.x * 11.4 - p.y * 8.6 - t * 2.75;
    vec2 radialP = p - vec2(0.0, -1.55);
    float radDist = max(length(radialP), 0.05);
    float arg3 = radDist * 13.5 - t * (2.45 + 1.80 * carbonation);

    float argFlow = p.y * 14.5 - t * (4.2 + 5.0 * emptyFlow) + sin(p.x * 3.5) * 0.5;
    float flowAmp = emptyFlow * 0.0042;

    float ripple = (sin(arg1) * 0.44 + cos(arg2) * 0.30 + sin(arg3) * 0.26) * amp
                 + sin(argFlow) * flowAmp;
    ripple = clamp(ripple, -0.014, 0.014);

    float drdx = (cos(arg1) * 7.2 * 0.44 - sin(arg2) * 11.4 * 0.30 + cos(arg3) * 13.5 * (radialP.x / radDist) * 0.26) * amp
               + sloshTilt * 0.22;
    float drdz = (cos(arg1) * 5.4 * 0.44 + sin(arg2) * 8.6 * 0.30 + cos(arg3) * 13.5 * (radialP.y / radDist) * 0.26) * amp
               + cos(argFlow) * 14.5 * flowAmp;

    vec3 worldPos = vec3(p.x, baseY + sloshOffset + ripple, p.y);
    vec3 worldN = normalize(vec3(-drdx, 1.0, -drdz));

    vWorldPos = worldPos;
    vWorldNormal = worldN;
    vShoreHint = clamp(aFluidPosUV.w, 0.0, 1.0);

    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    // =========================================================================
    // 6. DYNAMIC DIGESTIVE FLUID FRAGMENT SHADER (PASS 2)
    //    (CLEAR MUCUS/WATER <-> FIZZY AMBER COLA <-> CREAMY CHYME + MOODY REFLECTION)
    // =========================================================================
    val FLUID_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in float vShoreHint;

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec2 uViewportSize;
uniform vec2 uNearFar;   // x=near(0.05), y=far(18.0)
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone
uniform vec4 uFluidChem; // x=fluidTintR, y=fluidTintG, z=fluidTintB, w=fluidTurbidity
uniform vec4 uFluidFlow; // x=fluidCarbonation, y=fluidEmptyingFlow, z=fluidSloshTilt, w=audioBeatPulse
uniform float uBubbleActivity;

uniform sampler2D uFoamTex;       // Unit 4: Translucent white saliva + dense CO2 fizz foam RGBA
uniform sampler2D uSceneColorTex; // Unit 5: Pre-fluid mucosa + bolus color snapshot
uniform sampler2D uSceneDepthTex; // Unit 6: Pre-fluid mucosa + bolus depth buffer

layout(location = 0) out vec4 fragColor;

$SHARED_NOISE_GLSL

float linearizeDepth(float depth01) {
    float zNdc = depth01 * 2.0 - 1.0;
    float zn = uNearFar.x;
    float zf = uNearFar.y;
    return (2.0 * zn * zf) / max(zf + zn - zNdc * (zf - zn), 0.0001);
}

vec3 microBubbleField(vec2 xz, float scale, float time, float densityBias) {
    vec2 g = xz * scale;
    vec2 cell = floor(g);
    vec2 f = g - cell;
    float rim = 0.0;
    vec2 slope = vec2(0.0);
    float thresh = mix(0.46, 0.14, clamp(densityBias, 0.0, 1.0));

    for (int oz = -1; oz <= 1; oz++) {
        for (int ox = -1; ox <= 1; ox++) {
            vec2 c = cell + vec2(float(ox), float(oz));
            float h1 = hash21(c);
            float h2 = hash21(c + vec2(17.3, 31.7));
            float h3 = hash21(c + vec2(53.1, 11.9));
            if (h3 > thresh) {
                vec2 center = vec2(float(ox), float(oz))
                            + vec2(0.18 + 0.64 * h1, 0.18 + 0.64 * h2)
                            + vec2(sin(time * 0.65 + h2 * TWO_PI), cos(time * 0.58 + h1 * TWO_PI)) * 0.045;
                vec2 d = f - center;
                float rad = 0.09 + 0.21 * pow(h3, 1.6);
                float dist = length(d);
                if (dist < rad) {
                    float rNorm = dist / max(rad, 0.001);
                    float dome = sqrt(max(0.0, 1.0 - rNorm * rNorm));
                    float rDiff = (rNorm - 0.84) / 0.14;
                    float ring = exp(-(rDiff * rDiff));
                    if (ring > rim) {
                        rim = ring;
                        slope = (d / max(rad * max(dome, 0.30), 0.001)) * 0.48;
                    }
                }
            }
        }
    }
    return vec3(rim, slope.x, slope.y);
}

void main() {
    float timeSec     = uTimeAudio.x;
    float audioEnv    = clamp(uTimeAudio.y, 0.0, 1.0);
    float turbidity   = clamp(uFluidChem.w, 0.04, 0.92);
    float carbonation = clamp(uFluidFlow.x, 0.0, 1.0);
    float emptyFlow   = clamp(uFluidFlow.y, 0.0, 1.0);
    float beatPulse   = clamp(uFluidFlow.w, 0.0, 1.0);

    vec3 chemTintLin = pow(max(uFluidChem.rgb, vec3(0.006)), vec3(2.2));
    float chemLuma = dot(uFluidChem.rgb, vec3(0.299, 0.587, 0.114));
    float colaFactor = clamp(carbonation * 0.85 + smoothstep(0.62, 0.30, chemLuma) * 0.65, 0.0, 1.0);

    vec2 screenUV = clamp(gl_FragCoord.xy / max(uViewportSize, vec2(1.0)), vec2(0.001), vec2(0.999));
    float sceneDepthRaw = texture(uSceneDepthTex, screenUV).r;
    float zMucosa = linearizeDepth(sceneDepthRaw);
    float zFluid  = linearizeDepth(gl_FragCoord.z);

    float subDepth = zMucosa - zFluid;
    if (subDepth <= 0.0004) discard;

    float edgeFeather = smoothstep(0.0, 0.042, subDepth);

    vec2 flowDrift = vec2(0.0, -timeSec * (0.045 + 0.26 * emptyFlow));
    vec2 xzFlow = vWorldPos.xz + flowDrift;
    vec2 flowWarp = vec2(
        vnoise2(xzFlow * 2.8 + vec2(timeSec * 0.10, 0.0)) - 0.5,
        vnoise2(xzFlow * 2.8 + vec2(4.1, -timeSec * 0.09)) - 0.5
    ) * (0.09 + 0.08 * emptyFlow + 0.06 * carbonation);

    float capAmp = 0.048 + 0.052 * audioEnv + 0.040 * beatPulse + 0.055 * carbonation;
    float capWaveX = (vnoise2(xzFlow * 13.5 + vec2(timeSec * 0.65, -timeSec * 0.45)) - 0.5) * capAmp;
    float capWaveZ = (vnoise2(xzFlow * 13.5 + vec2(-timeSec * 0.52, timeSec * 0.60) + vec2(5.2, 3.1)) - 0.5) * capAmp;

    float shoreMeniscus = clamp(exp(-subDepth * 7.0) * 0.96 + vShoreHint * 0.28, 0.0, 1.0);
    float bubTime = timeSec * (1.0 + 1.8 * carbonation);
    vec3 microBub = microBubbleField(xzFlow + flowWarp * 0.30, mix(11.5, 16.5, carbonation), bubTime, carbonation);

    float bubNormW = clamp(shoreMeniscus * 0.42 + carbonation * 0.65, 0.0, 0.85);
    vec3 N = normalize(vWorldNormal + vec3(capWaveX - microBub.y * bubNormW, 0.0, capWaveZ - microBub.z * bubNormW));

    vec2 refractOff = N.xz * clamp(subDepth * 0.036 + 0.003, 0.0015, 0.022) * edgeFeather;
    vec2 refractUV = clamp(screenUV + refractOff, vec2(0.002), vec2(0.998));
    float refractDepth = linearizeDepth(texture(uSceneDepthTex, refractUV).r);
    vec2 safeUV = (refractDepth >= zFluid) ? refractUV : screenUV;
    vec3 refractedScene = texture(uSceneColorTex, safeUV).rgb;

    // Matched coaxial dual-LED moody clinical lighting (identical to MUCOSA_FRAG!)
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.032 + uCamUp * 0.022 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.032 - uCamUp * 0.018 + uCamForward * 0.015;

    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);
    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    float nearFloor1 = 0.50 * exp(-d1 * d1 * 2.0);
    float nearFloor2 = 0.50 * exp(-d2 * d2 * 2.0);
    float atten1 = 1.54 / (0.82 + 0.34 * d1 + 0.76 * d1 * d1 + nearFloor1);
    float atten2 = 0.62 / (0.86 + 0.36 * d2 + 0.78 * d2 * d2 + nearFloor2);
    float attenTotal = atten1 + atten2 * 0.55;
    vec3 ledTint = vec3(1.00, 0.985, 0.978);

    // Dynamic Beer-Lambert absorption & digestive suspension scattering
    vec3 invTintAbs = max(vec3(1.0) - chemTintLin, vec3(0.06));
    vec3 baseClearAbs = vec3(0.32, 0.28, 0.25);
    vec3 colaAbs = vec3(0.95, 2.55, 5.20);
    vec3 beerAbs = mix(baseClearAbs + invTintAbs * (1.85 * turbidity), colaAbs, colaFactor * 0.85);
    vec3 transmittance = exp(-beerAbs * subDepth * (1.10 + 1.45 * turbidity));

    float swirlPattern = fbm2(xzFlow * 3.4 + flowWarp * 2.2 + vec2(0.0, -timeSec * 0.14));
    vec3 suspCol = mix(vec3(0.72, 0.74, 0.78), chemTintLin * mix(0.86, 1.18, swirlPattern), smoothstep(0.06, 0.35, turbidity + colaFactor * 0.5));
    float scatterGain = mix(0.18, 0.76, turbidity) * mix(1.0, 0.46, colaFactor);
    vec3 scatterLit = suspCol * (0.08 + 0.92 * attenTotal) * ledTint * scatterGain;
    float opacityFrac = clamp(1.0 - dot(transmittance, vec3(0.30, 0.45, 0.25)), 0.0, 0.94);

    vec3 fluidCol = refractedScene * transmittance + scatterLit * opacityFrac;
    fluidCol += vec3(0.52, 0.20, 0.04) * colaFactor * exp(-subDepth * 3.5) * edgeFeather * attenTotal * 0.40;

    // Moody desaturated rosy-plum Fresnel reflection matching surrounding dome
    float ndv = max(dot(N, V), 0.001);
    float fresnel = 0.022 + (1.0 - 0.022) * pow(max(0.0, 1.0 - ndv), 4.6);
    vec3 cavityRefl = vec3(0.36, 0.22, 0.24) * (0.14 + 0.68 * attenTotal);
    fluidCol = mix(fluidCol, cavityRefl, clamp(fresnel * 0.56 * edgeFeather, 0.0, 0.50));

    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);

    float mDiff = (subDepth - 0.018) / 0.020;
    float meniscusRim = exp(-(mDiff * mDiff));
    float meniscusHighlight = meniscusRim * (0.24 + 0.55 * fresnel + 0.42 * pow(ndh1, 22.0)) * attenTotal;
    fluidCol += vec3(0.97, 0.98, 1.00) * min(meniscusHighlight, 0.78);

    // Saliva/mucus meniscus foam + carbonated cola CO2 froth + emptying flow streaks
    vec2 foamUVa = xzFlow * 1.25 + flowWarp + vec2(timeSec * 0.014, -timeSec * 0.011);
    vec2 foamUVb = xzFlow * 2.10 - flowWarp * 0.75 + vec2(-timeSec * 0.011, timeSec * 0.013);
    vec4 fTapA = texture(uFoamTex, foamUVa);
    vec4 fTapB = texture(uFoamTex, foamUVb);
    float texFoamAlpha = clamp(max(fTapA.a * 0.85, fTapB.a * 0.70) + fTapA.a * fTapB.a * 0.28, 0.0, 1.0);
    vec3 texFoamCol = pow(max(mix(fTapA.rgb, fTapB.rgb, 0.45), vec3(0.02)), vec3(2.2));

    float bubAct = clamp(0.48 + 0.55 * uBubbleActivity + 0.65 * carbonation, 0.35, 1.55);
    float openRaft = smoothstep(0.54, 0.86, fbm2(xzFlow * 2.6 + vec2(-timeSec * 0.05, timeSec * 0.06)));
    float fizzCoverage = carbonation * (0.58 + 0.42 * fbm2(xzFlow * 4.8 + vec2(0.0, timeSec * 0.45)));
    float flowStreak = emptyFlow * smoothstep(0.45, 0.82, vnoise2(vec2(vWorldPos.x * 7.5, vWorldPos.z * 2.2 - timeSec * 1.6))) * 0.38;
    float clusterMask = clamp(shoreMeniscus * 0.90 + openRaft * (0.18 + 0.32 * turbidity) + fizzCoverage + flowStreak, 0.0, 1.0) * bubAct;
    float bubblePattern = max(texFoamAlpha, microBub.x * (0.72 + 0.35 * carbonation));
    float foamWeight = clamp(clusterMask * bubblePattern * smoothstep(0.0, 0.014, subDepth), 0.0, mix(0.72, 0.92, carbonation));

    vec3 foamBaseTint = mix(vec3(0.94, 0.95, 0.97), vec3(0.86, 0.70, 0.52), colaFactor * 0.65);
    vec3 pearlFoam = mix(foamBaseTint, texFoamCol * foamBaseTint, 0.55) * (0.14 + 0.86 * attenTotal) * ledTint;
    fluidCol = mix(fluidCol, pearlFoam, foamWeight);
    fluidCol += vec3(0.99, 0.99, 1.00) * microBub.x * clusterMask * pow(ndh1, 52.0) * attenTotal * (0.52 + 0.65 * carbonation);

    // Crisp silky liquid specular reflections
    float specPin = (pow(ndh1, 210.0) * atten1 + pow(ndh2, 210.0) * atten2 * 0.92) * 1.22;
    float specBroad = (pow(ndh1, 28.0) * atten1 + pow(ndh2, 28.0) * atten2 * 0.80) * (0.07 + 0.24 * fresnel);
    fluidCol += ledTint * min(specPin + specBroad, 1.50) * edgeFeather;

    // Matched moody plum-sepia cavity depth fog
    float farFade = smoothstep(2.10, 6.40, d1);
    fluidCol = mix(fluidCol, vec3(0.018, 0.009, 0.012), farFade * 0.74);

    float finalAlpha = clamp(max(edgeFeather, max(meniscusRim * 0.74, foamWeight * 0.94)), 0.0, 1.0);
    fragColor = vec4(max(fluidCol, vec3(0.0)), finalAlpha);
}
"""

    // =========================================================================
    // 7. FULLSCREEN TRIANGLE VERTEX SHADER FOR POST-PROCESSING PIPELINE
    // =========================================================================
    val POST_VERT = """#version 300 es
precision highp float;

out vec2 vUV;

void main() {
    float x = float((gl_VertexID & 1) << 2) - 1.0;
    float y = float((gl_VertexID & 2) << 1) - 1.0;
    vUV = vec2(x, y) * 0.5 + 0.5;
    gl_Position = vec4(x, y, 0.0, 1.0);
}
"""

    // =========================================================================
    // 8. QUARTER-RES GENTLE BIOLOGICAL SPECULAR BLOOM EXTRACTOR
    // =========================================================================
    val BLOOM_EXTRACT_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;
uniform sampler2D uSceneTex;
uniform vec2 uTexelSize;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 c = 0.25 * (
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5,  0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5,  0.5)).rgb
    );
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    // Smooth silky specular knee isolates glossy liquid ribbons & wet meniscus glints
    float threshold = 0.82;
    float knee = 0.34;
    float soft = clamp(luma - threshold + knee, 0.0, 2.0 * knee);
    soft = (soft * soft) / (4.0 * knee + 1e-5);
    float contrib = max(soft, luma - threshold) / max(luma, 1e-4);
    fragColor = vec4(c * contrib, 1.0);
}
"""

    // =========================================================================
    // 9. QUARTER-RES SEPARABLE GAUSSIAN BLOOM BLUR
    // =========================================================================
    val BLOOM_BLUR_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;
uniform sampler2D uInputTex;
uniform vec2 uDirection;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 sum = texture(uInputTex, vUV).rgb * 0.227027;
    sum += (texture(uInputTex, vUV + uDirection * 1.384615).rgb +
            texture(uInputTex, vUV - uDirection * 1.384615).rgb) * 0.316216;
    sum += (texture(uInputTex, vUV + uDirection * 3.230769).rgb +
            texture(uInputTex, vUV - uDirection * 3.230769).rgb) * 0.070270;
    sum += (texture(uInputTex, vUV + uDirection * 5.153846).rgb +
            texture(uInputTex, vUV - uDirection * 5.153846).rgb) * 0.008600;
    fragColor = vec4(sum, 1.0);
}
"""

    // =========================================================================
    // 10. SQUARE 1:1 CLINICAL ENDOSCOPIC LENS COMPOSITE POST-PROCESSING SHADER
    //     (ROUNDED-OCTAGON MASK + HUE-PRESERVING DESATURATED FILMIC TONE CURVE)
    // =========================================================================
    val LENS_COMPOSITE_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;

uniform sampler2D uSceneTex;
uniform sampler2D uBloomTex;
uniform vec2 uViewportSize;
uniform vec4 uLensParams; // x=timeSec, y=fluidLevel, z=shakeX, w=shakeY

layout(location = 0) out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Hue-preserving moody desaturated filmic curve (preserves natural HSV S=22%-38% rosy-flesh, ZERO red inflation!)
vec3 clinicalFilmic(vec3 x) {
    vec3 y = max(x, vec3(0.0));
    // Gentle shadow toe preserves moody desaturated plum-sepia grooves without crushing midtones
    vec3 toe = (y * y) / (y + 0.015);
    y = mix(y, toe, 0.22);
    float luma = dot(y, vec3(0.2126, 0.7152, 0.0722));
    float mappedLuma = (luma * (1.0 + luma * 0.20)) / (1.0 + luma * 1.14);
    vec3 huePreserved = y * (mappedLuma / max(luma, 1e-4));
    vec3 perChan = (y * (2.25 * y + 0.04)) / (y * (2.15 * y + 0.62) + 0.12);
    // Keep hue-preserving luminance curve dominant so warm rose never oversaturates into brick-red!
    return clamp(mix(huePreserved, perChan, 0.22), 0.0, 1.0);
}

void main() {
    float timeSec = uLensParams.x;

    vec2 vp = max(uViewportSize, vec2(1.0));
    float minDim = min(vp.x, vp.y);
    vec2 pOpt = (gl_FragCoord.xy - 0.5 * vp) / (0.5 * minDim);
    vec2 ap = abs(pOpt);

    // 1) Clinical Rounded-Octagon (Beveled Square) Endoscopic Fiber-Optic Mask
    float dBox = max(ap.x, ap.y) - 0.955;
    float dDiag = (ap.x + ap.y) * 0.70710678 - 1.148;
    float cornerRound = 0.058;
    float h = max(cornerRound - abs(dBox - dDiag), 0.0) / cornerRound;
    float octSdf = max(dBox, dDiag) + h * h * cornerRound * 0.25;
    float octMask = 1.0 - smoothstep(-0.014, 0.018, octSdf);

    if (octMask <= 0.0005) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    // 2) Subtle Isotropic Wide-Angle Endoscope Barrel Distortion
    float r2 = dot(pOpt, pOpt);
    float distort = 1.0 + 0.068 * r2 + 0.015 * r2 * r2;
    vec2 pDist = pOpt * distort * 0.925;
    vec2 uvDist = (pDist * (0.5 * minDim) + 0.5 * vp) / vp;

    float uvBound = smoothstep(0.0, 0.015, uvDist.x) * smoothstep(1.0, 0.985, uvDist.x)
                  * smoothstep(0.0, 0.015, uvDist.y) * smoothstep(1.0, 0.985, uvDist.y);

    vec2 caShift = pOpt * (0.0012 * r2);
    vec3 sceneCol;
    sceneCol.r = texture(uSceneTex, clamp(uvDist + caShift, vec2(0.001), vec2(0.999))).r;
    sceneCol.g = texture(uSceneTex, clamp(uvDist,           vec2(0.001), vec2(0.999))).g;
    sceneCol.b = texture(uSceneTex, clamp(uvDist - caShift, vec2(0.001), vec2(0.999))).b;

    // 3) Soft silky wet specular bloom halation
    vec3 bloomCol = texture(uBloomTex, clamp(uvDist, vec2(0.002), vec2(0.998))).rgb;
    vec3 col = sceneCol + bloomCol * 0.24;

    // 4) Moody endoscopic peripheral vignette & soft fiber-optic bezel falloff
    float vig = 1.0 - smoothstep(0.54, 1.24, length(pOpt)) * 0.38;
    float bezelFeather = smoothstep(0.018, -0.055, octSdf);
    col *= vig * mix(0.68, 1.0, bezelFeather) * uvBound;

    // 5) Desaturated hue-preserving filmic tone mapping + sRGB encoding + micro-dither
    vec3 mapped = clinicalFilmic(col * 1.08);
    vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
    float dither = (hash12(gl_FragCoord.xy + fract(timeSec) * 17.0) - 0.5) / 255.0;
    vec3 finalRgb = clamp(srgb + dither, 0.0, 1.0) * octMask;

    fragColor = vec4(finalRgb, 1.0);
}
"""
}
