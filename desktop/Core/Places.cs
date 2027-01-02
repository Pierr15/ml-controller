using System;
using System.IO;
using System.Linq;
using System.Reflection;

namespace MlController.Core;

/// <summary>Letak berkas aplikasi dan berkas milik pemakai.</summary>
static class Places
{
    public static readonly Version Version = Trim(Assembly.GetExecutingAssembly().GetName().Version);

    public static string App => AppDomain.CurrentDomain.BaseDirectory.TrimEnd('\\');

    public static string Exe => Assembly.GetExecutingAssembly().Location;

    /// <summary>Folder server di sebelah aplikasi, atau folder server di proyek kalau dijalankan dari hasil build.</summary>
    public static string Server { get; } = FindServer();

    /// <summary>node.exe bawaan pemasang. Tanpa itu dipakai Node.js yang terpasang di PC.</summary>
    public static string Node
    {
        get
        {
            var bundled = Path.Combine(Server, "node.exe");
            return File.Exists(bundled) ? bundled : FindInPath("node.exe") ?? bundled;
        }
    }

    /// <summary>Pengaturan dan catatan ada di folder pemakai, karena folder aplikasinya tidak boleh ditulisi.</summary>
    public static string Data { get; } = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ML Controller");

    public static string Preferences => Path.Combine(Data, "pengaturan.json");

    public static string DelayLog => Path.Combine(Data, "catatan-delay.txt");

    /// <summary>Kapan HP putus dan pulih, ditulis server.</summary>
    public static string LinkLog => Path.Combine(Data, "catatan-sambungan.txt");

    public static string ErrorLog => Path.Combine(Data, "catatan-galat.txt");

    public static string Downloads => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ML Controller", "unduhan");

    /// <summary>APK yang dibawa aplikasi ini, atau null.</summary>
    public static string Apk { get; } = FindApk();

    /// <summary>"1.5.0", bukan "1.5.0.0".</summary>
    public static Version Trim(Version version) => new(version.Major, version.Minor, Math.Max(0, version.Build));

    static string FindServer()
    {
        for (var folder = new DirectoryInfo(App); folder != null; folder = folder.Parent)
        {
            var server = Path.Combine(folder.FullName, "server");
            if (File.Exists(Path.Combine(server, "src", "window.js"))) return server;
        }
        return Path.Combine(App, "server");
    }

    static string FindApk()
    {
        var folder = Path.Combine(App, "hp");
        return Directory.Exists(folder)
            ? Directory.GetFiles(folder, "ml-controller-*.apk").OrderBy(file => file).LastOrDefault()
            : null;
    }

    static string FindInPath(string name) => (Environment.GetEnvironmentVariable("PATH") ?? "")
        .Split(new[] { ';' }, StringSplitOptions.RemoveEmptyEntries)
        .Select(folder =>
        {
            try
            {
                return Path.Combine(folder.Trim().Trim('"'), name);
            }
            catch (ArgumentException)
            {
                return null;
            }
        })
        .FirstOrDefault(File.Exists);
}
