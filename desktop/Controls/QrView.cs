using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Media;

namespace MlController.Controls;

/// <summary>QR dari baris-baris 0 dan 1. Tiap kotaknya tepat beberapa piksel layar, supaya mudah dibaca kamera.</summary>
public sealed class QrView : FrameworkElement
{
    IReadOnlyList<string> _rows = Array.Empty<string>();

    public QrView() => AutomationProperties.SetName(this, "QR untuk dipindai dari aplikasi ML Controller di HP");

    public void Show(IReadOnlyList<string> rows)
    {
        if (ReferenceEquals(rows, _rows)) return;
        _rows = rows;
        InvalidateVisual();
    }

    protected override void OnRender(DrawingContext drawing)
    {
        if (_rows.Count == 0) return;
        var scale = VisualTreeHelper.GetDpi(this).DpiScaleX;
        var cell = Math.Floor(ActualWidth * scale / _rows.Count) / scale;
        var start = Math.Round((ActualWidth - cell * _rows.Count) / 2 * scale) / scale;
        var shape = new StreamGeometry();
        using (var path = shape.Open())
        {
            for (var y = 0; y < _rows.Count; y++)
            for (var x = 0; x < _rows[y].Length; x++)
            {
                if (_rows[y][x] != '1') continue;
                var length = 1;
                while (x + length < _rows[y].Length && _rows[y][x + length] == '1') length++;
                var (left, top) = (start + x * cell, start + y * cell);
                path.BeginFigure(new Point(left, top), true, true);
                path.LineTo(new Point(left + length * cell, top), false, false);
                path.LineTo(new Point(left + length * cell, top + cell), false, false);
                path.LineTo(new Point(left, top + cell), false, false);
                x += length;
            }
        }
        RenderOptions.SetEdgeMode(this, EdgeMode.Aliased);
        drawing.DrawGeometry((Brush)FindResource("Page"), null, shape);
    }
}
