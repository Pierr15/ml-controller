using System;
using System.Linq;
using MlController.Core;
using Xunit;

namespace MlController.Tests;

public class ParsingTests
{
    // Keluaran asli "MuMuManager.exe info -v all" dari MuMu 15, dipendekkan.
    const string OneOpen = """
        { "0": { "adb_host_ip": "127.0.0.1", "adb_port": 16384, "index": "0", "is_android_started": true, "is_process_started": true, "name": "Android Device" } }
        """;
    const string TwoPlayers = """
        { "1": { "adb_port": 16416, "index": "1", "is_android_started": true, "is_process_started": true, "name": "Kedua" },
          "0": { "index": "0", "is_android_started": false, "is_process_started": false, "name": "Pertama" } }
        """;

    [Fact]
    public void Keadaan_MuMu_dibaca_dari_MuMuManager()
    {
        var player = Assert.Single(Mumu.Parse(OneOpen));
        Assert.Equal(("0", "Android Device", 16384, true, true), (player.Index, player.Name, player.Port, player.Opened, player.Started));
        Assert.Equal("7", Assert.Single(Mumu.Parse("""{ "index": "7", "name": "Sendiri" }""")).Index);
        Assert.Null(Mumu.Parse("MuMuManager gagal"));
        Assert.Empty(Mumu.Parse("{}"));
    }

    [Fact]
    public void MuMu_yang_menyala_dipakai_kecuali_pemakai_memilih_yang_lain()
    {
        var players = Mumu.Parse(TwoPlayers);
        Assert.Equal(new[] { "0", "1" }, players.Select(player => player.Index));
        Assert.Equal("1", Mumu.Choose(players, null).Index);
        Assert.Equal("0", Mumu.Choose(players, "0").Index);
        Assert.Equal("1", Mumu.Choose(players, "sudah dihapus").Index);
        Assert.Null(Mumu.Choose(Array.Empty<MumuPlayer>(), "0"));
    }

    [Fact]
    public void Hanya_HP_yang_tercolok_dihitung()
    {
        var phones = Phones.ParseDevices("""
            List of devices attached
            HPTIRUAN00000001       device product:CPH2579 model:CPH2579 device:OP5759L1 transport_id:4
            127.0.0.1:16384        device product:x model:MuMu device:y transport_id:1
            emulator-5554          device
            adb-HPTIRUAN-abc._adb-tls-connect._tcp device
            R58M000000B            unauthorized usb:1-2 transport_id:5
            """.Replace("\n", "\r\n"));
        Assert.Equal(new[] { "HPTIRUAN00000001", "R58M000000B" }, phones.Select(phone => phone.Serial));
        Assert.Equal(new[] { true, false }, phones.Select(phone => phone.Allowed));
        Assert.Equal(new[] { "CPH2579", null }, phones.Select(phone => phone.Model));
        Assert.Empty(Phones.ParseDevices("List of devices attached\r\n\r\n"));
        Assert.Empty(Phones.ParseDevices("* daemon not running; starting now at tcp:5037\r\n* daemon started successfully\r\n"));
    }

    [Fact]
    public void Nama_dan_versi_di_HP()
    {
        var oppo = Phones.ParseDetails("nama=OPPO A38\r\nnama=\r\nnama=\r\nmerek=OPPO\r\nnama=CPH2579\r\n    versionName=1.4.0\r\n");
        Assert.Equal(("OPPO A38", "OPPO", new Version(1, 4, 0)), (oppo.Name, oppo.Maker, oppo.App));
        var plain = Phones.ParseDetails("nama=\nnama=\nnama=\nmerek=samsung\nnama=SM-A155F\n");
        Assert.Equal("SM-A155F", plain.Name);
        Assert.Null(plain.App);
        Assert.Equal("HP", Phones.ParseDetails("error: device offline").Name);
    }

    [Theory]
    [InlineData(true, "Performing Streamed Install\nSuccess", "None")]
    [InlineData(false, "adb: failed to install x.apk: Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]", "RefusedByXiaomi")]
    [InlineData(false, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package id.mlcontroller signatures do not match newer version]", "OtherSignature")]
    [InlineData(false, "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]", "NewerInstalled")]
    [InlineData(false, "Failure [INSTALL_FAILED_OLDER_SDK: Requires newer sdk version #28 (current version is #27)]", "AndroidTooOld")]
    [InlineData(false, "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]", "StorageFull")]
    [InlineData(false, "Failure [INSTALL_FAILED_ABORTED: User rejected permissions]", "RefusedByPhone")]
    [InlineData(false, "error: device 'HPTIRUAN' not found", "CableLost")]
    [InlineData(false, "sesuatu yang baru", "Unknown")]
    public void Alasan_gagal_memasang(bool ok, string output, string expected) =>
        Assert.Equal(expected, Phones.ParseInstall(ok, output).ToString());

    [Fact]
    public void Versi_baru_hanya_dari_halaman_rilis_sendiri()
    {
        string Release(string url) => $$"""
            { "tag_name": "v1.6.0", "assets": [ { "browser_download_url": "https://github.com/Pierr15/ml-controller/releases/download/v1.6.0/catatan.txt" },
              { "browser_download_url": "{{url}}", "digest": "sha256:ABCD" } ] }
            """;
        var found = Updates.Parse(Release("https://github.com/Pierr15/ml-controller/releases/download/v1.6.0/ML-Controller-1.6.0.exe"));
        Assert.Equal((new Version(1, 6, 0), "ABCD"), (found.Version, found.Sha256));
        Assert.Null(Updates.Parse(Release("https://github.com/orang-lain/ml-controller/releases/download/v1.6.0/x.exe")));
        Assert.Null(Updates.Parse(Release("http://github.com/Pierr15/ml-controller/releases/download/v1.6.0/x.exe")));
        Assert.Null(Updates.Parse("""{ "message": "Not Found", "status": "404" }"""));
        Assert.Null(Updates.Parse("<html>"));
    }

    [Fact]
    public void Mobile_Legends_di_depan()
    {
        Assert.True(Checkup.IsGameInFront("  mCurrentFocus=Window{1a2b u0 com.mobile.legends/com.moba.unityplugin.MobaGameUnityActivity}"));
        Assert.False(Checkup.IsGameInFront("  mCurrentFocus=Window{1a2b u0 com.mumu.launcher/com.mumu.launcher.Launcher}"));
        Assert.False(Checkup.IsGameInFront("  mCurrentFocus=null"));
        Assert.Null(Checkup.IsGameInFront("error: device offline"));
    }

    [Fact]
    public void Argumen_dikutip_seperti_yang_dibaca_Windows()
    {
        Assert.Equal(@"-s A install -r ""D:\Berkas Saya\a.apk""", Run.Join("-s", "A", "install", "-r", @"D:\Berkas Saya\a.apk"));
        Assert.Equal(@"""D:\Berkas Saya\\"" """" ""a\""b""", Run.Join(@"D:\Berkas Saya\", "", "a\"b"));
    }
}
