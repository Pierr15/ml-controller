using System;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Navigation;
using System.Windows.Threading;
using MlController.Controls;
using MlController.Core;
using MlController.Pages;
using Xunit;

namespace MlController.Tests;

/// <summary>
/// Halaman Pasang ke HP dengan adb tiruan yang mencatat setiap perintah. Menghapus aplikasi lama ikut menghapus semua
/// profil, jadi yang dijaga di sini: perintah itu tidak pernah dikirim sebelum pemakai menjawab pertanyaannya.
/// </summary>
public class InstallPageTests
{
    const string Phone = "HPTIRUAN00000001";
    const string OtherPhone = "HPTIRUAN00000002";

    /// <summary>"devices -l" | "shell ..." | install | uninstall. Keadaannya berupa berkas di folder yang sama.</summary>
    const string FakeAdb = """
        @echo off
        cd /d "%~dp0"
        echo %1 %2 %3 >>catatan.txt
        if "%1"=="devices" type hp.txt
        if "%3"=="shell" type keterangan.txt
        if "%3"=="uninstall" goto hapus
        if "%3"=="install" goto pasang
        exit /b 0
        :hapus
        if exist menolak.txt (echo Failure [DELETE_FAILED_INTERNAL_ERROR]& exit /b 1)
        del kunci-lama.txt
        copy /y tanpa-aplikasi.txt keterangan.txt >nul
        echo Success
        exit /b 0
        :pasang
        if exist kunci-lama.txt (echo Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]& exit /b 1)
        if exist penuh.txt (echo Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]& exit /b 1)
        copy /y versi-baru.txt keterangan.txt >nul
        echo Success
        exit /b 0
        """;

    static readonly Dispatcher Ui = StartUi();

    sealed class Shell : IShell
    {
        public void Open(PageName page) { }

        public void RunInstaller(string file) { }
    }

    sealed class Bench
    {
        public string Folder { get; } = Directory.CreateDirectory(Path.Combine(Path.GetTempPath(), "mlc-adb-" + Guid.NewGuid())).FullName;
        public InstallPage Page { get; set; }

        public void Write(string name, string text) => File.WriteAllText(Path.Combine(Folder, name), text.Replace("\r\n", "\n").Replace("\n", "\r\n"));

        public int Count(string command) => File.ReadAllLines(Path.Combine(Folder, "catatan.txt")).Count(line => line.Trim().EndsWith(" " + command, StringComparison.Ordinal));

        /// <summary>Seluruh tulisan di daftar langkah.</summary>
        public string Steps => string.Join("\n", Page.Steps.Children.OfType<StepRow>().Select(row => row.Heading.Text + "\n"
            + string.Concat(row.Text.Inlines.OfType<System.Windows.Documents.Run>().Select(run => run.Text))));

        public void Press(Button button)
        {
            Assert.Equal((Visibility.Visible, true), (button.Visibility, button.IsEnabled));
            button.RaiseEvent(new RoutedEventArgs(ButtonBase.ClickEvent));
        }

        /// <summary>Letak tombol di halaman seukuran jendelanya.</summary>
        public Rect Place(Button button)
        {
            Page.Measure(new Size(644, 532));
            Page.Arrange(new Rect(0, 0, 644, 532));
            Page.UpdateLayout();
            return button.TransformToAncestor(Page).TransformBounds(new Rect(button.RenderSize));
        }

        public async Task Until(Func<bool> ready, string what)
        {
            // Tiga puluh detik: di GitHub Actions, menjalankan satu program saja bisa jauh lebih lama.
            for (var i = 0; i < 600; i++)
            {
                if (ready()) return;
                await Task.Delay(50);
            }
            Assert.Fail($"Tidak terjadi: {what}. Tombol: {Page.Action.Content}. Langkah:\n{Steps}");
        }

        public Task UntilAction(string button) => Until(() => Equals(Page.Action.Content, button) && Page.Action.IsEnabled, $"tombol \"{button}\"");
    }

    static Dispatcher StartUi()
    {
        var started = new TaskCompletionSource<Dispatcher>();
        var thread = new Thread(() =>
        {
            // Gambar dan font dicari di program yang sedang berjalan, yaitu penjalan tes; arahkan ke aplikasinya.
            const BindingFlags hidden = BindingFlags.Static | BindingFlags.NonPublic;
            typeof(Application).GetField("_resourceAssembly", hidden)?.SetValue(null, typeof(App).Assembly);
            typeof(BaseUriHelper).GetField("_resourceAssembly", hidden)?.SetValue(null, typeof(App).Assembly);
            var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown };
            foreach (var name in new[] { "Icons", "Theme" })
            {
                app.Resources.MergedDictionaries.Add(new ResourceDictionary { Source = new Uri($"pack://application:,,,/ML Controller;component/{name}.xaml") });
            }
            started.SetResult(Dispatcher.CurrentDispatcher);
            Dispatcher.Run();
        }) { IsBackground = true };
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        return started.Task.Result;
    }

    /// <summary>Halaman dengan HP yang memakai aplikasi versi [installed] bertanda tangan lama.</summary>
    static Task OnPage(string installed, Func<Bench, Task> test) => Ui.InvokeAsync(async () =>
    {
        var bench = new Bench();
        var apk = typeof(Places).GetField("<Apk>k__BackingField", BindingFlags.Static | BindingFlags.NonPublic);
        try
        {
            bench.Write("adb.cmd", FakeAdb);
            bench.Write("hp.txt", $"List of devices attached\n{Phone} device model:CPH2579\n");
            bench.Write("keterangan.txt", $"nama=OPPO A38\nmerek=OPPO\nversionName={installed}\n");
            bench.Write("tanpa-aplikasi.txt", "nama=OPPO A38\nmerek=OPPO\n");
            bench.Write("versi-baru.txt", $"nama=OPPO A38\nmerek=OPPO\nversionName={Places.Version}\n");
            bench.Write("kunci-lama.txt", "");
            apk.SetValue(null, Path.Combine(bench.Folder, "ml-controller.apk"));

            var session = new Session(new Preferences(Path.Combine(bench.Folder, "pengaturan.json")));
            await session.Stop(); // jamnya menanyakan versi baru ke GitHub dan membaca MuMu di PC ini
            var adb = Path.Combine(bench.Folder, "adb.cmd").Replace(@"\", @"\\");
            session.Read(Json.Parse($$"""{ "tipe": "jalan", "kode": "4071", "port": 8765, "adb": "{{adb}}" }"""));
            bench.Page = new InstallPage(session, new Shell());
            bench.Page.Enter();
            await test(bench);
        }
        finally
        {
            bench.Page?.Leave();
            await Delete(bench.Folder);
        }
    }).Task.Unwrap();

    /// <summary>adb tiruan yang terakhir masih bisa berjalan di folder itu, dan Windows menolak menghapusnya selama itu.</summary>
    static async Task Delete(string folder)
    {
        for (var i = 0; ; i++)
        {
            try
            {
                Directory.Delete(folder, true);
                return;
            }
            catch (Exception error) when (i < 600 && error is (IOException or UnauthorizedAccessException))
            {
                await Task.Delay(50);
            }
        }
    }

    static async Task Refused(Bench bench)
    {
        await bench.UntilAction($"Perbarui ke {Places.Version}");
        bench.Press(bench.Page.Action);
        await bench.UntilAction("Hapus aplikasi lama");
        Assert.Equal(0, bench.Count("uninstall"));
    }

    [Fact]
    public Task Aplikasi_lama_hanya_dihapus_setelah_pertanyaannya_dijawab() => OnPage("1.0.0", async bench =>
    {
        await Refused(bench);
        bench.Press(bench.Page.Action);
        Assert.Contains("Hapus ML Controller dari OPPO A38?", bench.Steps);
        Assert.Equal(0, bench.Count("uninstall"));

        bench.Press(bench.Page.Other);
        await bench.UntilAction("Lihat kode");
        Assert.Equal((1, 2), (bench.Count("uninstall"), bench.Count("install")));
        Assert.Contains($"Versi {Places.Version} terpasang", bench.Steps);
        Assert.Contains("Impor", bench.Steps);
        Assert.Contains("Utama (2)", bench.Steps);
    });

    [Fact]
    public Task Ketukan_dobel_di_Hapus_membatalkan_bukan_menghapus() => OnPage("1.0.0", async bench =>
    {
        await Refused(bench);
        var first = bench.Place(bench.Page.Action);
        bench.Press(bench.Page.Action);
        Assert.Equal("Batal", bench.Page.Action.Content);
        Assert.True(bench.Place(bench.Page.Action).Contains(first), "sebagian tombol Hapus tidak tertutup Batal");
        Assert.False(bench.Place(bench.Page.Other).IntersectsWith(first), "ketukan dobel bisa mengenai Hapus lalu pasang");

        bench.Press(bench.Page.Action);
        Assert.Equal("Hapus aplikasi lama", bench.Page.Action.Content);
        await Task.Delay(300);
        Assert.Equal((0, 1), (bench.Count("uninstall"), bench.Count("install")));
    });

    [Fact]
    public Task HP_yang_ditukar_saat_ditanya_tidak_ikut_dihapus() => OnPage("1.0.0", async bench =>
    {
        await Refused(bench);
        bench.Press(bench.Page.Action);
        bench.Write("hp.txt", $"List of devices attached\n{OtherPhone} device model:CPH2579\n");
        await bench.UntilAction($"Perbarui ke {Places.Version}");
        Assert.Equal(Visibility.Collapsed, bench.Page.Other.Visibility);
        Assert.DoesNotContain("Hapus ML Controller", bench.Steps);
        Assert.Equal(0, bench.Count("uninstall"));
    });

    [Fact]
    public Task HP_yang_menolak_menghapus_tidak_dianggap_berhasil() => OnPage("1.0.0", async bench =>
    {
        bench.Write("menolak.txt", "");
        await Refused(bench);
        bench.Press(bench.Page.Action);
        bench.Press(bench.Page.Other);
        await bench.UntilAction("Coba lagi");
        Assert.Contains("Aplikasi lama belum terhapus", bench.Steps);
        Assert.Equal((1, 1), (bench.Count("uninstall"), bench.Count("install")));
    });

    [Fact]
    public Task Pemasangan_yang_gagal_sesudah_menghapus_tidak_berkata_HP_tidak_berubah() => OnPage("1.0.0", async bench =>
    {
        bench.Write("penuh.txt", "");
        await Refused(bench);
        bench.Press(bench.Page.Action);
        bench.Press(bench.Page.Other);
        await bench.UntilAction("Coba lagi");
        Assert.Equal("Aplikasi lama sudah dihapus dari HP", bench.Page.Footer.Text);

        File.Delete(Path.Combine(bench.Folder, "penuh.txt"));
        bench.Press(bench.Page.Action);
        await bench.UntilAction("Lihat kode");
        Assert.Contains("Impor", bench.Steps);
        Assert.Equal(1, bench.Count("uninstall"));
    });

    [Theory]
    [InlineData(Phone, true)]
    [InlineData(OtherPhone, false)]
    public Task HP_yang_terputus_sesudah_dihapus_tetap_diingatkan_mengimpor(string returning, bool reminded) => OnPage("1.0.0", async bench =>
    {
        bench.Write("penuh.txt", "");
        await Refused(bench);
        bench.Press(bench.Page.Action);
        bench.Press(bench.Page.Other);
        await bench.UntilAction("Coba lagi");

        bench.Write("hp.txt", "List of devices attached\n");
        await bench.Until(() => bench.Page.Footer.Text.StartsWith("HP belum terbaca"), "HP hilang dari halaman");
        File.Delete(Path.Combine(bench.Folder, "penuh.txt"));
        bench.Write("hp.txt", $"List of devices attached\n{returning} device model:CPH2579\n");
        await bench.UntilAction("Pasang ke HP");
        bench.Press(bench.Page.Action);
        await bench.UntilAction("Lihat kode");
        Assert.Equal(reminded, bench.Steps.Contains("Impor"));
    });

    [Theory]
    [InlineData("1.9.1")]
    [InlineData("1.10.0")]
    [InlineData(null)]
    public void HP_yang_bisa_mengekspor_disuruh_mengekspor_dulu(string installed)
    {
        var version = Phones.ParseVersion(installed);
        Assert.True(Phones.CanExport(version));
        Assert.Contains("Ekspor semua", InstallPage.OtherSignatureText(version));
        Assert.Contains("menghapus semua profil", InstallPage.OtherSignatureText(version));
    }

    [Fact]
    public Task HP_yang_belum_bisa_mengekspor_diarahkan_ke_versi_yang_bisa() => OnPage("1.0.0", async bench =>
    {
        await Refused(bench);
        Assert.Contains("versi 1.0.0 di HP belum bisa mengekspor", bench.Steps);
        Assert.Equal((Visibility.Visible, $"Unduh {Phones.ExportSince}"), (bench.Page.Other.Visibility, bench.Page.Other.Content));
        Assert.Equal("https://github.com/Pierr15/ml-controller/releases/tag/v1.9.1", Updates.PageOf(Phones.ExportSince));
    });
}
