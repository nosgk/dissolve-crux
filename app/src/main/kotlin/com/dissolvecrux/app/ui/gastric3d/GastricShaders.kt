package com.dissolvecrux.app.ui.gastric3d

/**
 * Complete OpenGL ES 3.00 (`#version 300 es`) shader suite for realistic 3D living gastroscopy:
 *
 * 1. `MUCOSA_VERT` + `MUCOSA_FRAG`:
 *    - 160x320 closed anatomical gastric cavity across all 6 clinical landmarks (Cardia, Fundus,
 *      Body Greater/Lesser curvature, Gastric Angle incisura arch, Antral annular peristalsis,
 *      Pyloric sphincter).
 *    - Seamless 3D Triplanar sampling of `mucosa_height.png` (VTF) + Domain-Warped 3D FBM folds.
 *    - Strict <= 20% local lumen radius inward peristaltic displacement clamp + orifice guard.
 *    - Real-time central-difference smooth vertex normal & Laplacian curvature recomputation.
 *    - Curvature-driven congested-crimson valley / warm-pink ridge blending, hemoglobin Wrap SSS
 *      + thickness translucency, dual-layer wet mucus clearcoat pinpoint speculars, supraline
 *      capillary wetting & crevice foam, and coaxial endoscope inverse-square point lighting
 *      with global ambient < 0.06.
 *
 * 2. `FLUID_VERT` + `FLUID_FRAG`:
 *    - High-subdivision 96x160 dynamic liquid basin mesh with surface-tension capillary meniscus
 *      climb into surrounding mucosal rugae crevices.
 *    - Screen-space depth meniscus feathering + real screen-space mucosa refraction + Beer-Lambert
 *      translucent amber-bile absorption.
 *    - Real `foam_bubble.png` fused with multi-layer animated Voronoi cellular bubble domes &
 *      lacy shoreline foam clusters + coaxial pinpoint bubble glints.
 *
 * 3. `POST_VERT` + `BLOOM_EXTRACT_FRAG` + `BLOOM_BLUR_FRAG` + `LENS_COMPOSITE_FRAG`:
 *    - Quarter-res low-threshold wide-radius specular bloom halation.
 *    - Ultra-wide-angle barrel distortion, aperture vignette, peripheral lens moisture mist &
 *      drifting out-of-focus micro-water bokeh droplets, ACES filmic tone mapping.
 */
internal object GastricShaders {

    /**
     * Shared anatomical centerline, station blending, domain-warped FBM, and fluid horizon helpers
     * embedded into mucosa & fluid shaders so wall geometry, meniscus climb, and supraline wetness
     * remain tightly synchronized.
     */
    private const val SHARED_ANATOMY_GLSL = """
const float PI = 3.14159265359;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float vnoise3(vec3 p) {
    float iz = floor(p.z);
    float fz = p.z - iz;
    fz = fz * fz * (3.0 - 2.0 * fz);
    float a = vnoise2(p.xy + vec2(iz * 19.19, iz * 37.41));
    float b = vnoise2(p.xy + vec2((iz + 1.0) * 19.19, (iz + 1.0) * 37.41));
    return mix(a, b, fz);
}

// Fast 2-octave Domain-Warped 3D FBM for organic fleshy mucosa undulation
float dwFbm3(vec3 p, float time) {
    vec3 w = vec3(
        vnoise3(p * 0.85 + vec3(1.7, 3.2, -time * 0.06)) - 0.5,
        vnoise3(p * 0.85 + vec3(5.3, 1.4, time * 0.05)) - 0.5,
        vnoise3(p * 0.85 + vec3(2.9, 6.1, 4.3)) - 0.5
    ) * 0.85;
    vec3 q = p + w;
    float n1 = vnoise3(q * 1.45);
    float n2 = vnoise3(q * 2.95 + vec3(11.3, 7.1, 5.7));
    return n1 * 0.66 + n2 * 0.34;
}

float plumpFoldWave(float phase, float sharpness) {
    float s = sin(phase);
    float v = sqrt(s * s + sharpness);
    float lo = sqrt(sharpness);
    float hi = sqrt(1.0 + sharpness);
    return clamp((v - lo) / (hi - lo), 0.0, 1.0);
}

float wStation(float s, float idx) {
    float t = clamp(1.0 - abs(s - idx), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

vec2 spineOffset(float sDist, float s, float bodyZone) {
    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float z = max(sDist, 0.0);
    float zOff = (bodyZone - 0.5) * 1.15;
    vec2 c0 = vec2(0.28 * z, -0.05 * z);
    vec2 c1 = vec2(0.18 * z + 0.07 * sin(z * 0.72), 0.05 * z - 0.05 * z * z);
    vec2 c2 = vec2(-0.18 * z + 0.07 * z * z + 0.11 * sin(z * 0.68 + zOff), -0.035 * z * z - 0.035 * z + 0.06 * (bodyZone - 0.5) * z);
    vec2 c3 = vec2(-0.32 * z - 0.05 * z * z, -0.04 * z);
    vec2 c4 = vec2(-0.14 * z + 0.05 * sin(z * 0.80), -0.10 * z - 0.025 * z * z);
    vec2 c5 = vec2(-0.10 * z, -0.12 * z);
    return w0 * c0 + w1 * c1 + w2 * c2 + w3 * c3 + w4 * c4 + w5 * c5;
}

vec2 stationEllipticity(float s) {
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w4 = wStation(s, 4.0);
    // Returns (rxScale, ryScale) multiplying radius along X and Y
    float rx = 1.0 + 0.15 * w1 + 0.10 * w2 - 0.03 * w4;
    float ry = 1.0 - 0.04 * w1 - 0.06 * w2 - 0.03 * w4;
    return vec2(rx, ry);
}

float stationMaxDepth(float s) {
    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w5 = wStation(s, 5.0);
    return mix(4.55, 3.45, clamp(w0 + w1 + w5, 0.0, 1.0));
}

float stationBaseRadius(float sDist, float s, float bodyZone, float time, float clench) {
    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float z = max(sDist, 0.0);
    // Smooth muscular radial contraction is built smoothly into base radius (zero self-intersection!)
    float rad0 = mix(1.14, 0.34, smoothstep(0.15, 2.60, z)) * (1.0 - 0.12 * clench);
    float domeArg = clamp((z - 0.25) / 3.25, 0.0001, 0.999);
    float rad1 = 1.40 * sqrt(clamp(1.0 - pow(domeArg, 2.2), 0.14, 1.0));
    float zoneScale = mix(1.08, 0.94, bodyZone);
    float rad2 = (1.30 * zoneScale - 0.075 * z) * (1.0 - 0.12 * clench);
    float rad3 = (1.26 - 0.095 * z) * (1.0 - 0.11 * clench);
    float rad4 = mix(1.20, 0.38, smoothstep(0.08, 3.85, z)) * (1.0 - 0.12 * clench);
    float pyloricCycle = 0.5 + 0.5 * sin(time * 1.05);
    float pyloricOpen = clamp(0.24 + 0.16 * pyloricCycle - 0.10 * clench, 0.17, 0.42);
    float rad5 = mix(1.14, pyloricOpen, smoothstep(0.12, 2.55, z));

    return max(0.16, w0 * rad0 + w1 * rad1 + w2 * rad2 + w3 * rad3 + w4 * rad4 + w5 * rad5);
}

// Base height Y of the dynamic rising gastric fluid surface
float fluidBaseY(float x, float zWorld, vec4 uTimeAudio, vec4 uFluidCam) {
    float time = uTimeAudio.x;
    float waveAmp = uTimeAudio.z;
    float waveFreq = uTimeAudio.w;
    float fluidLevel = uFluidCam.x;
    float sloshTilt = uFluidCam.y;
    float s = uFluidCam.z;

    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float sDist = -zWorld;
    float stationBias = -0.34 * w0 + 0.38 * w1 + 0.07 * w2 - 0.01 * w3 + 0.04 * w4 - 0.14 * w5;
    float baseH = -0.96 + fluidLevel * 0.56 + stationBias;

    // Gentle viscous multi-harmonic sloshing waves driven by live audio
    float waveA = 0.014 + 0.024 * waveAmp;
    float t = time * (1.20 + 0.55 * waveFreq);
    float ripples = sin(x * 2.9 + sDist * 1.85 + t) * waveA
                  + cos(x * 4.6 - sDist * 3.10 - t * 1.12) * waveA * 0.42;
    float swell = (vnoise2(vec2(x * 2.0 + time * 0.11, sDist * 2.0 - time * 0.14)) - 0.5) * 0.028;
    return baseH + x * sloshTilt + ripples + swell;
}
"""

    // =========================================================================
    // 1. MUCOSA VERTEX SHADER (160x320 CLOSED CAVITY + VTF HEIGHT + NORMAL RECALC)
    // =========================================================================
    val MUCOSA_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aParam; // x=cosTheta, y=sinTheta, z=axialV in [0..1]

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=time, y=clench, z=waveAmp, w=waveFreq
uniform vec4 uFluidCam;  // x=fluidLevel, y=sloshTilt, z=station(0..5), w=bodyZone(0..1)
uniform sampler2D uHeightTex;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vRestPos;
out vec3 vRestNormal;
out float vCurvature;    // 0=deep crevice valley .. 1=plump raised rugae ridge crown
out float vThickness;    // thin fold edge translucency factor for SSS
out float vAxialDist;    // axial distance sDist along stomach lumen

$SHARED_ANATOMY_GLSL

// Seamless 3D Triplanar sampling of mucosa_height.png in vertex shader (zero UV seam!)
float sampleTriplanarHeight(vec3 p, vec3 n) {
    vec3 w = pow(abs(n) + 0.001, vec3(4.0));
    w /= (w.x + w.y + w.z);
    float sc = 0.46;
    float hx = textureLod(uHeightTex, p.yz * sc, 1.0).r;
    float hy = textureLod(uHeightTex, p.xz * sc, 1.0).r;
    float hz = textureLod(uHeightTex, p.xy * sc, 1.0).r;
    return hx * w.x + hy * w.y + hz * w.z;
}

struct EvalResult {
    vec3 pos;
    vec3 restPos;
    vec3 restNorm;
    float inwardDisp;
    float crest;
    float localR;
};

// Evaluates displaced 3D stomach wall point for any (cosT, sinT, axialV)
// Guarantees strict C-infinity 2π-periodicity and <= 20% local radius inward displacement clamp!
EvalResult evalGastricSurface(float cT, float sT, float axialV, bool includeHeightTex) {
    float time = uTimeAudio.x;
    float clench = uTimeAudio.y;
    float waveAmp = uTimeAudio.z;
    float waveFreq = uTimeAudio.w;
    float s = uFluidCam.z;
    float bodyZone = uFluidCam.w;

    float w0 = wStation(s, 0.0);
    float w1 = wStation(s, 1.0);
    float w2 = wStation(s, 2.0);
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    float w5 = wStation(s, 5.0);

    float maxD = stationMaxDepth(s);
    float sDist = mix(-0.22, maxD, axialV);
    vec2 spXY = spineOffset(sDist, s, bodyZone);
    vec2 ell = stationEllipticity(s);

    // Smooth ellipsoidal dome closure across the final 12% of axialV -> completely watertight cavity!
    float capT = clamp((axialV - 0.88) / 0.12, 0.0, 1.0);
    float domeScale = sqrt(max(1.0 - capT * capT, 0.0));
    float poleGuard = smoothstep(1.0, 0.86, axialV);

    float baseR = stationBaseRadius(sDist, s, bodyZone, time, clench);
    // Fundus concave bottom mucus lake basin depression
    float basinExp = w1 * smoothstep(-0.04, -0.82, sT) * 0.22 * poleGuard;
    float rx = (baseR + basinExp) * ell.x * domeScale;
    float ry = (baseR + basinExp) * ell.y * domeScale;
    float localR = max(0.001, length(vec2(rx * cT, ry * sT)));

    // Undeformed anatomical rest coordinate (anchors Triplanar PBR textures naturally to living tissue!)
    vec3 restPos = vec3(spXY.x + rx * cT, spXY.y + ry * sT, -sDist);
    vec3 restNorm = normalize(vec3(-cT / max(ell.x, 0.1), -sT / max(ell.y, 0.1), capT * 0.65));

    // Periodic angle without seam discontinuity (strictly harmonic sin/cos + 3D noise on restPos)
    float ang = atan(sT, cT);
    float periSpeed = time * (1.10 + 0.62 * waveFreq);
    float dwWarp = (dwFbm3(restPos * 0.78 + vec3(1.3, 2.4, 0.0), time) - 0.5) * 1.45;
    float orificeGuard = smoothstep(0.20, 0.62, baseR) * poleGuard;

    float foldRaw = 0.0;
    float crestAccum = 0.0;
    float crestW = 0.0;

    // 0) CARDIA: Radial swollen rosette cushions framing off-center cardiac orifice
    if (w0 > 0.001) {
        float radF = plumpFoldWave(ang * 4.0 + dwWarp * 0.85 + sDist * 0.42, 0.032);
        float ringF = plumpFoldWave(sDist * 2.25 + dwWarp * 0.55 - time * 0.42, 0.036);
        float comb = radF * 0.62 + ringF * 0.38;
        foldRaw += w0 * comb * (0.145 + 0.035 * waveAmp) * orificeGuard;
        crestAccum += w0 * comb;
        crestW += w0;
    }

    // 1) FUNDUS: Vaulted cushioned dome arching down into deep mucus lake basin
    if (w1 > 0.001) {
        float leftWall = smoothstep(0.45, -0.45, cT * 0.72 - sT * 0.35);
        float cushA = plumpFoldWave(ang * 3.0 + sDist * 0.85 + dwWarp * 0.75, 0.040);
        float cushB = dwFbm3(restPos * 1.25 + vec3(3.1, -1.2, 0.0), time);
        float comb = mix(cushA, cushB, 0.42);
        foldRaw += w1 * comb * (0.095 + 0.065 * leftWall) * orificeGuard;
        crestAccum += w1 * (0.28 + 0.72 * comb);
        crestW += w1;
    }

    // 2) GASTRIC BODY: Signature thick meandering longitudinal rugae along Greater Curvature!
    if (w2 > 0.001) {
        float greaterMask = smoothstep(0.62, -0.42, sT * 0.65 + cT * 0.55);
        float zoneRich = mix(0.86, 1.14, 1.0 - abs(bodyZone - 0.48));
        float meander = sin(sDist * (1.20 + 0.32 * waveFreq) - periSpeed * 0.62) * (0.32 + 0.24 * waveAmp);
        float primRugae = plumpFoldWave(ang * 4.0 + dwWarp + meander + sDist * 0.44, 0.025);
        float secRugae = plumpFoldWave(ang * 8.0 - dwWarp * 0.75 + sDist * 0.82 - meander * 0.60, 0.038);
        float transWave = plumpFoldWave(sDist * (1.65 + 0.32 * waveFreq) - periSpeed * 0.68 + dwWarp * 0.30, 0.050);

        float rugaeShape = primRugae * 0.68 + secRugae * 0.20 + transWave * 0.12;
        float thick = (0.105 + 0.115 * greaterMask) * zoneRich * (0.88 + 0.22 * waveAmp);
        foldRaw += w2 * (primRugae * thick + secRugae * 0.036 * greaterMask + transWave * (0.038 + 0.036 * waveAmp)) * orificeGuard;
        crestAccum += w2 * mix(0.66, rugaeShape, 0.42 + 0.58 * greaterMask);
        crestW += w2;
    }

    // 3) GASTRIC ANGLE: Sculpted smooth crescent Incisura Angularis arch on lesser curvature side
    if (w3 > 0.001) {
        float leftFolds = plumpFoldWave(ang * 4.0 + sDist * 0.78 + dwWarp * 0.80, 0.030);
        float ringSq = plumpFoldWave(sDist * 1.85 - periSpeed * 0.65, 0.052);
        // Smooth organic anatomical arch bulge at upper-right lesser curvature (cosT > 0.2, sDist ~ 1.45)
        float archAng = smoothstep(-0.15, 0.82, cT * 0.90 + sT * 0.38);
        float archZ = exp(-pow((sDist - 1.55) / 0.62, 2.0));
        float archSway = 1.0 + 0.10 * sin(time * 0.95) * (0.4 + waveAmp);
        float incisuraBulge = archAng * archZ * (0.175 + 0.045 * clench) * archSway;
        foldRaw += w3 * (leftFolds * 0.095 * (1.0 - archAng * 0.65) + ringSq * (0.042 + 0.032 * waveAmp) + incisuraBulge) * orificeGuard;
        crestAccum += w3 * clamp(mix(0.32 + 0.68 * leftFolds, 0.88, archAng * archZ), 0.0, 1.0);
        crestW += w3;
    }

    // 4) GASTRIC ANTRUM: Prominent traveling annular muscular peristaltic contraction rings!
    if (w4 > 0.001) {
        float orgTilt = 0.26 * sin(ang * 2.0 + 0.6) + 0.15 * cos(ang * 3.0 - 0.5) + dwWarp * 0.38;
        float ringPhase = sDist * (2.60 + 0.42 * waveFreq) - periSpeed * 0.70 + orgTilt;
        float ringBulge = plumpFoldWave(ringPhase, 0.024);
        float longiFull = plumpFoldWave(ang * 4.0 + orgTilt * 0.45, 0.055);
        foldRaw += w4 * (ringBulge * (0.145 + 0.058 * waveAmp + 0.038 * clench) + longiFull * 0.030) * orificeGuard;
        crestAccum += w4 * ringBulge;
        crestW += w4;
    }

    // 5) PYLORUS: Swollen muscular sphincter cushions converging into rhythmic pyloric valve
    if (w5 > 0.001) {
        float nearValve = smoothstep(0.25, 2.15, sDist);
        float twist = sin(sDist * 1.15 + time * 0.36) * 0.26;
        float lobesA = plumpFoldWave(ang * 3.0 + twist + dwWarp * 0.72, 0.028);
        float lobesB = plumpFoldWave(ang * 5.0 - twist * 0.55 + sDist * 0.60, 0.036);
        float antralRing = plumpFoldWave(sDist * 2.35 - periSpeed * 0.62 + dwWarp * 0.32, 0.030);
        float comb = lobesA * 0.56 + lobesB * 0.20 + antralRing * 0.24;
        float valveGuard = smoothstep(0.24, 0.72, baseR) * poleGuard;
        foldRaw += w5 * ((lobesA * 0.135 + lobesB * 0.035) * valveGuard * (0.52 + 0.48 * nearValve)
                   + antralRing * (0.095 + 0.032 * waveAmp) * (0.48 + 0.52 * (1.0 - nearValve)));
        crestAccum += w5 * (comb * valveGuard);
        crestW += w5;
    }

    // Secondary organic mucosal cushions + Triplanar mucosa_height.png displacement
    float macroNoise = (dwFbm3(restPos * 1.65 + vec3(4.1, 1.9, 0.0), time) - 0.5) * 0.048 * orificeGuard;
    float heightTexDisp = 0.0;
    if (includeHeightTex && poleGuard > 0.001) {
        float hTex = sampleTriplanarHeight(restPos, restNorm);
        heightTexDisp = (hTex - 0.46) * 0.062 * orificeGuard;
    }

    // STRICT ANTI-SELF-INTERSECTION GUARANTEE:
    // Softly saturate high-contraction inward motion and strictly clamp maximum inward indentation
    // to <= 20% of local lumen radius (0.20 * localR) so adjacent triangles can NEVER fold or invert!
    float maxAllowedInward = 0.20 * localR;
    float rawTotal = foldRaw + macroNoise + heightTexDisp;
    float softInward = (rawTotal >= 0.0)
        ? (maxAllowedInward * (rawTotal / (rawTotal + maxAllowedInward * 0.52)))
        : max(rawTotal, -0.045 * localR);
    float inwardDisp = clamp(softInward, -0.045 * localR, maxAllowedInward);

    // Apply radial inward displacement smoothly toward the centerline
    vec2 radialDir = vec2(cT, sT);
    vec2 dispXY = vec2(rx * cT, ry * sT) - radialDir * inwardDisp;
    vec3 finalPos = vec3(spXY + dispXY, -sDist);

    float crest = (crestW > 0.001) ? clamp(crestAccum / crestW, 0.0, 1.0) : 0.65;

    EvalResult res;
    res.pos = finalPos;
    res.restPos = restPos;
    res.restNorm = restNorm;
    res.inwardDisp = inwardDisp;
    res.crest = crest;
    res.localR = localR;
    return res;
}

void main() {
    float cT = aParam.x;
    float sT = aParam.y;
    float axialV = aParam.z;

    float maxD = stationMaxDepth(uFluidCam.z);
    vAxialDist = mix(-0.22, maxD, axialV);

    // Special handling for the exact distal closing pole vertex (cT == 0, sT == 0, axialV == 1)
    if (axialV >= 0.999) {
        vec2 spEnd = spineOffset(maxD, uFluidCam.z, uFluidCam.w);
        vec3 polePos = vec3(spEnd, -maxD);
        vWorldPos = polePos;
        vRestPos = polePos;
        vWorldNormal = vec3(0.0, 0.0, 1.0);
        vRestNormal = vec3(0.0, 0.0, 1.0);
        vCurvature = 0.35;
        vThickness = 0.25;
        gl_Position = uViewProj * vec4(polePos, 1.0);
        return;
    }

    EvalResult center = evalGastricSurface(cT, sT, axialV, true);

    // Real-time smooth vertex normal & Laplacian curvature recomputation via central differences!
    // Step sizes match 160x320 grid spacing so adjacent vertex displacement slopes stay silky-smooth.
    float dTheta = 0.03927; // 2*PI / 160
    float cd = cos(dTheta);
    float sd = sin(dTheta);
    float cPlus  = cT * cd - sT * sd;
    float sPlus  = sT * cd + cT * sd;
    float cMinus = cT * cd + sT * sd;
    float sMinus = sT * cd - cT * sd;

    float dv = 0.0034;
    float vPlus  = min(axialV + dv, 0.998);
    float vMinus = max(axialV - dv, 0.0);

    // Central differences include Triplanar mucosa_height.png for smooth lighting continuity
    EvalResult pUPlus  = evalGastricSurface(cPlus,  sPlus,  axialV, true);
    EvalResult pUMinus = evalGastricSurface(cMinus, sMinus, axialV, true);
    EvalResult pVPlus  = evalGastricSurface(cT,     sT,     vPlus,  true);
    EvalResult pVMinus = evalGastricSurface(cT,     sT,     vMinus, true);

    vec3 tTheta = pUPlus.pos - pUMinus.pos;
    vec3 tAxial = pVPlus.pos - pVMinus.pos;
    vec3 smoothN = cross(tTheta, tAxial);
    float nLen = length(smoothN);
    smoothN = (nLen > 1e-6) ? (smoothN / nLen) : center.restNorm;

    // Extra fail-safe: ensure normal consistently faces inward toward lumen centerline
    if (dot(smoothN, center.restNorm) < 0.0) {
        smoothN = -smoothN;
    }

    // Discrete curvature Laplacian + anatomical crest prominence -> valley(0) vs plump ridge(1)
    float lap = (pUPlus.inwardDisp + pUMinus.inwardDisp + pVPlus.inwardDisp + pVMinus.inwardDisp) * 0.25 - center.inwardDisp;
    float lapRidge = clamp(0.5 - lap * 28.0, 0.0, 1.0);
    float normDisp = clamp(center.inwardDisp / max(center.localR * 0.18, 0.02), 0.0, 1.0);

    vWorldPos = center.pos;
    vWorldNormal = smoothN;
    vRestPos = center.restPos;
    vRestNormal = center.restNorm;
    vCurvature = clamp(center.crest * 0.58 + normDisp * 0.24 + lapRidge * 0.18, 0.0, 1.0);
    // Raised narrow fold crests are optically thinner -> glow warmer under subsurface scattering!
    vThickness = clamp(smoothstep(0.28, 0.92, vCurvature) * (0.55 + 0.45 * lapRidge), 0.0, 1.0);

    gl_Position = uViewProj * vec4(center.pos, 1.0);
}
"""

    // =========================================================================
    // 2. MUCOSA FRAGMENT SHADER (TRIPLANAR PBR + SSS + DUAL-LAYER WET CLEARCOAT)
    // =========================================================================
    val MUCOSA_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vRestPos;
in vec3 vRestNormal;
in float vCurvature;
in float vThickness;
in float vAxialDist;

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec4 uTimeAudio; // x=time, y=clench, z=waveAmp, w=waveFreq
uniform vec4 uFluidCam;  // x=fluidLevel, y=sloshTilt, z=station, w=bodyZone
uniform float uReverbWet;

uniform sampler2D uAlbedoTex;
uniform sampler2D uNormalTex;
uniform sampler2D uHeightTex;
uniform sampler2D uRoughnessTex;
uniform sampler2D uFoamTex;

layout(location = 0) out vec4 fragColor;

$SHARED_ANATOMY_GLSL

vec3 triplanarWeights(vec3 n) {
    vec3 w = pow(abs(n) + 0.001, vec3(4.5));
    return w / (w.x + w.y + w.z);
}

vec3 sampleTriplanarColor(sampler2D tex, vec3 p, vec3 w, float scale) {
    vec3 cx = texture(tex, p.yz * scale).rgb;
    vec3 cy = texture(tex, p.xz * scale).rgb;
    vec3 cz = texture(tex, p.xy * scale).rgb;
    return cx * w.x + cy * w.y + cz * w.z;
}

float sampleTriplanarScalar(sampler2D tex, vec3 p, vec3 w, float scale) {
    float sx = texture(tex, p.yz * scale).r;
    float sy = texture(tex, p.xz * scale).r;
    float sz = texture(tex, p.xy * scale).r;
    return sx * w.x + sy * w.y + sz * w.z;
}

// Whiteout Triplanar Normal Mapping: blends tangent-space mucosa_normal.png seamlessly
// onto the recomputed smooth deformed vertex normal with ZERO UV seam artifacts!
vec3 sampleTriplanarNormal(sampler2D normTex, vec3 p, vec3 restN, vec3 worldN, vec3 w, float scale, float strength) {
    vec3 tnx = texture(normTex, p.yz * scale).xyz * 2.0 - 1.0;
    vec3 tny = texture(normTex, p.xz * scale).xyz * 2.0 - 1.0;
    vec3 tnz = texture(normTex, p.xy * scale).xyz * 2.0 - 1.0;

    tnx.xy *= strength;
    tny.xy *= strength;
    tnz.xy *= strength;

    vec3 sn = sign(restN + 1e-5);
    // Orient swizzled tangent perturbation consistently with axis sign
    vec3 nx = vec3(worldN.x, worldN.y + tnx.x * sn.x, worldN.z + tnx.y);
    vec3 ny = vec3(worldN.x + tny.x, worldN.y, worldN.z + tny.y * sn.y);
    vec3 nz = vec3(worldN.x + tnz.x * sn.z, worldN.y + tnz.y, worldN.z);

    return normalize(nx * w.x + ny * w.y + nz * w.z);
}

// GGX Microfacet Specular Distribution + Smith Visibility
float ggxSpec(float ndh, float ndv, float ndl, float rough) {
    float a = max(rough * rough, 0.0006);
    float a2 = a * a;
    float denom = ndh * ndh * (a2 - 1.0) + 1.0;
    float D = a2 / (PI * denom * denom + 1e-5);
    float k = (rough + 1.0);
    k = (k * k) * 0.125;
    float gv = ndv / (ndv * (1.0 - k) + k + 1e-5);
    float gl = ndl / (ndl * (1.0 - k) + k + 1e-5);
    return (D * gv * gl) / max(4.0 * ndv * ndl, 0.002);
}

void main() {
    float time = uTimeAudio.x;
    float s = uFluidCam.z;
    float fluidLevel = uFluidCam.x;

    vec3 geomN = normalize(vWorldNormal);
    vec3 restN = normalize(vRestNormal);
    vec3 triW = triplanarWeights(restN);

    // 1) Seamless 3D Triplanar PBR texture sampling anchored to rest-frame living tissue
    float macroScale = 0.56;
    float microScale = 1.65;
    vec3 texAlbedoSrgb = sampleTriplanarColor(uAlbedoTex, vRestPos, triW, macroScale);
    vec3 texAlbedo = pow(max(texAlbedoSrgb, vec3(0.001)), vec3(2.2));

    float texHeight = sampleTriplanarScalar(uHeightTex, vRestPos, triW, macroScale);
    float texMicroH = sampleTriplanarScalar(uHeightTex, vRestPos + vec3(0.37, 0.71, 0.19), triW, microScale);
    float texRough = sampleTriplanarScalar(uRoughnessTex, vRestPos, triW, macroScale);

    // Combine macro rugae normal + fine areae gastricae micro-granule normal
    vec3 macroN = sampleTriplanarNormal(uNormalTex, vRestPos, restN, geomN, triW, macroScale, 0.85);
    vec3 detailN = sampleTriplanarNormal(uNormalTex, vRestPos + vec3(0.41, 0.19, 0.63), restN, macroN, triW, microScale, 0.42);
    vec3 N = normalize(detailN);

    // 2) Curvature-driven dynamic biological mucosa coloration:
    //    - Deep valleys darken to congested dark crimson/venous red
    //    - Raised ridge crowns warm into plump translucent light rosy-flesh
    float fineRelief = clamp(vCurvature * 0.76 + texHeight * 0.18 + texMicroH * 0.06, 0.0, 1.0);
    float valleyAo = mix(0.28, 1.0, smoothstep(0.04, 0.66, fineRelief));

    vec3 deepCrimson = texAlbedo * vec3(0.42, 0.15, 0.17) + vec3(0.045, 0.005, 0.007);
    vec3 plumpCrown = mix(texAlbedo * vec3(1.12, 1.04, 1.00), vec3(0.76, 0.29, 0.25), 0.24);
    vec3 mucosaAlbedo = mix(deepCrimson, plumpCrown, smoothstep(0.10, 0.84, fineRelief));

    // Subtle anatomical tone shift (Fundus/Cardia slightly richer vascular crimson; Antrum/Angle gently paler rosy)
    float w3 = wStation(s, 3.0);
    float w4 = wStation(s, 4.0);
    mucosaAlbedo = mix(mucosaAlbedo, mucosaAlbedo * vec3(1.04, 1.08, 1.06), (w3 + w4) * 0.35);

    // 3) Supraline capillary wetness & residual clinging crevice foam above fluid surface
    float localFluidY = fluidBaseY(vWorldPos.x, vWorldPos.z, uTimeAudio, uFluidCam);
    float hAboveFluid = vWorldPos.y - localFluidY;
    float wetBand = exp(-max(hAboveFluid, 0.0) * 6.5) * smoothstep(-0.08, 0.01, hAboveFluid);
    float submergedFlag = smoothstep(0.02, -0.04, hAboveFluid);

    // Freshly wetted mucosa darkens slightly due to internal total reflection in the mucus film
    mucosaAlbedo *= mix(1.0, 0.82, clamp(wetBand * 0.75 + submergedFlag * 0.35, 0.0, 0.85));

    // Residual clinging foam pockets & mucus strands nestled inside low rugae crevices above waterline
    float inCrevice = 1.0 - smoothstep(0.08, 0.42, fineRelief);
    vec4 foamTap = texture(uFoamTex, vRestPos.xz * 1.15 + vec2(time * 0.008, -time * 0.006));
    float strandNoise = smoothstep(0.56, 0.86, vnoise3(vRestPos * 6.5 + vec3(0.0, time * 0.04, 0.0)));
    float clingFoam = inCrevice * foamTap.a * (0.28 * smoothstep(0.75, 0.02, max(hAboveFluid, 0.0)) + 0.55 * wetBand)
                    * (0.35 + 0.65 * fluidLevel) * (1.0 - submergedFlag);
    float mucusStrand = inCrevice * strandNoise * wetBand * 0.42;

    // 4) Endoscopic Coaxial Point Lights bound directly to camera (primary + tiny companion fiber-optic guide)
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.024 + uCamUp * 0.018 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.022 - uCamUp * 0.014 + uCamForward * 0.015;

    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);

    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    // Steep physical inverse-square falloff -> bright wet foreground, dark deep crimson pylorus shadow
    float atten1 = 1.72 / (0.22 + 0.30 * d1 + 1.38 * d1 * d1);
    float atten2 = 0.58 / (0.24 + 0.32 * d2 + 1.42 * d2 * d2);
    vec3 lightTint = vec3(1.00, 0.96, 0.93);

    float ndv = max(dot(N, V), 0.001);
    float ndl1 = max(dot(N, L1), 0.0);
    float ndl2 = max(dot(N, L2), 0.0);
    float rawNdl1 = dot(N, L1);
    float rawNdl2 = dot(N, L2);

    // 5) Biological Pseudo-Subsurface Scattering:
    //    - Chromatic Wrap Lighting (red hemoglobin scatters widest into shadow terminator)
    //    - Thickness-based backlit/grazing edge translucency glowing warm orange-red
    float wrap = 0.48;
    float wrap1 = clamp((rawNdl1 + wrap) / (1.0 + wrap), 0.0, 1.0);
    float wrap2 = clamp((rawNdl2 + wrap) / (1.0 + wrap), 0.0, 1.0);
    float scatterZone1 = smoothstep(-0.35, 0.35, rawNdl1) * (1.0 - smoothstep(0.15, 0.85, rawNdl1));
    float scatterZone2 = smoothstep(-0.35, 0.35, rawNdl2) * (1.0 - smoothstep(0.15, 0.85, rawNdl2));

    vec3 sssTint = vec3(0.95, 0.22, 0.13);
    float grazingRim = pow(1.0 - ndv, 2.35) * (0.30 + 0.70 * vThickness);
    float backTrans1 = (pow(clamp(dot(V, -L1 + N * 0.48), 0.0, 1.0), 2.1) + grazingRim * 0.52) * vThickness;
    float backTrans2 = (pow(clamp(dot(V, -L2 + N * 0.48), 0.0, 1.0), 2.1) + grazingRim * 0.35) * vThickness;

    vec3 diff1 = mucosaAlbedo * (ndl1 * 0.62 + wrap1 * 0.38) + sssTint * (scatterZone1 * 0.20 + backTrans1 * 0.34);
    vec3 diff2 = mucosaAlbedo * (ndl2 * 0.62 + wrap2 * 0.38) + sssTint * (scatterZone2 * 0.16 + backTrans2 * 0.24);

    // 6) Dual-Layer Wet Mucus Specular Model:
    //    Bottom Layer: Moist muscular tissue broad specular
    //    Top Layer   : Transparent glossy mucus clearcoat -> dense sharp needle-pinpoint white glints!
    float wetBoost = 0.90 + uReverbWet * 0.25 + wetBand * 0.45 + mucusStrand * 0.55;
    float baseRough = clamp(mix(0.30, 0.54, texRough) - wetBand * 0.08, 0.20, 0.62);

    // Perturb clearcoat normal with fine liquid-film micro-ripples & real micro-granules
    // so specular highlights break up into authentic crisp needle-pinpoint reflections!
    vec3 microPerturb = (vec3(
        vnoise3(vRestPos * 14.5 + vec3(time * 0.06, 0.0, 0.0)),
        vnoise3(vRestPos * 14.5 + vec3(4.7, time * 0.05, 1.9)),
        vnoise3(vRestPos * 14.5 + vec3(9.1, 2.3, -time * 0.05))
    ) - 0.5) * 0.14;
    vec3 coatN = normalize(mix(N, detailN, 0.65) + microPerturb);
    float cNdv = max(dot(coatN, V), 0.001);
    float cNdl1 = max(dot(coatN, L1), 0.0);
    float cNdl2 = max(dot(coatN, L2), 0.0);

    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);
    float cNdh1 = max(dot(coatN, H1), 0.0);
    float cNdh2 = max(dot(coatN, H2), 0.0);

    float fresnelBase = 0.028 + (1.0 - 0.028) * pow(1.0 - ndv, 5.0);
    float fresnelCoat = 0.024 + (1.0 - 0.024) * pow(1.0 - cNdv, 5.0);

    // Layer 1: Broad moist flesh sheen
    float broadSpec1 = ggxSpec(ndh1, ndv, max(ndl1, 0.05), baseRough) * fresnelBase * ndl1 * 0.48;
    float broadSpec2 = ggxSpec(ndh2, ndv, max(ndl2, 0.05), baseRough) * fresnelBase * ndl2 * 0.42;

    // Layer 2: Glossy wet mucus clearcoat + crisp micro-facet pinpoint sparkle
    float coatRough = clamp(mix(0.032, 0.115, texRough * texRough) - wetBand * 0.020, 0.022, 0.13);
    float microWetMask = smoothstep(0.32, 0.80, vnoise3(vRestPos * 10.0 + vec3(1.1, 3.3, time * 0.04)));
    float coatSpec1 = ggxSpec(cNdh1, cNdv, max(cNdl1, 0.04), coatRough) * (0.35 + 0.95 * fresnelCoat) * cNdl1;
    float coatSpec2 = ggxSpec(cNdh2, cNdv, max(cNdl2, 0.04), coatRough) * (0.35 + 0.95 * fresnelCoat) * cNdl2;
    float pinGlint = (pow(cNdh1, 240.0) * cNdl1 + pow(cNdh2, 240.0) * cNdl2 * 0.82) * (0.85 + 2.6 * microWetMask) * wetBoost;

    vec3 spec1 = vec3(1.0, 0.92, 0.88) * broadSpec1 + vec3(1.0, 0.99, 0.98) * min(coatSpec1 * 0.24 * wetBoost + pinGlint * 1.45, 3.6);
    vec3 spec2 = vec3(1.0, 0.92, 0.88) * broadSpec2 + vec3(1.0, 0.99, 0.98) * min(coatSpec2 * 0.22 * wetBoost, 2.2);

    // Subtle warm bounce glow from gastric fluid onto adjacent lower wall
    float fluidBounce = exp(-abs(hAboveFluid) * 3.8) * 0.085 * atten1 * valleyAo;

    // STRICT GLOBAL AMBIENT < 0.06 (average luminance ~0.022 -> deep realistic shadows!)
    vec3 ambient = mucosaAlbedo * vec3(0.040, 0.015, 0.017) * valleyAo;

    vec3 color = ambient
        + (diff1 * valleyAo + spec1) * lightTint * atten1
        + (diff2 * valleyAo + spec2) * lightTint * atten2
        + vec3(0.62, 0.44, 0.14) * fluidBounce;

    // Composite clinging supraline foam & glossy mucus film in deep crevices
    vec3 foamLit = pow(max(foamTap.rgb, vec3(0.01)), vec3(2.2)) * (0.04 + 0.92 * (atten1 + atten2 * 0.5)) * lightTint;
    color = mix(color, foamLit, clamp(clingFoam * 0.78, 0.0, 0.72));
    color += vec3(0.95, 0.94, 0.92) * mucusStrand * pow(cNdh1, 80.0) * atten1 * 0.9;

    // Natural endoscopic depth darkness in the far pylorus/distal cavity
    float deepShadow = smoothstep(1.45, 4.35, d1);
    color = mix(color, vec3(0.014, 0.003, 0.004), deepShadow * 0.78);

    fragColor = vec4(max(color, vec3(0.0)), 1.0);
}
"""

    // =========================================================================
    // 3. DYNAMIC MENISCUS FLUID VERTEX SHADER (96x160 SURFACE-TENSION MESH)
    // =========================================================================
    val FLUID_VERT = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aFluidUV; // x=uFrac in [-1..1], y=vFrac in [0..1]

uniform mat4 uViewProj;
uniform vec4 uTimeAudio; // x=time, y=clench, z=waveAmp, w=waveFreq
uniform vec4 uFluidCam;  // x=fluidLevel, y=sloshTilt, z=station, w=bodyZone

out vec3 vWorldPos;
out vec3 vWorldNormal;
out float vWallProximity; // 1.0 at mucosal wall meniscus contact .. 0.0 in deep open pool center
out float vMeniscusLift;

$SHARED_ANATOMY_GLSL

struct FluidEval {
    vec3 pos;
    float wallProx;
    float lift;
};

FluidEval evalFluidPoint(float uFrac, float vFrac) {
    float time = uTimeAudio.x;
    float clench = uTimeAudio.y;
    float s = uFluidCam.z;
    float bodyZone = uFluidCam.w;

    float maxD = stationMaxDepth(s) * 0.95;
    float sDist = mix(0.04, maxD, vFrac);
    float zWorld = -sDist;

    vec2 spXY = spineOffset(sDist, s, bodyZone);
    vec2 ell = stationEllipticity(s);
    float baseR = stationBaseRadius(sDist, s, bodyZone, time, clench);
    float w1 = wStation(s, 1.0);
    float rx = (baseR + w1 * 0.14) * ell.x;
    float ry = (baseR + w1 * 0.18) * ell.y;

    // Estimate fluid height at centerline to compute the exact horizontal chord width of the basin
    float yCenter = fluidBaseY(spXY.x, zWorld, uTimeAudio, uFluidCam);
    float dyNorm = clamp((yCenter - spXY.y) / max(ry, 0.12), -0.96, 0.85);
    // Horizontal half-width inside lumen at yCenter (+4% tuck into wall so depth-feathered meniscus seals seamlessly)
    float halfChord = rx * sqrt(max(1.0 - dyNorm * dyNorm, 0.06)) * 1.04;

    float xWorld = spXY.x + uFrac * halfChord;
    float yWave = fluidBaseY(xWorld, zWorld, uTimeAudio, uFluidCam);

    // Distance from left/right walls & distal dome wall
    float sideClear = max(0.0, 1.0 - abs(uFrac)) * halfChord;
    float farClear = max(0.0, 1.0 - vFrac) * 0.85;
    float wallClear = min(sideClear, farClear);

    // SURFACE-TENSION CAPILLARY MENISCUS ALGORITHM:
    // Fluid climbs smoothly upward where it wets mucosal wall and creeps even higher into
    // adjacent rugae fold crevices, eliminating any straight-line hard geometric clip!
    float rugaeCreviceWick = 0.55 + 0.45 * vnoise2(vec2(xWorld * 3.4, sDist * 2.8 - time * 0.08));
    float meniscusRise = (0.062 + 0.052 * rugaeCreviceWick) * exp(-wallClear / 0.135);

    // Also pull outer rim vertices gently along the wall curve so meniscus hugs circular cavity smoothly
    float wallProx = exp(-wallClear / 0.16);
    vec3 pos = vec3(xWorld, yWave + meniscusRise, zWorld);

    FluidEval fe;
    fe.pos = pos;
    fe.wallProx = clamp(wallProx, 0.0, 1.0);
    fe.lift = meniscusRise;
    return fe;
}

void main() {
    float u = aFluidUV.x;
    float v = aFluidUV.y;

    FluidEval c = evalFluidPoint(u, v);

    // Recompute smooth fluid surface + curved meniscus normal via central differences
    float du = 0.022;
    float dv = 0.008;
    FluidEval pUPlus  = evalFluidPoint(min(u + du, 1.0), v);
    FluidEval pUMinus = evalFluidPoint(max(u - du, -1.0), v);
    FluidEval pVPlus  = evalFluidPoint(u, min(v + dv, 1.0));
    FluidEval pVMinus = evalFluidPoint(u, max(v - dv, 0.0));

    vec3 tU = pUPlus.pos - pUMinus.pos;
    vec3 tV = pVPlus.pos - pVMinus.pos;
    vec3 n = cross(tU, tV);
    float nLen = length(n);
    n = (nLen > 1e-6) ? (n / nLen) : vec3(0.0, 1.0, 0.0);
    if (n.y < 0.0) n = -n;

    vWorldPos = c.pos;
    vWorldNormal = n;
    vWallProximity = c.wallProx;
    vMeniscusLift = c.lift;

    gl_Position = uViewProj * vec4(c.pos, 1.0);
}
"""

    // =========================================================================
    // 4. REAL BUBBLY FOAM GASTRIC FLUID FRAGMENT SHADER
    //    (SCREEN-SPACE REFRACTION + DEPTH MENISCUS FEATHER + VORONOI + REAL FOAM)
    // =========================================================================
    val FLUID_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in float vWallProximity;
in float vMeniscusLift;

uniform vec3 uCamPos;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform vec2 uViewportSize;
uniform vec2 uNearFar;   // x=near, y=far
uniform vec4 uTimeAudio; // x=time, y=clench, z=waveAmp, w=waveFreq
uniform vec4 uFluidCam;  // x=fluidLevel, y=sloshTilt, z=station, w=bodyZone
uniform float uBubbleActivity;

uniform sampler2D uSceneColorTex;
uniform sampler2D uSceneDepthTex;
uniform sampler2D uFoamTex;

layout(location = 0) out vec4 fragColor;

$SHARED_ANATOMY_GLSL

float linearizeDepth(float depth01) {
    float zNdc = depth01 * 2.0 - 1.0;
    float zn = uNearFar.x;
    float zf = uNearFar.y;
    return (2.0 * zn * zf) / max(zf + zn - zNdc * (zf - zn), 0.0001);
}

// Multi-scale animated Voronoi cellular bubble domes:
// Returns vec4(domeHeight, gradX, gradZ, rimMask)
vec4 voronoiBubbleDomes(vec2 xz, float scale, float time) {
    vec2 g = xz * scale;
    vec2 cell = floor(g);
    vec2 f = g - cell;
    float bestH = 0.0;
    vec2 bestGrad = vec2(0.0);
    float bestRim = 0.0;

    for (int oz = -1; oz <= 1; oz++) {
        for (int ox = -1; ox <= 1; ox++) {
            vec2 c = cell + vec2(float(ox), float(oz));
            float h1 = hash21(c);
            float h2 = hash21(c + vec2(19.3, 43.1));
            float h3 = hash21(c + vec2(57.7, 13.9));
            if (h3 > 0.30) {
                vec2 jitter = vec2(float(ox), float(oz))
                    + vec2(0.16 + 0.68 * h1, 0.16 + 0.68 * h2)
                    + vec2(sin(time * 0.72 + h2 * 6.28), cos(time * 0.64 + h1 * 6.28)) * 0.065;
                vec2 d = f - jitter;
                float rad = 0.17 + 0.31 * pow(h3, 1.30);
                float d2 = dot(d, d);
                float r2 = rad * rad;
                if (d2 < r2) {
                    float u2 = d2 / r2;
                    float dome = sqrt(max(0.0, 1.0 - u2));
                    if (dome > bestH) {
                        bestH = dome;
                        bestGrad = d / (max(0.24, dome) * rad);
                        bestRim = smoothstep(0.60, 0.96, sqrt(max(u2, 0.0001)));
                    }
                }
            }
        }
    }
    return vec4(bestH, bestGrad.x, bestGrad.y, bestRim);
}

void main() {
    float time = uTimeAudio.x;
    float s = uFluidCam.z;
    float w1 = wStation(s, 1.0);

    vec2 screenUV = clamp(gl_FragCoord.xy / max(uViewportSize, vec2(1.0)), vec2(0.001), vec2(0.999));
    float sceneDepthRaw = texture(uSceneDepthTex, screenUV).r;
    float zMucosa = linearizeDepth(sceneDepthRaw);
    float zFluid = linearizeDepth(gl_FragCoord.z);

    // Exact submerged liquid thickness along camera ray (zero hard straight clipping edge!)
    float subDepth = zMucosa - zFluid;
    if (subDepth <= 0.0005) discard;

    // Smooth capillary contact feathering at wall meniscus boundary
    float edgeFeather = smoothstep(0.0, 0.055, subDepth);

    // 1) Multi-layer animated Voronoi cellular bubble domes + real extracted foam_bubble.png
    vec2 flowA = vWorldPos.xz * vec2(1.0, 1.0) + vec2(time * 0.032, -time * 0.024);
    vec2 flowB = vWorldPos.xz * vec2(1.65, 1.65) + vec2(-time * 0.022, time * 0.028);
    vec2 warp = vec2(
        vnoise2(vWorldPos.xz * 2.2 + vec2(time * 0.09, 0.0)) - 0.5,
        vnoise2(vWorldPos.xz * 2.2 + vec2(3.7, -time * 0.08)) - 0.5
    ) * 0.14;

    vec4 foamTexA = texture(uFoamTex, flowA * 0.82 + warp);
    vec4 foamTexB = texture(uFoamTex, flowB * 1.18 - warp * 0.7);
    float realFoamMask = clamp(max(foamTexA.a * 0.85, foamTexB.a * 0.72) + foamTexA.a * foamTexB.a * 0.35, 0.0, 1.0);
    vec3 realFoamColor = pow(max(mix(foamTexA.rgb, foamTexB.rgb, 0.42), vec3(0.01)), vec3(2.2));

    vec4 bubBig = voronoiBubbleDomes(vWorldPos.xz + warp * 0.35, 4.2, time);
    vec4 bubMed = voronoiBubbleDomes(vWorldPos.xz + vec2(2.7, 4.1) - warp * 0.25, 9.6, time * 1.18);

    float bubAct = clamp(0.55 + 0.55 * uBubbleActivity + 0.40 * w1, 0.45, 1.35);
    vec2 bubbleSlope = (bubBig.yz * 0.65 + bubMed.yz * 0.42) * bubAct * edgeFeather;
    vec3 N = normalize(vWorldNormal + vec3(-bubbleSlope.x, 0.0, -bubbleSlope.y));

    // 2) Real screen-space refraction of the submerged pink gastric mucosa behind the fluid!
    vec2 refractOff = N.xz * clamp(subDepth * 0.045 + (bubBig.x + bubMed.x * 0.5) * 0.014, 0.002, 0.028) * edgeFeather;
    vec2 refractUV = clamp(screenUV + refractOff, vec2(0.002), vec2(0.998));
    // Verify refracted sample isn't accidentally pulling dry foreground wall in front of the fluid
    float refractDepth = linearizeDepth(texture(uSceneDepthTex, refractUV).r);
    vec2 safeUV = (refractDepth >= zFluid) ? refractUV : screenUV;
    vec3 refractedMucosa = texture(uSceneColorTex, safeUV).rgb;

    // 3) Endoscopic coaxial point lights with steep inverse-square attenuation
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 lightPos1 = uCamPos + uCamRight * 0.024 + uCamUp * 0.018 + uCamForward * 0.015;
    vec3 lightPos2 = uCamPos - uCamRight * 0.022 - uCamUp * 0.014 + uCamForward * 0.015;
    vec3 toL1 = lightPos1 - vWorldPos;
    float d1 = length(toL1);
    vec3 L1 = toL1 / max(d1, 0.001);
    vec3 toL2 = lightPos2 - vWorldPos;
    float d2 = length(toL2);
    vec3 L2 = toL2 / max(d2, 0.001);

    float atten1 = 1.72 / (0.22 + 0.30 * d1 + 1.38 * d1 * d1);
    float atten2 = 0.58 / (0.24 + 0.32 * d2 + 1.42 * d2 * d2);
    float attenTotal = atten1 + atten2 * 0.55;

    // 4) Translucent viscous gastric bile-mucus fluid Beer-Lambert absorption
    //    (thin meniscus edge stays crystal-clear saliva-amber; deeper basin deepens naturally!)
    float depthFrac = clamp(subDepth * 1.25, 0.0, 1.0);
    float swirl = vnoise2(vWorldPos.xz * 3.2 + vec2(time * 0.14, -time * 0.16));
    vec3 shallowTint = vec3(0.74, 0.58, 0.19);
    vec3 deepTint = vec3(0.24, 0.16, 0.038);
    vec3 volumeCol = mix(shallowTint, deepTint, smoothstep(0.0, 0.85, depthFrac)) * (0.86 + 0.26 * swirl) * attenTotal;

    // Physical Fresnel & exponential Beer-Lambert transmittance
    float ndv = max(dot(N, V), 0.001);
    float fresnel = 0.025 + (1.0 - 0.025) * pow(1.0 - ndv, 4.5);
    vec3 transmittance = exp(-vec3(1.15, 1.55, 3.10) * subDepth * 1.65);
    float fluidBlend = clamp((1.0 - smoothstep(0.0, 0.95, transmittance.g)) * 0.86 + fresnel * 0.35, 0.0, 0.90) * edgeFeather;
    vec3 fluidCol = mix(refractedMucosa * mix(vec3(1.0), vec3(0.95, 0.88, 0.62), edgeFeather * 0.65), volumeCol, fluidBlend);

    // Refracted dark bubble base ring + bright curved glassy meniscus dome crown
    float bubbleShadowRim = clamp((bubBig.w * bubBig.x * 0.58 + bubMed.w * bubMed.x * 0.44) * bubAct * edgeFeather, 0.0, 0.54);
    fluidCol *= (1.0 - vec3(0.50, 0.58, 0.70) * bubbleShadowRim);
    float bubbleCrownSheen = smoothstep(0.32, 0.88, bubBig.x) * (0.35 + 0.65 * bubBig.w) * edgeFeather;
    fluidCol += vec3(0.32, 0.30, 0.24) * bubbleCrownSheen * attenTotal * 0.55;

    // 5) Dense lacy white/creamy micro-foam clusters hugging curved meniscus shorelines + floating rafts
    float shoreMeniscus = clamp(exp(-subDepth * 7.8) * 0.95 + vWallProximity * 0.78, 0.0, 1.15);
    float raftField = smoothstep(0.42, 0.78, vnoise2(vWorldPos.xz * 2.4 + vec2(-time * 0.07, time * 0.09)));
    float bubbleRingFoam = clamp((bubBig.w * 0.55 + bubMed.w * 0.75) * bubAct, 0.0, 1.0);
    float clearDomeCenter = 1.0 - smoothstep(0.48, 0.86, bubBig.x);

    float foamWeight = clamp(
        (shoreMeniscus * 0.92 + raftField * (0.42 + 0.42 * uBubbleActivity) * clearDomeCenter)
        * (0.28 + 0.72 * max(realFoamMask, bubbleRingFoam * 0.75)),
        0.0,
        0.92
    ) * smoothstep(0.0, 0.016, subDepth);

    vec3 foamLit = realFoamColor * vec3(1.00, 0.96, 0.88) * (0.035 + 0.96 * attenTotal);
    fluidCol = mix(fluidCol, foamLit, foamWeight * 0.84);

    // 6) Sharp twin fiber-optic specular glints on viscous surface & bulging bubble crowns
    vec3 H1 = normalize(L1 + V);
    vec3 H2 = normalize(L2 + V);
    float ndh1 = max(dot(N, H1), 0.0);
    float ndh2 = max(dot(N, H2), 0.0);
    float domeGlintBoost = 0.85 + 2.6 * (bubBig.x + bubMed.x * 0.85);
    float specPin = (pow(ndh1, 180.0) * atten1 + pow(ndh2, 180.0) * atten2 * 1.1) * 1.85 * domeGlintBoost;
    float specBroad = (pow(ndh1, 24.0) * atten1 + pow(ndh2, 22.0) * atten2) * (0.12 + 0.25 * fresnel);
    fluidCol += vec3(1.0, 0.98, 0.92) * min(specPin + specBroad, 3.8);

    // Subtle deep-cavity distance shadow matching mucosa pass
    float deepShadow = smoothstep(1.50, 4.35, d1);
    fluidCol = mix(fluidCol, vec3(0.014, 0.004, 0.004), deepShadow * 0.76);

    // Smooth meniscus alpha blends seamlessly over mucosa FBO without any straight clipping line!
    float finalAlpha = clamp(max(edgeFeather, foamWeight * 0.92), 0.0, 1.0);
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
    // Fullscreen oversized triangle (gl_VertexID = 0, 1, 2) -> zero VBO needed!
    float x = float((gl_VertexID & 1) << 2) - 1.0;
    float y = float((gl_VertexID & 2) << 1) - 1.0;
    vUV = vec2(x, y) * 0.5 + 0.5;
    gl_Position = vec4(x, y, 0.0, 1.0);
}
"""

    // =========================================================================
    // 6. QUARTER-RES SPECULAR BLOOM BRIGHT-PASS EXTRACTOR
    // =========================================================================
    val BLOOM_EXTRACT_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;
uniform sampler2D uSceneTex;
uniform vec2 uTexelSize;

layout(location = 0) out vec4 fragColor;

void main() {
    // 4-tap box downsample filter suppresses pinpoint specular aliasing cleanly
    vec3 c = 0.25 * (
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5, -0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2(-0.5,  0.5)).rgb +
        texture(uSceneTex, vUV + uTexelSize * vec2( 0.5,  0.5)).rgb
    );
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    // Low-threshold soft knee isolates glossy needle-pinpoint wet reflections for soft halation
    float threshold = 0.56;
    float knee = 0.28;
    float soft = clamp(luma - threshold + knee, 0.0, 2.0 * knee);
    soft = (soft * soft) / (4.0 * knee + 1e-5);
    float contrib = max(soft, luma - threshold) / max(luma, 1e-4);
    fragColor = vec4(c * contrib, 1.0);
}
"""

    // =========================================================================
    // 7. QUARTER-RES SEPARABLE WIDE-RADIUS GAUSSIAN BLOOM BLUR
    // =========================================================================
    val BLOOM_BLUR_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;
uniform sampler2D uInputTex;
uniform vec2 uDirection; // (texelW * radius, 0) or (0, texelH * radius)

layout(location = 0) out vec4 fragColor;

void main() {
    // 9-tap bilinear-optimized wide-radius Gaussian optical blur
    vec3 sum = texture(uInputTex, vUV).rgb * 0.227027;
    sum += (texture(uInputTex, vUV + uDirection * 1.384615).rgb +
            texture(uInputTex, vUV - uDirection * 1.384615).rgb) * 0.316216;
    sum += (texture(uInputTex, vUV + uDirection * 3.230769).rgb +
            texture(uInputTex, vUV - uDirection * 3.230769).rgb) * 0.070270;
    sum += (texture(uInputTex, vUV + uDirection * 5.153846).rgb +
            texture(uInputTex, vUV - uDirection * 5.153846).rgb) * 0.0086;
    fragColor = vec4(sum, 1.0);
}
"""

    // =========================================================================
    // 8. ENDOSCOPIC OPTICAL OBJECTIVE LENS COMPOSITE POST-PROCESSING SHADER
    //    (BARREL DISTORTION + VIGNETTE + SPECULAR HALATION + LENS MIST & BOKEH)
    // =========================================================================
    val LENS_COMPOSITE_FRAG = """#version 300 es
precision highp float;

in vec2 vUV;

uniform sampler2D uSceneTex;
uniform sampler2D uBloomTex;
uniform vec2 uViewportSize;
uniform vec4 uLensParams; // x=time, y=fluidLevel, z=shakeX, w=shakeY

layout(location = 0) out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Soft defocused circular lens micro-water droplet bokeh (authentic endoscope condensation!)
float bokehDroplet(vec2 pAspect, vec2 center, float radius) {
    float d = length(pAspect - center) / max(radius, 0.001);
    if (d > 1.25) return 0.0;
    float disk = smoothstep(1.12, 0.55, d) * 0.38;
    float diffRim = exp(-pow((d - 0.84) / 0.13, 2.0)) * 0.72;
    return disk + diffRim;
}

// Filmic ACES fitted tone mapping for rich biological shadow & highlight roll-off
vec3 acesFilmic(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    float time = uLensParams.x;
    float fluidLevel = uLensParams.y;
    vec2 shake = uLensParams.zw;

    float aspect = uViewportSize.x / max(uViewportSize.y, 1.0);
    vec2 centered = vUV * 2.0 - 1.0; // -1..1
    vec2 pAspect = vec2(centered.x * aspect, centered.y);

    // 1) Ultra-wide-angle endoscope objective barrel distortion (subtle & natural)
    float r2 = dot(centered, centered);
    float distort = 1.0 + 0.095 * r2 + 0.026 * r2 * r2;
    vec2 uvDist = (centered * distort * 0.915) * 0.5 + 0.5;

    // Soft endoscopic aperture mask if distorted UV approaches border
    float edgeMask = smoothstep(0.0, 0.022, uvDist.x) * smoothstep(1.0, 0.978, uvDist.x)
                   * smoothstep(0.0, 0.022, uvDist.y) * smoothstep(1.0, 0.978, uvDist.y);

    // Subtle radial optical dispersion at far objective periphery
    vec2 caShift = centered * (0.0022 * r2);
    vec3 sceneCol;
    sceneCol.r = texture(uSceneTex, clamp(uvDist + caShift, vec2(0.001), vec2(0.999))).r;
    sceneCol.g = texture(uSceneTex, clamp(uvDist,           vec2(0.001), vec2(0.999))).g;
    sceneCol.b = texture(uSceneTex, clamp(uvDist - caShift, vec2(0.001), vec2(0.999))).b;

    // 2) Low-threshold wide-radius optical specular bloom halation
    vec3 bloomCol = texture(uBloomTex, clamp(uvDist, vec2(0.002), vec2(0.998))).rgb;
    vec3 col = sceneCol + bloomCol * 0.34;

    // 3) Peripheral subtle lens humidity vapor mist + out-of-focus bokeh micro-droplets
    float edgeRing = smoothstep(0.45, 1.25, length(centered));
    float mistPulse = 0.5 + 0.5 * sin(time * 0.45 + centered.x * 2.2 - centered.y * 1.8);
    float lensMist = edgeRing * (0.028 + 0.026 * fluidLevel) * (0.72 + 0.28 * mistPulse);
    col = mix(col, col * 0.88 + vec3(0.16, 0.11, 0.10), lensMist);

    // 5 subtle peripheral defocused micro-water droplets on objective lens glass
    vec2 drift = shake * 0.28;
    float bokeh = 0.0;
    bokeh += bokehDroplet(pAspect, vec2( 0.68 * aspect,  0.46) + drift + vec2(sin(time * 0.42), cos(time * 0.38)) * 0.018, 0.145) * 0.85;
    bokeh += bokehDroplet(pAspect, vec2( 0.78 * aspect,  0.26) + drift + vec2(cos(time * 0.35), sin(time * 0.46)) * 0.015, 0.095) * 0.70;
    bokeh += bokehDroplet(pAspect, vec2( 0.54 * aspect,  0.64) + drift + vec2(sin(time * 0.51), cos(time * 0.33)) * 0.012, 0.075) * 0.55;
    bokeh += bokehDroplet(pAspect, vec2(-0.74 * aspect, -0.42) + drift + vec2(cos(time * 0.44), sin(time * 0.39)) * 0.016, 0.110) * 0.62;
    bokeh += bokehDroplet(pAspect, vec2(-0.62 * aspect,  0.58) + drift + vec2(sin(time * 0.37), cos(time * 0.49)) * 0.014, 0.082) * 0.52;

    float bokehAlpha = bokeh * (0.045 + 0.055 * fluidLevel);
    col += vec3(0.95, 0.86, 0.82) * bokehAlpha + bloomCol * bokeh * 0.18;

    // 4) Authentic endoscopic peripheral vignette & dark aperture falloff
    float vigR = length(vec2(centered.x * 0.88, centered.y * 0.96));
    float vig = 1.0 - smoothstep(0.68, 1.38, vigR) * 0.72;
    col *= vig * edgeMask;

    // 5) Filmic ACES tone mapping + sRGB encoding + anti-banding micro-dither
    vec3 mapped = acesFilmic(col * 1.12);
    vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
    float dither = (hash12(gl_FragCoord.xy + fract(time) * 17.0) - 0.5) / 255.0;
    fragColor = vec4(clamp(srgb + dither, 0.0, 1.0), 1.0);
}
"""
}
