using Microsoft.UI;
using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;

namespace StringDeck.Controls;

/// <summary>One thing on a <see cref="DragBoard"/>: its id, its size in cells and what it shows.</summary>
public sealed record BoardItem(string Key, int W, int H, FrameworkElement Content);

/// <summary>
/// A grid you arrange with the mouse, like the phone's Home: drag a tile to move it (the others make room as you go),
/// drag its bottom-right corner to resize it, click × to remove it, click it to select it.
/// Tiles are placed first-fit in reading order, the same rule the phone uses, so what you see here is what the phone shows.
/// </summary>
public sealed class DragBoard : Canvas
{
    sealed class Host
    {
        public required BoardItem Item;
        public required Grid Root;
        public required Border Outline;
        public required FrameworkElement Remove, Grip;
        public readonly ScaleTransform Scale = new();
        public Rect? Cell;
        public double X = double.NaN, Y, S = 1;   // where it is drawn now; it glides toward Cell
    }

    enum Mode { None, Pending, Move, Resize, Remove }

    readonly Dictionary<string, Host> _hosts = new();
    List<BoardItem> _order = new();
    Mode _mode;
    string? _key;
    Point _start, _grab, _pointer;
    string? _lastTarget;
    bool _ticking;
    TimeSpan _lastFrame;

    /// <summary>Columns, and rows (0 = as many rows as the items need, each <see cref="CellHeight"/> tall).</summary>
    public int Cols { get; set; } = 5;
    public int Rows { get; set; } = 3;
    public double CellHeight { get; set; } = 100;
    public double Gap { get; set; } = 12;
    public double Radius { get; set; } = 16;
    public bool Editing { get; set; } = true;
    public bool CanResize { get; set; }
    public bool CanRemove { get; set; } = true;
    public Func<string, int> MinCols { get; set; } = _ => 1;
    public Func<string, bool> Fixed { get; set; } = _ => false;
    public Brush Accent { get; set; } = new SolidColorBrush(Colors.DodgerBlue);
    public Brush ChipFill { get; set; } = new SolidColorBrush(Colors.Black);
    public Brush ChipLine { get; set; } = new SolidColorBrush(Colors.Gray);
    public Brush ChipText { get; set; } = new SolidColorBrush(Colors.White);

    string? _selected;
    public string? Selected
    {
        get => _selected;
        set { _selected = value; foreach (var h in _hosts.Values) Chrome(h); }
    }

    /// <summary>True from the press until the tile is dropped: hold off rebuilding the board meanwhile.</summary>
    public bool Busy => _mode != Mode.None;

    /// <summary>The new order and sizes after a move or resize.</summary>
    public event Action<List<BoardItem>>? Committed;
    public event Action<string>? Clicked;
    public event Action<string>? Removed;

    public DragBoard()
    {
        Background = new SolidColorBrush(Colors.Transparent);
        SizeChanged += (_, _) => Place(animate: false);
        PointerPressed += OnPressed;
        PointerMoved += OnMoved;
        PointerReleased += OnReleased;
        PointerCanceled += (_, e) => End(e, cancelled: true);
        PointerCaptureLost += (_, e) => End(e, cancelled: true);
    }

    // ------------------------------------------------------------------ items

    /// <summary>Shows these items. Tiles that keep their key keep their place on screen, so a redraw never jumps.</summary>
    public void SetItems(IReadOnlyList<BoardItem> items)
    {
        var keys = items.Select(i => i.Key).ToHashSet();
        foreach (var gone in _hosts.Keys.Where(k => !keys.Contains(k)).ToList())
        {
            Children.Remove(_hosts[gone].Root);
            _hosts.Remove(gone);
        }
        foreach (var item in items)
        {
            if (_hosts.TryGetValue(item.Key, out var h))
            {
                h.Item = item;
                if (h.Root.Children[0] != item.Content)
                {
                    h.Root.Children.RemoveAt(0);
                    h.Root.Children.Insert(0, item.Content);
                }
            }
            else
            {
                h = NewHost(item);
                _hosts[item.Key] = h;
                Children.Add(h.Root);
            }
            Chrome(h);
        }
        _order = items.ToList();
        Place(animate: true);
    }

    Host NewHost(BoardItem item)
    {
        var root = new Grid { RenderTransformOrigin = new Point(0.5, 0.5), IsHitTestVisible = false };
        var h = new Host
        {
            Item = item,
            Root = root,
            Outline = new Border { BorderThickness = new Thickness(2), CornerRadius = new CornerRadius(Radius) },
            Remove = Chip("\uE711", HorizontalAlignment.Right, VerticalAlignment.Top),
            Grip = Chip("\uE740", HorizontalAlignment.Right, VerticalAlignment.Bottom, filled: true),
        };
        root.RenderTransform = h.Scale;
        root.Children.Add(item.Content);
        root.Children.Add(h.Outline);
        root.Children.Add(h.Remove);
        root.Children.Add(h.Grip);
        return h;
    }

    FrameworkElement Chip(string glyph, HorizontalAlignment ha, VerticalAlignment va, bool filled = false)
    {
        var g = new Grid { Width = 26, Height = 26, Margin = new Thickness(6), HorizontalAlignment = ha, VerticalAlignment = va };
        g.Children.Add(new Ellipse
        {
            Fill = filled ? Accent : ChipFill,
            Stroke = filled ? null : ChipLine,
            StrokeThickness = 1,
        });
        g.Children.Add(new FontIcon
        {
            Glyph = glyph, FontSize = 11, Foreground = filled ? new SolidColorBrush(Colors.White) : ChipText,
            FontFamily = new FontFamily("Segoe Fluent Icons,Segoe MDL2 Assets"), IsTextScaleFactorEnabled = false,
        });
        return g;
    }

    void Chrome(Host h)
    {
        bool fixedItem = Fixed(h.Item.Key);
        bool selected = h.Item.Key == _selected;
        h.Outline.BorderBrush = Editing && !fixedItem ? Accent : null;
        h.Outline.Opacity = selected ? 1 : 0.45;
        h.Outline.BorderThickness = new Thickness(selected ? 3 : 1.5);
        h.Remove.Visibility = Editing && CanRemove && !fixedItem ? Visibility.Visible : Visibility.Collapsed;
        h.Grip.Visibility = Editing && CanResize && !fixedItem ? Visibility.Visible : Visibility.Collapsed;
    }

    // ------------------------------------------------------------------ packing

    /// <summary>
    /// First fit in reading order. A tile with no room at its size shrinks (narrower first, then shorter) into the
    /// first gap it fits; only a tile with no free cell at all is left out. Same rule as the phone's pack().
    /// </summary>
    public static List<(int x, int y, int w, int h)?> Pack(IEnumerable<(int w, int h)> sizes, int cols, int rows)
    {
        var used = new bool[rows, cols];
        bool Fits(int x, int y, int w, int h)
        {
            for (int yy = y; yy < y + h; yy++)
                for (int xx = x; xx < x + w; xx++)
                    if (used[yy, xx]) return false;
            return true;
        }
        var result = new List<(int, int, int, int)?>();
        foreach (var (w0, h0) in sizes)
        {
            (int, int, int, int)? found = null;
            for (int h = Math.Clamp(h0, 1, rows); h >= 1 && found == null; h--)
                for (int w = Math.Clamp(w0, 1, cols); w >= 1 && found == null; w--)
                    for (int y = 0; y <= rows - h && found == null; y++)
                        for (int x = 0; x <= cols - w && found == null; x++)
                            if (Fits(x, y, w, h)) found = (x, y, w, h);
            if (found is var (fx, fy, fw, fh))
                for (int yy = fy; yy < fy + fh; yy++)
                    for (int xx = fx; xx < fx + fw; xx++)
                        used[yy, xx] = true;
            result.Add(found);
        }
        return result;
    }

    int RowCount => Rows > 0 ? Rows : Math.Max(1, (int)Math.Ceiling(_order.Sum(i => i.W * i.H) / (double)Cols));
    double CellW => (ActualWidth - Gap * (Cols - 1)) / Cols;
    double CellH => Rows > 0 ? (ActualHeight - Gap * (Rows - 1)) / Rows : CellHeight;

    void Place(bool animate)
    {
        if (Rows <= 0) Height = RowCount * CellHeight + Gap * (RowCount - 1);
        double cw = CellW, ch = CellH;
        if (ActualWidth <= 0 || cw <= 0 || ch <= 0) return;
        var cells = Pack(_order.Select(i => (i.W, i.H)), Cols, RowCount);
        for (int i = 0; i < _order.Count; i++)
        {
            var h = _hosts[_order[i].Key];
            if (cells[i] is not var (x, y, w, hh))
            {
                h.Root.Visibility = Visibility.Collapsed;
                h.Cell = null;
                continue;
            }
            h.Root.Visibility = Visibility.Visible;
            var rect = new Rect(x * (cw + Gap), y * (ch + Gap), w * cw + (w - 1) * Gap, hh * ch + (hh - 1) * Gap);
            h.Cell = rect;
            h.Root.Width = rect.Width;
            h.Root.Height = rect.Height;
            if (!animate || double.IsNaN(h.X)) { h.X = rect.X; h.Y = rect.Y; Apply(h); }
        }
        Tick();
    }

    static void Apply(Host h)
    {
        SetLeft(h.Root, h.X);
        SetTop(h.Root, h.Y);
        h.Scale.ScaleX = h.Scale.ScaleY = h.S;
    }

    /// <summary>Glides every tile toward its cell, one step a frame, until all are home.</summary>
    void Tick()
    {
        if (_ticking) return;
        _ticking = true;
        _lastFrame = TimeSpan.Zero;
        CompositionTarget.Rendering += OnFrame;
    }

    void OnFrame(object? sender, object e)
    {
        var now = ((RenderingEventArgs)e).RenderingTime;
        double dt = _lastFrame == TimeSpan.Zero ? 1 / 60.0 : Math.Clamp((now - _lastFrame).TotalSeconds, 0, 0.1);
        _lastFrame = now;
        double k = 1 - Math.Exp(-dt * 16);
        bool moving = false;
        foreach (var h in _hosts.Values)
        {
            if (h.Cell is not Rect c) continue;
            bool lifted = h.Item.Key == _key && _mode == Mode.Move;
            double tx = lifted ? _pointer.X - _grab.X : c.X, ty = lifted ? _pointer.Y - _grab.Y : c.Y, ts = lifted ? 1.04 : 1;
            if (lifted) { h.X = tx; h.Y = ty; }
            else { h.X += (tx - h.X) * k; h.Y += (ty - h.Y) * k; }
            h.S += (ts - h.S) * k;
            if (Math.Abs(tx - h.X) < 0.3 && Math.Abs(ty - h.Y) < 0.3 && Math.Abs(ts - h.S) < 0.002) { h.X = tx; h.Y = ty; h.S = ts; }
            else moving = true;
            Apply(h);
        }
        if (!moving && _mode != Mode.Move)
        {
            CompositionTarget.Rendering -= OnFrame;
            _ticking = false;
        }
    }

    // ------------------------------------------------------------------ pointer

    string? HitKey(Point p) => _order.Select(i => _hosts[i.Key]).FirstOrDefault(h => h.Cell is Rect r && r.Contains(p))?.Item.Key;

    void OnPressed(object sender, PointerRoutedEventArgs e)
    {
        if (_mode != Mode.None) return;
        var pt = e.GetCurrentPoint(this);
        if (pt.PointerDeviceType == PointerDeviceType.Mouse && !pt.Properties.IsLeftButtonPressed) return;
        var p = pt.Position;
        var key = HitKey(p);
        if (key == null) return;
        var r = _hosts[key].Cell!.Value;
        bool fixedItem = Fixed(key);
        _mode = Mode.Pending;
        if (Editing && !fixedItem && CanRemove && p.X > r.Right - 40 && p.Y < r.Top + 40) _mode = Mode.Remove;
        else if (Editing && !fixedItem && CanResize && p.X > r.Right - 40 && p.Y > r.Bottom - 40) _mode = Mode.Resize;
        _key = key;
        _start = p;
        _grab = new Point(p.X - r.X, p.Y - r.Y);
        _lastTarget = null;
        CapturePointer(e.Pointer);
        e.Handled = true;
    }

    void OnMoved(object sender, PointerRoutedEventArgs e)
    {
        if (_key == null) return;
        var p = e.GetCurrentPoint(this).Position;
        _pointer = p;
        var h = _hosts[_key];
        switch (_mode)
        {
            case Mode.Pending when Editing && !Fixed(_key) && Math.Abs(p.X - _start.X) + Math.Abs(p.Y - _start.Y) > 6:
                _mode = Mode.Move;
                Canvas.SetZIndex(h.Root, 10);
                h.Root.Opacity = 0.95;
                Selected = _key;
                Tick();
                goto case Mode.Move;
            case Mode.Move:
                {
                    var target = HitKey(p);
                    if (target == null || target == _key) _lastTarget = null;
                    else if (target != _lastTarget && !Fixed(target))
                    {
                        _lastTarget = target;
                        int from = _order.FindIndex(i => i.Key == _key), to = _order.FindIndex(i => i.Key == target);
                        var item = _order[from];
                        _order.RemoveAt(from);
                        _order.Insert(to, item);
                        Place(animate: true);
                    }
                    _pointer = p;
                    break;
                }
            case Mode.Resize when h.Cell is Rect c:
                {
                    if (Selected != _key) { Selected = _key; Clicked?.Invoke(_key); }
                    int w = Math.Clamp((int)Math.Ceiling((p.X - c.X + Gap / 2) / (CellW + Gap)), MinCols(_key), Cols);
                    int hh = Math.Clamp((int)Math.Ceiling((p.Y - c.Y + Gap / 2) / (CellH + Gap)), 1, RowCount);
                    var i = _order.FindIndex(x => x.Key == _key);
                    if (_order[i].W != w || _order[i].H != hh)
                    {
                        _order[i] = _order[i] with { W = w, H = hh };
                        h.Item = _order[i];
                        Place(animate: true);
                    }
                    break;
                }
        }
        e.Handled = true;
    }

    void OnReleased(object sender, PointerRoutedEventArgs e) => End(e, cancelled: false);

    void End(PointerRoutedEventArgs e, bool cancelled)
    {
        if (_key == null) return;
        var key = _key;
        var mode = _mode;
        var h = _hosts.GetValueOrDefault(key);
        _key = null;
        _mode = Mode.None;
        ReleasePointerCaptures();
        if (h != null && mode == Mode.Move)
        {
            Canvas.SetZIndex(h.Root, 0);
            h.Root.Opacity = 1;
            Tick();
        }
        if (cancelled && mode is Mode.Pending or Mode.Remove) return;
        switch (mode)
        {
            case Mode.Move or Mode.Resize:
                // Sizes as asked for: a tile squeezed into a gap grows back once there is room again (as on the phone).
                Committed?.Invoke(_order.ToList());
                break;
            case Mode.Remove:
                if (HitKey(e.GetCurrentPoint(this).Position) == key) Removed?.Invoke(key);
                break;
            case Mode.Pending:
                Selected = key;
                Clicked?.Invoke(key);
                break;
        }
    }
}
