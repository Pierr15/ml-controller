using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using System.Windows;
using MlController.Core;

namespace MlController;

public partial class App : Application
{
    const string MutexName = "MLController";
    const string ShowName = "MLController.Tampilkan";
    const string ExitName = "MLController.Keluar";

    /// <summary>Dipakai pemasang sebelum mengganti atau menghapus berkas aplikasi.</summary>
    const string ExitArgument = "--keluar";

    static readonly TimeSpan ExitLimit = TimeSpan.FromSeconds(10);

    Mutex _alone;
    Session _session;
    MainWindow _window;
    Tray _tray;
    bool _leaving;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        if (e.Args.Contains(Firewall.AllowArgument) || e.Args.Contains(Firewall.RemoveArgument))
        {
            Shutdown(ChangeFirewall(e.Args.Contains(Firewall.AllowArgument)));
            return;
        }

        var first = false;
        try
        {
            _alone = new Mutex(true, MutexName, out first);
        }
        catch (UnauthorizedAccessException)
        {
            // Dijalankan oleh akun Windows lain; tetap dianggap sudah menyala.
        }
        if (e.Args.Contains(ExitArgument))
        {
            Shutdown(first || AskOtherToExit() ? 0 : 1);
            return;
        }
        if (!first)
        {
            Signal(ShowName);
            Shutdown();
            return;
        }

        _session = new Session(new Preferences(Places.Preferences));
        _window = new MainWindow(_session);
        _tray = new Tray(_session);
        _window.CloseWanted += OnCloseWanted;
        _window.InstallerWanted += RunInstaller;
        _tray.OpenWanted += Open;
        _tray.ExitWanted += Leave;
        Listen(ShowName, Open);
        Listen(ExitName, Leave);
        SessionEnding += (_, _) => _session.Stop().Wait(TimeSpan.FromSeconds(3));

        _session.Start();
        _window.Reveal();
    }

    void Open()
    {
        _tray.ClosePopup();
        _window.Reveal();
    }

    void OnCloseWanted()
    {
        if (!_session.Preferences.StayOn)
        {
            Leave();
            return;
        }
        _window.Hide();
        _tray.ExplainOnce();
    }

    /// <summary>Server dihentikan dulu, supaya jari yang masih menempel di MuMu dilepas.</summary>
    async void Leave()
    {
        if (_leaving) return;
        _leaving = true;
        _tray.Dispose();
        _window.Hide();
        await _session.Stop();
        _window.Leaving = true;
        Shutdown();
    }

    void RunInstaller(string file)
    {
        try
        {
            Process.Start(new ProcessStartInfo(file) { UseShellExecute = true });
        }
        catch (Win32Exception)
        {
            return; // pemakai memilih No di pertanyaan Administrator
        }
        Leave();
    }

    /// <summary>Dijalankan sebagai Administrator, oleh pemasang atau oleh tombol Izinkan.</summary>
    static int ChangeFirewall(bool allow)
    {
        try
        {
            if (allow) Firewall.AddRule(Places.Node);
            else Firewall.RemoveRules(Places.Node);
            return 0;
        }
        catch (Exception error) when (error is System.Runtime.InteropServices.COMException or UnauthorizedAccessException)
        {
            return 1;
        }
    }

    bool AskOtherToExit()
    {
        Signal(ExitName);
        try
        {
            return _alone != null && _alone.WaitOne(ExitLimit);
        }
        catch (AbandonedMutexException)
        {
            return true;
        }
    }

    static void Signal(string name)
    {
        try
        {
            if (!EventWaitHandle.TryOpenExisting(name, out var handle)) return;
            using (handle) handle.Set();
        }
        catch (UnauthorizedAccessException)
        {
            // Milik akun Windows lain.
        }
    }

    void Listen(string name, Action action)
    {
        var handle = new EventWaitHandle(false, EventResetMode.AutoReset, name);
        ThreadPool.RegisterWaitForSingleObject(handle, (_, _) => Dispatcher.BeginInvoke(action), null, Timeout.Infinite, false);
    }
}
