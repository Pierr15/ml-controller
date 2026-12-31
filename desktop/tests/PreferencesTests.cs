using System;
using System.IO;
using MlController.Core;
using Xunit;

namespace MlController.Tests;

public sealed class PreferencesTests : IDisposable
{
    readonly string _folder = Path.Combine(Path.GetTempPath(), "mlc-" + Guid.NewGuid());

    string FileName => Path.Combine(_folder, "pengaturan.json");

    public void Dispose()
    {
        if (Directory.Exists(_folder)) Directory.Delete(_folder, true);
    }

    [Fact]
    public void Disimpan_lalu_dibaca_lagi()
    {
        var checkedAt = new DateTime(2026, 12, 31, 8, 0, 0, DateTimeKind.Utc);
        var saved = new Preferences(FileName)
        {
            VideoSize = 1280, VideoFps = 30, DelayLog = true, StayOn = false, CheckUpdates = false, Mumu = "1", LastUpdateCheck = checkedAt,
        };
        saved.Save();
        saved.Save(); // yang kedua menimpa berkas yang sudah ada
        var read = new Preferences(FileName);
        Assert.Equal((1280, 30, true, false, false, "1", checkedAt),
            (read.VideoSize, read.VideoFps, read.DelayLog, read.StayOn, read.CheckUpdates, read.Mumu, read.LastUpdateCheck));
        Assert.Single(Directory.GetFiles(_folder));
    }

    [Theory]
    [InlineData("")]
    [InlineData("{ rusak")]
    [InlineData("[1, 2]")]
    [InlineData("""{ "videoSize": 5000, "videoFps": "banyak", "port": 99999, "cekTerakhir": "-5" }""")]
    public void Isi_yang_rusak_memakai_nilai_bawaan(string text)
    {
        Directory.CreateDirectory(_folder);
        File.WriteAllText(FileName, text);
        var read = new Preferences(FileName);
        Assert.Equal((960, 60, 8765, true), (read.VideoSize, read.VideoFps, read.Port, read.StayOn));
        Assert.Equal(default, read.LastUpdateCheck);
    }
}
