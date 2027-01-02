using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace MlController.Core;

/// <summary>HP yang tercolok, seperti dilihat adb. [Allowed] false berarti HP belum mengizinkan PC ini.</summary>
sealed class CablePhone
{
    public string Serial { get; set; }

    /// <summary>Nomor model seperti "CPH2579", atau null selama HP belum mengizinkan PC ini.</summary>
    public string Model { get; set; }
    public bool Allowed { get; set; }
}

sealed class PhoneDetails
{
    public string Name { get; set; }
    public string Maker { get; set; }

    /// <summary>Versi ML Controller di HP itu, atau null kalau belum terpasang.</summary>
    public Version App { get; set; }

    /// <summary>HP-nya benar-benar menjawab, jadi App yang null berarti memang tidak terpasang.</summary>
    public bool Answered => Maker.Length > 0;
}

enum InstallProblem
{
    None,
    RefusedByXiaomi,
    RefusedByPhone,
    OtherSignature,
    NotRemoved,
    NewerInstalled,
    AndroidTooOld,
    StorageFull,
    NoAnswer,
    CableLost,
    Unknown,
}

/// <summary>Memasang aplikasi ke HP lewat kabel, dengan adb.exe yang sama dengan yang dipakai server.</summary>
sealed class Phones
{
    public const string Package = "id.mlcontroller";

    /// <summary>Versi aplikasi HP pertama yang bisa mengekspor profil layout.</summary>
    public static readonly Version ExportSince = new(1, 9, 1);

    // ColorOS menahan pemasangan sampai pemakai menyetujuinya di HP.
    static readonly TimeSpan InstallLimit = TimeSpan.FromMinutes(5);
    static readonly TimeSpan RemoveLimit = TimeSpan.FromMinutes(1);
    static readonly TimeSpan Limit = TimeSpan.FromSeconds(10);
    static readonly Regex Wireless = new(@":|^emulator-|\._tcp");

    readonly string _adb;

    public Phones(string adb) => _adb = adb;

    public async Task<List<CablePhone>> List()
    {
        // Setiap kali, karena server bisa baru saja mematikannya untuk memulihkan HP yang hilang dari adb.
        await Run.Quietly(_adb, TimeSpan.FromSeconds(15), "start-server");
        return ParseDevices((await Run.Read(_adb, Limit, "devices", "-l")).Output);
    }

    public async Task<PhoneDetails> Describe(string serial)
    {
        var script = "echo nama=$(getprop ro.vendor.oplus.market.name); echo nama=$(getprop ro.product.marketname); "
            + "echo nama=$(getprop ro.config.marketing_name); echo merek=$(getprop ro.product.manufacturer); "
            + $"echo nama=$(getprop ro.product.model); dumpsys package {Package} | grep -m1 versionName=";
        return ParseDetails((await Run.Read(_adb, Limit, "-s", serial, "shell", script)).Output);
    }

    public async Task<InstallProblem> Install(string serial, string apk)
    {
        var result = await Run.Read(_adb, InstallLimit, "-s", serial, "install", "-r", apk);
        return result.TimedOut ? InstallProblem.NoAnswer : ParseInstall(result.Ok, result.Output);
    }

    /// <summary>
    /// Hapus aplikasi dari HP, beserta semua profil layout di dalamnya. Hanya boleh dipanggil setelah pemakai
    /// mengonfirmasinya. True kalau aplikasinya sudah tidak ada, dibaca dari HP dan bukan dari jawaban adb.
    /// </summary>
    public async Task<bool> Remove(string serial)
    {
        await Run.Read(_adb, RemoveLimit, "-s", serial, "uninstall", Package);
        var now = await Describe(serial);
        return now.Answered && now.App == null;
    }

    /// <summary>Hanya HP yang tercolok: emulator dan HP lewat WiFi punya bentuk nomor seri yang berbeda.</summary>
    public static List<CablePhone> ParseDevices(string output) => output
        .Split('\n')
        .Select(line => Regex.Match(line.Trim(), @"^(\S+)\s+(device|unauthorized|authorizing|offline)\b(?:.*\bmodel:(\S+))?"))
        .Where(match => match.Success && !Wireless.IsMatch(match.Groups[1].Value))
        .Select(match => new CablePhone
        {
            Serial = match.Groups[1].Value,
            Allowed = match.Groups[2].Value == "device",
            Model = match.Groups[3].Success ? match.Groups[3].Value.Replace('_', ' ') : null,
        })
        .ToList();

    public static PhoneDetails ParseDetails(string output)
    {
        string Find(string key) => output.Split('\n')
            .Select(line => line.Trim())
            .Where(line => line.StartsWith(key + "=", StringComparison.Ordinal))
            .Select(line => line.Substring(key.Length + 1).Trim())
            .FirstOrDefault(value => value.Length > 0);

        return new PhoneDetails
        {
            Name = Find("nama") ?? "HP",
            Maker = Find("merek") ?? "",
            App = ParseVersion(Find("versionName")),
        };
    }

    public static InstallProblem ParseInstall(bool ok, string output)
    {
        bool Says(params string[] words) => words.Any(word => output.IndexOf(word, StringComparison.OrdinalIgnoreCase) >= 0);
        if (ok && Says("Success")) return InstallProblem.None;
        if (Says("INSTALL_FAILED_UPDATE_INCOMPATIBLE", "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE", "signatures do not match")) return InstallProblem.OtherSignature;
        if (Says("INSTALL_FAILED_VERSION_DOWNGRADE")) return InstallProblem.NewerInstalled;
        if (Says("INSTALL_FAILED_OLDER_SDK")) return InstallProblem.AndroidTooOld;
        if (Says("INSTALL_FAILED_INSUFFICIENT_STORAGE", "not enough space")) return InstallProblem.StorageFull;
        if (Says("INSTALL_FAILED_USER_RESTRICTED")) return InstallProblem.RefusedByXiaomi;
        if (Says("INSTALL_FAILED_ABORTED", "INSTALL_FAILED_VERIFICATION", "rejected", "denied")) return InstallProblem.RefusedByPhone;
        if (Says("no devices", "not found", "device offline", "unauthorized", "closed")) return InstallProblem.CableLost;
        return InstallProblem.Unknown;
    }

    /// <summary>Versi yang tidak terbaca dianggap bisa, supaya pemakai tetap disuruh mencoba mengekspor.</summary>
    public static bool CanExport(Version installed) => installed == null || installed >= ExportSince;

    public static Version ParseVersion(string text) =>
        Version.TryParse(text ?? "", out var version) ? Places.Trim(version) : null;
}
