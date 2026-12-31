using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Text;
using System.Threading.Tasks;

namespace MlController.Core;

/// <summary>
/// Server Node.js di belakang jendela. Laporannya satu JSON per baris lewat stdout, perintahnya lewat stdin; lihat
/// docs/jendela.md. Kalau aplikasi ini mati mendadak, stdin server tertutup dan server berhenti sendiri setelah
/// melepas semua sentuhan, jadi prosesnya tidak perlu dimatikan paksa.
///
/// Kedua event dipanggil di luar thread tampilan.
/// </summary>
sealed class ServerProcess
{
    static readonly TimeSpan StopLimit = TimeSpan.FromSeconds(4);

    const int MaxErrorLength = 8000;

    readonly Process _process;
    readonly object _writing = new();

    public event Action<Json> Reported;
    public event Action Exited;

    ServerProcess(Process process) => _process = process;

    /// <summary>Null kalau node.exe tidak bisa dijalankan.</summary>
    public static ServerProcess Start(IDictionary<string, object> settings, Action<ServerProcess> prepare)
    {
        var info = Run.Hidden(Places.Node, Path.Combine(Places.Server, "src", "window.js"));
        info.WorkingDirectory = Places.Server;
        info.RedirectStandardInput = true;
        info.RedirectStandardOutput = true;
        info.RedirectStandardError = true;
        info.StandardOutputEncoding = Encoding.UTF8;
        info.StandardErrorEncoding = Encoding.UTF8;
        var process = new Process { StartInfo = info, EnableRaisingEvents = true };
        var server = new ServerProcess(process);
        prepare(server);
        process.OutputDataReceived += (_, e) =>
        {
            if (e.Data != null && Json.Parse(e.Data) is { } report) server.Reported?.Invoke(report);
        };
        var errors = new StringBuilder();
        process.ErrorDataReceived += (_, e) =>
        {
            lock (errors)
            {
                if (e.Data != null && errors.Length < MaxErrorLength) errors.AppendLine(e.Data);
            }
        };
        process.Exited += (_, _) =>
        {
            // Laporan terakhir dibaca dulu. Dibatasi, karena proses adb bisa masih memegang pipanya.
            Task.Run(() => process.WaitForExit()).Wait(TimeSpan.FromSeconds(1));
            lock (errors) SaveErrors(errors.ToString());
            server.Exited?.Invoke();
        };
        try
        {
            process.Start();
        }
        catch (Win32Exception)
        {
            return null;
        }
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        settings["tipe"] = "mulai";
        server.Send(settings);
        return server;
    }

    public void Send(IDictionary<string, object> command)
    {
        // Ditulis sebagai byte UTF-8; StandardInput memakai kode halaman Windows, yang merusak nama folder berhuruf lain.
        var line = new UTF8Encoding(false).GetBytes(Json.Write(command) + "\n");
        try
        {
            lock (_writing)
            {
                var input = _process.StandardInput.BaseStream;
                input.Write(line, 0, line.Length);
                input.Flush();
            }
        }
        catch (Exception error) when (error is IOException or InvalidOperationException)
        {
            // Servernya baru saja berhenti; Exited akan mengabarkannya.
        }
    }

    /// <summary>Simpan penyebab server mati, supaya bisa dikirim ke pembuatnya.</summary>
    static void SaveErrors(string text)
    {
        if (text.Trim().Length == 0) return;
        try
        {
            Directory.CreateDirectory(Places.Data);
            File.WriteAllText(Places.ErrorLog, $"{DateTime.Now:yyyy-MM-dd HH:mm:ss}, versi {Places.Version}\r\n{text}");
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            // Catatan boleh gagal.
        }
    }

    /// <summary>Minta berhenti baik-baik. Server sendiri membatasi waktunya 2 detik.</summary>
    public Task Stop() => Task.Run(() =>
    {
        try
        {
            _process.StandardInput.Close();
            if (!_process.WaitForExit((int)StopLimit.TotalMilliseconds)) _process.Kill();
        }
        catch (Exception error) when (error is IOException or InvalidOperationException or Win32Exception)
        {
            // Sudah berhenti.
        }
    });
}
