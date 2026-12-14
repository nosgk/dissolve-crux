#if UNITY_EDITOR
using UnityEditor;
using UnityEngine;

namespace DissolveCrux.EditorTools
{
    /// <summary>
    /// Guarantees deterministic Unity 6 import settings for all Blender 5.2 Upper-GI FBX models
    /// (BakeAxisConversion, MikkTSpace tangents, BlendShapes, Armature) and linear/normal maps.
    /// </summary>
    public sealed class GastricAssetImportProcessor : AssetPostprocessor
    {
        private void OnPreprocessModel()
        {
            if (!assetPath.Replace('\\', '/').StartsWith("Assets/Art/Gastric/Models/"))
                return;

            var importer = (ModelImporter)assetImporter;
            importer.globalScale = 1.0f;
            importer.useFileUnits = true;
            importer.bakeAxisConversion = true;
            importer.importBlendShapes = true;
            importer.importBlendShapeNormals = ModelImporterNormals.Calculate;
            importer.importNormals = ModelImporterNormals.Import;
            importer.importTangents = ModelImporterTangents.CalculateMikk;
            importer.importAnimation = false;
            importer.importCameras = false;
            importer.importLights = false;
            importer.isReadable = true;
            importer.meshCompression = ModelImporterMeshCompression.Off;

            if (assetPath.Contains("SK_UpperGI_Lumen"))
            {
                importer.animationType = ModelImporterAnimationType.Generic;
                importer.optimizeMeshPolygons = false;
                importer.optimizeMeshVertices = false;
            }
            else
            {
                importer.animationType = ModelImporterAnimationType.None;
            }
        }

        private void OnPreprocessTexture()
        {
            var normalized = assetPath.Replace('\\', '/');
            if (!normalized.StartsWith("Assets/Art/Gastric/Textures/"))
                return;

            var importer = (TextureImporter)assetImporter;
            importer.mipmapEnabled = true;
            importer.filterMode = FilterMode.Trilinear;
            importer.anisoLevel = 4;

            if (normalized.EndsWith("_Normal.png"))
            {
                importer.textureType = TextureImporterType.NormalMap;
                importer.sRGBTexture = false;
                importer.maxTextureSize = normalized.Contains("Master") ? 2048 : 1024;
                importer.wrapMode = normalized.Contains("Master") ? TextureWrapMode.Clamp : TextureWrapMode.Repeat;
            }
            else if (normalized.Contains("AO_Curv_Thick") || normalized.Contains("Capillary") || normalized.Contains("_Height.png") || normalized.Contains("_Roughness.png"))
            {
                importer.textureType = TextureImporterType.Default;
                importer.sRGBTexture = false; // Linear data map!
                importer.maxTextureSize = normalized.Contains("Master") ? 2048 : 1024;
                importer.wrapMode = normalized.Contains("Master") ? TextureWrapMode.Clamp : TextureWrapMode.Repeat;
            }
            else if (normalized.Contains("_Albedo.png"))
            {
                importer.textureType = TextureImporterType.Default;
                importer.sRGBTexture = true; // Clinical sRGB albedo (+ linear height in alpha!)
                importer.alphaIsTransparency = false;
                importer.maxTextureSize = 1024;
                importer.wrapMode = TextureWrapMode.Repeat;
            }
            else if (normalized.Contains("Foam"))
            {
                importer.textureType = TextureImporterType.Default;
                importer.sRGBTexture = true;
                importer.alphaIsTransparency = true;
                importer.maxTextureSize = 512;
                importer.wrapMode = TextureWrapMode.Repeat;
            }
        }
    }
}
#endif
