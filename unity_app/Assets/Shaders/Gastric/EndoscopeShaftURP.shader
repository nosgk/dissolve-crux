Shader "DissolveCrux/EndoscopeShaftURP"
{
    Properties
    {
        _BaseColor ("Polymer Sheath Color", Color) = (0.032, 0.035, 0.042, 1)
        _RingColor ("Calibration Ring Color", Color) = (0.34, 0.36, 0.40, 1)
        _LedPrimaryPower ("Primary LED Power", Range(0.2, 4.0)) = 1.56
    }

    SubShader
    {
        Tags { "RenderPipeline" = "UniversalPipeline" "RenderType" = "Opaque" "Queue" = "Geometry" }

        Pass
        {
            Name "EndoscopeShaftForward"
            Tags { "LightMode" = "UniversalForward" }
            Cull Back
            ZWrite On

            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment frag
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

            CBUFFER_START(UnityPerMaterial)
                float4 _BaseColor;
                float4 _RingColor;
                float _LedPrimaryPower;
            CBUFFER_END

            float4 _GastricCamPos;
            float4 _GastricCamRight;
            float4 _GastricCamUp;
            float4 _GastricCamForward;

            struct Attributes
            {
                float4 positionOS : POSITION;
                float3 normalOS   : NORMAL;
                float2 uv         : TEXCOORD0;
            };

            struct Varyings
            {
                float4 positionCS : SV_POSITION;
                float3 positionWS : TEXCOORD0;
                float3 normalWS   : TEXCOORD1;
                float2 uv         : TEXCOORD2;
            };

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                VertexPositionInputs posInputs = GetVertexPositionInputs(IN.positionOS.xyz);
                VertexNormalInputs normInputs = GetVertexNormalInputs(IN.normalOS);
                OUT.positionCS = posInputs.positionCS;
                OUT.positionWS = posInputs.positionWS;
                OUT.normalWS   = normalize(normInputs.normalWS);
                OUT.uv         = IN.uv;
                return OUT;
            }

            half4 frag(Varyings IN) : SV_Target
            {
                float3 camPos = _GastricCamPos.xyz;
                float3 V = normalize(camPos - IN.positionWS);
                float3 N = normalize(IN.normalWS);
                float3 L = normalize((camPos + _GastricCamRight.xyz * 0.03 + _GastricCamUp.xyz * 0.02) - IN.positionWS);
                float d = length(camPos - IN.positionWS);
                float atten = _LedPrimaryPower / (0.85 + 0.35 * d + 0.80 * d * d);

                // Subtle 5cm endoscopic insertion graduation stripes
                float ringMask = smoothstep(0.985, 0.996, abs(sin(IN.uv.y * 28.0))) * 0.34;
                float3 baseCol = lerp(_BaseColor.rgb, _RingColor.rgb, ringMask);

                float ndl = max(dot(N, L), 0.0);
                float ndv = max(dot(N, V), 0.001);
                float fres = 0.04 + 0.96 * pow(1.0 - ndv, 4.5);
                float3 H = normalize(L + V);
                float spec = pow(max(dot(N, H), 0.0), 92.0) * (0.35 + 0.65 * fres);

                float3 col = baseCol * (0.14 + 0.86 * ndl * atten)
                           + float3(0.32, 0.18, 0.20) * fres * 0.35 * atten
                           + float3(0.98, 0.97, 0.98) * min(spec * atten, 0.95);

                return half4(max(col, float3(0, 0, 0)), 1.0);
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
            #pragma vertex vertDepth
            #pragma fragment fragDepth
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"
            struct A { float4 positionOS : POSITION; };
            struct V { float4 positionCS : SV_POSITION; };
            V vertDepth(A IN) { V O; O.positionCS = TransformObjectToHClip(IN.positionOS.xyz); return O; }
            half fragDepth(V IN) : SV_Target { return IN.positionCS.z; }
            ENDHLSL
        }
    }
}
