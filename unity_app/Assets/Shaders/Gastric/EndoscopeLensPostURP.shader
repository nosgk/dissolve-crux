Shader "DissolveCrux/EndoscopeLensPostURP"
{
    Properties
    {
        _MainTex ("Scene HDR Texture", 2D) = "black" {}
        _BloomTex ("Quarter-Res Bloom Texture", 2D) = "black" {}
        _Exposure ("Clinical Exposure", Range(0.5, 2.0)) = 1.08
        _BloomIntensity ("Wet Specular Bloom Intensity", Range(0.0, 1.0)) = 0.24
        _Distortion ("Barrel Distortion", Range(0.0, 0.15)) = 0.062
    }

    SubShader
    {
        Tags { "RenderPipeline" = "UniversalPipeline" "RenderType" = "Opaque" }
        Cull Off ZWrite Off ZTest Always

        // Pass 0: Quarter-res smooth specular bloom extract
        Pass
        {
            Name "BloomExtract"
            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment fragExtract
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

            TEXTURE2D(_MainTex); SAMPLER(sampler_MainTex);
            float4 _MainTex_TexelSize;

            struct Attributes { float4 positionOS : POSITION; float2 uv : TEXCOORD0; };
            struct Varyings   { float4 positionCS : SV_POSITION; float2 uv : TEXCOORD0; };

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                OUT.positionCS = TransformObjectToHClip(IN.positionOS.xyz);
                OUT.uv = IN.uv;
                return OUT;
            }

            half4 fragExtract(Varyings IN) : SV_Target
            {
                float2 ts = _MainTex_TexelSize.xy;
                float3 c = 0.25 * (
                    SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + ts * float2(-0.5, -0.5)).rgb +
                    SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + ts * float2( 0.5, -0.5)).rgb +
                    SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + ts * float2(-0.5,  0.5)).rgb +
                    SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + ts * float2( 0.5,  0.5)).rgb
                );
                float luma = dot(c, float3(0.2126, 0.7152, 0.0722));
                float threshold = 0.80;
                float knee = 0.34;
                float soft = clamp(luma - threshold + knee, 0.0, 2.0 * knee);
                soft = (soft * soft) / (4.0 * knee + 1e-5);
                float contrib = max(soft, luma - threshold) / max(luma, 1e-4);
                return half4(c * contrib, 1.0);
            }
            ENDHLSL
        }

        // Pass 1: Separable Gaussian Blur (Horizontal / Vertical controlled by _BlurDir)
        Pass
        {
            Name "BloomBlur"
            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment fragBlur
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

            TEXTURE2D(_MainTex); SAMPLER(sampler_MainTex);
            float4 _BlurDir; // xy = texel step direction

            struct Attributes { float4 positionOS : POSITION; float2 uv : TEXCOORD0; };
            struct Varyings   { float4 positionCS : SV_POSITION; float2 uv : TEXCOORD0; };

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                OUT.positionCS = TransformObjectToHClip(IN.positionOS.xyz);
                OUT.uv = IN.uv;
                return OUT;
            }

            half4 fragBlur(Varyings IN) : SV_Target
            {
                float2 d = _BlurDir.xy;
                float3 sum = SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv).rgb * 0.227027;
                sum += (SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + d * 1.384615).rgb +
                        SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv - d * 1.384615).rgb) * 0.316216;
                sum += (SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + d * 3.230769).rgb +
                        SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv - d * 3.230769).rgb) * 0.070270;
                sum += (SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv + d * 5.153846).rgb +
                        SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, IN.uv - d * 5.153846).rgb) * 0.008600;
                return half4(sum, 1.0);
            }
            ENDHLSL
        }

        // Pass 2: Square 1:1 Clinical Rounded-Octagon Mask + Barrel Distortion + Hue-Preserving Desaturated Filmic Curve
        Pass
        {
            Name "LensComposite"
            HLSLPROGRAM
            #pragma target 3.0
            #pragma vertex vert
            #pragma fragment fragComposite
            #include "Packages/com.unity.render-pipelines.universal/ShaderLibrary/Core.hlsl"

            TEXTURE2D(_MainTex);  SAMPLER(sampler_MainTex);
            TEXTURE2D(_BloomTex); SAMPLER(sampler_BloomTex);

            float _Exposure;
            float _BloomIntensity;
            float _Distortion;
            float4 _LensParams; // x = timeSec

            struct Attributes { float4 positionOS : POSITION; float2 uv : TEXCOORD0; };
            struct Varyings   { float4 positionCS : SV_POSITION; float2 uv : TEXCOORD0; };

            Varyings vert(Attributes IN)
            {
                Varyings OUT;
                OUT.positionCS = TransformObjectToHClip(IN.positionOS.xyz);
                OUT.uv = IN.uv;
                return OUT;
            }

            float hash12(float2 p)
            {
                float3 p3 = frac(float3(p.xyx) * 0.1031);
                p3 += dot(p3, p3.yzx + 33.33);
                return frac((p3.x + p3.y) * p3.z);
            }

            // Exact v1.0 hue-preserving moody desaturated filmic curve (ZERO red saturation inflation!)
            float3 clinicalFilmic(float3 x)
            {
                float3 y = max(x, float3(0, 0, 0));
                float3 toe = (y * y) / (y + 0.015);
                y = lerp(y, toe, 0.22);
                float luma = dot(y, float3(0.2126, 0.7152, 0.0722));
                float mappedLuma = (luma * (1.0 + luma * 0.20)) / (1.0 + luma * 1.14);
                float3 huePreserved = y * (mappedLuma / max(luma, 1e-4));
                float3 perChan = (y * (2.25 * y + 0.04)) / (y * (2.15 * y + 0.62) + 0.12);
                return saturate(lerp(huePreserved, perChan, 0.22));
            }

            half4 fragComposite(Varyings IN) : SV_Target
            {
                float2 pOpt = IN.uv * 2.0 - 1.0;
                float2 ap = abs(pOpt);

                // 1) Clinical Rounded-Octagon Fiber-Optic Mask (Olympus EGD authentic bezel)
                float dBox = max(ap.x, ap.y) - 0.955;
                float dDiag = (ap.x + ap.y) * 0.70710678 - 1.148;
                float cornerRound = 0.058;
                float h = max(cornerRound - abs(dBox - dDiag), 0.0) / cornerRound;
                float octSdf = max(dBox, dDiag) + h * h * cornerRound * 0.25;
                float octMask = 1.0 - smoothstep(-0.014, 0.018, octSdf);

                if (octMask <= 0.0005)
                {
                    return half4(0.0, 0.0, 0.0, 1.0);
                }

                // 2) Subtle Isotropic Wide-Angle Barrel Distortion + Micro Peripheral CA
                float r2 = dot(pOpt, pOpt);
                float distort = 1.0 + _Distortion * r2 + 0.014 * r2 * r2;
                float2 uvDist = (pOpt * distort * 0.928) * 0.5 + 0.5;

                float uvBound = smoothstep(0.0, 0.015, uvDist.x) * smoothstep(1.0, 0.985, uvDist.x)
                              * smoothstep(0.0, 0.015, uvDist.y) * smoothstep(1.0, 0.985, uvDist.y);

                float2 caShift = pOpt * (0.0011 * r2);
                float3 sceneCol;
                sceneCol.r = SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, clamp(uvDist + caShift, 0.001, 0.999)).r;
                sceneCol.g = SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, clamp(uvDist,           0.001, 0.999)).g;
                sceneCol.b = SAMPLE_TEXTURE2D(_MainTex, sampler_MainTex, clamp(uvDist - caShift, 0.001, 0.999)).b;

                // 3) Soft Silky Wet Specular Bloom Halation
                float3 bloomCol = SAMPLE_TEXTURE2D(_BloomTex, sampler_BloomTex, clamp(uvDist, 0.002, 0.998)).rgb;
                float3 col = sceneCol + bloomCol * _BloomIntensity;

                // 4) Moody Peripheral Vignette & Soft Fiber-Optic Bezel Falloff
                float vig = 1.0 - smoothstep(0.54, 1.24, length(pOpt)) * 0.36;
                float bezelFeather = smoothstep(0.018, -0.055, octSdf);
                col *= vig * lerp(0.68, 1.0, bezelFeather) * uvBound;

                // 5) Desaturated Hue-Preserving Clinical Filmic Tone Curve + Micro-Dither
                // clinicalFilmic() outputs linear [0, 1]; _finalRT is sRGB so GPU encodes Linear->sRGB identically to v1.0!
                float3 mapped = clinicalFilmic(col * _Exposure);
                float dither = (hash12(IN.positionCS.xy + frac(_LensParams.x) * 17.0) - 0.5) / 255.0;
                float3 linearOut = saturate(mapped + dither * 0.5) * octMask;
                return half4(linearOut, 1.0);
            }
            ENDHLSL
        }
    }
}
