using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace MlController.Controls;

enum StepState
{
    Later,
    Now,
    Done,
    Failed,
}

/// <summary>Satu langkah di halaman Pasang ke HP.</summary>
public partial class StepRow : UserControl
{
    internal StepRow(int number, StepState state, string title, string text = null)
    {
        InitializeComponent();
        var icon = state switch { StepState.Done => "Done", StepState.Failed => "Alert", _ => null };
        Fill.Fill = state switch
        {
            StepState.Done => Brush("Raised"),
            StepState.Later => Brush("Card"),
            _ => null,
        };
        Edge.Brush = state switch
        {
            StepState.Now => Brush("Accent"),
            StepState.Failed => Brush("Danger"),
            _ => null,
        };
        Number.Text = icon == null ? number.ToString() : "";
        Number.Foreground = Brush(state == StepState.Now ? "Text" : "TextSecondary");
        if (icon != null) Symbol.Data = (Geometry)FindResource("Icon" + icon);
        Symbol.Foreground = Brush(state == StepState.Failed ? "DangerText" : "Accent");
        Heading.Text = title;
        Heading.Foreground = Brush(state switch
        {
            StepState.Now => "Text",
            StepState.Failed => "DangerText",
            _ => "TextSecondary",
        });
        Rich.SetText(Text, text);
        Text.Visibility = text == null ? Visibility.Collapsed : Visibility.Visible;
    }

    Brush Brush(string key) => (Brush)FindResource(key);
}
