using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Media;

namespace MlController.Controls;

/// <summary>Teks dengan **bagian penting** yang dibuat putih, misalnya nama menu yang harus dicari di HP.</summary>
public static class Rich
{
    public static readonly DependencyProperty TextProperty = DependencyProperty.RegisterAttached(
        "Text", typeof(string), typeof(Rich), new PropertyMetadata(null, OnTextChanged));

    public static string GetText(DependencyObject target) => (string)target.GetValue(TextProperty);

    public static void SetText(DependencyObject target, string value) => target.SetValue(TextProperty, value);

    static void OnTextChanged(DependencyObject target, DependencyPropertyChangedEventArgs e)
    {
        var block = (TextBlock)target;
        block.Inlines.Clear();
        var parts = ((string)e.NewValue ?? "").Split(new[] { "**" }, System.StringSplitOptions.None);
        for (var i = 0; i < parts.Length; i++)
        {
            var run = new Run(parts[i]);
            if (i % 2 == 1)
            {
                run.FontWeight = FontWeights.Medium;
                run.Foreground = (Brush)Application.Current.FindResource("Text");
            }
            block.Inlines.Add(run);
        }
    }
}
