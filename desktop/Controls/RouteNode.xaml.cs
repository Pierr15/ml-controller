using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace MlController.Controls;

enum NodeLook
{
    /// <summary>Kepala komet: lingkaran toska berinti putih. Untuk PC yang siap.</summary>
    Head,
    Joined,
    Waiting,
    Bad,
}

/// <summary>Satu titik di jalur HP, PC, MuMu, beserta garis ke titik berikutnya.</summary>
public partial class RouteNode : UserControl
{
    double _size;
    bool? _linked;

    public RouteNode()
    {
        InitializeComponent();
        SizeChanged += (_, _) => PlaceLink();
    }

    /// <summary>[linked] null berarti tanpa garis: titik terakhir.</summary>
    internal void Show(string icon, string title, string note, NodeLook look, bool? linked, bool large)
    {
        _size = large ? 96 : 56;
        _linked = linked;
        Circle.Width = Circle.Height = _size;
        Fill.Fill = Brush(look == NodeLook.Head ? "Accent" : "Raised");
        Core.Width = Core.Height = look == NodeLook.Head ? (large ? 64 : 36) : 0;
        Edge.Brush = look switch
        {
            NodeLook.Head => null,
            NodeLook.Bad => Brush("Danger"),
            _ => Brush("Accent"),
        };
        Edge.Broken = look != NodeLook.Joined;
        Symbol.Data = (Geometry)FindResource("Icon" + icon);
        Symbol.Size = look == NodeLook.Head ? (large ? 36 : 20) : (large ? 40 : 24);
        Symbol.Foreground = Brush(look switch
        {
            NodeLook.Head => "Page",
            NodeLook.Bad => "DangerText",
            _ => "Text",
        });
        Labels.Margin = new Thickness(0, large ? 16 : 10, 0, 0);
        Heading.Text = title;
        Heading.FontSize = large ? 16 : 15;
        Note.Text = note;
        Note.Foreground = Brush(look == NodeLook.Bad ? "DangerText" : "TextSecondary");
        Link.Visibility = linked == null ? Visibility.Collapsed : Visibility.Visible;
        Link.Stroke = Brush(linked == true ? "Accent" : "RingBrush");
        Link.StrokeThickness = linked == true && large ? 4 : 3;
        Link.StrokeDashArray = linked == true ? null : new DoubleCollection { 0, 4 };
        PlaceLink();
    }

    void PlaceLink()
    {
        if (_linked == null || ActualWidth < _size) return;
        Link.X1 = _size + 14;
        Link.X2 = ActualWidth - 14;
        Link.Y1 = Link.Y2 = _size / 2;
    }

    Brush Brush(string key) => (Brush)FindResource(key);
}
