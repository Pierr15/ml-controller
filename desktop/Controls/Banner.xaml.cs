using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace MlController.Controls;

enum Tone
{
    Quiet,
    Good,
    Bad,
}

sealed class BannerButton
{
    public string Text { get; set; }

    /// <summary>Null berarti tombolnya tampil tapi tidak bisa ditekan, misalnya selama menunggu.</summary>
    public Action Click { get; set; }
}

sealed class BannerContent
{
    public string Icon { get; set; }
    public Tone Tone { get; set; }
    public string Title { get; set; }
    public string Note { get; set; }

    /// <summary>Angka besar di kanan, untuk kode sesi.</summary>
    public string Big { get; set; }
    public BannerButton Primary { get; set; }
    public BannerButton Secondary { get; set; }
}

/// <summary>Baris paling bawah halaman Sambungkan: satu hal yang paling perlu diketahui atau dilakukan saat itu.</summary>
public partial class Banner : UserControl
{
    BannerContent _content;

    public Banner() => InitializeComponent();

    internal void Show(BannerContent content)
    {
        _content = content;
        Symbol.Data = (Geometry)FindResource("Icon" + content.Icon);
        Symbol.Foreground = (Brush)FindResource(content.Tone switch
        {
            Tone.Good => "Accent",
            Tone.Bad => "DangerText",
            _ => "TextSecondary",
        });
        SetText(Heading, content.Title);
        SetText(Note, content.Note);
        SetText(Big, content.Big);
        Set(Primary, content.Primary);
        Set(Secondary, content.Secondary);
    }

    static void SetText(TextBlock block, string text)
    {
        block.Text = text ?? "";
        block.Visibility = string.IsNullOrEmpty(text) ? Visibility.Collapsed : Visibility.Visible;
    }

    static void Set(Button button, BannerButton content)
    {
        button.Visibility = content == null ? Visibility.Collapsed : Visibility.Visible;
        button.Content = content?.Text;
        button.IsEnabled = content?.Click != null;
        // Di atas kartu, latar tombol mati bawaan sama dengan warna kartunya.
        button.Opacity = 1;
    }

    void OnPrimary(object sender, RoutedEventArgs e) => _content?.Primary?.Click?.Invoke();

    void OnSecondary(object sender, RoutedEventArgs e) => _content?.Secondary?.Click?.Invoke();
}
