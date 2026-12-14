using System;
using System.IO;
using System.Text;
using UnityEngine;

namespace DissolveCrux.Core
{
    /// <summary>
    /// Synchronous, cross-platform StreamingAssets text/bytes reader that works cleanly
    /// in Unity Editor, Desktop, and directly inside Android APK zip assets via AssetManager.
    /// </summary>
    public static class StreamingAssetsHelper
    {
        public static string ReadAllText(string relativePath)
        {
            var normalized = relativePath.Replace('\\', '/').TrimStart('/');
#if UNITY_ANDROID && !UNITY_EDITOR
            try
            {
                using var unityPlayer = new AndroidJavaClass("com.unity3d.player.UnityPlayer");
                using var activity = unityPlayer.GetStatic<AndroidJavaObject>("currentActivity");
                using var assets = activity.Call<AndroidJavaObject>("getAssets");
                using var stream = assets.Call<AndroidJavaObject>("open", normalized);
                using var reader = new AndroidJavaObject("java.io.InputStreamReader", stream, "UTF-8");
                using var buffered = new AndroidJavaObject("java.io.BufferedReader", reader);
                var sb = new StringBuilder(16384);
                while (true)
                {
                    string line = buffered.Call<string>("readLine");
                    if (line == null) break;
                    sb.AppendLine(line);
                }
                return sb.ToString();
            }
            catch (Exception ex)
            {
                Debug.LogError($"[StreamingAssetsHelper] Android read failed for {normalized}: {ex.Message}");
                return string.Empty;
            }
#else
            var fullPath = Path.Combine(Application.streamingAssetsPath, normalized);
            return File.Exists(fullPath) ? File.ReadAllText(fullPath, Encoding.UTF8) : string.Empty;
#endif
        }
    }
}
