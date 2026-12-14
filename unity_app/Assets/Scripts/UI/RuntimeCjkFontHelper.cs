using UnityEngine;
using UnityEngine.TextCore.Text;
using UnityEngine.UIElements;

namespace DissolveCrux.UI
{
    /// <summary>
    /// Dynamically creates a TextCore FontAsset from the host OS CJK font (NotoSansCJK on Android,
    /// Microsoft YaHei / SimHei on Windows) so Chinese & English UI Toolkit text renders razor-sharp
    /// with zero missing-glyph boxes and zero multi-megabyte baked atlas bloat!
    /// </summary>
    public static class RuntimeCjkFontHelper
    {
        private static FontAsset _cachedFontAsset;

        public static void ApplyCjkFont(VisualElement root)
        {
            if (root == null) return;
            var fa = GetOrCreateCjkFontAsset();
            if (fa != null)
            {
                root.style.unityFontDefinition = FontDefinition.FromSDFFont(fa);
            }
        }

        public static FontAsset GetOrCreateCjkFontAsset()
        {
            if (_cachedFontAsset != null) return _cachedFontAsset;

            string[] candidates =
            {
                "Noto Sans CJK SC",
                "Noto Sans SC",
                "PingFang SC",
                "Microsoft YaHei UI",
                "Microsoft YaHei",
                "SimHei",
                "Droid Sans Fallback",
                "Roboto",
                "Arial",
            };

            try
            {
                Font osFont = Font.CreateDynamicFontFromOSFont(candidates, 32);
                if (osFont != null)
                {
                    _cachedFontAsset = FontAsset.CreateFontAsset(osFont);
                    if (_cachedFontAsset != null)
                    {
                        _cachedFontAsset.atlasPopulationMode = AtlasPopulationMode.Dynamic;
                        return _cachedFontAsset;
                    }
                }
            }
            catch (System.Exception ex)
            {
                Debug.LogWarning($"[RuntimeCjkFontHelper] OS CJK FontAsset fallback: {ex.Message}");
            }
            return null;
        }
    }
}
