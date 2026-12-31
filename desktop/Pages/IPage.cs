namespace MlController.Pages;

enum PageName
{
    Connect,
    Install,
    Check,
    Settings,
}

interface IPage
{
    /// <summary>Halamannya baru ditampilkan.</summary>
    void Enter();

    void Leave();

    /// <summary>Keadaan di Session berubah selama halaman ini terlihat.</summary>
    void Refresh();
}

/// <summary>Yang boleh diminta halaman dari jendelanya.</summary>
interface IShell
{
    void Open(PageName page);

    /// <summary>Buka pemasang versi baru, lalu keluar supaya berkasnya bisa diganti.</summary>
    void RunInstaller(string file);
}
