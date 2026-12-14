Shader "DissolveCrux/GastricFluidLakeURP"
{
    Properties
    {
        _FoamMap ("Lacy Saliva/CO2 Foam RGBA", 2D) = "white" {}
        _LedPrimaryPower ("Primary Coaxial LED Power", Range(0.2, 4.0)) = 1.56
        _LedSecondaryPower ("Secondary Coaxial LED Power", Range(0.0, 2.0)) = 0.62
        _DeepCavityColor ("Deep Cavity Falloff", Color) = (0.018, 0.009, 0.012, 1)
    }

    SubShader
    {
        Tags
        {
            "RenderPipeline" = "UniversalPipeline"
            "RenderType" = "Transparent"
            "Queue" = "Transparent"
        }

        Pass
        {
            Name "GastricFluidForward"
            Tags { "LightMode" = "UniversalForward" }

            Blend SrcAlpha OneMinusSrcAlpha
            Cull Off
            ZWrite Off
            ZTest LEqual

            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment frag

            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/DeclareDepthTexture.hlsl"
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/DeclareOpaqueTexture.hlsl"

            TEXTURE2D(_FoamMap); SAMPLER(sampler_FoamMap);

            CBUFFER_START(UnityPerMaterial)
                float _LedPrimaryPower;
                float _LedSecondaryPower;
                float4 _DeepCavityColor;
            CBUFFER_END

            float4 _GastricCamPos;      // xyz = cam pos, w = timeSec
            float4 _GastricCamRight;    // xyz = right, w = reverbWet
            float4 _GastricCamUp;       // xyz = up, w = pylorusAperture
            float4 _GastricCamForward;  // xyz = forward, w = audioEnv (0..1)
            float4 _GastricFluidInfo;   // x = fluidLevelY, y = fluidLevelNorm, z = turbidity, w = carbonation
            float4 _GastricFluidTint;   // rgb = linear tint, a = bubbleActivity
            float4 _GastricFluidFlow;   // x = sloshTiltX, y = sloshTiltZ, z = emptyingFlow, w = beatPulse

            struct Attributes
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                float2 uv         : TEXCOORD0;
            };

            struct Varyings
            {
                float4 positionCS : SV_POSITION;
                float4 screenPos  : TEXCOORD0;
                float3 positionWS : TEXCOORD1;
                float3 normalWS   : TEXCOORD2;
                float  eyeDepth   : TEXCOORD3;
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

            float fbm2(float2 p)
            {
                float s = 0.0;
                float a = 0.5;
                for (int i = 0; i < 3; i++)
                {
                    s += a * vnoise2(p);
                    p = p * 2.03 + float2(1.7, 3.1);
                    a *= 0.5;
                }
                return s;
            }

            // Procedural shimmering micro-bubbles floating on meniscus & fizzy cola foam!
            float3 microBubbleField(float2 xz, float scale, float t, float carb)
            {
                float2 g = xz * scale;
                float2 id = floor(g);
                float2 lv = frac(g) - 0.5;
                float rim = 0.0;
                float2 slope = float2(0.0, 0.0);
                for (int dy = -1; dy <= 1; dy++)
                {
                    for (int dx = -1; dx <= 1; dx++)
                    {
                        float2 cell = id + float2(dx, dy);
                        float h1 = hash21(cell + float2(11.3, 7.1));
                        if (h1 > lerp(0.55, 0.14, carb))
                        {
                            float h2 = hash21(cell + float2(29.7, 17.3));
                            float h3 = hash21(cell + float2(43.1, 5.9));
                            float2 drift = float2(sin(t * 0.45 + h2 * 6.28), cos(t * 0.38 + h3 * 6.28)) * 0.08;
                            float2 cPos = float2(dx, dy) + (float2(h2, h3) - 0.5) * 0.62 + drift;
                            float2 d = lv - cPos;
                            float dist = length(d);
                            float rad = lerp(0.14, 0.34, h3);
                            if (dist < rad)
                            {
                                float rNorm = dist / max(rad, 0.001);
                                float dome = sqrt(max(0.0, 1.0 - rNorm * rNorm));
                                float rDiff = (rNorm - 0.84) / 0.14;
                                float ring = exp(-(rDiff * rDiff));
                                if (ring > rim)
                                {
                                    rim = ring;
                                    slope = (d / max(rad * max(dome, 0.30), 0.001)) * 0.45;
                                }
                            }
                        }
                    }
                }
                return float3(rim, slope.x, slope.y);
            }

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                float timeSec = _GastricCamPos.w;
                float sloshX  = _GastricFluidFlow.x;
                float sloshZ  = _GastricFluidFlow.y;
                float carb    = saturate(_GastricFluidInfo.w);

                // Strictly gravity-locked horizontal plane with ultra-gentle slosh & slow capillary ripple
                float3 posWS = TransformObjectToWorld(IN.positionOS.xyz);
                float sloshH = posWS.x * sloshX * 0.032 + posWS.z * sloshZ * 0.032;
                float ripple = sin(posWS.x * 8.5 + timeSec * 1.15) * cos(posWS.z * 7.5 - timeSec * 0.92) * (0.0045 + 0.004 * carb);
                posWS.y = _GastricFluidInfo.x + sloshH + ripple;

                OUT.positionWS = posWS;
                OUT.positionCS = TransformWorldToHClip(posWS);
                OUT.screenPos  = ComputeScreenPos(OUT.positionCS);
                OUT.normalWS   = normalize(float3(-sloshX * 0.032, 1.0, -sloshZ * 0.032));
                OUT.eyeDepth   = -TransformWorldToView(posWS).z;
                return OUT;
            }

            half4 frag(Varyings IN) : SV_Target
            {
                float timeSec     = _GastricCamPos.w;
                float audioEnv    = saturate(_GastricCamForward.w);
                float turbidity   = clamp(_GastricFluidInfo.z, 0.04, 0.92);
                float carbonation = saturate(_GastricFluidInfo.w);
                float bubbleAct   = clamp(_GastricFluidTint.a, 0.25, 1.50);
                float emptyFlow   = saturate(_GastricFluidFlow.z);
                float beatPulse   = saturate(_GastricFluidFlow.w);

                float3 chemTint = max(_GastricFluidTint.rgb, float3(0.008, 0.008, 0.008));
                float chemLuma  = dot(chemTint, float3(0.299, 0.587, 0.114));
                float colaFactor = saturate(carbonation * 0.85 + smoothstep(0.55, 0.22, chemLuma) * 0.65);

                float2 screenUV = clamp(IN.screenPos.xy / max(IN.screenPos.w, 1e-5), float2(0.001, 0.001), float2(0.999, 0.999));

                // Exact submerged linear depth (100% eliminates jagged torn-paper wall clipping!)
                float rawSceneDepth = SampleSceneDepth(screenUV);
                float zMucosa = LinearEyeDepth(rawSceneDepth, _ZBufferParams);
                float zFluid  = IN.eyeDepth;
                float subDepth = zMucosa - zFluid;
                if (subDepth <= 0.001) discard;

                float edgeFeather = smoothstep(0.0, 0.048, subDepth);

                float2 flowDrift = float2(timeSec * (0.038 + 0.22 * emptyFlow), -timeSec * 0.025);
                float2 xzFlow = IN.positionWS.xz + flowDrift;
                float2 flowWarp = float2(
                    vnoise2(xzFlow * 2.6 + float2(timeSec * 0.09, 0.0)) - 0.5,
                    vnoise2(xzFlow * 2.6 + float2(4.1, -timeSec * 0.08)) - 0.5
                ) * (0.08 + 0.08 * emptyFlow + 0.05 * carbonation);

                float capAmp = 0.045 + 0.045 * audioEnv + 0.032 * beatPulse + 0.052 * carbonation;
                float capWaveX = (vnoise2(xzFlow * 12.5 + float2(timeSec * 0.60, -timeSec * 0.42)) - 0.5) * capAmp;
                float capWaveZ = (vnoise2(xzFlow * 12.5 + float2(-timeSec * 0.48, timeSec * 0.55) + float2(5.2, 3.1)) - 0.5) * capAmp;

                float shoreMeniscus = saturate(exp(-subDepth * 9.5) * 0.96);
                float bubTime = timeSec * (1.0 + 1.6 * carbonation);
                float3 microBub = microBubbleField(xzFlow + flowWarp * 0.30, lerp(11.0, 16.0, carbonation), bubTime, carbonation);

                float bubNormW = saturate(shoreMeniscus * 0.42 + carbonation * 0.65);
                float3 N = normalize(IN.normalWS + float3(capWaveX - microBub.y * bubNormW, 0.0, capWaveZ - microBub.z * bubNormW));

                // Safe screen-space refraction showing submerged wet gastric rugae beneath the liquid!
                float2 refractOff = N.xz * clamp(subDepth * 0.032 + 0.002, 0.0015, 0.020) * edgeFeather;
                float2 refractUV = clamp(screenUV + refractOff, float2(0.002, 0.002), float2(0.998, 0.998));
                float refractZ = LinearEyeDepth(SampleSceneDepth(refractUV), _ZBufferParams);
                float2 safeUV = (refractZ >= zFluid) ? refractUV : screenUV;
                float3 refractedScene = SampleSceneColor(safeUV);

                // Matched dual coaxial LED lighting (calibrated to 10x studio lumen scale)
                float3 camPos = _GastricCamPos.xyz;
                float3 V = normalize(camPos - IN.positionWS);
                float3 lightPos1 = camPos + _GastricCamRight.xyz * 0.032 + _GastricCamUp.xyz * 0.022 + _GastricCamForward.xyz * 0.015;
                float3 lightPos2 = camPos - _GastricCamRight.xyz * 0.032 - _GastricCamUp.xyz * 0.018 + _GastricCamForward.xyz * 0.015;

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
                float attenTotal = atten1 + atten2 * 0.55;
                float3 ledTint = float3(1.00, 0.985, 0.978);

                // Crystal-clear Beer-Lambert transmittance revealing submerged pink rugae (EXACT v1.0 look!)
                float3 invTintAbs = max(1.0 - chemTint, float3(0.06, 0.06, 0.06));
                float3 baseClearAbs = float3(0.28, 0.25, 0.22);
                float3 colaAbs = float3(0.95, 2.55, 5.20);
                float3 beerAbs = lerp(baseClearAbs + invTintAbs * (1.85 * turbidity), colaAbs, colaFactor * 0.85);
                float3 transmittance = exp(-beerAbs * min(subDepth, 1.5) * (0.95 + 1.35 * turbidity));

                float swirl = fbm2(xzFlow * 3.2 + flowWarp * 2.1 + float2(timeSec * 0.12, 0.0));
                float3 suspCol = lerp(float3(0.76, 0.78, 0.82), chemTint * lerp(0.86, 1.18, swirl), smoothstep(0.08, 0.36, turbidity + colaFactor * 0.5));
                float scatterGain = lerp(0.06, 0.68, turbidity) * lerp(1.0, 0.48, colaFactor);
                float3 scatterLit = suspCol * (0.06 + 0.94 * attenTotal) * ledTint * scatterGain;
                float opacityFrac = saturate(1.0 - dot(transmittance, float3(0.30, 0.45, 0.25)));

                float3 fluidCol = refractedScene * transmittance + scatterLit * opacityFrac;
                fluidCol += float3(0.52, 0.20, 0.04) * colaFactor * exp(-subDepth * 3.4) * edgeFeather * attenTotal * 0.38;

                // Soft rosy-plum cavity Fresnel reflection (feathered softly off meniscus so zero dark rim outline!)
                float ndv = max(dot(N, V), 0.001);
                float fresnel = 0.022 + (1.0 - 0.022) * pow(max(0.0, 1.0 - ndv), 4.6);
                float3 cavityRefl = float3(0.46, 0.31, 0.33) * (0.14 + 0.66 * attenTotal);
                float reflGate = smoothstep(0.015, 0.11, subDepth);
                fluidCol = lerp(fluidCol, cavityRefl, clamp(fresnel * 0.34 * reflGate, 0.0, 0.32));

                float3 H1 = normalize(L1 + V);
                float3 H2 = normalize(L2 + V);
                float ndh1 = max(dot(N, H1), 0.0);
                float ndh2 = max(dot(N, H2), 0.0);

                // Luminous wet capillary meniscus rim hugging the stomach wall!
                float mDiff = (subDepth - 0.020) / 0.022;
                float meniscusRim = exp(-(mDiff * mDiff));
                float meniscusHi = meniscusRim * (0.24 + 0.54 * fresnel + 0.42 * pow(ndh1, 22.0)) * attenTotal;
                fluidCol += float3(0.97, 0.98, 1.00) * min(meniscusHi, 0.76);

                // Dual-scrolling delicate lacy saliva/mucus foam + carbonated cola CO2 froth (fine realistic scale!)
                float2 foamUVa = xzFlow * 2.35 + flowWarp + float2(timeSec * 0.014, -timeSec * 0.011);
                float2 foamUVb = xzFlow * 3.85 - flowWarp * 0.75 + float2(-timeSec * 0.011, timeSec * 0.013);
                float4 fTapA = SAMPLE_TEXTURE2D(_FoamMap, sampler_FoamMap, foamUVa);
                float4 fTapB = SAMPLE_TEXTURE2D(_FoamMap, sampler_FoamMap, foamUVb);
                float texFoamAlpha = saturate(max(fTapA.a * 0.80, fTapB.a * 0.65) + fTapA.a * fTapB.a * 0.24);
                float3 texFoamCol = lerp(fTapA.rgb, fTapB.rgb, 0.45);

                float openRaft = smoothstep(0.54, 0.86, fbm2(xzFlow * 3.0 + float2(-timeSec * 0.05, timeSec * 0.06)));
                float fizzCov = carbonation * (0.58 + 0.42 * fbm2(xzFlow * 5.2 + float2(0.0, timeSec * 0.45)));
                float flowStreak = emptyFlow * smoothstep(0.45, 0.82, vnoise2(float2(IN.positionWS.x * 2.2 - timeSec * 1.5, IN.positionWS.z * 7.2))) * 0.36;
                float clusterMask = saturate(shoreMeniscus * 0.92 + openRaft * (0.16 + 0.30 * turbidity) + fizzCov + flowStreak) * bubbleAct;
                float bubblePattern = max(texFoamAlpha, microBub.x * (0.68 + 0.35 * carbonation));
                float foamWeight = clamp(clusterMask * bubblePattern * smoothstep(0.0, 0.018, subDepth), 0.0, lerp(0.58, 0.88, carbonation));

                float3 foamBaseTint = lerp(float3(0.94, 0.95, 0.97), float3(0.86, 0.70, 0.52), colaFactor * 0.65);
                float3 pearlFoam = lerp(foamBaseTint, texFoamCol * foamBaseTint, 0.55) * (0.14 + 0.86 * attenTotal) * ledTint;
                fluidCol = lerp(fluidCol, pearlFoam, foamWeight);
                fluidCol += float3(0.99, 0.99, 1.00) * microBub.x * clusterMask * pow(ndh1, 52.0) * attenTotal * (0.50 + 0.62 * carbonation);

                // Crisp silky liquid specular reflections
                float specPin = (pow(ndh1, 200.0) * atten1 + pow(ndh2, 200.0) * atten2 * 0.90) * 1.18;
                float specBroad = (pow(ndh1, 28.0) * atten1 + pow(ndh2, 28.0) * atten2 * 0.78) * (0.07 + 0.24 * fresnel);
                fluidCol += ledTint * min(specPin + specBroad, 1.45) * edgeFeather;

                float farFade = smoothstep(1.10, 2.85, d1);
                fluidCol = lerp(fluidCol, _DeepCavityColor.rgb, farFade * 0.78);

                float finalAlpha = saturate(max(edgeFeather, max(meniscusRim * 0.74, foamWeight * 0.94)));
                return half4(max(fluidCol, float3(0, 0, 0)), finalAlpha);
            }
            ENDHLSL
        }
    }
}
