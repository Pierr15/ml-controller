using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using MlController.Controls;
using MlController.Core;

namespace MlController.Pages;

/// <summary>Memeriksa MuMu, HP, dan Windows, lalu menjelaskan cara memperbaiki yang bermasalah.</summary>
public partial class CheckPage : UserControl, IPage
{
    readonly Session _session;
    readonly IShell _shell;
    bool _running;

    internal CheckPage(Session session, IShell shell)
    {
        _session = session;
        _shell = shell;
        InitializeComponent();
    }

    public void Enter() => Run();

    public void Leave()
    {
    }

    /// <summary>Hasilnya tidak ikut berubah sendiri: pemeriksaan hanya jalan saat diminta.</summary>
    public void Refresh()
    {
    }

    async void Run()
    {
        if (_running) return;
        _running = true;
        Again.IsEnabled = false;
        AgainText.Text = "Memeriksa";
        if (Rows.Children.Count == 0)
        {
            Heading.Text = "Memeriksa";
            Note.Text = "Melihat MuMu, HP, dan Windows Firewall";
        }
        try
        {
            Draw(await Checkup.Run(_session));
        }
        finally
        {
            _running = false;
            Again.IsEnabled = true;
            AgainText.Text = "Periksa lagi";
        }
    }

    void Draw(List<Check> checks)
    {
        var problems = checks.Where(check => check.Result == CheckResult.Problem).ToList();
        Heading.Text = problems.Count switch
        {
            0 => "Tidak ada masalah di PC ini",
            1 => "Satu hal perlu diperbaiki",
            _ => $"{problems.Count} hal perlu diperbaiki",
        };
        Note.Text = problems.Count == 0
            ? "HP tetap tidak tersambung? Pastikan WiFi-nya sama dan matikan VPN di HP."
            : $"Diperiksa pukul {DateTime.Now:HH.mm}";
        // Kalau tidak ada tombol perbaikan, langkah berikutnya memang memeriksa lagi.
        var byHand = problems.Count > 0 && problems.All(check => check.Action == CheckAction.None);
        Again.Style = (Style)FindResource(byHand ? "PrimaryButton" : "PillButton");
        Rows.Children.Clear();
        foreach (var check in checks) Rows.Children.Add(new CheckRow(check, () => Fix(check.Action)));
    }

    async void Fix(CheckAction action)
    {
        switch (action)
        {
            case CheckAction.OpenMumu:
                _ = _session.OpenMumu();
                _shell.Open(PageName.Connect); // kemajuannya terlihat di sana
                break;
            case CheckAction.InstallApp:
                _shell.Open(PageName.Install);
                break;
            case CheckAction.AllowFirewall:
                if (await _session.AllowFirewall()) Run();
                break;
        }
    }

    void OnAgain(object sender, RoutedEventArgs e) => Run();
}
