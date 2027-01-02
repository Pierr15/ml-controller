using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Threading;

namespace MlController.Core;

enum ServerState
{
    Starting,
    Running,

    /// <summary>Port-nya dipakai program lain, biasanya server lama di terminal.</summary>
    PortTaken,
    Stopped,
}

enum PhoneState
{
    Waiting,
    Connected,

    /// <summary>Sambungannya putus sendiri; HP sedang mencoba menyambung lagi.</summary>
    Dropped,
    WrongCode,

    /// <summary>Lima kali salah kode; lihat <see cref="Session.BlockedSeconds"/>.</summary>
    Blocked,
    WrongVersion,
}

enum MumuState
{
    NotInstalled,
    Closed,

    /// <summary>Jendelanya sudah terbuka, Android di dalamnya belum menyala.</summary>
    Starting,

    /// <summary>Android-nya sudah menyala; server sedang menyambung, atau menyambung lagi setelah terputus.</summary>
    Joining,

    /// <summary>Android-nya sudah menyala, tapi ADB-nya tidak menjawab.</summary>
    Refusing,
    Ready,
}

sealed class PcAddress
{
    public string Address { get; set; }

    /// <summary>usb (tethering), debug (kabel lewat adb), hotspot, wifi, lan, atau virtual.</summary>
    public string Kind { get; set; }
}

/// <summary>
/// Semua yang diketahui jendela tentang server, HP, dan MuMu. Hanya disentuh di thread tampilan; setiap perubahan
/// memanggil <see cref="Changed"/>, lalu halaman yang terlihat menggambar dirinya lagi.
/// </summary>
sealed class Session
{
    static readonly TimeSpan MumuEvery = TimeSpan.FromSeconds(3);
    static readonly TimeSpan MumuEveryHidden = TimeSpan.FromSeconds(10);

    /// <summary>Server menyambung ke MuMu paling lama beberapa detik setelah Android-nya menyala.</summary>
    static readonly TimeSpan MumuPatience = TimeSpan.FromSeconds(20);
    static readonly TimeSpan OpeningPatience = TimeSpan.FromSeconds(30);
    static readonly TimeSpan DroppedPatience = TimeSpan.FromSeconds(60);
    static readonly TimeSpan RestartEvery = TimeSpan.FromMinutes(1);
    static readonly TimeSpan UpdateEvery = TimeSpan.FromDays(1);

    readonly Dispatcher _dispatcher = Dispatcher.CurrentDispatcher;
    readonly DispatcherTimer _clock;
    ServerProcess _server;
    DateTime _startedAt;

    public event Action Changed;

    public Preferences Preferences { get; }

    public ServerState Server { get; private set; }
    public string Code { get; private set; }
    public string Adb { get; private set; }
    public IReadOnlyList<PcAddress> Addresses { get; private set; } = Array.Empty<PcAddress>();

    /// <summary>Alamatnya sudah pernah dibaca; sebelum itu kosong belum berarti PC tanpa jaringan.</summary>
    public bool AddressesKnown { get; private set; }
    public IReadOnlyList<string> Qr { get; private set; } = Array.Empty<string>();

    public PhoneState Phone { get; private set; }
    public string PhoneName { get; private set; }
    public string PhoneVia { get; private set; }

    /// <summary>Versi aplikasi di HP yang tersambung, atau null untuk versi sebelum 1.5.0.</summary>
    public Version PhoneVersion { get; private set; }
    DateTime _phoneSince;
    DateTime _blockedUntil;

    public MumuState Mumu { get; private set; } = MumuState.Closed;
    public IReadOnlyList<MumuPlayer> MumuPlayers { get; private set; } = Array.Empty<MumuPlayer>();
    string _mumuManager;
    bool _mumuReady;
    bool _mumuReading;
    DateTime _mumuReadAt;
    DateTime? _mumuStartedAt;
    DateTime _mumuOpenedAt;
    string _mumuAddress = "127.0.0.1:16384";

    /// <summary>False kalau Windows Firewall menahan HP, null kalau belum atau tidak bisa dibaca.</summary>
    public bool? FirewallOpen { get; private set; }

    /// <summary>Versi baru di GitHub, atau null.</summary>
    public Release Update { get; private set; }

    /// <summary>Pemasang versi baru yang sudah diunduh.</summary>
    public string UpdateFile { get; private set; }
    public bool Downloading { get; private set; }
    public bool DownloadFailed { get; private set; }

    /// <summary>MuMu dan jaringan lebih jarang diperiksa selama jendelanya tertutup.</summary>
    public bool WindowVisible { get; set; }

    public Session(Preferences preferences)
    {
        Preferences = preferences;
        _clock = new DispatcherTimer(TimeSpan.FromSeconds(1), DispatcherPriority.Background, (_, _) => Tick(), _dispatcher);
    }

    public int BlockedSeconds => Math.Max(0, (int)Math.Ceiling((_blockedUntil - DateTime.UtcNow).TotalSeconds));

    /// <summary>HP yang tercolok sudah mengizinkan PC ini, jadi tombol Kabel USB di HP bisa dipakai.</summary>
    public bool CableReady => Addresses.Any(entry => entry.Kind == "debug");

    public PcAddress Tethering => Addresses.FirstOrDefault(entry => entry.Kind == "usb");

    /// <summary>Alamat terbaik untuk HP yang tidak memakai kabel.</summary>
    public PcAddress Network => Addresses.FirstOrDefault(entry => entry.Kind is "wifi" or "hotspot" or "lan")
        ?? Addresses.FirstOrDefault(entry => entry.Kind == "virtual");

    /// <summary>Aplikasi di HP yang tersambung lebih lama dari yang dibawa aplikasi ini.</summary>
    public bool PhoneOutdated => Phone == PhoneState.Connected && (PhoneVersion == null || PhoneVersion < Places.Version);

    public bool HasUpdate => Update != null && Update.Version.ToString() != Preferences.SkippedVersion;

    public void Start()
    {
        _mumuManager = Core.Mumu.FindManager();
        StartServer();
        _ = CheckFirewall();
        _ = CheckUpdate();
    }

    /// <summary>Kodenya dipertahankan, supaya HP yang tadi tersambung bisa menyambung lagi sendiri.</summary>
    public void StartServer()
    {
        Server = ServerState.Starting;
        _startedAt = DateTime.UtcNow;
        _mumuReady = false;
        AddressesKnown = false;
        _server = ServerProcess.Start(new Dictionary<string, object>
        {
            ["kode"] = Code,
            ["adb"] = _mumuAddress,
            ["port"] = Preferences.Port,
            ["videoSize"] = Preferences.VideoSize,
            ["videoFps"] = Preferences.VideoFps,
            ["videoLog"] = Preferences.DelayLog,
            ["catatan"] = Places.DelayLog,
            ["catatanSambungan"] = Places.LinkLog,
        }, server =>
        {
            server.Reported += report => _dispatcher.BeginInvoke(new Action(() =>
            {
                if (server == _server) Read(report);
            }));
            server.Exited += () => _dispatcher.BeginInvoke(new Action(() =>
            {
                if (server == _server) OnServerExit();
            }));
        });
        if (_server == null) Server = ServerState.Stopped;
        Tick();
        Changed?.Invoke();
    }

    public async Task Stop()
    {
        _clock.Stop();
        var server = _server;
        _server = null;
        if (server != null) await server.Stop();
    }

    /// <summary>Simpan pengaturan dan kirim yang menyangkut video ke server. HP tidak terputus karenanya.</summary>
    public void ApplyPreferences()
    {
        Preferences.Save();
        if (Preferences.DelayLog) Directory.CreateDirectory(Places.Data);
        _server?.Send(new Dictionary<string, object>
        {
            ["tipe"] = "atur",
            ["videoSize"] = Preferences.VideoSize,
            ["videoFps"] = Preferences.VideoFps,
            ["videoLog"] = Preferences.DelayLog,
        });
        Changed?.Invoke();
    }

    public void ChooseMumu(string index)
    {
        Preferences.Mumu = index;
        Preferences.Save();
        _ = ReadMumu();
        Changed?.Invoke();
    }

    public async Task OpenMumu()
    {
        if (_mumuManager == null) return;
        _mumuOpenedAt = DateTime.UtcNow;
        DeriveMumu();
        var index = Core.Mumu.Choose(MumuPlayers, Preferences.Mumu)?.Index ?? "0";
        await Core.Mumu.Open(_mumuManager, index);
        await ReadMumu();
    }

    public async Task CheckFirewall()
    {
        var open = await Firewall.IsAllowed(Places.Node, Preferences.Port);
        if (open == FirewallOpen) return;
        FirewallOpen = open;
        Changed?.Invoke();
    }

    public async Task<bool> AllowFirewall()
    {
        var allowed = await Firewall.AskToAllow();
        await CheckFirewall();
        return allowed;
    }

    public async Task CheckUpdate()
    {
        if (!Preferences.CheckUpdates || DateTime.UtcNow - Preferences.LastUpdateCheck < UpdateEvery) return;
        Preferences.LastUpdateCheck = DateTime.UtcNow;
        Preferences.Save();
        Update = await Updates.Find(Places.Version);
        Changed?.Invoke();
    }

    public void SkipUpdate()
    {
        Preferences.SkippedVersion = Update?.Version.ToString();
        Preferences.Save();
        Changed?.Invoke();
    }

    public async Task DownloadUpdate()
    {
        if (Update == null || Downloading) return;
        Downloading = true;
        DownloadFailed = false;
        Changed?.Invoke();
        UpdateFile = await Updates.Download(Update, Places.Downloads);
        Downloading = false;
        DownloadFailed = UpdateFile == null;
        Changed?.Invoke();
    }

    void Tick()
    {
        var now = DateTime.UtcNow;
        if (Phone == PhoneState.Dropped && now - _phoneSince > DroppedPatience) SetPhone(PhoneState.Waiting);
        if (Phone == PhoneState.Blocked)
        {
            if (BlockedSeconds == 0) SetPhone(PhoneState.WrongCode);
            else Changed?.Invoke();
        }

        // Selama MuMu siap tidak ada yang perlu ditanyakan, dan server mengabarkan sendiri kalau putus.
        if (!_mumuReady && now - _mumuReadAt > (WindowVisible ? MumuEvery : MumuEveryHidden)) _ = ReadMumu();
        if (now - Preferences.LastUpdateCheck > UpdateEvery) _ = CheckUpdate();
    }

    internal void Read(Json report)
    {
        switch (report.Text("tipe"))
        {
            case "jalan":
                Server = ServerState.Running;
                Code = report.Text("kode");
                Adb = report.Text("adb");
                break;
            case "adb":
                Adb = report.Text("lokasi");
                break;
            case "alamat":
                AddressesKnown = true;
                Addresses = report.Children("alamat")
                    .Select(entry => new PcAddress { Address = entry.Text("alamat"), Kind = entry.Text("jenis") })
                    .ToList();
                Qr = report.Texts("qr").ToList();
                break;
            case "mumu":
                _mumuReady = report.Flag("siap");
                if (_mumuReady) _mumuStartedAt = null;
                DeriveMumu();
                break;
            case "hp":
                ReadPhone(report);
                break;
            case "ditolak":
                ReadRejection(report.Number("status"), report.Number("tunggu"));
                break;
            case "gagal":
                Server = report.Text("sebab") == "port" ? ServerState.PortTaken : ServerState.Stopped;
                break;
        }
        Changed?.Invoke();
    }

    void ReadPhone(Json report)
    {
        if (!report.Flag("tersambung"))
        {
            SetPhone(report.Flag("sengaja") ? PhoneState.Waiting : PhoneState.Dropped);
            return;
        }
        PhoneName = report.Text("nama") ?? "HP";
        PhoneVia = report.Text("lewat");
        PhoneVersion = Phones.ParseVersion(report.Text("versi"));
        SetPhone(PhoneState.Connected);
        if (Preferences.PhoneSeen) return;
        Preferences.PhoneSeen = true;
        Preferences.Save();
    }

    void ReadRejection(int status, int seconds)
    {
        if (Phone == PhoneState.Connected) return; // HP lain; yang sedang dipakai bermain tidak terganggu
        switch (status)
        {
            case 401:
                SetPhone(PhoneState.WrongCode);
                break;
            case 426:
                SetPhone(PhoneState.WrongVersion);
                break;
            case 429:
                _blockedUntil = DateTime.UtcNow.AddSeconds(seconds);
                SetPhone(PhoneState.Blocked);
                break;
        }
    }

    void SetPhone(PhoneState state)
    {
        Phone = state;
        _phoneSince = DateTime.UtcNow;
        Changed?.Invoke();
    }

    /// <summary>Server yang mati mendadak dijalankan lagi sekali; kalau segera mati lagi, pemakai yang memutuskan.</summary>
    void OnServerExit()
    {
        _server = null;
        _mumuReady = false;
        if (Phone == PhoneState.Connected) SetPhone(PhoneState.Dropped);
        if (Server is ServerState.Running && DateTime.UtcNow - _startedAt > RestartEvery)
        {
            StartServer();
            return;
        }
        if (Server is not ServerState.PortTaken) Server = ServerState.Stopped;
        DeriveMumu();
        Changed?.Invoke();
    }

    public async Task ReadMumu()
    {
        if (_mumuReading) return;
        _mumuReading = true;
        try
        {
            _mumuManager ??= await Task.Run(Core.Mumu.FindManager);
            var players = _mumuManager == null ? null : await Core.Mumu.List(_mumuManager);
            _mumuReadAt = DateTime.UtcNow;
            MumuPlayers = players ?? new List<MumuPlayer>();
        }
        finally
        {
            _mumuReading = false;
        }
        var chosen = Core.Mumu.Choose(MumuPlayers, Preferences.Mumu);
        if (chosen is { Port: > 0 } && $"127.0.0.1:{chosen.Port}" != _mumuAddress)
        {
            _mumuAddress = $"127.0.0.1:{chosen.Port}";
            _server?.Send(new Dictionary<string, object> { ["tipe"] = "atur", ["adb"] = _mumuAddress });
        }
        DeriveMumu();
    }

    void DeriveMumu()
    {
        var now = DateTime.UtcNow;
        var chosen = Core.Mumu.Choose(MumuPlayers, Preferences.Mumu);
        if (chosen is not { Started: true }) _mumuStartedAt = null;
        else if (!_mumuReady) _mumuStartedAt ??= now;

        var state = MumuState.Closed;
        if (_mumuReady) state = MumuState.Ready;
        else if (_mumuManager == null) state = MumuState.NotInstalled;
        else if (chosen is { Started: true }) state = now - _mumuStartedAt < MumuPatience ? MumuState.Joining : MumuState.Refusing;
        else if (chosen is { Opened: true } || now - _mumuOpenedAt < OpeningPatience) state = MumuState.Starting;

        if (state == Mumu) return;
        Mumu = state;
        Changed?.Invoke();
    }
}
