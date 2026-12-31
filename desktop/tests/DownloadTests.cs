using System;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;
using MlController.Core;
using Xunit;

namespace MlController.Tests;

public sealed class DownloadTests : IDisposable
{
    static readonly byte[] Installer = Encoding.ASCII.GetBytes("isi pemasang");

    readonly string _folder = Path.Combine(Path.GetTempPath(), "mlc-unduh-" + Guid.NewGuid());
    readonly TcpListener _server = new(IPAddress.Loopback, 0);

    public DownloadTests() => _server.Start();

    public void Dispose()
    {
        _server.Stop();
        if (Directory.Exists(_folder)) Directory.Delete(_folder, true);
    }

    Release NewRelease(string sha256) => new()
    {
        Version = new Version(1, 6, 0),
        Url = $"http://127.0.0.1:{((IPEndPoint)_server.LocalEndpoint).Port}/ML-Controller-1.6.0.exe",
        Sha256 = sha256,
    };

    /// <summary>Jawab satu permintaan seperti GitHub, atau putus di tengah jalan.</summary>
    async Task Answer(int status = 200, bool cut = false)
    {
        using var client = await _server.AcceptTcpClientAsync();
        var stream = client.GetStream();
        await stream.ReadAsync(new byte[4096], 0, 4096);
        var length = cut ? Installer.Length * 100 : Installer.Length;
        var head = Encoding.ASCII.GetBytes($"HTTP/1.1 {status} X\r\nContent-Length: {length}\r\nConnection: close\r\n\r\n");
        await stream.WriteAsync(head, 0, head.Length);
        await stream.WriteAsync(Installer, 0, Installer.Length);
    }

    [Fact]
    public async Task Pemasang_yang_cocok_disimpan_dan_unduhan_ulang_menimpanya()
    {
        using var hash = SHA256.Create();
        var release = NewRelease(BitConverter.ToString(hash.ComputeHash(Installer)).Replace("-", "").ToLowerInvariant());
        for (var i = 0; i < 2; i++)
        {
            var answer = Answer();
            var file = await Updates.Download(release, _folder);
            await answer;
            Assert.Equal("ML-Controller-1.6.0.exe", Path.GetFileName(file));
            Assert.Equal(Installer, File.ReadAllBytes(file));
        }
        Assert.Single(Directory.GetFiles(_folder));
    }

    [Fact]
    public async Task Pemasang_yang_isinya_berbeda_dibuang()
    {
        var answer = Answer();
        Assert.Null(await Updates.Download(NewRelease(new string('0', 64)), _folder));
        await answer;
        Assert.Empty(Directory.GetFiles(_folder));
    }

    [Fact]
    public async Task Unduhan_yang_gagal_atau_terputus_tidak_pernah_dianggap_selesai()
    {
        var missing = Answer(404);
        Assert.Null(await Updates.Download(NewRelease(null), _folder));
        await missing;
        var cut = Answer(cut: true);
        Assert.Null(await Updates.Download(NewRelease(null), _folder));
        await cut;
        Assert.DoesNotContain(Directory.GetFiles(_folder), file => file.EndsWith(".exe", StringComparison.Ordinal));
    }
}
