using System;
using System.Collections.Generic;
using System.Linq;
using DissolveCrux.Audio;
using DissolveCrux.Gastric3D;
using UnityEngine;
using UnityEngine.UIElements;

namespace DissolveCrux.UI
{
    public enum StudioTab { Presets = 0, SpatialStudio = 1, Library = 2, Settings = 3 }

    /// <summary>
    /// Complete Unity 6 UI Toolkit runtime interface for DissolveCrux:
    ///   - Responsive Landscape 3-Column Console & Portrait Deck
    ///   - 4 Full Workspaces (Presets, Spatial Studio + 3D Gastric Endoscopy, Sound Library, Settings)
    ///   - Edge-to-Edge Fullscreen Living Gastroscopy & Interactive Digestion Console (v1.0 aesthetic!)
    ///   - All 20 ASMR DSP Filter Picker, Live Painter2D Knobs, Stereo L/R Meters, Sleep Timer & Touch Lock!
    /// </summary>
    [RequireComponent(typeof(UIDocument))]
    public sealed class DissolveStudioUI : MonoBehaviour
    {
        public DissolveStudioController studio;
        public GastricEndoscopyDirector endoscopy;
        public StyleSheet studioStyleSheet;

        private UIDocument _uiDoc;
        private VisualElement _root;
        private VisualElement _workspaceHost;
        private VisualElement _fullscreenOverlay;
        private VisualElement _modalBackdrop;

        // Top bar refs
        private Label _brandTitle;
        private Label _statusPill;
        private readonly Button[] _tabButtons = new Button[4];

        // Live updating refs (updated cleanly at ~15-30 Hz without rebuilding UI tree!)
        private StereoChannelMeterElement _meterL;
        private StereoChannelMeterElement _meterR;
        private Label _trimLabelL;
        private Label _trimLabelR;
        private GastricViewportElement _inlineViewport;
        private GastricViewportElement _fsViewport;
        private Button _playPauseBtn;
        private Label _masterVolLabel;
        private Label _sleepDockLabel;
        private Button _orientBtn;
        private Button _touchLockBtn;
        private Label _inlineStatusStrip;

        // Fullscreen live telemetry labels
        private Label _fsHeaderSub;
        private Label _fsPhaseBadge;
        private Label _fsVolValue;
        private VisualElement _fsVolFill;
        private Label _fsChymeValue;
        private VisualElement _fsChymeFill;
        private Label _fsContentsText;
        private Label _fsAcidVal;
        private Label _fsAcidSub;
        private Label _fsEmptyVal;
        private Label _fsEmptySub;
        private Label _fsPressVal;
        private Label _fsPressSub;
        private Label _fsAudioVal;
        private Label _fsAudioSub;
        private Label _fsPhVal;
        private Label _fsHrVal;
        private Label _fsBolusVal;
        private Label _fsTravelLabel;

        // Active UI state
        private StudioTab _activeTab = StudioTab.SpatialStudio;
        private StudioSoundCategory _libraryCategory = StudioSoundCategory.All;
        private bool _isFullscreen;
        private bool _touchLocked;
        private bool _isPortrait;
        private float _hudRefreshAccum;

        private void OnEnable()
        {
            _uiDoc = GetComponent<UIDocument>();
            if (studio != null) studio.OnStateChanged += HandleStudioStateChanged;
            BuildRootShell();
            RebuildActiveWorkspace();
        }

        private void OnDisable()
        {
            if (studio != null) studio.OnStateChanged -= HandleStudioStateChanged;
        }

        private void HandleStudioStateChanged()
        {
            ApplyThemeClasses();
            UpdateTransportDock();
            RebuildActiveWorkspace();
            if (_isFullscreen) BuildFullscreenOverlay();
        }

        private void Update()
        {
            if (_root == null || studio == null) return;

            bool nowPortrait = Screen.height > Screen.width;
            if (nowPortrait != _isPortrait)
            {
                _isPortrait = nowPortrait;
                ApplyResponsiveClasses();
            }

            // Live 30Hz meters + RenderTexture binding + 6Hz clinical telemetry text updates
            var tel = studio.Telemetry;
            _meterL?.SetMeterData(tel.RmsL, tel.PeakL, tel.ScopeL);
            _meterR?.SetMeterData(tel.RmsR, tel.PeakR, tel.ScopeR);

            if (endoscopy != null && endoscopy.OutputRenderTexture != null)
            {
                _inlineViewport?.BindRenderTexture(endoscopy.OutputRenderTexture);
                _fsViewport?.BindRenderTexture(endoscopy.OutputRenderTexture);
            }

            _hudRefreshAccum += Time.deltaTime;
            if (_hudRefreshAccum >= 0.14f)
            {
                _hudRefreshAccum = 0f;
                RefreshLiveClinicalHud();
            }
        }

        // -------------------------------------------------------------------
        // Root Shell (Top Bar + Workspace Host + Bottom Transport Dock)
        // -------------------------------------------------------------------

        private void BuildRootShell()
        {
            var docRoot = _uiDoc.rootVisualElement;
            docRoot.Clear();
            if (studioStyleSheet != null) docRoot.styleSheets.Add(studioStyleSheet);

            _root = new VisualElement();
            _root.AddToClassList("studio-root");
            RuntimeCjkFontHelper.ApplyCjkFont(_root);
            docRoot.Add(_root);

            // 1) Top Bar
            var topBar = new VisualElement();
            topBar.AddToClassList("top-bar");
            _root.Add(topBar);

            var brand = new VisualElement();
            brand.AddToClassList("brand-group");
            _brandTitle = new Label("M 溶响 ASMR 3D");
            _brandTitle.AddToClassList("brand-title");
            _statusPill = new Label("● 离线引擎就绪");
            _statusPill.AddToClassList("status-pill");
            brand.Add(_brandTitle);
            brand.Add(_statusPill);
            topBar.Add(brand);

            var tabStrip = new VisualElement();
            tabStrip.AddToClassList("tab-strip");
            string[] tabNamesZh = { "预设", "混响空间", "音源库", "设置" };
            for (int i = 0; i < 4; i++)
            {
                int idx = i;
                var tb = new Button(() => SwitchTab((StudioTab)idx)) { text = tabNamesZh[i] };
                tb.AddToClassList("tab-btn");
                _tabButtons[i] = tb;
                tabStrip.Add(tb);
            }
            topBar.Add(tabStrip);

            var rightTools = new VisualElement();
            rightTools.AddToClassList("icon-actions");
            var rndBtn = new Button(() => studio?.RandomizeActiveSoundscape()) { text = "✦ 随机" };
            rndBtn.AddToClassList("tool-btn"); rndBtn.AddToClassList("accent-teal");
            var addSndBtn = new Button(() => SwitchTab(StudioTab.Library)) { text = "+ 音源" };
            addSndBtn.AddToClassList("tool-btn"); addSndBtn.AddToClassList("accent-gold");
            var sleepBtn = new Button(ShowSleepTimerModal) { text = "☾ 定时" };
            sleepBtn.AddToClassList("tool-btn");
            var fsQuickBtn = new Button(EnterFullscreenGastro) { text = "⛶ 全屏胃镜" };
            fsQuickBtn.AddToClassList("tool-btn"); fsQuickBtn.AddToClassList("accent-rose");
            rightTools.Add(rndBtn);
            rightTools.Add(addSndBtn);
            rightTools.Add(sleepBtn);
            rightTools.Add(fsQuickBtn);
            topBar.Add(rightTools);

            // 2) Workspace Host
            _workspaceHost = new VisualElement();
            _workspaceHost.AddToClassList("workspace-host");
            _root.Add(_workspaceHost);

            // 3) Bottom Master Transport Dock
            var dock = new VisualElement();
            dock.AddToClassList("transport-dock");
            _root.Add(dock);

            var volGroup = new VisualElement();
            volGroup.style.flexDirection = FlexDirection.Row;
            volGroup.style.alignItems = Align.Center;
            volGroup.style.width = 240;
            _masterVolLabel = new Label("主音量 85%");
            _masterVolLabel.style.fontSize = 12;
            _masterVolLabel.style.width = 82;
            var volSlider = new Slider(0f, 1f) { value = studio?.Scene?.masterVolume ?? 0.85f };
            volSlider.style.flexGrow = 1;
            volSlider.RegisterValueChangedCallback(e =>
            {
                studio?.SetMasterVolume(e.newValue);
                _masterVolLabel.text = studio != null && !studio.IsChinese
                    ? $"Master {Mathf.RoundToInt(e.newValue * 100f)}%"
                    : $"主音量 {Mathf.RoundToInt(e.newValue * 100f)}%";
            });
            volGroup.Add(_masterVolLabel);
            volGroup.Add(volSlider);
            dock.Add(volGroup);

            var centerTransport = new VisualElement();
            centerTransport.style.flexDirection = FlexDirection.Row;
            centerTransport.style.alignItems = Align.Center;
            var prevBtn = new Button(() => studio?.SelectPreset(studio.ActivePresetIndex - 1)) { text = "⏮" };
            prevBtn.AddToClassList("tool-btn");
            _playPauseBtn = new Button(() => studio?.TogglePlayPause()) { text = "▶  播放 / 暂停 / 循环" };
            _playPauseBtn.AddToClassList("play-primary-btn");
            _playPauseBtn.style.marginLeft = 8; _playPauseBtn.style.marginRight = 8;
            var nextBtn = new Button(() => studio?.SelectPreset(studio.ActivePresetIndex + 1)) { text = "⏭" };
            nextBtn.AddToClassList("tool-btn");
            centerTransport.Add(prevBtn);
            centerTransport.Add(_playPauseBtn);
            centerTransport.Add(nextBtn);
            dock.Add(centerTransport);

            var rightDock = new VisualElement();
            rightDock.style.flexDirection = FlexDirection.Row;
            rightDock.style.alignItems = Align.Center;
            _sleepDockLabel = new Label("定时未开启");
            _sleepDockLabel.AddToClassList("sub-caption");
            _sleepDockLabel.style.marginRight = 8;
            _touchLockBtn = new Button(ToggleTouchLock) { text = "防误触" };
            _touchLockBtn.AddToClassList("tool-btn");
            _orientBtn = new Button(CycleOrientation) { text = "方向 · AUTO" };
            _orientBtn.AddToClassList("tool-btn");
            rightDock.Add(_sleepDockLabel);
            rightDock.Add(_touchLockBtn);
            rightDock.Add(_orientBtn);
            dock.Add(rightDock);

            ApplyThemeClasses();
            ApplyResponsiveClasses();
            UpdateTransportDock();
        }

        private void SwitchTab(StudioTab tab)
        {
            _activeTab = tab;
            RebuildActiveWorkspace();
        }

        private void ApplyThemeClasses()
        {
            if (_root == null || studio == null) return;
            _root.EnableInClassList("oled-black", studio.Settings.oledPureBlack);
            bool zh = studio.IsChinese;
            _brandTitle.text = zh ? "M 溶响 ASMR 3D" : "M Dissolve ASMR 3D";
            _statusPill.text = "● " + (studio.StatusBanner ?? (zh ? "离线引擎就绪" : "Offline Ready"));
            string[] names = zh
                ? new[] { "预设", "混响空间", "音源库", "设置" }
                : new[] { "Presets", "Spatial", "Library", "Settings" };
            for (int i = 0; i < 4; i++)
            {
                _tabButtons[i].text = names[i];
                _tabButtons[i].EnableInClassList("active", (int)_activeTab == i);
            }
        }

        private void ApplyResponsiveClasses()
        {
            _workspaceHost?.EnableInClassList("portrait-mode", _isPortrait);
            _fullscreenOverlay?.EnableInClassList("portrait-mode", _isPortrait);
        }

        private void UpdateTransportDock()
        {
            if (studio == null || _playPauseBtn == null) return;
            bool zh = studio.IsChinese;
            _playPauseBtn.EnableInClassList("playing", studio.IsPlaying);
            _playPauseBtn.text = studio.IsPlaying
                ? (zh ? "⏸  正在播放 · 点击暂停" : "⏸  Playing · Pause")
                : (zh ? "▶  播放 / 暂停 / 循环" : "▶  Play / Pause / Loop");
            int pct = Mathf.RoundToInt((studio.Scene?.masterVolume ?? 0.85f) * 100f);
            _masterVolLabel.text = zh ? $"主音量 {pct}%" : $"Master {pct}%";
            string orientTxt = (StudioOrientationMode)studio.Settings.orientationMode switch
            {
                StudioOrientationMode.Landscape => zh ? "横屏" : "LAND",
                StudioOrientationMode.Portrait => zh ? "竖屏" : "PORT",
                _ => "AUTO",
            };
            _orientBtn.text = (zh ? "全局切换 · " : "Orient · ") + orientTxt;
        }

        // -------------------------------------------------------------------
        // Active Workspace Builders
        // -------------------------------------------------------------------

        private void RebuildActiveWorkspace()
        {
            if (_workspaceHost == null || studio == null) return;
            _workspaceHost.Clear();
            _meterL = null; _meterR = null; _inlineViewport = null;
            ApplyThemeClasses();

            switch (_activeTab)
            {
                case StudioTab.Presets: BuildPresetsWorkspace(); break;
                case StudioTab.Library: BuildLibraryWorkspace(); break;
                case StudioTab.Settings: BuildSettingsWorkspace(); break;
                default: BuildSpatialStudioWorkspace(); break;
            }
        }

        private void BuildSpatialStudioWorkspace()
        {
            bool zh = studio.IsChinese;
            var sc = studio.Scene?.ResolveSelectedSoundscape();

            // Left Channel Column (L Output + Stereo Lock + Trim Slider + Live VU/Oscilloscope)
            var leftCol = new VisualElement();
            leftCol.AddToClassList("panel-card");
            leftCol.AddToClassList("side-channel-col");
            var lHead = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, marginBottom = 6 } };
            var lLbl = new Label(zh ? "L 左声道" : "L Output") { style = { color = new Color(0.36f, 0.85f, 0.72f), unityFontStyleAndWeight = FontStyle.Bold } };
            var lockBtn = new Button(() => studio.SetStereoBalance(!studio.Settings.stereoLocked, studio.Settings.leftTrimDb, studio.Settings.rightTrimDb))
            {
                text = studio.Settings.stereoLocked ? (zh ? "双声道锁定" : "Linked") : (zh ? "独立声道" : "Split")
            };
            lockBtn.AddToClassList("chip-btn");
            if (studio.Settings.stereoLocked) lockBtn.AddToClassList("selected");
            lHead.Add(lLbl); lHead.Add(lockBtn);
            leftCol.Add(lHead);

            _trimLabelL = new Label($"{studio.Settings.leftTrimDb:+0.0;-0.0;0.0} dB");
            _trimLabelL.AddToClassList("sub-caption");
            var lSlider = new Slider(-18f, 6f) { value = studio.Settings.leftTrimDb };
            lSlider.RegisterValueChangedCallback(e =>
            {
                studio.SetStereoBalance(studio.Settings.stereoLocked, e.newValue, studio.Settings.rightTrimDb);
                _trimLabelL.text = $"{e.newValue:+0.0;-0.0;0.0} dB";
            });
            leftCol.Add(_trimLabelL); leftCol.Add(lSlider);
            _meterL = new StereoChannelMeterElement(new Color(0.28f, 0.86f, 0.72f, 1f));
            leftCol.Add(_meterL);
            _workspaceHost.Add(leftCol);

            // Center Scrollable Rack Column (Filters + 1:1 Gastric Endoscopy + Knobs + Active Tracks)
            var centerScroll = new ScrollView(ScrollViewMode.Vertical);
            centerScroll.AddToClassList("panel-card");
            centerScroll.AddToClassList("center-rack-col");
            _workspaceHost.Add(centerScroll);

            // Soundscape layer strip
            var layerRow = new VisualElement();
            layerRow.AddToClassList("chip-row");
            if (studio.Scene != null)
            {
                foreach (var layer in studio.Scene.soundscapes)
                {
                    var captured = layer;
                    var lb = new Button(() =>
                    {
                        studio.Scene.selectedSoundscapeId = captured.id;
                        studio.UpdateSceneTopology(studio.Scene);
                    })
                    { text = captured.name };
                    lb.AddToClassList("chip-btn");
                    if (sc != null && captured.id == sc.id) lb.AddToClassList("selected");
                    layerRow.Add(lb);
                }
                var addL = new Button(() => studio.AddNewSoundscapeLayer()) { text = zh ? "+ 声景层" : "+ Layer" };
                addL.AddToClassList("chip-btn");
                var mixMode = new Button(() =>
                {
                    studio.Scene.multiLayerMixEnabled = !studio.Scene.multiLayerMixEnabled;
                    studio.UpdateSceneTopology(studio.Scene);
                })
                {
                    text = studio.Scene.multiLayerMixEnabled ? (zh ? "多层并行" : "Multi-Layer") : (zh ? "单层独播" : "Single Layer")
                };
                mixMode.AddToClassList("chip-btn");
                if (studio.Scene.multiLayerMixEnabled) mixMode.AddToClassList("sub-selected");
                layerRow.Add(addL);
                layerRow.Add(mixMode);
            }
            centerScroll.Add(layerRow);

            // Filter chain strip
            var filterRow = new VisualElement();
            filterRow.AddToClassList("chip-row");
            FilterNodeState selFilter = sc?.ResolveSelectedFilter();
            if (sc != null)
            {
                foreach (var flt in sc.filters)
                {
                    var cf = flt;
                    var desc = DissolveFilterCatalog.Find(cf.filterType);
                    var fb = new Button(() =>
                    {
                        sc.selectedFilterId = cf.id;
                        RebuildActiveWorkspace();
                    })
                    { text = (cf.active ? "● " : "○ ") + (zh ? desc.SlotZh : desc.SlotEn) };
                    fb.AddToClassList("chip-btn");
                    if (selFilter != null && cf.id == selFilter.id) fb.AddToClassList("selected");
                    filterRow.Add(fb);
                }
                var addFxBtn = new Button(ShowAddFilterModal) { text = "+ ASMR FX" };
                addFxBtn.AddToClassList("chip-btn"); addFxBtn.AddToClassList("selected");
                filterRow.Add(addFxBtn);

                if (selFilter != null)
                {
                    var togBtn = new Button(() =>
                    {
                        selFilter.active = !selFilter.active;
                        studio.UpdateFilterParametersFast(selFilter);
                    })
                    { text = selFilter.active ? (zh ? "开关:开" : "ON") : (zh ? "开关:关" : "OFF") };
                    togBtn.AddToClassList("chip-btn");
                    var delBtn = new Button(() => studio.RemoveFilterFromActiveLayer(selFilter.id)) { text = "✕" };
                    delBtn.AddToClassList("chip-btn");
                    filterRow.Add(togBtn);
                    filterRow.Add(delBtn);
                }
            }
            centerScroll.Add(filterRow);

            // Embedded 1:1 Living Gastric Endoscopy Monitor Card!
            BuildInlineGastricCard(centerScroll, zh);

            // 4 Painter2D Rotary Knobs for the Selected DSP Filter!
            if (selFilter != null)
            {
                var desc = DissolveFilterCatalog.Find(selFilter.filterType);
                var knobsRow = new VisualElement();
                knobsRow.AddToClassList("knobs-row");
                Color[] knobCols =
                {
                    new Color(0.28f, 0.85f, 0.72f, 1f),
                    new Color(0.90f, 0.72f, 0.36f, 1f),
                    new Color(0.86f, 0.68f, 0.38f, 1f),
                    new Color(0.88f, 0.78f, 0.56f, 1f),
                };
                for (int i = 0; i < desc.Params.Length; i++)
                {
                    int pi = i;
                    var spec = desc.Params[i];
                    float cur = pi == 0 ? selFilter.p0 : (pi == 1 ? selFilter.p1 : (pi == 2 ? selFilter.p2 : selFilter.p3));
                    var knob = new StudioRotaryKnob();
                    knob.Configure(zh ? spec.LabelZh : spec.LabelEn, spec.LabelEn, spec.Min, spec.Max, spec.DefaultVal, cur, spec.Unit, spec.IsPercent, knobCols[pi % knobCols.Length]);
                    knob.ValueChanged += v =>
                    {
                        if (pi == 0) selFilter.p0 = v;
                        else if (pi == 1) selFilter.p1 = v;
                        else if (pi == 2) selFilter.p2 = v;
                        else selFilter.p3 = v;
                        studio.UpdateFilterParametersFast(selFilter);
                    };
                    knobsRow.Add(knob);
                }
                centerScroll.Add(knobsRow);
            }

            // Mounted Sound Tracks & Selected Source Editor
            if (sc != null)
            {
                var trkHead = new Label(zh ? $"当前挂载音源轨道 ({sc.sources.Count})" : $"Mounted Tracks ({sc.sources.Count})");
                trkHead.AddToClassList("section-heading");
                centerScroll.Add(trkHead);

                var selSrc = sc.ResolveSelectedSource();
                foreach (var trk in sc.sources)
                {
                    var ct = trk;
                    var card = new VisualElement();
                    card.AddToClassList("track-card");
                    if (selSrc != null && ct.id == selSrc.id) card.AddToClassList("selected");

                    var row = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center } };
                    var titleBtn = new Button(() => { sc.selectedSourceId = ct.id; RebuildActiveWorkspace(); })
                    {
                        text = $"{ct.name}  [{(ct.isInterval ? (zh ? "随机" : "RND") : (zh ? "循环" : "LOOP"))}]",
                        style = { backgroundColor = Color.clear, borderTopWidth = 0, borderBottomWidth = 0, borderLeftWidth = 0, borderRightWidth = 0, color = Color.white, unityFontStyleAndWeight = FontStyle.Bold }
                    };

                    var btns = new VisualElement { style = { flexDirection = FlexDirection.Row } };
                    var mBtn = new Button(() => { ct.muted = !ct.muted; studio.UpdateTrackParametersFast(sc, ct); }) { text = "M" };
                    mBtn.AddToClassList("chip-btn"); if (ct.muted) mBtn.AddToClassList("station-selected");
                    var sBtn = new Button(() => { ct.soloed = !ct.soloed; studio.UpdateTrackParametersFast(sc, ct); }) { text = "S" };
                    sBtn.AddToClassList("chip-btn"); if (ct.soloed) sBtn.AddToClassList("selected");
                    var delT = new Button(() =>
                    {
                        sc.sources.RemoveAll(x => x.id == ct.id);
                        studio.UpdateSceneTopology(studio.Scene);
                    })
                    { text = "✕" };
                    delT.AddToClassList("chip-btn");
                    btns.Add(mBtn); btns.Add(sBtn); btns.Add(delT);

                    row.Add(titleBtn); row.Add(btns);
                    card.Add(row);

                    // Volume + Pitch sliders right on selected track (and volume on all tracks)
                    var volRow = new VisualElement { style = { flexDirection = FlexDirection.Row, alignItems = Align.Center, marginTop = 4 } };
                    volRow.Add(new Label(zh ? "音量" : "Vol") { style = { width = 44, fontSize = 11, color = new Color(0.6f, 0.65f, 0.72f) } });
                    var vSl = new Slider(0f, 1.4f) { value = ct.volume, style = { flexGrow = 1 } };
                    vSl.RegisterValueChangedCallback(e => { ct.volume = e.newValue; studio.UpdateTrackParametersFast(sc, ct); });
                    volRow.Add(vSl);
                    card.Add(volRow);

                    if (selSrc != null && ct.id == selSrc.id)
                    {
                        var pitchRow = new VisualElement { style = { flexDirection = FlexDirection.Row, alignItems = Align.Center, marginTop = 4 } };
                        pitchRow.Add(new Label(zh ? "音调" : "Pitch") { style = { width = 44, fontSize = 11, color = new Color(0.6f, 0.65f, 0.72f) } });
                        var pSl = new Slider(0.4f, 1.6f) { value = ct.pitch, style = { flexGrow = 1 } };
                        pSl.RegisterValueChangedCallback(e => { ct.pitch = e.newValue; studio.UpdateTrackParametersFast(sc, ct); });
                        pitchRow.Add(pSl);
                        card.Add(pitchRow);

                        if (ct.isInterval)
                        {
                            var intRow = new VisualElement { style = { flexDirection = FlexDirection.Row, alignItems = Align.Center, marginTop = 4 } };
                            intRow.Add(new Label(zh ? "间隔(s)" : "Int(s)") { style = { width = 48, fontSize = 11, color = new Color(0.6f, 0.65f, 0.72f) } });
                            var iSl = new Slider(1f, 20f) { value = ct.intervalMaxSec, style = { flexGrow = 1 } };
                            iSl.RegisterValueChangedCallback(e =>
                            {
                                ct.intervalMaxSec = e.newValue;
                                ct.intervalMinSec = Mathf.Min(ct.intervalMinSec, e.newValue * 0.7f);
                                studio.UpdateTrackParametersFast(sc, ct);
                            });
                            intRow.Add(iSl);
                            card.Add(intRow);
                        }
                    }

                    centerScroll.Add(card);
                }
            }

            // Right Channel Column (R Output + Reset Trim + Live VU/Oscilloscope)
            var rightCol = new VisualElement();
            rightCol.AddToClassList("panel-card");
            rightCol.AddToClassList("side-channel-col");
            var rHead = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, marginBottom = 6 } };
            var rLbl = new Label(zh ? "R 右声道" : "R Output") { style = { color = new Color(0.90f, 0.54f, 0.56f), unityFontStyleAndWeight = FontStyle.Bold } };
            var resetTrim = new Button(() => studio.SetStereoBalance(studio.Settings.stereoLocked, 0f, 0f)) { text = "↺" };
            resetTrim.AddToClassList("chip-btn");
            rHead.Add(rLbl); rHead.Add(resetTrim);
            rightCol.Add(rHead);

            _trimLabelR = new Label($"{studio.Settings.rightTrimDb:+0.0;-0.0;0.0} dB");
            _trimLabelR.AddToClassList("sub-caption");
            var rSlider = new Slider(-18f, 6f) { value = studio.Settings.rightTrimDb };
            rSlider.RegisterValueChangedCallback(e =>
            {
                studio.SetStereoBalance(studio.Settings.stereoLocked, studio.Settings.stereoLocked ? e.newValue : studio.Settings.leftTrimDb, e.newValue);
                _trimLabelR.text = $"{e.newValue:+0.0;-0.0;0.0} dB";
            });
            rightCol.Add(_trimLabelR); rightCol.Add(rSlider);
            _meterR = new StereoChannelMeterElement(new Color(0.88f, 0.54f, 0.56f, 1f));
            rightCol.Add(_meterR);
            _workspaceHost.Add(rightCol);
        }

        private void BuildInlineGastricCard(VisualElement parent, bool zh)
        {
            var card = new VisualElement();
            card.AddToClassList("gastric-inline-card");

            // 7 Station selector bar + Auto-Tour
            var stBar = new VisualElement();
            stBar.AddToClassList("chip-row");
            stBar.style.width = Length.Percent(100);
            stBar.style.justifyContent = Justify.SpaceBetween;

            var pills = new VisualElement();
            pills.style.flexDirection = FlexDirection.Row;
            pills.style.flexWrap = Wrap.Wrap;
            for (int i = 0; i < 7; i++)
            {
                var st = (GastricStation)i;
                var sb = new Button(() =>
                {
                    endoscopy?.SelectStation(st);
                    RebuildActiveWorkspace();
                })
                { text = DissolveLocalization.StationName(st, zh) };
                sb.AddToClassList("chip-btn");
                if (endoscopy != null && endoscopy.ActiveStation == st) sb.AddToClassList("station-selected");
                pills.Add(sb);
            }
            stBar.Add(pills);

            var tourBtn = new Button(() => { endoscopy?.ToggleAutoTour(); RebuildActiveWorkspace(); }) { text = zh ? "巡检" : "Tour" };
            tourBtn.AddToClassList("chip-btn");
            if (endoscopy != null && endoscopy.AutoTourEnabled) tourBtn.AddToClassList("sub-selected");
            stBar.Add(tourBtn);
            card.Add(stBar);

            // Body Zone & 4-Wall sub-bar when Body is active
            if (endoscopy != null && endoscopy.ActiveStation == GastricStation.Body)
            {
                var subBar = new VisualElement();
                subBar.AddToClassList("chip-row");
                subBar.style.width = Length.Percent(100);
                for (int z = 0; z < 3; z++)
                {
                    var zone = (GastricBodyZone)z;
                    var zb = new Button(() => { endoscopy.SetBodyZone(zone); RebuildActiveWorkspace(); }) { text = DissolveLocalization.BodyZoneLabel(zone, zh) };
                    zb.AddToClassList("chip-btn");
                    if (endoscopy.BodyZone == zone) zb.AddToClassList("station-selected");
                    subBar.Add(zb);
                }
                for (int w = 0; w < 5; w++)
                {
                    var wall = (GastricBodyWall)w;
                    var wb = new Button(() => { endoscopy.SetBodyWall(wall); RebuildActiveWorkspace(); }) { text = DissolveLocalization.BodyWallLabel(wall, zh) };
                    wb.AddToClassList("chip-btn");
                    if (endoscopy.BodyWall == wall) wb.AddToClassList("sub-selected");
                    subBar.Add(wb);
                }
                card.Add(subBar);
            }
            else if (endoscopy != null && endoscopy.ActiveStation == GastricStation.Duodenum)
            {
                var dBar = new VisualElement();
                dBar.AddToClassList("chip-row");
                dBar.style.width = Length.Percent(100);
                var d1 = new Button(() => { endoscopy.SetDuodenumView(GastricDuodenumView.D1Bulb); RebuildActiveWorkspace(); }) { text = "D1 球部" };
                var d2 = new Button(() => { endoscopy.SetDuodenumView(GastricDuodenumView.D2Kerckring); RebuildActiveWorkspace(); }) { text = "D2 环状皱襞" };
                d1.AddToClassList("chip-btn"); d2.AddToClassList("chip-btn");
                if (endoscopy.DuodenumView == GastricDuodenumView.D1Bulb) d1.AddToClassList("sub-selected");
                else d2.AddToClassList("sub-selected");
                dBar.Add(d1); dBar.Add(d2);
                card.Add(dBar);
            }

            // 1:1 Square Clinical Endoscope Viewport
            _inlineViewport = new GastricViewportElement(false);
            _inlineViewport.Dragged += (dy, dp) => endoscopy?.AddDragLook(dy, dp);
            _inlineViewport.ResetRequested += () => endoscopy?.ResetFreeCameraOffsets();
            if (endoscopy != null && endoscopy.OutputRenderTexture != null)
                _inlineViewport.BindRenderTexture(endoscopy.OutputRenderTexture);
            card.Add(_inlineViewport);

            // Footer clinical telemetry + Fullscreen expand trigger
            var foot = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, width = Length.Percent(100), marginTop = 6 } };
            _inlineStatusStrip = new Label(zh ? "● 空腹清亮 ~25 mL · 黏膜屏障 pH ~6.8 · 腔内压 9 mmHg" : "● Fasting ~25 mL · Barrier pH ~6.8 · 9 mmHg");
            _inlineStatusStrip.style.fontSize = 11;
            _inlineStatusStrip.style.color = new Color(0.55f, 0.78f, 0.86f);

            var footBtns = new VisualElement { style = { flexDirection = FlexDirection.Row } };
            var quickFeed = new Button(() => { endoscopy?.TriggerDigestionAction(GastricIngestAction.EatFood); EnterFullscreenGastro(); }) { text = zh ? "Ψ 消化互动" : "Ψ Digest" };
            quickFeed.AddToClassList("tool-btn"); quickFeed.AddToClassList("accent-rose");
            var fsBtn = new Button(EnterFullscreenGastro) { text = zh ? "⛶ 全屏" : "⛶ Fullscreen" };
            fsBtn.AddToClassList("tool-btn"); fsBtn.AddToClassList("accent-teal");
            footBtns.Add(quickFeed); footBtns.Add(fsBtn);

            foot.Add(_inlineStatusStrip);
            foot.Add(footBtns);
            card.Add(foot);
            parent.Add(card);
        }

        // -------------------------------------------------------------------
        // Fullscreen Living Gastroscopy & Interactive Digestion Console
        // -------------------------------------------------------------------

        public void EnterFullscreenGastro()
        {
            _isFullscreen = true;
            BuildFullscreenOverlay();
        }

        public void ExitFullscreenGastro()
        {
            _isFullscreen = false;
            if (_fullscreenOverlay != null)
            {
                _fullscreenOverlay.RemoveFromHierarchy();
                _fullscreenOverlay = null;
                _fsViewport = null;
            }
        }

        private void BuildFullscreenOverlay()
        {
            if (_fullscreenOverlay != null) _fullscreenOverlay.RemoveFromHierarchy();
            bool zh = studio.IsChinese;

            _fullscreenOverlay = new VisualElement();
            _fullscreenOverlay.AddToClassList("fullscreen-overlay");
            if (_isPortrait) _fullscreenOverlay.AddToClassList("portrait-mode");
            _root.Add(_fullscreenOverlay);

            // LEFT PANE: Station Controls + Large 1:1 Clinical Endoscope Viewport
            var left = new VisualElement();
            left.AddToClassList("fs-left-pane");
            _fullscreenOverlay.Add(left);

            var stRow = new VisualElement();
            stRow.AddToClassList("chip-row");
            stRow.style.justifyContent = Justify.SpaceBetween;
            var pills = new VisualElement { style = { flexDirection = FlexDirection.Row, flexWrap = Wrap.Wrap } };
            for (int i = 0; i < 7; i++)
            {
                var st = (GastricStation)i;
                var b = new Button(() => { endoscopy?.SelectStation(st); BuildFullscreenOverlay(); }) { text = DissolveLocalization.StationName(st, zh) };
                b.AddToClassList("chip-btn");
                if (endoscopy != null && endoscopy.ActiveStation == st) b.AddToClassList("station-selected");
                pills.Add(b);
            }
            var tour = new Button(() => { endoscopy?.ToggleAutoTour(); BuildFullscreenOverlay(); }) { text = zh ? "巡检" : "Tour" };
            tour.AddToClassList("chip-btn");
            if (endoscopy != null && endoscopy.AutoTourEnabled) tour.AddToClassList("sub-selected");
            stRow.Add(pills); stRow.Add(tour);
            left.Add(stRow);

            if (endoscopy != null && endoscopy.ActiveStation == GastricStation.Body)
            {
                var subRow = new VisualElement();
                subRow.AddToClassList("chip-row");
                for (int z = 0; z < 3; z++)
                {
                    var zone = (GastricBodyZone)z;
                    var zb = new Button(() => { endoscopy.SetBodyZone(zone); BuildFullscreenOverlay(); }) { text = DissolveLocalization.BodyZoneLabel(zone, zh) };
                    zb.AddToClassList("chip-btn"); if (endoscopy.BodyZone == zone) zb.AddToClassList("station-selected");
                    subRow.Add(zb);
                }
                for (int w = 0; w < 5; w++)
                {
                    var wall = (GastricBodyWall)w;
                    var wb = new Button(() => { endoscopy.SetBodyWall(wall); BuildFullscreenOverlay(); }) { text = DissolveLocalization.BodyWallLabel(wall, zh) };
                    wb.AddToClassList("chip-btn"); if (endoscopy.BodyWall == wall) wb.AddToClassList("sub-selected");
                    subRow.Add(wb);
                }
                left.Add(subRow);
            }

            _fsViewport = new GastricViewportElement(true);
            _fsViewport.Dragged += (dy, dp) => endoscopy?.AddDragLook(dy, dp);
            _fsViewport.ResetRequested += () => endoscopy?.ResetFreeCameraOffsets();
            if (endoscopy != null && endoscopy.OutputRenderTexture != null)
                _fsViewport.BindRenderTexture(endoscopy.OutputRenderTexture);
            // Keep strict 1:1 square aspect dynamically via GeometryChangedEvent
            _fsViewport.RegisterCallback<GeometryChangedEvent>(evt =>
            {
                float avail = Mathf.Min(left.contentRect.width - 4f, left.contentRect.height - 86f);
                if (avail > 180f)
                {
                    _fsViewport.style.width = avail;
                    _fsViewport.style.height = avail;
                }
            });
            left.Add(_fsViewport);

            // RIGHT PANE: Header + 7 Interactive Digestion Buttons + Free Camera + Complete Physiological Telemetry!
            var right = new ScrollView(ScrollViewMode.Vertical);
            right.AddToClassList("fs-right-pane");
            _fullscreenOverlay.Add(right);

            // Header bar
            var head = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, marginBottom = 8 } };
            var headLeft = new VisualElement();
            var hTitleRow = new VisualElement { style = { flexDirection = FlexDirection.Row, alignItems = Align.Center } };
            hTitleRow.Add(new Label(zh ? "活体胃内窥实景" : "Living 3D Gastroscopy") { style = { fontSize = 18, unityFontStyleAndWeight = FontStyle.Bold, marginRight = 8 } });
            _fsPhaseBadge = new Label(zh ? "空腹静息" : "Fasting Rest");
            _fsPhaseBadge.AddToClassList("status-pill");
            hTitleRow.Add(_fsPhaseBadge);
            _fsHeaderSub = new Label(zh ? "左侧卧位 顺镜 · 37.0°C · 心率 HR 66 bpm" : "Left Lateral · 37.0°C · HR 66 bpm");
            _fsHeaderSub.AddToClassList("sub-caption");
            headLeft.Add(hTitleRow); headLeft.Add(_fsHeaderSub);

            var exitBtn = new Button(ExitFullscreenGastro) { text = zh ? "✕ 退出全屏" : "✕ Exit" };
            exitBtn.AddToClassList("tool-btn"); exitBtn.AddToClassList("accent-rose");
            head.Add(headLeft); head.Add(exitBtn);
            right.Add(head);

            // 7 Interactive Digestion Buttons (Water, Cola, Rice, Food, Secrete Acid, Empty Pylorus, Reset Fasting)
            var feedCard = new VisualElement();
            feedCard.AddToClassList("panel-card");
            feedCard.style.marginBottom = 8;
            feedCard.Add(new Label(zh ? "交互进食与消化模拟" : "Interactive Feeding & Digestion") { style = { fontSize = 13, marginBottom = 6, color = new Color(0.84f, 0.78f, 0.78f) } });
            var grid = new VisualElement();
            grid.AddToClassList("ingest-grid");
            var actions = new (GastricIngestAction act, string cls, string ico)[]
            {
                (GastricIngestAction.DrinkWater, "ingest-water", "💧 "),
                (GastricIngestAction.DrinkCola,  "ingest-cola",  "🫧 "),
                (GastricIngestAction.EatRice,    "ingest-rice",  "🍚 "),
                (GastricIngestAction.EatFood,    "ingest-food",  "🍽 "),
                (GastricIngestAction.SecreteAcid,"ingest-acid",  "⚗ "),
                (GastricIngestAction.PromoteEmptying, "ingest-empty", "» "),
                (GastricIngestAction.ResetFasting, "ingest-reset", "↺ "),
            };
            foreach (var item in actions)
            {
                var captured = item.act;
                var ab = new Button(() => endoscopy?.TriggerDigestionAction(captured))
                {
                    text = item.ico + DissolveLocalization.IngestActionLabel(captured, zh)
                };
                ab.AddToClassList("ingest-btn");
                ab.AddToClassList(item.cls);
                grid.Add(ab);
            }
            feedCard.Add(grid);
            right.Add(feedCard);

            // Free Camera & Smooth Motion Intensity Controls
            var camCard = new VisualElement();
            camCard.AddToClassList("panel-card");
            camCard.style.marginBottom = 8;
            var camHead = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween } };
            camHead.Add(new Label(zh ? "自由镜头与平滑蠕动强度" : "Free Camera & Smooth Motility") { style = { fontSize = 13, color = new Color(0.84f, 0.78f, 0.78f) } });
            _fsTravelLabel = new Label(zh ? "进退 +0.0 cm" : "Travel +0.0 cm");
            _fsTravelLabel.AddToClassList("sub-caption");
            camHead.Add(_fsTravelLabel);
            camCard.Add(camHead);

            var motRow = new VisualElement { style = { flexDirection = FlexDirection.Row, alignItems = Align.Center, marginTop = 6, marginBottom = 6 } };
            motRow.Add(new Label(zh ? "蠕动强度" : "Motility") { style = { width = 66, fontSize = 12 } });
            var motSl = new Slider(0f, 1.5f) { value = studio.Settings.motionIntensity, style = { flexGrow = 1 } };
            var motPct = new Label($"{Mathf.RoundToInt(studio.Settings.motionIntensity * 100f)}%") { style = { width = 44, unityTextAlign = TextAnchor.MiddleRight, fontSize = 12, color = new Color(0.45f, 0.86f, 0.90f) } };
            motSl.RegisterValueChangedCallback(e =>
            {
                studio.SetMotionIntensity(e.newValue);
                motPct.text = $"{Mathf.RoundToInt(e.newValue * 100f)}%";
            });
            motRow.Add(motSl); motRow.Add(motPct);
            camCard.Add(motRow);

            var navRow = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween } };
            var bUp = new Button(() => endoscopy?.AddDragLook(0f, 8f)) { text = zh ? "↑ 上仰" : "↑ Up" };
            var bDn = new Button(() => endoscopy?.AddDragLook(0f, -8f)) { text = zh ? "↓ 下俯" : "↓ Down" };
            var bLt = new Button(() => endoscopy?.AddDragLook(-10f, 0f)) { text = zh ? "← 左转" : "← Left" };
            var bRt = new Button(() => endoscopy?.AddDragLook(10f, 0f)) { text = zh ? "→ 右转" : "→ Right" };
            var bFw = new Button(() => endoscopy?.NudgeFreeForward(0.06f)) { text = zh ? "前进" : "Fwd" };
            var bBk = new Button(() => endoscopy?.NudgeFreeForward(-0.06f)) { text = zh ? "后退" : "Back" };
            var bRs = new Button(() => endoscopy?.ResetFreeCameraOffsets()) { text = zh ? "复位" : "Reset" };
            foreach (var nb in new[] { bLt, bUp, bDn, bRt, bFw, bBk, bRs }) { nb.AddToClassList("chip-btn"); navRow.Add(nb); }
            camCard.Add(navRow);
            right.Add(camCard);

            // Digestion & Satiety Telemetry Card (Exact v1.0 layout!)
            var teleCard = new VisualElement();
            teleCard.AddToClassList("panel-card");
            teleCard.Add(new Label(zh ? "消化生理与饱腹遥测" : "Digestion & Satiety Telemetry") { style = { fontSize = 13, marginBottom = 6, color = new Color(0.84f, 0.78f, 0.78f) } });

            // Fullness bar
            var fRow = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween } };
            fRow.Add(new Label(zh ? "饱腹度 / 胃容积" : "Fullness / Volume") { style = { fontSize = 12, color = new Color(0.75f, 0.72f, 0.74f) } });
            _fsVolValue = new Label("25 / 1200 mL (2%)") { style = { fontSize = 12, unityFontStyleAndWeight = FontStyle.Bold } };
            fRow.Add(_fsVolValue);
            teleCard.Add(fRow);
            var fTrack = new VisualElement(); fTrack.AddToClassList("progress-track");
            _fsVolFill = new VisualElement(); _fsVolFill.AddToClassList("progress-fill-teal");
            fTrack.Add(_fsVolFill); teleCard.Add(fTrack);

            // Chyme bar
            var cRow = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween } };
            cRow.Add(new Label(zh ? "食糜糜化度" : "Chyme Breakdown") { style = { fontSize = 12, color = new Color(0.75f, 0.72f, 0.74f) } });
            _fsChymeValue = new Label("0% · 空腹静息") { style = { fontSize = 12, unityFontStyleAndWeight = FontStyle.Bold } };
            cRow.Add(_fsChymeValue);
            teleCard.Add(cRow);
            var cTrack = new VisualElement(); cTrack.AddToClassList("progress-track");
            _fsChymeFill = new VisualElement(); _fsChymeFill.AddToClassList("progress-fill-rose");
            cTrack.Add(_fsChymeFill); teleCard.Add(cTrack);

            _fsContentsText = new Label(zh ? "● 胃内成分: 空腹清亮黏液 (~25 mL)" : "● Contents: Fasting clear mucus (~25 mL)");
            _fsContentsText.style.fontSize = 12; _fsContentsText.style.color = new Color(0.78f, 0.82f, 0.85f);
            _fsContentsText.style.marginBottom = 6;
            teleCard.Add(_fsContentsText);

            // 6 Telemetry Grid Cells
            var tGrid = new VisualElement();
            tGrid.AddToClassList("tele-grid");
            AddTeleCell(tGrid, zh ? "胃液分泌" : "Acid Secretion", "0.8 mL/min", "teal", "胃液 25 mL", out _fsAcidVal, out _fsAcidSub);
            AddTeleCell(tGrid, zh ? "幽门排空" : "Pyloric Emptying", "0.0 mL/min", "rose", "已排入小肠 0 mL", out _fsEmptyVal, out _fsEmptySub);
            AddTeleCell(tGrid, zh ? "胃内气压 / CO2" : "Pressure / CO2", "9 mmHg · 28 mL", "", "左侧卧位", out _fsPressVal, out _fsPressSub);
            AddTeleCell(tGrid, zh ? "音频节律联动" : "Audio Motility Sync", "0%", "teal", "慢波 3.0 cpm", out _fsAudioVal, out _fsAudioSub);
            AddTeleCell(tGrid, zh ? "实时 pH 与屏障" : "Lumen pH & Barrier", "pH 1.8", "teal", zh ? "黏膜屏障 pH ~6.8" : "Barrier pH ~6.8", out _fsPhVal, out _);
            AddTeleCell(tGrid, zh ? "心率与核心体温" : "HR & Core Temp", "37.0°C", "rose", "心率 HR 66 bpm", out _fsHrVal, out _);
            teleCard.Add(tGrid);

            _fsBolusVal = new Label(zh ? "腔内动态内容物：食团 0 · 食糜 0 · 气泡 0" : "Active Particles: Bolus 0 · Chyme 0 · Bubbles 0");
            _fsBolusVal.style.fontSize = 12; _fsBolusVal.style.marginTop = 6; _fsBolusVal.style.color = new Color(0.84f, 0.80f, 0.80f);
            teleCard.Add(_fsBolusVal);

            right.Add(teleCard);
            RefreshLiveClinicalHud();
        }

        private static void AddTeleCell(VisualElement grid, string label, string val, string colorCls, string sub, out Label valLbl, out Label subLbl)
        {
            var cell = new VisualElement();
            cell.AddToClassList("tele-card");
            var l = new Label(label); l.AddToClassList("tele-label");
            valLbl = new Label(val); valLbl.AddToClassList("tele-value");
            if (!string.IsNullOrEmpty(colorCls)) valLbl.AddToClassList(colorCls);
            subLbl = new Label(sub); subLbl.AddToClassList("sub-caption");
            cell.Add(l); cell.Add(valLbl); cell.Add(subLbl);
            grid.Add(cell);
        }

        private void RefreshLiveClinicalHud()
        {
            if (studio == null) return;
            bool zh = studio.IsChinese;

            // Sleep timer dock label
            if (studio.SleepTimerActive)
            {
                int m = Mathf.FloorToInt(studio.SleepTimerRemainingSec / 60f);
                int s = Mathf.FloorToInt(studio.SleepTimerRemainingSec % 60f);
                _sleepDockLabel.text = (zh ? "定时 " : "Sleep ") + $"{m:00}:{s:00}";
            }
            else
            {
                _sleepDockLabel.text = zh ? "定时未开启" : "Timer Off";
            }

            if (endoscopy == null) return;
            var snap = endoscopy.DigestionSnapshot;
            string stName = DissolveLocalization.StationName(endoscopy.ActiveStation, zh);
            string modeName = DissolveLocalization.StationModeBadge(endoscopy.ActiveStation, zh);
            string phaseTxt = DissolveLocalization.DigestionPhaseLabel(snap.Phase, zh);

            string topL = $"● {stName} · {modeName}";
            string topR = $"pH {snap.LumenPh:0.0}";
            string botL = (zh ? "慢波 " : "Wave ") + $"{snap.SlowWaveCpm:0.0} cpm · {Mathf.RoundToInt(snap.IntragastricPressureMmHg)} mmHg";
            string botR = phaseTxt;
            string rstTxt = zh ? "双击复位" : "Double-Tap Reset";

            _inlineViewport?.UpdateOsd(topL, topR, botL, botR, rstTxt);
            _fsViewport?.UpdateOsd(topL, topR, botL, botR, rstTxt);

            if (_inlineStatusStrip != null)
            {
                _inlineStatusStrip.text = zh
                    ? $"● 腔内容积 ~{Mathf.RoundToInt(snap.TotalVolumeMl)} mL · 黏膜屏障 pH ~6.8 · 腔内压 {Mathf.RoundToInt(snap.IntragastricPressureMmHg)} mmHg"
                    : $"● Vol ~{Mathf.RoundToInt(snap.TotalVolumeMl)} mL · Barrier pH ~6.8 · {Mathf.RoundToInt(snap.IntragastricPressureMmHg)} mmHg";
            }

            if (!_isFullscreen || _fsVolValue == null) return;

            _fsPhaseBadge.text = phaseTxt;
            _fsHeaderSub.text = zh
                ? $"左侧卧位 {modeName} · {snap.CoreTempC:0.0}°C · 心率 HR {snap.HeartRateBpm} bpm"
                : $"Left Lateral · {modeName} · {snap.CoreTempC:0.0}°C · HR {snap.HeartRateBpm} bpm";

            int fullPct = Mathf.RoundToInt(snap.FullnessRatio * 100f);
            _fsVolValue.text = $"{Mathf.RoundToInt(snap.TotalVolumeMl)} / {Mathf.RoundToInt(snap.MaxCapacityMl)} mL ({fullPct}%)";
            _fsVolFill.style.width = Length.Percent(Mathf.Clamp(fullPct, 2, 100));

            int chPct = Mathf.RoundToInt(snap.ChymeBreakdownRatio * 100f);
            _fsChymeValue.text = $"{chPct}% · {phaseTxt}";
            _fsChymeFill.style.width = Length.Percent(Mathf.Clamp(chPct, 2, 100));

            var parts = new List<string>();
            if (snap.WaterMl > 1f) parts.Add((zh ? "水 " : "Water ") + $"{Mathf.RoundToInt(snap.WaterMl)}mL");
            if (snap.ColaMl > 1f) parts.Add((zh ? "可乐 " : "Cola ") + $"{Mathf.RoundToInt(snap.ColaMl)}mL");
            if (snap.RiceMl > 1f) parts.Add((zh ? "米饭 " : "Rice ") + $"{Mathf.RoundToInt(snap.RiceMl)}mL");
            if (snap.SolidFoodMl > 1f) parts.Add((zh ? "食物 " : "Food ") + $"{Mathf.RoundToInt(snap.SolidFoodMl)}mL");
            if (snap.ChymeMl > 1f) parts.Add((zh ? "食糜 " : "Chyme ") + $"{Mathf.RoundToInt(snap.ChymeMl)}mL");
            _fsContentsText.text = parts.Count == 0
                ? (zh ? $"● 胃内成分: 空腹清亮黏液 (~{Mathf.RoundToInt(snap.AcidMl)} mL)" : $"● Contents: Fasting clear mucus (~{Mathf.RoundToInt(snap.AcidMl)} mL)")
                : (zh ? "● 胃内成分: " : "● Contents: ") + string.Join(" · ", parts);

            _fsAcidVal.text = $"{snap.AcidSecretionMlPerMin:0.0} mL/min";
            _fsAcidSub.text = (zh ? "胃液 " : "Acid ") + $"{Mathf.RoundToInt(snap.AcidMl)} mL";
            _fsEmptyVal.text = $"{snap.EmptyingRateMlPerMin:0.0} mL/min";
            _fsEmptySub.text = (zh ? "已排入小肠 " : "Emptied ") + $"{Mathf.RoundToInt(snap.EmptiedTotalMl)} mL";
            _fsPressVal.text = $"{Mathf.RoundToInt(snap.IntragastricPressureMmHg)} mmHg · {Mathf.RoundToInt(snap.Co2GasMl)} mL";
            _fsPressSub.text = (zh ? "气泡 " : "Fizz ") + $"{Mathf.RoundToInt(snap.BubbleRatio * 100f)}%";
            _fsAudioVal.text = $"{Mathf.RoundToInt(snap.AudioSyncRatio * 100f)}%";
            _fsAudioSub.text = (zh ? "慢波 " : "Slow wave ") + $"{snap.SlowWaveCpm:0.0} cpm";
            _fsPhVal.text = $"pH {snap.LumenPh:0.0}";
            _fsHrVal.text = $"{snap.CoreTempC:0.0}°C";
            _fsBolusVal.text = zh
                ? $"腔内动态内容物：食团 {snap.SolidBolusCount} · 食糜 {snap.ChymeCount} · 气泡 {snap.BubbleCount}"
                : $"Active Particles: Solid {snap.SolidBolusCount} · Chyme {snap.ChymeCount} · Bubbles {snap.BubbleCount}";
            _fsTravelLabel.text = (zh ? "进退 " : "Travel ") + $"{endoscopy.FreeForwardOffset * 10f:+0.0;-0.0;+0.0} cm";
        }

        // -------------------------------------------------------------------
        // Secondary Workspaces (Presets / Sound Library / Settings)
        // -------------------------------------------------------------------

        private void BuildPresetsWorkspace()
        {
            bool zh = studio.IsChinese;
            var scroll = new ScrollView(ScrollViewMode.Vertical);
            scroll.AddToClassList("panel-card");
            scroll.style.flexGrow = 1;
            _workspaceHost.Add(scroll);

            var topRow = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, marginBottom = 10 } };
            topRow.Add(new Label(zh ? "预设管理" : "Presets") { style = { fontSize = 16, unityFontStyleAndWeight = FontStyle.Bold } });
            var btnRow = new VisualElement { style = { flexDirection = FlexDirection.Row } };
            var saveNew = new Button(() => studio.SaveNewPreset(zh ? $"我的声景 {studio.Presets.Count + 1}" : $"My Scene {studio.Presets.Count + 1}")) { text = zh ? "+ 另存为新预设" : "+ Save As New" };
            saveNew.AddToClassList("tool-btn"); saveNew.AddToClassList("accent-gold");
            var overBtn = new Button(() => studio.OverwriteActivePreset()) { text = zh ? "覆盖当前" : "Overwrite" };
            overBtn.AddToClassList("tool-btn");
            btnRow.Add(saveNew); btnRow.Add(overBtn);
            topRow.Add(btnRow);
            scroll.Add(topRow);

            for (int i = 0; i < studio.Presets.Count; i++)
            {
                int idx = i;
                var preset = studio.Presets[i];
                var card = new VisualElement();
                card.AddToClassList("track-card");
                if (idx == studio.ActivePresetIndex) card.AddToClassList("selected");

                var row = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center } };
                var info = new VisualElement();
                info.Add(new Label(preset.name) { style = { fontSize = 14, unityFontStyleAndWeight = FontStyle.Bold } });
                int layers = preset.scene?.soundscapes?.Count ?? 0;
                info.Add(new Label((preset.isBuiltIn ? (zh ? "内置预设" : "Built-in") : (zh ? "自定义" : "Custom")) + $" · {layers} " + (zh ? "声景层" : "layers")) { style = { fontSize = 11, color = new Color(0.58f, 0.62f, 0.70f) } });

                var acts = new VisualElement { style = { flexDirection = FlexDirection.Row } };
                var loadBtn = new Button(() => { studio.SelectPreset(idx); SwitchTab(StudioTab.SpatialStudio); }) { text = idx == studio.ActivePresetIndex ? (zh ? "当前使用" : "Active") : (zh ? "加载" : "Load") };
                loadBtn.AddToClassList("chip-btn"); if (idx == studio.ActivePresetIndex) loadBtn.AddToClassList("selected");
                acts.Add(loadBtn);
                if (!preset.isBuiltIn)
                {
                    var delBtn = new Button(() => studio.DeletePreset(preset.id)) { text = zh ? "删除" : "Del" };
                    delBtn.AddToClassList("chip-btn");
                    acts.Add(delBtn);
                }
                row.Add(info); row.Add(acts);
                card.Add(row);
                scroll.Add(card);
            }
        }

        private void BuildLibraryWorkspace()
        {
            bool zh = studio.IsChinese;
            var scroll = new ScrollView(ScrollViewMode.Vertical);
            scroll.AddToClassList("panel-card");
            scroll.style.flexGrow = 1;
            _workspaceHost.Add(scroll);

            var catRow = new VisualElement();
            catRow.AddToClassList("chip-row");
            StudioSoundCategory[] cats =
            {
                StudioSoundCategory.All, StudioSoundCategory.BodyRhythm, StudioSoundCategory.StomachGurgle,
                StudioSoundCategory.ThroatSwallow, StudioSoundCategory.WaterLiquid, StudioSoundCategory.SquishTexture,
                StudioSoundCategory.GasRelease, StudioSoundCategory.Favorites,
            };
            foreach (var c in cats)
            {
                var captured = c;
                var cb = new Button(() => { _libraryCategory = captured; RebuildActiveWorkspace(); })
                { text = SoundCategoryHelper.CategoryLabel(captured, zh) };
                cb.AddToClassList("chip-btn");
                if (_libraryCategory == captured) cb.AddToClassList("selected");
                catRow.Add(cb);
            }
            scroll.Add(catRow);

            var sets = studio.SoundPack?.soundSets ?? new List<SoundSetDefinition>();
            foreach (var set in sets)
            {
                if (_libraryCategory == StudioSoundCategory.Favorites && !studio.Settings.favorites.Contains(set.id)) continue;
                if (_libraryCategory != StudioSoundCategory.All && _libraryCategory != StudioSoundCategory.Favorites && SoundCategoryHelper.PrimaryCategory(set) != _libraryCategory) continue;

                var captured = set;
                var card = new VisualElement();
                card.AddToClassList("track-card");
                var row = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center } };

                var info = new VisualElement();
                info.Add(new Label(SoundCategoryHelper.DisplayName(captured, zh)) { style = { fontSize = 13, unityFontStyleAndWeight = FontStyle.Bold } });
                info.Add(new Label($"{SoundCategoryHelper.CategoryLabel(SoundCategoryHelper.PrimaryCategory(captured), zh)} · {captured.clips.Count} " + (zh ? "素材" : "clips")) { style = { fontSize = 11, color = new Color(0.56f, 0.61f, 0.70f) } });

                var acts = new VisualElement { style = { flexDirection = FlexDirection.Row } };
                bool isFav = studio.Settings.favorites.Contains(captured.id);
                var favBtn = new Button(() => studio.ToggleFavorite(captured.id)) { text = isFav ? "★" : "☆" };
                favBtn.AddToClassList("chip-btn"); if (isFav) favBtn.AddToClassList("selected");
                var audBtn = new Button(() => { if (captured.clips.Count > 0) studio.PreviewClip(captured.clips[0]); }) { text = zh ? "试听" : "Play" };
                audBtn.AddToClassList("chip-btn");
                var mntBtn = new Button(() => { studio.MountSoundSetToActiveLayer(captured.id); SwitchTab(StudioTab.SpatialStudio); }) { text = zh ? "+ 挂载" : "+ Mount" };
                mntBtn.AddToClassList("chip-btn"); mntBtn.AddToClassList("sub-selected");

                acts.Add(favBtn); acts.Add(audBtn); acts.Add(mntBtn);
                row.Add(info); row.Add(acts);
                card.Add(row);
                scroll.Add(card);
            }
        }

        private void BuildSettingsWorkspace()
        {
            bool zh = studio.IsChinese;
            var scroll = new ScrollView(ScrollViewMode.Vertical);
            scroll.AddToClassList("panel-card");
            scroll.style.flexGrow = 1;
            _workspaceHost.Add(scroll);

            scroll.Add(new Label(zh ? "系统与音频引擎设置" : "Studio & Engine Settings") { style = { fontSize = 16, unityFontStyleAndWeight = FontStyle.Bold, marginBottom = 10 } });

            AddSettingRow(scroll, zh ? "界面语言 / Language" : "Language",
                zh ? "当前：简体中文（点击切换 English）" : "Current: English (Tap for 中文)",
                () => studio.SetLanguage(zh ? AppLanguage.En : AppLanguage.Zh));

            AddSettingRow(scroll, zh ? "OLED 纯黑背景" : "OLED Pure Black",
                studio.Settings.oledPureBlack ? (zh ? "已开启" : "ON") : (zh ? "已关闭" : "OFF"),
                () => studio.SetOledPureBlack(!studio.Settings.oledPureBlack));

            AddSettingRow(scroll, zh ? "随机触发算法" : "Random Algorithm",
                studio.Settings.randomAlgorithm == 0 ? (zh ? "OS 真随机 (CSPRNG)" : "OS True Random") : (zh ? "经典伪随机" : "Pseudo Random"),
                () => studio.SetRandomAlgorithm(studio.Settings.randomAlgorithm == 0 ? RandomAlgorithmMode.PseudoRandom : RandomAlgorithmMode.TrueRandom));

            AddSettingRow(scroll, zh ? "原生音高变速模式" : "Native Pitch Mode",
                studio.Settings.nativePitchEnabled ? (zh ? "已开启" : "ON") : (zh ? "已关闭" : "OFF"),
                () => studio.SetNativePitch(!studio.Settings.nativePitchEnabled));

            AddSettingRow(scroll, zh ? "减弱动态效果 (Reduced Motion)" : "Reduced Motion",
                studio.Settings.reducedMotion ? (zh ? "已开启（低幅舒缓）" : "ON") : (zh ? "已关闭（标准活体）" : "OFF"),
                () => { studio.Settings.reducedMotion = !studio.Settings.reducedMotion; studio.SaveSettings(); RebuildActiveWorkspace(); });

            long cacheBytes = DissolveNativeDsp.GetAndroidDecodeCacheBytes();
            AddSettingRow(scroll, zh ? "离线 PCM 解码缓存" : "Offline PCM Decode Cache",
                $"{cacheBytes / (1024f * 1024f):0.0} MB · " + (zh ? "点击清理" : "Tap to Clear"),
                () => { DissolveNativeDsp.ClearAndroidDecodeCache(); RebuildActiveWorkspace(); });
        }

        private static void AddSettingRow(VisualElement parent, string title, string btnText, Action onClick)
        {
            var card = new VisualElement();
            card.AddToClassList("track-card");
            card.style.flexDirection = FlexDirection.Row;
            card.style.justifyContent = Justify.SpaceBetween;
            card.style.alignItems = Align.Center;
            card.Add(new Label(title) { style = { fontSize = 13, unityFontStyleAndWeight = FontStyle.Bold } });
            var btn = new Button(onClick) { text = btnText };
            btn.AddToClassList("tool-btn");
            card.Add(btn);
            parent.Add(card);
        }

        // -------------------------------------------------------------------
        // Modals (Add ASMR FX Picker across all 20 filters & Sleep Timer)
        // -------------------------------------------------------------------

        private void ShowAddFilterModal()
        {
            CloseModal();
            bool zh = studio.IsChinese;
            _modalBackdrop = new VisualElement();
            _modalBackdrop.AddToClassList("modal-backdrop");
            var card = new VisualElement();
            card.AddToClassList("modal-card");
            _modalBackdrop.Add(card);

            var head = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.SpaceBetween, alignItems = Align.Center, marginBottom = 8 } };
            head.Add(new Label(zh ? "添加 ASMR 声学效果器（全部 20 款）" : "Add ASMR DSP Filter (All 20)") { style = { fontSize = 15, unityFontStyleAndWeight = FontStyle.Bold } });
            var close = new Button(CloseModal) { text = "✕" }; close.AddToClassList("chip-btn");
            head.Add(close);
            card.Add(head);

            var scroll = new ScrollView(ScrollViewMode.Vertical) { style = { flexGrow = 1 } };
            foreach (var desc in DissolveFilterCatalog.All)
            {
                var captured = desc;
                var row = new VisualElement();
                row.AddToClassList("track-card");
                row.style.flexDirection = FlexDirection.Row;
                row.style.justifyContent = Justify.SpaceBetween;
                row.style.alignItems = Align.Center;
                var info = new VisualElement { style = { flexShrink = 1, marginRight = 8 } };
                info.Add(new Label(zh ? captured.NameZh : captured.NameEn) { style = { fontSize = 13, unityFontStyleAndWeight = FontStyle.Bold } });
                info.Add(new Label(zh ? captured.DescZh : captured.DescEn) { style = { fontSize = 11, color = new Color(0.6f, 0.65f, 0.72f), whiteSpace = WhiteSpace.Normal } });
                var addBtn = new Button(() =>
                {
                    studio.AddFilterToActiveLayer(captured.Type);
                    CloseModal();
                })
                { text = zh ? "+ 添加" : "+ Add" };
                addBtn.AddToClassList("chip-btn"); addBtn.AddToClassList("selected");
                row.Add(info); row.Add(addBtn);
                scroll.Add(row);
            }
            card.Add(scroll);
            _root.Add(_modalBackdrop);
        }

        private void ShowSleepTimerModal()
        {
            CloseModal();
            bool zh = studio.IsChinese;
            _modalBackdrop = new VisualElement();
            _modalBackdrop.AddToClassList("modal-backdrop");
            var card = new VisualElement();
            card.AddToClassList("modal-card");
            card.style.width = 420;
            _modalBackdrop.Add(card);

            card.Add(new Label(zh ? "睡眠定时渐弱（最后 30 秒平滑淡出）" : "Sleep Timer (30s Smooth Fade-Out)") { style = { fontSize = 15, unityFontStyleAndWeight = FontStyle.Bold, marginBottom = 10 } });
            var row = new VisualElement();
            row.AddToClassList("chip-row");
            int[] mins = { 15, 30, 45, 60, 90, 120 };
            foreach (var m in mins)
            {
                int cm = m;
                var b = new Button(() => { studio.StartSleepTimerMinutes(cm); CloseModal(); }) { text = zh ? $"{cm} 分钟" : $"{cm}m" };
                b.AddToClassList("tool-btn");
                row.Add(b);
            }
            card.Add(row);

            var bot = new VisualElement { style = { flexDirection = FlexDirection.Row, justifyContent = Justify.FlexEnd, marginTop = 10 } };
            var offBtn = new Button(() => { studio.CancelSleepTimer(); CloseModal(); }) { text = zh ? "关闭定时" : "Turn Off" };
            offBtn.AddToClassList("tool-btn");
            var close = new Button(CloseModal) { text = zh ? "取消" : "Close" };
            close.AddToClassList("tool-btn");
            bot.Add(offBtn); bot.Add(close);
            card.Add(bot);
            _root.Add(_modalBackdrop);
        }

        private void CloseModal()
        {
            if (_modalBackdrop != null)
            {
                _modalBackdrop.RemoveFromHierarchy();
                _modalBackdrop = null;
            }
        }

        private void ToggleTouchLock()
        {
            _touchLocked = !_touchLocked;
            _workspaceHost.pickingMode = _touchLocked ? PickingMode.Ignore : PickingMode.Position;
            _workspaceHost.SetEnabled(!_touchLocked);
            _touchLockBtn.text = _touchLocked ? (studio.IsChinese ? "已锁定(点解锁)" : "Locked") : (studio.IsChinese ? "防误触" : "Lock");
            _touchLockBtn.EnableInClassList("accent-gold", _touchLocked);
        }

        private void CycleOrientation()
        {
            int next = (studio.Settings.orientationMode + 1) % 3;
            studio.SetOrientationMode((StudioOrientationMode)next);
        }
    }
}
