using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.Win32;

namespace MlController.Core;

/// <summary>Satu MuMu dari daftar MuMuManager. [Port] 0 berarti belum diketahui, biasanya karena belum menyala.</summary>
sealed class MumuPlayer
{
    public string Index { get; set; }
    public string Name { get; set; }
    public int Port { get; set; }

    /// <summary>Jendelanya sudah dibuka.</summary>
    public bool Opened { get; set; }

    /// <summary>Android di dalamnya sudah menyala.</summary>
    public bool Started { get; set; }
}

/// <summary>Membaca keadaan MuMu lewat MuMuManager.exe, program bawaan MuMu sendiri.</summary>
static class Mumu
{
    const string Uninstall = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall";
    static readonly TimeSpan Limit = TimeSpan.FromSeconds(10);

    /// <summary>Lokasi MuMuManager.exe, atau null kalau MuMu belum terpasang.</summary>
    public static string FindManager() => InstallFolders()
        .SelectMany(folder => new[] { "nx_main", "shell" }.Select(sub => Path.Combine(folder, sub, "MuMuManager.exe")))
        .FirstOrDefault(File.Exists);

    /// <summary>Null kalau MuMuManager tidak menjawab.</summary>
    public static async Task<List<MumuPlayer>> List(string manager)
    {
        var result = await Run.Read(manager, Limit, "info", "-v", "all").ConfigureAwait(false);
        return Parse(result.Output);
    }

    public static Task<bool> Open(string manager, string index) =>
        Run.Quietly(manager, TimeSpan.FromSeconds(60), "control", "-v", index, "launch");

    /// <summary>Bentuknya { "0": { … }, "1": { … } }, atau langsung isinya kalau hanya ada satu.</summary>
    public static List<MumuPlayer> Parse(string output)
    {
        var json = Json.Parse(output);
        if (json == null) return null;
        var players = json.Has("index")
            ? new List<Json> { json }
            : json.Keys.Select(json.Child).Where(child => child != null && child.Has("index")).ToList();
        return players.Select(player => new MumuPlayer
        {
            Index = player.Text("index"),
            Name = player.Text("name", "MuMu"),
            Port = player.Number("adb_port"),
            Opened = player.Flag("is_process_started"),
            Started = player.Flag("is_android_started"),
        }).OrderBy(player => int.TryParse(player.Index, out var index) ? index : int.MaxValue).ToList();
    }

    /// <summary>Yang dipilih pemakai, atau yang sedang menyala, atau yang pertama.</summary>
    public static MumuPlayer Choose(IReadOnlyCollection<MumuPlayer> players, string wanted) =>
        players.FirstOrDefault(player => player.Index == wanted)
        ?? players.FirstOrDefault(player => player.Started)
        ?? players.FirstOrDefault(player => player.Opened)
        ?? players.FirstOrDefault();

    static IEnumerable<string> InstallFolders()
    {
        foreach (var hive in new[] { RegistryHive.LocalMachine, RegistryHive.CurrentUser })
        foreach (var view in new[] { RegistryView.Registry64, RegistryView.Registry32 })
        {
            using var root = RegistryKey.OpenBaseKey(hive, view);
            using var programs = root.OpenSubKey(Uninstall);
            if (programs == null) continue;
            foreach (var name in programs.GetSubKeyNames().Where(name => name.IndexOf("MuMu", StringComparison.OrdinalIgnoreCase) >= 0))
            {
                using var program = programs.OpenSubKey(name);
                if (program?.GetValue("InstallLocation") is string folder && folder.Length > 0) yield return folder.Trim('"');
            }
        }
    }
}
