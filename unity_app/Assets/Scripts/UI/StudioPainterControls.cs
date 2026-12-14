using System;
using UnityEngine;
using UnityEngine.UIElements;

namespace DissolveCrux.UI
{
    /// <summary>
    /// Crisp vector 270-degree studio rotary knob rendered with UI Toolkit Painter2D.
    /// Supports vertical touch/mouse drag and double-click reset to default.
    /// </summary>
    public sealed class StudioRotaryKnob : VisualElement
    {
        public event Action<float> ValueChanged;

        private readonly VisualElement _dialCanvas;
        private readonly Label _valueLabel;
        private readonly Label _titleLabel;
        private readonly Label _subLabel;

        private float _min;
        private float _max = 1f;
        private float _defaultVal = 0.5f;
        private float _value = 0.5f;
        private string _unit = "";
        private bool _isPercent;
        private Color _accentColor = new Color(0.89f, 0.71f, 0.35f, 1f);

        private bool _dragging;
        private float _dragStartY;
        private float _dragStartNorm;
        private double _lastClickTime;

        public StudioRotaryKnob()
        {
            style.flexDirection = FlexDirection.Column;
            style.alignItems = Align.Center;
            style.width = 96;
            style.marginLeft = 4;
            style.marginRight = 4;

            _dialCanvas = new VisualElement();
            _dialCanvas.style.width = 58;
            _dialCanvas.style.height = 58;
            _dialCanvas.generateVisualContent += OnDrawDial;
            Add(_dialCanvas);

            _valueLabel = new Label("0.5");
            _valueLabel.style.fontSize = 12;
            _valueLabel.style.unityFontStyleAndWeight = FontStyle.Bold;
            _valueLabel.style.marginTop = 2;
            Add(_valueLabel);

            _titleLabel = new Label("Param");
            _titleLabel.style.fontSize = 12;
            _titleLabel.style.color = new Color(0.88f, 0.89f, 0.92f, 1f);
            Add(_titleLabel);

            _subLabel = new Label("");
            _subLabel.style.fontSize = 10;
            _subLabel.style.color = new Color(0.55f, 0.59f, 0.67f, 1f);
            Add(_subLabel);

            _dialCanvas.RegisterCallback<PointerDownEvent>(OnPointerDown);
            _dialCanvas.RegisterCallback<PointerMoveEvent>(OnPointerMove);
            _dialCanvas.RegisterCallback<PointerUpEvent>(OnPointerUp);
        }

        public void Configure(string title, string sub, float min, float max, float defVal, float current, string unit, bool isPercent, Color accent)
        {
            _min = min;
            _max = Mathf.Max(max, min + 1e-4f);
            _defaultVal = Mathf.Clamp(defVal, _min, _max);
            _value = Mathf.Clamp(current, _min, _max);
            _unit = unit ?? "";
            _isPercent = isPercent;
            _accentColor = accent;

            _titleLabel.text = title;
            _subLabel.text = string.IsNullOrEmpty(sub) ? "" : $"({sub})";
            _valueLabel.style.color = _accentColor;
            RefreshDisplay();
        }

        public void SetValueSilently(float val)
        {
            _value = Mathf.Clamp(val, _min, _max);
            RefreshDisplay();
        }

        private float Normalized => Mathf.InverseLerp(_min, _max, _value);

        private void RefreshDisplay()
        {
            if (_isPercent)
                _valueLabel.text = $"{Mathf.RoundToInt(_value * 100f)}%";
            else if (_max >= 100f)
                _valueLabel.text = $"{Mathf.RoundToInt(_value)}{_unit}";
            else
                _valueLabel.text = $"{_value:0.##}{_unit}";
            _dialCanvas.MarkDirtyRepaint();
        }

        private void OnPointerDown(PointerDownEvent evt)
        {
            double now = Time.realtimeSinceStartupAsDouble;
            if (now - _lastClickTime < 0.30)
            {
                _value = _defaultVal;
                RefreshDisplay();
                ValueChanged?.Invoke(_value);
                _lastClickTime = 0;
                evt.StopPropagation();
                return;
            }
            _lastClickTime = now;
            _dragging = true;
            _dragStartY = evt.position.y;
            _dragStartNorm = Normalized;
            _dialCanvas.CapturePointer(evt.pointerId);
            evt.StopPropagation();
        }

        private void OnPointerMove(PointerMoveEvent evt)
        {
            if (!_dragging) return;
            float dy = _dragStartY - evt.position.y;
            float nextNorm = Mathf.Clamp01(_dragStartNorm + dy / 135f);
            float nextVal = Mathf.Lerp(_min, _max, nextNorm);
            if (Mathf.Abs(nextVal - _value) > 1e-5f)
            {
                _value = nextVal;
                RefreshDisplay();
                ValueChanged?.Invoke(_value);
            }
            evt.StopPropagation();
        }

        private void OnPointerUp(PointerUpEvent evt)
        {
            if (!_dragging) return;
            _dragging = false;
            _dialCanvas.ReleasePointer(evt.pointerId);
            evt.StopPropagation();
        }

        private void OnDrawDial(MeshGenerationContext mgc)
        {
            var p = mgc.painter2D;
            float w = _dialCanvas.contentRect.width;
            float h = _dialCanvas.contentRect.height;
            if (w < 8f || h < 8f) return;

            Vector2 center = new Vector2(w * 0.5f, h * 0.5f);
            float rad = Mathf.Min(w, h) * 0.42f;
            float startDeg = 135f;
            float sweepDeg = 270f;
            float norm = Normalized;
            float valDeg = startDeg + sweepDeg * norm;

            // Inner dial cap
            p.fillColor = new Color(0.08f, 0.10f, 0.14f, 1f);
            p.BeginPath();
            p.Arc(center, rad - 4f, 0f, 360f);
            p.Fill();

            // Background track arc
            p.strokeColor = new Color(0.18f, 0.21f, 0.28f, 1f);
            p.lineWidth = 4.2f;
            p.lineCap = LineCap.Round;
            p.BeginPath();
            p.Arc(center, rad, startDeg, startDeg + sweepDeg);
            p.Stroke();

            // Active progress arc
            if (norm > 0.005f)
            {
                p.strokeColor = _accentColor;
                p.lineWidth = 4.4f;
                p.BeginPath();
                p.Arc(center, rad, startDeg, valDeg);
                p.Stroke();
            }

            // Indicator needle
            float radAngle = valDeg * Mathf.Deg2Rad;
            Vector2 dir = new Vector2(Mathf.Cos(radAngle), Mathf.Sin(radAngle));
            p.strokeColor = new Color(0.96f, 0.96f, 0.98f, 1f);
            p.lineWidth = 2.4f;
            p.BeginPath();
            p.MoveTo(center + dir * (rad * 0.22f));
            p.LineTo(center + dir * (rad - 6f));
            p.Stroke();
        }
    }

    /// <summary>
    /// Crisp live Stereo Channel VU Meter + 64-Point Real-Time Oscilloscope rendered via Painter2D.
    /// </summary>
    public sealed class StereoChannelMeterElement : VisualElement
    {
        private float _rms;
        private float _peak;
        private float[] _scope;
        private Color _barColor;

        public StereoChannelMeterElement(Color accent)
        {
            _barColor = accent;
            style.flexGrow = 1;
            style.minHeight = 160;
            style.backgroundColor = new Color(0.04f, 0.05f, 0.07f, 1f);
            style.borderTopWidth = 1; style.borderBottomWidth = 1;
            style.borderLeftWidth = 1; style.borderRightWidth = 1;
            style.borderTopColor = style.borderBottomColor = style.borderLeftColor = style.borderRightColor = new Color(0.14f, 0.17f, 0.23f, 1f);
            style.borderTopLeftRadius = style.borderTopRightRadius = style.borderBottomLeftRadius = style.borderBottomRightRadius = 8;
            generateVisualContent += OnDrawMeter;
        }

        public void SetMeterData(float rms, float peak, float[] scope)
        {
            _rms = Mathf.Clamp01(rms);
            _peak = Mathf.Clamp01(peak);
            _scope = scope;
            MarkDirtyRepaint();
        }

        private void OnDrawMeter(MeshGenerationContext mgc)
        {
            var p = mgc.painter2D;
            float w = contentRect.width;
            float h = contentRect.height;
            if (w < 16f || h < 24f) return;

            // Segmented horizontal dB ladder bars (bottom half)
            int segments = 24;
            float padX = 10f;
            float segW = (w - padX * 2f) / segments;
            float barY = h * 0.62f;
            float barH = 10f;
            int litSegs = Mathf.RoundToInt(_rms * segments);
            int peakSeg = Mathf.Clamp(Mathf.RoundToInt(_peak * segments), 0, segments - 1);

            for (int i = 0; i < segments; i++)
            {
                bool active = i < litSegs || (i == peakSeg && _peak > 0.02f);
                Color col;
                if (!active) col = new Color(0.12f, 0.16f, 0.18f, 1f);
                else if (i >= 20) col = new Color(0.92f, 0.36f, 0.36f, 1f);
                else if (i >= 15) col = new Color(0.92f, 0.74f, 0.34f, 1f);
                else col = _barColor;

                p.fillColor = col;
                p.BeginPath();
                float x0 = padX + i * segW + 1f;
                float sw = Mathf.Max(2f, segW - 2.2f);
                p.MoveTo(new Vector2(x0, barY));
                p.LineTo(new Vector2(x0 + sw, barY));
                p.LineTo(new Vector2(x0 + sw, barY + barH));
                p.LineTo(new Vector2(x0, barY + barH));
                p.ClosePath();
                p.Fill();
            }

            // Live Oscilloscope trace (top half)
            float midY = h * 0.30f;
            float ampY = h * 0.22f;
            p.strokeColor = new Color(_barColor.r, _barColor.g, _barColor.b, 0.85f);
            p.lineWidth = 1.8f;
            p.BeginPath();
            if (_scope != null && _scope.Length > 1)
            {
                for (int i = 0; i < _scope.Length; i++)
                {
                    float x = padX + (w - padX * 2f) * (i / (float)(_scope.Length - 1));
                    float y = midY - Mathf.Clamp(_scope[i], -1f, 1f) * ampY;
                    if (i == 0) p.MoveTo(new Vector2(x, y));
                    else p.LineTo(new Vector2(x, y));
                }
            }
            else
            {
                p.MoveTo(new Vector2(padX, midY));
                p.LineTo(new Vector2(w - padX, midY));
            }
            p.Stroke();
        }
    }

    /// <summary>
    /// Interactive 1:1 Clinical Endoscopy Live Viewport Element hosting GastricEndoscopyDirector's
    /// OutputRenderTexture with touch-drag look, double-tap reset, and clinical OSD labels.
    /// </summary>
    public sealed class GastricViewportElement : VisualElement
    {
        public event Action<float, float> Dragged;
        public event Action ResetRequested;

        private readonly VisualElement _rtSurface;
        private readonly Label _osdTopLeft;
        private readonly Label _osdTopRight;
        private readonly Label _osdBotLeft;
        private readonly Label _osdBotRight;
        private readonly Button _resetBtn;

        private bool _dragging;
        private Vector2 _lastPos;
        private double _lastTapTime;

        public GastricViewportElement(bool isFullscreen)
        {
            AddToClassList(isFullscreen ? "gastric-viewport-fullscreen" : "gastric-viewport-frame");

            _rtSurface = new VisualElement();
            _rtSurface.style.width = Length.Percent(100);
            _rtSurface.style.height = Length.Percent(100);
            Add(_rtSurface);

            _osdTopLeft = new Label("● 胃体 · 顺镜");
            _osdTopLeft.AddToClassList("osd-top-left");
            _osdTopLeft.pickingMode = PickingMode.Ignore;
            Add(_osdTopLeft);

            _osdTopRight = new Label("pH 1.8");
            _osdTopRight.AddToClassList("osd-top-right");
            _osdTopRight.pickingMode = PickingMode.Ignore;
            Add(_osdTopRight);

            _osdBotLeft = new Label("慢波 3.0 cpm · 9 mmHg");
            _osdBotLeft.AddToClassList("osd-bottom-left");
            _osdBotLeft.pickingMode = PickingMode.Ignore;
            Add(_osdBotLeft);

            _osdBotRight = new Label("胃皱襞起伏");
            _osdBotRight.AddToClassList("osd-bottom-right");
            _osdBotRight.pickingMode = PickingMode.Ignore;
            Add(_osdBotRight);

            _resetBtn = new Button(() => ResetRequested?.Invoke()) { text = "双击复位" };
            _resetBtn.AddToClassList("osd-reset-btn");
            Add(_resetBtn);

            _rtSurface.RegisterCallback<PointerDownEvent>(OnDown);
            _rtSurface.RegisterCallback<PointerMoveEvent>(OnMove);
            _rtSurface.RegisterCallback<PointerUpEvent>(OnUp);
        }

        public void BindRenderTexture(RenderTexture rt)
        {
            if (rt != null)
            {
                _rtSurface.style.backgroundImage = Background.FromRenderTexture(rt);
                _rtSurface.style.backgroundSize = new BackgroundSize(BackgroundSizeType.Cover);
            }
        }

        public void UpdateOsd(string topLeft, string topRight, string botLeft, string botRight, string resetText)
        {
            _osdTopLeft.text = topLeft;
            _osdTopRight.text = topRight;
            _osdBotLeft.text = botLeft;
            _osdBotRight.text = botRight;
            _resetBtn.text = resetText;
        }

        private void OnDown(PointerDownEvent evt)
        {
            double now = Time.realtimeSinceStartupAsDouble;
            if (now - _lastTapTime < 0.30)
            {
                ResetRequested?.Invoke();
                _lastTapTime = 0;
                evt.StopPropagation();
                return;
            }
            _lastTapTime = now;
            _dragging = true;
            _lastPos = evt.position;
            _rtSurface.CapturePointer(evt.pointerId);
            evt.StopPropagation();
        }

        private void OnMove(PointerMoveEvent evt)
        {
            if (!_dragging) return;
            Vector2 delta = (Vector2)evt.position - _lastPos;
            _lastPos = evt.position;
            Dragged?.Invoke(delta.x * 0.22f, -delta.y * 0.20f);
            evt.StopPropagation();
        }

        private void OnUp(PointerUpEvent evt)
        {
            if (!_dragging) return;
            _dragging = false;
            _rtSurface.ReleasePointer(evt.pointerId);
            evt.StopPropagation();
        }
    }
}
