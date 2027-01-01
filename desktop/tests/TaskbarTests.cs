using System.Drawing;
using MlController.Core;
using Xunit;

namespace MlController.Tests;

public class TaskbarTests
{
    const int Gap = 12;

    static readonly Rectangle Screen = new(0, 0, 1920, 1200);
    static readonly Size Menu = new(250, 150);

    [Fact]
    public void Menu_menempel_ke_bilah_tugas_di_tepi_mana_pun()
    {
        Assert.Equal(new Point(1475, 52), Taskbar.Place(new(0, 40, 1920, 1160), TaskbarEdge.Top, new(1600, 20), Menu, Gap));
        Assert.Equal(new Point(1475, 998), Taskbar.Place(new(0, 0, 1920, 1160), TaskbarEdge.Bottom, new(1600, 1180), Menu, Gap));
        Assert.Equal(new Point(72, 925), Taskbar.Place(new(60, 0, 1860, 1200), TaskbarEdge.Left, new(30, 1000), Menu, Gap));
        Assert.Equal(new Point(1598, 925), Taskbar.Place(new(0, 0, 1860, 1200), TaskbarEdge.Right, new(1890, 1000), Menu, Gap));
    }

    [Fact]
    public void Menu_tidak_keluar_layar_walaupun_ikonnya_di_ujung()
    {
        var work = new Rectangle(0, 40, 1920, 1160);
        Assert.Equal(new Point(1658, 52), Taskbar.Place(work, TaskbarEdge.Top, new(1915, 20), Menu, Gap));
        Assert.Equal(new Point(12, 52), Taskbar.Place(work, TaskbarEdge.Top, new(5, 20), Menu, Gap));
        // Layar kedua di kiri layar utama, jadi angkanya negatif.
        Assert.Equal(new Point(-262, 52), Taskbar.Place(new(-1280, 40, 1280, 680), TaskbarEdge.Top, new(-3, 20), Menu, Gap));
    }

    [Fact]
    public void Pemberitahuan_tanpa_klik_ditaruh_di_ujung_dekat_jam()
    {
        Assert.Equal(new Point(1658, 52), Taskbar.Place(new(0, 40, 1920, 1160), TaskbarEdge.Top, null, Menu, Gap));
        Assert.Equal(new Point(1658, 998), Taskbar.Place(new(0, 0, 1920, 1160), TaskbarEdge.Bottom, null, Menu, Gap));
        Assert.Equal(new Point(72, 1038), Taskbar.Place(new(60, 0, 1860, 1200), TaskbarEdge.Left, null, Menu, Gap));
    }

    [Fact]
    public void Bilah_yang_menyembunyikan_diri_tetap_tidak_ditutupi()
    {
        Assert.Equal(new Rectangle(0, 40, 1920, 1160), Taskbar.Free(Screen, Screen, TaskbarEdge.Top, new(0, 0, 1920, 40)));
        Assert.Equal(new Rectangle(0, 0, 1920, 1160), Taskbar.Free(Screen, Screen, TaskbarEdge.Bottom, new(0, 1160, 1920, 40)));
        // Sudah dikurangi Windows, jadi tidak dikurangi dua kali.
        var work = new Rectangle(0, 40, 1920, 1160);
        Assert.Equal(work, Taskbar.Free(Screen, work, TaskbarEdge.Top, new(0, 0, 1920, 40)));
        // Bilahnya ada di layar lain.
        Assert.Equal(work, Taskbar.Free(Screen, work, TaskbarEdge.Top, new(1920, 0, 1920, 90)));
    }
}
