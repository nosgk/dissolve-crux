Shader "DissolveCrux/GastricMucosaURP"
{
    Properties
    {
        _MasterNormalMap ("Master Baked Normal (OpenGL)", 2D) = "bump" {}
        _MasterAOThickMap ("Master Packed (R=AO G=Curv B=Thick A=Crest)", 2D) = "white" {}
        _DetailNormalMap ("Mucosa Micro-Detail Normal", 2D) = "bump" {}
        _CapillaryMap ("Submucosal Capillary & Blush (R=Vein G=Blush B=Swell)", 2D) = "gray" {}
        _FoamMap ("Lacy Saliva/CO2 Foam RGBA", 2D) = "black" {}

        // Proven v1.0 clinical velvety histological detail maps (soft desaturated rosy-flesh, HSV S=22%..38%)
        _MucosaAlbedoMap ("V1 Body Mucosa Albedo", 2D) = "white" {}
        _MucosaNormalMap ("V1 Body Rugae Normal", 2D) = "bump" {}
        _MucosaHeightMap ("V1 Body Rugae Height", 2D) = "gray" {}
        _MucosaRoughnessMap ("V1 Body Mucus Roughness", 2D) = "gray" {}
        _AntrumAlbedoMap ("V1 Antrum Albedo + Swell(A)", 2D) = "white" {}
        _DuodenumAlbedoMap ("V1 Duodenum Albedo + Kerckring(A)", 2D) = "white" {}
        _EsophagusAlbedoMap ("V1 Esophagus Albedo + Columns(A)", 2D) = "white" {}

        _NormalStrength ("Master Baked Normal Strength", Range(0, 2)) = 0.0
        _RugaeNormalStrength ("Interlacing Rugae Normal Strength", Range(0, 2)) = 0.88
        _DetailNormalStrength ("Micro Detail Normal Strength", Range(0, 1)) = 0.22
        _DetailTiling ("Detail UV Tiling", Range(1, 24)) = 6.5

        _BodyBaseColor ("Fundus/Body Tint Multiplier", Color) = (0.95, 0.92, 0.93, 1)
        _AntrumBaseColor ("Angulus/Antrum Tint Multiplier", Color) = (0.97, 0.94, 0.94, 1)
        _DuodenumBaseColor ("Duodenum Tint Multiplier", Color) = (0.98, 0.96, 0.96, 1)
        _EsophagusBaseColor ("Esophagus Tint Multiplier", Color) = (0.98, 0.97, 0.97, 1)
        _ValleyTint ("Groove Valley Plum-Sepia Tint", Color) = (0.48, 0.34, 0.38, 1)
        _SssTint ("Volumetric SSS Peachy-Rose", Color) = (0.85, 0.57, 0.55, 1)
        _DeepCavityColor ("Deep Cavity Falloff", Color) = (0.014, 0.007, 0.010, 1)

        _LedPrimaryPower ("Primary Coaxial LED Power", Range(0.2, 4.0)) = 1.46
        _LedSecondaryPower ("Secondary Coaxial LED Power", Range(0.0, 2.0)) = 0.55
        _Wetness ("Wet Mucus Film Boost", Range(0.2, 2.0)) = 0.94
    }

    SubShader
    {
        Tags
        {
            "RenderPipeline" = "UniversalPipeline"
            "RenderType" = "Opaque"
            "Queue" = "Geometry"
        }

        HLSLINCLUDE
        #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

        float4 _GastricWaveParams; // x = peristalsisPhase, y = waveStrength (0..1), z = waveCenterS, w = rugaeHeave (0..1)
        float4 _GastricCamUp;      // xyz = camera up, w = pylorusAperture (0=closed .. 1=open)

        // Shared hydraulic smooth vertex displacement used by Forward, DepthOnly, and DepthNormals
        float3 ComputeLivingGastricPosOS(float3 positionOS, float3 normalOS, float4 vColor, float2 uv1, float2 uv2)
        {
            float axialS      = vColor.r;
            float rugaeW      = vColor.g;
            float zSigned     = uv1.x;
            float pylorusMask = saturate(uv1.y);
            float theta       = uv2.x * TWO_PI;

            // STRICT Non-Peristaltic Fundus (s < 0.20 NEVER undergoes phasic peristalsis!)
            float corpusGate = smoothstep(0.20, 0.28, axialS) * smoothstep(0.86, 0.81, axialS) * smoothstep(0.05, 0.25, zSigned);
            float periPhase  = _GastricWaveParams.x;
            float waveStr    = _GastricWaveParams.y;
            float rugaeHeave = _GastricWaveParams.w;

            float rugaePulse = sin(axialS * 14.0 - periPhase + 0.6 * cos(theta * 2.0)) * rugaeW * rugaeHeave * corpusGate;
            float microSwell = sin(axialS * 9.5 - periPhase * 1.15 + theta) * 0.5 * waveStr * corpusGate;

            // Smooth additional pyloric sphincter rosette closure when aperture approaches 0 (plush puckered clinical rosette!)
            float closure = 1.0 - saturate(_GastricCamUp.w);
            float rosettePinch = closure * closure * smoothstep(0.25, 0.95, pylorusMask) * 0.054 * (0.88 + 0.12 * cos(11.0 * theta));

            float dispInward = (rugaePulse * 0.014 + microSwell * 0.010 + rosettePinch);
            return positionOS + normalOS * dispInward;
        }
        ENDHLSL

        Pass
        {
            Name "GastricMucosaForward"
            Tags { "LightMode" = "UniversalForward" }

            Cull Back
            ZWrite On
            ZTest LEqual

            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment frag

            TEXTURE2D(_MasterNormalMap);     SAMPLER(sampler_MasterNormalMap);
            TEXTURE2D(_MasterAOThickMap);    SAMPLER(sampler_MasterAOThickMap);
            TEXTURE2D(_DetailNormalMap);     SAMPLER(sampler_DetailNormalMap);
            TEXTURE2D(_CapillaryMap);        SAMPLER(sampler_CapillaryMap);
            TEXTURE2D(_FoamMap);             SAMPLER(sampler_FoamMap);

            TEXTURE2D(_MucosaAlbedoMap);     SAMPLER(sampler_MucosaAlbedoMap);
            TEXTURE2D(_MucosaNormalMap);     SAMPLER(sampler_MucosaNormalMap);
            TEXTURE2D(_MucosaHeightMap);     SAMPLER(sampler_MucosaHeightMap);
            TEXTURE2D(_MucosaRoughnessMap);  SAMPLER(sampler_MucosaRoughnessMap);
            TEXTURE2D(_AntrumAlbedoMap);     SAMPLER(sampler_AntrumAlbedoMap);
            TEXTURE2D(_DuodenumAlbedoMap);   SAMPLER(sampler_DuodenumAlbedoMap);
            TEXTURE2D(_EsophagusAlbedoMap);  SAMPLER(sampler_EsophagusAlbedoMap);

            CBUFFER_START(UnityPerMaterial)
                float _NormalStrength;
                float _RugaeNormalStrength;
                float _DetailNormalStrength;
                float _DetailTiling;
                float4 _BodyBaseColor;
                float4 _AntrumBaseColor;
                float4 _DuodenumBaseColor;
                float4 _EsophagusBaseColor;
                float4 _ValleyTint;
                float4 _SssTint;
                float4 _DeepCavityColor;
                float _LedPrimaryPower;
                float _LedSecondaryPower;
                float _Wetness;
            CBUFFER_END

            float4 _GastricCamPos;        // xyz = endoscope tip world pos, w = timeSec
            float4 _GastricCamRight;      // xyz = camera right, w = reverbWet (0..1)
            float4 _GastricCamForward;    // xyz = camera forward, w = cardiaLesSqueeze (0..1)
            float4 _GastricFluidInfo;     // x = fluidLevelY, y = fluidLevelNorm, z = turbidity, w = carbonation
            float4 _GastricFluidTint;     // rgb = linear fluid tint, a = unused

            struct Attributes
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                float4 tangentOS  : TANGENT;
                float2 uv0        : TEXCOORD0;
                float2 uv1        : TEXCOORD1;
                float2 uv2        : TEXCOORD2;
                float4 color      : COLOR;
            };

            struct Varyings
            {
                float4 positionCS  : SV_POSITION;
                float3 positionWS  : TEXCOORD0;
                float3 normalWS    : TEXCOORD1;
                float3 tangentWS   : TEXCOORD2;
                float3 bitangentWS : TEXCOORD3;
                float2 thetaCS     : TEXCOORD4; // Interpolated (cos(theta), sin(theta)) -> 100% SEAM-FREE atan2!
                float4 anat1       : TEXCOORD5; // x=axialS, y=rugaeW, z=sculptCrest, w=sssThick
                float4 anat2       : TEXCOORD6; // x=zSigned, y=pylorusMask, z=uv0.x, w=duodMask
                float3 restPosOS   : TEXCOORD7;
            };

            float hash21(float2 p)
            {
                p = frac(p * float2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return frac(p.x * p.y);
            }

            float vnoise2(float2 p)
            {
                float2 i = floor(p);
                float2 f = frac(p);
                float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
                float a = hash21(i);
                float b = hash21(i + float2(1.0, 0.0));
                float c = hash21(i + float2(0.0, 1.0));
                float d = hash21(i + float2(1.0, 1.0));
                return lerp(lerp(a, b, u.x), lerp(c, d, u.x), u.y);
            }

            float vnoise3(float3 p)
            {
                float iz = floor(p.z);
                float fz = p.z - iz;
                fz = fz * fz * (3.0 - 2.0 * fz);
                float a = vnoise2(p.xy + float2(iz * 19.19, iz * 37.41));
                float b = vnoise2(p.xy + float2((iz + 1.0) * 19.19, (iz + 1.0) * 37.41));
                return lerp(a, b, fz);
            }

            float ggxSpec(float ndh, float ndv, float ndl, float rough)
            {
                float a = max(rough * rough, 0.0025);
                float a2 = a * a;
                float denom = ndh * ndh * (a2 - 1.0) + 1.0;
                float D = a2 / max(PI * denom * denom, 1e-5);
                float k = (rough + 1.0);
                k = (k * k) * 0.125;
                float gV = ndv / max(ndv * (1.0 - k) + k, 1e-4);
                float gL = ndl / max(ndl * (1.0 - k) + k, 1e-4);
                return D * gV * gL / max(4.0 * ndv * ndl, 1e-4);
            }

            // Seam-free triplanar helpers for Fundus blind pole (zero pinch, zero seam!)
            float4 sampleTriplanarRGBA(TEXTURE2D_PARAM(tex, samp), float3 p, float3 w, float scale)
            {
                return SAMPLE_TEXTURE2D(tex, samp, p.yz * scale) * w.x
                     + SAMPLE_TEXTURE2D(tex, samp, p.xz * scale) * w.y
                     + SAMPLE_TEXTURE2D(tex, samp, p.xy * scale) * w.z;
            }

            float3 sampleTriplanarWorldNormal(TEXTURE2D_PARAM(tex, samp), float3 p, float3 geomN, float3 w, float scale, float strength)
            {
                float3 tX = UnpackNormalScale(SAMPLE_TEXTURE2D(tex, samp, p.yz * scale), strength);
                float3 tY = UnpackNormalScale(SAMPLE_TEXTURE2D(tex, samp, p.xz * scale), strength);
                float3 tZ = UnpackNormalScale(SAMPLE_TEXTURE2D(tex, samp, p.xy * scale), strength);
                float3 nX = float3(0.0, tX.y, tX.x);
                float3 nY = float3(tY.x, 0.0, tY.y);
                float3 nZ = float3(tZ.x, tZ.y, 0.0);
                return normalize(geomN + (nX * w.x + nY * w.y + nZ * w.z));
            }

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                float3 posOS = ComputeLivingGastricPosOS(IN.positionOS.xyz, IN.normalOS, IN.color, IN.uv1, IN.uv2);
                VertexPositionInputs posInputs = GetVertexPositionInputs(posOS);
                VertexNormalInputs normInputs = GetVertexNormalInputs(IN.normalOS, IN.tangentOS);

                OUT.positionCS  = posInputs.positionCS;
                OUT.positionWS  = posInputs.positionWS;
                OUT.normalWS    = normalize(normInputs.normalWS);
                OUT.tangentWS   = normalize(normInputs.tangentWS);
                OUT.bitangentWS = normalize(normInputs.bitangentWS);
                float vTheta    = IN.uv2.x * TWO_PI;
                OUT.thetaCS     = float2(cos(vTheta), sin(vTheta));
                OUT.anat1       = IN.color;
                OUT.anat2       = float4(IN.uv1.x, IN.uv1.y, IN.uv0.x, IN.uv2.y);
                OUT.restPosOS   = IN.positionOS.xyz;
                return OUT;
            }

            half4 frag(Varyings IN) : SV_Target
            {
                float timeSec    = _GastricCamPos.w;
                float reverbWet  = saturate(_GastricCamRight.w);
                float aperture   = saturate(_GastricCamUp.w);
                float lesSqueeze = saturate(_GastricCamForward.w);

                float fluidLevelY = _GastricFluidInfo.x;
                float fluidLevel  = saturate(_GastricFluidInfo.y);
                float fluidTurb   = saturate(_GastricFluidInfo.z);
                float3 fluidTint  = max(_GastricFluidTint.rgb, float3(0.02, 0.02, 0.02));

                float axialS      = saturate(IN.anat1.x);
                float rugaeW      = saturate(IN.anat1.y);
                float sculptCrest = saturate(IN.anat1.z);
                float vtxSssThick = saturate(IN.anat1.w);

                float zSigned     = IN.anat2.x;
                float pylorusMask = saturate(IN.anat2.y);
                // Reconstruct continuous wrap-free theta from interpolated (cos, sin) -> ZERO 6-o'clock seam strip!
                float theta       = atan2(IN.thetaCS.y, IN.thetaCS.x); // [-PI .. +PI]
                float thetaNorm   = frac(theta / TWO_PI + 1.0);
                float duodMask    = saturate(IN.anat2.w);
                float antrumW     = smoothstep(0.54, 0.67, axialS) * (1.0 - duodMask);

                // Smooth pole blending near blind Fundus dome (s < 0.08) so UV wrap never pinches
                float nearFundusPole = 1.0 - smoothstep(0.02, 0.13, axialS);
                float3 geomN = normalize(IN.normalWS);
                float3 triW = pow(abs(geomN) + 1e-4, 4.0);
                triW /= max(triW.x + triW.y + triW.z, 1e-5);

                // Exact continuous screen-space derivatives of theta using (cos, sin) chain rule (ZERO wrap discontinuity!)
                float2 cs = normalize(IN.thetaCS + float2(1e-6, 0.0));
                float dThDx = (cs.x * ddx(cs.y) - cs.y * ddx(cs.x)) / TWO_PI;
                float dThDy = (cs.x * ddy(cs.y) - cs.y * ddy(cs.x)) / TWO_PI;
                float dSDx = ddx(axialS);
                float dSDy = ddy(axialS);

                float2 anatUV    = float2(thetaNorm * 3.0, axialS * 5.2);
                float2 dAnatDx   = float2(dThDx * 3.0, dSDx * 5.2);
                float2 dAnatDy   = float2(dThDy * 3.0, dSDy * 5.2);

                float2 detUV     = float2(thetaNorm * 3.0, axialS * _DetailTiling);
                float2 dDetDx    = float2(dThDx * 3.0, dSDx * _DetailTiling);
                float2 dDetDy    = float2(dThDy * 3.0, dSDy * _DetailTiling);

                // 1) Pure seam-free per-vertex macro AO/Thickness (ZERO UV0 Smart-UV island edges!)
                float bakedAO    = 1.0;
                float bakedThick = vtxSssThick;

                // 2) Seam-free clinical detail textures with explicit wrapped mip gradients
                float3 capSample  = SAMPLE_TEXTURE2D_GRAD(_CapillaryMap, sampler_CapillaryMap, detUV * 0.65, dDetDx * 0.65, dDetDy * 0.65).rgb;
                float veinMask    = capSample.r;
                float blushVar    = capSample.g;
                float muscleSwell = capSample.b;

                float4 antrumTapAnat = SAMPLE_TEXTURE2D_GRAD(_AntrumAlbedoMap, sampler_AntrumAlbedoMap, anatUV * float2(1.0, 1.05), dAnatDx * float2(1.0, 1.05), dAnatDy * float2(1.0, 1.05));
                float4 antrumTapTri  = sampleTriplanarRGBA(TEXTURE2D_ARGS(_AntrumAlbedoMap, sampler_AntrumAlbedoMap), IN.positionWS, triW, 1.25);
                float4 antrumTap     = lerp(antrumTapAnat, antrumTapTri, nearFundusPole);
                float aH0            = antrumTap.a;
                float3 antrumTexLin  = antrumTap.rgb * _AntrumBaseColor.rgb;

                float3 bodyTexAnat = SAMPLE_TEXTURE2D_GRAD(_MucosaAlbedoMap, sampler_MucosaAlbedoMap, anatUV, dAnatDx, dAnatDy).rgb;
                float3 bodyTexTri  = sampleTriplanarRGBA(TEXTURE2D_ARGS(_MucosaAlbedoMap, sampler_MucosaAlbedoMap), IN.positionWS, triW, 1.35).rgb;
                float3 bodyTexLin  = lerp(bodyTexAnat, bodyTexTri, nearFundusPole) * _BodyBaseColor.rgb;

                float hAnat   = SAMPLE_TEXTURE2D_GRAD(_MucosaHeightMap, sampler_MucosaHeightMap, anatUV, dAnatDx, dAnatDy).r;
                float hTri    = sampleTriplanarRGBA(TEXTURE2D_ARGS(_MucosaHeightMap, sampler_MucosaHeightMap), IN.positionWS, triW, 1.35).r;
                float rawTexH = lerp(hAnat, hTri, nearFundusPole);

                float rAnat    = SAMPLE_TEXTURE2D_GRAD(_MucosaRoughnessMap, sampler_MucosaRoughnessMap, anatUV, dAnatDx, dAnatDy).r;
                float rTri     = sampleTriplanarRGBA(TEXTURE2D_ARGS(_MucosaRoughnessMap, sampler_MucosaRoughnessMap), IN.positionWS, triW, 1.35).r;
                float texRough = clamp(lerp(rAnat, rTri, nearFundusPole), 0.18, 0.42);

                // Subtle 3D domain-warped interlacing groove accent breaking straight-line regularity (v1.0 signature!)
                float3 wP = IN.positionWS * 2.4;
                float warpN = vnoise3(wP + float3(2.1, 4.7, 1.3)) * 1.8;
                float crossGroove = 0.5 + 0.5 * sin(wP.z * 3.8 + wP.x * 2.9 + warpN) * cos(wP.y * 3.4 - wP.x * 2.5 - warpN * 0.7);
                float rugaeTexBlend = smoothstep(0.05, 0.36, rugaeW);
                float texHeight = lerp(aH0, saturate(rawTexH * 0.76 + crossGroove * 0.24), rugaeTexBlend);

                // 100% SEAM-FREE continuous anatomical tangent frame from screen-space derivatives of continuous (theta, axialS)
                // Completely eliminates ALL UV0 Smart-UV island edges AND ALL 6-o'clock wrap discontinuities!
                float3 dPdx = ddx(IN.positionWS);
                float3 dPdy = ddy(IN.positionWS);
                float cotDet = dThDx * dSDy - dThDy * dSDx;
                float invCotDet = (abs(cotDet) > 1e-8) ? (1.0 / cotDet) : 0.0;
                float3 rawT = (dPdx * dSDy - dPdy * dSDx) * invCotDet;
                float3 rawB = (dPdy * dThDx - dPdx * dThDy) * invCotDet;
                float3 orthoT = rawT - geomN * dot(rawT, geomN);
                float3 T = (dot(orthoT, orthoT) > 1e-8) ? normalize(orthoT) : normalize(IN.tangentWS);
                float3 cB = cross(geomN, T);
                float3 B = normalize(cB) * (dot(cB, rawB) < 0.0 ? -1.0 : 1.0);

                // Sample v1.0 interlacing rugae normal + subtle micro-detail normal using continuous wrapped gradients (ZERO UV0 seam!)
                float rugaeStr  = _RugaeNormalStrength * rugaeTexBlend * (1.0 - antrumW * 0.85) * (1.0 - duodMask);
                float3 rugaeTS  = UnpackNormalScale(SAMPLE_TEXTURE2D_GRAD(_MucosaNormalMap, sampler_MucosaNormalMap, anatUV, dAnatDx, dAnatDy), rugaeStr);
                float3 detTS    = UnpackNormalScale(SAMPLE_TEXTURE2D_GRAD(_DetailNormalMap, sampler_DetailNormalMap, detUV, dDetDx, dDetDy), _DetailNormalStrength);
                float3 finalTS  = normalize(float3(
                    rugaeTS.xy + detTS.xy * 0.65,
                    max(rugaeTS.z * detTS.z, 0.25)
                ));
                float3 anatN = normalize(T * finalTS.x + B * finalTS.y + geomN * finalTS.z);
                // Seamless triplanar normal across blind Fundus dome so Fundus has rich velvety relief right at the apex!
                float3 poleN = sampleTriplanarWorldNormal(TEXTURE2D_ARGS(_MucosaNormalMap, sampler_MucosaNormalMap), IN.positionWS, geomN, triW, 1.35, 0.78);
                float3 N = normalize(lerp(anatN, poleN, nearFundusPole));

                // 3) Organic Fine-Scalloped Wavy Z-Line (Squamocolumnar Junction)
                float zWave = 0.022 * sin(theta * 4.0 + 0.5)
                            + 0.016 * cos(theta * 6.0 - 0.8)
                            + 0.012 * sin(theta * 8.0 + 1.3)
                            + 0.008 * cos(theta * 11.0 - 0.4);
                float zAdj = zSigned - zWave;
                float esophMask = 1.0 - smoothstep(-0.042, 0.042, zAdj);
                float zRimU = zAdj / 0.048;
                float zRim = exp(-(zRimU * zRimU)) * (1.0 - smoothstep(1.2, 2.5, abs(zSigned)));

                // 4) 4 Clinical-Cinematic Desaturated Histological Zones (1:1 v1.0 velvety rosy-flesh palette!)
                float relief = saturate(sculptCrest * 0.58 + texHeight * 0.42);
                float softBlush = (blushVar - 0.5) * 0.08;

                // Zone A: Fundus & Gastric Body (moody plum-sepia valleys + desaturated rosy-flesh crowns!)
                float swellTone = lerp(0.90, 1.06, smoothstep(0.16, 0.84, aH0 * 0.55 + muscleSwell * 0.45));
                float3 smoothBodyLin = antrumTexLin * float3(0.94, 0.88, 0.89) * swellTone;
                float3 bodyBase = lerp(smoothBodyLin, bodyTexLin, rugaeTexBlend) * (1.0 + softBlush);
                float3 bodyCol = lerp(bodyBase * _ValleyTint.rgb, bodyBase * float3(1.07, 1.02, 1.01), smoothstep(0.08, 0.84, relief));
                bodyCol = lerp(bodyCol, bodyCol * float3(0.93, 0.69, 0.72), veinMask * 0.22 * (1.0 - rugaeW * 0.40));

                // Zone B: Angular Incisura / Lesser Curvature / Antrum / Pylorus
                float3 antrumCol = antrumTexLin * (1.0 + softBlush * 0.75) * swellTone;
                antrumCol = lerp(antrumCol, antrumCol * float3(0.92, 0.68, 0.71), veinMask * 0.28);

                // Converging soft plum-rose pleats ONLY when pyloric sphincter contracts closed
                float closure = 1.0 - aperture;
                float flCrease = saturate(0.5 + 0.5 * sin(13.0 * theta + 0.3 * sin(3.0 * theta)));
                float pylCrease = pow(flCrease, 2.2) * closure * smoothstep(0.22, 0.90, pylorusMask);
                antrumCol *= lerp(float3(1, 1, 1), float3(0.52, 0.37, 0.41), pylCrease * 0.86);

                // Zone C: Duodenum D1/D2 (pale silky rosy-blush crescentic Kerckring folds)
                float4 duodTap = SAMPLE_TEXTURE2D_GRAD(_DuodenumAlbedoMap, sampler_DuodenumAlbedoMap, anatUV * float2(1.0, 0.95), dAnatDx * float2(1.0, 0.95), dAnatDy * float2(1.0, 0.95));
                float3 duodBase = duodTap.rgb * _DuodenumBaseColor.rgb * (1.0 + softBlush * 0.6);
                float crescentRelief = saturate(sculptCrest * 0.70 + duodTap.a * 0.30);
                float3 duodCol = lerp(duodBase * float3(0.54, 0.43, 0.47), duodBase * float3(1.08, 1.04, 1.04), smoothstep(0.12, 0.85, crescentRelief));

                // Zone D: Distal Esophagus (pearlescent blush-rose longitudinal columns)
                float2 esophUV  = float2(thetaNorm * 2.0, zSigned * 1.9);
                float2 dEsophDx = float2(dThDx * 2.0, ddx(zSigned * 1.9));
                float2 dEsophDy = float2(dThDy * 2.0, ddy(zSigned * 1.9));
                float4 esophTap = SAMPLE_TEXTURE2D_GRAD(_EsophagusAlbedoMap, sampler_EsophagusAlbedoMap, esophUV, dEsophDx, dEsophDy);
                float3 esophBase = esophTap.rgb * _EsophagusBaseColor.rgb * (1.0 + softBlush * 0.5);
                float esophRelief = saturate(sculptCrest * 0.60 + esophTap.a * 0.40);
                float3 esophCol = lerp(esophBase * float3(0.56, 0.43, 0.47), esophBase * float3(1.09, 1.05, 1.05), smoothstep(0.10, 0.84, esophRelief));
                esophCol = lerp(esophCol, esophCol * float3(0.93, 0.68, 0.72), veinMask * 0.30);
                esophCol *= lerp(1.0, 0.74, lesSqueeze * (1.0 - esophRelief) * 0.75);

                // Seamless 4-zone histological blend
                float3 mucosaAlbedo = lerp(bodyCol, antrumCol, antrumW);
                mucosaAlbedo = lerp(mucosaAlbedo, duodCol, duodMask);
                mucosaAlbedo = lerp(mucosaAlbedo, esophCol, esophMask);
                mucosaAlbedo = lerp(mucosaAlbedo, mucosaAlbedo * float3(0.95, 0.80, 0.82), zRim * 0.35);

                // 5) Tightened Supraline Wetting Band & Crevice Saliva Foam (strictly hugs fluid shoreline!)
                float inPoolAnatomy = smoothstep(0.0, 0.06, axialS) * smoothstep(0.68, 0.52, axialS) * (1.0 - esophMask) * (1.0 - duodMask);
                float hAboveFluid = IN.positionWS.y - fluidLevelY;
                float wetBand = exp(-max(hAboveFluid, 0.0) * 14.5) * smoothstep(-0.06, 0.012, hAboveFluid) * inPoolAnatomy;
                float submerged = smoothstep(0.012, -0.040, hAboveFluid) * inPoolAnatomy;

                float wetDarken = saturate(wetBand * 0.55 + submerged * 0.32);
                mucosaAlbedo *= lerp(1.0, 0.84, wetDarken);
                mucosaAlbedo = lerp(mucosaAlbedo, mucosaAlbedo * lerp(float3(1, 1, 1), fluidTint * 1.12, 0.42), wetDarken * fluidTurb * 0.48);

                float inCrevice = (1.0 - smoothstep(0.08, 0.44, relief)) * (0.25 + 0.75 * rugaeW);
                float4 foamTap = SAMPLE_TEXTURE2D(_FoamMap, sampler_FoamMap, IN.positionWS.xz * 3.0 + float2(timeSec * 0.008, -timeSec * 0.006));
                float clingFoam = foamTap.a * saturate(inCrevice * wetBand * (0.45 + 0.55 * fluidLevel)) * (1.0 - submerged);

                // 6) Dual Coaxial Endoscopic LED Lighting calibrated for 10x studio lumen scale
                float3 camPos = _GastricCamPos.xyz;
                float3 camR = _GastricCamRight.xyz;
                float3 camU = _GastricCamUp.xyz;
                float3 camF = _GastricCamForward.xyz;
                float3 V = normalize(camPos - IN.positionWS);

                float3 lightPos1 = camPos + camR * 0.032 + camU * 0.022 + camF * 0.015;
                float3 lightPos2 = camPos - camR * 0.032 - camU * 0.018 + camF * 0.015;

                float3 toL1 = lightPos1 - IN.positionWS;
                float d1 = length(toL1);
                float3 L1 = toL1 / max(d1, 0.001);

                float3 toL2 = lightPos2 - IN.positionWS;
                float d2 = length(toL2);
                float3 L2 = toL2 / max(d2, 0.001);

                float nearFloor1 = 0.48 * exp(-d1 * d1 * 2.6);
                float nearFloor2 = 0.48 * exp(-d2 * d2 * 2.6);
                float atten1 = _LedPrimaryPower / (0.62 + 0.46 * d1 + 1.18 * d1 * d1 + nearFloor1);
                float atten2 = _LedSecondaryPower / (0.68 + 0.48 * d2 + 1.22 * d2 * d2 + nearFloor2);
                float3 ledTint = float3(1.00, 0.985, 0.978);

                // 7) Deep Moody Sculptural Crevice AO + Volumetric Peachy-Rose SSS
                float bodyAo   = lerp(0.20, 1.0, smoothstep(0.06, 0.80, relief)) * bakedAO;
                float antrumAo = (1.0 - pylCrease * 0.62) * lerp(0.88, 1.0, aH0) * bakedAO;
                float duodAo   = lerp(0.30, 1.0, smoothstep(0.10, 0.82, crescentRelief)) * bakedAO;
                float esophAo  = lerp(0.46, 1.0, smoothstep(0.08, 0.82, esophRelief)) * (1.0 - lesSqueeze * (1.0 - esophRelief) * 0.36);

                // Darken occluded interior beyond a tightly closed pyloric rosette so closed pylorus reads unmistakably shut
                float closedDuodShadow = lerp(1.0, 0.16, closure * closure * smoothstep(0.05, 0.45, duodMask));

                float valleyAo = lerp(bodyAo, antrumAo, antrumW);
                valleyAo = lerp(valleyAo, duodAo * closedDuodShadow, duodMask);
                valleyAo = lerp(valleyAo, esophAo, esophMask);

                float ndv = max(dot(N, V), 0.001);
                float rawNdl1 = dot(N, L1);
                float rawNdl2 = dot(N, L2);
                float ndl1 = max(rawNdl1, 0.0);
                float ndl2 = max(rawNdl2, 0.0);

                float sssThick = saturate(bakedThick * 0.40 + vtxSssThick * 0.60);
                float3 wrapRGB = lerp(float3(0.45, 0.31, 0.29), float3(0.43, 0.34, 0.33), esophMask * 0.65 + duodMask * 0.65);
                float3 wrap1 = saturate((rawNdl1.xxx + wrapRGB) / (1.0 + wrapRGB));
                float3 wrap2 = saturate((rawNdl2.xxx + wrapRGB) / (1.0 + wrapRGB));

                float oneMinusNdv = max(0.0, 1.0 - ndv);
                float grazingRim = pow(oneMinusNdv, 2.5) * (0.24 + 0.76 * sssThick);
                float b1 = (rawNdl1 - 0.08) / 0.40;
                float b2 = (rawNdl2 - 0.08) / 0.40;
                float band1 = exp(-(b1 * b1));
                float band2 = exp(-(b2 * b2));

                float3 sssTint = lerp(_SssTint.rgb, float3(0.88, 0.62, 0.60), antrumW * 0.45 + duodMask * 0.60 + esophMask * 0.65);
                float3 sss1 = sssTint * (band1 * 0.09 + grazingRim * 0.11 * wrap1.r) * (0.45 + 0.55 * sssThick);
                float3 sss2 = sssTint * (band2 * 0.07 + grazingRim * 0.08 * wrap2.r) * (0.45 + 0.55 * sssThick);

                float3 diff1 = mucosaAlbedo * lerp(ndl1.xxx, wrap1, 0.58) + sss1;
                float3 diff2 = mucosaAlbedo * lerp(ndl2.xxx, wrap2, 0.58) + sss2;

                // 8) Silky Wet Mucus Film Specular Ribbons with Curvature AA
                float wetFilmBoost = (_Wetness * 0.85) + reverbWet * 0.16 + wetBand * 0.44;
                float baseRough = lerp(texRough, lerp(0.20, 0.32, aH0), antrumW * 0.80);
                baseRough = lerp(baseRough, 0.24, duodMask * 0.6 + esophMask * 0.6);
                float roughBase = clamp(baseRough - wetBand * 0.05, 0.18, 0.42);

                float3 dNdx = ddx(N);
                float3 dNdy = ddy(N);
                float normalVar = saturate(max(dot(dNdx, dNdx), dot(dNdy, dNdy)) * 5.0) * 0.28;
                float specAaRough = sqrt(normalVar) * 0.42;

                float3 filmSwell = (float3(
                    vnoise3(IN.positionWS * 4.0 + float3(timeSec * 0.035, 0.0, 0.0)),
                    vnoise3(IN.positionWS * 4.0 + float3(3.7, timeSec * 0.03, 1.9)),
                    vnoise3(IN.positionWS * 4.0 + float3(7.1, 1.5, -timeSec * 0.03))
                ) - 0.5) * 0.022;
                float3 coatN = normalize(N + filmSwell);

                float3 H1 = normalize(L1 + V);
                float3 H2 = normalize(L2 + V);
                float ndh1 = max(dot(N, H1), 0.0);
                float ndh2 = max(dot(N, H2), 0.0);
                float cNdv = max(dot(coatN, V), 0.001);
                float cNdl1 = max(dot(coatN, L1), 0.0);
                float cNdl2 = max(dot(coatN, L2), 0.0);
                float cNdh1 = max(dot(coatN, H1), 0.0);
                float cNdh2 = max(dot(coatN, H2), 0.0);

                float fresBase = 0.024 + (1.0 - 0.024) * pow(oneMinusNdv, 4.8);
                float fresCoat = 0.024 + (1.0 - 0.024) * pow(max(0.0, 1.0 - cNdv), 4.8);

                float closeCalm = lerp(1.0, 0.64, smoothstep(0.95, 0.28, d1));
                float aaBroadRough = clamp(roughBase + specAaRough * 0.50, 0.18, 0.48);
                float broad1 = ggxSpec(ndh1, ndv, max(ndl1, 0.05), aaBroadRough) * fresBase * ndl1 * 0.22 * closeCalm;
                float broad2 = ggxSpec(ndh2, ndv, max(ndl2, 0.05), aaBroadRough) * fresBase * ndl2 * 0.16 * closeCalm;

                float coatRough = clamp(lerp(0.11, 0.18, roughBase) - wetBand * 0.015 + specAaRough, 0.105, 0.30);
                float mucusPool = smoothstep(0.28, 0.80, vnoise3(IN.positionWS * 3.8 + float3(1.1, 2.7, timeSec * 0.022)));
                float coat1 = ggxSpec(cNdh1, cNdv, max(cNdl1, 0.04), coatRough) * (0.34 + 0.72 * fresCoat) * cNdl1 * 0.095 * closeCalm;
                float coat2 = ggxSpec(cNdh2, cNdv, max(cNdl2, 0.04), coatRough) * (0.34 + 0.72 * fresCoat) * cNdl2 * 0.065 * closeCalm;
                float ribbonAaDamp = 1.0 / (1.0 + normalVar * 32.0);
                float liquidRibbon = (pow(cNdh1, 68.0) * cNdl1 + pow(cNdh2, 68.0) * cNdl2 * 0.68) * (0.42 + 0.68 * mucusPool) * ribbonAaDamp * closeCalm;

                float crestSpecGate = lerp(0.28, 1.0, smoothstep(0.15, 0.72, relief));
                float3 spec1 = (float3(1.0, 0.96, 0.96) * broad1 + float3(1.0, 0.985, 0.99) * min((coat1 + liquidRibbon * 0.34) * wetFilmBoost, 0.82)) * crestSpecGate * closedDuodShadow;
                float3 spec2 = (float3(1.0, 0.96, 0.96) * broad2 + float3(1.0, 0.985, 0.99) * min(coat2 * wetFilmBoost, 0.48)) * crestSpecGate * closedDuodShadow;

                // 9) Moody Plum-Sepia Intracavity Bounce + Open Duodenum Soft Fill
                float bounceFalloff = 0.25 + 0.75 / (1.0 + 0.55 * d1 * d1);
                float3 bounceTint = lerp(float3(0.080, 0.046, 0.052), float3(0.085, 0.060, 0.066), duodMask + esophMask * 0.70);
                float3 intracavityBounce = mucosaAlbedo * bounceTint * valleyAo * bounceFalloff;

                float duodDecay = exp(-max(d1 - 0.55, 0.0) * 0.72);
                float duodOpenBeam = duodMask * smoothstep(0.08, 0.62, aperture) * duodDecay;
                float3 duodFill = mucosaAlbedo * float3(0.22, 0.18, 0.19) * duodOpenBeam * valleyAo * (0.45 + 0.55 * ndv);

                float3 color = intracavityBounce
                             + duodFill
                             + (diff1 * valleyAo + spec1) * ledTint * atten1
                             + (diff2 * valleyAo + spec2) * ledTint * atten2;

                // Cling saliva micro-foam along wet shoreline crevices
                float3 foamCol = foamTap.rgb * float3(0.95, 0.96, 0.98) * (0.14 + 0.86 * (atten1 + atten2 * 0.5)) * ledTint;
                color = lerp(color, foamCol, clamp(clingFoam * 0.56, 0.0, 0.52));

                // Authentic dark cavernous lumen depth falloff
                float farFade = smoothstep(1.10, 2.85, d1);
                color = lerp(color, _DeepCavityColor.rgb, farFade * 0.82);

                return half4(max(color, float3(0, 0, 0)), 1.0);
            }
            ENDHLSL
        }

        Pass
        {
            Name "DepthOnly"
            Tags { "LightMode" = "DepthOnly" }

            ZWrite On
            ColorMask R
            Cull Back

            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex DepthOnlyVert
            #pragma fragment DepthOnlyFrag

            struct DepthAttributes
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                float2 uv1        : TEXCOORD1;
                float2 uv2        : TEXCOORD2;
                float4 color      : COLOR;
            };

            struct DepthVaryings
            {
                float4 positionCS : SV_POSITION;
            };

            DepthVaryings DepthOnlyVert(DepthAttributes IN)
            {
                DepthVaryings OUT;
                float3 posOS = ComputeLivingGastricPosOS(IN.positionOS.xyz, IN.normalOS, IN.color, IN.uv1, IN.uv2);
                OUT.positionCS = TransformObjectToHClip(posOS);
                return OUT;
            }

            half DepthOnlyFrag(DepthVaryings IN) : SV_Target
            {
                return IN.positionCS.z;
            }
            ENDHLSL
        }

        Pass
        {
            Name "DepthNormals"
            Tags { "LightMode" = "DepthNormals" }

            ZWrite On
            Cull Back

            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex DepthNormalsVert
            #pragma fragment DepthNormalsFrag

            struct DNAttr
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                float2 uv1        : TEXCOORD1;
                float2 uv2        : TEXCOORD2;
                float4 color      : COLOR;
            };

            struct DNVary
            {
                float4 positionCS : SV_POSITION;
                float3 normalWS   : TEXCOORD0;
            };

            DNVary DepthNormalsVert(DNAttr IN)
            {
                DNVary OUT;
                float3 posOS = ComputeLivingGastricPosOS(IN.positionOS.xyz, IN.normalOS, IN.color, IN.uv1, IN.uv2);
                OUT.positionCS = TransformObjectToHClip(posOS);
                OUT.normalWS = TransformObjectToWorldNormal(IN.normalOS);
                return OUT;
            }

            half4 DepthNormalsFrag(DNVary IN) : SV_Target
            {
                float3 n = normalize(IN.normalWS);
                return half4(n * 0.5 + 0.5, 0.0);
            }
            ENDHLSL
        }
    }
}
