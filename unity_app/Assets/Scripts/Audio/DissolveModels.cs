using System;
using System.Collections.Generic;
using UnityEngine;

namespace DissolveCrux.Audio
{
    public enum AppLanguage { Zh = 0, En = 1 }
    public enum StudioOrientationMode { Auto = 0, Landscape = 1, Portrait = 2 }
    public enum RandomAlgorithmMode { TrueRandom = 0, PseudoRandom = 1 }

    public enum StudioSoundCategory
    {
        ActiveScene = 0,
        All = 1,
        BodyRhythm = 2,
        StomachGurgle = 3,
        ThroatSwallow = 4,
        WaterLiquid = 5,
        SquishTexture = 6,
        GasRelease = 7,
        CustomFolders = 8,
        Favorites = 9,
    }

    public enum FilterDimension
    {
        SpatialMotion = 0,
        OcclusionCavity = 1,
        MicroTexture = 2,
        HypnoticRhythm = 3,
        ClassicStudio = 4,
    }

    // -----------------------------------------------------------------------
    // SoundPack JSON DTOs (matches soundpack_default.json 1:1)
    // -----------------------------------------------------------------------

    [Serializable]
    public sealed class SoundSetDefaultsDto
    {
        public float volume = 1f;
        public float pitch = 1f;
        public float intervalMinSec = 4f;
        public float intervalMaxSec = 6f;
        public float pitchMin = 0.9f;
        public float pitchMax = 1.1f;
        public float panMin = -0.2f;
        public float panMax = 0.2f;
    }

    [Serializable]
    public sealed class AudioClipSpec
    {
        public string key;
        public string assetPath;
        public int channels = 2;
        public int sampleRateHz = 44100;
        public float durationSec = 2f;
        public long sizeBytes;
        public string titleEn;
        public string titleZh;
        public string groupTag;
        public bool isExternalFile;
    }

    [Serializable]
    public sealed class SoundSetDefinition
    {
        public string id;
        public string nameZh;
        public string nameEn;
        public string sourceType = "IntervalSource"; // "IntervalSource" or "LoopingSource"
        public SoundSetDefaultsDto defaults = new SoundSetDefaultsDto();
        public List<AudioClipSpec> clips = new List<AudioClipSpec>();
        public bool isUserCreated;
        public string customCategoryId;

        public bool IsInterval => !string.Equals(sourceType, "LoopingSource", StringComparison.OrdinalIgnoreCase);
    }

    [Serializable]
    public sealed class DefaultSoundSetRefDto { public string name; }

    [Serializable]
    public sealed class DefaultSourceDto
    {
        public DefaultSoundSetRefDto soundSet;
        public float volume = 1f;
        public float pitch = 1f;
        public float[] interval;
        public float[] pan;
        public string kind;
        public string name;
        public string type;
    }

    [Serializable]
    public sealed class DefaultFilterDto
    {
        public string type;
        public string name;
        public float cutoff = 1000f;
        public float width = 1f;
        public float leftDelay = 1f;
        public float rightDelay = 50f;
        public float time = 1f;
        public float decay = 1f;
        public float dry = 1f;
        public float wet = 0.5f;
    }

    [Serializable]
    public sealed class DefaultSoundscapeDto
    {
        public string name;
        public string nameZh;
        public List<DefaultSourceDto> sources = new List<DefaultSourceDto>();
        public List<DefaultFilterDto> filters = new List<DefaultFilterDto>();
    }

    [Serializable]
    public sealed class SoundPackDto
    {
        public string packId;
        public string packNameZh;
        public string packNameEn;
        public string version;
        public string sourceOrigin;
        public List<SoundSetDefinition> soundSets = new List<SoundSetDefinition>();
        public List<DefaultSoundscapeDto> defaultSoundscapes = new List<DefaultSoundscapeDto>();
    }

    // -----------------------------------------------------------------------
    // Live Mixer Scene Graph State (Serializable for Presets & Persistence)
    // -----------------------------------------------------------------------

    [Serializable]
    public sealed class SourceTrackState
    {
        public string id;
        public string soundSetId;
        public string name;
        public bool isInterval = true;
        public bool active = true;
        public bool muted;
        public bool soloed;
        public float volume = 1f;
        public float pitch = 1f;
        public float intervalMinSec = 4f;
        public float intervalMaxSec = 6f;
        public float pitchMin = 0.9f;
        public float pitchMax = 1.1f;
        public float panMin = -0.2f;
        public float panMax = 0.2f;
        public List<string> selectedClipKeys = new List<string>();
        public bool materialOverlayEnabled;
        public int materialOverlayMin = 2;
        public int materialOverlayMax = 3;

        public SourceTrackState Clone() => JsonUtility.FromJson<SourceTrackState>(JsonUtility.ToJson(this));
    }

    [Serializable]
    public sealed class FilterNodeState
    {
        public string id;
        public string filterType; // Canonical C++ type name (all 20 types!)
        public string name;
        public bool active = true;
        public float p0;
        public float p1;
        public float p2;
        public float p3;

        public FilterNodeState Clone() => JsonUtility.FromJson<FilterNodeState>(JsonUtility.ToJson(this));
    }

    [Serializable]
    public sealed class SoundscapeState
    {
        public string id;
        public string name;
        public bool active = true;
        public float volume = 1f;
        public bool muted;
        public bool soloed;
        public List<SourceTrackState> sources = new List<SourceTrackState>();
        public List<FilterNodeState> filters = new List<FilterNodeState>();
        public string selectedSourceId;
        public string selectedFilterId;

        public SourceTrackState ResolveSelectedSource()
        {
            if (sources == null || sources.Count == 0) return null;
            if (!string.IsNullOrEmpty(selectedSourceId))
            {
                var found = sources.Find(s => s.id == selectedSourceId);
                if (found != null) return found;
            }
            return sources[0];
        }

        public FilterNodeState ResolveSelectedFilter()
        {
            if (filters == null || filters.Count == 0) return null;
            if (!string.IsNullOrEmpty(selectedFilterId))
            {
                var found = filters.Find(f => f.id == selectedFilterId);
                if (found != null) return found;
            }
            var rev = filters.Find(f => f.filterType == "ReverbFilter");
            return rev ?? filters[0];
        }
    }

    [Serializable]
    public sealed class MixerSceneState
    {
        public float masterVolume = 0.85f;
        public bool multiLayerMixEnabled = true;
        public string selectedSoundscapeId;
        public List<SoundscapeState> soundscapes = new List<SoundscapeState>();

        public SoundscapeState ResolveSelectedSoundscape()
        {
            if (soundscapes == null || soundscapes.Count == 0) return null;
            if (!string.IsNullOrEmpty(selectedSoundscapeId))
            {
                var found = soundscapes.Find(s => s.id == selectedSoundscapeId);
                if (found != null) return found;
            }
            return soundscapes[0];
        }

        public MixerSceneState Clone() => JsonUtility.FromJson<MixerSceneState>(JsonUtility.ToJson(this));
    }

    [Serializable]
    public sealed class SavedPreset
    {
        public string id;
        public string name;
        public bool isBuiltIn;
        public MixerSceneState scene;
    }

    [Serializable]
    public sealed class SavedPresetsWrapper
    {
        public List<SavedPreset> userPresets = new List<SavedPreset>();
    }

    [Serializable]
    public sealed class StudioSettingsData
    {
        public int language; // 0=Zh, 1=En
        public bool oledPureBlack;
        public int orientationMode; // 0=Auto, 1=Landscape, 2=Portrait
        public int randomAlgorithm; // 0=TrueRandom, 1=PseudoRandom
        public bool nativePitchEnabled;
        public bool stereoLocked = true;
        public float leftTrimDb;
        public float rightTrimDb;
        public float motionIntensity = 1.0f;
        public bool reducedMotion;
        public List<string> favorites = new List<string>();
        public List<SoundSetDefinition> customFolders = new List<SoundSetDefinition>();
    }

    public struct AudioTelemetrySnapshot
    {
        public const int ScopePoints = 64;
        public float RmsL;
        public float RmsR;
        public float PeakL;
        public float PeakR;
        public float LowBandEnergy;
        public float MidBandEnergy;
        public float[] ScopeL;
        public float[] ScopeR;

        public static AudioTelemetrySnapshot CreateSilent() => new AudioTelemetrySnapshot
        {
            ScopeL = new float[ScopePoints],
            ScopeR = new float[ScopePoints],
        };
    }

    // -----------------------------------------------------------------------
    // All 20 DSP Filter Parameter Descriptors (4 Knobs Max per Effect)
    // -----------------------------------------------------------------------

    public readonly struct FilterParamSpec
    {
        public readonly string LabelZh;
        public readonly string LabelEn;
        public readonly float Min;
        public readonly float Max;
        public readonly float DefaultVal;
        public readonly string Unit;
        public readonly bool IsPercent;

        public FilterParamSpec(string zh, string en, float min, float max, float def, string unit, bool isPct = false)
        {
            LabelZh = zh; LabelEn = en; Min = min; Max = max; DefaultVal = def; Unit = unit; IsPercent = isPct;
        }
    }

    public sealed class FilterDescriptor
    {
        public string Type;
        public FilterDimension Dimension;
        public string SlotZh;
        public string SlotEn;
        public string NameZh;
        public string NameEn;
        public string DescZh;
        public string DescEn;
        public FilterParamSpec[] Params;

        public FilterNodeState CreateDefault()
        {
            return new FilterNodeState
            {
                id = Guid.NewGuid().ToString("N").Substring(0, 12),
                filterType = Type,
                name = NameEn,
                active = true,
                p0 = Params.Length > 0 ? Params[0].DefaultVal : 0f,
                p1 = Params.Length > 1 ? Params[1].DefaultVal : 0f,
                p2 = Params.Length > 2 ? Params[2].DefaultVal : 0f,
                p3 = Params.Length > 3 ? Params[3].DefaultVal : 0f,
            };
        }
    }

    public static class DissolveFilterCatalog
    {
        public static readonly List<FilterDescriptor> All = new List<FilterDescriptor>
        {
            // Classic Studio (5)
            new FilterDescriptor
            {
                Type = "ReverbFilter", Dimension = FilterDimension.ClassicStudio,
                SlotZh = "空间混响", SlotEn = "Reverb",
                NameZh = "空间混响", NameEn = "Reverb Filter",
                DescZh = "基于卷积脉冲响应营造柔顺腔体或空灵空间感", DescEn = "Partitioned convolution cavity reverb",
                Params = new[]
                {
                    new FilterParamSpec("混响大小", "Room Size", 0.1f, 3.0f, 0.5f, "s"),
                    new FilterParamSpec("衰减", "Decay", 0.2f, 3.0f, 1.0f, ""),
                    new FilterParamSpec("干声比", "Dry Mix", 0f, 1f, 1.0f, "%", true),
                    new FilterParamSpec("湿声比", "Wet Mix", 0f, 1f, 0.32f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "LowpassFilter", Dimension = FilterDimension.ClassicStudio,
                SlotZh = "低通滤波", SlotEn = "Lowpass",
                NameZh = "低通滤波（闷声包裹）", NameEn = "Lowpass Filter",
                DescZh = "削减高频刺耳细节，营造温暖闷响听感", DescEn = "Warm high-frequency attenuation",
                Params = new[] { new FilterParamSpec("截止频率", "Cutoff", 80f, 14000f, 1000f, "Hz") },
            },
            new FilterDescriptor
            {
                Type = "HighpassFilter", Dimension = FilterDimension.ClassicStudio,
                SlotZh = "高通滤波", SlotEn = "Highpass",
                NameZh = "高通滤波（去低频嗡声）", NameEn = "Highpass Filter",
                DescZh = "过滤低频浑浊共鸣，突出清脆水声与细节", DescEn = "Clean low-end rumble cut",
                Params = new[] { new FilterParamSpec("截止频率", "Cutoff", 30f, 4000f, 200f, "Hz") },
            },
            new FilterDescriptor
            {
                Type = "StereoWidthFilter", Dimension = FilterDimension.ClassicStudio,
                SlotZh = "立体声宽", SlotEn = "Width",
                NameZh = "立体声宽度", NameEn = "Stereo Width",
                DescZh = "在 0% 单声道居中与 150% 宽声场间平滑缩放", DescEn = "Smooth mono-to-wide stereo spread",
                Params = new[] { new FilterParamSpec("立体声宽", "Width", 0f, 1.5f, 1.0f, "%", true) },
            },
            new FilterDescriptor
            {
                Type = "DelayFilter", Dimension = FilterDimension.ClassicStudio,
                SlotZh = "双耳延迟", SlotEn = "Delay",
                NameZh = "双耳延迟（空间错位）", NameEn = "Delay Filter",
                DescZh = "独立控制左右耳毫秒级延时，产生微距空间包裹感", DescEn = "Independent L/R micro-delay",
                Params = new[]
                {
                    new FilterParamSpec("左耳延迟", "Left ms", 0f, 120f, 1.0f, "ms"),
                    new FilterParamSpec("右耳延迟", "Right ms", 0f, 120f, 28.0f, "ms"),
                },
            },
            // Dimension I: Spatial & Motion (4)
            new FilterDescriptor
            {
                Type = "BinauralOrbit", Dimension = FilterDimension.SpatialMotion,
                SlotZh = "双耳绕头", SlotEn = "Orbit",
                NameZh = "真实双耳绕头公转 (HRTF)", NameEn = "Binaural Orbit",
                DescZh = "联动 ITD/ILD 与远耳头影低通滤波，模拟 3D 环绕", DescEn = "3D head-shadow HRTF orbit",
                Params = new[]
                {
                    new FilterParamSpec("公转频率", "Rate", 0.02f, 0.8f, 0.12f, "Hz"),
                    new FilterParamSpec("深度", "Depth", 0f, 1f, 0.85f, "%", true),
                    new FilterParamSpec("头影遮蔽", "Head Shadow", 0f, 1f, 0.75f, "%", true),
                    new FilterParamSpec("混合比", "Mix", 0f, 1f, 1.0f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "ProximityPull", Dimension = FilterDimension.SpatialMotion,
                SlotZh = "贴耳推拉", SlotEn = "Proximity",
                NameZh = "俯身贴耳 · 远近呼吸推拉", NameEn = "Proximity Pull",
                DescZh = "拉近触发温暖近讲效应，推远叠加空气高频吸收", DescEn = "Intimate near-ear proximity pull",
                Params = new[]
                {
                    new FilterParamSpec("远近距离", "Distance", 0f, 1f, 0.25f, "%", true),
                    new FilterParamSpec("温热感", "Warmth", 0f, 1f, 0.65f, "%", true),
                    new FilterParamSpec("推拉节律", "Rate", 0.01f, 0.5f, 0.08f, "Hz"),
                    new FilterParamSpec("推拉幅度", "Depth", 0f, 1f, 0.50f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "OrganicDrift", Dimension = FilterDimension.SpatialMotion,
                SlotZh = "随机粒子", SlotEn = "Drift",
                NameZh = "随机游走 · 粒子包围感", NameEn = "Organic Drift",
                DescZh = "平滑布朗随机游走叠加多方位声像粒子云", DescEn = "Organic Brownian spatial drift",
                Params = new[]
                {
                    new FilterParamSpec("游走速度", "Speed", 0.05f, 1f, 0.35f, "%", true),
                    new FilterParamSpec("空间展开", "Spread", 0f, 1f, 0.80f, "%", true),
                    new FilterParamSpec("粒子云", "Cloud", 0f, 1f, 0.35f, "%", true),
                    new FilterParamSpec("头影遮蔽", "Shadow", 0f, 1f, 0.60f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "DopplerSweep", Dimension = FilterDimension.SpatialMotion,
                SlotZh = "多普勒掠耳", SlotEn = "Doppler",
                NameZh = "多普勒擦耳掠过", NameEn = "Doppler Brush",
                DescZh = "声像掠过耳畔时联动多普勒音高滑落与空气扫频", DescEn = "Ear-brushing Doppler sweep",
                Params = new[]
                {
                    new FilterParamSpec("掠耳频率", "Rate", 0.04f, 1.0f, 0.25f, "Hz"),
                    new FilterParamSpec("多普勒度", "Intensity", 0f, 1f, 0.55f, "%", true),
                    new FilterParamSpec("空间展开", "Width", 0f, 1f, 0.85f, "%", true),
                    new FilterParamSpec("混合比", "Mix", 0f, 1f, 0.85f, "%", true),
                },
            },
            // Dimension II: Occlusion & Cavity (3)
            new FilterDescriptor
            {
                Type = "OcclusionFilter", Dimension = FilterDimension.OcclusionCavity,
                SlotZh = "蒙耳水下", SlotEn = "Occlusion",
                NameZh = "蒙耳 / 潜入水下 / 被窝隔音", NameEn = "Occlusion Filter",
                DescZh = "24dB/oct 陡峭平滑低通叠加 60Hz 温厚水压闷响", DescEn = "Deep blanket/underwater occlusion",
                Params = new[]
                {
                    new FilterParamSpec("遮蔽深度", "Depth", 0f, 1f, 0.55f, "%", true),
                    new FilterParamSpec("温热感", "Warmth", 0f, 1f, 0.50f, "%", true),
                    new FilterParamSpec("水压底鸣", "Pressure", 0f, 1f, 0.15f, "%", true),
                    new FilterParamSpec("混合比", "Mix", 0f, 1f, 1.0f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "BoneConduction", Dimension = FilterDimension.OcclusionCavity,
                SlotZh = "骨传导腔体", SlotEn = "BoneCond",
                NameZh = "颅内骨传导 · 封闭腔体共鸣", NameEn = "Bone Conduction",
                DescZh = "极短颅骨/耳道波导谐振叠加 200Hz 贴身厚实度", DescEn = "Internal cranial/cavity resonance",
                Params = new[]
                {
                    new FilterParamSpec("腔体尺寸", "Cavity", 0f, 1f, 0.45f, "%", true),
                    new FilterParamSpec("颅内共鸣", "Resonance", 0f, 1f, 0.65f, "%", true),
                    new FilterParamSpec("高频阻尼", "Damping", 0f, 1f, 0.60f, "%", true),
                    new FilterParamSpec("混合比", "Mix", 0f, 1f, 0.70f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "MicroSpaceReverb", Dimension = FilterDimension.OcclusionCavity,
                SlotZh = "微空间反射", SlotEn = "MicroSpace",
                NameZh = "微空间环境卷积（早期反射）", NameEn = "Micro-Space IR",
                DescZh = "极短克制的微空间早期反射，保留贴耳干度", DescEn = "Intimate early-reflection micro-spaces",
                Params = new[]
                {
                    new FilterParamSpec("空间类型", "Space", 0f, 4f, 0f, ""),
                    new FilterParamSpec("空间紧凑", "Tightness", 0f, 1f, 0.50f, "%", true),
                    new FilterParamSpec("高频阻尼", "Damping", 0f, 1f, 0.65f, "%", true),
                    new FilterParamSpec("湿声比", "Wet Mix", 0f, 0.45f, 0.08f, "%", true),
                },
            },
            // Dimension III: Micro-Texture (3)
            new FilterDescriptor
            {
                Type = "ParallelIntimateComp", Dimension = FilterDimension.MicroTexture,
                SlotZh = "微观纹理", SlotEn = "IntimateComp",
                NameZh = "微观纹理放大 · 平行呼吸压缩", NameEn = "Parallel Intimate Comp",
                DescZh = "并联压缩托举微弱水渍、湿滑摩擦与气音细节", DescEn = "Micro-detail parallel tactile lift",
                Params = new[]
                {
                    new FilterParamSpec("细节托举", "Lift", 0f, 1f, 0.55f, "%", true),
                    new FilterParamSpec("平行比例", "Detail Mix", 0f, 1f, 0.40f, "%", true),
                    new FilterParamSpec("柔和膝点", "Softness", 0f, 1f, 0.50f, "%", true),
                    new FilterParamSpec("底噪保护", "Floor Guard", 0f, 1f, 0.60f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "SilkyDeEsser", Dimension = FilterDimension.MicroTexture,
                SlotZh = "丝滑柔焦", SlotEn = "DeEsser",
                NameZh = "丝滑齿音柔化 + 空气感雕琢", NameEn = "Silky De-Esser",
                DescZh = "动态按压刺耳毛刺，同时克制雕琢私密气音空气感", DescEn = "Smooth high-freq de-essing & air",
                Params = new[]
                {
                    new FilterParamSpec("柔焦压制", "Silk", 0f, 1f, 0.55f, "%", true),
                    new FilterParamSpec("毛刺频段", "Freq", 3500f, 9500f, 6200f, "Hz"),
                    new FilterParamSpec("空气感", "Air", 0f, 1f, 0.15f, "%", true),
                    new FilterParamSpec("温热感", "Warmth", 0f, 1f, 0.25f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "TactileSubBass", Dimension = FilterDimension.MicroTexture,
                SlotZh = "温热低震", SlotEn = "SubBass",
                NameZh = "温热低频触觉 · 胸腔震动器", NameEn = "Tactile Sub-Bass",
                DescZh = "包络跟随亚低频谐波生成与轻度胆机偶次饱和", DescEn = "Warm sub-harmonic visceral bass",
                Params = new[]
                {
                    new FilterParamSpec("亚低震感", "Sub Depth", 0f, 1f, 0.45f, "%", true),
                    new FilterParamSpec("胆机暖度", "Tube", 0f, 1f, 0.40f, "%", true),
                    new FilterParamSpec("震动中心", "Sub Hz", 35f, 120f, 65f, "Hz"),
                    new FilterParamSpec("混合比", "Mix", 0f, 1f, 0.70f, "%", true),
                },
            },
            // Dimension IV: Hypnotic Rhythm (5)
            new FilterDescriptor
            {
                Type = "PingPongEcho", Dimension = FilterDimension.HypnoticRhythm,
                SlotZh = "交替叠层", SlotEn = "PingPong",
                NameZh = "左右交替叠层耳语回声", NameEn = "Ping-Pong Echo",
                DescZh = "磁带高频衰减左右交替回声，营造安抚节律", DescEn = "Warm tape ping-pong whisper echo",
                Params = new[]
                {
                    new FilterParamSpec("交替延时", "Delay", 80f, 900f, 380f, "ms"),
                    new FilterParamSpec("叠层反馈", "Feedback", 0f, 0.85f, 0.34f, "%", true),
                    new FilterParamSpec("磁带暗度", "Damping", 600f, 8000f, 2400f, "Hz"),
                    new FilterParamSpec("湿声比", "Wet Mix", 0f, 1f, 0.32f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "GranularMelt", Dimension = FilterDimension.HypnoticRhythm,
                SlotZh = "粘稠融化", SlotEn = "Granular",
                NameZh = "粘稠慢放 + 粒子融化洗音", NameEn = "Granular Melt",
                DescZh = "四通道汉宁窗实时粒子慢放降调与融化洗音", DescEn = "Syrupy granular pitch-melt wash",
                Params = new[]
                {
                    new FilterParamSpec("慢放音调", "Pitch", 0.45f, 1.2f, 0.78f, "x"),
                    new FilterParamSpec("颗粒窗长", "Grain", 40f, 280f, 120f, "ms"),
                    new FilterParamSpec("融化洗音", "Wash", 0f, 1f, 0.45f, "%", true),
                    new FilterParamSpec("湿声比", "Wet Mix", 0f, 1f, 0.55f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "BreathingModulator", Dimension = FilterDimension.HypnoticRhythm,
                SlotZh = "呼吸潮汐", SlotEn = "BreathLFO",
                NameZh = "呼吸节律联动调制器", NameEn = "Breathing Modulator",
                DescZh = "非对称深呼吸潮汐 LFO，同步调制声场明暗与宽度", DescEn = "Hypnotic breathing tide modulator",
                Params = new[]
                {
                    new FilterParamSpec("呼吸频率", "BPM", 3f, 16f, 6.0f, "bpm"),
                    new FilterParamSpec("吸气占比", "Inhale", 0.2f, 0.65f, 0.40f, "%", true),
                    new FilterParamSpec("深度", "Depth", 0f, 1f, 0.55f, "%", true),
                    new FilterParamSpec("明暗潮汐", "Tone", 0f, 1f, 0.65f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "BinauralBeats", Dimension = FilterDimension.HypnoticRhythm,
                SlotZh = "双耳节拍", SlotEn = "Binaural",
                NameZh = "柔和双耳节拍底床", NameEn = "Binaural Beats",
                DescZh = "温润低载波左右耳差频纯音（Delta/Theta/Alpha 波段）", DescEn = "Subtle relaxing binaural beats bed",
                Params = new[]
                {
                    new FilterParamSpec("载波频率", "Carrier", 100f, 320f, 180f, "Hz"),
                    new FilterParamSpec("节拍差频", "Beat", 1.0f, 14.0f, 5.5f, "Hz"),
                    new FilterParamSpec("底床音量", "Level", 0f, 0.25f, 0.06f, "%", true),
                    new FilterParamSpec("温热感", "Warmth", 0f, 1f, 0.35f, "%", true),
                },
            },
            new FilterDescriptor
            {
                Type = "Whisperizer", Dimension = FilterDimension.HypnoticRhythm,
                SlotZh = "声码耳语", SlotEn = "Whisperizer",
                NameZh = "声码器耳语化 (Whisperizer)", NameEn = "Whisperizer",
                DescZh = "12 频段巴克声码器映射音频包络至私密呼吸载波", DescEn = "12-band Bark breath whisperizer",
                Params = new[]
                {
                    new FilterParamSpec("耳语比例", "Mix", 0f, 1f, 0.65f, "%", true),
                    new FilterParamSpec("气音色温", "Color", 0f, 1f, 0.45f, "%", true),
                    new FilterParamSpec("清晰咬字", "Artic", 0f, 1f, 0.60f, "%", true),
                    new FilterParamSpec("空气感", "Air", 0f, 1f, 0.40f, "%", true),
                },
            },
        };

        private static readonly Dictionary<string, FilterDescriptor> _byType = BuildMap();

        private static Dictionary<string, FilterDescriptor> BuildMap()
        {
            var d = new Dictionary<string, FilterDescriptor>(StringComparer.OrdinalIgnoreCase);
            foreach (var f in All) d[f.Type] = f;
            return d;
        }

        public static FilterDescriptor Find(string type) =>
            !string.IsNullOrEmpty(type) && _byType.TryGetValue(type, out var desc) ? desc : All[0];
    }

    public static class SoundCategoryHelper
    {
        private static readonly Dictionary<string, string> CuratedTitlesZh = new Dictionary<string, string>
        {
            ["Heartbeat"] = "温热心跳·低频脉动",
            ["Breathing"] = "近耳呼吸·轻柔气音",
            ["Purring"] = "猫系呼噜·胸腔微震",
            ["Rumble"] = "深沉腔体·暖低频底床",
            ["VSP_VRChat_Movement_Loop"] = "贴身轻缓律动·环绕底床",
            ["Gurgles"] = "经典咕噜·清润肠鸣",
            ["Guts"] = "深层蠕动·温厚肠音",
            ["VSP_Stomach_2020_SM57"] = "腹鸣·SM57 醇厚近场",
            ["VSP_Stomach_2020_NT5"] = "腹鸣·NT5 细腻高频",
            ["VSP_Stomach_2020_X2"] = "腹鸣·X2 隔音清透",
            ["VSP_Stomach_2024_X2"] = "腹鸣·X2 温闷质感",
            ["VSP_Stomach_2024_E100S_Early"] = "腹鸣·E100S 轻柔收录",
            ["VSP_Stomach_2024_E100S_Mid"] = "腹鸣·E100S 饱满中段",
            ["VSP_Stomach_2024_E100S_Late"] = "腹鸣·E100S 精选细腻",
            ["VSP_VRChat_Growls_Loop"] = "持续腹鸣·低沉音墙",
            ["Swallows"] = "经典轻缓吞咽",
            ["VSP_Gulps_2020"] = "贴喉近场吞咽",
            ["VSP_Gulps_2024"] = "湿润清脆吞咽",
            ["VSP_Slurps"] = "轻柔吸吮与吸管水声",
            ["Burbling"] = "气泡翻涌·持续水底",
            ["VSP_Water_Slosh_2020"] = "近距水瓶轻晃",
            ["VSP_Water_Slosh_2024"] = "涌动水波晃荡",
            ["VSP_Liquid_Cheeks"] = "口腔液态微泡搅动",
            ["VSP_Liquid_Tub"] = "深水盆荡漾与拍水",
            ["Squishes"] = "湿滑点触·轻揉挤压",
            ["Squishing"] = "持续湿滑揉压底床",
            ["VSP_Pumpkin_Squelch_2020"] = "粘稠揉压与微溅",
            ["VSP_Pumpkin_Passives_Loop"] = "持续粘稠细响底床",
            ["VSP_Pumpkin2_Squeezes"] = "深层粘稠挤压质感",
            ["VSP_Pumpkin2_Passive_Loop"] = "长时柔和粘稠底噪",
            ["Burps"] = "经典轻缓饱嗝",
            ["VSP_Burps_X2_ISO"] = "隔音棚醇厚饱嗝",
            ["VSP_Burps_R0DE_SM57"] = "近场清晰饱嗝",
            ["VSP_Burps_2024_VRChat"] = "自然放松饱嗝精选",
            ["VSP_Burps_Rapax_2026"] = "细腻短促排气精选",
        };

        public static string DisplayName(SoundSetDefinition set, bool zh)
        {
            if (set == null) return "";
            if (!zh) return string.IsNullOrEmpty(set.nameEn) ? set.id : set.nameEn;
            if (!set.isUserCreated && CuratedTitlesZh.TryGetValue(set.id, out var curated)) return curated;
            return string.IsNullOrEmpty(set.nameZh) ? set.id : set.nameZh;
        }

        public static StudioSoundCategory PrimaryCategory(SoundSetDefinition set)
        {
            if (set == null) return StudioSoundCategory.CustomFolders;
            if (set.isUserCreated) return StudioSoundCategory.CustomFolders;
            string lo = (set.id ?? "").ToLowerInvariant();
            if (lo == "heartbeat" || lo == "breathing" || lo == "purring" || lo == "rumble" || lo.Contains("movement"))
                return StudioSoundCategory.BodyRhythm;
            if (lo.Contains("gurgle") || lo == "guts" || lo.Contains("stomach") || lo.Contains("growl"))
                return StudioSoundCategory.StomachGurgle;
            if (lo.Contains("swallow") || lo.Contains("gulp") || lo.Contains("slurp"))
                return StudioSoundCategory.ThroatSwallow;
            if (lo == "burbling" || lo.Contains("water") || lo.Contains("liquid"))
                return StudioSoundCategory.WaterLiquid;
            if (lo.Contains("squish") || lo.Contains("pumpkin") || lo.Contains("squelch") || lo.Contains("squeeze"))
                return StudioSoundCategory.SquishTexture;
            if (lo.Contains("burp") || lo.Contains("belch"))
                return StudioSoundCategory.GasRelease;
            return StudioSoundCategory.CustomFolders;
        }

        public static string CategoryLabel(StudioSoundCategory cat, bool zh) => cat switch
        {
            StudioSoundCategory.ActiveScene => zh ? "当前挂载" : "Mounted",
            StudioSoundCategory.All => zh ? "全部音源" : "All",
            StudioSoundCategory.BodyRhythm => zh ? "心跳呼吸" : "Body",
            StudioSoundCategory.StomachGurgle => zh ? "腹鸣肠涌" : "Stomach",
            StudioSoundCategory.ThroatSwallow => zh ? "喉间吞咽" : "Swallows",
            StudioSoundCategory.WaterLiquid => zh ? "液态水声" : "Liquid",
            StudioSoundCategory.SquishTexture => zh ? "湿滑揉压" : "Viscous",
            StudioSoundCategory.GasRelease => zh ? "饱嗝排气" : "Release",
            StudioSoundCategory.CustomFolders => zh ? "自定义" : "Custom",
            StudioSoundCategory.Favorites => zh ? "我的收藏" : "Favorites",
            _ => "",
        };
    }
}
