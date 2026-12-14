#if UNITY_EDITOR
using System;
using System.IO;
using System.Linq;
using DissolveCrux.Audio;
using DissolveCrux.Gastric3D;
using DissolveCrux.UI;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.Rendering;
using UnityEngine.Rendering.Universal;
using UnityEngine.UIElements;

namespace DissolveCrux.EditorTools
{
    /// <summary>
    /// Complete automated Unity 6 project assembler, 8-station live URP QA renderer, and
    /// Android ARM64 APK build entrypoint (usable from Editor Menu OR headless -executeMethod!).
    /// </summary>
    public static class DissolveProjectSetup
    {
        private const string MainScenePath = "Assets/Scenes/DissolveMain.unity";
        private const string MaterialsDir = "Assets/Art/Gastric/Materials";
        private const string PanelSettingsPath = "Assets/UI/DissolvePanelSettings.asset";

        [MenuItem("DissolveCrux/1. Setup Complete Scene & Android PlayerSettings")]
        public static void SetupCompleteProject()
        {
            AssetDatabase.Refresh(ImportAssetOptions.ForceSynchronousImport);

            // Force clean re-import of our Blender models & textures via GastricAssetImportProcessor
            string[] forcePaths =
            {
                "Assets/Art/Gastric/Models/SK_UpperGI_Lumen.fbx",
                "Assets/Art/Gastric/Models/SM_Endoscope_JTurn_Shaft.fbx",
                "Assets/Art/Gastric/Models/SM_Gastric_FluidLake.fbx",
                "Assets/Art/Gastric/Models/SM_Bolus_Solid.fbx",
                "Assets/Art/Gastric/Models/SM_Bolus_Rice.fbx",
                "Assets/Art/Gastric/Models/SM_Bolus_Chyme.fbx",
                "Assets/Art/Gastric/Models/SM_Bolus_Droplet.fbx",
                "Assets/Art/Gastric/Textures/T_GI_Master_Normal.png",
                "Assets/Art/Gastric/Textures/T_GI_Master_AO_Curv_Thick.png",
                "Assets/Art/Gastric/Textures/T_Mucosa_Detail_Normal.png",
                "Assets/Art/Gastric/Textures/T_Mucosa_Capillary.png",
                "Assets/Art/Gastric/Textures/T_Mucosa_Foam.png",
                "Assets/Art/Gastric/Textures/T_V1_Mucosa_Albedo.png",
                "Assets/Art/Gastric/Textures/T_V1_Mucosa_Normal.png",
                "Assets/Art/Gastric/Textures/T_V1_Mucosa_Height.png",
                "Assets/Art/Gastric/Textures/T_V1_Mucosa_Roughness.png",
                "Assets/Art/Gastric/Textures/T_V1_Antrum_Albedo.png",
                "Assets/Art/Gastric/Textures/T_V1_Duodenum_Albedo.png",
                "Assets/Art/Gastric/Textures/T_V1_Esophagus_Albedo.png",
            };
            foreach (var p in forcePaths)
            {
                if (File.Exists(Path.Combine(Application.dataPath, "..", p)))
                    AssetDatabase.ImportAsset(p, ImportAssetOptions.ForceUpdate);
            }

            ConfigureAndroidPlayerSettings();

            // Enforce Android ARM64 native plugin compatibility for libdissolve_dsp.so
            var dspImporter = AssetImporter.GetAtPath("Assets/Plugins/Android/libs/arm64-v8a/libdissolve_dsp.so") as PluginImporter;
            if (dspImporter != null)
            {
                dspImporter.SetCompatibleWithAnyPlatform(false);
                dspImporter.SetCompatibleWithEditor(false);
                dspImporter.SetCompatibleWithPlatform(BuildTarget.Android, true);
                dspImporter.SetPlatformData(BuildTarget.Android, "CPU", "ARM64");
                dspImporter.SaveAndReimport();
            }

            // 1) Create / update all 5 custom URP Gastric Materials
            EnsureFolder(MaterialsDir);
            var mMucosa = CreateOrUpdateMaterial($"{MaterialsDir}/M_UpperGI_Mucosa.mat", "DissolveCrux/GastricMucosaURP");
            mMucosa.SetTexture("_MasterNormalMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_GI_Master_Normal.png"));
            mMucosa.SetTexture("_MasterAOThickMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_GI_Master_AO_Curv_Thick.png"));
            mMucosa.SetTexture("_DetailNormalMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_Mucosa_Detail_Normal.png"));
            mMucosa.SetTexture("_CapillaryMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_Mucosa_Capillary.png"));
            mMucosa.SetTexture("_FoamMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_Mucosa_Foam.png"));
            mMucosa.SetTexture("_MucosaAlbedoMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Mucosa_Albedo.png"));
            mMucosa.SetTexture("_MucosaNormalMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Mucosa_Normal.png"));
            mMucosa.SetTexture("_MucosaHeightMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Mucosa_Height.png"));
            mMucosa.SetTexture("_MucosaRoughnessMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Mucosa_Roughness.png"));
            mMucosa.SetTexture("_AntrumAlbedoMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Antrum_Albedo.png"));
            mMucosa.SetTexture("_DuodenumAlbedoMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Duodenum_Albedo.png"));
            mMucosa.SetTexture("_EsophagusAlbedoMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_V1_Esophagus_Albedo.png"));
            // Reset serialized color properties to calibrated shader defaults on re-setup
            mMucosa.SetColor("_BodyBaseColor", new Color(0.96f, 0.93f, 0.94f, 1f));
            mMucosa.SetColor("_AntrumBaseColor", new Color(0.98f, 0.95f, 0.95f, 1f));
            mMucosa.SetColor("_DuodenumBaseColor", new Color(0.99f, 0.97f, 0.97f, 1f));
            mMucosa.SetColor("_EsophagusBaseColor", new Color(0.99f, 0.98f, 0.98f, 1f));
            mMucosa.SetColor("_ValleyTint", new Color(0.50f, 0.36f, 0.40f, 1f));
            mMucosa.SetColor("_SssTint", new Color(0.86f, 0.58f, 0.56f, 1f));
            mMucosa.SetColor("_DeepCavityColor", new Color(0.015f, 0.008f, 0.010f, 1f));
            mMucosa.SetFloat("_NormalStrength", 0.0f);
            mMucosa.SetFloat("_RugaeNormalStrength", 0.88f);
            mMucosa.SetFloat("_DetailNormalStrength", 0.22f);
            mMucosa.SetFloat("_LedPrimaryPower", 1.46f);
            mMucosa.SetFloat("_LedSecondaryPower", 0.55f);
            mMucosa.SetFloat("_Wetness", 0.94f);
            EditorUtility.SetDirty(mMucosa);

            var mFluid = CreateOrUpdateMaterial($"{MaterialsDir}/M_Gastric_FluidLake.mat", "DissolveCrux/GastricFluidLakeURP");
            mFluid.SetTexture("_FoamMap", AssetDatabase.LoadAssetAtPath<Texture2D>("Assets/Art/Gastric/Textures/T_Mucosa_Foam.png"));
            EditorUtility.SetDirty(mFluid);

            var mBolus = CreateOrUpdateMaterial($"{MaterialsDir}/M_Gastric_Bolus.mat", "DissolveCrux/GastricBolusURP");
            mBolus.enableInstancing = true;
            EditorUtility.SetDirty(mBolus);

            var mShaft = CreateOrUpdateMaterial($"{MaterialsDir}/M_Endoscope_Shaft.mat", "DissolveCrux/EndoscopeShaftURP");
            EditorUtility.SetDirty(mShaft);

            var mLens = CreateOrUpdateMaterial($"{MaterialsDir}/M_Endoscope_LensPost.mat", "DissolveCrux/EndoscopeLensPostURP");
            EditorUtility.SetDirty(mLens);

            // 2) Create PanelSettings for UI Toolkit (ScaleWithScreenSize 1440x900 balanced for Tablet & Phone)
            EnsureFolder("Assets/UI");
            var panelSettings = AssetDatabase.LoadAssetAtPath<PanelSettings>(PanelSettingsPath);
            if (panelSettings == null)
            {
                panelSettings = ScriptableObject.CreateInstance<PanelSettings>();
                AssetDatabase.CreateAsset(panelSettings, PanelSettingsPath);
            }
            panelSettings.scaleMode = PanelScaleMode.ScaleWithScreenSize;
            panelSettings.referenceResolution = new Vector2Int(1440, 900);
            panelSettings.screenMatchMode = PanelScreenMatchMode.MatchWidthOrHeight;
            panelSettings.match = 0.5f;
            panelSettings.sortingOrder = 10;
            AssetDatabase.ImportAsset("Assets/UI/DissolveStudio.uss", ImportAssetOptions.ForceUpdate);
            AssetDatabase.ImportAsset("Assets/UI/DissolveTheme.tss", ImportAssetOptions.ForceUpdate);
            var theme = AssetDatabase.LoadAssetAtPath<ThemeStyleSheet>("Assets/UI/DissolveTheme.tss");
            if (theme != null) panelSettings.themeStyleSheet = theme;
            EditorUtility.SetDirty(panelSettings);

            // 3) Build clean DissolveMain.unity scene
            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);

            // Main UI / Backdrop Camera (clears screen cleanly behind UI Toolkit, renders nothing 3D)
            var uiCamGo = new GameObject("UICamera");
            uiCamGo.tag = "MainCamera";
            var uiCam = uiCamGo.AddComponent<Camera>();
            uiCam.clearFlags = CameraClearFlags.SolidColor;
            uiCam.backgroundColor = new Color(0.04f, 0.05f, 0.07f, 1f);
            uiCam.cullingMask = 0;
            uiCam.depth = 0;
            uiCamGo.AddComponent<AudioListener>();
            uiCamGo.AddComponent<UniversalAdditionalCameraData>();

            // Gastric 3D Rig Root
            var gastricRoot = new GameObject("Gastric3D_Rig");
            var director = gastricRoot.AddComponent<GastricEndoscopyDirector>();

            // Dedicated 1:1 HDR Endoscope Camera (renders exclusively into RenderTexture -> Clinical Post-FX!)
            var endoCamGo = new GameObject("EndoscopeCamera");
            endoCamGo.transform.SetParent(gastricRoot.transform, false);
            var endoCam = endoCamGo.AddComponent<Camera>();
            endoCam.clearFlags = CameraClearFlags.SolidColor;
            endoCam.backgroundColor = new Color(0.018f, 0.009f, 0.012f, 1f);
            endoCam.fieldOfView = 98f;
            endoCam.nearClipPlane = 0.025f;
            endoCam.farClipPlane = 16.0f;
            endoCam.depth = -10;
            endoCam.allowHDR = true;
            var endoUacd = endoCamGo.AddComponent<UniversalAdditionalCameraData>();
            endoUacd.requiresDepthTexture = true;
            endoUacd.requiresColorTexture = true;
            endoUacd.renderPostProcessing = false;

            // Instantiate SK_UpperGI_Lumen
            var lumenPrefab = AssetDatabase.LoadAssetAtPath<GameObject>("Assets/Art/Gastric/Models/SK_UpperGI_Lumen.fbx");
            if (lumenPrefab == null) throw new Exception("SK_UpperGI_Lumen.fbx missing!");
            var lumenInst = (GameObject)PrefabUtility.InstantiatePrefab(lumenPrefab);
            lumenInst.name = "SK_UpperGI_Lumen";
            lumenInst.transform.SetParent(gastricRoot.transform, false);
            var smr = lumenInst.GetComponentInChildren<SkinnedMeshRenderer>();
            if (smr != null)
            {
                smr.sharedMaterial = mMucosa;
                smr.updateWhenOffscreen = true;
                smr.shadowCastingMode = ShadowCastingMode.Off;
                smr.receiveShadows = false;
            }

            // Instantiate SM_Endoscope_JTurn_Shaft
            var shaftPrefab = AssetDatabase.LoadAssetAtPath<GameObject>("Assets/Art/Gastric/Models/SM_Endoscope_JTurn_Shaft.fbx");
            GameObject shaftInst = null;
            if (shaftPrefab != null)
            {
                shaftInst = (GameObject)PrefabUtility.InstantiatePrefab(shaftPrefab);
                shaftInst.name = "SM_Endoscope_JTurn_Shaft";
                shaftInst.transform.SetParent(gastricRoot.transform, false);
                foreach (var mr in shaftInst.GetComponentsInChildren<MeshRenderer>())
                    mr.sharedMaterial = mShaft;
            }

            // Instantiate SM_Gastric_FluidLake
            var fluidPrefab = AssetDatabase.LoadAssetAtPath<GameObject>("Assets/Art/Gastric/Models/SM_Gastric_FluidLake.fbx");
            GameObject fluidInst = null;
            if (fluidPrefab != null)
            {
                fluidInst = (GameObject)PrefabUtility.InstantiatePrefab(fluidPrefab);
                fluidInst.name = "SM_Gastric_FluidLake";
                fluidInst.transform.SetParent(gastricRoot.transform, false);
                foreach (var mr in fluidInst.GetComponentsInChildren<MeshRenderer>())
                    mr.sharedMaterial = mFluid;
            }

            // Wire Director fields
            director.lumenRenderer = smr;
            director.lumenRoot = lumenInst.transform;
            director.endoscopeShaftObject = shaftInst;
            director.fluidLakeTransform = fluidInst != null ? fluidInst.transform : null;
            director.endoscopeCamera = endoCam;
            director.mucosaMaterial = mMucosa;
            director.fluidMaterial = mFluid;
            director.bolusMaterial = mBolus;
            director.shaftMaterial = mShaft;
            director.lensPostMaterial = mLens;
            director.meshBolusSolid = LoadFirstMesh("Assets/Art/Gastric/Models/SM_Bolus_Solid.fbx");
            director.meshBolusRice = LoadFirstMesh("Assets/Art/Gastric/Models/SM_Bolus_Rice.fbx");
            director.meshBolusChyme = LoadFirstMesh("Assets/Art/Gastric/Models/SM_Bolus_Chyme.fbx");
            director.meshBolusDroplet = LoadFirstMesh("Assets/Art/Gastric/Models/SM_Bolus_Droplet.fbx");

            // DissolveStudioController + UI Toolkit UIDocument
            var appGo = new GameObject("DissolveStudioApp");
            var studioCtrl = appGo.AddComponent<DissolveStudioController>();
            studioCtrl.endoscopyDirector = director;

            var uiDoc = appGo.AddComponent<UIDocument>();
            uiDoc.panelSettings = panelSettings;
            var uiCtrl = appGo.AddComponent<DissolveStudioUI>();
            uiCtrl.studio = studioCtrl;
            uiCtrl.endoscopy = director;
            uiCtrl.studioStyleSheet = AssetDatabase.LoadAssetAtPath<StyleSheet>("Assets/UI/DissolveStudio.uss");

            // Save Scene & Register in EditorBuildSettings
            EnsureFolder("Assets/Scenes");
            EditorSceneManager.SaveScene(scene, MainScenePath);
            EditorBuildSettings.scenes = new[] { new EditorBuildSettingsScene(MainScenePath, true) };

            AssetDatabase.SaveAssets();
            Debug.Log("[DissolveProjectSetup] Complete Unity 6 scene, materials, and Android ARM64 config saved!");
        }

        [MenuItem("DissolveCrux/2. Capture 8-Station Unity URP Render QA")]
        public static void CaptureUnityUrpQaSheet()
        {
            EditorSceneManager.OpenScene(MainScenePath, OpenSceneMode.Single);
            var director = UnityEngine.Object.FindAnyObjectByType<GastricEndoscopyDirector>();
            if (director == null)
            {
                SetupCompleteProject();
                director = UnityEngine.Object.FindAnyObjectByType<GastricEndoscopyDirector>();
            }

            // Initialize contract & render targets in Edit Mode to render exact live URP output!
            var contract = GastricAnatomyContract.LoadFromStreamingAssets();
            var sim = new GastricDigestionSimulation(contract);
            var snap = sim.Step(0.016f, 0.25f, 0.20f, 1f, false, GastricStation.Body);

            int res = 512;
            var hdrRT = new RenderTexture(res, res, 24, RenderTextureFormat.DefaultHDR);
            var bloomA = new RenderTexture(res / 4, res / 4, 0, RenderTextureFormat.DefaultHDR);
            var bloomB = new RenderTexture(res / 4, res / 4, 0, RenderTextureFormat.DefaultHDR);
            var finalRT = new RenderTexture(res, res, 0, RenderTextureFormat.ARGB32, RenderTextureReadWrite.sRGB);

            var cam = director.endoscopeCamera;
            cam.targetTexture = hdrRT;
            cam.aspect = 1f;
            cam.fieldOfView = 98f;

            var shots = new (string name, GastricStation st, GastricDuodenumView dv, float pylAp, bool withFluid)[]
            {
                ("01_Cardia",       GastricStation.Cardia,   GastricDuodenumView.D2Kerckring, 0.70f, true),
                ("02_Fundus_JTurn", GastricStation.Fundus,   GastricDuodenumView.D2Kerckring, 0.70f, true),
                ("03_Body_Fluid",   GastricStation.Body,     GastricDuodenumView.D2Kerckring, 0.70f, true),
                ("04_Angulus_Arch", GastricStation.Angulus,  GastricDuodenumView.D2Kerckring, 0.15f, true),
                ("05_Antrum",       GastricStation.Antrum,   GastricDuodenumView.D2Kerckring, 0.80f, true),
                ("06_Pylorus_Open", GastricStation.Pylorus,  GastricDuodenumView.D2Kerckring, 0.92f, true),
                ("07_Pylorus_Shut", GastricStation.Pylorus,  GastricDuodenumView.D2Kerckring, 0.00f, true),
                ("08_Duodenum_D2",  GastricStation.Duodenum, GastricDuodenumView.D2Kerckring, 0.85f, false),
            };

            string outDir = Path.GetFullPath(Path.Combine(Application.dataPath, "..", "Builds", "UnityUrpQA"));
            Directory.CreateDirectory(outDir);
            var sheet = new Texture2D(res * 4, res * 2, TextureFormat.RGB24, false);

            for (int i = 0; i < shots.Length; i++)
            {
                var sh = shots[i];
                var pose = contract.GetStationPose(sh.st, GastricBodyZone.Mid, GastricBodyWall.Panoramic, sh.dv);
                Vector3 fwd = (pose.Target - pose.Eye).normalized;
                cam.transform.SetPositionAndRotation(pose.Eye, Quaternion.LookRotation(fwd, Vector3.up));

                if (director.endoscopeShaftObject != null)
                    director.endoscopeShaftObject.SetActive(pose.ScopeVisible);

                if (director.fluidLakeTransform != null)
                {
                    director.fluidLakeTransform.gameObject.SetActive(sh.withFluid);
                    var fp = director.fluidLakeTransform.position;
                    fp.y = contract.FluidFastingY + 0.16f; // generous crystal-clear foamy pool in Body & Angulus!
                    director.fluidLakeTransform.position = fp;
                }

                if (director.lumenRenderer != null && director.lumenRenderer.sharedMesh != null)
                {
                    int pylIdx = director.lumenRenderer.sharedMesh.GetBlendShapeIndex("SK_Pylorus_Closed_Stellate");
                    if (pylIdx >= 0) director.lumenRenderer.SetBlendShapeWeight(pylIdx, (1f - sh.pylAp) * 100f);
                }

                var ct = cam.transform;
                Shader.SetGlobalVector("_GastricCamPos", new Vector4(ct.position.x, ct.position.y, ct.position.z, 2.5f));
                Shader.SetGlobalVector("_GastricCamRight", new Vector4(ct.right.x, ct.right.y, ct.right.z, 0.35f));
                Shader.SetGlobalVector("_GastricCamUp", new Vector4(ct.up.x, ct.up.y, ct.up.z, sh.pylAp));
                Shader.SetGlobalVector("_GastricCamForward", new Vector4(ct.forward.x, ct.forward.y, ct.forward.z, 0.25f));
                Shader.SetGlobalVector("_GastricFluidInfo", new Vector4(contract.FluidFastingY + 0.16f, 0.36f, 0.08f, 0.12f));
                Shader.SetGlobalVector("_GastricFluidTint", new Vector4(0.84f, 0.87f, 0.90f, 0.78f));
                Shader.SetGlobalVector("_GastricFluidFlow", new Vector4(0.08f, -0.05f, 0.10f, 0.15f));
                Shader.SetGlobalVector("_GastricWaveParams", new Vector4(1.2f, 0.35f, 0.45f, 0.25f));

                cam.Render();

                // Run exact 3-pass clinical lens post-processing!
                var mat = director.lensPostMaterial;
                Graphics.Blit(hdrRT, bloomA, mat, 0);
                float tx = 1f / bloomA.width;
                float ty = 1f / bloomA.height;
                mat.SetVector("_BlurDir", new Vector4(tx, 0f, 0f, 0f));
                Graphics.Blit(bloomA, bloomB, mat, 1);
                mat.SetVector("_BlurDir", new Vector4(0f, ty, 0f, 0f));
                Graphics.Blit(bloomB, bloomA, mat, 1);
                mat.SetTexture("_BloomTex", bloomA);
                mat.SetVector("_LensParams", new Vector4(2.5f, 0.32f, 0f, 0f));
                Graphics.Blit(hdrRT, finalRT, mat, 2);

                RenderTexture.active = finalRT;
                var tile = new Texture2D(res, res, TextureFormat.RGB24, false);
                tile.ReadPixels(new Rect(0, 0, res, res), 0, 0);
                tile.Apply();
                RenderTexture.active = null;

                File.WriteAllBytes(Path.Combine(outDir, $"{sh.name}.png"), tile.EncodeToPNG());
                int col = i % 4;
                int row = (i < 4) ? 1 : 0; // Top row = 0..3, bottom row = 4..7
                sheet.SetPixels(col * res, row * res, res, res, tile.GetPixels());
                UnityEngine.Object.DestroyImmediate(tile);
            }

            sheet.Apply();
            string sheetPath = Path.Combine(outDir, "Unity_URP_8Stations_QA.png");
            File.WriteAllBytes(sheetPath, sheet.EncodeToPNG());
            UnityEngine.Object.DestroyImmediate(sheet);

            cam.targetTexture = null;
            hdrRT.Release(); bloomA.Release(); bloomB.Release(); finalRT.Release();
            Debug.Log($"[DissolveProjectSetup] Unity URP 8-Station QA Sheet saved to: {sheetPath}");
        }

        public static void DiagnoseSceneCoords()
        {
            EditorSceneManager.OpenScene(MainScenePath, OpenSceneMode.Single);
            var director = UnityEngine.Object.FindAnyObjectByType<GastricEndoscopyDirector>();
            var smr = director.lumenRenderer;
            var mesh = new Mesh();
            smr.BakeMesh(mesh);
            Vector3 minV = Vector3.positiveInfinity, maxV = Vector3.negativeInfinity;
            var verts = mesh.vertices;
            var l2w = smr.transform.localToWorldMatrix;
            for (int i = 0; i < verts.Length; i++)
            {
                var wp = l2w.MultiplyPoint3x4(verts[i]);
                minV = Vector3.Min(minV, wp);
                maxV = Vector3.Max(maxV, wp);
            }
            Debug.Log($"[DIAG] Lumen Transform pos={smr.transform.position} rot={smr.transform.eulerAngles} scale={smr.transform.lossyScale}");
            Debug.Log($"[DIAG] Lumen Parent pos={director.lumenRoot.position} rot={director.lumenRoot.eulerAngles} scale={director.lumenRoot.lossyScale}");
            Debug.Log($"[DIAG] Lumen WorldBounds min={minV:F3} max={maxV:F3}");
            foreach (var b in smr.bones)
            {
                if (b != null) Debug.Log($"[DIAG] Bone {b.name}: worldPos={b.position:F3}");
            }
            if (director.endoscopeShaftObject != null)
            {
                var r = director.endoscopeShaftObject.GetComponentInChildren<MeshRenderer>();
                if (r != null) Debug.Log($"[DIAG] Shaft WorldBounds min={r.bounds.min:F3} max={r.bounds.max:F3}");
            }
            if (director.fluidLakeTransform != null)
            {
                var r = director.fluidLakeTransform.GetComponentInChildren<MeshRenderer>();
                if (r != null) Debug.Log($"[DIAG] Fluid WorldBounds min={r.bounds.min:F3} max={r.bounds.max:F3}");
            }
            UnityEngine.Object.DestroyImmediate(mesh);
        }

        public static void SetupAndCaptureQa()
        {
            SetupCompleteProject();
            CaptureUnityUrpQaSheet();
        }

        [MenuItem("DissolveCrux/3. Build Android ARM64 APK")]
        public static void BuildAndroidArm64Apk()
        {
            SetupCompleteProject();

            string buildDir = Path.GetFullPath(Path.Combine(Application.dataPath, "..", "Builds", "Android"));
            Directory.CreateDirectory(buildDir);
            string apkPath = Path.Combine(buildDir, "DissolveCrux_Unity6_ARM64.apk");

            EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);
            EditorUserBuildSettings.exportAsGoogleAndroidProject = false;
            EditorUserBuildSettings.buildAppBundle = false;

            var opts = new BuildPlayerOptions
            {
                scenes = new[] { MainScenePath },
                locationPathName = apkPath,
                target = BuildTarget.Android,
                options = BuildOptions.None,
            };

            BuildReport report = BuildPipeline.BuildPlayer(opts);
            if (report.summary.result != BuildResult.Succeeded)
            {
                throw new Exception($"Android ARM64 APK build failed: {report.summary.result}, errors={report.summary.totalErrors}");
            }
            Debug.Log($"[DissolveProjectSetup] Android ARM64 APK built successfully: {apkPath} ({report.summary.totalSize / (1024f * 1024f):0.0} MB)");
        }

        private static void ConfigureAndroidPlayerSettings()
        {
            PlayerSettings.companyName = "DissolveCrux";
            PlayerSettings.productName = "溶响 ASMR 3D";
            PlayerSettings.bundleVersion = "3.0.0";
            PlayerSettings.colorSpace = ColorSpace.Linear;
            PlayerSettings.runInBackground = true;

            var androidTarget = NamedBuildTarget.Android;
            PlayerSettings.SetApplicationIdentifier(androidTarget, "com.dissolvecrux.app");
            PlayerSettings.SetScriptingBackend(androidTarget, ScriptingImplementation.IL2CPP);
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel26;
            PlayerSettings.Android.targetSdkVersion = AndroidSdkVersions.AndroidApiLevelAuto;
            PlayerSettings.Android.bundleVersionCode = 300;
            PlayerSettings.defaultInterfaceOrientation = UIOrientation.AutoRotation;
            PlayerSettings.allowedAutorotateToPortrait = true;
            PlayerSettings.allowedAutorotateToLandscapeLeft = true;
            PlayerSettings.allowedAutorotateToLandscapeRight = true;
            PlayerSettings.allowedAutorotateToPortraitUpsideDown = false;
            PlayerSettings.SetUseDefaultGraphicsAPIs(BuildTarget.Android, false);
            PlayerSettings.SetGraphicsAPIs(BuildTarget.Android, new[] { GraphicsDeviceType.Vulkan, GraphicsDeviceType.OpenGLES3 });
        }

        private static Material CreateOrUpdateMaterial(string assetPath, string shaderName)
        {
            var shader = Shader.Find(shaderName);
            if (shader == null) throw new Exception($"Shader not found: {shaderName}");
            var mat = AssetDatabase.LoadAssetAtPath<Material>(assetPath);
            if (mat == null)
            {
                mat = new Material(shader);
                AssetDatabase.CreateAsset(mat, assetPath);
            }
            else
            {
                mat.shader = shader;
            }
            return mat;
        }

        private static Mesh LoadFirstMesh(string fbxPath)
        {
            var all = AssetDatabase.LoadAllAssetsAtPath(fbxPath);
            return all?.OfType<Mesh>().FirstOrDefault();
        }

        private static void EnsureFolder(string assetFolder)
        {
            string[] parts = assetFolder.Split('/');
            string cur = parts[0];
            for (int i = 1; i < parts.Length; i++)
            {
                string next = $"{cur}/{parts[i]}";
                if (!AssetDatabase.IsValidFolder(next))
                    AssetDatabase.CreateFolder(cur, parts[i]);
                cur = next;
            }
        }
    }
}
#endif
