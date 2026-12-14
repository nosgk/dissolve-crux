using System;
using System.Runtime.InteropServices;
using UnityEngine;

namespace DissolveCrux.Audio
{
    /// <summary>
    /// Native P/Invoke + Android JNI bridge to libdissolve_dsp.so (C++20 AAudio 20-Filter ASMR Engine)
    /// and DissolvePlaybackService (Android lock-screen background playback ForegroundService).
    /// </summary>
    public static class DissolveNativeDsp
    {
        public const int TelemetryFloatCount = 6 + 64 * 2; // 134 floats

#if UNITY_ANDROID && !UNITY_EDITOR
        private const string LibName = "dissolve_dsp";

        [DllImport(LibName)] public static extern int dissolve_init_engine();
        [DllImport(LibName)] public static extern void dissolve_shutdown_engine();
        [DllImport(LibName)] public static extern int dissolve_start_playback();
        [DllImport(LibName)] public static extern void dissolve_pause_playback();
        [DllImport(LibName)] public static extern void dissolve_pause_hardware_stream();
        [DllImport(LibName)] public static extern int dissolve_is_playing();
        [DllImport(LibName)] public static extern int dissolve_has_clip(string key);
        [DllImport(LibName)] public static extern void dissolve_retain_clips(string pipeJoinedKeys);
        [DllImport(LibName)] public static extern void dissolve_set_master_volume(float volume);
        [DllImport(LibName)] public static extern void dissolve_set_channel_trim(float leftGain, float rightGain);
        [DllImport(LibName)] public static extern void dissolve_set_sleep_timer_gain(float gain);
        [DllImport(LibName)] public static extern void dissolve_set_random_algorithm(int mode);
        [DllImport(LibName)] public static extern void dissolve_set_native_pitch(int enabled);

        [DllImport(LibName)] public static extern void dissolve_begin_scene_update();
        [DllImport(LibName)] public static extern void dissolve_add_soundscape(string id, string name, float volume, int effectiveMuted);
        [DllImport(LibName)] public static extern void dissolve_add_interval_source(
            string soundscapeId, string nodeId, string soundSetId, string pipeClipKeys,
            float volume, float pitch, float intervalMinSec, float intervalMaxSec,
            float pitchMin, float pitchMax, float panMin, float panMax,
            int overlayEnabled, int overlayMin, int overlayMax, int active, int effectiveMuted);
        [DllImport(LibName)] public static extern void dissolve_add_looping_source(
            string soundscapeId, string nodeId, string soundSetId, string pipeClipKeys,
            float volume, float pitch, float intervalMinSec, float intervalMaxSec,
            float pitchMin, float pitchMax, float panMin, float panMax,
            int overlayEnabled, int overlayMin, int overlayMax, int active, int effectiveMuted);

        [DllImport(LibName)] public static extern void dissolve_add_biquad_filter(string soundscapeId, string filterId, int isHighpass, float cutoffHz, int active);
        [DllImport(LibName)] public static extern void dissolve_add_stereo_width_filter(string soundscapeId, string filterId, float width, int active);
        [DllImport(LibName)] public static extern void dissolve_add_delay_filter(string soundscapeId, string filterId, float leftDelayMs, float rightDelayMs, int active);
        [DllImport(LibName)] public static extern void dissolve_add_reverb_filter(string soundscapeId, string filterId, float timeSec, float decayRate, float dryMix, float wetMix, int active);
        [DllImport(LibName)] public static extern void dissolve_add_asmr_filter(string soundscapeId, string filterId, string filterType, float p0, float p1, float p2, float p3, int active);
        [DllImport(LibName)] public static extern void dissolve_commit_scene_update();

        [DllImport(LibName)] public static extern void dissolve_update_soundscape_mix(string id, float volume, int effectiveMuted);
        [DllImport(LibName)] public static extern void dissolve_update_interval_node(
            string id, float volume, float pitch, float intervalMinSec, float intervalMaxSec,
            float pitchMin, float pitchMax, float panMin, float panMax,
            int overlayEnabled, int overlayMin, int overlayMax, int active, int effectiveMuted);
        [DllImport(LibName)] public static extern void dissolve_update_looping_node(
            string id, float volume, float pitch, float intervalMinSec, float intervalMaxSec,
            float pitchMin, float pitchMax, float panMin, float panMax,
            int overlayEnabled, int overlayMin, int overlayMax, int active, int effectiveMuted);
        [DllImport(LibName)] public static extern void dissolve_nudge_interval_node(string id);

        [DllImport(LibName)] public static extern void dissolve_update_biquad_filter(string id, float cutoffHz, int active);
        [DllImport(LibName)] public static extern void dissolve_update_stereo_width_filter(string id, float width, int active);
        [DllImport(LibName)] public static extern void dissolve_update_delay_filter(string id, float leftMs, float rightMs, int active);
        [DllImport(LibName)] public static extern void dissolve_update_reverb_filter(string id, float timeSec, float decayRate, float dryMix, float wetMix, int active);
        [DllImport(LibName)] public static extern void dissolve_update_asmr_filter(string id, float p0, float p1, float p2, float p3, int active);

        [DllImport(LibName)] public static extern int dissolve_trigger_preview(string key, float gain);
        [DllImport(LibName)] public static extern void dissolve_stop_preview();
        [DllImport(LibName)] public static extern int dissolve_is_preview_active();
        [DllImport(LibName)] public static extern int dissolve_get_sample_rate();
        [DllImport(LibName)] public static extern int dissolve_get_active_voices();
        [DllImport(LibName)] public static extern int dissolve_get_xrun_count();
        [DllImport(LibName)] public static extern void dissolve_poll_telemetry(float[] outBuf, int len);

        public static bool IsNativeAndroid => true;

        public static void SyncAndroidForegroundService(bool playing, string presetTitle)
        {
            try
            {
                using var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var act = player.GetStatic<AndroidJavaObject>("currentActivity");
                using var svc = new AndroidJavaClass("com.dissolvecrux.unity.DissolvePlaybackService");
                svc.CallStatic("syncStateFromUnity", act, playing, presetTitle ?? "溶响 ASMR 3D");
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveNativeDsp] SyncForegroundService failed: {ex.Message}");
            }
        }

        public static void RequestAndroidNotificationPermission()
        {
            try
            {
                using var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var act = player.GetStatic<AndroidJavaObject>("currentActivity");
                using var helper = new AndroidJavaClass("com.dissolvecrux.unity.DissolveAndroidHelper");
                helper.CallStatic("requestNotificationPermissionIfNeeded", act);
            }
            catch (Exception) { }
        }

        public static bool DecodeAndRegisterAndroidClip(AudioClipSpec clip)
        {
            if (clip == null || string.IsNullOrEmpty(clip.key)) return false;
            if (dissolve_has_clip(clip.key) != 0) return true;
            try
            {
                using var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var act = player.GetStatic<AndroidJavaObject>("currentActivity");
                using var dec = new AndroidJavaClass("com.dissolvecrux.unity.DissolveAudioDecoder");
                if (clip.isExternalFile)
                    return dec.CallStatic<bool>("decodeAndRegisterFileOrUri", act, clip.key, clip.assetPath);
                return dec.CallStatic<bool>("decodeAndRegisterAsset", act, clip.key, clip.assetPath);
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[DissolveNativeDsp] Decode failed for {clip.key}: {ex.Message}");
                return false;
            }
        }

        public static long GetAndroidDecodeCacheBytes()
        {
            try
            {
                using var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var act = player.GetStatic<AndroidJavaObject>("currentActivity");
                using var dec = new AndroidJavaClass("com.dissolvecrux.unity.DissolveAudioDecoder");
                return dec.CallStatic<long>("getDiskCacheBytes", act);
            }
            catch (Exception) { return 0; }
        }

        public static long ClearAndroidDecodeCache()
        {
            try
            {
                using var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var act = player.GetStatic<AndroidJavaObject>("currentActivity");
                using var dec = new AndroidJavaClass("com.dissolvecrux.unity.DissolveAudioDecoder");
                return dec.CallStatic<long>("clearDiskCache", act);
            }
            catch (Exception) { return 0; }
        }
#else
        public static bool IsNativeAndroid => false;
        public static int dissolve_init_engine() => 1;
        public static void dissolve_shutdown_engine() { }
        public static int dissolve_start_playback() => 1;
        public static void dissolve_pause_playback() { }
        public static void dissolve_pause_hardware_stream() { }
        public static int dissolve_is_playing() => 0;
        public static int dissolve_has_clip(string key) => 0;
        public static void dissolve_retain_clips(string pipeJoinedKeys) { }
        public static void dissolve_set_master_volume(float volume) { }
        public static void dissolve_set_channel_trim(float leftGain, float rightGain) { }
        public static void dissolve_set_sleep_timer_gain(float gain) { }
        public static void dissolve_set_random_algorithm(int mode) { }
        public static void dissolve_set_native_pitch(int enabled) { }
        public static void dissolve_begin_scene_update() { }
        public static void dissolve_add_soundscape(string id, string name, float volume, int effectiveMuted) { }
        public static void dissolve_add_interval_source(string a, string b, string c, string d, float e, float f, float g, float h, float i, float j, float k, float l, int m, int n, int o, int p, int q) { }
        public static void dissolve_add_looping_source(string a, string b, string c, string d, float e, float f, float g, float h, float i, float j, float k, float l, int m, int n, int o, int p, int q) { }
        public static void dissolve_add_biquad_filter(string a, string b, int c, float d, int e) { }
        public static void dissolve_add_stereo_width_filter(string a, string b, float c, int d) { }
        public static void dissolve_add_delay_filter(string a, string b, float c, float d, int e) { }
        public static void dissolve_add_reverb_filter(string a, string b, float c, float d, float e, float f, int g) { }
        public static void dissolve_add_asmr_filter(string a, string b, string c, float d, float e, float f, float g, int h) { }
        public static void dissolve_commit_scene_update() { }
        public static void dissolve_update_soundscape_mix(string id, float volume, int effectiveMuted) { }
        public static void dissolve_update_interval_node(string a, float b, float c, float d, float e, float f, float g, float h, float i, int j, int k, int l, int m, int n) { }
        public static void dissolve_update_looping_node(string a, float b, float c, float d, float e, float f, float g, float h, float i, int j, int k, int l, int m, int n) { }
        public static void dissolve_nudge_interval_node(string id) { }
        public static void dissolve_update_biquad_filter(string id, float cutoffHz, int active) { }
        public static void dissolve_update_stereo_width_filter(string id, float width, int active) { }
        public static void dissolve_update_delay_filter(string id, float leftMs, float rightMs, int active) { }
        public static void dissolve_update_reverb_filter(string id, float timeSec, float decayRate, float dryMix, float wetMix, int active) { }
        public static void dissolve_update_asmr_filter(string id, float p0, float p1, float p2, float p3, int active) { }
        public static int dissolve_trigger_preview(string key, float gain) => 0;
        public static void dissolve_stop_preview() { }
        public static int dissolve_is_preview_active() => 0;
        public static int dissolve_get_sample_rate() => 48000;
        public static int dissolve_get_active_voices() => 0;
        public static int dissolve_get_xrun_count() => 0;
        public static void dissolve_poll_telemetry(float[] outBuf, int len) { }
        public static void SyncAndroidForegroundService(bool playing, string presetTitle) { }
        public static void RequestAndroidNotificationPermission() { }
        public static bool DecodeAndRegisterAndroidClip(AudioClipSpec clip) => true;
        public static long GetAndroidDecodeCacheBytes() => 0;
        public static long ClearAndroidDecodeCache() => 0;
#endif
    }
}
