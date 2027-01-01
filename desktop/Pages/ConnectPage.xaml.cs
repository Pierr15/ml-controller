using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using MlController.Controls;
using MlController.Core;

namespace MlController.Pages;

/// <summary>Halaman pertama: kode, QR, alamat, dan bagian mana di jalur HP, PC, MuMu yang belum siap.</summary>
public partial class ConnectPage : UserControl, IPage
{
    readonly Session _session;
    readonly IShell _shell;

    internal ConnectPage(Session session, IShell shell)
    {
        _session = session;
        _shell = shell;
        InitializeComponent();
    }

    bool Running => _session.Server is ServerState.Running or ServerState.Starting;

    public void Enter() => Refresh();

    public void Leave()
    {
    }

    public void Refresh()
    {
        var joined = _session.Phone == PhoneState.Connected;
        WaitingView.Visibility = joined ? Visibility.Collapsed : Visibility.Visible;
        JoinedView.Visibility = joined ? Visibility.Visible : Visibility.Collapsed;
        if (joined)
        {
            ShowRoute(BigPhoneNode, BigPcNode, BigMumuNode, large: true);
            JoinedNote.Text = "Buka Mobile Legends di MuMu, lalu mainkan dari HP."
                + (_session.Preferences.StayOn && _session.Mumu == MumuState.Ready ? " Jendela ini boleh ditutup." : "");
        }
        else
        {
            ShowRoute(PhoneNode, PcNode, MumuNode, large: false);
            ShowCode();
            ShowAddresses();
        }
        Bottom.Show(joined ? JoinedBanner() : WaitingBanner());
    }

    void ShowRoute(RouteNode phone, RouteNode pc, RouteNode mumu, bool large)
    {
        var running = Running;
        var joined = _session.Phone == PhoneState.Connected;
        var ready = _session.Mumu == MumuState.Ready;
        phone.Show("Phone", joined ? _session.PhoneName : "HP", PhoneNote(running), PhoneLook(running), joined && running, large);
        pc.Show("Pc", "PC ini", PcNote(), running ? NodeLook.Head : NodeLook.Bad, ready && running, large);
        mumu.Show("Mumu", "MuMu", MumuNote(), _session.Mumu switch
        {
            MumuState.Ready => NodeLook.Joined,
            MumuState.Starting or MumuState.Joining => NodeLook.Waiting,
            _ => NodeLook.Bad,
        }, null, large);
    }

    string PcNote() => _session.Server switch
    {
        ServerState.Running => "Siap",
        ServerState.Starting => "Menyiapkan",
        ServerState.PortTaken => "Belum jalan",
        _ => "Berhenti",
    };

    string PhoneNote(bool running) => !running ? "Menunggu PC" : _session.Phone switch
    {
        PhoneState.Connected => "Tersambung lewat " + _session.PhoneVia switch
        {
            "debug" => "kabel",
            "usb" => "USB tethering",
            "wifi" => "WiFi",
            "hotspot" => "hotspot PC",
            _ => "jaringan",
        },
        PhoneState.Dropped => "Terputus, menunggu HP menyambung lagi",
        PhoneState.WrongCode => _session.CableReady ? "Kodenya belum cocok, tekan Kabel USB di HP" : "Kodenya belum cocok, ketik kode ini",
        PhoneState.Blocked => $"Kode salah 5 kali, tunggu {WaitText(_session.BlockedSeconds)}",
        PhoneState.WrongVersion => "Aplikasi di HP beda versi",
        _ => _session.CableReady ? "Menunggu HP menyambung" : "Menunggu kode diketik",
    };

    NodeLook PhoneLook(bool running) => _session.Phone switch
    {
        _ when !running => NodeLook.Waiting,
        PhoneState.Connected => NodeLook.Joined,
        PhoneState.Blocked or PhoneState.WrongVersion => NodeLook.Bad,
        _ => NodeLook.Waiting,
    };

    string MumuNote() => _session.Mumu switch
    {
        MumuState.Ready => "Siap",
        MumuState.Starting => "Sedang dibuka",
        MumuState.Joining => "Sedang disambungkan",
        MumuState.Refusing => "Menolak sambungan",
        MumuState.NotInstalled => "Belum terpasang",
        _ => "Belum dibuka",
    };

    static string WaitText(int seconds) => seconds < 60 ? $"{seconds} detik" : $"{(seconds + 59) / 60} menit";

    void ShowCode()
    {
        var code = _session.Code ?? "";
        var digits = new[] { Digit1, Digit2, Digit3, Digit4 };
        for (var i = 0; i < digits.Length; i++) digits[i].Text = i < code.Length ? code[i].ToString() : "";
        System.Windows.Automation.AutomationProperties.SetName(Digits, code.Length > 0 ? "Kode sesi " + string.Join(" ", code.ToCharArray()) : "Kode sesi belum siap");

        var hasQr = _session.Qr.Count > 0;
        Qr.Show(_session.Qr);
        QrPaper.Visibility = hasQr ? Visibility.Visible : Visibility.Collapsed;
        QrEmpty.Visibility = hasQr ? Visibility.Collapsed : Visibility.Visible;
        QrNote.Text = hasQr ? "Atau tekan QR di HP" : !Running ? "Belum siap" : _session.AddressesKnown ? "Belum ada alamat" : "Menyiapkan QR";
    }

    void ShowAddresses()
    {
        var tethering = _session.Tethering;
        var network = _session.Network;

        CableCard.IsHitTestVisible = CableCard.Focusable = !_session.CableReady && tethering == null;
        if (_session.CableReady) (CableNote.Text, CableTitle.Text) = ("Lewat kabel", "Tekan Kabel USB di HP");
        else if (tethering != null) (CableNote.Text, CableTitle.Text) = ("Lewat USB tethering, isi Alamat PC", Show(tethering));
        else (CableNote.Text, CableTitle.Text) = ("Kabel belum siap", "Lihat caranya");

        if (network == null)
        {
            (NetworkNote.Text, NetworkTitle.Text) = ("Lewat WiFi", !Running ? "Belum siap" : _session.AddressesKnown ? "PC belum tersambung ke WiFi" : "Mencari alamat");
        }
        else
        {
            NetworkNote.Text = network.Kind switch
            {
                "wifi" => "Lewat WiFi yang sama, isi Alamat PC",
                "hotspot" => "Lewat hotspot PC, isi Alamat PC",
                _ => "Lewat jaringan sama, isi Alamat PC",
            };
            NetworkTitle.Text = Show(network);
        }

        Hint.Text = !Running ? "Menunggu ML Controller di PC ini jalan"
            : _session.CableReady ? "Lewat kabel, tekan Kabel USB. Ketik hanya kalau diminta HP."
            : tethering != null || network != null ? "Pertama kali? Isi Alamat PC dulu."
            : _session.AddressesKnown ? "Colok HP dengan kabel, atau sambungkan PC ke WiFi dulu."
            : "Mencari alamat PC ini";
    }

    /// <summary>Port bawaan tidak perlu diketik di HP, jadi tidak ditulis.</summary>
    string Show(PcAddress entry) =>
        _session.Preferences.Port == Preferences.DefaultPort ? entry.Address : $"{entry.Address}:{_session.Preferences.Port}";

    BannerContent JoinedBanner() => ServerBanner() ?? MumuBanner() ?? OutdatedBanner() ?? new BannerContent
    {
        Icon = "Phone",
        Title = "Kode untuk menyambung lagi",
        Note = "Tetap sama selama ML Controller menyala",
        Big = _session.Code,
    };

    /// <summary>Yang menghalangi permainan didahulukan, baru petunjuk dan kabar versi baru.</summary>
    BannerContent WaitingBanner() => ServerBanner() ?? CodeBanner() ?? MumuBanner() ?? NetworkBanner() ?? VersionBanner()
        ?? (_session.Preferences.PhoneSeen ? UpdateBanner() : null) ?? TetheringBanner() ?? ReadyBanner();

    BannerContent ReadyBanner() => _session.Preferences.PhoneSeen
        ? new BannerContent
        {
            Icon = "Done",
            Tone = Tone.Good,
            Title = "PC dan MuMu sudah siap",
            Note = (_session.CableReady ? "Tekan Kabel USB di HP" : "Ketik kodenya di HP") + ", lalu mainkan Mobile Legends",
        }
        : new BannerContent
        {
            Icon = "Install",
            Title = "HP belum punya aplikasinya?",
            Note = "Colok HP, lalu pasang dari sini",
            Secondary = new BannerButton { Text = "Pasang ke HP", Click = () => _shell.Open(PageName.Install) },
        };

    BannerContent ServerBanner() => _session.Server switch
    {
        ServerState.PortTaken => new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "ML Controller lain masih menyala",
            Note = "Tutup dulu, lalu coba lagi",
            Primary = new BannerButton { Text = "Coba lagi", Click = _session.StartServer },
        },
        ServerState.Stopped => new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "ML Controller berhenti sendiri",
            Note = "Kodenya tetap sama setelah dijalankan lagi",
            Primary = new BannerButton { Text = "Jalankan lagi", Click = _session.StartServer },
        },
        _ => null,
    };

    BannerContent CodeBanner() => _session.Phone != PhoneState.Blocked ? null : new BannerContent
    {
        Icon = "Alert",
        Tone = Tone.Bad,
        Title = "Kodenya belum cocok",
        Note = _session.CableReady ? "Tekan Kabel USB di HP, atau tunggu lalu ketik kode yang tampil di sini"
            : "Tunggu sebentar, lalu ketik kode yang tampil di sini",
    };

    BannerContent MumuBanner() => _session.Mumu switch
    {
        MumuState.NotInstalled => new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "MuMu belum terpasang",
            Note = "Pasang MuMu dulu, lalu kembali ke sini",
            Primary = new BannerButton { Text = "Unduh MuMu", Click = () => Process.Start("https://www.mumuplayer.com/") },
        },
        MumuState.Closed => new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "MuMu belum dibuka",
            Note = "Buka MuMu, lalu masuk ke Mobile Legends",
            Primary = new BannerButton { Text = "Buka MuMu", Click = () => _ = _session.OpenMumu() },
        },
        MumuState.Starting => new BannerContent
        {
            Icon = "Mumu",
            Title = "MuMu sedang dibuka",
            Note = "Tunggu sampai layar utamanya tampil, lalu buka Mobile Legends",
        },
        MumuState.Joining => new BannerContent
        {
            Icon = "Mumu",
            Title = "MuMu sedang disambungkan",
            Note = "Biasanya hanya beberapa detik",
        },
        MumuState.Refusing => new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "MuMu belum bisa disambungkan",
            Note = "MuMu sudah terbuka, tapi ada satu pengaturan yang perlu diubah",
            Primary = new BannerButton { Text = "Lihat caranya", Click = () => _shell.Open(PageName.Check) },
        },
        _ => null,
    };

    /// <summary>Firewall hanya menahan jaringan; HP yang bisa lewat kabel tidak perlu tahu.</summary>
    BannerContent NetworkBanner()
    {
        if (_session.CableReady || !_session.AddressesKnown) return null;
        if (!_session.Addresses.Any())
        {
            return new BannerContent
            {
                Icon = "Wifi",
                Title = "PC belum tersambung ke jaringan",
                Note = "Colok HP dengan kabel, atau sambungkan PC ke WiFi",
                Secondary = new BannerButton { Text = "Cara lewat kabel", Click = () => _shell.Open(PageName.Install) },
            };
        }
        return _session.FirewallOpen != false ? null : new BannerContent
        {
            Icon = "Alert",
            Tone = Tone.Bad,
            Title = "Windows menahan sambungan dari HP",
            Note = "Tekan Izinkan, lalu pilih Ya (Yes) saat Windows bertanya",
            Primary = new BannerButton { Text = "Izinkan", Click = () => _ = _session.AllowFirewall() },
        };
    }

    BannerContent VersionBanner() => _session.Phone != PhoneState.WrongVersion ? null : new BannerContent
    {
        Icon = "Install",
        Tone = Tone.Bad,
        Title = "Aplikasi di HP beda versi",
        Note = "Colok HP untuk memperbaruinya",
        Primary = new BannerButton { Text = "Perbarui HP", Click = () => _shell.Open(PageName.Install) },
    };

    BannerContent OutdatedBanner() => !_session.PhoneOutdated ? null : new BannerContent
    {
        Icon = "Install",
        Title = $"Aplikasi di HP masih versi {_session.PhoneVersion?.ToString() ?? "lama"}",
        Note = "Tetap bisa dipakai. Colok HP untuk memperbaruinya",
        Secondary = new BannerButton { Text = "Perbarui HP", Click = () => _shell.Open(PageName.Install) },
    };

    BannerContent UpdateBanner()
    {
        if (!_session.HasUpdate) return null;
        var version = _session.Update.Version;
        if (_session.UpdateFile != null)
        {
            return new BannerContent
            {
                Icon = "Done",
                Tone = Tone.Good,
                Title = $"Versi {version} sudah diunduh",
                Note = "Kalau muncul peringatan biru, tekan More info, lalu Run anyway",
                Primary = new BannerButton { Text = "Pasang", Click = () => _shell.RunInstaller(_session.UpdateFile) },
            };
        }
        return new BannerContent
        {
            Icon = "Bell",
            Tone = Tone.Good,
            Title = $"Versi {version} sudah tersedia",
            Note = _session.DownloadFailed ? "Gagal diunduh. Cek internetnya, lalu coba lagi" : "Unduh, lalu pasang untuk memperbarui",
            Primary = new BannerButton
            {
                Text = _session.Downloading ? "Mengunduh" : "Unduh",
                Click = _session.Downloading ? null : () => _ = _session.DownloadUpdate(),
            },
            Secondary = _session.Downloading ? null : new BannerButton { Text = "Nanti", Click = _session.SkipUpdate },
        };
    }

    BannerContent TetheringBanner() => _session.CableReady || _session.Tethering == null ? null : new BannerContent
    {
        Icon = "Alert",
        Title = "Matikan data seluler di HP",
        Note = "Supaya PC tidak memakai kuota HP",
    };

    void OnCableCard(object sender, RoutedEventArgs e) => _shell.Open(PageName.Install);
}
