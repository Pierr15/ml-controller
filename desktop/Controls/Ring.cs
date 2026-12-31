using System;
using System.Windows;
using System.Windows.Media;

namespace MlController.Controls;

/// <summary>Cincin di sekeliling ikon. Terputus menjadi empat lengkung selama belum tersambung.</summary>
public sealed class Ring : FrameworkElement
{
    const int Arcs = 4;
    const double ArcDegrees = 63;

    public static readonly DependencyProperty BrushProperty = DependencyProperty.Register(
        nameof(Brush), typeof(Brush), typeof(Ring),
        new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty BrokenProperty = DependencyProperty.Register(
        nameof(Broken), typeof(bool), typeof(Ring),
        new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty ThicknessProperty = DependencyProperty.Register(
        nameof(Thickness), typeof(double), typeof(Ring),
        new FrameworkPropertyMetadata(2.5, FrameworkPropertyMetadataOptions.AffectsRender));

    public Brush Brush
    {
        get => (Brush)GetValue(BrushProperty);
        set => SetValue(BrushProperty, value);
    }

    public bool Broken
    {
        get => (bool)GetValue(BrokenProperty);
        set => SetValue(BrokenProperty, value);
    }

    public double Thickness
    {
        get => (double)GetValue(ThicknessProperty);
        set => SetValue(ThicknessProperty, value);
    }

    protected override void OnRender(DrawingContext drawing)
    {
        if (Brush == null || ActualWidth <= Thickness) return;
        var pen = new Pen(Brush, Thickness) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round };
        var center = new Point(ActualWidth / 2, ActualHeight / 2);
        var radius = (ActualWidth - Thickness) / 2;
        if (!Broken)
        {
            drawing.DrawEllipse(null, pen, center, radius, radius);
            return;
        }
        var shape = new StreamGeometry();
        using (var path = shape.Open())
        {
            for (var i = 0; i < Arcs; i++)
            {
                var from = 360.0 / Arcs * i;
                path.BeginFigure(At(center, radius, from), false, false);
                path.ArcTo(At(center, radius, from + ArcDegrees), new Size(radius, radius), 0, false, SweepDirection.Clockwise, true, false);
            }
        }
        drawing.DrawGeometry(null, pen, shape);
    }

    static Point At(Point center, double radius, double degrees)
    {
        var angle = degrees * Math.PI / 180;
        return new Point(center.X + radius * Math.Cos(angle), center.Y + radius * Math.Sin(angle));
    }
}
