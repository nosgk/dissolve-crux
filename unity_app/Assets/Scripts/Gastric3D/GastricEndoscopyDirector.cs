using System;
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;
using UnityEngine.Rendering.Universal;

namespace DissolveCrux.Gastric3D
{
    /// <summary>
    /// Master runtime controller for the Unity 6 URP 3D Gastric Endoscopy Engine:
    ///   - Drives the 16-bone SK_UpperGI_Lumen rig & 8 sculpted BlendShapes with ZERO micro-jitter
    ///   - Strictly enforces Non-Peristaltic Fundus (DEF_Fundus_Dome + SK_Fundus_Accommodation = calm tonic only!)
    ///   - Renders via dedicated 1:1 HDR Endoscope Camera -> 3-pass Bloom & Clinical Rounded-Octagon Filmic Post-FX
    ///   - Renders GPU-instanced 3D swallowed boluses, rice, chyme, streams & CO2 bubbles
    ///   - Exposes OutputRenderTexture directly to UI Toolkit (both inline DSP rack & fullscreen console!).
    /// </summary>
    public sealed class GastricEndoscopyDirector : MonoBehaviour
    {
        [Header("Scene Rig References")]
        public SkinnedMeshRenderer lumenRenderer;
        public Transform lumenRoot;
        public GameObject endoscopeShaftObject;
        public Transform fluidLakeTransform;
        public Camera endoscopeCamera;

        [Header("Materials & Shaders")]
        public Material mucosaMaterial;
        public Material fluidMaterial;
        public Material bolusMaterial;
        public Material shaftMaterial;
        public Material lensPostMaterial;

        [Header("Instanced Bolus Meshes")]
        public Mesh meshBolusSolid;
        public Mesh meshBolusRice;
        public Mesh meshBolusChyme;
        public Mesh meshBolusDroplet;

        [Header("Render Quality")]
        [Range(512, 1024)] public int viewportResolution = 768;

        // Public live state controlled by UI & Audio
        public GastricStation ActiveStation { get; private set; } = GastricStation.Body;
        public GastricBodyZone BodyZone { get; private set; } = GastricBodyZone.Mid;
        public GastricBodyWall BodyWall { get; private set; } = GastricBodyWall.Panoramic;
        public GastricDuodenumView DuodenumView { get; private set; } = GastricDuodenumView.D2Kerckring;
        public bool AutoTourEnabled { get; private set; }
        public float MotionIntensity { get; set; } = 1.0f;
        public bool ReducedMotion { get; set; }
        public float DragYawDeg { get; private set; }
        public float DragPitchDeg { get; private set; }
        public float FreeForwardOffset { get; private set; } // studio units (-0.35 .. +0.35)

        public RenderTexture OutputRenderTexture => _finalRT;
        public GastricDigestionSnapshot DigestionSnapshot => _sim != null ? _sim.CurrentSnapshot : default;
        public GastricAnatomyContract Contract => _contract;

        private GastricAnatomyContract _contract;
        private GastricDigestionSimulation _sim;

        // Dedicated HDR -> Quarter-Res Bloom -> Clinical Rounded-Octagon Filmic RenderTextures
        private RenderTexture _hdrRT;
        private RenderTexture _bloomA;
        private RenderTexture _bloomB;
        private RenderTexture _finalRT;

        // Cached bone rest poses & BlendShape indices
        private readonly Dictionary<string, Transform> _bones = new Dictionary<string, Transform>();
        private readonly Dictionary<string, Vector3> _boneRestScales = new Dictionary<string, Vector3>();
        private readonly Dictionary<string, Quaternion> _boneRestRots = new Dictionary<string, Quaternion>();
        private readonly Dictionary<string, int> _blendShapes = new Dictionary<string, int>();

        // Rock-steady critically-damped camera state (ZERO shaking!)
        private Vector3 _camEye;
        private Vector3 _camEyeVel;
        private Vector3 _camTarget;
        private Vector3 _camTargetVel;
        private float _autoTourTimer;
        private float _liveAudioEnv;
        private float _liveLowBand;
        private float _liveReverbWet = 0.35f;

        // Pre-allocated instancing batches (zero per-frame GC!)
        private readonly Matrix4x4[] _solidMats = new Matrix4x4[64];
        private readonly Vector4[] _solidCols = new Vector4[64];
        private readonly Vector4[] _solidPrms = new Vector4[64];

        private readonly Matrix4x4[] _riceMats = new Matrix4x4[64];
        private readonly Vector4[] _riceCols = new Vector4[64];
        private readonly Vector4[] _ricePrms = new Vector4[64];

        private readonly Matrix4x4[] _chymeMats = new Matrix4x4[64];
        private readonly Vector4[] _chymeCols = new Vector4[64];
        private readonly Vector4[] _chymePrms = new Vector4[64];

        private readonly Matrix4x4[] _dropMats = new Matrix4x4[64];
        private readonly Vector4[] _dropCols = new Vector4[64];
        private readonly Vector4[] _dropPrms = new Vector4[64];

        private MaterialPropertyBlock _mpbSolid;
        private MaterialPropertyBlock _mpbRice;
        private MaterialPropertyBlock _mpbChyme;
        private MaterialPropertyBlock _mpbDrop;

        // Shader global IDs
        private static readonly int IdGastricCamPos = Shader.PropertyToID("_GastricCamPos");
        private static readonly int IdGastricCamRight = Shader.PropertyToID("_GastricCamRight");
        private static readonly int IdGastricCamUp = Shader.PropertyToID("_GastricCamUp");
        private static readonly int IdGastricCamForward = Shader.PropertyToID("_GastricCamForward");
        private static readonly int IdGastricFluidInfo = Shader.PropertyToID("_GastricFluidInfo");
        private static readonly int IdGastricFluidTint = Shader.PropertyToID("_GastricFluidTint");
        private static readonly int IdGastricFluidFlow = Shader.PropertyToID("_GastricFluidFlow");
        private static readonly int IdGastricWaveParams = Shader.PropertyToID("_GastricWaveParams");
        private static readonly int IdBloomTex = Shader.PropertyToID("_BloomTex");
        private static readonly int IdBlurDir = Shader.PropertyToID("_BlurDir");
        private static readonly int IdLensParams = Shader.PropertyToID("_LensParams");
        private static readonly int IdInstanceColor = Shader.PropertyToID("_InstanceColor");
        private static readonly int IdInstanceParams = Shader.PropertyToID("_InstanceParams");

        private void Awake()
        {
            _contract = GastricAnatomyContract.LoadFromStreamingAssets();
            _sim = new GastricDigestionSimulation(_contract);
            _mpbSolid = new MaterialPropertyBlock();
            _mpbRice = new MaterialPropertyBlock();
            _mpbChyme = new MaterialPropertyBlock();
            _mpbDrop = new MaterialPropertyBlock();

            AllocateRenderTargets();
            CacheRigAndBlendShapes();
            SnapCameraToCurrentStation();
        }

        private void OnEnable()
        {
            RenderPipelineManager.endCameraRendering += OnEndCameraRendering;
        }

        private void OnDisable()
        {
            RenderPipelineManager.endCameraRendering -= OnEndCameraRendering;
        }

        private void OnEndCameraRendering(ScriptableRenderContext ctx, Camera cam)
        {
            if (cam == endoscopeCamera)
            {
                RunClinicalLensPostProcess();
            }
        }

        private void OnDestroy()
        {
            RenderPipelineManager.endCameraRendering -= OnEndCameraRendering;
            ReleaseRenderTargets();
        }

        private void AllocateRenderTargets()
        {
            int res = Mathf.Clamp(viewportResolution, 512, 1024);
#if UNITY_ANDROID && !UNITY_EDITOR
            res = Mathf.Min(res, 768); // Smooth locked 60fps on mobile Android GPUs
#endif
            _hdrRT = new RenderTexture(res, res, 24, RenderTextureFormat.DefaultHDR)
            {
                name = "EndoRawHDR",
                antiAliasing = 1,
                filterMode = FilterMode.Bilinear,
                useMipMap = false,
            };
            _hdrRT.Create();

            int qRes = Mathf.Max(128, res / 4);
            _bloomA = new RenderTexture(qRes, qRes, 0, RenderTextureFormat.DefaultHDR) { name = "EndoBloomA", filterMode = FilterMode.Bilinear };
            _bloomB = new RenderTexture(qRes, qRes, 0, RenderTextureFormat.DefaultHDR) { name = "EndoBloomB", filterMode = FilterMode.Bilinear };
            _bloomA.Create();
            _bloomB.Create();

            _finalRT = new RenderTexture(res, res, 0, RenderTextureFormat.ARGB32, RenderTextureReadWrite.sRGB)
            {
                name = "EndoFinalClinicalRT",
                filterMode = FilterMode.Bilinear,
                useMipMap = false,
            };
            _finalRT.Create();

            if (endoscopeCamera != null)
            {
                endoscopeCamera.targetTexture = _hdrRT;
                endoscopeCamera.aspect = 1.0f;
                endoscopeCamera.fieldOfView = 98f;
                endoscopeCamera.nearClipPlane = 0.025f;
                endoscopeCamera.farClipPlane = 16.0f;
                endoscopeCamera.clearFlags = CameraClearFlags.SolidColor;
                endoscopeCamera.backgroundColor = new Color(0.018f, 0.009f, 0.012f, 1f);
                endoscopeCamera.allowHDR = true;
                endoscopeCamera.allowMSAA = false;

                if (endoscopeCamera.TryGetComponent<UniversalAdditionalCameraData>(out var uacd))
                {
                    uacd.requiresDepthTexture = true;
                    uacd.requiresColorTexture = true;
                    uacd.renderPostProcessing = false; // We run our exact clinical rounded-octagon filmic post-pass!
                }
            }
        }

        private void ReleaseRenderTargets()
        {
            if (endoscopeCamera != null) endoscopeCamera.targetTexture = null;
            ReleaseRT(ref _hdrRT);
            ReleaseRT(ref _bloomA);
            ReleaseRT(ref _bloomB);
            ReleaseRT(ref _finalRT);
        }

        private static void ReleaseRT(ref RenderTexture rt)
        {
            if (rt != null)
            {
                rt.Release();
                Destroy(rt);
                rt = null;
            }
        }

        private void CacheRigAndBlendShapes()
        {
            _bones.Clear();
            _boneRestScales.Clear();
            _boneRestRots.Clear();
            _blendShapes.Clear();

            if (lumenRenderer == null) return;
            lumenRenderer.updateWhenOffscreen = true;

            if (lumenRenderer.bones != null)
            {
                foreach (var b in lumenRenderer.bones)
                {
                    if (b == null) continue;
                    _bones[b.name] = b;
                    _boneRestScales[b.name] = b.localScale;
                    _boneRestRots[b.name] = b.localRotation;
                }
            }

            var mesh = lumenRenderer.sharedMesh;
            if (mesh != null)
            {
                for (int i = 0; i < mesh.blendShapeCount; i++)
                {
                    _blendShapes[mesh.GetBlendShapeName(i)] = i;
                }
            }
        }

        // -------------------------------------------------------------------
        // Public Controls called by Studio UI & Fullscreen Console
        // -------------------------------------------------------------------

        public void FeedAudioTelemetry(float rmsAvg, float lowBand, float reverbWet)
        {
            _liveAudioEnv = Mathf.Clamp01(rmsAvg);
            _liveLowBand = Mathf.Clamp01(lowBand);
            _liveReverbWet = Mathf.Clamp01(reverbWet);
        }

        public void SelectStation(GastricStation station)
        {
            AutoTourEnabled = false;
            ActiveStation = station;
            ResetFreeCameraOffsets();
        }

        public void SetBodyZone(GastricBodyZone zone)
        {
            BodyZone = zone;
            ActiveStation = GastricStation.Body;
            AutoTourEnabled = false;
        }

        public void SetBodyWall(GastricBodyWall wall)
        {
            BodyWall = wall;
            ActiveStation = GastricStation.Body;
            AutoTourEnabled = false;
        }

        public void SetDuodenumView(GastricDuodenumView view)
        {
            DuodenumView = view;
            ActiveStation = GastricStation.Duodenum;
            AutoTourEnabled = false;
        }

        public void ToggleAutoTour()
        {
            AutoTourEnabled = !AutoTourEnabled;
            _autoTourTimer = 0f;
            if (AutoTourEnabled) ResetFreeCameraOffsets();
        }

        public void AddDragLook(float deltaYawDeg, float deltaPitchDeg)
        {
            DragYawDeg = Mathf.Clamp(DragYawDeg + deltaYawDeg, -58f, 58f);
            DragPitchDeg = Mathf.Clamp(DragPitchDeg + deltaPitchDeg, -42f, 42f);
        }

        public void NudgeFreeForward(float deltaUnits)
        {
            FreeForwardOffset = Mathf.Clamp(FreeForwardOffset + deltaUnits, -0.32f, 0.32f);
        }

        public void SetFreeForward(float units)
        {
            FreeForwardOffset = Mathf.Clamp(units, -0.32f, 0.32f);
        }

        public void ResetFreeCameraOffsets()
        {
            DragYawDeg = 0f;
            DragPitchDeg = 0f;
            FreeForwardOffset = 0f;
        }

        public void TriggerDigestionAction(GastricIngestAction action)
        {
            _sim?.TriggerAction(action);
        }

        public void SnapCameraToCurrentStation()
        {
            var pose = _contract.GetStationPose(ActiveStation, BodyZone, BodyWall, DuodenumView);
            _camEye = pose.Eye;
            _camTarget = pose.Target;
            _camEyeVel = Vector3.zero;
            _camTargetVel = Vector3.zero;
            ApplyCameraTransform(pose, 0f);
        }

        // -------------------------------------------------------------------
        // Per-Frame Smooth Update & Render Pipeline
        // -------------------------------------------------------------------

        private void Update()
        {
            if (_sim == null || _contract == null) return;
            float dt = Mathf.Clamp(Time.deltaTime, 0.001f, 0.05f);

            // Optional smooth Auto-Tour across all 7 anatomical stations (~7.5s per station)
            if (AutoTourEnabled)
            {
                _autoTourTimer += dt;
                if (_autoTourTimer >= 7.5f)
                {
                    _autoTourTimer = 0f;
                    int next = ((int)ActiveStation + 1) % 7;
                    ActiveStation = (GastricStation)next;
                }
            }

            // 1) Advance smooth physiological digestion & motility simulation
            var snap = _sim.Step(dt, _liveAudioEnv, _liveLowBand, MotionIntensity, ReducedMotion, ActiveStation);

            // 2) Drive 8 Sculpted BlendShapes & 16 Deform Bones smoothly (ZERO jitter, ZERO Fundus peristalsis!)
            ApplyOrganicDeformation(snap);

            // 3) Smoothly update rock-steady clinical endoscope camera
            var pose = _contract.GetStationPose(ActiveStation, BodyZone, BodyWall, DuodenumView);
            _camEye = Vector3.SmoothDamp(_camEye, pose.Eye, ref _camEyeVel, 0.42f, 6.0f, dt);
            _camTarget = Vector3.SmoothDamp(_camTarget, pose.Target, ref _camTargetVel, 0.42f, 6.0f, dt);
            ApplyCameraTransform(pose, Time.time);

            // Toggle retroflexed black insertion shaft visibility cleanly
            if (endoscopeShaftObject != null)
            {
                endoscopeShaftObject.SetActive(pose.ScopeVisible);
            }

            // Position gravity-locked horizontal fluid lake plane
            if (fluidLakeTransform != null)
            {
                var p = fluidLakeTransform.position;
                p.y = snap.FluidLevelY;
                fluidLakeTransform.position = p;
                fluidLakeTransform.rotation = Quaternion.identity;
            }

            // 4) Push shader uniforms cleanly to Mucosa, Fluid, Bolus & Shaft shaders
            PushGlobalShaderUniforms(snap);

            // 5) Submit GPU-instanced 3D food boluses, rice, chyme, streams & bubbles
            RenderBolusParticles();
        }

        private void ApplyOrganicDeformation(GastricDigestionSnapshot snap)
        {
            if (lumenRenderer == null) return;

            float waveS = snap.PeristalsisWaveS;
            float wStr = snap.PeristalsisWaveStrength;

            // BlendShape weights (0..100 in Unity!)
            SetBlendShape("SK_Pylorus_Closed_Stellate", (1f - snap.PylorusAperture) * 100f);
            SetBlendShape("SK_Cardia_LES_Open", snap.CardiaAperture * 100f);
            SetBlendShape("SK_Esophagus_Swallow", snap.EsophagusSwallowWave * 90f);
            // Fundus ONLY receives slow calm vagovagal tonic accommodation (NEVER rhythmic peristalsis!)
            SetBlendShape("SK_Fundus_Accommodation", snap.FundusAccommodation * 100f);

            // Traveling body -> antrum smooth constriction wave across 3 overlapping BlendShapes
            float wUpper = Mathf.Exp(-Mathf.Pow((waveS - 0.34f) / 0.14f, 2f)) * wStr;
            float wLower = Mathf.Exp(-Mathf.Pow((waveS - 0.52f) / 0.14f, 2f)) * wStr;
            float wAntrum = Mathf.Exp(-Mathf.Pow((waveS - 0.72f) / 0.13f, 2f)) * wStr;
            SetBlendShape("SK_Body_Peristalsis_Upper", wUpper * 88f);
            SetBlendShape("SK_Body_Peristalsis_Lower", wLower * 92f);
            SetBlendShape("SK_Antrum_Peristalsis_Grind", wAntrum * 95f);
            SetBlendShape("SK_Duodenum_Segmentation", snap.DuodenumSegmentation * 72f);

            // Subtle smooth bone breathing/flexing (STRICTLY compensating parent scale so children NEVER collapse!)
            // DEF_Fundus_Dome: tonic accommodation ONLY!
            SetBoneGentleScale("DEF_Fundus_Dome", 1f + snap.FundusAccommodation * 0.06f);
            // Body & Antrum: ultra-smooth hydraulic wave ripple (capped gently to ±8% so mesh never pinches!)
            SetBoneGentleScale("DEF_Body_01", 1f - wUpper * 0.05f + snap.FundusAccommodation * 0.03f);
            SetBoneGentleScale("DEF_Body_02", 1f - wUpper * 0.07f);
            SetBoneGentleScale("DEF_Body_03", 1f - wLower * 0.07f);
            SetBoneGentleScale("DEF_Antrum_01", 1f - wAntrum * 0.06f);
            SetBoneGentleScale("DEF_Antrum_02", 1f - wAntrum * 0.08f);
        }

        private void SetBlendShape(string name, float weight0To100)
        {
            if (_blendShapes.TryGetValue(name, out int idx))
            {
                lumenRenderer.SetBlendShapeWeight(idx, Mathf.Clamp(weight0To100, 0f, 100f));
            }
        }

        private void SetBoneGentleScale(string boneName, float targetUniform)
        {
            if (_bones.TryGetValue(boneName, out var tr) && _boneRestScales.TryGetValue(boneName, out var rest))
            {
                float s = Mathf.Clamp(targetUniform, 0.88f, 1.12f);
                tr.localScale = rest * s;
            }
        }

        private void ApplyCameraTransform(EndoscopeStationPose pose, float timeSec)
        {
            if (endoscopeCamera == null) return;

            Vector3 baseFwd = (_camTarget - _camEye).normalized;
            if (baseFwd.sqrMagnitude < 1e-5f) baseFwd = Vector3.left;

            // Ultra-gentle, silky low-frequency diaphragmatic breathing sway (0.20 Hz, <= 0.7mm — ZERO jitter!)
            float swayAmp = ReducedMotion ? 0f : 0.0065f * Mathf.Clamp01(MotionIntensity);
            Vector3 breathSway = new Vector3(
                Mathf.Sin(timeSec * 0.75f) * swayAmp * 0.4f,
                Mathf.Sin(timeSec * 1.25f) * swayAmp,
                Mathf.Cos(timeSec * 0.65f) * swayAmp * 0.35f
            );

            Quaternion baseRot = Quaternion.LookRotation(baseFwd, Vector3.up);
            Quaternion dragRot = Quaternion.Euler(DragPitchDeg, DragYawDeg, 0f);
            Quaternion finalRot = baseRot * dragRot;

            Vector3 finalEye = _camEye + breathSway + (finalRot * Vector3.forward) * FreeForwardOffset;
            // Ensure camera eye always stays dry above the fasting fluid pool surface
            if (ActiveStation == GastricStation.Body || ActiveStation == GastricStation.Fundus)
            {
                finalEye.y = Mathf.Max(finalEye.y, _sim.CurrentSnapshot.FluidLevelY + 0.08f);
            }

            endoscopeCamera.transform.SetPositionAndRotation(finalEye, finalRot);
        }

        private void PushGlobalShaderUniforms(GastricDigestionSnapshot snap)
        {
            if (endoscopeCamera == null) return;
            var camT = endoscopeCamera.transform;
            float t = Time.time;

            Shader.SetGlobalVector(IdGastricCamPos, new Vector4(camT.position.x, camT.position.y, camT.position.z, t));
            Shader.SetGlobalVector(IdGastricCamRight, new Vector4(camT.right.x, camT.right.y, camT.right.z, _liveReverbWet));
            Shader.SetGlobalVector(IdGastricCamUp, new Vector4(camT.up.x, camT.up.y, camT.up.z, snap.PylorusAperture));
            Shader.SetGlobalVector(IdGastricCamForward, new Vector4(camT.forward.x, camT.forward.y, camT.forward.z, snap.AudioSyncRatio));

            Shader.SetGlobalVector(IdGastricFluidInfo, new Vector4(snap.FluidLevelY, snap.FluidLevelNorm, snap.FluidTurbidity, snap.FluidCarbonation));
            Shader.SetGlobalVector(IdGastricFluidTint, new Vector4(snap.FluidTintLinear.r, snap.FluidTintLinear.g, snap.FluidTintLinear.b, snap.BubbleActivity));

            float sloshX = Mathf.Sin(t * 1.05f) * (0.18f + snap.AudioSyncRatio * 0.45f) * (ReducedMotion ? 0.2f : 1f);
            float sloshZ = Mathf.Cos(t * 0.88f) * (0.15f + snap.AudioSyncRatio * 0.38f) * (ReducedMotion ? 0.2f : 1f);
            Shader.SetGlobalVector(IdGastricFluidFlow, new Vector4(sloshX, sloshZ, snap.FluidEmptyingFlow, snap.AudioSyncRatio));
            Shader.SetGlobalVector(IdGastricWaveParams, new Vector4(snap.PeristalsisPhaseRad, snap.PeristalsisWaveStrength, snap.PeristalsisWaveS, snap.RugaeHeave));
        }

        private void RenderBolusParticles()
        {
            if (bolusMaterial == null || endoscopeCamera == null) return;
            var particles = _sim.Particles;
            int nSolid = 0, nRice = 0, nChyme = 0, nDrop = 0;

            for (int i = 0; i < particles.Length; i++)
            {
                if (!particles[i].Active) continue;
                ref var p = ref particles[i];
                var mat = Matrix4x4.TRS(p.WorldPos, p.WorldRot, p.WorldScale);
                var col = new Vector4(p.Color.linear.r, p.Color.linear.g, p.Color.linear.b, p.Color.a);
                var prm = new Vector4((float)p.Kind, 0.85f, p.Dissolve, p.AgeSec);

                switch (p.Kind)
                {
                    case BolusParticleKind.Solid:
                        if (nSolid < 64) { _solidMats[nSolid] = mat; _solidCols[nSolid] = col; _solidPrms[nSolid] = prm; nSolid++; }
                        break;
                    case BolusParticleKind.Rice:
                        if (nRice < 64) { _riceMats[nRice] = mat; _riceCols[nRice] = col; _ricePrms[nRice] = prm; nRice++; }
                        break;
                    case BolusParticleKind.Chyme:
                        if (nChyme < 64) { _chymeMats[nChyme] = mat; _chymeCols[nChyme] = col; _chymePrms[nChyme] = prm; nChyme++; }
                        break;
                    default:
                        if (nDrop < 64) { _dropMats[nDrop] = mat; _dropCols[nDrop] = col; _dropPrms[nDrop] = prm; nDrop++; }
                        break;
                }
            }

            int layer = endoscopeCamera.gameObject.layer;
            DrawBatch(meshBolusSolid, _solidMats, _solidCols, _solidPrms, nSolid, _mpbSolid, layer);
            DrawBatch(meshBolusRice, _riceMats, _riceCols, _ricePrms, nRice, _mpbRice, layer);
            DrawBatch(meshBolusChyme, _chymeMats, _chymeCols, _chymePrms, nChyme, _mpbChyme, layer);
            DrawBatch(meshBolusDroplet, _dropMats, _dropCols, _dropPrms, nDrop, _mpbDrop, layer);
        }

        private void DrawBatch(Mesh mesh, Matrix4x4[] mats, Vector4[] cols, Vector4[] prms, int count, MaterialPropertyBlock mpb, int layer)
        {
            if (count <= 0 || mesh == null) return;
            mpb.Clear();
            mpb.SetVectorArray(IdInstanceColor, cols);
            mpb.SetVectorArray(IdInstanceParams, prms);
            Graphics.DrawMeshInstanced(mesh, 0, bolusMaterial, mats, count, mpb, UnityEngine.Rendering.ShadowCastingMode.Off, false, layer, endoscopeCamera);
        }

        private void RunClinicalLensPostProcess()
        {
            if (lensPostMaterial == null || _hdrRT == null || _finalRT == null) return;

            // Pass 0: Extract silky wet specular bloom into quarter-res HDR target
            Graphics.Blit(_hdrRT, _bloomA, lensPostMaterial, 0);

            // Pass 1a & 1b: Separable Gaussian Blur (Horizontal then Vertical)
            float tx = 1f / Mathf.Max(_bloomA.width, 1);
            float ty = 1f / Mathf.Max(_bloomA.height, 1);
            lensPostMaterial.SetVector(IdBlurDir, new Vector4(tx, 0f, 0f, 0f));
            Graphics.Blit(_bloomA, _bloomB, lensPostMaterial, 1);
            lensPostMaterial.SetVector(IdBlurDir, new Vector4(0f, ty, 0f, 0f));
            Graphics.Blit(_bloomB, _bloomA, lensPostMaterial, 1);

            // Pass 2: Rounded-Octagon Clinical Endoscope Bezel + Subtle Barrel Distortion + Hue-Preserving Filmic Curve
            lensPostMaterial.SetTexture(IdBloomTex, _bloomA);
            lensPostMaterial.SetVector(IdLensParams, new Vector4(Time.time, _sim.CurrentSnapshot.FluidLevelNorm, 0f, 0f));
            Graphics.Blit(_hdrRT, _finalRT, lensPostMaterial, 2);
        }
    }
}
