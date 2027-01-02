using System;
using System.IO;
using System.Linq;
using System.Net;
using System.Security.Cryptography;
using System.Threading.Tasks;

namespace MlController.Core;

sealed class Release
{
    public Version Version { get; set; }
    public string Url { get; set; }

    /// <summary>SHA-256 dari GitHub, atau null kalau tidak disebutkan.</summary>
    public string Sha256 { get; set; }
}

/// <summary>
/// Menanyakan versi terbaru ke GitHub dan mengunduh pemasangnya. Tidak ada data pemakai yang dikirim, dan pemasangnya
/// baru dibuka kalau pemakai menekan tombolnya.
/// </summary>
static class Updates
{
    const string Repo = "Pierr15/ml-controller";
    const string Latest = "https://api.github.com/repos/" + Repo + "/releases/latest";
    const string Files = "https://github.com/" + Repo + "/releases/download/";

    /// <summary>Halaman rilis versi tertentu, untuk dibuka di peramban.</summary>
    public static string PageOf(Version version) => "https://github.com/" + Repo + "/releases/tag/v" + version;

    /// <summary>Null kalau tidak ada yang lebih baru, atau GitHub tidak bisa dihubungi.</summary>
    public static async Task<Release> Find(Version current)
    {
        try
        {
            using var client = NewClient();
            var release = Parse(await client.DownloadStringTaskAsync(Latest));
            return release != null && release.Version > current ? release : null;
        }
        catch (WebException)
        {
            return null;
        }
    }

    /// <summary>Lokasi pemasang yang sudah diunduh, atau null kalau gagal atau isinya tidak cocok.</summary>
    public static async Task<string> Download(Release release, string folder)
    {
        try
        {
            Directory.CreateDirectory(folder);
            var file = Path.Combine(folder, $"ML-Controller-{release.Version}.exe");
            var draft = file + ".unduh";
            using (var client = NewClient()) await client.DownloadFileTaskAsync(release.Url, draft);
            if (release.Sha256 != null && !Matches(draft, release.Sha256))
            {
                File.Delete(draft);
                return null;
            }
            if (File.Exists(file)) File.Delete(file);
            File.Move(draft, file);
            return file;
        }
        catch (Exception error) when (error is WebException or IOException or UnauthorizedAccessException)
        {
            return null;
        }
    }

    public static Release Parse(string text)
    {
        var json = Json.Parse(text);
        var version = Phones.ParseVersion(json?.Text("tag_name")?.TrimStart('v', 'V'));
        // Hanya berkas dari halaman rilis repo ini, apa pun yang tertulis di jawabannya.
        var installer = json?.Children("assets").FirstOrDefault(asset =>
            asset.Text("browser_download_url", "").StartsWith(Files, StringComparison.Ordinal)
            && asset.Text("browser_download_url").EndsWith(".exe", StringComparison.OrdinalIgnoreCase));
        if (version == null || installer == null) return null;
        var digest = installer.Text("digest", "");
        return new Release
        {
            Version = version,
            Url = installer.Text("browser_download_url"),
            Sha256 = digest.StartsWith("sha256:", StringComparison.Ordinal) ? digest.Substring(7) : null,
        };
    }

    static bool Matches(string file, string expected)
    {
        using var hash = SHA256.Create();
        using var stream = File.OpenRead(file);
        var actual = BitConverter.ToString(hash.ComputeHash(stream)).Replace("-", "");
        return string.Equals(actual, expected, StringComparison.OrdinalIgnoreCase);
    }

    static WebClient NewClient()
    {
        ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
        var client = new WebClient();
        client.Headers[HttpRequestHeader.UserAgent] = "ML-Controller"; // GitHub menolak permintaan tanpa nama program
        return client;
    }
}
