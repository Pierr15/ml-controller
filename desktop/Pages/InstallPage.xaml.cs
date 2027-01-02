using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using MlController.Controls;
using MlController.Core;

namespace MlController.Pages;

/// <summary>Memasang atau memperbarui aplikasi di HP yang tercolok. Langkahnya mengikuti keadaan HP.</summary>
public partial class InstallPage : UserControl, IPage
{
    static readonly TimeSpan Every = TimeSpan.FromSeconds(2);

    /// <summary>Lebar "Hapus aplikasi lama" dan "Batal", yang bergantian di tempat yang sama.</summary>
    const double RemoveWidth = 176;

    readonly Session _session;
    readonly IShell _shell;
    readonly DispatcherTimer _timer;

    Phones _phones;
    string _adb;
    List<CablePhone> _plugged = new();
    string _serial;
    PhoneDetails _details;
    bool _reading;
    bool _installing;
    bool _installed;
    InstallProblem _problem;

    /// <summary>Pertanyaan sebelum menghapus aplikasi lama sedang ditampilkan.</summary>
    bool _asking;
    bool _removing;

    /// <summary>
    /// HP yang aplikasi lamanya dihapus lewat halaman ini, jadi profilnya perlu diimpor lagi. Tetap diingat kalau
    /// kabelnya terputus sebelum versi barunya terpasang.
    /// </summary>
    string _wiped;
    Action _action;
    Action _other;

    internal InstallPage(Session session, IShell shell)
    {
        _session = session;
        _shell = shell;
        _timer = new DispatcherTimer { Interval = Every };
        _timer.Tick += (_, _) => Read();
        InitializeComponent();
    }

    public void Enter()
    {
        _timer.Start();
        Draw();
        Read();
    }

    public void Leave()
    {
        _timer.Stop();
        if (_installing) return;
        Forget();
        _wiped = null;
    }

    /// <summary>Hasil pemasangan dan pertanyaannya hanya berlaku untuk HP yang tadi, selama halamannya terbuka.</summary>
    void Forget()
    {
        _installed = _asking = false;
        _problem = InstallProblem.None;
    }

    public void Refresh()
    {
        if (_adb != _session.Adb) Read();
    }

    /// <summary>Lihat HP yang tercolok. Tidak berjalan selama memasang, dan berhenti begitu halamannya ditinggalkan.</summary>
    async void Read()
    {
        if (_reading || _installing) return;
        _reading = true;
        try
        {
            if (_adb != _session.Adb)
            {
                _adb = _session.Adb;
                _phones = _adb == null ? null : new Phones(_adb);
            }
            var plugged = _phones == null ? new List<CablePhone>() : await _phones.List();
            if (_installing) return;
            _plugged = plugged;
            var chosen = _plugged.FirstOrDefault(phone => phone.Serial == _serial) ?? (_plugged.Count == 1 ? _plugged[0] : null);
            if (chosen?.Serial != _serial)
            {
                _serial = chosen?.Serial;
                _details = null;
                Forget();
            }
            if (chosen is { Allowed: true } && _details == null) _details = await _phones.Describe(chosen.Serial);
            if (chosen is not { Allowed: true }) _details = null;
        }
        finally
        {
            _reading = false;
        }
        Draw();
    }

    void Install() => Install(_serial, remove: false);

    /// <summary>[remove] menghapus aplikasi lama dulu, dan hanya diisi setelah pemakai menjawab pertanyaannya.</summary>
    async void Install(string serial, bool remove)
    {
        _installing = true;
        _installed = _asking = false;
        _problem = InstallProblem.None;
        _removing = remove;
        Draw();
        var removed = false;
        if (remove)
        {
            _wiped = serial;
            removed = await _phones.Remove(serial);
            _removing = false;
            if (removed && _details != null) _details.App = null;
            Draw();
        }
        _problem = remove && !removed ? InstallProblem.NotRemoved : await _phones.Install(serial, Places.Apk);
        _installed = _problem == InstallProblem.None;
        if (_installed)
        {
            // Versinya dibaca lagi dari HP, bukan ditebak. Sampai terbaca, halamannya masih "Memasang".
            var details = await _phones.Describe(serial);
            _details = details.App == null ? null : details;
        }
        _installing = false;
        Draw();
    }

    void Draw()
    {
        var chosen = _plugged.FirstOrDefault(phone => phone.Serial == _serial);
        var name = _details?.Name ?? "HP";
        var version = Places.Version.ToString();
        Steps.Children.Clear();
        Heading.Text = _problem == InstallProblem.None ? "Pasang ke HP" : "Belum terpasang";

        if (_session.Adb == null)
        {
            AddSteps(StepState.Later, StepState.Later, StepState.Later, "HP");
            Finish(null, "Connect", "Alat pemasangnya datang bersama MuMu. Pasang MuMu dulu, lalu kembali ke sini.", "Pasang ke HP", null);
        }
        else if (_plugged.Count > 1 && chosen == null)
        {
            AddSteps(StepState.Done, StepState.Now, StepState.Later, "HP");
            var choices = new StackPanel { Margin = new Thickness(52, 0, 0, 0), HorizontalAlignment = HorizontalAlignment.Left };
            foreach (var phone in _plugged) choices.Children.Add(ChoiceButton(phone));
            Steps.Children.Insert(2, choices); // di bawah langkah 2
            Finish(null, "Connect", $"Ada {_plugged.Count} HP tercolok. Pilih salah satu.", "Pasang ke HP", null);
        }
        else if (chosen == null)
        {
            AddSteps(StepState.Now, StepState.Later, StepState.Later, "HP");
            Finish("Nama menunya berbeda? Cari **Build number** di kotak pencarian Pengaturan.", "Connect",
                "HP belum terbaca. Kalau sudah dicolok, cek USB debugging atau ganti kabelnya.", "Pasang ke HP", null);
        }
        else if (!chosen.Allowed)
        {
            AddSteps(StepState.Done, StepState.Done, StepState.Now, "HP");
            Finish("Pertanyaannya tidak muncul? Buka kunci HP, lalu cabut dan colok lagi kabelnya.", "Allow", "Menunggu izin dari HP", "Pasang ke HP", null);
        }
        else
        {
            AddSteps(StepState.Done, StepState.Done, StepState.Done, name);
            if (_removing)
            {
                Steps.Children.Add(new StepRow(4, StepState.Now, "Menghapus aplikasi lama", "Jangan cabut kabelnya."));
                Finish(null, "App", "Setelah ini versi barunya langsung dipasang", "Menghapus", null);
            }
            else if (_installing)
            {
                Steps.Children.Add(new StepRow(4, StepState.Now, $"Memasang versi {version}", "Kalau HP bertanya, tekan **Install**. Jangan cabut kabelnya."));
                Finish(null, "Installing", "Biasanya kurang dari satu menit", "Memasang", null);
            }
            else if (_asking) DrawQuestion(name, chosen.Serial);
            else if (_problem == InstallProblem.OtherSignature) DrawOtherSignature();
            else if (_problem != InstallProblem.None)
            {
                Steps.Children.Add(new StepRow(4, StepState.Failed, ProblemTitle(_problem), ProblemText(_problem)));
                Finish(null, _problem == InstallProblem.RefusedByXiaomi ? "Xiaomi" : _details?.App == null ? "Install" : "App",
                    _problem == InstallProblem.NotRemoved ? "Versi baru belum dipasang"
                    : _wiped == chosen.Serial && _details?.App == null ? "Aplikasi lama sudah dihapus dari HP"
                    : "Tidak ada yang berubah di HP", "Coba lagi", Install);
            }
            else if (_details == null) Finish(null, "Connect", "Membaca versi di HP", "Pasang ke HP", null);
            else if (Places.Apk == null) Finish(null, "Connect", "Berkas aplikasi HP tidak ada. Pasang ulang ML Controller di PC ini.", "Pasang ke HP", null);
            else if (_details.App == null) Finish(null, "Install", "ML Controller belum ada di HP ini", "Pasang ke HP", Install);
            else if (_details.App < Places.Version) Finish(null, "App", $"Di HP sekarang {_details.App}. Susunan tombol tidak akan hilang.", $"Perbarui ke {version}", Install);
            else
            {
                if (_installed) Steps.Children.Add(new StepRow(4, StepState.Done, $"Versi {_details.App} terpasang", _wiped != chosen.Serial ? null
                    : "Untuk mengembalikan profilnya, buka ML Controller di HP. Tekan **Atur tombol tanpa menyambung**, lalu **Lainnya**, "
                    + "**Profil**, dan **Impor**, dan pilih file ekspornya. Setelah itu ketuk profil yang mau dipakai. "
                    + "Profil Utama yang lama sekarang bernama **Utama (2)**."));
                Finish(null, "App", _installed ? "Buka ML Controller di HP, lalu tekan Kabel USB"
                    : _details.App > Places.Version ? $"HP memakai versi {_details.App}, lebih baru dari PC ini"
                    : $"HP sudah memakai versi {_details.App}", "Lihat kode", () => _shell.Open(PageName.Connect));
            }
        }
    }

    /// <summary>
    /// Android menolak menimpa aplikasi yang kuncinya tidak ada di silsilah kunci APK baru. Jalan satu-satunya menghapus
    /// yang lama, dan itu ikut menghapus semua profil, jadi yang pertama disebut adalah cara menyelamatkannya.
    /// </summary>
    void DrawOtherSignature()
    {
        Steps.Children.Add(new StepRow(4, StepState.Failed, "Ekspor dulu, lalu hapus aplikasi lama", OtherSignatureText(_details?.App)));
        // Seluruh tombol ini nanti tertutup "Batal", jadi ketukan dobel tidak bisa ikut menjawab pertanyaannya.
        Finish(null, "App", "Tidak ada yang berubah di HP", "Hapus aplikasi lama", Ask, "PillButton");
        Action.MinWidth = RemoveWidth;
        if (!Phones.CanExport(_details?.App)) Offer($"Unduh {Phones.ExportSince}", () => Process.Start(Updates.PageOf(Phones.ExportSince)), "PrimaryButton");
    }

    internal static string OtherSignatureText(Version installed) =>
        "Versi baru ditandatangani dengan kunci lain, jadi tidak bisa menimpa yang lama. Menghapus yang lama ikut menghapus "
        + (Phones.CanExport(installed)
            ? "semua profil. Buka ML Controller di HP. Tekan **Atur tombol tanpa menyambung**, lalu **Lainnya**, **Profil**, dan **Ekspor semua**."
            : $"susunan tombolnya, dan versi {installed} di HP belum bisa mengekspor. Pasang dulu ML Controller **{Phones.ExportSince}** di PC ini, perbarui HP, lalu ekspor. "
            + "Setelah itu kembali ke versi ini.");

    void Ask()
    {
        _asking = true;
        Draw();
    }

    void DrawQuestion(string name, string serial)
    {
        Steps.Children.Add(new StepRow(4, StepState.Failed, $"Hapus ML Controller dari {name}?",
            "Semua profil dan gambar latar di HP ini hilang, dan PC tidak punya salinannya. Lanjutkan hanya kalau file ekspornya sudah tersimpan, "
            + "atau susunannya memang tidak dibutuhkan lagi."));
        Finish(null, "App", "Tidak ada yang berubah di HP", "Batal", () =>
        {
            _asking = false;
            Draw();
        }, "PillButton");
        Action.MinWidth = RemoveWidth;
        Offer("Hapus lalu pasang", () =>
        {
            // HP-nya bisa sudah ditukar sejak pertanyaan ini digambar.
            if (_asking && !_installing && serial == _serial) Install(serial, remove: true);
        }, "DangerButton");
    }

    void AddSteps(StepState debugging, StepState cable, StepState allow, string name)
    {
        Steps.Children.Add(debugging == StepState.Done
            ? new StepRow(1, debugging, "USB debugging menyala")
            : new StepRow(1, debugging, "Nyalakan USB debugging di HP", debugging != StepState.Now ? null
                : "Cukup sekali, supaya PC bisa memasang aplikasi lewat kabel. Buka **Settings > About phone**, "
                + "lalu ketuk **Build number** 7 kali. Setelah itu buka **Developer options** dan nyalakan **USB debugging**."));
        Steps.Children.Add(new StepRow(2, cable, cable switch
        {
            StepState.Done => $"{name} tercolok",
            StepState.Now => "Pilih HP yang dipakai",
            _ => "Colok HP ke PC dengan kabel",
        }));
        Steps.Children.Add(allow == StepState.Done
            ? new StepRow(3, allow, "PC ini sudah diizinkan")
            : new StepRow(3, allow, "Tekan Allow di layar HP", allow != StepState.Now ? null
                : "Centang **Always allow from this computer** supaya tidak ditanya lagi. Di HP berbahasa Indonesia, tombolnya bernama **Izinkan**."));
    }

    Button ChoiceButton(CablePhone phone)
    {
        var button = new Button
        {
            Style = (Style)FindResource("PillButton"),
            Margin = new Thickness(0, 0, 0, 8),
            Content = (phone.Model ?? phone.Serial) + (phone.Allowed ? "" : ", belum diizinkan"),
        };
        button.Click += (_, _) =>
        {
            _serial = phone.Serial;
            _details = null;
            Draw();
            Read();
        };
        return button;
    }

    /// <summary>[screen]: Connect, Install, App, Installing, Allow, atau Xiaomi.</summary>
    void Finish(string extra, string screen, string footer, string button, Action action, string style = "PrimaryButton")
    {
        Rich.SetText(Extra, extra);
        Extra.Visibility = extra == null ? Visibility.Collapsed : Visibility.Visible;
        Footer.Text = footer;
        Action.Content = button;
        Action.IsEnabled = action != null;
        Action.Style = (Style)FindResource(style);
        Action.MinWidth = 0;
        _action = action;
        Other.Visibility = Visibility.Collapsed;
        _other = null;

        EmptyScreen.Visibility = Seen(screen is "Connect" or "Install");
        if (screen is "Connect" or "Install") EmptyIcon.Data = (Geometry)FindResource("Icon" + screen);
        AppScreen.Visibility = Seen(screen is "App" or "Installing");
        AppVersion.Text = screen == "Installing" ? "Memasang" : _details?.App?.ToString() ?? "";
        AllowScreen.Visibility = Seen(screen == "Allow");
        XiaomiScreen.Visibility = Seen(screen == "Xiaomi");
        Cable.Fill = Plug.Fill = (Brush)FindResource(_plugged.Count > 0 ? "Accent" : "RaisedStrong");
        ShowProgress(screen == "Installing");
    }

    /// <summary>Tombol kedua, di kiri tombol utama. Panggil setelah Finish().</summary>
    void Offer(string button, Action action, string style)
    {
        Other.Content = button;
        Other.Style = (Style)FindResource(style);
        Other.Visibility = Visibility.Visible;
        _other = action;
    }

    /// <summary>adb tidak melaporkan kemajuannya, jadi batangnya hanya bergerak, tidak menjanjikan persentase.</summary>
    void ShowProgress(bool on)
    {
        var shown = Progress.Visibility == Visibility.Visible;
        Progress.Visibility = Seen(on);
        if (on == shown && on) return;
        var move = on && SystemParameters.ClientAreaAnimation
            ? new DoubleAnimation(-36, 100, TimeSpan.FromSeconds(1.4)) { RepeatBehavior = RepeatBehavior.Forever }
            : null;
        ProgressBar.RenderTransform.BeginAnimation(TranslateTransform.XProperty, move);
    }

    static Visibility Seen(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    static string ProblemTitle(InstallProblem problem) => problem switch
    {
        InstallProblem.RefusedByXiaomi or InstallProblem.RefusedByPhone => "HP menolak pemasangan",
        InstallProblem.NotRemoved => "Aplikasi lama belum terhapus",
        InstallProblem.NewerInstalled => "Di HP sudah ada versi yang lebih baru",
        InstallProblem.AndroidTooOld => "HP ini perlu Android 9 atau lebih baru",
        InstallProblem.StorageFull => "Penyimpanan HP penuh",
        InstallProblem.NoAnswer => "HP tidak menjawab",
        InstallProblem.CableLost => "Kabelnya terputus",
        _ => "Pemasangan gagal",
    };

    static string ProblemText(InstallProblem problem) => problem switch
    {
        InstallProblem.RefusedByXiaomi => "Di HP Xiaomi, buka **Developer options**, nyalakan **Install via USB**, lalu coba lagi.",
        InstallProblem.RefusedByPhone => "Buka kunci HP, tekan **Coba lagi**, lalu tekan **Install** saat HP bertanya.",
        InstallProblem.NotRemoved => "Pastikan kabelnya masih tercolok. Kalau HP menolak, hapus sendiri ML Controller di HP, lalu tekan **Coba lagi**.",
        InstallProblem.NewerInstalled => "Perbarui ML Controller di PC, atau pakai saja yang sudah ada di HP.",
        InstallProblem.AndroidTooOld => "Aplikasinya tidak bisa jalan di Android yang lebih lama.",
        InstallProblem.StorageFull => "Hapus beberapa berkas di HP, lalu coba lagi.",
        InstallProblem.NoAnswer => "Buka kunci HP dan lihat apakah ada pertanyaan di layarnya, lalu coba lagi.",
        InstallProblem.CableLost => "Colok lagi kabelnya, lalu coba lagi.",
        _ => "Buka kunci HP, lalu coba lagi. Kalau tetap gagal, cabut dan colok lagi kabelnya.",
    };

    void OnAction(object sender, RoutedEventArgs e) => _action?.Invoke();

    void OnOther(object sender, RoutedEventArgs e) => _other?.Invoke();
}
