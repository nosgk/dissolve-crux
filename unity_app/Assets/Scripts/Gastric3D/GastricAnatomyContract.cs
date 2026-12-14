using System;
using System.Collections.Generic;
using DissolveCrux.Core;
using UnityEngine;

namespace DissolveCrux.Gastric3D
{
    public enum GastricStation
    {
        Cardia = 0,
        Fundus = 1,
        Body = 2,
        Angulus = 3,
        Antrum = 4,
        Pylorus = 5,
        Duodenum = 6,
    }

    public enum GastricBodyZone
    {
        Upper = 0,
        Mid = 1,
        Lower = 2,
    }

    public enum GastricBodyWall
    {
        Panoramic = 0,
        Greater = 1,
        Lesser = 2,
        Anterior = 3,
        Posterior = 4,
    }

    public enum GastricDuodenumView
    {
        D1Bulb = 0,
        D2Kerckring = 1,
    }

    [Serializable]
    public sealed class AnatomyStationPoseDto
    {
        public float[] eye;
        public float[] target;
        public bool isRetroflexed;
        public bool scopeVisible;
        public float axialS;
    }

    [Serializable]
    public sealed class AnatomyStationsDto
    {
        public AnatomyStationPoseDto cardia;
        public AnatomyStationPoseDto fundus;
        public AnatomyStationPoseDto bodyUpper;
        public AnatomyStationPoseDto bodyMid;
        public AnatomyStationPoseDto bodyLower;
        public AnatomyStationPoseDto angulus;
        public AnatomyStationPoseDto antrum;
        public AnatomyStationPoseDto pylorus;
        public AnatomyStationPoseDto duodenumD1;
        public AnatomyStationPoseDto duodenumD2;
    }

    [Serializable]
    public sealed class CenterlineSampleDto
    {
        public float s;
        public float[] pos;
        public float[] tangent;
        public float[] greater;
        public float[] anterior;
        public float rGl;
        public float rAp;
    }

    [Serializable]
    public sealed class GastricAnatomyContractDto
    {
        public int version;
        public float unitsPerMeter;
        public float fluidBasinFloorY;
        public float fluidFastingY;
        public float fluidFullY;
        public float[] cardiaCenter;
        public float[] esophUpDir;
        public AnatomyStationsDto stations;
        public CenterlineSampleDto[] centerline;
    }

    public struct CenterlineFrame
    {
        public float S;
        public Vector3 Position;
        public Vector3 Tangent;
        public Vector3 Greater;
        public Vector3 Anterior;
        public float RadiusGL;
        public float RadiusAP;
    }

    public struct EndoscopeStationPose
    {
        public Vector3 Eye;
        public Vector3 Target;
        public bool IsRetroflexed;
        public bool ScopeVisible;
        public float AxialS;
    }

    /// <summary>
    /// Runtime loader and evaluator for the exact Blender-exported Unity-space Upper-GI anatomy contract.
    /// </summary>
    public sealed class GastricAnatomyContract
    {
        public float UnitsPerMeter { get; private set; } = 10f;
        public float FluidBasinFloorY { get; private set; } = -1.22f;
        public float FluidFastingY { get; private set; } = -0.98f;
        public float FluidFullY { get; private set; } = -0.70f;
        public Vector3 CardiaCenter { get; private set; } = new Vector3(0.34f, 0.05f, 0.07f);
        public Vector3 EsophUpDir { get; private set; } = new Vector3(-0.26f, 0.96f, 0.05f);

        private readonly List<CenterlineFrame> _samples = new List<CenterlineFrame>(65);
        private AnatomyStationsDto _stations;

        public static GastricAnatomyContract LoadFromStreamingAssets()
        {
            var contract = new GastricAnatomyContract();
            string json = StreamingAssetsHelper.ReadAllText("gastric_anatomy_contract.json");
            if (string.IsNullOrWhiteSpace(json))
            {
                Debug.LogWarning("[GastricAnatomyContract] Contract JSON missing; using built-in fallback.");
                contract.PopulateFallback();
                return contract;
            }

            try
            {
                var dto = JsonUtility.FromJson<GastricAnatomyContractDto>(json);
                if (dto != null && dto.centerline != null && dto.centerline.Length >= 2)
                {
                    contract.UnitsPerMeter = dto.unitsPerMeter > 0.1f ? dto.unitsPerMeter : 10f;
                    contract.FluidBasinFloorY = dto.fluidBasinFloorY;
                    contract.FluidFastingY = dto.fluidFastingY;
                    contract.FluidFullY = dto.fluidFullY;
                    contract.CardiaCenter = ToVec3(dto.cardiaCenter, contract.CardiaCenter);
                    contract.EsophUpDir = ToVec3(dto.esophUpDir, Vector3.up).normalized;
                    contract._stations = dto.stations;
                    contract._samples.Clear();
                    foreach (var c in dto.centerline)
                    {
                        contract._samples.Add(new CenterlineFrame
                        {
                            S = c.s,
                            Position = ToVec3(c.pos, Vector3.zero),
                            Tangent = ToVec3(c.tangent, Vector3.left).normalized,
                            Greater = ToVec3(c.greater, Vector3.down).normalized,
                            Anterior = ToVec3(c.anterior, Vector3.forward).normalized,
                            RadiusGL = Mathf.Max(c.rGl, 0.05f),
                            RadiusAP = Mathf.Max(c.rAp, 0.05f),
                        });
                    }
                    return contract;
                }
            }
            catch (Exception ex)
            {
                Debug.LogError($"[GastricAnatomyContract] JSON parse error: {ex.Message}");
            }

            contract.PopulateFallback();
            return contract;
        }

        private void PopulateFallback()
        {
            _samples.Clear();
            for (int i = 0; i <= 32; i++)
            {
                float s = i / 32f;
                _samples.Add(new CenterlineFrame
                {
                    S = s,
                    Position = new Vector3(Mathf.Lerp(0.8f, -1.2f, s), -0.4f + s * 0.6f, 0f),
                    Tangent = Vector3.left,
                    Greater = Vector3.down,
                    Anterior = Vector3.forward,
                    RadiusGL = 0.45f,
                    RadiusAP = 0.42f,
                });
            }
        }

        public CenterlineFrame EvaluateCenterline(float s)
        {
            if (_samples.Count == 0) PopulateFallback();
            s = Mathf.Clamp01(s);
            if (s <= _samples[0].S) return _samples[0];
            int last = _samples.Count - 1;
            if (s >= _samples[last].S) return _samples[last];

            int lo = 0, hi = last;
            while (hi - lo > 1)
            {
                int mid = (lo + hi) >> 1;
                if (_samples[mid].S <= s) lo = mid;
                else hi = mid;
            }

            var a = _samples[lo];
            var b = _samples[hi];
            float t = Mathf.InverseLerp(a.S, b.S, s);
            return new CenterlineFrame
            {
                S = s,
                Position = Vector3.Lerp(a.Position, b.Position, t),
                Tangent = Vector3.Slerp(a.Tangent, b.Tangent, t).normalized,
                Greater = Vector3.Slerp(a.Greater, b.Greater, t).normalized,
                Anterior = Vector3.Slerp(a.Anterior, b.Anterior, t).normalized,
                RadiusGL = Mathf.Lerp(a.RadiusGL, b.RadiusGL, t),
                RadiusAP = Mathf.Lerp(a.RadiusAP, b.RadiusAP, t),
            };
        }

        public Vector3 EvaluateEsophagusPoint(float esophU)
        {
            float u = Mathf.Clamp01(esophU);
            return CardiaCenter + EsophUpDir * (u * 0.72f);
        }

        public EndoscopeStationPose GetStationPose(
            GastricStation station,
            GastricBodyZone bodyZone = GastricBodyZone.Mid,
            GastricBodyWall bodyWall = GastricBodyWall.Panoramic,
            GastricDuodenumView duodView = GastricDuodenumView.D2Kerckring)
        {
            AnatomyStationPoseDto dto = null;
            if (_stations != null)
            {
                dto = station switch
                {
                    GastricStation.Cardia => _stations.cardia,
                    GastricStation.Fundus => _stations.fundus,
                    GastricStation.Body => bodyZone switch
                    {
                        GastricBodyZone.Upper => _stations.bodyUpper,
                        GastricBodyZone.Lower => _stations.bodyLower,
                        _ => _stations.bodyMid,
                    },
                    GastricStation.Angulus => _stations.angulus,
                    GastricStation.Antrum => _stations.antrum,
                    GastricStation.Pylorus => _stations.pylorus,
                    GastricStation.Duodenum => duodView == GastricDuodenumView.D1Bulb
                        ? _stations.duodenumD1
                        : _stations.duodenumD2,
                    _ => _stations.bodyMid,
                };
            }

            EndoscopeStationPose pose;
            if (dto != null && dto.eye != null && dto.target != null)
            {
                pose = new EndoscopeStationPose
                {
                    Eye = ToVec3(dto.eye, Vector3.zero),
                    Target = ToVec3(dto.target, Vector3.left),
                    IsRetroflexed = dto.isRetroflexed,
                    ScopeVisible = dto.scopeVisible,
                    AxialS = dto.axialS,
                };
            }
            else
            {
                var f = EvaluateCenterline(0.32f);
                pose = new EndoscopeStationPose
                {
                    Eye = f.Position,
                    Target = f.Position + f.Tangent * 0.45f,
                    IsRetroflexed = false,
                    ScopeVisible = false,
                    AxialS = 0.32f,
                };
            }

            // Apply 4-wall inspection offset cleanly on Gastric Body (Greater / Lesser / Anterior / Posterior)
            if (station == GastricStation.Body && bodyWall != GastricBodyWall.Panoramic)
            {
                var f = EvaluateCenterline(pose.AxialS);
                Vector3 wallDir = bodyWall switch
                {
                    GastricBodyWall.Greater => f.Greater,
                    GastricBodyWall.Lesser => -f.Greater,
                    GastricBodyWall.Anterior => f.Anterior,
                    GastricBodyWall.Posterior => -f.Anterior,
                    _ => Vector3.zero,
                };
                // Pull slightly away from inspected wall & pan gaze organically onto that wall's rugae
                pose.Eye -= wallDir * 0.08f;
                pose.Target = Vector3.Lerp(pose.Target, f.Position + wallDir * 0.42f + f.Tangent * 0.28f, 0.72f);
            }

            return pose;
        }

        private static Vector3 ToVec3(float[] arr, Vector3 fallback)
        {
            if (arr == null || arr.Length < 3) return fallback;
            return new Vector3(arr[0], arr[1], arr[2]);
        }
    }
}
