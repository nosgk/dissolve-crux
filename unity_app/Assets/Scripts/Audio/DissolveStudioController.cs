using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using DissolveCrux.Core;
using DissolveCrux.Gastric3D;
using UnityEngine;
using UnityEngine.Networking;

namespace DissolveCrux.Audio
{
    /// <summary>
    /// Complete central application controller for DissolveCrux Unity 6:
    ///   - Loads 1,485 offline audio assets & 35 built-in SoundSets + custom user folders
    ///   - Drives native C++20 AAudio 20-Filter DSP Engine + Android ForegroundService on device
    ///   - Provides live Unity AudioSource multi-track playback & real-time telemetry in Editor
    ///   - Manages Built-in & User Presets, Soundscape Randomizer, Sleep Timer, Stereo Balance, & Settings
    ///   - Streams live audio telemetry directly into GastricEndoscopyDirector every frame!
    /// </summary>
    public sealed class DissolveStudioController : MonoBehaviour
    {
        public GastricEndoscopyDirector endoscopyDirector;

        public SoundPackDto SoundPack { get; private set; }
        public List<SavedPreset> Presets { get; } = new List<SavedPreset>();
        public int ActivePresetIndex { get; private set; }
        public MixerSceneState Scene { get; private set; }
        public StudioSettingsData Settings { get; private set; } = new StudioSettingsData();

        public bool IsReady { get; private set; }
        public bool IsPlaying { get; private set; }
        public bool IsDecodingClips { get; private set; }
        public string StatusBanner { get; private set; } = "初始化中…";

        // Sleep timer state
        public bool SleepTimerActive { get; private set; }
        public float SleepTimerRemainingSec { get; private set; }
        public float SleepTimerTotalSec { get; private set; }

        public AudioTelemetrySnapshot Telemetry { get; private set; } = AudioTelemetrySnapshot.CreateSilent();

        public event Action OnStateChanged;

        private readonly Dictionary<string, SoundSetDefinition> _soundSetById = new Dictionary<string, SoundSetDefinition>();
        private readonly Dictionary<string, AudioClipSpec> _clipByKey = new Dictionary<string, AudioClipSpec>();
        private readonly float[] _telemetryRaw = new float[DissolveNativeDsp.TelemetryFloatCount];

        // Editor playback fallback pool so PC/Editor play mode has real sound & live meters!
        private readonly List<AudioSource> _editorLoopSources = new List<AudioSource>();
        private AudioSource _editorPreviewSource;
        private readonly Dictionary<string, AudioClip> _editorClipCache = new Dictionary<string, AudioClip>();
        private readonly float[] _editorSampleBufL = new float[256];
        private readonly float[] _editorSampleBufR = new float[256];
        private float _editorIntervalTimer;

        private string SettingsFilePath => Path.Combine(Application.persistentDataPath, "dissolve_settings_v1.json");
        private string PresetsFilePath => Path.Combine(Application.persistentDataPath, "dissolve_presets_v1.json");

        public bool IsChinese => Settings.language == (int)AppLanguage.Zh;

        private void Awake()
        {
            Application.targetFrameRate = 60;
            Screen.sleepTimeout = SleepTimeout.SystemSetting;
            LoadSettings();
            ApplyOrientationSetting();
            LoadSoundPackAndPresets();
            InitializeAudioEngine();
        }

        private void OnApplicationQuit()
        {
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                DissolveNativeDsp.dissolve_pause_playback();
                DissolveNativeDsp.dissolve_shutdown_engine();
            }
        }

        private void Update()
        {
            // Sync play state if Android notification toggled pause/resume while backgrounded
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                bool nativePlaying = DissolveNativeDsp.dissolve_is_playing() != 0;
                if (nativePlaying != IsPlaying && !IsDecodingClips)
                {
                    IsPlaying = nativePlaying;
                    OnStateChanged?.Invoke();
                }
            }

            UpdateSleepTimer(Time.deltaTime);
            PollAudioTelemetry(Time.deltaTime);

            // Drive live 3D gastric motility from audio telemetry
            if (endoscopyDirector != null)
            {
                float rmsAvg = 0.5f * (Telemetry.RmsL + Telemetry.RmsR);
                float revWet = ResolveActiveReverbWet();
                endoscopyDirector.MotionIntensity = Settings.motionIntensity;
                endoscopyDirector.ReducedMotion = Settings.reducedMotion;
                endoscopyDirector.FeedAudioTelemetry(rmsAvg, Telemetry.LowBandEnergy, revWet);
            }
        }

        // -------------------------------------------------------------------
        // Initialization & Persistence
        // -------------------------------------------------------------------

        private void LoadSettings()
        {
            try
            {
                if (File.Exists(SettingsFilePath))
                {
                    var loaded = JsonUtility.FromJson<StudioSettingsData>(File.ReadAllText(SettingsFilePath));
                    if (loaded != null) Settings = loaded;
                }
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveStudio] Settings load fallback: {ex.Message}");
            }
            if (Settings.favorites == null) Settings.favorites = new List<string>();
            if (Settings.customFolders == null) Settings.customFolders = new List<SoundSetDefinition>();
        }

        public void SaveSettings()
        {
            try
            {
                File.WriteAllText(SettingsFilePath, JsonUtility.ToJson(Settings, true));
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveStudio] Settings save failed: {ex.Message}");
            }
        }

        private void LoadSoundPackAndPresets()
        {
            string json = StreamingAssetsHelper.ReadAllText("soundpack_default.json");
            SoundPack = !string.IsNullOrWhiteSpace(json)
                ? JsonUtility.FromJson<SoundPackDto>(json)
                : new SoundPackDto();

            if (SoundPack.soundSets == null) SoundPack.soundSets = new List<SoundSetDefinition>();
            if (SoundPack.defaultSoundscapes == null) SoundPack.defaultSoundscapes = new List<DefaultSoundscapeDto>();

            // Append persisted user custom folders
            foreach (var cf in Settings.customFolders)
            {
                if (cf != null && !SoundPack.soundSets.Any(s => s.id == cf.id))
                {
                    cf.isUserCreated = true;
                    SoundPack.soundSets.Add(cf);
                }
            }

            RebuildSoundIndex();

            // Build 3 built-in presets + load user presets
            Presets.Clear();
            Presets.Add(new SavedPreset
            {
                id = "builtin_default",
                name = IsChinese ? "默认深度沉浸" : "Default Immersion",
                isBuiltIn = true,
                scene = BuildSceneFromSoundPackDefaults(),
            });
            Presets.Add(new SavedPreset
            {
                id = "builtin_gentle",
                name = IsChinese ? "轻柔呼吸与心跳" : "Gentle Breathing & Heartbeat",
                isBuiltIn = true,
                scene = BuildGentlePresetScene(),
            });
            Presets.Add(new SavedPreset
            {
                id = "builtin_deep",
                name = IsChinese ? "深海低频共鸣" : "Deep Visceral Rumble",
                isBuiltIn = true,
                scene = BuildDeepPresetScene(),
            });

            try
            {
                if (File.Exists(PresetsFilePath))
                {
                    var wrap = JsonUtility.FromJson<SavedPresetsWrapper>(File.ReadAllText(PresetsFilePath));
                    if (wrap?.userPresets != null)
                    {
                        foreach (var up in wrap.userPresets)
                        {
                            if (up != null && up.scene != null)
                            {
                                up.isBuiltIn = false;
                                Presets.Add(up);
                            }
                        }
                    }
                }
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveStudio] Presets load fallback: {ex.Message}");
            }

            ActivePresetIndex = 0;
            Scene = Presets[0].scene.Clone();
        }

        private void RebuildSoundIndex()
        {
            _soundSetById.Clear();
            _clipByKey.Clear();
            foreach (var set in SoundPack.soundSets)
            {
                if (set == null || string.IsNullOrEmpty(set.id)) continue;
                _soundSetById[set.id] = set;
                if (set.clips == null) continue;
                foreach (var c in set.clips)
                {
                    if (c != null && !string.IsNullOrEmpty(c.key))
                        _clipByKey[c.key] = c;
                }
            }
        }

        private void SaveUserPresets()
        {
            try
            {
                var wrap = new SavedPresetsWrapper
                {
                    userPresets = Presets.Where(p => !p.isBuiltIn).ToList(),
                };
                File.WriteAllText(PresetsFilePath, JsonUtility.ToJson(wrap, true));
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveStudio] Presets save failed: {ex.Message}");
            }
        }

        private void InitializeAudioEngine()
        {
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                DissolveNativeDsp.RequestAndroidNotificationPermission();
                bool ok = DissolveNativeDsp.dissolve_init_engine() != 0;
                ApplyGlobalAudioParams();
                StatusBanner = ok
                    ? (IsChinese ? "离线 C++20 AAudio 引擎就绪" : "Offline C++20 AAudio Ready")
                    : (IsChinese ? "音频引擎初始化重试中" : "Audio Init Pending");
                IsReady = true;
                CommitSceneTopologyAsync(Scene);
            }
            else
            {
                // Editor live audio playback setup
                _editorPreviewSource = gameObject.AddComponent<AudioSource>();
                _editorPreviewSource.playOnAwake = false;
                for (int i = 0; i < 6; i++)
                {
                    var src = gameObject.AddComponent<AudioSource>();
                    src.playOnAwake = false;
                    src.loop = true;
                    _editorLoopSources.Add(src);
                }
                StatusBanner = IsChinese ? "离线引擎就绪 (Unity 6)" : "Offline Engine Ready (Unity 6)";
                IsReady = true;
            }
            OnStateChanged?.Invoke();
        }

        // -------------------------------------------------------------------
        // Playback, Volume, Balance & Sleep Timer
        // -------------------------------------------------------------------

        public void TogglePlayPause()
        {
            if (IsPlaying)
            {
                IsPlaying = false;
                if (DissolveNativeDsp.IsNativeAndroid)
                {
                    DissolveNativeDsp.dissolve_pause_playback();
                    DissolveNativeDsp.SyncAndroidForegroundService(false, CurrentPresetName());
                }
                else
                {
                    foreach (var s in _editorLoopSources) s.Pause();
                }
            }
            else
            {
                IsPlaying = true;
                if (DissolveNativeDsp.IsNativeAndroid)
                {
                    DissolveNativeDsp.dissolve_start_playback();
                    DissolveNativeDsp.SyncAndroidForegroundService(true, CurrentPresetName());
                }
                else
                {
                    StartCoroutine(SyncEditorAudioCoroutine());
                }
            }
            OnStateChanged?.Invoke();
        }

        public void SetMasterVolume(float vol)
        {
            Scene.masterVolume = Mathf.Clamp01(vol);
            if (DissolveNativeDsp.IsNativeAndroid)
                DissolveNativeDsp.dissolve_set_master_volume(Scene.masterVolume);
            else
                UpdateEditorAudioLevels();
            OnStateChanged?.Invoke();
        }

        public void SetStereoBalance(bool locked, float leftDb, float rightDb)
        {
            Settings.stereoLocked = locked;
            Settings.leftTrimDb = Mathf.Clamp(leftDb, -18f, 6f);
            Settings.rightTrimDb = locked ? Settings.leftTrimDb : Mathf.Clamp(rightDb, -18f, 6f);
            ApplyGlobalAudioParams();
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void StartSleepTimerMinutes(int minutes)
        {
            minutes = Mathf.Clamp(minutes, 1, 480);
            SleepTimerTotalSec = minutes * 60f;
            SleepTimerRemainingSec = SleepTimerTotalSec;
            SleepTimerActive = true;
            DissolveNativeDsp.dissolve_set_sleep_timer_gain(1f);
            OnStateChanged?.Invoke();
        }

        public void CancelSleepTimer()
        {
            SleepTimerActive = false;
            SleepTimerRemainingSec = 0f;
            DissolveNativeDsp.dissolve_set_sleep_timer_gain(1f);
            OnStateChanged?.Invoke();
        }

        private void UpdateSleepTimer(float dt)
        {
            if (!SleepTimerActive) return;
            SleepTimerRemainingSec = Mathf.Max(0f, SleepTimerRemainingSec - dt);
            float fadeGain = SleepTimerRemainingSec < 30f ? Mathf.Clamp01(SleepTimerRemainingSec / 30f) : 1f;
            DissolveNativeDsp.dissolve_set_sleep_timer_gain(fadeGain);
            if (SleepTimerRemainingSec <= 0f)
            {
                SleepTimerActive = false;
                if (IsPlaying) TogglePlayPause();
                DissolveNativeDsp.dissolve_set_sleep_timer_gain(1f);
            }
        }

        // -------------------------------------------------------------------
        // Scene Editing, Presets, Library, Randomizer & Settings
        // -------------------------------------------------------------------

        public void SelectPreset(int index)
        {
            if (Presets.Count == 0) return;
            ActivePresetIndex = ((index % Presets.Count) + Presets.Count) % Presets.Count;
            Scene = Presets[ActivePresetIndex].scene.Clone();
            CommitSceneTopologyAsync(Scene);
            if (IsPlaying && DissolveNativeDsp.IsNativeAndroid)
                DissolveNativeDsp.SyncAndroidForegroundService(true, CurrentPresetName());
            OnStateChanged?.Invoke();
        }

        public void SaveNewPreset(string name)
        {
            if (string.IsNullOrWhiteSpace(name)) name = IsChinese ? $"自定义预设 {Presets.Count + 1}" : $"Preset {Presets.Count + 1}";
            var preset = new SavedPreset
            {
                id = "user_" + Guid.NewGuid().ToString("N").Substring(0, 10),
                name = name.Trim(),
                isBuiltIn = false,
                scene = Scene.Clone(),
            };
            Presets.Add(preset);
            ActivePresetIndex = Presets.Count - 1;
            SaveUserPresets();
            OnStateChanged?.Invoke();
        }

        public void OverwriteActivePreset()
        {
            if (ActivePresetIndex < 0 || ActivePresetIndex >= Presets.Count) return;
            if (Presets[ActivePresetIndex].isBuiltIn) return;
            Presets[ActivePresetIndex].scene = Scene.Clone();
            SaveUserPresets();
            OnStateChanged?.Invoke();
        }

        public void DeletePreset(string id)
        {
            int idx = Presets.FindIndex(p => p.id == id && !p.isBuiltIn);
            if (idx < 0) return;
            Presets.RemoveAt(idx);
            if (ActivePresetIndex >= Presets.Count) ActivePresetIndex = Mathf.Max(0, Presets.Count - 1);
            SaveUserPresets();
            OnStateChanged?.Invoke();
        }

        public string ExportCurrentPresetJson() => JsonUtility.ToJson(Scene, true);

        public bool ImportPresetJson(string rawJson, string presetName)
        {
            try
            {
                var parsed = JsonUtility.FromJson<MixerSceneState>(rawJson);
                if (parsed == null || parsed.soundscapes == null || parsed.soundscapes.Count == 0) return false;
                Scene = parsed;
                SaveNewPreset(string.IsNullOrWhiteSpace(presetName) ? "Imported Preset" : presetName);
                CommitSceneTopologyAsync(Scene);
                return true;
            }
            catch (Exception) { return false; }
        }

        public void UpdateSceneTopology(MixerSceneState nextScene)
        {
            Scene = nextScene;
            CommitSceneTopologyAsync(Scene);
            OnStateChanged?.Invoke();
        }

        public void UpdateFilterParametersFast(FilterNodeState f)
        {
            if (f == null) return;
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                int act = f.active ? 1 : 0;
                switch (f.filterType)
                {
                    case "LowpassFilter":
                    case "HighpassFilter":
                        DissolveNativeDsp.dissolve_update_biquad_filter(f.id, f.p0, act);
                        break;
                    case "StereoWidthFilter":
                        DissolveNativeDsp.dissolve_update_stereo_width_filter(f.id, f.p0, act);
                        break;
                    case "DelayFilter":
                        DissolveNativeDsp.dissolve_update_delay_filter(f.id, f.p0, f.p1, act);
                        break;
                    case "ReverbFilter":
                        DissolveNativeDsp.dissolve_update_reverb_filter(f.id, f.p0, f.p1, f.p2, f.p3, act);
                        break;
                    default:
                        DissolveNativeDsp.dissolve_update_asmr_filter(f.id, f.p0, f.p1, f.p2, f.p3, act);
                        break;
                }
            }
            OnStateChanged?.Invoke();
        }

        public void UpdateTrackParametersFast(SoundscapeState sc, SourceTrackState t)
        {
            if (sc == null || t == null) return;
            bool anySolo = sc.sources.Any(s => s.soloed);
            bool effMuted = t.muted || (anySolo && !t.soloed);
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                int ov = t.materialOverlayEnabled ? 1 : 0;
                int act = t.active ? 1 : 0;
                int mut = effMuted ? 1 : 0;
                if (t.isInterval)
                    DissolveNativeDsp.dissolve_update_interval_node(t.id, t.volume, t.pitch, t.intervalMinSec, t.intervalMaxSec, t.pitchMin, t.pitchMax, t.panMin, t.panMax, ov, t.materialOverlayMin, t.materialOverlayMax, act, mut);
                else
                    DissolveNativeDsp.dissolve_update_looping_node(t.id, t.volume, t.pitch, t.intervalMinSec, t.intervalMaxSec, t.pitchMin, t.pitchMax, t.panMin, t.panMax, ov, t.materialOverlayMin, t.materialOverlayMax, act, mut);
            }
            else
            {
                UpdateEditorAudioLevels();
            }
            OnStateChanged?.Invoke();
        }

        public void MountSoundSetToActiveLayer(string soundSetId)
        {
            var sc = Scene.ResolveSelectedSoundscape();
            if (sc == null || !_soundSetById.TryGetValue(soundSetId, out var def)) return;
            var d = def.defaults ?? new SoundSetDefaultsDto();
            var track = new SourceTrackState
            {
                id = "trk_" + Guid.NewGuid().ToString("N").Substring(0, 10),
                soundSetId = def.id,
                name = SoundCategoryHelper.DisplayName(def, IsChinese),
                isInterval = def.IsInterval,
                active = true,
                volume = d.volume > 0f ? d.volume : 0.85f,
                pitch = d.pitch > 0f ? d.pitch : 1.0f,
                intervalMinSec = d.intervalMinSec > 0f ? d.intervalMinSec : 4f,
                intervalMaxSec = d.intervalMaxSec > 0f ? d.intervalMaxSec : 7f,
                pitchMin = d.pitchMin > 0f ? d.pitchMin : 0.88f,
                pitchMax = d.pitchMax > 0f ? d.pitchMax : 1.12f,
                panMin = d.panMin,
                panMax = d.panMax,
            };
            sc.sources.Add(track);
            sc.selectedSourceId = track.id;
            UpdateSceneTopology(Scene);
        }

        public void AddFilterToActiveLayer(string filterType)
        {
            var sc = Scene.ResolveSelectedSoundscape();
            if (sc == null) return;
            var desc = DissolveFilterCatalog.Find(filterType);
            var node = desc.CreateDefault();
            sc.filters.Add(node);
            sc.selectedFilterId = node.id;
            UpdateSceneTopology(Scene);
        }

        public void RemoveFilterFromActiveLayer(string filterId)
        {
            var sc = Scene.ResolveSelectedSoundscape();
            if (sc == null) return;
            sc.filters.RemoveAll(f => f.id == filterId);
            sc.selectedFilterId = sc.filters.Count > 0 ? sc.filters[0].id : null;
            UpdateSceneTopology(Scene);
        }

        public void AddNewSoundscapeLayer()
        {
            var sc = new SoundscapeState
            {
                id = "sc_" + Guid.NewGuid().ToString("N").Substring(0, 10),
                name = IsChinese ? $"声景层 {Scene.soundscapes.Count + 1}" : $"Layer {Scene.soundscapes.Count + 1}",
                volume = 0.85f,
            };
            Scene.soundscapes.Add(sc);
            Scene.selectedSoundscapeId = sc.id;
            UpdateSceneTopology(Scene);
        }

        public void RandomizeActiveSoundscape()
        {
            var sc = Scene.ResolveSelectedSoundscape();
            if (sc == null || SoundPack.soundSets.Count == 0) return;

            var rng = new System.Random(Environment.TickCount ^ Guid.NewGuid().GetHashCode());
            sc.sources.Clear();
            var loops = SoundPack.soundSets.Where(s => !s.IsInterval && s.clips.Count > 0).ToList();
            var intervals = SoundPack.soundSets.Where(s => s.IsInterval && s.clips.Count > 0).ToList();

            int loopCount = Mathf.Min(2, loops.Count);
            for (int i = 0; i < loopCount; i++)
            {
                var pick = loops[rng.Next(loops.Count)];
                if (sc.sources.Any(x => x.soundSetId == pick.id)) continue;
                sc.sources.Add(new SourceTrackState
                {
                    id = "rnd_l_" + Guid.NewGuid().ToString("N").Substring(0, 8),
                    soundSetId = pick.id,
                    name = SoundCategoryHelper.DisplayName(pick, IsChinese),
                    isInterval = false,
                    volume = Mathf.Lerp(0.45f, 0.92f, (float)rng.NextDouble()),
                    pitch = Mathf.Lerp(0.72f, 1.05f, (float)rng.NextDouble()),
                });
            }

            int intCount = Mathf.Min(3, intervals.Count);
            for (int i = 0; i < intCount; i++)
            {
                var pick = intervals[rng.Next(intervals.Count)];
                if (sc.sources.Any(x => x.soundSetId == pick.id)) continue;
                sc.sources.Add(new SourceTrackState
                {
                    id = "rnd_i_" + Guid.NewGuid().ToString("N").Substring(0, 8),
                    soundSetId = pick.id,
                    name = SoundCategoryHelper.DisplayName(pick, IsChinese),
                    isInterval = true,
                    volume = Mathf.Lerp(0.55f, 0.95f, (float)rng.NextDouble()),
                    intervalMinSec = Mathf.Lerp(2.2f, 5.5f, (float)rng.NextDouble()),
                    intervalMaxSec = Mathf.Lerp(6.5f, 12.0f, (float)rng.NextDouble()),
                    pitchMin = 0.78f,
                    pitchMax = 1.08f,
                    panMin = -0.65f,
                    panMax = 0.65f,
                });
            }
            sc.selectedSourceId = sc.sources.Count > 0 ? sc.sources[0].id : null;

            // Add 1-2 atmospheric ASMR filters
            sc.filters.Clear();
            sc.filters.Add(DissolveFilterCatalog.Find("ReverbFilter").CreateDefault());
            string[] funFx = { "BinauralOrbit", "ProximityPull", "OcclusionFilter", "BoneConduction", "BreathingModulator" };
            sc.filters.Add(DissolveFilterCatalog.Find(funFx[rng.Next(funFx.Length)]).CreateDefault());
            sc.selectedFilterId = sc.filters[0].id;

            UpdateSceneTopology(Scene);
        }

        public void ToggleFavorite(string soundSetId)
        {
            if (string.IsNullOrEmpty(soundSetId)) return;
            if (Settings.favorites.Contains(soundSetId)) Settings.favorites.Remove(soundSetId);
            else Settings.favorites.Add(soundSetId);
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetLanguage(AppLanguage lang)
        {
            Settings.language = (int)lang;
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetOledPureBlack(bool enabled)
        {
            Settings.oledPureBlack = enabled;
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetOrientationMode(StudioOrientationMode mode)
        {
            Settings.orientationMode = (int)mode;
            ApplyOrientationSetting();
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetRandomAlgorithm(RandomAlgorithmMode mode)
        {
            Settings.randomAlgorithm = (int)mode;
            DissolveNativeDsp.dissolve_set_random_algorithm(Settings.randomAlgorithm);
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetNativePitch(bool enabled)
        {
            Settings.nativePitchEnabled = enabled;
            DissolveNativeDsp.dissolve_set_native_pitch(enabled ? 1 : 0);
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void SetMotionIntensity(float val)
        {
            Settings.motionIntensity = Mathf.Clamp(val, 0f, 1.5f);
            SaveSettings();
            OnStateChanged?.Invoke();
        }

        public void PreviewClip(AudioClipSpec clip)
        {
            if (clip == null) return;
            if (DissolveNativeDsp.IsNativeAndroid)
            {
                Task.Run(() =>
                {
                    if (DissolveNativeDsp.DecodeAndRegisterAndroidClip(clip))
                        DissolveNativeDsp.dissolve_trigger_preview(clip.key, 0.85f);
                });
            }
            else
            {
                StartCoroutine(PlayEditorPreviewCoroutine(clip));
            }
        }

        public void StopPreview()
        {
            if (DissolveNativeDsp.IsNativeAndroid) DissolveNativeDsp.dissolve_stop_preview();
            else if (_editorPreviewSource != null) _editorPreviewSource.Stop();
        }

        public SoundSetDefinition GetSoundSet(string id) =>
            !string.IsNullOrEmpty(id) && _soundSetById.TryGetValue(id, out var set) ? set : null;

        public string CurrentPresetName() =>
            (ActivePresetIndex >= 0 && ActivePresetIndex < Presets.Count) ? Presets[ActivePresetIndex].name : "溶响 ASMR 3D";

        // -------------------------------------------------------------------
        // Native C++20 Scene Commit & Telemetry Polling
        // -------------------------------------------------------------------

        private void ApplyGlobalAudioParams()
        {
            float gainL = Mathf.Pow(10f, Settings.leftTrimDb / 20f);
            float gainR = Mathf.Pow(10f, Settings.rightTrimDb / 20f);
            DissolveNativeDsp.dissolve_set_master_volume(Scene != null ? Scene.masterVolume : 0.85f);
            DissolveNativeDsp.dissolve_set_channel_trim(gainL, gainR);
            DissolveNativeDsp.dissolve_set_random_algorithm(Settings.randomAlgorithm);
            DissolveNativeDsp.dissolve_set_native_pitch(Settings.nativePitchEnabled ? 1 : 0);
        }

        private void ApplyOrientationSetting()
        {
            switch ((StudioOrientationMode)Settings.orientationMode)
            {
                case StudioOrientationMode.Landscape:
                    Screen.orientation = ScreenOrientation.LandscapeLeft;
                    break;
                case StudioOrientationMode.Portrait:
                    Screen.orientation = ScreenOrientation.Portrait;
                    break;
                default:
                    Screen.orientation = ScreenOrientation.AutoRotation;
                    break;
            }
        }

        private async void CommitSceneTopologyAsync(MixerSceneState targetScene)
        {
            if (targetScene == null) return;
            if (!DissolveNativeDsp.IsNativeAndroid)
            {
                if (IsPlaying) StartCoroutine(SyncEditorAudioCoroutine());
                return;
            }

            var snapshot = targetScene.Clone();
            var clipsToDecode = new List<AudioClipSpec>();
            var keptKeys = new HashSet<string>();

            foreach (var sc in snapshot.soundscapes)
            {
                foreach (var trk in sc.sources)
                {
                    if (!_soundSetById.TryGetValue(trk.soundSetId, out var set)) continue;
                    var keys = (trk.selectedClipKeys != null && trk.selectedClipKeys.Count > 0)
                        ? trk.selectedClipKeys
                        : set.clips.Select(c => c.key).ToList();
                    foreach (var k in keys)
                    {
                        if (keptKeys.Add(k) && _clipByKey.TryGetValue(k, out var spec))
                            clipsToDecode.Add(spec);
                    }
                }
            }

            IsDecodingClips = true;
            await Task.Run(() =>
            {
                foreach (var spec in clipsToDecode)
                {
                    DissolveNativeDsp.DecodeAndRegisterAndroidClip(spec);
                }

                DissolveNativeDsp.dissolve_begin_scene_update();
                bool anyScSolo = snapshot.soundscapes.Any(s => s.soloed);
                string selScId = snapshot.ResolveSelectedSoundscape()?.id;

                foreach (var sc in snapshot.soundscapes)
                {
                    bool scMuted = !sc.active || sc.muted || (anyScSolo && !sc.soloed)
                        || (!snapshot.multiLayerMixEnabled && sc.id != selScId);
                    DissolveNativeDsp.dissolve_add_soundscape(sc.id, sc.name, sc.volume, scMuted ? 1 : 0);

                    bool anyTrkSolo = sc.sources.Any(s => s.soloed);
                    foreach (var trk in sc.sources)
                    {
                        if (!_soundSetById.TryGetValue(trk.soundSetId, out var set)) continue;
                        var keys = (trk.selectedClipKeys != null && trk.selectedClipKeys.Count > 0)
                            ? trk.selectedClipKeys
                            : set.clips.Select(c => c.key).ToList();
                        string joined = string.Join("|", keys);
                        bool tMuted = trk.muted || (anyTrkSolo && !trk.soloed);

                        if (trk.isInterval)
                        {
                            DissolveNativeDsp.dissolve_add_interval_source(
                                sc.id, trk.id, trk.soundSetId, joined,
                                trk.volume, trk.pitch, trk.intervalMinSec, trk.intervalMaxSec,
                                trk.pitchMin, trk.pitchMax, trk.panMin, trk.panMax,
                                trk.materialOverlayEnabled ? 1 : 0, trk.materialOverlayMin, trk.materialOverlayMax,
                                trk.active ? 1 : 0, tMuted ? 1 : 0);
                        }
                        else
                        {
                            DissolveNativeDsp.dissolve_add_looping_source(
                                sc.id, trk.id, trk.soundSetId, joined,
                                trk.volume, trk.pitch, trk.intervalMinSec, trk.intervalMaxSec,
                                trk.pitchMin, trk.pitchMax, trk.panMin, trk.panMax,
                                trk.materialOverlayEnabled ? 1 : 0, trk.materialOverlayMin, trk.materialOverlayMax,
                                trk.active ? 1 : 0, tMuted ? 1 : 0);
                        }
                    }

                    foreach (var f in sc.filters)
                    {
                        int act = f.active ? 1 : 0;
                        switch (f.filterType)
                        {
                            case "LowpassFilter":
                                DissolveNativeDsp.dissolve_add_biquad_filter(sc.id, f.id, 0, f.p0, act); break;
                            case "HighpassFilter":
                                DissolveNativeDsp.dissolve_add_biquad_filter(sc.id, f.id, 1, f.p0, act); break;
                            case "StereoWidthFilter":
                                DissolveNativeDsp.dissolve_add_stereo_width_filter(sc.id, f.id, f.p0, act); break;
                            case "DelayFilter":
                                DissolveNativeDsp.dissolve_add_delay_filter(sc.id, f.id, f.p0, f.p1, act); break;
                            case "ReverbFilter":
                                DissolveNativeDsp.dissolve_add_reverb_filter(sc.id, f.id, f.p0, f.p1, f.p2, f.p3, act); break;
                            default:
                                DissolveNativeDsp.dissolve_add_asmr_filter(sc.id, f.id, f.filterType, f.p0, f.p1, f.p2, f.p3, act); break;
                        }
                    }
                }

                DissolveNativeDsp.dissolve_commit_scene_update();
                DissolveNativeDsp.dissolve_retain_clips(string.Join("|", keptKeys));
            });
            IsDecodingClips = false;
            ApplyGlobalAudioParams();
        }

        private void PollAudioTelemetry(float dt)
        {
            var snap = Telemetry;
            if (snap.ScopeL == null) snap = AudioTelemetrySnapshot.CreateSilent();

            if (DissolveNativeDsp.IsNativeAndroid)
            {
                if (IsPlaying || DissolveNativeDsp.dissolve_is_preview_active() != 0)
                {
                    DissolveNativeDsp.dissolve_poll_telemetry(_telemetryRaw, _telemetryRaw.Length);
                    snap.RmsL = Mathf.Clamp01(_telemetryRaw[0]);
                    snap.RmsR = Mathf.Clamp01(_telemetryRaw[1]);
                    snap.PeakL = Mathf.Clamp01(_telemetryRaw[2]);
                    snap.PeakR = Mathf.Clamp01(_telemetryRaw[3]);
                    snap.LowBandEnergy = Mathf.Clamp01(_telemetryRaw[4]);
                    snap.MidBandEnergy = Mathf.Clamp01(_telemetryRaw[5]);
                    for (int i = 0; i < AudioTelemetrySnapshot.ScopePoints; i++)
                    {
                        snap.ScopeL[i] = _telemetryRaw[6 + i];
                        snap.ScopeR[i] = _telemetryRaw[6 + AudioTelemetrySnapshot.ScopePoints + i];
                    }
                }
                else
                {
                    DecayTelemetry(ref snap, dt);
                }
            }
            else
            {
                // Editor live AudioListener output analysis
                if (IsPlaying || (_editorPreviewSource != null && _editorPreviewSource.isPlaying))
                {
                    AudioListener.GetOutputData(_editorSampleBufL, 0);
                    AudioListener.GetOutputData(_editorSampleBufR, 1);
                    float sumL = 0f, sumR = 0f, pkL = 0f, pkR = 0f;
                    for (int i = 0; i < _editorSampleBufL.Length; i++)
                    {
                        float l = _editorSampleBufL[i];
                        float r = _editorSampleBufR[i];
                        sumL += l * l; sumR += r * r;
                        pkL = Mathf.Max(pkL, Mathf.Abs(l));
                        pkR = Mathf.Max(pkR, Mathf.Abs(r));
                    }
                    float rmsL = Mathf.Clamp01(Mathf.Sqrt(sumL / _editorSampleBufL.Length) * 2.4f);
                    float rmsR = Mathf.Clamp01(Mathf.Sqrt(sumR / _editorSampleBufR.Length) * 2.4f);
                    snap.RmsL = rmsL;
                    snap.RmsR = rmsR;
                    snap.PeakL = Mathf.Clamp01(pkL);
                    snap.PeakR = Mathf.Clamp01(pkR);
                    snap.LowBandEnergy = Mathf.Clamp01((rmsL + rmsR) * 0.55f);
                    snap.MidBandEnergy = Mathf.Clamp01((rmsL + rmsR) * 0.45f);
                    for (int i = 0; i < AudioTelemetrySnapshot.ScopePoints; i++)
                    {
                        int idx = (i * _editorSampleBufL.Length) / AudioTelemetrySnapshot.ScopePoints;
                        snap.ScopeL[i] = _editorSampleBufL[idx];
                        snap.ScopeR[i] = _editorSampleBufR[idx];
                    }

                    // Periodically trigger interval sounds in Editor preview
                    _editorIntervalTimer += dt;
                    if (_editorIntervalTimer > 3.2f && IsPlaying)
                    {
                        _editorIntervalTimer = 0f;
                        TriggerRandomEditorInterval();
                    }
                }
                else
                {
                    DecayTelemetry(ref snap, dt);
                }
            }
            Telemetry = snap;
        }

        private static void DecayTelemetry(ref AudioTelemetrySnapshot snap, float dt)
        {
            float k = Mathf.Exp(-dt * 8f);
            snap.RmsL *= k; snap.RmsR *= k;
            snap.PeakL *= k; snap.PeakR *= k;
            snap.LowBandEnergy *= k; snap.MidBandEnergy *= k;
            for (int i = 0; i < AudioTelemetrySnapshot.ScopePoints; i++)
            {
                snap.ScopeL[i] *= k;
                snap.ScopeR[i] *= k;
            }
        }

        private float ResolveActiveReverbWet()
        {
            var sc = Scene?.ResolveSelectedSoundscape();
            if (sc?.filters == null) return 0.35f;
            var rev = sc.filters.Find(f => f.filterType == "ReverbFilter" && f.active);
            return rev != null ? Mathf.Clamp01(rev.p3) : 0.32f;
        }

        // -------------------------------------------------------------------
        // Editor Multi-Track Audio Fallback (Live sound inside Unity Editor)
        // -------------------------------------------------------------------

        private IEnumerator SyncEditorAudioCoroutine()
        {
            foreach (var s in _editorLoopSources) s.Stop();
            var sc = Scene?.ResolveSelectedSoundscape();
            if (sc == null) yield break;

            int slot = 0;
            foreach (var trk in sc.sources)
            {
                if (!trk.active || trk.muted || trk.isInterval || slot >= _editorLoopSources.Count) continue;
                var set = GetSoundSet(trk.soundSetId);
                if (set == null || set.clips.Count == 0) continue;
                var spec = set.clips[0];
                yield return LoadEditorClipCoroutine(spec, clip =>
                {
                    if (clip == null || !IsPlaying) return;
                    var src = _editorLoopSources[slot++];
                    src.clip = clip;
                    src.volume = trk.volume * Scene.masterVolume * sc.volume;
                    src.pitch = Mathf.Clamp(trk.pitch, 0.35f, 2.0f);
                    src.loop = true;
                    src.Play();
                });
            }
        }

        private void UpdateEditorAudioLevels()
        {
            if (Scene == null) return;
            foreach (var s in _editorLoopSources)
            {
                if (s.isPlaying) s.volume = Scene.masterVolume * 0.75f;
            }
        }

        private void TriggerRandomEditorInterval()
        {
            var sc = Scene?.ResolveSelectedSoundscape();
            if (sc == null || _editorPreviewSource == null) return;
            var intervals = sc.sources.Where(t => t.active && !t.muted && t.isInterval).ToList();
            if (intervals.Count == 0) return;
            var trk = intervals[UnityEngine.Random.Range(0, intervals.Count)];
            var set = GetSoundSet(trk.soundSetId);
            if (set == null || set.clips.Count == 0) return;
            var spec = set.clips[UnityEngine.Random.Range(0, set.clips.Count)];
            StartCoroutine(LoadEditorClipCoroutine(spec, clip =>
            {
                if (clip == null || !IsPlaying) return;
                _editorPreviewSource.panStereo = UnityEngine.Random.Range(trk.panMin, trk.panMax);
                _editorPreviewSource.pitch = UnityEngine.Random.Range(Mathf.Max(0.4f, trk.pitchMin), Mathf.Min(2.0f, trk.pitchMax));
                _editorPreviewSource.PlayOneShot(clip, trk.volume * Scene.masterVolume);
            }));
        }

        private IEnumerator PlayEditorPreviewCoroutine(AudioClipSpec spec)
        {
            yield return LoadEditorClipCoroutine(spec, clip =>
            {
                if (clip != null && _editorPreviewSource != null)
                {
                    _editorPreviewSource.Stop();
                    _editorPreviewSource.panStereo = 0f;
                    _editorPreviewSource.pitch = 1f;
                    _editorPreviewSource.clip = clip;
                    _editorPreviewSource.volume = 0.85f;
                    _editorPreviewSource.Play();
                }
            });
        }

        private IEnumerator LoadEditorClipCoroutine(AudioClipSpec spec, Action<AudioClip> onLoaded)
        {
            if (spec == null || string.IsNullOrEmpty(spec.assetPath)) { onLoaded?.Invoke(null); yield break; }
            if (_editorClipCache.TryGetValue(spec.key, out var cached))
            {
                onLoaded?.Invoke(cached);
                yield break;
            }
            string fullPath = Path.Combine(Application.streamingAssetsPath, spec.assetPath);
            if (!File.Exists(fullPath)) { onLoaded?.Invoke(null); yield break; }
            string uri = "file://" + fullPath.Replace('\\', '/');
            using var req = UnityWebRequestMultimedia.GetAudioClip(uri, AudioType.OGGVORBIS);
            yield return req.SendWebRequest();
            if (req.result == UnityWebRequest.Result.Success)
            {
                var clip = DownloadHandlerAudioClip.GetContent(req);
                if (clip != null)
                {
                    _editorClipCache[spec.key] = clip;
                    onLoaded?.Invoke(clip);
                    yield break;
                }
            }
            onLoaded?.Invoke(null);
        }

        // -------------------------------------------------------------------
        // Built-In Presets (1:1 Parity with Original DissolveCrux)
        // -------------------------------------------------------------------

        private MixerSceneState BuildSceneFromSoundPackDefaults()
        {
            var scene = new MixerSceneState { masterVolume = 0.85f, multiLayerMixEnabled = true };
            if (SoundPack.defaultSoundscapes != null && SoundPack.defaultSoundscapes.Count > 0)
            {
                int idx = 0;
                foreach (var dsc in SoundPack.defaultSoundscapes)
                {
                    var sc = new SoundscapeState
                    {
                        id = $"def_sc_{idx++}",
                        name = !string.IsNullOrEmpty(dsc.nameZh) ? dsc.nameZh : dsc.name,
                        volume = 1f,
                    };
                    foreach (var s in dsc.sources)
                    {
                        string setId = s.soundSet?.name ?? s.name;
                        bool isInt = !string.Equals(s.type, "LoopingSource", StringComparison.OrdinalIgnoreCase);
                        sc.sources.Add(new SourceTrackState
                        {
                            id = $"def_trk_{idx}_{sc.sources.Count}",
                            soundSetId = setId,
                            name = setId,
                            isInterval = isInt,
                            volume = s.volume > 0f ? s.volume : 1f,
                            pitch = s.pitch > 0f ? s.pitch : 1f,
                            intervalMinSec = (s.interval != null && s.interval.Length >= 2) ? s.interval[0] : 4f,
                            intervalMaxSec = (s.interval != null && s.interval.Length >= 2) ? s.interval[1] : 6f,
                            panMin = (s.pan != null && s.pan.Length >= 2) ? s.pan[0] : -0.35f,
                            panMax = (s.pan != null && s.pan.Length >= 2) ? s.pan[1] : 0.35f,
                        });
                    }
                    foreach (var f in dsc.filters)
                    {
                        var fn = new FilterNodeState
                        {
                            id = $"def_flt_{idx}_{sc.filters.Count}",
                            filterType = f.type,
                            name = f.name,
                            active = true,
                        };
                        if (f.type == "ReverbFilter") { fn.p0 = f.time; fn.p1 = f.decay; fn.p2 = f.dry; fn.p3 = f.wet; }
                        else if (f.type == "LowpassFilter" || f.type == "HighpassFilter") { fn.p0 = f.cutoff; }
                        else if (f.type == "DelayFilter") { fn.p0 = f.leftDelay; fn.p1 = f.rightDelay; }
                        else if (f.type == "StereoWidthFilter") { fn.p0 = f.width; }
                        sc.filters.Add(fn);
                    }
                    sc.selectedSourceId = sc.sources.Count > 0 ? sc.sources[0].id : null;
                    sc.selectedFilterId = sc.filters.Count > 0 ? sc.filters[0].id : null;
                    scene.soundscapes.Add(sc);
                }
            }
            if (scene.soundscapes.Count == 0)
            {
                return BuildDeepPresetScene();
            }
            scene.selectedSoundscapeId = scene.soundscapes[0].id;
            return scene;
        }

        private MixerSceneState BuildGentlePresetScene()
        {
            var sc = new SoundscapeState { id = "gentle_sc0", name = "轻柔呼吸", volume = 1f };
            sc.sources.Add(new SourceTrackState { id = "g_br", soundSetId = "Breathing", name = "Breathing", isInterval = false, volume = 0.55f, pitch = 0.82f });
            sc.sources.Add(new SourceTrackState { id = "g_hb", soundSetId = "Heartbeat", name = "Heartbeat", isInterval = false, volume = 0.80f, pitch = 0.95f });
            sc.filters.Add(new FilterNodeState { id = "g_lp", filterType = "LowpassFilter", name = "Lowpass", p0 = 900f });
            sc.filters.Add(new FilterNodeState { id = "g_rv", filterType = "ReverbFilter", name = "Reverb", p0 = 0.8f, p1 = 1.2f, p2 = 1.0f, p3 = 0.35f });
            sc.selectedSourceId = sc.sources[0].id;
            sc.selectedFilterId = sc.filters[1].id;
            return new MixerSceneState { masterVolume = 0.85f, multiLayerMixEnabled = false, selectedSoundscapeId = sc.id, soundscapes = new List<SoundscapeState> { sc } };
        }

        private MixerSceneState BuildDeepPresetScene()
        {
            var sc = new SoundscapeState { id = "deep_sc0", name = "低频水声共鸣", volume = 1f };
            sc.sources.Add(new SourceTrackState { id = "d_rm", soundSetId = "Rumble", name = "Rumble", isInterval = false, volume = 0.85f, pitch = 0.78f });
            sc.sources.Add(new SourceTrackState { id = "d_bb", soundSetId = "Burbling", name = "Burbling", isInterval = false, volume = 0.75f, pitch = 0.62f });
            sc.sources.Add(new SourceTrackState { id = "d_gg", soundSetId = "Gurgles", name = "Gurgles", isInterval = true, volume = 0.70f, intervalMinSec = 3.5f, intervalMaxSec = 9.0f, pitchMin = 0.55f, pitchMax = 0.85f, panMin = -0.6f, panMax = 0.6f });
            sc.filters.Add(new FilterNodeState { id = "d_lp", filterType = "LowpassFilter", name = "Lowpass", p0 = 1200f });
            sc.filters.Add(new FilterNodeState { id = "d_dl", filterType = "DelayFilter", name = "Delay", p0 = 2f, p1 = 18f });
            sc.filters.Add(new FilterNodeState { id = "d_rv", filterType = "ReverbFilter", name = "Reverb", p0 = 1.1f, p1 = 1.1f, p2 = 1.0f, p3 = 0.42f });
            sc.selectedSourceId = sc.sources[0].id;
            sc.selectedFilterId = sc.filters[2].id;
            return new MixerSceneState { masterVolume = 0.85f, multiLayerMixEnabled = false, selectedSoundscapeId = sc.id, soundscapes = new List<SoundscapeState> { sc } };
        }
    }
}
