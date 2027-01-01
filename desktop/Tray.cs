using System;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;
using MlController.Core;
using Forms = System.Windows.Forms;

namespace MlController;

/// <summary>Ikon di dekat jam, menunya, dan pemberitahuan saat jendela pertama kali ditutup.</summary>
sealed class Tray : IDisposable
{
    static readonly TimeSpan NoticeTime = TimeSpan.FromSeconds(15);

    /// <summary>Jarak menu dan pemberitahuan dari bilah tugas dan tepi layar.</summary>
    const double Gap = 12;

    const uint KeepSize = 0x1, KeepOrder = 0x4, KeepInactive = 0x10;

    readonly Session _session;
    readonly Forms.NotifyIcon _icon;
    Window _popup;

    public event Action OpenWanted;
    public event Action ExitWanted;

    public Tray(Session session)
    {
        _session = session;
        using var stream = Application.GetResourceStream(new Uri("pack://application:,,,/icon/ml-controller.ico")).Stream;
        _icon = new Forms.NotifyIcon
        {
            Icon = new System.Drawing.Icon(stream, Forms.SystemInformation.SmallIconSize),
            Text = "ML Controller",
            Visible = true,
        };
        _icon.MouseUp += (_, e) =>
        {
            if (e.Button == Forms.MouseButtons.Left) OpenWanted?.Invoke();
            else if (e.Button == Forms.MouseButtons.Right) ShowMenu();
        };
        session.Changed += () => _icon.Text = "ML Controller, " + StateText().ToLowerInvariant().Replace("hp ", "HP ").Replace("mumu", "MuMu");
    }

    string StateText() => _session.Server is ServerState.Stopped or ServerState.PortTaken ? "Berhenti"
        : _session.Phone == PhoneState.Connected ? "HP tersambung"
        : "Menunggu HP";

    void ShowMenu()
    {
        var joined = _session.Phone == PhoneState.Connected;
        var list = new StackPanel { Width = 236, Margin = new Thickness(6) };
        var state = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(14, 10, 14, 12) };
        state.Children.Add(new System.Windows.Shapes.Ellipse { Width = 10, Height = 10, Fill = Brush(joined ? "Accent" : "RingBrush"), Margin = new Thickness(0, 0, 12, 0) });
        state.Children.Add(new TextBlock
        {
            Style = Style("Note"),
            Text = joined && _session.PhoneName != "HP" ? $"{_session.PhoneName} tersambung" : StateText(),
            MaxWidth = 186,
            TextTrimming = TextTrimming.CharacterEllipsis,
            TextWrapping = TextWrapping.NoWrap,
        });
        list.Children.Add(state);
        list.Children.Add(MenuButton("Buka", () => OpenWanted?.Invoke()));
        list.Children.Add(MenuButton("Keluar", () => ExitWanted?.Invoke()));

        var popup = Popup(list, Forms.Cursor.Position);
        popup.Deactivated += (_, _) => ClosePopup(popup);
        popup.PreviewKeyDown += (_, e) =>
        {
            if (e.Key == Key.Escape) ClosePopup(popup);
        };
        popup.Show();
        popup.Activate();
        list.Children[1].Focus();
    }

    public void ExplainOnce()
    {
        if (_session.Preferences.TrayExplained) return;
        _session.Preferences.TrayExplained = true;
        _session.Preferences.Save();

        var text = new StackPanel { Width = 256 };
        text.Children.Add(new TextBlock { Style = Style("RowTitle"), Text = "ML Controller masih menyala" });
        text.Children.Add(new TextBlock
        {
            Style = Style("Note"),
            Margin = new Thickness(0, 2, 0, 0),
            Text = "Untuk membukanya lagi, klik ikonnya di dekat jam. Kalau tidak terlihat, klik dulu panah kecil di sebelahnya. "
                + "Untuk mematikannya, klik kanan ikon itu, lalu pilih Keluar.",
        });
        var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(16) };
        row.Children.Add(new Image
        {
            Source = System.Windows.Media.Imaging.BitmapFrame.Create(new Uri("pack://application:,,,/icon/komet.png")),
            Width = 40,
            Height = 40,
            Margin = new Thickness(0, 0, 12, 0),
            VerticalAlignment = VerticalAlignment.Top,
        });
        row.Children.Add(text);

        var popup = Popup(row, null);
        popup.ShowActivated = false; // jangan merebut keyboard dari permainan
        popup.MouseLeftButtonUp += (_, _) => ClosePopup(popup);
        popup.Show();
        var timer = new DispatcherTimer { Interval = NoticeTime };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            ClosePopup(popup);
        };
        timer.Start();
    }

    Button MenuButton(string text, Action click)
    {
        var button = new Button
        {
            Style = Style("PillButton"),
            Background = Brushes.Transparent,
            Tag = Brush("Raised"),
            Height = 40,
            Padding = new Thickness(14, 0, 14, 0),
            Content = new TextBlock { Text = text, Width = 208 },
        };
        button.Click += (_, _) =>
        {
            ClosePopup(_popup);
            click();
        };
        return button;
    }

    /// <summary>Jendela kecil yang menempel ke bilah tugas, di dekat [click] kalau ada.</summary>
    Window Popup(UIElement content, System.Drawing.Point? click)
    {
        ClosePopup(_popup);
        var popup = new Window
        {
            WindowStyle = WindowStyle.None,
            AllowsTransparency = true,
            Background = Brushes.Transparent,
            Foreground = Brush("Text"),
            FontFamily = (FontFamily)Application.Current.FindResource("Outfit"),
            FontSize = 14,
            ShowInTaskbar = false,
            Topmost = true,
            ResizeMode = ResizeMode.NoResize,
            SizeToContent = SizeToContent.WidthAndHeight,
            WindowStartupLocation = WindowStartupLocation.Manual,
            UseLayoutRounding = true,
            Title = "ML Controller",
            Content = new Border
            {
                Background = Brush("Card"),
                BorderBrush = Brush("RaisedStrong"),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(20),
                Child = content,
            },
        };
        popup.SizeChanged += (_, _) => Place(popup, click);
        _popup = popup;
        return popup;
    }

    /// <summary>Dalam piksel, bukan satuan WPF, supaya tepat juga di layar kedua yang skalanya berbeda.</summary>
    static void Place(Window popup, System.Drawing.Point? click)
    {
        var scale = VisualTreeHelper.GetDpi(popup);
        var size = new System.Drawing.Size(
            (int)Math.Ceiling(popup.ActualWidth * scale.DpiScaleX), (int)Math.Ceiling(popup.ActualHeight * scale.DpiScaleY));
        var spot = Taskbar.PlaceNear(click, size, (int)Math.Round(Gap * scale.DpiScaleX));
        SetWindowPos(new WindowInteropHelper(popup).Handle, IntPtr.Zero, spot.X, spot.Y, 0, 0, KeepSize | KeepOrder | KeepInactive);
    }

    /// <summary>Tutup menu atau pemberitahuan yang masih tampil, misalnya karena jendelanya sudah dibuka lagi.</summary>
    public void ClosePopup() => ClosePopup(_popup);

    void ClosePopup(Window popup)
    {
        if (popup == null || popup != _popup) return;
        _popup = null; // Close() memicu Deactivated, yang memanggil fungsi ini lagi
        popup.Close();
    }

    static Brush Brush(string key) => (Brush)Application.Current.FindResource(key);

    static Style Style(string key) => (Style)Application.Current.FindResource(key);

    public void Dispose()
    {
        ClosePopup(_popup);
        _icon.Visible = false;
        _icon.Dispose();
    }

    [DllImport("user32.dll")]
    static extern bool SetWindowPos(IntPtr window, IntPtr after, int x, int y, int width, int height, uint flags);
}
