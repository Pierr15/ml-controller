using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using MlController.Controls;
using MlController.Core;
using MlController.Pages;

namespace MlController;

public partial class MainWindow : Window, IShell
{
    const int CornerPreference = 33;
    const int RoundCorners = 2;
    const int BorderColor = 34;

    readonly Session _session;
    readonly Dictionary<PageName, IPage> _pages = new();
    readonly Dictionary<PageName, RadioButton> _buttons = new();
    IPage _current;

    /// <summary>Tombol tutup ditekan. Aplikasi yang memutuskan menyembunyikan jendela atau keluar.</summary>
    internal event Action CloseWanted;

    internal event Action<string> InstallerWanted;

    /// <summary>Benar-benar ditutup, bukan disembunyikan.</summary>
    internal bool Leaving { get; set; }

    internal MainWindow(Session session)
    {
        _session = session;
        InitializeComponent();
        CloseButton.Tag = FindResource("Danger");
        VersionText.Text = $"Versi {Places.Version}";
        // Layar laptop kecil dengan skala 125% lebih pendek dari jendelanya; isinya digulir, tombol bawahnya tetap terlihat.
        Height = Math.Min(Height, SystemParameters.WorkArea.Height - 16);

        AddPage(PageName.Connect, "Sambungkan", "Connect", new ConnectPage(session, this));
        AddPage(PageName.Install, "Pasang ke HP", "Install", new InstallPage(session, this));
        AddPage(PageName.Check, "Periksa masalah", "Check", new CheckPage(session, this));
        AddPage(PageName.Settings, "Pengaturan", "Settings", new SettingsPage(session));
        Open(PageName.Connect);

        session.Changed += () =>
        {
            if (IsVisible) _current?.Refresh();
        };
        IsVisibleChanged += (_, _) => OnVisibleChanged();
        SourceInitialized += (_, _) => DecorateFrame();
    }

    void AddPage(PageName name, string title, string icon, IPage page)
    {
        var symbol = new Icon { Data = (Geometry)FindResource("Icon" + icon), Margin = new Thickness(0, 0, 12, 0) };
        var button = new RadioButton
        {
            Style = (Style)FindResource("NavButton"),
            GroupName = "halaman",
            Content = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Children = { symbol, new TextBlock { Text = title, VerticalAlignment = VerticalAlignment.Center } },
            },
        };
        System.Windows.Automation.AutomationProperties.SetName(button, title);
        button.Checked += (_, _) =>
        {
            symbol.Foreground = (Brush)FindResource("Accent");
            Show(name);
        };
        button.Unchecked += (_, _) => symbol.ClearValue(Controls.Icon.ForegroundProperty);
        Menu.Children.Add(button);
        _buttons[name] = button;
        _pages[name] = page;
    }

    internal void Open(PageName page) => _buttons[page].IsChecked = true;

    void IShell.Open(PageName page) => Open(page);

    public void RunInstaller(string file) => InstallerWanted?.Invoke(file);

    void Show(PageName name)
    {
        if (IsVisible) _current?.Leave();
        _current = _pages[name];
        Orbits.Visibility = name == PageName.Connect ? Visibility.Visible : Visibility.Hidden;
        PageHost.Content = _current;
        if (IsVisible) _current.Enter();
    }

    /// <summary>Jendela yang tersembunyi tidak menggambar dan tidak memeriksa HP.</summary>
    void OnVisibleChanged()
    {
        _session.WindowVisible = IsVisible;
        if (IsVisible) _current?.Enter();
        else _current?.Leave();
    }

    /// <summary>Tampilkan dan bawa ke depan, juga kalau sedang dikecilkan.</summary>
    internal void Reveal()
    {
        Show();
        if (WindowState == WindowState.Minimized) WindowState = WindowState.Normal;
        Activate();
    }

    protected override void OnClosing(CancelEventArgs e)
    {
        base.OnClosing(e);
        if (Leaving) return;
        e.Cancel = true;
        CloseWanted?.Invoke();
    }

    void OnClose(object sender, RoutedEventArgs e) => Close();

    void OnMinimize(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;

    /// <summary>Windows 11 membulatkan sudut dan mewarnai tepinya. Windows 10 tidak, jadi tepinya digambar sendiri.</summary>
    void DecorateFrame()
    {
        var handle = new WindowInteropHelper(this).Handle;
        var round = RoundCorners;
        var edge = 0x9A4034; // #34409A dengan urutan biru, hijau, merah
        var drawn = DwmSetWindowAttribute(handle, CornerPreference, ref round, sizeof(int)) == 0
            && DwmSetWindowAttribute(handle, BorderColor, ref edge, sizeof(int)) == 0;
        Frame.BorderThickness = new Thickness(drawn ? 0 : 1);
    }

    [DllImport("dwmapi.dll")]
    static extern int DwmSetWindowAttribute(IntPtr window, int attribute, ref int value, int size);
}
