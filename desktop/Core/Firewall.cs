using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading.Tasks;

namespace MlController.Core;

/// <summary>
/// Izin Windows Firewall untuk node.exe milik aplikasi ini. Membacanya tidak butuh Administrator; mengubahnya
/// lewat aplikasi ini juga, yang dijalankan sekali lagi dengan [AllowArgument] sebagai Administrator.
/// </summary>
static class Firewall
{
    public const string AllowArgument = "--izinkan-firewall";
    public const string RemoveArgument = "--hapus-firewall";

    const string RuleName = "ML Controller";
    const int Inbound = 1;
    const int Allow = 1;
    const int Tcp = 6;
    const int AnyProtocol = 256;
    const int AllProfiles = int.MaxValue;
    static readonly int[] Profiles = { 1, 2, 4 }; // domain, privat, publik

    /// <summary>True kalau HP boleh masuk, false kalau tertahan, null kalau tidak bisa dibaca.</summary>
    public static Task<bool?> IsAllowed(string program, int port) => Task.Run<bool?>(() =>
    {
        try
        {
            dynamic policy = OpenPolicy();
            int active = policy.CurrentProfileTypes;
            List<int> guarded = Profiles.Where(profile => (active & profile) != 0 && (bool)policy.FirewallEnabled[profile]).ToList();
            List<Rule> rules = Rules(policy, program, port);
            // Aturan "tolak" selalu menang atas aturan "izinkan".
            return guarded.All(profile =>
                !rules.Any(rule => rule.Blocks && rule.Covers(profile)) && rules.Any(rule => !rule.Blocks && rule.Covers(profile)));
        }
        catch (Exception error) when (error is COMException or InvalidCastException
            or Microsoft.CSharp.RuntimeBinder.RuntimeBinderException or UnauthorizedAccessException)
        {
            return null;
        }
    });

    /// <summary>Tampilkan pertanyaan Administrator, lalu pasang izinnya. False kalau ditolak.</summary>
    public static Task<bool> AskToAllow() => Task.Run(() =>
    {
        try
        {
            using var process = Process.Start(new ProcessStartInfo(Places.Exe, AllowArgument)
            {
                UseShellExecute = true,
                Verb = "runas",
            });
            process.WaitForExit();
            return process.ExitCode == 0;
        }
        catch (Win32Exception)
        {
            return false; // pemakai memilih No
        }
    });

    /// <summary>
    /// Ganti semua aturan milik [program] dengan satu izin untuk perangkat di jaringan yang sama. Berlaku juga di
    /// jaringan publik, karena Windows menganggap USB tethering sebagai jaringan publik.
    /// </summary>
    public static void AddRule(string program)
    {
        RemoveRules(program);
        dynamic rule = Activator.CreateInstance(Type.GetTypeFromProgID("HNetCfg.FWRule", true));
        rule.Name = RuleName;
        rule.Description = "Supaya HP di jaringan yang sama bisa tersambung ke ML Controller.";
        rule.ApplicationName = program;
        rule.Protocol = Tcp;
        rule.RemoteAddresses = "LocalSubnet";
        rule.Direction = Inbound;
        rule.Action = Allow;
        rule.Profiles = AllProfiles;
        rule.Enabled = true;
        OpenPolicy().Rules.Add(rule);
    }

    /// <summary>
    /// Termasuk aturan "tolak" yang dibuat Windows saat pertanyaannya pernah dijawab Batal. Rules.Remove() memilih
    /// menurut nama, dan nama buatan Windows bisa sama dengan milik program lain, jadi namanya diganti dulu.
    ///
    /// Hanya untuk node.exe di folder aplikasi ini. Node.js yang dipasang sendiri oleh pemakai bisa punya aturan untuk
    /// keperluan lain.
    /// </summary>
    public static void RemoveRules(string program)
    {
        if (!program.StartsWith(Places.App + "\\", StringComparison.OrdinalIgnoreCase)) return;
        dynamic policy = OpenPolicy();
        var mine = new List<dynamic>();
        foreach (dynamic rule in policy.Rules)
        {
            if (IsFor(rule, program)) mine.Add(rule);
        }
        foreach (var rule in mine)
        {
            var name = "ML Controller, dihapus " + Guid.NewGuid();
            rule.Name = name;
            policy.Rules.Remove(name);
        }
    }

    sealed class Rule
    {
        public bool Blocks;
        public int ForProfiles;
        public bool Covers(int profile) => (ForProfiles & profile) != 0;
    }

    static List<Rule> Rules(dynamic policy, string program, int port)
    {
        var found = new List<Rule>();
        foreach (dynamic rule in policy.Rules)
        {
            if (!(bool)rule.Enabled || (int)rule.Direction != Inbound) continue;
            if (!IsFor(rule, program) && !IsForPort(rule, port)) continue;
            var protocol = (int)rule.Protocol;
            if (protocol != Tcp && protocol != AnyProtocol) continue;
            found.Add(new Rule { Blocks = (int)rule.Action != Allow, ForProfiles = (int)rule.Profiles });
        }
        return found;
    }

    static bool IsFor(dynamic rule, string program)
    {
        var name = (string)rule.ApplicationName;
        return name != null
            && string.Equals(Environment.ExpandEnvironmentVariables(name), program, StringComparison.OrdinalIgnoreCase);
    }

    /// <summary>Izin untuk portnya saja, tanpa menyebut program, seperti yang disarankan README untuk server di terminal.</summary>
    static bool IsForPort(dynamic rule, int port) => string.IsNullOrEmpty((string)rule.ApplicationName)
        && (int)rule.Protocol == Tcp
        && ((string)rule.LocalPorts ?? "").Split(',').Contains(port.ToString());

    static dynamic OpenPolicy() => Activator.CreateInstance(Type.GetTypeFromProgID("HNetCfg.FwPolicy2", true));
}
