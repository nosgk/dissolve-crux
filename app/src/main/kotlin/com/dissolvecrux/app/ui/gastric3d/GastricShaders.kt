package com.dissolvecrux.app.ui.gastric3d

/**
 * Medically faithful OpenGL ES 3.00 (`#version 300 es`) shader suite for living white-light
 * upper GI endoscopy (EGD) inside an asymmetric 3D J-shaped gastric cavity:
 *
 * 1. `MUCOSA_VERT` + `MUCOSA_FRAG`:
 *    - Consumes the true asymmetric 3D J-stomach manifold (`aPosition`, `aNormal`, `aTangent`,
 *      `aInwardAndUV`, `aAnatomy`, `aHistology`) plus optional retroflexed endoscope shaft
 *      (`aHistology.w > 0.5`).
 *    - Audio-reactive tortuous parallel/Y-branching rugae undulation strictly gated by
 *      `rugaeWeight` (peaking along Greater Curvature & Fundus, tapering cleanly to 0.0 in
 *      Lesser Curvature Magenstrasse, Angular Incisura arch, and smooth Antrum).
 *    - Smooth concentric antral annular peristalsis + complete pyloric sphincter contraction
 *      from wide-open circular ring (`pylorusAperture = 1.0`, exposing illuminated velvety
 *      Duodenal Bulb) to fully sealed stellate rosette (`pylorusAperture = 0.0`, `r ≈ 0.008`).
 *    - Analytical tangent-frame normal recomputation + seam-free `textureGrad` anatomical UV
 *      & Triplanar polar cap blending across 4 distinct histological zones + sharp serrated
 *      flame-tongue Z-line (Squamocolumnar Junction).
 *    - White-light clinical color balance (healthy salmon-pink Body/Fundus with subtle RAC &
 *      honeycomb capillaries, smooth pale peach-orange Antrum/Angle, pale pearl-pink squamous
 *      Esophagus with palisade vessels, paler warm cream-pink velvety villous Duodenal Bulb),
 *      chromatic wrap Subsurface Scattering (SSS), dual-LED coaxial inverse-square lighting,
 *      rosy intracavity bounce, and restrained moist-mucosa specular (zero plastic slabs).
 *
 * 2. `FLUID_VERT` + `FLUID_FRAG`:
 *    - Strictly horizontal gravity-locked (`y = uFluidInfo.x`) clear healthy fasting mucus lake
 *      with subtle audio-reactive capillary surface ripples (`|ripple| <= 0.011`).
 *    - Clear nearly colorless / faint opalescent Beer-Lambert transmittance with screen-space
 *      refraction of submerged rugae, Fresnel intracavity reflection, luminous wet capillary
 *      meniscus shoreline rim, and delicate translucent white micro-foam bubbles clustered softly
 *      along the gastric wall intersection.
 *
 * 3. `POST_VERT` + `BLOOM_EXTRACT_FRAG` + `BLOOM_BLUR_FRAG` + `LENS_COMPOSITE_FRAG`:
 *    - Quarter-res gentle biological specular bloom (smooth high-threshold knee, low mix).
 *    - Square 1:1 clinical rounded-octagon (beveled square) endoscopic optical mask with subtle
 *      isotropic wide-angle barrel distortion and hue-preserving filmic tone mapping.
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
    // 1. MUCOSA & RETROFLEXED SCOPE VERTEX SHADER
    //    (AUDIO-REACTIVE RUGAE + ANTRAL PERISTALSIS + COMPLETE PYLORIC CLOSURE)
    // =========================================================================
    val MUCOSA_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aTangent;      // xyz = unit axial tangent (+s), w = localRadius
layout(location = 3) in vec4 aInwardAndUV;  // xyz = unit radial vector toward centerline C(s), w = theta [0, 2pi)
layout(location = 4) in vec4 aAnatomy;      // x=axialS, y=rugaeWeight, z=rugaeCrest, w=pylorusMask
layout(location = 5) in vec4 aHistology;    // x=zLineCoord, y=antrumWeight, z=duodenumWeight, w=scopeFlag

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uMotility;  // x=pylorusAperture(0..1), y=clench, z=waveFreq, w=reverbWet
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone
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
out vec2 vDynamics;  // x=sssThickness(0..1), y=pylorusRosetteCrest(0..1)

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
        vDynamics = vec2(0.0, 0.0);
        gl_Position = uViewProj * vec4(aPosition, 1.0);
        return;
    }

    float timeSec   = uTimeAudio.x;
    float audioEnv  = clamp(uTimeAudio.y, 0.0, 1.0);
    float rugaeAmp  = clamp(uTimeAudio.z, 0.0, 1.0);
    float periPhase = uTimeAudio.w;

    float aperture  = clamp(uMotility.x, 0.0, 1.0); // 0=closed stellate rosette .. 1=wide open
    float clench    = clamp(uMotility.y, 0.0, 1.0);
    float closure   = 1.0 - aperture;

    float axialS      = aAnatomy.x;
    float localR      = max(aTangent.w, 0.025);
    float poleSmooth  = smoothstep(0.03, 0.11, localR);
    float rugaeW      = clamp(aAnatomy.y, 0.0, 1.0) * poleSmooth;
    float baseCrest   = clamp(aAnatomy.z, 0.0, 1.0);
    float pylorusMask = clamp(aAnatomy.w, 0.0, 1.0);
    float antrumW     = clamp(aHistology.y, 0.0, 1.0);

    vec3 inwardDir = (length(aInwardAndUV.xyz) > 1e-4) ? normalize(aInwardAndUV.xyz) : N0;

    // Approximate centerline arc-length scale (world units per unit axialS along J-stomach)
    const float AXIAL_ARC_SCALE = 8.2;

    // -------------------------------------------------------------------------
    // 1) AUDIO-REACTIVE TORTUOUS PARALLEL / Y-BRANCHING RUGAE UNDULATION
    //    Strictly gated by rugaeW -> 0.0 in Lesser Curvature, Angle, Antrum,
    //    Pylorus, Duodenum, and Esophagus!
    // -------------------------------------------------------------------------
    float rugaeDisp = 0.0;
    float dRugaeDs = 0.0;
    float dRugaeDt = 0.0;
    float rugaeCrestBoost = 0.0;

    if (rugaeW > 0.002) {
        // Organic slow longitudinal peristaltic heave synchronized with audio envelope
        float travelArg = axialS * 14.5 - periPhase * 0.82 + 0.55 * sT;
        float travelWave = sin(travelArg);
        float dTravelDs = 14.5 * cos(travelArg);
        float dTravelDt = 0.55 * cT * cos(travelArg);

        // Primary heaving rides directly on the baked Greater Curvature & Fundus rugae crests
        float crestSigned = baseCrest - 0.36; // negative in troughs, positive on fold crowns
        float heaveAmp = (0.042 + 0.115 * rugaeAmp + 0.042 * audioEnv) * min(localR, 1.15);
        float primaryHeave = rugaeW * crestSigned * heaveAmp * (0.64 + 0.36 * travelWave);

        // Subtle tortuous parallel & Y-branching secondary fold breathing (strictly 2pi-periodic!)
        float slowBreath = timeSec * 0.12;
        float meander = 0.28 * sin(axialS * 17.0 + 0.45 * cT + slowBreath)
                      + 0.14 * cos(axialS * 29.0 - 0.35 * sT - slowBreath * 0.7);
        float dMeanderDs = 0.28 * 17.0 * cos(axialS * 17.0 + 0.45 * cT + slowBreath)
                         - 0.14 * 29.0 * sin(axialS * 29.0 - 0.35 * sT - slowBreath * 0.7);
        float branchMix = 0.5 + 0.5 * sin(axialS * 13.5 + 1.2 * cT);
        float phA = 8.0 * theta + meander;
        float phB = 12.0 * theta - meander * 0.72;
        float foldA = 0.5 + 0.5 * cos(phA);
        float foldB = 0.5 + 0.5 * cos(phB);
        float branchFold = mix(foldA, foldB, branchMix * 0.45);
        float dBranchDt = mix(-4.0 * sin(phA), -6.0 * sin(phB), branchMix * 0.45);
        float dBranchDs = mix(-0.5 * sin(phA) * dMeanderDs, 0.36 * sin(phB) * dMeanderDs, branchMix * 0.45);

        float secAmp = (0.012 + 0.024 * rugaeAmp) * localR * rugaeW;
        float secondaryWave = (branchFold - 0.45) * secAmp;

        // Subtle VTF height-map longitudinal rugae micro-relief (V = longitudinal axis)
        vec2 hUV = vec2((theta / TWO_PI) * 3.0, axialS * 5.5);
        float h0 = textureLod(uHeightTex, hUV, 1.0).r;
        float hU = textureLod(uHeightTex, hUV + vec2(0.012, 0.0), 1.0).r;
        float hV = textureLod(uHeightTex, hUV + vec2(0.0, 0.012), 1.0).r;
        float texAmp = (0.018 + 0.022 * rugaeAmp) * min(localR, 1.15) * rugaeW;
        float texDisp = (h0 - 0.5) * texAmp;

        rugaeDisp = primaryHeave + secondaryWave + texDisp;
        dRugaeDs = rugaeW * crestSigned * heaveAmp * 0.36 * dTravelDs
                 + dBranchDs * secAmp
                 + ((hV - h0) / 0.012) * 5.5 * texAmp;
        dRugaeDt = rugaeW * crestSigned * heaveAmp * 0.36 * dTravelDt
                 + dBranchDt * secAmp
                 + ((hU - h0) / 0.012) * (3.0 / TWO_PI) * texAmp;

        rugaeCrestBoost = rugaeW * clamp((rugaeAmp * 0.18 + audioEnv * 0.10) * (0.5 + 0.5 * travelWave) + (branchFold - 0.45) * 0.16, -0.10, 0.25);
    }

    // -------------------------------------------------------------------------
    // 2) SMOOTH CONCENTRIC ANTRAL ANNULAR PERISTALSIS (ZERO COARSE RUGAE!)
    //    Clean traveling concentric constriction wave moving from Angularis
    //    (s ≈ 0.64) toward the Pyloric Ring (s ≈ 0.855).
    // -------------------------------------------------------------------------
    float antralDisp = 0.0;
    float dAntralDs = 0.0;
    float antralRingCrest = 0.0;

    float antrumWaveMask = antrumW * smoothstep(0.60, 0.67, axialS) * smoothstep(0.865, 0.79, axialS);
    if (antrumWaveMask > 0.002) {
        // Very faint natural circumferential eccentricity (keeps concentric clinical ring feel)
        float ringPhase = axialS * 34.0 - periPhase * 1.12 + 0.12 * sin(theta + 0.5);
        float sRing = 0.5 + 0.5 * sin(ringPhase);
        float ringProfile = sRing * sRing; // broad relaxed trough, plump smooth muscular wave ring
        float dRingDs = sRing * cos(ringPhase) * 34.0;

        float antralAmp = (0.048 + 0.095 * audioEnv + 0.056 * clench) * localR * antrumWaveMask;
        antralDisp = ringProfile * antralAmp;
        dAntralDs = dRingDs * antralAmp;
        antralRingCrest = ringProfile * antrumWaveMask * (0.36 + 0.44 * audioEnv + 0.25 * clench);
    }

    // Strict anti-self-intersection clamp for non-sphincter mucosal undulations (<= 20% localR)
    float maxSafeMucosa = 0.20 * localR;
    float mucosaInward = clamp(rugaeDisp + antralDisp, -0.075 * localR, maxSafeMucosa);

    // -------------------------------------------------------------------------
    // 3) COMPLETE PYLORIC SPHINCTER OPEN / CLOSE + STELLATE ROSETTE FOLDS
    //    aperture = 1.0 -> clean open circular/elliptical ring (Duodenal Bulb visible)
    //    aperture = 0.0 -> complete concentric closure to r ≈ 0.008 stellate rosette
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

        // Analytical Gaussian derivative of pylorusMask along axialS for accurate funnel lighting
        float dsPyl = axialS - PYLORUS_S;
        float dMaskDs = (-2.0 * dsPyl / (PYLORUS_SIGMA * PYLORUS_SIGMA)) * pylorusMask;
        dSphincterDs = maxCloseDisp * closure * dMaskDs;

        // Converging stellate rosette pleats emerge smoothly as closure progresses (0 when open!)
        float rosetteDrive = smoothstep(0.10, 0.92, closure);
        if (rosetteDrive > 0.001) {
            float pAng1 = 7.0 * theta + 0.30 * sin(2.0 * theta) + 0.18 * sin(axialS * 42.0);
            float pAng2 = 11.0 * theta - 0.22 * cos(3.0 * theta);
            float pleatWave = 0.68 * (0.5 + 0.5 * cos(pAng1)) + 0.32 * (0.5 + 0.5 * cos(pAng2));
            float dPleatDt = -0.34 * sin(pAng1) * (7.0 + 0.60 * cos(2.0 * theta))
                             -0.16 * sin(pAng2) * (11.0 + 0.66 * sin(3.0 * theta));

            // Strongest on converging pyloric shoulders, tapering safely to 0 at r -> 0.008 pinch
            float shoulderEnv = pylorusMask * smoothstep(0.010, 0.13, remR);
            float pleatAmp = 0.24 * remR * rosetteDrive * shoulderEnv;
            rosetteRadial = (pleatWave - 0.36) * pleatAmp;
            dRosetteDt = dPleatDt * pleatAmp;

            // Slight proximal mucosal lip cushion puffing toward the antrum camera (-T_axial)
            float antralSide = 1.0 - smoothstep(-0.01, 0.055, dsPyl);
            rosetteAxialPuff = (pleatWave - 0.28) * 0.048 * rosetteDrive * pylorusMask * antralSide;
            rosetteFoldVis = rosetteDrive * pylorusMask * pleatWave;
        }
    }

    // Combine mucosal wave (fading gracefully inside sphincter core) + pyloric closure
    float totalInward = mucosaInward * (1.0 - pylorusMask * 0.85) + radialSphincter + rosetteRadial;
    totalInward = min(totalInward, max(localR - 0.006, 0.0));

    vec3 displacedPos = aPosition + inwardDir * totalInward - T_axial * rosetteAxialPuff;

    // -------------------------------------------------------------------------
    // 4) ANALYTICAL TANGENT-FRAME NORMAL RECOMPUTATION (SMOOTH, ZERO FACETING)
    // -------------------------------------------------------------------------
    float mucosaScale = 1.0 - pylorusMask * 0.85;
    float dInwardDs = (dRugaeDs + dAntralDs) * mucosaScale + dSphincterDs;
    float dInwardDt = dRugaeDt * mucosaScale + dRosetteDt;

    float slopeS = clamp(dInwardDs / AXIAL_ARC_SCALE, -1.45, 1.45);
    float slopeT = clamp(dInwardDt / max(remR, 0.055), -1.45, 1.45);

    vec3 smoothN = normalize(N0 - T_axial * slopeS - T_theta * slopeT);
    if (dot(smoothN, N0) < 0.15) {
        smoothN = normalize(mix(N0, smoothN, 0.62));
    }

    // Re-orthogonalize tangent basis to the recomputed smooth normal for fragment normal mapping
    vec3 outTax = T_axial - smoothN * dot(T_axial, smoothN);
    outTax = (length(outTax) > 1e-4) ? normalize(outTax) : T_axial;
    vec3 outTth = normalize(cross(smoothN, outTax));

    // Dynamic mucosal ridge/valley prominence & SSS translucency thickness
    float dynCrest = clamp(
        mix(0.50, baseCrest + rugaeCrestBoost, rugaeW)
        + antralRingCrest * 0.34
        + (rosetteFoldVis - 0.35 * closure * pylorusMask) * 0.45,
        0.0,
        1.0
    );
    float sssThickness = clamp(
        rugaeW * smoothstep(0.30, 0.92, dynCrest) * 0.85
        + antralRingCrest * 0.45
        + rosetteFoldVis * 0.55
        + 0.18,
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
    vDynamics = vec2(sssThickness, rosetteFoldVis);

    gl_Position = uViewProj * vec4(displacedPos, 1.0);
}
"""

    // =========================================================================
    // 2. MUCOSA & RETROFLEXED SCOPE FRAGMENT SHADER
    //    (4 HISTOLOGICAL ZONES + SERRATED Z-LINE + CHROMATIC SSS + COAXIAL LEDS)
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
in vec2 vDynamics;  // x=sssThickness, y=pylorusRosetteCrest

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uMotility;  // x=pylorusAperture(0..1), y=clench, z=waveFreq, w=reverbWet
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone

uniform sampler2D uAlbedoTex;          // Unit 0: Healthy salmon-pink Body/Fundus + RAC
uniform sampler2D uNormalTex;          // Unit 1: Parallel branching rugae normal (along V)
uniform sampler2D uHeightTex;          // Unit 2: Rugae micro-relief height (along V)
uniform sampler2D uRoughnessTex;       // Unit 3: Moist mucosa roughness [0.22..0.46]
uniform sampler2D uFoamTex;            // Unit 4: Delicate white translucent meniscus foam RGBA
uniform sampler2D uAntrumAlbedoTex;    // Unit 7: Ultra-smooth pale peach Antrum/Angle
uniform sampler2D uEsophagusAlbedoTex; // Unit 8: Pale pearl-pink squamous Esophagus + palisade vessels
uniform sampler2D uDuodenumAlbedoTex;  // Unit 9: Cream-pink velvety Duodenal Bulb (RGB=albedo, A=villi height)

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

// Whiteout Triplanar Normal Mapping for pole caps and isotropic micro-detail (zero UV pinch!)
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

// GGX Microfacet Specular with Smith-Schlick Visibility (energy-conserving biological film)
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
    float timeSec  = uTimeAudio.x;
    float aperture = clamp(uMotility.x, 0.0, 1.0);
    float reverbWet = clamp(uMotility.w, 0.0, 1.0);
    float fluidLevelY = uFluidInfo.x;
    float fluidLevel  = clamp(uFluidInfo.y, 0.0, 1.0);

    vec3 geomN = normalize(vWorldNormal);
    if (!gl_FrontFacing) {
        geomN = -geomN;
    }

    // Coaxial dual-LED white endoscope light guides flanking the objective lens
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.032 + uCamUp * 0.022 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.032 - uCamUp * 0.018 + uCamForward * 0.015;

    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);

    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    // Physical inverse-square coaxial LED attenuation + smooth near-field dual-guide parallax / ALC
    // floor (calms close-up Antrum/Pylorus LED glare while keeping mid/far Fundus/Body/Angle unchanged!)
    float nearFloor1 = 0.58 * exp(-d1 * d1 * 2.0);
    float nearFloor2 = 0.58 * exp(-d2 * d2 * 2.0);
    float atten1 = 1.35 / (1.0 + 0.24 * d1 + 0.42 * d1 * d1 + nearFloor1);
    float atten2 = 0.63 / (1.0 + 0.24 * d2 + 0.42 * d2 * d2 + nearFloor2);
    vec3 ledTint = vec3(1.00, 0.985, 0.968); // 5600K clinical xenon / white-LED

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

        // Dark flexible graphite-black insertion shaft with subtle printed depth marker rings
        float shaftS = vAnatomy.x;
        float ringMod = fract(shaftS * 5.0);
        float depthRing = smoothstep(0.03, 0.015, abs(ringMod - 0.5)) * smoothstep(0.06, 0.14, shaftS);
        vec3 polymerAlbedo = mix(vec3(0.022, 0.024, 0.029), vec3(0.24, 0.25, 0.27), depthRing * 0.65);

        float oneMinusNdv = max(0.0, 1.0 - ndv);
        float fres = 0.04 + 0.96 * pow(oneMinusNdv, 5.0);
        float satinSpec1 = ggxSpec(ndh1, ndv, max(ndl1, 0.04), 0.34) * fres * ndl1;
        float satinSpec2 = ggxSpec(ndh2, ndv, max(ndl2, 0.04), 0.34) * fres * ndl2;
        float wetCoat1 = ggxSpec(ndh1, ndv, max(ndl1, 0.04), 0.13) * fres * ndl1 * 0.22;

        // Warm rosy intracavity bounce illuminating the scope shaft silhouette cleanly
        vec3 cavityBounce = vec3(0.30, 0.14, 0.12) * (0.14 + 0.28 * pow(oneMinusNdv, 2.2));
        vec3 scopeCol = polymerAlbedo * (0.28 + (ndl1 * atten1 + ndl2 * atten2) * ledTint)
                      + vec3(0.92, 0.93, 0.96) * min((satinSpec1 + wetCoat1) * atten1 + satinSpec2 * atten2, 0.85)
                      + cavityBounce * (0.45 / (1.0 + 0.22 * d1 * d1));

        fragColor = vec4(max(scopeCol, vec3(0.0)), 1.0);
        return;
    }

    // =========================================================================
    // B) SEAM-FREE ANATOMICAL UV (U=theta, V=axialS) + POLAR TRIPLANAR BLEND
    // =========================================================================
    vec2 cs = normalize(vCosSinTheta);
    float theta = atan(cs.y, cs.x);

    // Exact branch-cut-free screen-space derivatives of theta: d(atan(y,x)) = x*dy - y*dx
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

    // Integer U repeat guarantees exact periodic wrap across theta = -pi / +pi
    const float U_REP = 3.0;
    const float V_SCALE = 5.5;
    vec2 anatUV = vec2((theta / TWO_PI) * U_REP, axialS * V_SCALE);
    vec2 dAnat_dx = vec2(dTheta_dx * (U_REP / TWO_PI), dFdx(axialS * V_SCALE));
    vec2 dAnat_dy = vec2(dTheta_dy * (U_REP / TWO_PI), dFdy(axialS * V_SCALE));

    vec3 restN = normalize(vRestNormal);
    vec3 triW = triplanarWeights(restN);

    // Smooth polar transition to Triplanar at Fundus dome pole & Duodenal cap (not Esophagus sleeve)
    float isEsophNear = 1.0 - smoothstep(1.2, 2.5, vHistology.x);
    float nearFundusPole = (1.0 - isEsophNear) * (1.0 - smoothstep(0.02, 0.11, abs(axialS)));
    float nearDuodPole = smoothstep(0.92, 0.985, axialS);
    float poleTriBlend = clamp(max(nearFundusPole, nearDuodPole), 0.0, 1.0);

    // Orthonormal tangent basis aligned to U (+T_theta) and V (+T_axial)
    vec3 T_ax = normalize(vAxialTangent - geomN * dot(vAxialTangent, geomN));
    vec3 T_th = normalize(cross(geomN, T_ax));

    // =========================================================================
    // C) 4 DISTINCT HISTOLOGICAL TISSUE ZONES + SHARP SERRATED Z-LINE (齿状线)
    // =========================================================================

    // 1) Sharp irregular flame/tongue-shaped serrated Z-line (Squamocolumnar Junction)
    float zTongue = 0.055 * sin(theta * 5.0 + 0.4)
                  + 0.032 * sin(theta * 8.0 - 1.1)
                  + 0.018 * cos(theta * 13.0 + 0.7)
                  + 0.014 * (vnoise2(cs * 4.2 + vec2(2.3, 1.7)) - 0.5);
    float zFlame = pow(max(0.0, 0.5 + 0.5 * sin(theta * 6.0 + 1.85)), 2.2) * 0.044;
    float zSigned = vHistology.x - (zTongue + zFlame);
    float esophMask = 1.0 - smoothstep(-0.014, 0.014, zSigned);
    // Faint rose-hyperemic mucosal junction lip right along the Z-line edge
    float zRimU = zSigned / 0.024;
    float zRim = exp(-(zRimU * zRimU)) * (1.0 - smoothstep(1.2, 2.6, abs(vHistology.x)));

    // 2) ZONE BODY & FUNDUS: Healthy warm salmon-pink mucosa + subtle RAC + parallel rugae
    //    Sample smooth antrum albedo first so flat Lesser Curvature Magenstrasse (rugaeW -> 0)
    //    stays genuinely smooth without painted-on rugae shading!
    vec3 antrumSrgb = sampleTriplanarColor(uAntrumAlbedoTex, vRestPos, triW, 0.58);
    vec3 antrumAlbedo = pow(max(antrumSrgb, vec3(0.002)), vec3(2.2));
    float antrumMottle = (fbm2(vRestPos.xz * 2.1 + vRestPos.xy * 1.4) - 0.5) * 0.05;
    antrumAlbedo *= (1.0 + antrumMottle);

    vec3 bodyAlbAnat = textureGrad(uAlbedoTex, anatUV, dAnat_dx, dAnat_dy).rgb;
    vec3 bodyAlbTri  = sampleTriplanarColor(uAlbedoTex, vRestPos, triW, 0.52);
    vec3 bodyAlbSrgb = mix(bodyAlbAnat, bodyAlbTri, poleTriBlend);
    vec3 bodyTexLin  = pow(max(bodyAlbSrgb, vec3(0.002)), vec3(2.2));
    // Smooth Lesser Curvature retains warm salmon body tone without directional rugae stripes
    vec3 smoothBodyLin = antrumAlbedo * vec3(0.97, 0.89, 0.89);
    vec3 bodyAlbedo    = mix(smoothBodyLin, bodyTexLin, smoothstep(0.02, 0.38, rugaeW));

    float hAnat = textureGrad(uHeightTex, anatUV, dAnat_dx, dAnat_dy).r;
    float hTri  = sampleTriplanarScalar(uHeightTex, vRestPos, triW, 0.52);
    float texHeight = mix(0.5, mix(hAnat, hTri, poleTriBlend), smoothstep(0.02, 0.35, rugaeW));

    float roughAnat = textureGrad(uRoughnessTex, anatUV, dAnat_dx, dAnat_dy).r;
    float roughTri  = sampleTriplanarScalar(uRoughnessTex, vRestPos, triW, 0.52);
    float texRough  = clamp(mix(roughTri, mix(roughAnat, roughTri, poleTriBlend), smoothstep(0.02, 0.35, rugaeW)), 0.22, 0.46);

    // Healthy white-light valley/crown modeling (warm rose-salmon valleys, soft peach crowns — NO dark crimson raw meat!)
    float relief = clamp(dynCrest * 0.78 + texHeight * 0.22, 0.0, 1.0);
    vec3 valleyTint = bodyAlbedo * vec3(0.84, 0.69, 0.67);
    vec3 crownTint  = bodyAlbedo * vec3(1.07, 1.04, 1.01);
    vec3 bodyColor  = mix(valleyTint, crownTint, smoothstep(0.14, 0.84, relief));

    // Close-range subtle RAC collecting venule + pale honeycomb capillary reinforcement (3D seam-free!)
    float racDistFade = 1.0 - smoothstep(0.95, 2.35, d1);
    float racFine = vnoise3(vRestPos * 24.0 + vec3(1.7, 3.1, 0.9));
    float racMod  = vnoise3(vRestPos * 10.5 + vec3(5.3, 2.1, 4.7));
    float racVenule = smoothstep(0.76, 0.94, racFine) * smoothstep(0.48, 0.82, racMod);
    bodyColor = mix(bodyColor, bodyColor * vec3(0.88, 0.58, 0.58), racVenule * 0.16 * racDistFade * (1.0 - antrumW));
    // Warm salmon-orange gastric cardia tint immediately below the serrated Z-line for crisp SCJ contrast
    float cardiaGastricBand = smoothstep(0.0, 0.035, zSigned) * (1.0 - smoothstep(0.18, 0.85, zSigned));
    bodyColor = mix(bodyColor, bodyColor * vec3(1.06, 0.91, 0.82), cardiaGastricBand * 0.55);

    // Body/Fundus normal: directional parallel branching rugae normal strictly scaled by rugaeW
    vec3 tnAnat = textureGrad(uNormalTex, anatUV, dAnat_dx, dAnat_dy).xyz * 2.0 - 1.0;
    float rugaeNormStr = smoothstep(0.02, 0.40, rugaeW) * 0.52;
    vec3 bodyNormAnat = normalize(T_th * (tnAnat.x * rugaeNormStr) + T_ax * (tnAnat.y * rugaeNormStr) + geomN * max(tnAnat.z, 0.25));
    vec3 bodyNormTri  = sampleTriplanarNormal(uNormalTex, vRestPos, restN, geomN, triW, 0.52, rugaeNormStr);
    vec3 bodyN = normalize(mix(bodyNormAnat, bodyNormTri, poleTriBlend));

    // Delicate isotropic velvet micro-grain for smooth mucosal areas (no cross-hatched rugae stripes!)
    vec3 velvetPerturb = (vec3(
        vnoise3(vRestPos * 18.0 + vec3(0.7, 1.3, 2.1)),
        vnoise3(vRestPos * 18.0 + vec3(4.1, 2.9, 0.5)),
        vnoise3(vRestPos * 18.0 + vec3(7.3, 5.1, 3.7))
    ) - 0.5) * 0.035;
    bodyN = normalize(bodyN + velvetPerturb);

    // 3) ZONE ANGULAR INCISURA & SMOOTH ANTRUM: Ultra-smooth flat pale peach-orange mucosa (ZERO rugae!)
    // Calibrate warm natural salmon-peach richness so close-up smooth Antrum & Pylorus never wash pastel
    antrumAlbedo *= vec3(0.96, 0.89, 0.86);
    // Subtle organic depth modeling across concentric traveling antral peristaltic waves
    float antralWaveRegion = smoothstep(0.60, 0.68, axialS) * smoothstep(0.85, 0.77, axialS);
    float antralWaveCrest = clamp((dynCrest - 0.50) * 2.8, 0.0, 1.0);
    vec3 antralTroughTint = vec3(0.92, 0.84, 0.81);
    vec3 antralCrestTint  = vec3(1.03, 0.99, 0.96);
    antrumAlbedo *= mix(vec3(1.0), mix(antralTroughTint, antralCrestTint, antralWaveCrest), antralWaveRegion * 0.85);
    // Rich converging stellate rosette crease contrast ONLY when pyloric sphincter contracts closed
    float closure = 1.0 - aperture;
    float rosetteGroove = clamp(closure * pylorusMask * (1.0 - rosetteFold), 0.0, 1.0);
    float flCrease = clamp(0.5 + 0.5 * sin(18.0 * theta + 0.35 * sin(3.0 * theta)), 0.0, 1.0);
    float fineLipCrease = flCrease * flCrease * flCrease * closure * smoothstep(0.28, 0.92, pylorusMask);
    float totalPylCrease = clamp(rosetteGroove * 0.85 + fineLipCrease * 0.28, 0.0, 1.0);
    antrumAlbedo *= mix(vec3(1.0), vec3(0.75, 0.52, 0.49), totalPylCrease * 0.82);
    vec3 antrumN = normalize(geomN + velvetPerturb * 0.45);

    // 4) ZONE DUODENAL BULB (behind Pyloric Ring): Paler warm cream-pink velvety villous mucosa
    vec2 duodUV = anatUV * 0.90;
    vec2 dDuod_dx = dAnat_dx * 0.90;
    vec2 dDuod_dy = dAnat_dy * 0.90;
    vec4 duodTapAnat = textureGrad(uDuodenumAlbedoTex, duodUV, dDuod_dx, dDuod_dy);
    vec4 duodTapTri  = sampleTriplanarRgba(uDuodenumAlbedoTex, vRestPos, triW, 0.95);
    vec4 duodTap     = mix(duodTapAnat, duodTapTri, poleTriBlend);
    vec3 duodAlbedo  = pow(max(duodTap.rgb, vec3(0.002)), vec3(2.2));

    // Derive fine velvety intestinal villi micro-normal from alpha channel height gradients
    float vH0 = duodTap.a;
    float vHU = textureGrad(uDuodenumAlbedoTex, duodUV + vec2(0.0025, 0.0), dDuod_dx, dDuod_dy).a;
    float vHV = textureGrad(uDuodenumAlbedoTex, duodUV + vec2(0.0, 0.0025), dDuod_dx, dDuod_dy).a;
    vec2 villiSlope = vec2(vH0 - vHU, vH0 - vHV) * 4.4 * (1.0 - poleTriBlend * 0.5);
    vec3 duodN = normalize(geomN + T_th * villiSlope.x + T_ax * villiSlope.y);
    // Soft velvety villi highlight tint on crests
    duodAlbedo *= mix(0.93, 1.07, smoothstep(0.25, 0.80, vH0));

    // 5) ZONE ESOPHAGUS (above serrated Z-line): Pale pearl-pink squamous epithelium + palisade vessels
    vec2 esophUV = vec2((theta / TWO_PI) * 2.0, vHistology.x * 2.4);
    vec2 dEsoph_dx = vec2(dTheta_dx * (2.0 / TWO_PI), dFdx(vHistology.x * 2.4));
    vec2 dEsoph_dy = vec2(dTheta_dy * (2.0 / TWO_PI), dFdy(vHistology.x * 2.4));
    vec3 esophSrgb = textureGrad(uEsophagusAlbedoTex, esophUV, dEsoph_dx, dEsoph_dy).rgb;
    vec3 esophAlbedo = pow(max(esophSrgb, vec3(0.002)), vec3(2.2));
    // Subtle longitudinal palisade vessel reinforcement right above the Z-line (strictly 2pi-periodic!)
    float palisadeZone = smoothstep(0.0, -0.05, zSigned) * smoothstep(-0.55, -0.08, zSigned);
    float palisadeWarp = vnoise3(vec3(cs * 2.4, vHistology.x * 5.0)) * 2.2;
    float palisadeStreak = pow(max(0.0, sin(theta * 24.0 + palisadeWarp)), 6.0);
    esophAlbedo = mix(esophAlbedo, esophAlbedo * vec3(0.95, 0.80, 0.80), palisadeStreak * palisadeZone * 0.16);
    vec3 esophN = normalize(geomN + velvetPerturb * 0.35);

    // Blend all 4 histological tissue zones smoothly (except crisp serrated Z-line!)
    float gastricAntrumMix = clamp(antrumW, 0.0, 1.0);
    float gastricDuodMix   = clamp(duodW, 0.0, 1.0);

    vec3 mucosaAlbedo = mix(bodyColor, antrumAlbedo, gastricAntrumMix);
    mucosaAlbedo = mix(mucosaAlbedo, duodAlbedo, gastricDuodMix);
    // Crisp squamocolumnar junction (Z-line) overrides above the serrated boundary
    mucosaAlbedo = mix(mucosaAlbedo, esophAlbedo, esophMask);
    // Subtle salmon-rose capillary margin right along the serrated Z-line
    mucosaAlbedo = mix(mucosaAlbedo, mucosaAlbedo * vec3(1.02, 0.80, 0.78), zRim * 0.36);

    vec3 N = normalize(mix(bodyN, antrumN, gastricAntrumMix));
    N = normalize(mix(N, duodN, gastricDuodMix));
    N = normalize(mix(N, esophN, esophMask));

    // Zone-specific moist biological roughness (velvety duodenum is softer; smooth antrum/esophagus slightly sleeker)
    float baseRough = mix(texRough, 0.28, gastricAntrumMix * 0.75);
    baseRough = mix(baseRough, 0.44, gastricDuodMix);
    baseRough = mix(baseRough, 0.25, esophMask);

    // =========================================================================
    // D) SUPRALINE CAPILLARY WETTING & CLINGING WHITE MICRO-FOAM NEAR LAKE
    //    Strictly confined to dependent Fundus/Body mucus pool (NEVER Antrum/Cardia/Pylorus!)
    // =========================================================================
    float inPoolAnatomy = smoothstep(-0.02, 0.04, axialS)
                        * smoothstep(0.60, 0.48, axialS)
                        * smoothstep(0.6, 1.4, vHistology.x)
                        * (1.0 - gastricAntrumMix)
                        * (1.0 - gastricDuodMix);
    float hAboveFluid = vWorldPos.y - fluidLevelY;
    float wetBand = exp(-max(hAboveFluid, 0.0) * 8.5) * smoothstep(-0.06, 0.01, hAboveFluid) * inPoolAnatomy;
    float submergedFlag = smoothstep(0.015, -0.035, hAboveFluid) * inPoolAnatomy;

    // Gentle optical wetting near shoreline meniscus (slight sheen increase, no dark mud)
    mucosaAlbedo *= mix(1.0, 0.93, clamp(wetBand * 0.65 + submergedFlag * 0.25, 0.0, 0.70));

    // Delicate white micro-foam clinging sparsely inside rugae valleys right above the waterline
    float inCrevice = (1.0 - smoothstep(0.12, 0.44, relief)) * rugaeW;
    vec4 foamTap = texture(uFoamTex, vRestPos.xz * 1.45 + vec2(timeSec * 0.006, -timeSec * 0.005));
    float clingFoam = inCrevice * foamTap.a * wetBand * (0.28 + 0.52 * fluidLevel) * (1.0 - submergedFlag);

    // =========================================================================
    // E) BIOLOGICAL CHROMATIC WRAP SSS + COAXIAL LIGHTING + MOIST SPECULAR
    // =========================================================================
    float ndv = max(dot(N, V), 0.001);
    float rawNdl1 = dot(N, L1);
    float rawNdl2 = dot(N, L2);
    float ndl1 = max(rawNdl1, 0.0);
    float ndl2 = max(rawNdl2, 0.0);

    // Gentle valley ambient occlusion (preserves healthy pink depth without dark crimson trenches)
    float valleyAo = mix(0.68, 1.0, smoothstep(0.08, 0.68, relief));
    float antrumAo = (1.0 - totalPylCrease * 0.42) * (1.0 - (1.0 - antralWaveCrest) * 0.08 * antralWaveRegion);
    valleyAo = mix(valleyAo, antrumAo, gastricAntrumMix);
    valleyAo = mix(valleyAo, 0.94, esophMask);
    valleyAo = mix(valleyAo, 0.92, gastricDuodMix);

    // Chromatic Wrap Subsurface Scattering: warm red/peach scatters wider around curved folds
    vec3 wrapRGB = mix(vec3(0.56, 0.36, 0.26), vec3(0.46, 0.34, 0.28), esophMask * 0.6 + gastricDuodMix * 0.5);
    vec3 wrap1 = clamp((vec3(rawNdl1) + wrapRGB) / (vec3(1.0) + wrapRGB), 0.0, 1.0);
    vec3 wrap2 = clamp((vec3(rawNdl2) + wrapRGB) / (vec3(1.0) + wrapRGB), 0.0, 1.0);

    // Warm peach-coral translucency bleeding through thin rugae crests and grazing edges
    vec3 sssTint = mix(vec3(0.92, 0.43, 0.31), vec3(0.96, 0.64, 0.48), gastricAntrumMix * 0.50 + gastricDuodMix * 0.72 + esophMask * 0.65);
    float oneMinusNdv = max(0.0, 1.0 - ndv);
    float grazingRim = pow(oneMinusNdv, 2.65) * (0.25 + 0.75 * sssThick);
    float b1 = (rawNdl1 - 0.08) / 0.38;
    float b2 = (rawNdl2 - 0.08) / 0.38;
    float band1 = exp(-(b1 * b1));
    float band2 = exp(-(b2 * b2));
    vec3 sss1 = sssTint * (band1 * 0.10 + grazingRim * 0.13 * wrap1.r) * (0.55 + 0.45 * sssThick);
    vec3 sss2 = sssTint * (band2 * 0.08 + grazingRim * 0.09 * wrap2.r) * (0.55 + 0.45 * sssThick);

    vec3 diff1 = mucosaAlbedo * mix(vec3(ndl1), wrap1, 0.62) + sss1;
    vec3 diff2 = mucosaAlbedo * mix(vec3(ndl2), wrap2, 0.62) + sss2;

    // Restrained Dual-Layer Moist Mucus Film Specular (NO dead-white plastic slabs!)
    float wetFilmBoost = (0.88 + reverbWet * 0.18 + wetBand * 0.35) * (1.0 - gastricDuodMix * 0.52);
    float roughBase = clamp(baseRough - wetBand * 0.06, 0.20, 0.52);

    // Fine liquid-film micro-ripple perturbation breaks specular into tiny natural endoscopic micro-glints
    vec3 microRipple = (vec3(
        vnoise3(vRestPos * 16.5 + vec3(timeSec * 0.04, 0.0, 0.0)),
        vnoise3(vRestPos * 16.5 + vec3(4.3, timeSec * 0.035, 2.1)),
        vnoise3(vRestPos * 16.5 + vec3(8.7, 1.9, -timeSec * 0.035))
    ) - 0.5) * mix(0.085, 0.045, gastricAntrumMix + esophMask);
    vec3 coatN = normalize(N + microRipple);

    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);
    float cNdv = max(dot(coatN, V), 0.001);
    float cNdl1 = max(dot(coatN, L1), 0.0);
    float cNdl2 = max(dot(coatN, L2), 0.0);
    float cNdh1 = max(dot(coatN, H1), 0.0);
    float cNdh2 = max(dot(coatN, H2), 0.0);

    // Mucus film IOR ≈ 1.35 -> F0 ≈ 0.022
    float fresBase = 0.022 + (1.0 - 0.022) * pow(oneMinusNdv, 5.0);
    float fresCoat = 0.022 + (1.0 - 0.022) * pow(max(0.0, 1.0 - cNdv), 5.0);

    // Layer 1: Broad gentle moist sheen (tamed slightly on close-up smooth Antrum/Pylorus to avoid pastel glare)
    float antrumCloseCalm = mix(1.0, 0.56, gastricAntrumMix * smoothstep(1.25, 0.35, d1));
    float broad1 = ggxSpec(ndh1, ndv, max(ndl1, 0.05), roughBase) * fresBase * ndl1 * 0.22 * antrumCloseCalm;
    float broad2 = ggxSpec(ndh2, ndv, max(ndl2, 0.05), roughBase) * fresBase * ndl2 * 0.18 * antrumCloseCalm;

    // Layer 2: Restrained crisp pinpoint mucus glints (strictly energy-capped!)
    float coatRough = clamp(mix(0.075, 0.14, roughBase) - wetBand * 0.02, 0.055, 0.18);
    float glintMask = smoothstep(0.36, 0.82, vnoise3(vRestPos * 11.5 + vec3(1.3, 2.9, timeSec * 0.03)));
    float coatCalm = mix(1.0, 0.68, gastricAntrumMix * smoothstep(1.15, 0.35, d1));
    float coat1 = ggxSpec(cNdh1, cNdv, max(cNdl1, 0.05), coatRough) * (0.28 + 0.72 * fresCoat) * cNdl1 * 0.082 * coatCalm;
    float coat2 = ggxSpec(cNdh2, cNdv, max(cNdl2, 0.05), coatRough) * (0.28 + 0.72 * fresCoat) * cNdl2 * 0.062 * coatCalm;
    float microPin = (pow(cNdh1, 260.0) * cNdl1 + pow(cNdh2, 260.0) * cNdl2 * 0.72) * (0.35 + 1.05 * glintMask) * coatCalm;

    vec3 spec1 = vec3(1.0, 0.96, 0.94) * broad1 + vec3(1.0, 0.99, 0.98) * min((coat1 + microPin * 0.58) * wetFilmBoost, 0.88);
    vec3 spec2 = vec3(1.0, 0.96, 0.94) * broad2 + vec3(1.0, 0.99, 0.98) * min(coat2 * wetFilmBoost, 0.50);

    // Soft warm rosy intracavity multiple-scattering bounce (prevents pitch-black cavity clipping!)
    float bounceFalloff = 0.42 + 0.58 / (1.0 + 0.16 * d1 * d1);
    vec3 intracavityBounce = mucosaAlbedo * vec3(0.16, 0.11, 0.10) * valleyAo * bounceFalloff;

    // Duodenal bulb optical transmission fill when pyloric ring opens (so students clearly see the
    // velvety duodenal bulb chamber behind the open pylorus rather than a black void!)
    float duodOpenBeam = gastricDuodMix * smoothstep(0.08, 0.65, aperture);
    vec3 duodFill = mucosaAlbedo * vec3(0.28, 0.23, 0.20) * duodOpenBeam * (0.55 + 0.45 * ndv);

    vec3 color = intracavityBounce
               + duodFill
               + (diff1 * valleyAo + spec1) * ledTint * atten1
               + (diff2 * valleyAo + spec2) * ledTint * atten2;

    // Composite delicate white clinging meniscus foam inside low rugae valleys near lake
    vec3 foamCol = pow(max(foamTap.rgb, vec3(0.01)), vec3(2.2)) * vec3(0.96, 0.97, 0.99) * (0.14 + 0.86 * (atten1 + atten2 * 0.5)) * ledTint;
    color = mix(color, foamCol, clamp(clingFoam * 0.62, 0.0, 0.55));

    // Gentle atmospheric depth falloff in very distant folds (keeps rosy warmth, never harsh black)
    float farFade = smoothstep(3.2, 8.5, d1) * (1.0 - duodOpenBeam * 0.72);
    color = mix(color, vec3(0.036, 0.016, 0.015), farFade * 0.55);

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
"""

    // =========================================================================
    // 3. GRAVITY-LOCKED HORIZONTAL MUCUS LAKE VERTEX SHADER
    //    (STRICTLY FLAT PLANE y = uFluidInfo.x + SUBTLE CAPILLARY RIPPLES)
    // =========================================================================
    val FLUID_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec4 aFluidPosUV; // x=worldX, y=0.0(flat), z=worldZ, w=shorelineHint(0..1)

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=timeSec, y=audioEnvelope, z=rugaeAmplitude, w=peristalsisPhase
uniform vec4 uFluidInfo; // x=fluidLevelY, y=fluidLevel, z=stationPos, w=bodyZone

out vec3 vWorldPos;
out vec3 vWorldNormal;
out float vShoreHint;

void main() {
    float t = uTimeAudio.x;
    float audioEnv = clamp(uTimeAudio.y, 0.0, 1.0);
    float baseY = uFluidInfo.x;

    vec2 p = aFluidPosUV.xz;

    // Strictly horizontal gravity-locked plane with delicate audio-reactive capillary ripples
    // (NEVER convex upward dome/bulge; |ripple| strictly <= 0.011 world units!)
    float amp = 0.0022 + 0.0052 * audioEnv;
    float arg1 = p.x * 7.2 + p.y * 5.4 + t * 2.05;
    float arg2 = p.x * 11.4 - p.y * 8.6 - t * 2.65;
    vec2 radialP = p - vec2(0.0, -1.65);
    float radDist = max(length(radialP), 0.05);
    float arg3 = radDist * 13.0 - t * 2.35;

    float ripple = (sin(arg1) * 0.45 + cos(arg2) * 0.30 + sin(arg3) * 0.25) * amp;
    ripple = clamp(ripple, -0.011, 0.011);

    // Exact analytical surface derivatives for crisp glassy water reflections
    float drdx = (cos(arg1) * 7.2 * 0.45 - sin(arg2) * 11.4 * 0.30 + cos(arg3) * 13.0 * (radialP.x / radDist) * 0.25) * amp;
    float drdz = (cos(arg1) * 5.4 * 0.45 + sin(arg2) * 8.6 * 0.30 + cos(arg3) * 13.0 * (radialP.y / radDist) * 0.25) * amp;

    vec3 worldPos = vec3(p.x, baseY + ripple, p.y);
    vec3 worldN = normalize(vec3(-drdx, 1.0, -drdz));

    vWorldPos = worldPos;
    vWorldNormal = worldN;
    vShoreHint = clamp(aFluidPosUV.w, 0.0, 1.0);

    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    // =========================================================================
    // 4. CLEAR HEALTHY FASTING MUCUS LAKE FRAGMENT SHADER
    //    (CLEAR OPALESCENT BEER-LAMBERT + MENISCUS RIM + DELICATE WHITE FOAM)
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
uniform float uBubbleActivity;

uniform sampler2D uFoamTex;       // Unit 4: Delicate translucent white meniscus micro-foam RGBA
uniform sampler2D uSceneColorTex; // Unit 5: Pre-fluid mucosa color snapshot
uniform sampler2D uSceneDepthTex; // Unit 6: Pre-fluid mucosa depth buffer

layout(location = 0) out vec4 fragColor;

$SHARED_NOISE_GLSL

float linearizeDepth(float depth01) {
    float zNdc = depth01 * 2.0 - 1.0;
    float zn = uNearFar.x;
    float zf = uNearFar.y;
    return (2.0 * zn * zf) / max(zf + zn - zNdc * (zf - zn), 0.0001);
}

// Delicate tiny translucent micro-bubble rim field (glassy pearl rings, NEVER flat opaque yellow dots!)
vec3 microBubbleField(vec2 xz, float scale, float time) {
    vec2 g = xz * scale;
    vec2 cell = floor(g);
    vec2 f = g - cell;
    float rim = 0.0;
    vec2 slope = vec2(0.0);

    for (int oz = -1; oz <= 1; oz++) {
        for (int ox = -1; ox <= 1; ox++) {
            vec2 c = cell + vec2(float(ox), float(oz));
            float h1 = hash21(c);
            float h2 = hash21(c + vec2(17.3, 31.7));
            float h3 = hash21(c + vec2(53.1, 11.9));
            if (h3 > 0.42) {
                vec2 center = vec2(float(ox), float(oz))
                            + vec2(0.18 + 0.64 * h1, 0.18 + 0.64 * h2)
                            + vec2(sin(time * 0.55 + h2 * TWO_PI), cos(time * 0.48 + h1 * TWO_PI)) * 0.04;
                vec2 d = f - center;
                float rad = 0.10 + 0.20 * pow(h3, 1.8);
                float dist = length(d);
                if (dist < rad) {
                    float rNorm = dist / max(rad, 0.001);
                    float dome = sqrt(max(0.0, 1.0 - rNorm * rNorm));
                    float rDiff = (rNorm - 0.84) / 0.14;
                    float ring = exp(-(rDiff * rDiff));
                    if (ring > rim) {
                        rim = ring;
                        slope = (d / max(rad * max(dome, 0.30), 0.001)) * 0.45;
                    }
                }
            }
        }
    }
    return vec3(rim, slope.x, slope.y);
}

void main() {
    float timeSec = uTimeAudio.x;
    float audioEnv = clamp(uTimeAudio.y, 0.0, 1.0);

    vec2 screenUV = clamp(gl_FragCoord.xy / max(uViewportSize, vec2(1.0)), vec2(0.001), vec2(0.999));
    float sceneDepthRaw = texture(uSceneDepthTex, screenUV).r;
    float zMucosa = linearizeDepth(sceneDepthRaw);
    float zFluid  = linearizeDepth(gl_FragCoord.z);

    // Exact submerged depth along camera ray cleanly clips horizontal lake against curved 3D wall
    float subDepth = zMucosa - zFluid;
    if (subDepth <= 0.0004) discard;

    // Smooth optical feathering right at wall contact
    float edgeFeather = smoothstep(0.0, 0.042, subDepth);

    // 1) Delicate animated capillary micro-ripples + tiny translucent micro-bubbles near wall
    vec2 flowWarp = vec2(
        vnoise2(vWorldPos.xz * 2.8 + vec2(timeSec * 0.08, 0.0)) - 0.5,
        vnoise2(vWorldPos.xz * 2.8 + vec2(4.1, -timeSec * 0.07)) - 0.5
    ) * 0.09;

    float capWaveX = (vnoise2(vWorldPos.xz * 12.5 + vec2(timeSec * 0.55, -timeSec * 0.35)) - 0.5) * (0.045 + 0.045 * audioEnv);
    float capWaveZ = (vnoise2(vWorldPos.xz * 12.5 + vec2(-timeSec * 0.42, timeSec * 0.50) + vec2(5.2, 3.1)) - 0.5) * (0.045 + 0.045 * audioEnv);

    // Meniscus wall proximity (exact depth-based shoreline + mesh hint)
    float shoreMeniscus = clamp(exp(-subDepth * 7.2) * 0.96 + vShoreHint * 0.28, 0.0, 1.0);
    vec3 microBub = microBubbleField(vWorldPos.xz + flowWarp * 0.25, 11.5, timeSec);

    vec3 N = normalize(vWorldNormal + vec3(capWaveX - microBub.y * shoreMeniscus * 0.35, 0.0, capWaveZ - microBub.z * shoreMeniscus * 0.35));

    // 2) Screen-space refraction of submerged salmon-pink gastric rugae underneath clear mucus
    vec2 refractOff = N.xz * clamp(subDepth * 0.032 + 0.003, 0.0015, 0.020) * edgeFeather;
    vec2 refractUV = clamp(screenUV + refractOff, vec2(0.002), vec2(0.998));
    float refractDepth = linearizeDepth(texture(uSceneDepthTex, refractUV).r);
    vec2 safeUV = (refractDepth >= zFluid) ? refractUV : screenUV;
    vec3 refractedMucosa = texture(uSceneColorTex, safeUV).rgb;

    // 3) Coaxial dual-LED white endoscope lighting
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.032 + uCamUp * 0.022 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.032 - uCamUp * 0.018 + uCamForward * 0.015;

    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);

    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    float nearFloor1 = 0.58 * exp(-d1 * d1 * 2.0);
    float nearFloor2 = 0.58 * exp(-d2 * d2 * 2.0);
    float atten1 = 1.35 / (1.0 + 0.24 * d1 + 0.42 * d1 * d1 + nearFloor1);
    float atten2 = 0.63 / (1.0 + 0.24 * d2 + 0.42 * d2 * d2 + nearFloor2);
    float attenTotal = atten1 + atten2 * 0.55;
    vec3 ledTint = vec3(1.00, 0.985, 0.968);

    // 4) Clear Nearly Colorless / Faint Opalescent Healthy Fasting Mucus (Beer-Lambert)
    //    NO yellow-green bile reflux! Submerged pink rugae stay softly visible through clear fluid.
    vec3 beerAbsorption = vec3(0.30, 0.26, 0.22); // clear slightly cool-pearl optical path
    vec3 transmittance = exp(-beerAbsorption * subDepth * 1.15);
    float opalescence = (1.0 - transmittance.g) * 0.16;
    vec3 clearScatter = vec3(0.76, 0.78, 0.80) * attenTotal * opalescence;

    vec3 fluidCol = refractedMucosa * transmittance + clearScatter;

    // Physical Fresnel reflection of surrounding warm salmon-pink gastric dome & skylight
    float ndv = max(dot(N, V), 0.001);
    float fresnel = 0.022 + (1.0 - 0.022) * pow(max(0.0, 1.0 - ndv), 4.8);
    vec3 cavityRefl = vec3(0.62, 0.37, 0.33) * (0.18 + 0.62 * attenTotal);
    fluidCol = mix(fluidCol, cavityRefl, clamp(fresnel * 0.58 * edgeFeather, 0.0, 0.52));

    // 5) Luminous Wet Capillary Meniscus Rim along the curved gastric wall shoreline
    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);

    float mDiff = (subDepth - 0.018) / 0.020;
    float meniscusRim = exp(-(mDiff * mDiff));
    float meniscusHighlight = meniscusRim * (0.22 + 0.52 * fresnel + 0.40 * pow(ndh1, 22.0)) * attenTotal;
    fluidCol += vec3(0.97, 0.98, 1.00) * min(meniscusHighlight, 0.72);

    // 6) Delicate Translucent White Micro-Foam Bubbles clustered softly near the wall meniscus
    vec2 foamUVa = vWorldPos.xz * 1.15 + flowWarp + vec2(timeSec * 0.012, -timeSec * 0.009);
    vec2 foamUVb = vWorldPos.xz * 1.85 - flowWarp * 0.75 + vec2(-timeSec * 0.009, timeSec * 0.011);
    vec4 fTapA = texture(uFoamTex, foamUVa);
    vec4 fTapB = texture(uFoamTex, foamUVb);
    float texFoamAlpha = clamp(max(fTapA.a * 0.82, fTapB.a * 0.65) + fTapA.a * fTapB.a * 0.25, 0.0, 1.0);
    vec3 texFoamCol = pow(max(mix(fTapA.rgb, fTapB.rgb, 0.45), vec3(0.02)), vec3(2.2));

    float bubAct = clamp(0.45 + 0.55 * uBubbleActivity, 0.35, 1.15);
    float wispyOpen = smoothstep(0.58, 0.88, fbm2(vWorldPos.xz * 2.4 + vec2(-timeSec * 0.04, timeSec * 0.05))) * 0.16;
    float clusterMask = clamp(shoreMeniscus * 0.88 + wispyOpen, 0.0, 1.0) * bubAct;
    float bubblePattern = max(texFoamAlpha, microBub.x * 0.68);
    float foamWeight = clamp(clusterMask * bubblePattern * smoothstep(0.0, 0.014, subDepth), 0.0, 0.68);

    // Strictly translucent white / opalescent pearl foam (NEVER yellow!)
    vec3 pearlFoam = mix(vec3(0.92, 0.94, 0.96), texFoamCol, 0.55) * (0.18 + 0.82 * attenTotal) * ledTint;
    fluidCol = mix(fluidCol, pearlFoam, foamWeight);
    // Tiny Fresnel sparkle on individual micro-bubble rims
    fluidCol += vec3(0.98, 0.99, 1.00) * microBub.x * clusterMask * pow(ndh1, 48.0) * attenTotal * 0.48;

    // 7) Crisp Glassy Dual-LED Specular Reflections on the Horizontal Liquid Surface
    float specPin = (pow(ndh1, 220.0) * atten1 + pow(ndh2, 220.0) * atten2 * 0.92) * 1.10;
    float specBroad = (pow(ndh1, 28.0) * atten1 + pow(ndh2, 28.0) * atten2 * 0.80) * (0.07 + 0.24 * fresnel);
    fluidCol += ledTint * min(specPin + specBroad, 1.35) * edgeFeather;

    // Gentle distance falloff matching mucosa pass
    float farFade = smoothstep(3.2, 8.5, d1);
    fluidCol = mix(fluidCol, vec3(0.036, 0.016, 0.015), farFade * 0.52);

    float finalAlpha = clamp(max(edgeFeather, max(meniscusRim * 0.72, foamWeight * 0.90)), 0.0, 1.0);
    fragColor = vec4(max(fluidCol, vec3(0.0)), finalAlpha);
}
"""

    // =========================================================================
    // 5. FULLSCREEN TRIANGLE VERTEX SHADER FOR POST-PROCESSING PIPELINE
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
    // 6. QUARTER-RES GENTLE BIOLOGICAL SPECULAR BLOOM EXTRACTOR
    // =========================================================================
    val BLOOM_EXTRACT_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;
uniform sampler2D uSceneTex;
uniform vec2 uTexelSize;

layout(location = 0) out vec4 fragColor;

void main() {
    // 4-tap box downsample suppresses pinpoint highlight flicker smoothly
    vec3 c = 0.25 * (
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5,  0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5,  0.5)).rgb
    );
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    // Smooth biological specular knee isolates only wet glints & meniscus reflections
    float threshold = 0.80;
    float knee = 0.34;
    float soft = clamp(luma - threshold + knee, 0.0, 2.0 * knee);
    soft = (soft * soft) / (4.0 * knee + 1e-5);
    float contrib = max(soft, luma - threshold) / max(luma, 1e-4);
    fragColor = vec4(c * contrib, 1.0);
}
"""

    // =========================================================================
    // 7. QUARTER-RES SEPARABLE GAUSSIAN BLOOM BLUR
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
    // 8. SQUARE 1:1 CLINICAL ENDOSCOPIC LENS COMPOSITE POST-PROCESSING SHADER
    //    (ROUNDED-OCTAGON MASK + ISOTROPIC BARREL + HUE-PRESERVING FILMIC TONE)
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

// Hue-preserving soft filmic tone curve calibrated for clinical white-light salmon-pink mucosa
vec3 clinicalFilmic(vec3 x) {
    // Gentle shoulder compression preserving natural mucosal hue & soft highlight roll-off
    vec3 y = max(x, vec3(0.0));
    float luma = dot(y, vec3(0.2126, 0.7152, 0.0722));
    // Soft Reinhard-Filmic luminance curve + mild highlight desaturation like clinical CMOS sensors
    float mappedLuma = (luma * (1.0 + luma * 0.18)) / (1.0 + luma * 1.12);
    vec3 huePreserved = y * (mappedLuma / max(luma, 1e-4));
    vec3 perChan = (y * (2.20 * y + 0.04)) / (y * (2.10 * y + 0.62) + 0.12);
    return clamp(mix(huePreserved, perChan, 0.35), 0.0, 1.0);
}

void main() {
    float timeSec = uLensParams.x;

    // Isotropic square optical coordinates centered in the 1:1 clinical frame (NO horizontal stretch!)
    vec2 vp = max(uViewportSize, vec2(1.0));
    float minDim = min(vp.x, vp.y);
    vec2 pOpt = (gl_FragCoord.xy - 0.5 * vp) / (0.5 * minDim);
    vec2 ap = abs(pOpt);

    // 1) Clinical Rounded-Octagon (Beveled Square) Endoscopic Fiber-Optic Mask
    //    Straight edges at ±0.955 with 45-degree chamfered corners smoothly rounded at vertices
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

    // Ultra-subtle peripheral optical dispersion only near objective rim
    vec2 caShift = pOpt * (0.0010 * r2);
    vec3 sceneCol;
    sceneCol.r = texture(uSceneTex, clamp(uvDist + caShift, vec2(0.001), vec2(0.999))).r;
    sceneCol.g = texture(uSceneTex, clamp(uvDist,           vec2(0.001), vec2(0.999))).g;
    sceneCol.b = texture(uSceneTex, clamp(uvDist - caShift, vec2(0.001), vec2(0.999))).b;

    // 3) Gentle biological specular bloom (low intensity, clean wet highlight halo)
    vec3 bloomCol = texture(uBloomTex, clamp(uvDist, vec2(0.002), vec2(0.998))).rgb;
    vec3 col = sceneCol + bloomCol * 0.17;

    // 4) Soft clinical optical peripheral falloff (gentle vignette preserving mucosal visibility)
    float vig = 1.0 - smoothstep(0.58, 1.24, length(pOpt)) * 0.30;
    // Slight warm-dark soft feather just inside the rounded-octagon bezel edge
    float bezelFeather = smoothstep(0.018, -0.055, octSdf);
    col *= vig * mix(0.72, 1.0, bezelFeather) * uvBound;

    // 5) Clean hue-preserving filmic tone mapping + sRGB encoding + anti-banding dither
    vec3 mapped = clinicalFilmic(col * 1.15);
    vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
    float dither = (hash12(gl_FragCoord.xy + fract(timeSec) * 17.0) - 0.5) / 255.0;
    vec3 finalRgb = clamp(srgb + dither, 0.0, 1.0) * octMask;

    fragColor = vec4(finalRgb, 1.0);
}
"""
}
