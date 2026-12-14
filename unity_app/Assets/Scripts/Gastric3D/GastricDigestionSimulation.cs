using System;
using System.Collections.Generic;
using UnityEngine;

namespace DissolveCrux.Gastric3D
{
    public enum GastricIngestAction
    {
        DrinkWater,
        DrinkCola,
        EatRice,
        EatFood,
        SecreteAcid,
        PromoteEmptying,
        ResetFasting,
    }

    public enum GastricDigestionPhase
    {
        FastingRest,
        ReceptiveRelaxation,
        ActiveGrinding,
        AntralPropulsion,
        Emptying,
    }

    public enum BolusParticleKind
    {
        Solid = 0,
        Rice = 1,
        Chyme = 2,
        LiquidStream = 3,
        Co2Bubble = 4,
    }

    public struct BolusParticle
    {
        public bool Active;
        public BolusParticleKind Kind;
        public bool InEsophagus;
        public float EsophU;       // 1 = proximal esophagus -> 0 = Cardia entry
        public float AxialS;       // 0.05..0.99 along stomach -> duodenum
        public float RadialOffset; // normalized radial offset inside lumen
        public float AngleRad;
        public float AngularVel;
        public float Size;
        public float Dissolve;     // 0 = intact solid .. 1 = liquefied chyme
        public float AgeSec;
        public float MaxAgeSec;
        public Color Color;
        public Vector3 WorldPos;
        public Vector3 WorldScale;
        public Quaternion WorldRot;
    }

    public struct GastricDigestionSnapshot
    {
        public GastricDigestionPhase Phase;
        public float WaterMl;
        public float ColaMl;
        public float RiceMl;
        public float SolidFoodMl;
        public float ChymeMl;
        public float AcidMl;
        public float TotalVolumeMl;
        public float MaxCapacityMl;
        public float FullnessRatio;
        public float ChymeBreakdownRatio;
        public float AcidSecretionMlPerMin;
        public float EmptyingRateMlPerMin;
        public float EmptiedTotalMl;
        public float Co2GasMl;
        public float BubbleRatio;
        public float IntragastricPressureMmHg;
        public float SlowWaveCpm;
        public float CoreTempC;
        public int HeartRateBpm;
        public float AudioSyncRatio;
        public float LumenPh;
        public float MucosalBarrierPh;
        public int SolidBolusCount;
        public int ChymeCount;
        public int BubbleCount;

        // Smooth hydraulic motility & fluid chemistry state for shaders/bones/blendshapes
        public float FluidLevelY;
        public float FluidLevelNorm;
        public Color FluidTintLinear;
        public float FluidTurbidity;
        public float FluidCarbonation;
        public float BubbleActivity;
        public float FluidEmptyingFlow;

        public float PeristalsisPhaseRad;
        public float PeristalsisWaveS;
        public float PeristalsisWaveStrength;
        public float RugaeHeave;
        public float PylorusAperture;       // 0=closed stellate .. 1=wide open
        public float CardiaAperture;        // 0=resting .. 1=wide swallow open
        public float EsophagusSwallowWave;  // 0..1
        public float FundusAccommodation;   // 0..1 (calm tonic distension ONLY!)
        public float DuodenumSegmentation;  // 0..1

        public GastricIngestAction? LastAction;
        public float LastActionElapsedSec;
    }

    /// <summary>
    /// Full clinical-grade interactive 3D gastric physiology & digestion simulation with
    /// critically-damped smooth hydraulic motility (ZERO micro-jitter, ZERO Fundus peristalsis!).
    /// </summary>
    public sealed class GastricDigestionSimulation
    {
        public const int MaxParticles = 64;
        public const float MaxCapacityMl = 1200f;
        public const float FastingBasalMucusMl = 25f;

        private readonly GastricAnatomyContract _contract;
        private readonly BolusParticle[] _particles = new BolusParticle[MaxParticles];
        private readonly System.Random _rng = new System.Random(1337);

        // Physiological volumes (mL)
        private float _waterMl;
        private float _colaMl;
        private float _riceMl;
        private float _solidFoodMl;
        private float _chymeMl;
        private float _acidMl = FastingBasalMucusMl;
        private float _co2GasMl = 28f;
        private float _emptiedTotalMl;

        // Interactive boosts (smoothly decaying)
        private float _acidBoostTimer;
        private float _emptyBoostTimer;
        private float _swallowPulse;
        private float _swallowWaveU = 1f;
        private GastricIngestAction? _lastAction;
        private float _lastActionElapsed = 99f;

        // Dual-stage critically-damped audio & motility smoothers (eliminates 2.1's jerky shaking!)
        private float _audioStage1;
        private float _audioSmooth;
        private float _audioLowSmooth;
        private float _audioBeatSmooth;

        private float _timeSec = 1.2f;
        private float _peristalsisPhaseRad;
        private float _peristalsisWaveS = 0.42f;
        private float _smoothPylorusAperture = 0.62f;
        private float _smoothPylorusVel;
        private float _smoothCardiaAperture = 0.10f;
        private float _smoothCardiaVel;
        private float _smoothFundusAcc = 0.04f;
        private float _smoothFundusVel;
        private float _smoothFluidY;
        private float _smoothFluidYVel;
        private Color _smoothFluidTint = new Color(0.88f, 0.90f, 0.92f, 1f);
        private float _smoothTurbidity = 0.08f;
        private float _smoothCarbonation;
        private float _smoothEmptyingFlow;

        public BolusParticle[] Particles => _particles;
        public GastricDigestionSnapshot CurrentSnapshot { get; private set; }

        public GastricDigestionSimulation(GastricAnatomyContract contract)
        {
            _contract = contract;
            _smoothFluidY = contract.FluidFastingY;
            Step(0.016f, 0f, 0f, 1f, false, GastricStation.Body);
        }

        public void TriggerAction(GastricIngestAction action)
        {
            _lastAction = action;
            _lastActionElapsed = 0f;

            switch (action)
            {
                case GastricIngestAction.DrinkWater:
                    _waterMl = Mathf.Min(_waterMl + 150f, 550f);
                    _swallowPulse = 1.0f;
                    _swallowWaveU = 1.0f;
                    SpawnSwallowBurst(BolusParticleKind.LiquidStream, 8, new Color(0.86f, 0.93f, 0.98f, 0.58f));
                    break;

                case GastricIngestAction.DrinkCola:
                    _colaMl = Mathf.Min(_colaMl + 160f, 520f);
                    _co2GasMl = Mathf.Min(_co2GasMl + 95f, 380f);
                    _swallowPulse = 1.0f;
                    _swallowWaveU = 1.0f;
                    SpawnSwallowBurst(BolusParticleKind.LiquidStream, 7, new Color(0.38f, 0.17f, 0.06f, 0.78f));
                    SpawnSwallowBurst(BolusParticleKind.Co2Bubble, 10, new Color(0.95f, 0.88f, 0.78f, 0.72f));
                    break;

                case GastricIngestAction.EatRice:
                    _riceMl = Mathf.Min(_riceMl + 120f, 480f);
                    _acidBoostTimer = Mathf.Max(_acidBoostTimer, 18f);
                    _swallowPulse = 1.0f;
                    _swallowWaveU = 1.0f;
                    SpawnSwallowBurst(BolusParticleKind.Rice, 12, new Color(0.92f, 0.90f, 0.84f, 0.96f));
                    break;

                case GastricIngestAction.EatFood:
                    _solidFoodMl = Mathf.Min(_solidFoodMl + 165f, 560f);
                    _acidBoostTimer = Mathf.Max(_acidBoostTimer, 24f);
                    _swallowPulse = 1.0f;
                    _swallowWaveU = 1.0f;
                    SpawnSwallowBurst(BolusParticleKind.Solid, 9, new Color(0.76f, 0.54f, 0.36f, 0.98f));
                    break;

                case GastricIngestAction.SecreteAcid:
                    _acidMl = Mathf.Min(_acidMl + 55f, 340f);
                    _acidBoostTimer = Mathf.Max(_acidBoostTimer, 22f);
                    SpawnAcidMist(6);
                    break;

                case GastricIngestAction.PromoteEmptying:
                    _emptyBoostTimer = 16f;
                    break;

                case GastricIngestAction.ResetFasting:
                    _waterMl = 0f;
                    _colaMl = 0f;
                    _riceMl = 0f;
                    _solidFoodMl = 0f;
                    _chymeMl = 0f;
                    _acidMl = FastingBasalMucusMl;
                    _co2GasMl = 28f;
                    _acidBoostTimer = 0f;
                    _emptyBoostTimer = 0f;
                    _swallowPulse = 0f;
                    for (int i = 0; i < MaxParticles; i++) _particles[i].Active = false;
                    break;
            }
        }

        public GastricDigestionSnapshot Step(
            float dt,
            float rawAudioEnv,
            float rawLowBand,
            float motionIntensity,
            bool reducedMotion,
            GastricStation activeStation)
        {
            dt = Mathf.Clamp(dt, 0.001f, 0.05f);
            _timeSec += dt;
            _lastActionElapsed += dt;
            float motionMul = reducedMotion ? 0.25f : Mathf.Clamp(motionIntensity, 0f, 1.5f);

            // 1) Dual-stage critically-damped low-pass smoothing on audio telemetry (ZERO jitter!)
            float targetEnv = Mathf.Clamp01(rawAudioEnv);
            float tau1 = targetEnv > _audioStage1 ? 0.16f : 0.45f;
            _audioStage1 = Mathf.Lerp(_audioStage1, targetEnv, 1f - Mathf.Exp(-dt / tau1));
            float tau2 = _audioStage1 > _audioSmooth ? 0.26f : 0.72f;
            _audioSmooth = Mathf.Lerp(_audioSmooth, _audioStage1, 1f - Mathf.Exp(-dt / tau2));

            float lowTarget = Mathf.Clamp01(rawLowBand);
            _audioLowSmooth = Mathf.Lerp(_audioLowSmooth, lowTarget, 1f - Mathf.Exp(-dt / 0.30f));
            float beatImpulse = Mathf.Clamp01((targetEnv - _audioSmooth) * 2.4f);
            _audioBeatSmooth = Mathf.Lerp(_audioBeatSmooth, beatImpulse, 1f - Mathf.Exp(-dt / 0.18f));

            // 2) Physiological chemistry: acid secretion, grinding into chyme, gas venting, and pyloric emptying
            float solidTotal = _riceMl + _solidFoodMl;
            float liquidTotal = _waterMl + _colaMl + _acidMl;
            float totalVol = solidTotal + _chymeMl + liquidTotal;
            float fullness = Mathf.Clamp01(totalVol / MaxCapacityMl);

            if (_acidBoostTimer > 0f) _acidBoostTimer = Mathf.Max(0f, _acidBoostTimer - dt);
            if (_emptyBoostTimer > 0f) _emptyBoostTimer = Mathf.Max(0f, _emptyBoostTimer - dt);

            float acidRateMlMin = 0.8f + (solidTotal > 5f ? 3.2f : 0f) + (_acidBoostTimer > 0f ? 6.5f : 0f) + _audioSmooth * 1.4f;
            if (totalVol < MaxCapacityMl * 0.92f)
            {
                _acidMl = Mathf.Min(_acidMl + (acidRateMlMin / 60f) * dt, 380f);
            }

            // Grinding solid rice/meal into creamy chyme driven by slow wave + audio motility
            float grindRateMlPerSec = (0.9f + _audioSmooth * 2.4f + (_acidMl > 45f ? 0.8f : 0f)) * (0.45f + 0.55f * motionMul);
            if (_riceMl > 0.01f)
            {
                float d = Mathf.Min(_riceMl, grindRateMlPerSec * 1.15f * dt);
                _riceMl -= d;
                _chymeMl += d * 0.96f;
            }
            if (_solidFoodMl > 0.01f)
            {
                float d = Mathf.Min(_solidFoodMl, grindRateMlPerSec * 0.72f * dt);
                _solidFoodMl -= d;
                _chymeMl += d * 0.95f;
            }

            // CO2 gas slowly dissipates via gentle belch/absorption unless cola keeps fizzing
            float targetBaseGas = 28f + _colaMl * 0.48f;
            _co2GasMl = Mathf.Lerp(_co2GasMl, Mathf.Max(targetBaseGas, 28f), 1f - Mathf.Exp(-dt / 22f));

            // 3) Smooth Gastric Slow-Wave Pacemaker (~3.0 cpm = 0.05 Hz = 0.314 rad/s!)
            float slowWaveCpm = 3.0f + fullness * 0.35f + _audioSmooth * 0.45f + (_emptyBoostTimer > 0f ? 0.40f : 0f);
            float omega = (slowWaveCpm / 60f) * Mathf.PI * 2f;
            _peristalsisPhaseRad = (_peristalsisPhaseRad + omega * dt * (0.65f + 0.35f * motionMul)) % (Mathf.PI * 200f);

            // Advancing wave axial position s: 0.22 (upper body) -> 0.84 (terminal antrum), wrapping smoothly
            float waveCycle = Mathf.Repeat(_peristalsisPhaseRad / (Mathf.PI * 2f), 1f);
            _peristalsisWaveS = Mathf.Lerp(0.22f, 0.845f, waveCycle);

            // Wave depth: lush hydraulic squeeze enhanced smoothly by fullness + audio envelope
            float waveStrength = Mathf.Clamp01((0.26f + fullness * 0.34f + _audioSmooth * 0.48f + (_emptyBoostTimer > 0f ? 0.25f : 0f)) * motionMul);
            float rugaeHeave = Mathf.Clamp01((0.22f + _audioSmooth * 0.58f + _audioLowSmooth * 0.25f) * motionMul);

            // 4) Coupled Pylorus Opening & Complete Stellate Closure!
            //    When terminal antral wave reaches s ~ 0.72..0.84, Pylorus contracts shut (grinding retropulsion!),
            //    then opens smoothly during diastolic relaxation / promoted emptying!
            float antralArrival = Mathf.Exp(-Mathf.Pow((_peristalsisWaveS - 0.77f) / 0.11f, 2f));
            float audioCloseDrive = _audioSmooth * 0.55f * Mathf.Max(0f, Mathf.Sin(_peristalsisPhaseRad * 1.0f));
            float targetPylAperture;
            if (_emptyBoostTimer > 0f)
            {
                targetPylAperture = Mathf.Lerp(0.92f, 0.42f, antralArrival * 0.5f);
            }
            else
            {
                float closedPull = Mathf.Clamp01(antralArrival * (0.62f + 0.38f * waveStrength) + audioCloseDrive * 0.55f);
                targetPylAperture = Mathf.Clamp01(0.84f - closedPull * 0.84f);
            }
            _smoothPylorusAperture = Mathf.SmoothDamp(_smoothPylorusAperture, targetPylAperture, ref _smoothPylorusVel, 0.36f, 2.2f, dt);

            // Emptying flow through open Pylorus into Duodenum
            float emptyableLiquid = _waterMl + _colaMl + Mathf.Max(0f, _acidMl - FastingBasalMucusMl);
            float emptyableTotal = emptyableLiquid + _chymeMl;
            float emptyGate = Mathf.SmoothStep(0.25f, 0.85f, _smoothPylorusAperture);
            float emptyRateMlMin = 0f;
            if (emptyableTotal > 1f)
            {
                float baseEmpty = (emptyableLiquid > 5f ? 14f : 5.5f) + (_emptyBoostTimer > 0f ? 32f : 0f) + _audioSmooth * 8f;
                emptyRateMlMin = baseEmpty * emptyGate;
                float drain = Mathf.Min(emptyableTotal, (emptyRateMlMin / 60f) * dt);
                float fracW = _waterMl / emptyableTotal;
                float fracC = _colaMl / emptyableTotal;
                float fracCh = _chymeMl / emptyableTotal;
                float fracA = Mathf.Max(0f, _acidMl - FastingBasalMucusMl) / emptyableTotal;
                _waterMl = Mathf.Max(0f, _waterMl - drain * fracW);
                _colaMl = Mathf.Max(0f, _colaMl - drain * fracC);
                _chymeMl = Mathf.Max(0f, _chymeMl - drain * fracCh);
                _acidMl = Mathf.Max(FastingBasalMucusMl, _acidMl - drain * fracA);
                _emptiedTotalMl += drain;
            }
            _smoothEmptyingFlow = Mathf.Lerp(_smoothEmptyingFlow, Mathf.Clamp01(emptyRateMlMin / 28f), 1f - Mathf.Exp(-dt / 0.5f));

            // 5) Cardia/LES Swallow Dilation & Esophageal Swallow Wave
            if (_swallowPulse > 0.001f)
            {
                _swallowPulse = Mathf.Max(0f, _swallowPulse - dt * 0.34f);
                _swallowWaveU = Mathf.Max(0f, _swallowWaveU - dt * 0.55f);
            }
            float targetCardia = Mathf.Clamp01(0.08f + _swallowPulse * 0.88f);
            _smoothCardiaAperture = Mathf.SmoothDamp(_smoothCardiaAperture, targetCardia, ref _smoothCardiaVel, 0.25f, 3.0f, dt);

            // 6) STRICT Non-Peristaltic Fundus Tonic Accommodation (slow vagovagal relaxation ONLY!)
            float targetFundusAcc = Mathf.Clamp01(fullness * 0.78f + Mathf.Clamp01((_co2GasMl - 28f) / 320f) * 0.42f);
            _smoothFundusAcc = Mathf.SmoothDamp(_smoothFundusAcc, targetFundusAcc, ref _smoothFundusVel, 1.25f, 0.5f, dt);

            // 7) Duodenum D1/D2 Gentle Segmentation
            float duodSeg = (0.18f + 0.32f * (0.5f + 0.5f * Mathf.Sin(_peristalsisPhaseRad * 1.4f + 1.1f)) + _smoothEmptyingFlow * 0.30f) * motionMul;

            // 8) Gravity-Locked Fluid Lake Height & Dynamic Chemistry Tint
            float fluidVolume = _waterMl + _colaMl + _acidMl + _chymeMl * 0.65f;
            float fluidNorm = Mathf.Clamp01((fluidVolume - FastingBasalMucusMl) / 560f);
            float targetFluidY = Mathf.Lerp(_contract.FluidFastingY, _contract.FluidFullY, Mathf.Sqrt(fluidNorm));
            _smoothFluidY = Mathf.SmoothDamp(_smoothFluidY, targetFluidY, ref _smoothFluidYVel, 0.65f, 0.5f, dt);

            float chemDenom = Mathf.Max(fluidVolume, 1f);
            float colaShare = Mathf.Clamp01(_colaMl / chemDenom);
            float chymeShare = Mathf.Clamp01((_chymeMl + solidTotal * 0.35f) / (chemDenom + solidTotal * 0.35f));

            Color clearTint = new Color(0.88f, 0.90f, 0.92f, 1f);
            Color colaTint = new Color(0.28f, 0.10f, 0.03f, 1f);
            Color chymeTint = new Color(0.76f, 0.66f, 0.50f, 1f);
            Color targetTint = Color.Lerp(clearTint, chymeTint, chymeShare * 0.85f);
            targetTint = Color.Lerp(targetTint, colaTint, colaShare * 0.92f);
            _smoothFluidTint = Color.Lerp(_smoothFluidTint, targetTint, 1f - Mathf.Exp(-dt / 0.8f));

            float targetTurb = Mathf.Clamp(0.08f + chymeShare * 0.62f + colaShare * 0.36f, 0.06f, 0.82f);
            _smoothTurbidity = Mathf.Lerp(_smoothTurbidity, targetTurb, 1f - Mathf.Exp(-dt / 0.8f));

            float targetCarb = Mathf.Clamp01(colaShare * 1.25f + Mathf.Clamp01((_co2GasMl - 55f) / 260f) * 0.55f);
            _smoothCarbonation = Mathf.Lerp(_smoothCarbonation, targetCarb, 1f - Mathf.Exp(-dt / 0.9f));

            // Keep gentle fizz bubbles spawning while carbonated
            if (_smoothCarbonation > 0.22f && _rng.NextDouble() < dt * 2.2f * _smoothCarbonation)
            {
                SpawnBasinBubble();
            }

            // 9) Update 3D Bolus / Chyme / Stream / CO2 Bubble Particle Simulation
            StepParticles(dt, motionMul, out int solidCnt, out int chymeCnt, out int bubCnt);

            // 10) Compute Clinical Telemetry Metrics (37.0°C, pH spatial gradient, mmHg pressure, HR bpm)
            GastricDigestionPhase phase = DeterminePhase(totalVol, solidTotal, _chymeMl, emptyRateMlMin);
            float chymeBreakdown = (solidTotal + _chymeMl) > 1f ? Mathf.Clamp01(_chymeMl / (solidTotal + _chymeMl)) : 0f;
            float basePh = activeStation switch
            {
                GastricStation.Cardia => 5.6f,
                GastricStation.Fundus => 1.7f,
                GastricStation.Body => 1.8f,
                GastricStation.Angulus => 2.1f,
                GastricStation.Antrum => 2.5f,
                GastricStation.Pylorus => 3.2f,
                GastricStation.Duodenum => 6.4f,
                _ => 1.9f,
            };
            // Food/water buffers gastric acid slightly; cola keeps it mildly acidic (~2.5)
            float phBuffer = Mathf.Clamp01((_waterMl * 0.5f + solidTotal * 0.8f + _chymeMl * 0.7f) / 600f) * 1.4f;
            float acidPush = Mathf.Clamp01((_acidMl - FastingBasalMucusMl) / 180f) * 0.45f;
            float lumenPh = Mathf.Clamp(basePh + (activeStation == GastricStation.Duodenum ? 0f : phBuffer - acidPush), 1.3f, 6.8f);

            float pressureMmHg = 8.5f + fullness * 14f + Mathf.Clamp01((_co2GasMl - 28f) / 220f) * 11f + waveStrength * 8.5f;
            int hrBpm = Mathf.RoundToInt(66f + fullness * 7f + _audioSmooth * 6f + Mathf.Sin(_timeSec * 0.28f) * 1.5f);

            var snap = new GastricDigestionSnapshot
            {
                Phase = phase,
                WaterMl = _waterMl,
                ColaMl = _colaMl,
                RiceMl = _riceMl,
                SolidFoodMl = _solidFoodMl,
                ChymeMl = _chymeMl,
                AcidMl = _acidMl,
                TotalVolumeMl = totalVol,
                MaxCapacityMl = MaxCapacityMl,
                FullnessRatio = fullness,
                ChymeBreakdownRatio = chymeBreakdown,
                AcidSecretionMlPerMin = acidRateMlMin,
                EmptyingRateMlPerMin = emptyRateMlMin,
                EmptiedTotalMl = _emptiedTotalMl,
                Co2GasMl = _co2GasMl,
                BubbleRatio = Mathf.Clamp01(0.06f + _smoothCarbonation * 0.72f + _audioSmooth * 0.14f),
                IntragastricPressureMmHg = pressureMmHg,
                SlowWaveCpm = slowWaveCpm,
                CoreTempC = 37.0f,
                HeartRateBpm = hrBpm,
                AudioSyncRatio = _audioSmooth,
                LumenPh = lumenPh,
                MucosalBarrierPh = 6.8f,
                SolidBolusCount = solidCnt,
                ChymeCount = chymeCnt,
                BubbleCount = bubCnt,

                FluidLevelY = _smoothFluidY,
                FluidLevelNorm = fluidNorm,
                FluidTintLinear = _smoothFluidTint.linear,
                FluidTurbidity = _smoothTurbidity,
                FluidCarbonation = _smoothCarbonation,
                BubbleActivity = Mathf.Clamp(0.42f + _smoothCarbonation * 0.85f + _audioSmooth * 0.35f, 0.35f, 1.45f),
                FluidEmptyingFlow = _smoothEmptyingFlow,

                PeristalsisPhaseRad = _peristalsisPhaseRad,
                PeristalsisWaveS = _peristalsisWaveS,
                PeristalsisWaveStrength = waveStrength,
                RugaeHeave = rugaeHeave,
                PylorusAperture = _smoothPylorusAperture,
                CardiaAperture = _smoothCardiaAperture,
                EsophagusSwallowWave = _swallowPulse,
                FundusAccommodation = _smoothFundusAcc,
                DuodenumSegmentation = duodSeg,

                LastAction = _lastAction,
                LastActionElapsedSec = _lastActionElapsed,
            };
            CurrentSnapshot = snap;
            return snap;
        }

        private GastricDigestionPhase DeterminePhase(float totalVol, float solidTotal, float chymeMl, float emptyRate)
        {
            if (totalVol <= FastingBasalMucusMl + 8f) return GastricDigestionPhase.FastingRest;
            if (_swallowPulse > 0.25f) return GastricDigestionPhase.ReceptiveRelaxation;
            if (_emptyBoostTimer > 0f || (emptyRate > 12f && solidTotal < 15f)) return GastricDigestionPhase.Emptying;
            if (solidTotal > 20f) return GastricDigestionPhase.ActiveGrinding;
            if (chymeMl > 10f) return GastricDigestionPhase.AntralPropulsion;
            return GastricDigestionPhase.ReceptiveRelaxation;
        }

        private void SpawnSwallowBurst(BolusParticleKind kind, int count, Color color)
        {
            for (int n = 0; n < count; n++)
            {
                int slot = FindFreeSlot();
                float jitter = (float)_rng.NextDouble();
                _particles[slot] = new BolusParticle
                {
                    Active = true,
                    Kind = kind,
                    InEsophagus = true,
                    EsophU = Mathf.Clamp01(0.75f + jitter * 0.25f),
                    AxialS = 0.19f,
                    RadialOffset = (float)_rng.NextDouble() * 0.35f,
                    AngleRad = (float)(_rng.NextDouble() * Mathf.PI * 2.0),
                    AngularVel = (float)(_rng.NextDouble() * 1.4 - 0.7),
                    Size = kind switch
                    {
                        BolusParticleKind.Solid => Mathf.Lerp(0.85f, 1.35f, (float)_rng.NextDouble()),
                        BolusParticleKind.Rice => Mathf.Lerp(0.85f, 1.25f, (float)_rng.NextDouble()),
                        BolusParticleKind.Co2Bubble => Mathf.Lerp(0.55f, 1.25f, (float)_rng.NextDouble()),
                        _ => Mathf.Lerp(0.80f, 1.30f, (float)_rng.NextDouble()),
                    },
                    Dissolve = kind == BolusParticleKind.Chyme ? 1f : 0f,
                    AgeSec = 0f,
                    MaxAgeSec = kind == BolusParticleKind.LiquidStream ? 6.5f : (kind == BolusParticleKind.Co2Bubble ? 9.5f : 42f),
                    Color = color,
                    WorldRot = UnityEngine.Random.rotation,
                };
            }
        }

        private void SpawnAcidMist(int count)
        {
            for (int n = 0; n < count; n++)
            {
                int slot = FindFreeSlot();
                _particles[slot] = new BolusParticle
                {
                    Active = true,
                    Kind = BolusParticleKind.LiquidStream,
                    InEsophagus = false,
                    AxialS = Mathf.Lerp(0.22f, 0.62f, (float)_rng.NextDouble()),
                    RadialOffset = Mathf.Lerp(0.45f, 0.78f, (float)_rng.NextDouble()),
                    AngleRad = (float)(_rng.NextDouble() * Mathf.PI * 2.0),
                    AngularVel = 0.5f,
                    Size = Mathf.Lerp(0.65f, 1.1f, (float)_rng.NextDouble()),
                    AgeSec = 0f,
                    MaxAgeSec = 4.5f,
                    Color = new Color(0.88f, 0.94f, 0.90f, 0.56f),
                    WorldRot = Quaternion.identity,
                };
            }
        }

        private void SpawnBasinBubble()
        {
            int slot = FindFreeSlot();
            _particles[slot] = new BolusParticle
            {
                Active = true,
                Kind = BolusParticleKind.Co2Bubble,
                InEsophagus = false,
                AxialS = Mathf.Lerp(0.16f, 0.56f, (float)_rng.NextDouble()),
                RadialOffset = Mathf.Lerp(0.10f, 0.55f, (float)_rng.NextDouble()),
                AngleRad = (float)(_rng.NextDouble() * Mathf.PI * 2.0),
                AngularVel = 0.4f,
                Size = Mathf.Lerp(0.45f, 1.05f, (float)_rng.NextDouble()),
                AgeSec = 0f,
                MaxAgeSec = 5.5f,
                Color = new Color(0.95f, 0.90f, 0.82f, 0.68f),
                WorldRot = Quaternion.identity,
            };
        }

        private int FindFreeSlot()
        {
            int oldestIdx = 0;
            float oldestAge = -1f;
            for (int i = 0; i < MaxParticles; i++)
            {
                if (!_particles[i].Active) return i;
                if (_particles[i].AgeSec > oldestAge)
                {
                    oldestAge = _particles[i].AgeSec;
                    oldestIdx = i;
                }
            }
            return oldestIdx;
        }

        private void StepParticles(float dt, float motionMul, out int solidCnt, out int chymeCnt, out int bubCnt)
        {
            solidCnt = 0;
            chymeCnt = 0;
            bubCnt = 0;

            for (int i = 0; i < MaxParticles; i++)
            {
                if (!_particles[i].Active) continue;
                ref var p = ref _particles[i];
                p.AgeSec += dt;
                if (p.AgeSec >= p.MaxAgeSec)
                {
                    p.Active = false;
                    continue;
                }

                if (p.InEsophagus)
                {
                    // Squeeze smoothly down the Esophagus through the dilating Cardia LES!
                    float fallSpeed = p.Kind == BolusParticleKind.LiquidStream ? 0.62f : 0.42f;
                    p.EsophU -= fallSpeed * dt;
                    Vector3 eCenter = _contract.EvaluateEsophagusPoint(Mathf.Max(0f, p.EsophU));
                    float spread = 0.045f * p.RadialOffset;
                    p.WorldPos = eCenter + new Vector3(Mathf.Cos(p.AngleRad) * spread, 0f, Mathf.Sin(p.AngleRad) * spread);
                    // Slight vertical squish elongation as it passes the Cardia sphincter!
                    float squish = p.EsophU < 0.25f ? 1.28f : 1.08f;
                    p.WorldScale = new Vector3(p.Size / Mathf.Sqrt(squish), p.Size * squish, p.Size / Mathf.Sqrt(squish));
                    if (p.EsophU <= 0f)
                    {
                        p.InEsophagus = false;
                        p.AxialS = 0.20f;
                    }
                }
                else
                {
                    // Inside Stomach -> Pylorus -> Duodenum!
                    float waveNear = Mathf.Exp(-Mathf.Pow((p.AxialS - _peristalsisWaveS) / 0.12f, 2f));
                    p.AngleRad += p.AngularVel * (0.4f + waveNear * 1.4f) * dt * motionMul;

                    if (p.Kind == BolusParticleKind.Co2Bubble)
                    {
                        // Buoyant bubbles float gently toward the horizontal fluid surface & drift toward Fundus/Antrum
                        p.AxialS = Mathf.Clamp(p.AxialS + Mathf.Sin(_timeSec + i) * 0.015f * dt, 0.08f, 0.68f);
                        var f = _contract.EvaluateCenterline(p.AxialS);
                        float rad = f.RadiusGL * 0.45f * p.RadialOffset;
                        Vector3 pos = f.Position + f.Greater * (Mathf.Cos(p.AngleRad) * rad) + f.Anterior * (Mathf.Sin(p.AngleRad) * rad);
                        // Float up right beneath/at the fluid surface
                        pos.y = Mathf.Lerp(pos.y, _smoothFluidY - 0.015f, 0.85f);
                        p.WorldPos = pos;
                        float fade = 1f - Mathf.Clamp01((p.AgeSec - (p.MaxAgeSec - 1.2f)) / 1.2f);
                        p.WorldScale = Vector3.one * (p.Size * fade);
                    }
                    else
                    {
                        // Gradual dissolution of solid food / rice into creamy chyme during grinding waves
                        if (p.Kind == BolusParticleKind.Solid || p.Kind == BolusParticleKind.Rice)
                        {
                            p.Dissolve = Mathf.Clamp01(p.Dissolve + dt * (0.032f + waveNear * 0.055f + _audioSmooth * 0.04f));
                            if (p.Dissolve >= 0.82f)
                            {
                                p.Kind = BolusParticleKind.Chyme;
                                p.Color = Color.Lerp(p.Color, new Color(0.79f, 0.68f, 0.50f, 0.94f), 0.7f);
                            }
                        }

                        // Propulsion toward Pylorus during peristaltic wave
                        float propel = (0.018f + waveNear * 0.075f + _smoothEmptyingFlow * 0.08f) * (0.5f + 0.5f * motionMul);
                        if (p.Kind == BolusParticleKind.LiquidStream) propel *= 1.6f;

                        // Antral retropulsion! Large unground solids bounce backward when Pylorus closes!
                        if (p.AxialS > 0.74f && p.AxialS < 0.845f)
                        {
                            bool blocked = (p.Kind == BolusParticleKind.Solid && p.Dissolve < 0.65f) || _smoothPylorusAperture < 0.40f;
                            if (blocked)
                            {
                                propel = -0.095f * (1f - _smoothPylorusAperture * 0.5f);
                            }
                        }

                        p.AxialS += propel * dt;
                        if (p.AxialS >= 0.985f)
                        {
                            p.Active = false;
                            continue;
                        }
                        p.AxialS = Mathf.Clamp(p.AxialS, 0.14f, 0.985f);

                        var f = _contract.EvaluateCenterline(p.AxialS);
                        // Settle gently toward lower Greater Curvature basin & fluid pool
                        float basinPull = p.AxialS < 0.68f ? 0.55f : 0.15f;
                        float rad = Mathf.Min(f.RadiusGL, f.RadiusAP) * 0.45f * p.RadialOffset;
                        Vector3 pos = f.Position
                            + f.Greater * (basinPull * f.RadiusGL * 0.55f + Mathf.Cos(p.AngleRad) * rad)
                            + f.Anterior * (Mathf.Sin(p.AngleRad) * rad);

                        // Keep heavy boluses resting smoothly inside/on the fluid basin
                        if (p.AxialS < 0.66f && pos.y > _smoothFluidY + 0.04f)
                        {
                            pos.y = Mathf.Lerp(pos.y, _smoothFluidY - 0.03f, 0.45f);
                        }
                        p.WorldPos = pos;

                        // Pyloric canal elongation as chyme squeezes into Duodenum!
                        float inPyl = Mathf.Exp(-Mathf.Pow((p.AxialS - 0.845f) / 0.035f, 2f));
                        float shrink = p.Kind == BolusParticleKind.LiquidStream
                            ? (1f - Mathf.Clamp01(p.AgeSec / p.MaxAgeSec))
                            : Mathf.Lerp(1f, 0.68f, p.Dissolve);
                        float sVal = p.Size * Mathf.Max(shrink, 0.25f);
                        p.WorldScale = new Vector3(sVal * (1f + inPyl * 0.35f), sVal * (1f - inPyl * 0.20f), sVal * (1f - inPyl * 0.20f));
                        p.WorldRot = Quaternion.Euler(p.AgeSec * 22f + i * 37f, p.AngleRad * Mathf.Rad2Deg, i * 19f);
                    }
                }

                if (p.Kind == BolusParticleKind.Solid || p.Kind == BolusParticleKind.Rice) solidCnt++;
                else if (p.Kind == BolusParticleKind.Chyme) chymeCnt++;
                else if (p.Kind == BolusParticleKind.Co2Bubble) bubCnt++;
            }
        }
    }
}
