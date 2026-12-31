using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;
using MlController.Core;
using Xunit;

namespace MlController.Tests;

public class SessionTests
{
    static Session NewSession() => new(new Preferences(Path.Combine(Path.GetTempPath(), "mlc-" + Guid.NewGuid() + ".json")));

    static void Feed(Session session, string report) => session.Read(Json.Parse(report));

    [Fact]
    public void HP_yang_tersambung_lalu_putus_sendiri()
    {
        var session = NewSession();
        session.Preferences.PhoneSeen = true; // supaya tidak menyimpan berkas
        Feed(session, $$"""{ "tipe": "hp", "tersambung": true, "nama": "OPPO A38", "versi": "{{Places.Version}}", "lewat": "debug" }""");
        Assert.Equal((PhoneState.Connected, "OPPO A38", "debug", false), (session.Phone, session.PhoneName, session.PhoneVia, session.PhoneOutdated));
        Feed(session, """{ "tipe": "hp", "tersambung": false, "sengaja": false }""");
        Assert.Equal(PhoneState.Dropped, session.Phone);
        Feed(session, """{ "tipe": "hp", "tersambung": false, "sengaja": true }""");
        Assert.Equal(PhoneState.Waiting, session.Phone);
    }

    [Fact]
    public void Aplikasi_HP_sebelum_1_5_dianggap_lama()
    {
        var session = NewSession();
        session.Preferences.PhoneSeen = true;
        Feed(session, """{ "tipe": "hp", "tersambung": true, "nama": null, "versi": null, "lewat": null }""");
        Assert.Equal(("HP", true), (session.PhoneName, session.PhoneOutdated));
    }

    [Fact]
    public void HP_lain_yang_ditolak_tidak_mengubah_tampilan_HP_yang_sedang_main()
    {
        var session = NewSession();
        session.Preferences.PhoneSeen = true;
        Feed(session, """{ "tipe": "ditolak", "status": 401, "tunggu": 0 }""");
        Assert.Equal(PhoneState.WrongCode, session.Phone);
        Feed(session, """{ "tipe": "ditolak", "status": 429, "tunggu": 30 }""");
        Assert.Equal(PhoneState.Blocked, session.Phone);
        Assert.InRange(session.BlockedSeconds, 28, 30);
        Feed(session, """{ "tipe": "hp", "tersambung": true, "nama": "HP", "versi": "1.5.0", "lewat": "wifi" }""");
        Feed(session, """{ "tipe": "ditolak", "status": 401, "tunggu": 0 }""");
        Assert.Equal(PhoneState.Connected, session.Phone);
    }

    [Fact]
    public void Alamat_terbaik_untuk_tiap_jalur()
    {
        var session = NewSession();
        Feed(session, """
            { "tipe": "alamat", "qr": ["10", "01"], "alamat": [ { "alamat": "192.168.42.7", "jenis": "usb" }, { "alamat": "127.0.0.1", "jenis": "debug" },
              { "alamat": "192.168.1.3", "jenis": "wifi" }, { "alamat": "192.168.1.9", "jenis": "lan" } ] }
            """);
        Assert.True(session.CableReady && session.AddressesKnown);
        Assert.Equal(("192.168.42.7", "192.168.1.3"), (session.Tethering.Address, session.Network.Address));
        Assert.Equal(new[] { "10", "01" }, session.Qr);
        Feed(session, """{ "tipe": "alamat", "alamat": [], "qr": [] }""");
        Assert.True(!session.CableReady && session.Tethering == null && session.Network == null);
    }

    [Fact]
    public void Server_yang_gagal_karena_port_dibedakan()
    {
        var session = NewSession();
        Feed(session, """{ "tipe": "gagal", "sebab": "port", "pesan": "x" }""");
        Assert.Equal(ServerState.PortTaken, session.Server);
        Feed(session, """{ "tipe": "gagal", "sebab": "lain", "pesan": "x" }""");
        Assert.Equal(ServerState.Stopped, session.Server);
    }

    /// <summary>Server sungguhan, tanpa adb dan tanpa MuMu, supaya HP yang sedang tercolok tidak tersentuh.</summary>
    [Fact]
    public async Task Server_dijalankan_dan_berhenti_sendiri_saat_jendelanya_hilang()
    {
        var probe = new TcpListener(IPAddress.Loopback, 0);
        probe.Start();
        var port = ((IPEndPoint)probe.LocalEndpoint).Port;
        probe.Stop();

        var reports = new BlockingCollection<Json>();
        var exited = new ManualResetEventSlim();
        var server = ServerProcess.Start(new Dictionary<string, object>
        {
            ["kode"] = "0427", ["port"] = port, ["adb"] = "127.0.0.1:1", ["adbExe"] = @"Z:\tidak ada\adb.exe", ["catatan"] = @"C:\Üser\catatan.txt",
        }, started =>
        {
            started.Reported += reports.Add;
            started.Exited += exited.Set;
        });
        Assert.NotNull(server);
        Json Next(string type) => reports.GetConsumingEnumerable(new CancellationTokenSource(TimeSpan.FromSeconds(20)).Token).First(report => report.Text("tipe") == type);

        var running = Next("jalan");
        Assert.Equal(("0427", port, false), (running.Text("kode"), running.Number("port"), running.Has("adb")));
        server.Send(new Dictionary<string, object> { ["tipe"] = "atur", ["videoSize"] = 1 });
        Assert.Contains("videoSize", Next("peringatan").Text("pesan"));
        await server.Stop();
        Assert.True(exited.Wait(TimeSpan.FromSeconds(5)));
    }
}
