Shader "DissolveCrux/GastricBolusURP"
{
    Properties
    {
        _BaseColor ("Fallback Color", Color) = (0.86, 0.78, 0.64, 1)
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
            "Queue" = "Transparent-10"
        }

        Pass
        {
            Name "GastricBolusInstanced"
            Tags { "LightMode" = "UniversalForward" }

            Blend SrcAlpha OneMinusSrcAlpha
            Cull Back
            ZWrite On
            ZTest LEqual

            HLSLPROGRAM
            #pragma target 3.0
            #pragma multi_compile_instancing
            #pragma vertex vert
            #pragma fragment frag

            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

            CBUFFER_START(UnityPerMaterial)
                float4 _BaseColor;
                float _LedPrimaryPower;
                float _LedSecondaryPower;
                float4 _DeepCavityColor;
            CBUFFER_END

            UNITY_INSTANCING_BUFFER_START(BolusProps)
                UNITY_DEFINE_INSTANCED_PROP(float4, _InstanceColor)  // rgb = color, a = alpha
                UNITY_DEFINE_INSTANCED_PROP(float4, _InstanceParams) // x=kind(0=solid,1=rice,2=chyme,3=liquid,4=bubble), y=wetness, z=dissolve, w=phase
            UNITY_INSTANCING_BUFFER_END(BolusProps)

            float4 _GastricCamPos;
            float4 _GastricCamRight;
            float4 _GastricCamUp;
            float4 _GastricCamForward;

            struct Attributes
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                UNITY_VERTEX_INPUT_INSTANCE_ID
            };

            struct Varyings
            {
                float4 positionCS : SV_POSITION;
                float3 positionWS : TEXCOORD0;
                float3 normalWS   : TEXCOORD1;
                UNITY_VERTEX_INPUT_INSTANCE_ID
            };

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                UNITY_SETUP_INSTANCE_ID(IN);
                UNITY_TRANSFER_INSTANCE_ID(IN, OUT);
                VertexPositionInputs posInputs = GetVertexPositionInputs(IN.positionOS.xyz);
                VertexNormalInputs normInputs = GetVertexNormalInputs(IN.normalOS);
                OUT.positionCS = posInputs.positionCS;
                OUT.positionWS = posInputs.positionWS;
                OUT.normalWS   = normalize(normInputs.normalWS);
                return OUT;
            }

            half4 frag(Varyings IN) : SV_Target
            {
                UNITY_SETUP_INSTANCE_ID(IN);
                float4 instCol = UNITY_ACCESS_INSTANCED_PROP(BolusProps, _InstanceColor);
                float4 instPrm = UNITY_ACCESS_INSTANCED_PROP(BolusProps, _InstanceParams);

                float3 camPos = _GastricCamPos.xyz;
                float3 toCam = camPos - IN.positionWS;
                float camDist = length(toCam);
                // Smooth near-lens discard/fade so particles never pop across the endoscope tip!
                float nearFade = smoothstep(0.14, 0.28, camDist);
                if (nearFade <= 0.01) discard;

                float3 V = toCam / max(camDist, 0.001);
                float3 N = normalize(IN.normalWS);

                float3 lightPos1 = camPos + _GastricCamRight.xyz * 0.032 + _GastricCamUp.xyz * 0.022 + _GastricCamForward.xyz * 0.015;
                float3 lightPos2 = camPos - _GastricCamRight.xyz * 0.032 - _GastricCamUp.xyz * 0.018 + _GastricCamForward.xyz * 0.015;

                float3 toL1 = lightPos1 - IN.positionWS;
                float d1 = length(toL1);
                float3 L1 = toL1 / max(d1, 0.001);
                float3 toL2 = lightPos2 - IN.positionWS;
                float d2 = length(toL2);
                float3 L2 = toL2 / max(d2, 0.001);

                float nearFloor1 = 0.50 * exp(-d1 * d1 * 2.0);
                float nearFloor2 = 0.50 * exp(-d2 * d2 * 2.0);
                float atten1 = _LedPrimaryPower / (0.82 + 0.34 * d1 + 0.76 * d1 * d1 + nearFloor1);
                float atten2 = _LedSecondaryPower / (0.86 + 0.36 * d2 + 0.78 * d2 * d2 + nearFloor2);
                float3 ledTint = float3(1.00, 0.985, 0.978);

                float ndv = max(dot(N, V), 0.001);
                float fres = 0.03 + 0.97 * pow(1.0 - ndv, 4.2);
                float3 H1 = normalize(L1 + V);
                float3 H2 = normalize(L2 + V);
                float ndh1 = max(dot(N, H1), 0.0);
                float ndh2 = max(dot(N, H2), 0.0);

                float kind = instPrm.x;
                float3 baseCol = (dot(instCol.rgb, float3(1,1,1)) > 0.001) ? instCol.rgb : _BaseColor.rgb;
                float baseAlpha = (instCol.a > 0.001) ? instCol.a : 1.0;

                float3 col;
                float alpha = baseAlpha;
                if (kind > 2.5)
                {
                    // Liquid droplet or CO2 bubble: translucent glossy wet rim
                    float spec = (pow(ndh1, 160.0) * atten1 + pow(ndh2, 160.0) * atten2) * 1.45;
                    float3 cavityRim = float3(0.45, 0.30, 0.32) * fres * (atten1 + atten2 * 0.5);
                    col = baseCol * (0.28 + 0.72 * (atten1 + atten2 * 0.4)) + cavityRim + ledTint * min(spec, 1.70);
                    alpha = clamp(baseAlpha * (0.38 + 0.56 * fres + min(spec * 0.25, 0.36)), 0.22, 0.92);
                }
                else
                {
                    // Solid bolus / rice / chyme coated in glistening wet gastric mucus
                    float wrap1 = saturate((dot(N, L1) + 0.35) / 1.35);
                    float wrap2 = saturate((dot(N, L2) + 0.35) / 1.35);
                    float wetSpec = (pow(ndh1, 64.0) * atten1 + pow(ndh2, 64.0) * atten2 * 0.8) * (0.22 + 0.45 * fres + 0.35 * instPrm.y);
                    float3 amb = baseCol * float3(0.11, 0.065, 0.072);
                    col = amb + (baseCol * wrap1 * atten1 + baseCol * wrap2 * atten2) * ledTint + ledTint * min(wetSpec, 0.90);
                }

                float farFade = smoothstep(2.15, 6.20, d1);
                col = lerp(col, _DeepCavityColor.rgb, farFade * 0.74);

                return half4(max(col, float3(0, 0, 0)), alpha * nearFade);
            }
            ENDHLSL
        }
    }
}
