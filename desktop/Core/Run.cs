using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Text;
using System.Threading.Tasks;

namespace MlController.Core;

sealed class RunResult
{
    public int Code { get; set; } = -1;
    public string Output { get; set; } = "";
    public bool TimedOut { get; set; }
    public bool Ok => Code == 0;
}

/// <summary>Menjalankan program lain tanpa jendela, di luar thread tampilan.</summary>
static class Run
{
    /// <summary>Keluaran biasa dan keluaran galatnya digabung.</summary>
    public static Task<RunResult> Read(string exe, TimeSpan limit, params string[] args) => Task.Run(() =>
    {
        var output = new StringBuilder();
        void Collect(string line)
        {
            if (line == null) return;
            lock (output) output.AppendLine(line);
        }

        var result = new RunResult();
        try
        {
            using var process = new Process { StartInfo = Hidden(exe, args) };
            process.StartInfo.RedirectStandardOutput = true;
            process.StartInfo.RedirectStandardError = true;
            process.StartInfo.StandardOutputEncoding = Encoding.UTF8;
            process.StartInfo.StandardErrorEncoding = Encoding.UTF8;
            process.OutputDataReceived += (_, e) => Collect(e.Data);
            process.ErrorDataReceived += (_, e) => Collect(e.Data);
            process.Start();
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            if (process.WaitForExit((int)limit.TotalMilliseconds))
            {
                result.Code = process.ExitCode;
                // Tunggu sisa keluarannya. Dibatasi, karena daemon adb yang ikut dihidupkan bisa masih memegang pipanya.
                Task.Run(() => process.WaitForExit()).Wait(TimeSpan.FromSeconds(1));
            }
            else
            {
                result.TimedOut = true;
                Stop(process);
            }
        }
        catch (Win32Exception error)
        {
            Collect(error.Message);
        }
        lock (output) result.Output = output.ToString().Trim();
        return result;
    });

    /// <summary>
    /// Tanpa membaca keluarannya. Dipakai untuk program yang meninggalkan proses di belakang, seperti "adb
    /// start-server": proses itu mewarisi pipanya, jadi Read() akan menunggu sampai batas waktunya.
    /// </summary>
    public static Task<bool> Quietly(string exe, TimeSpan limit, params string[] args) => Task.Run(() =>
    {
        try
        {
            using var process = Process.Start(Hidden(exe, args));
            if (process.WaitForExit((int)limit.TotalMilliseconds)) return process.ExitCode == 0;
            Stop(process);
        }
        catch (Win32Exception)
        {
            // Programnya tidak ada atau tidak boleh dijalankan.
        }
        return false;
    });

    public static ProcessStartInfo Hidden(string exe, params string[] args) => new(exe, Join(args))
    {
        UseShellExecute = false,
        CreateNoWindow = true,
    };

    /// <summary>Aturan kutip CommandLineToArgvW: garis miring terbalik hanya digandakan kalau diikuti tanda kutip.</summary>
    public static string Join(params string[] args) => string.Join(" ", args.Select(Quote));

    static string Quote(string arg)
    {
        if (arg.Length > 0 && arg.All(c => !char.IsWhiteSpace(c) && c != '"')) return arg;
        var text = new StringBuilder("\"");
        var slashes = 0;
        foreach (var c in arg)
        {
            if (c == '\\')
            {
                slashes++;
                continue;
            }
            text.Append('\\', c == '"' ? slashes * 2 + 1 : slashes).Append(c);
            slashes = 0;
        }
        return text.Append('\\', slashes * 2).Append('"').ToString();
    }

    static void Stop(Process process)
    {
        try
        {
            process.Kill();
        }
        catch (InvalidOperationException)
        {
            // Sudah selesai sendiri.
        }
        catch (Win32Exception)
        {
            // Sedang berhenti.
        }
    }
}
