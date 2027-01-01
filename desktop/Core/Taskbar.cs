using System;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace MlController.Core;

/// <summary>Tepi layar tempat bilah tugas menempel. Angkanya sama dengan ABE_* milik Windows.</summary>
enum TaskbarEdge
{
    Left = 0,
    Top = 1,
    Right = 2,
    Bottom = 3,
}

/// <summary>Letak bilah tugas Windows, dan tempat jendela kecil di dekatnya. Semua angkanya piksel layar.</summary>
static class Taskbar
{
    const uint GetTaskbarPosition = 5;

    /// <summary>
    /// Pojok kiri atas untuk jendela seukuran [size], menempel ke bilah tugas dengan jarak [gap]. [click] adalah
    /// titik ikon yang diklik; tanpa itu, jendelanya ditaruh di ujung bilah tempat jam berada.
    /// </summary>
    public static Point PlaceNear(Point? click, Size size, int gap)
    {
        var screen = click is { } point ? Screen.FromPoint(point) : Screen.PrimaryScreen;
        var (edge, bar) = Find();
        return Place(Free(screen.Bounds, screen.WorkingArea, edge, bar), edge, click, size, gap);
    }

    /// <summary>
    /// Bagian layar yang tidak tertutup bilah tugas. Bilah yang menyembunyikan diri tidak dikurangkan Windows dari
    /// [work], jadi dikurangkan di sini.
    /// </summary>
    internal static Rectangle Free(Rectangle bounds, Rectangle work, TaskbarEdge edge, Rectangle bar)
    {
        if (!bounds.IntersectsWith(bar)) return work;
        return edge switch
        {
            TaskbarEdge.Left => Rectangle.FromLTRB(Math.Max(work.Left, bar.Right), work.Top, work.Right, work.Bottom),
            TaskbarEdge.Top => Rectangle.FromLTRB(work.Left, Math.Max(work.Top, bar.Bottom), work.Right, work.Bottom),
            TaskbarEdge.Right => Rectangle.FromLTRB(work.Left, work.Top, Math.Min(work.Right, bar.Left), work.Bottom),
            _ => Rectangle.FromLTRB(work.Left, work.Top, work.Right, Math.Min(work.Bottom, bar.Top)),
        };
    }

    internal static Point Place(Rectangle free, TaskbarEdge edge, Point? click, Size size, int gap)
    {
        var left = free.Left + gap;
        var top = free.Top + gap;
        var right = free.Right - gap - size.Width;
        var bottom = free.Bottom - gap - size.Height;
        var x = click is { } point ? Between(point.X - size.Width / 2, left, right) : right;
        var y = click is { } other ? Between(other.Y - size.Height / 2, top, bottom) : bottom;
        return edge switch
        {
            TaskbarEdge.Left => new Point(left, y),
            TaskbarEdge.Top => new Point(x, top),
            TaskbarEdge.Right => new Point(right, y),
            _ => new Point(x, bottom),
        };
    }

    static int Between(int value, int low, int high) => Math.Max(low, Math.Min(value, high));

    /// <summary>Kalau Windows tidak menjawab, misalnya Explorer sedang dimulai ulang, dianggap di bawah.</summary>
    static (TaskbarEdge Edge, Rectangle Bar) Find()
    {
        var data = new AppBarData { Size = Marshal.SizeOf<AppBarData>() };
        if (SHAppBarMessage(GetTaskbarPosition, ref data) == IntPtr.Zero || data.Edge > (uint)TaskbarEdge.Bottom)
        {
            return (TaskbarEdge.Bottom, Rectangle.Empty);
        }
        return ((TaskbarEdge)data.Edge, Rectangle.FromLTRB(data.Left, data.Top, data.Right, data.Bottom));
    }

    [StructLayout(LayoutKind.Sequential)]
    struct AppBarData
    {
        public int Size;
        public IntPtr Window;
        public uint Message;
        public uint Edge;
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
        public IntPtr Extra;
    }

    [DllImport("shell32.dll")]
    static extern IntPtr SHAppBarMessage(uint message, ref AppBarData data);
}
