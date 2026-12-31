using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using MlController.Core;

namespace MlController.Pages;

/// <summary>Semua pengaturan langsung tersimpan. HP yang sedang tersambung tidak terputus karenanya.</summary>
public partial class SettingsPage : UserControl, IPage
{
    readonly Session _session;
    string _players;

    /// <summary>Sebelum ini true, isian yang berubah hanya sedang diisi dari berkas pengaturan.</summary>
    bool _filled;

    internal SettingsPage(Session session)
    {
        _session = session;
        InitializeComponent();
        var preferences = session.Preferences;
        Fill(SizeChoices, "ketajaman", new[] { "Ringan", "Seimbang", "Tajam" },
            Array.IndexOf(Preferences.VideoSizes, preferences.VideoSize), index => preferences.VideoSize = Preferences.VideoSizes[index]);
        Fill(RateChoices, "kelancaran", new[] { "30 fps", "60 fps" },
            Array.IndexOf(Preferences.VideoRates, preferences.VideoFps), index => preferences.VideoFps = Preferences.VideoRates[index]);
        StayOn.IsChecked = preferences.StayOn;
        CheckUpdates.IsChecked = preferences.CheckUpdates;
        DelayLog.IsChecked = preferences.DelayLog;
        _filled = true;
    }

    public void Enter()
    {
        _ = _session.ReadMumu(); // supaya MuMu yang baru dibuat ikut terlihat
        Refresh();
    }

    public void Leave()
    {
    }

    public void Refresh()
    {
        var exists = File.Exists(Places.DelayLog);
        OpenLog.Visibility = exists ? Visibility.Visible : Visibility.Collapsed;
        LogNote.Text = exists || !_session.Preferences.DelayLog ? "Untuk mencari penyebab delay" : "Catatannya muncul setelah video ML dibuka di HP";

        var players = _session.MumuPlayers;
        MumuSection.Visibility = players.Count > 1 ? Visibility.Visible : Visibility.Collapsed;
        var chosen = Mumu.Choose(players, _session.Preferences.Mumu);
        var shown = string.Join("|", players.Select(player => $"{player.Index} {player.Name}")) + chosen?.Index;
        if (shown == _players) return;
        _players = shown;
        Fill(MumuChoices, "mumu", players.Select(player => player.Name).ToArray(),
            players.ToList().IndexOf(chosen), index => _session.ChooseMumu(players[index].Index));
    }

    void Fill(StackPanel panel, string group, IReadOnlyList<string> names, int current, Action<int> choose)
    {
        panel.Children.Clear();
        for (var i = 0; i < names.Count; i++)
        {
            var index = i;
            var button = new RadioButton
            {
                Style = (Style)FindResource("SegmentButton"),
                Content = names[i],
                GroupName = group,
                IsChecked = i == current,
                Margin = new Thickness(i == 0 ? 0 : 2, 0, 0, 0),
            };
            // Checked, bukan Click: pembaca layar memilih tanpa klik.
            button.Checked += (_, _) =>
            {
                choose(index);
                _session.ApplyPreferences();
            };
            panel.Children.Add(button);
        }
    }

    void OnSwitch(object sender, RoutedEventArgs e)
    {
        if (!_filled) return;
        var preferences = _session.Preferences;
        preferences.StayOn = StayOn.IsChecked == true;
        preferences.CheckUpdates = CheckUpdates.IsChecked == true;
        preferences.DelayLog = DelayLog.IsChecked == true;
        _session.ApplyPreferences();
    }

    void OnOpenLog(object sender, RoutedEventArgs e) => Process.Start("notepad.exe", Run.Join(Places.DelayLog));
}
