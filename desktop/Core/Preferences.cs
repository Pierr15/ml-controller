using System;
using System.Collections.Generic;
using System.IO;

namespace MlController.Core;

/// <summary>Pengaturan pemakai. Disimpan setiap kali berubah; berkas yang rusak dianggap kosong.</summary>
sealed class Preferences
{
    public const int DefaultPort = 8765;

    public static readonly int[] VideoSizes = { 720, 960, 1280 };
    public static readonly int[] VideoRates = { 30, 60 };

    public int VideoSize { get; set; } = 960;
    public int VideoFps { get; set; } = 60;
    public bool DelayLog { get; set; }
    public bool StayOn { get; set; } = true;
    public bool CheckUpdates { get; set; } = true;

    /// <summary>Nomor MuMu yang dipakai kalau ada beberapa; null berarti yang sedang menyala.</summary>
    public string Mumu { get; set; }

    /// <summary>Tidak ada di jendela pengaturan; diubah lewat berkasnya kalau port bawaan bentrok.</summary>
    public int Port { get; set; } = DefaultPort;

    /// <summary>Sudah pernah ada HP yang tersambung, jadi petunjuk memasang aplikasi tidak perlu didahulukan.</summary>
    public bool PhoneSeen { get; set; }

    /// <summary>Pemberitahuan "masih menyala di dekat jam" cukup sekali.</summary>
    public bool TrayExplained { get; set; }

    public DateTime LastUpdateCheck { get; set; }

    /// <summary>Versi yang ditunda pemakai dengan tombol Nanti.</summary>
    public string SkippedVersion { get; set; }

    readonly string _file;

    public Preferences(string file)
    {
        _file = file;
        var json = Json.Parse(Read(file));
        if (json == null) return;
        VideoSize = Known(VideoSizes, json.Number("videoSize"), VideoSize);
        VideoFps = Known(VideoRates, json.Number("videoFps"), VideoFps);
        DelayLog = json.Flag("videoLog");
        StayOn = json.Flag("tetapMenyala", true);
        CheckUpdates = json.Flag("cekVersi", true);
        Mumu = json.Text("mumu");
        var port = json.Number("port", DefaultPort);
        Port = port is > 0 and <= 65535 ? port : DefaultPort;
        PhoneSeen = json.Flag("pernahTersambung");
        TrayExplained = json.Flag("sudahDijelaskan");
        SkippedVersion = json.Text("versiDitunda");
        if (long.TryParse(json.Text("cekTerakhir"), out var ticks) && ticks > 0 && ticks < DateTime.MaxValue.Ticks)
        {
            LastUpdateCheck = new DateTime(ticks, DateTimeKind.Utc);
        }
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(_file));
            // Ditulis di samping lalu ditukar, supaya PC yang mati mendadak tidak meninggalkan berkas setengah jadi.
            var draft = _file + ".baru";
            File.WriteAllText(draft, Json.Write(new Dictionary<string, object>
            {
                ["videoSize"] = VideoSize,
                ["videoFps"] = VideoFps,
                ["videoLog"] = DelayLog,
                ["tetapMenyala"] = StayOn,
                ["cekVersi"] = CheckUpdates,
                ["mumu"] = Mumu,
                ["port"] = Port,
                ["pernahTersambung"] = PhoneSeen,
                ["sudahDijelaskan"] = TrayExplained,
                ["versiDitunda"] = SkippedVersion,
                ["cekTerakhir"] = LastUpdateCheck.Ticks.ToString(),
            }));
            if (File.Exists(_file)) File.Replace(draft, _file, null);
            else File.Move(draft, _file);
        }
        catch (IOException)
        {
            // Pengaturannya tetap berlaku sampai aplikasi ditutup.
        }
        catch (UnauthorizedAccessException)
        {
        }
    }

    static int Known(int[] allowed, int value, int fallback) => Array.IndexOf(allowed, value) >= 0 ? value : fallback;

    static string Read(string file)
    {
        try
        {
            return File.ReadAllText(file);
        }
        catch (IOException)
        {
            return "";
        }
        catch (UnauthorizedAccessException)
        {
            return "";
        }
    }
}
