using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace MlController.Core;

enum CheckResult
{
    Fine,
    Problem,

    /// <summary>Tidak perlu, atau belum bisa diperiksa.</summary>
    Skipped,
}

enum CheckAction
{
    None,
    OpenMumu,
    AllowFirewall,
    InstallApp,
}

sealed class Check
{
    public CheckResult Result { get; set; }
    public string Title { get; set; }

    /// <summary>Keterangan singkat di kanan, atau cara memperbaikinya kalau bermasalah.</summary>
    public string Note { get; set; }
    public CheckAction Action { get; set; }
    public string ActionText { get; set; }

    public static Check Fine(string title, string note) => new() { Title = title, Note = note };
    public static Check Skip(string title, string note) => new() { Result = CheckResult.Skipped, Title = title, Note = note };
    public static Check Problem(string title, string note, CheckAction action = CheckAction.None, string text = null) =>
        new() { Result = CheckResult.Problem, Title = title, Note = note, Action = action, ActionText = text };
}

/// <summary>Pemeriksaan di halaman Periksa masalah. Hanya dijalankan saat diminta, karena adb bisa menahan sentuhan sebentar.</summary>
static class Checkup
{
    static readonly TimeSpan Limit = TimeSpan.FromSeconds(8);

    public static async Task<List<Check>> Run(Session session)
    {
        await Task.WhenAll(session.ReadMumu(), session.CheckFirewall());
        var player = Mumu.Choose(session.MumuPlayers, session.Preferences.Mumu);
        var checks = new List<Check>();
        checks.AddRange(CheckMumu(session.Mumu, player));
        checks.Add(await CheckGame(session, player));
        checks.AddRange(await CheckPhone(session));
        checks.Add(CheckFirewall(session));
        return checks;
    }

    static IEnumerable<Check> CheckMumu(MumuState state, MumuPlayer player)
    {
        if (state == MumuState.NotInstalled)
        {
            yield return Check.Problem("MuMu belum terpasang", "Pasang MuMu dari situs resminya, lalu buka lagi halaman ini.");
            yield break;
        }
        yield return Check.Fine("MuMu terpasang", "MuMuPlayer");
        switch (state)
        {
            case MumuState.Closed:
                yield return Check.Problem("MuMu belum dibuka", "Buka MuMu, lalu tunggu sampai layar utamanya tampil.", CheckAction.OpenMumu, "Buka MuMu");
                break;
            case MumuState.Starting:
                yield return Check.Skip("MuMu sedang dibuka", "Tunggu sebentar, lalu periksa lagi");
                break;
            case MumuState.Joining:
                yield return Check.Fine("MuMu terbuka", player?.Name);
                yield return Check.Skip("MuMu sedang disambungkan", "Tunggu sebentar, lalu periksa lagi");
                break;
            case MumuState.Refusing:
                yield return Check.Fine("MuMu terbuka", player?.Name);
                yield return Check.Problem("MuMu menolak sambungan",
                    "Di MuMu, buka **Pengaturan > Lainnya > Debug ADB**, pilih **Aktifkan koneksi lokal**, lalu mulai ulang MuMu.");
                break;
            default:
                yield return Check.Fine("MuMu terbuka", player?.Name);
                yield return Check.Fine("MuMu menerima sentuhan", player is { Port: > 0 } ? $"127.0.0.1:{player.Port}" : null);
                break;
        }
    }

    static async Task<Check> CheckGame(Session session, MumuPlayer player)
    {
        const string title = "Mobile Legends terbuka di MuMu";
        if (session.Mumu != MumuState.Ready || session.Adb == null || player is not { Port: > 0 })
        {
            return Check.Skip("Mobile Legends belum diperiksa", "Menunggu MuMu tersambung");
        }
        var result = await Core.Run.Read(session.Adb, Limit, "-s", $"127.0.0.1:{player.Port}", "shell", "dumpsys window | grep mCurrentFocus");
        return IsGameInFront(result.Output) switch
        {
            true => Check.Fine(title, "Sedang tampil"),
            false => Check.Problem("Mobile Legends tidak sedang tampil",
                "Buka Mobile Legends di MuMu. Kalau sudah terbuka, matikan **Tetap hidup di latar belakang** di pengaturan MuMu, lalu mulai ulang MuMu."),
            null => Check.Skip("Mobile Legends belum diperiksa", "MuMu tidak menjawab"),
        };
    }

    /// <summary>Null kalau jawabannya tidak terbaca.</summary>
    public static bool? IsGameInFront(string output) =>
        output.Contains("mCurrentFocus") ? Regex.IsMatch(output, @"mCurrentFocus=.*\bcom\.mobile\.legends\b") : null;

    static async Task<IEnumerable<Check>> CheckPhone(Session session)
    {
        if (session.Adb == null) return new[] { Check.Skip("HP belum diperiksa", "Alat pemeriksanya datang bersama MuMu") };
        var phones = new Phones(session.Adb);
        var plugged = await phones.List();
        var allowed = plugged.FirstOrDefault(phone => phone.Allowed);
        if (allowed != null)
        {
            var details = await phones.Describe(allowed.Serial);
            return new[] { Check.Fine("HP tercolok dan diizinkan", details.Name), CheckApp(details.App) };
        }
        if (plugged.Count > 0)
        {
            return new[]
            {
                Check.Problem("HP belum mengizinkan PC ini",
                    "Buka kunci HP, lalu tekan **Allow** (Izinkan). Kalau pertanyaannya tidak muncul, cabut dan colok lagi kabelnya."),
            };
        }
        return session.Phone == PhoneState.Connected
            ? new[] { Check.Fine("HP tersambung tanpa kabel", session.PhoneName), CheckConnectedApp(session) }
            : new[] { Check.Skip("HP tidak tercolok", "Tidak perlu kalau memakai WiFi") };
    }

    static Check CheckConnectedApp(Session session) => session.PhoneOutdated
        ? CheckApp(session.PhoneVersion ?? new Version(1, 4, 0))
        : CheckApp(session.PhoneVersion);

    static Check CheckApp(Version app)
    {
        if (app == null) return Check.Problem("HP belum punya aplikasinya", "Pasang ML Controller ke HP dari sini.", CheckAction.InstallApp, "Pasang ke HP");
        if (app < Places.Version)
        {
            return Check.Problem("Aplikasi di HP versi lama", $"Di HP {app}, di PC {Places.Version}. Susunan tombolnya tidak akan hilang.", CheckAction.InstallApp, "Perbarui HP");
        }
        return app > Places.Version
            ? Check.Problem("Aplikasi di HP lebih baru", $"Di HP {app}, di PC {Places.Version}. Perbarui ML Controller di PC.")
            : Check.Fine("Aplikasi di HP versinya sama", app.ToString());
    }

    static Check CheckFirewall(Session session) => session.FirewallOpen switch
    {
        true => Check.Fine("Windows Firewall mengizinkan HP", "WiFi dan USB tethering"),
        false => Check.Problem("Windows menahan sambungan dari HP",
            "Tekan Izinkan, lalu pilih Ya (Yes) saat Windows bertanya. Hanya perangkat di jaringan yang sama yang bisa menyambung.",
            CheckAction.AllowFirewall, "Izinkan"),
        null => Check.Skip("Windows Firewall tidak bisa dibaca", "Dikelola program keamanan lain"),
    };
}
