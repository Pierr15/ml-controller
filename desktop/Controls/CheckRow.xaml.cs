using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using MlController.Core;

namespace MlController.Controls;

/// <summary>Satu hasil pemeriksaan: satu baris kalau beres, dan cara memperbaikinya kalau bermasalah.</summary>
public partial class CheckRow : UserControl
{
    readonly Action _fix;

    internal CheckRow(Check check, Action fix)
    {
        _fix = fix;
        InitializeComponent();
        var bad = check.Result == CheckResult.Problem;
        Heading.Text = check.Title;
        Symbol.Data = (Geometry)FindResource(check.Result switch
        {
            CheckResult.Fine => "IconDone",
            CheckResult.Problem => "IconAlert",
            _ => "IconMinimize",
        });
        Symbol.Foreground = (Brush)FindResource(check.Result switch
        {
            CheckResult.Fine => "Accent",
            CheckResult.Problem => "DangerText",
            _ => "TextSecondary",
        });
        Side.Text = bad ? "" : check.Note ?? "";
        Rich.SetText(Help, bad ? check.Note : null);
        Help.Visibility = bad ? Visibility.Visible : Visibility.Collapsed;
        Fix.Visibility = bad && check.Action != CheckAction.None ? Visibility.Visible : Visibility.Collapsed;
        Fix.Content = check.ActionText;
        if (!bad) return;
        Back.Background = (Brush)FindResource("Raised");
        Back.CornerRadius = new CornerRadius(24);
        Back.Padding = new Thickness(20, 14, 12, 14);
        Symbol.VerticalAlignment = VerticalAlignment.Top;
    }

    void OnFix(object sender, RoutedEventArgs e) => _fix?.Invoke();
}
