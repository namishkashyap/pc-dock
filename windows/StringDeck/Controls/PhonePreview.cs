using System.Globalization;
using System.Text.Json.Nodes;
using Microsoft.UI;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using StringDeck.Services;
using Windows.Foundation;
using Windows.UI;

namespace StringDeck.Controls;

/// <summary>
/// A to-scale picture of the phone dock (Pixel-class 20:9 landscape, 914 × 411 dp), drawn from the same dock config
/// and live stats the phone receives. With <see cref="Editable"/> on it is the Home designer: drag tiles to move them,
/// drag a corner to resize, × to remove. Changes go to the phone at once.
/// </summary>
public sealed class PhonePreview : UserControl
{
    const double W = 914, H = 411, TabsH = 64, RailW = 92;
    static readonly Dictionary<string, List<double>> History = new();
    static int _historyStamp = -1;

    readonly Grid _screen = new() { Width = W, Height = H, CornerRadius = new CornerRadius(22) };
    readonly Grid _bg = new();
    readonly Grid _frame = new();
    readonly Border _boardHost = new();
    readonly DragBoard _board = new() { Editing = false, CanResize = true };
    readonly List<UIElement> _nav = new();
    readonly AgentLink _link = AgentLink.Instance;
    bool _deferred;

    /// <summary>Turns the preview into the Home designer.</summary>
    public bool Editable
    {
        get => _board.Editing;
        set { _board.Editing = value; _boardHost.IsHitTestVisible = value; Render(); }
    }

    public string? SelectedTile
    {
        get => _board.Selected;
        set => _board.Selected = value;
    }

    /// <summary>A tile was clicked (its id), or the selected one was removed (null).</summary>
    public event Action<string?>? TileSelected;

    public PhonePreview()
    {
        _frame.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        _frame.ColumnDefinitions.Add(new ColumnDefinition());
        _frame.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        _frame.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        _frame.RowDefinitions.Add(new RowDefinition());
        _boardHost.Child = _board;
        _boardHost.IsHitTestVisible = false;
        Grid.SetColumn(_boardHost, 1);
        Grid.SetRow(_boardHost, 1);
        _frame.Children.Add(_boardHost);
        _screen.Children.Add(_bg);
        _screen.Children.Add(_frame);

        _board.MinCols = Tiles.MinWidth;
        _board.Committed += items => Tiles.Save(_link, items.Select(i => (i.Key, i.W, i.H)));
        _board.Removed += key =>
        {
            Tiles.Save(_link, Tiles.Read(_link).Where(t => t.Id != key));
            if (_board.Selected == key) { _board.Selected = null; TileSelected?.Invoke(null); }
        };
        _board.Clicked += key => TileSelected?.Invoke(key);
        _board.PointerReleased += (_, _) => Flush();
        _board.PointerCaptureLost += (_, _) => Flush();

        var device = new Border
        {
            Child = _screen,
            Padding = new Thickness(12),
            CornerRadius = new CornerRadius(34),
            Background = new SolidColorBrush(Color.FromArgb(255, 18, 18, 18)),
            BorderBrush = new SolidColorBrush(Color.FromArgb(255, 58, 58, 58)),
            BorderThickness = new Thickness(2),
        };
        Content = new Viewbox { Stretch = Stretch.Uniform, Child = device };
        AutomationProperties.SetName(this, "Preview of the dock on your phone");
        Loaded += (_, _) =>
        {
            _link.DockChanged += Render;
            _link.StatsChanged += OnStats;
            AppCatalog.Changed += Render;
            AppCatalog.Ensure();
            Render();
        };
        Unloaded += (_, _) =>
        {
            _link.DockChanged -= Render;
            _link.StatsChanged -= OnStats;
            AppCatalog.Changed -= Render;
        };
    }

    void OnStats()
    {
        RecordHistory();
        Render();
    }

    void Flush()
    {
        if (!_deferred) return;
        DispatcherQueue.TryEnqueue(() => { if (!_board.Busy && _deferred) Render(); });
    }

    // ------------------------------------------------------------------ tokens

    Color Col(string key) => Parse(_link.Color(key, key == "accent2" ? _link.Color("accent", "#808080") : "#808080"));
    Brush B(string key) => new SolidColorBrush(Col(key));
    static Brush B(Color c, double alpha = 1) => new SolidColorBrush(Color.FromArgb((byte)(alpha * 255), c.R, c.G, c.B));
    double TextScale => Math.Clamp(_link.Num("theme", "fontScale", 1), 0.8, 1.4);
    double Radius => _link.Num("theme", "radius", 8);
    bool Compact => _link.Str("layout", "density") == "compact";
    bool Aurora => _link.Str("theme", "backgroundStyle") == "aurora";
    double Pad => Compact ? 16 : 24;
    double Gap => Compact ? 8 : 12;

    FontFamily Sans => _link.Str("theme", "font") == "plex"
        ? new FontFamily("ms-appx:///Assets/Fonts/IBMPlexSans-Regular.ttf#IBM Plex Sans")
        : new FontFamily("Segoe UI Variable Text");
    FontFamily Numbers => _link.Bool("theme", "monoNumbers")
        ? new FontFamily("ms-appx:///Assets/Fonts/IBMPlexMono-Medium.ttf#IBM Plex Mono")
        : new FontFamily("Segoe UI Variable Display");

    public static Color Parse(string hex)
    {
        if (hex.Length == 7 && hex[0] == '#' && uint.TryParse(hex.AsSpan(1), NumberStyles.HexNumber, null, out var v))
            return Color.FromArgb(255, (byte)(v >> 16), (byte)(v >> 8), (byte)v);
        return Colors.Gray;
    }

    static double Lum(Color c) => (0.2126 * c.R + 0.7152 * c.G + 0.0722 * c.B) / 255;

    static Color Mix(Color a, Color b, double t) => Color.FromArgb(255,
        (byte)(a.R + (b.R - a.R) * t), (byte)(a.G + (b.G - a.G) * t), (byte)(a.B + (b.B - a.B) * t));

    static string ClockFormat => CultureInfo.CurrentCulture.DateTimeFormat.ShortTimePattern.Contains('H') ? "H:mm" : "h:mm";

    Color Selected => Lum(Col("tile")) < 0.5 ? Mix(Col("tile"), Colors.White, 0.05) : Mix(Col("tile"), Colors.Black, 0.04);

    TextBlock Txt(string text, double size, string color, bool strong = false, FontFamily? family = null) => new()
    {
        Text = text,
        FontSize = size * TextScale,
        FontFamily = family ?? Sans,
        FontWeight = strong ? FontWeights.SemiBold : FontWeights.Normal,
        Foreground = B(color),
        TextTrimming = TextTrimming.CharacterEllipsis,
        TextWrapping = TextWrapping.NoWrap,
        IsTextScaleFactorEnabled = false,
        LineHeight = size * TextScale * 1.2,
        LineStackingStrategy = LineStackingStrategy.BlockLineHeight,
    };

    /// <summary>A tile: on the aurora background it is slightly see-through with a faint sheen along the top.</summary>
    FrameworkElement Card(UIElement child, double padding = 16)
    {
        var tile = Col("tile");
        var g = new Grid
        {
            Background = B(tile, Aurora ? 0.78 : 1),
            BorderBrush = B(Col("line"), Aurora ? 0.7 : 1),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(Radius),
        };
        if (Aurora)
            g.Children.Add(new Rectangle
            {
                Fill = new LinearGradientBrush
                {
                    StartPoint = new Point(0, 0), EndPoint = new Point(0, 1),
                    GradientStops =
                    {
                        new GradientStop { Color = Color.FromArgb(14, 255, 255, 255), Offset = 0 },
                        new GradientStop { Color = Color.FromArgb(0, 255, 255, 255), Offset = 0.5 },
                    },
                },
            });
        if (child is FrameworkElement fe) fe.Margin = new Thickness(padding);
        g.Children.Add(child);
        return g;
    }

    static FontIcon Icon(string glyph, double size, Brush color) => new()
    {
        Glyph = glyph,
        FontFamily = new FontFamily("Segoe Fluent Icons,Segoe MDL2 Assets"),
        FontSize = size,
        Foreground = color,
        IsTextScaleFactorEnabled = false,
    };

    // ------------------------------------------------------------------ render

    void Render()
    {
        if (_board.Busy) { _deferred = true; return; }
        _deferred = false;
        foreach (var e in _nav) _frame.Children.Remove(e);
        _nav.Clear();
        if (_link.Dock.Count == 0) { _board.SetItems(Array.Empty<BoardItem>()); return; }

        PaintBackground();

        var nav = _link.Str("layout", "navStyle", "rail");
        bool tabs = nav == "tabs";
        bool right = _link.Str("layout", "railSide") == "right";
        if (tabs)
        {
            var bar = TopTabs();
            Grid.SetColumnSpan(bar, 3);
            Add(bar);
            _boardHost.Padding = new Thickness(Pad, 8, Pad, Pad - 8);
        }
        else
        {
            var rail = Rail();
            Grid.SetColumn(rail, right ? 2 : 0);
            Grid.SetRowSpan(rail, 2);
            Add(rail);
            _boardHost.Padding = new Thickness(Pad);
        }

        int cols = Tiles.Cols(_link), rows = Tiles.Rows(_link);
        double boardW = W - (tabs ? 0 : RailW) - 2 * Pad;
        double boardH = H - (tabs ? TabsH + 8 + Pad - 8 : 2 * Pad);
        _board.Cols = cols;
        _board.Rows = rows;
        _board.Gap = Gap;
        _board.Radius = Radius;
        _board.Accent = B("accent");
        _board.ChipFill = B("surface");
        _board.ChipLine = B("line");
        _board.ChipText = B("text");
        double cellW = (boardW - Gap * (cols - 1)) / cols, cellH = (boardH - Gap * (rows - 1)) / rows;

        var s = _link.Stats;
        var items = new List<BoardItem>();
        foreach (var (id, w, h) in Tiles.Read(_link))
        {
            double pw = w * cellW + (w - 1) * Gap, ph = h * cellH + (h - 1) * Gap;
            var content = Tile(id, w, h, pw, ph, s);
            if (content != null) items.Add(new BoardItem(id, w, h, content));
        }
        _board.SetItems(items);
    }

    void Add(UIElement e)
    {
        _nav.Add(e);
        _frame.Children.Add(e);
    }

    void PaintBackground()
    {
        _bg.Children.Clear();
        var bg = Col("background");
        var style = _link.Str("theme", "backgroundStyle");
        _screen.Background = style == "gradient"
            ? new LinearGradientBrush
            {
                StartPoint = new Point(0, 0), EndPoint = new Point(0, 1),
                GradientStops = { new GradientStop { Color = bg, Offset = 0 }, new GradientStop { Color = Parse(_link.Str("theme", "gradientTo", "#000000")), Offset = 1 } },
            }
            : new SolidColorBrush(bg);
        if (style != "aurora") return;
        // Three soft glows, as on the phone: accent top left, the second accent bottom right, a blend in the middle.
        var a = Col("accent"); var a2 = Col("accent2");
        void Glow(Color c, double alpha, double cx, double cy, double rx, double ry) => _bg.Children.Add(new Rectangle
        {
            Fill = new RadialGradientBrush
            {
                Center = new Point(cx, cy), GradientOrigin = new Point(cx, cy), RadiusX = rx, RadiusY = ry,
                GradientStops =
                {
                    new GradientStop { Color = Color.FromArgb((byte)(alpha * 255), c.R, c.G, c.B), Offset = 0 },
                    new GradientStop { Color = Color.FromArgb(0, c.R, c.G, c.B), Offset = 1 },
                },
            },
        });
        Glow(a, 0.30, 0.0, 0.0, 0.75, 1.3);
        Glow(a2, 0.20, 1.0, 1.0, 0.7, 1.2);
        Glow(Mix(a, a2, 0.5), 0.07, 0.5, 0.55, 0.5, 0.8);
    }

    FrameworkElement TopTabs()
    {
        var row = new Grid { Height = TabsH, Padding = new Thickness(16, 8, 24, 0) };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition());
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var tabs = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Center };
        // As on the phone: Home and Focus, then a More button whose menu holds Screen, Apps, Controls, Clipboard,
        // Processes and PCs.
        foreach (var label in new[] { "Home", "Focus" })
        {
            bool sel = label == "Home";
            tabs.Children.Add(new Border
            {
                Child = Txt(label, 15, sel ? "onAccent" : "textMuted", sel),
                Padding = new Thickness(14, 10, 14, 10),
                CornerRadius = new CornerRadius(14),
                Background = sel ? B("accent") : null,
            });
        }
        var more = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        more.Children.Add(Icon("\uF0E2", 15, B("textMuted")));
        more.Children.Add(Txt("More", 15, "textMuted"));
        more.Children.Add(Icon("\uE70D", 11, B("textMuted")));
        tabs.Children.Add(new Border
        {
            Child = more,
            Margin = new Thickness(6, 0, 0, 0),
            Padding = new Thickness(14, 9, 14, 9),
            CornerRadius = new CornerRadius(14),
            BorderThickness = new Thickness(1),
            BorderBrush = B("line"),
        });
        row.Children.Add(tabs);

        var status = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        bool live = _link.State == LinkState.Live;
        // The PC's name and ping live in the phone's More menu now; the bar keeps a status dot.
        status.Children.Add(new Ellipse { Width = 9, Height = 9, Fill = B(live ? "accent2" : "warm"), VerticalAlignment = VerticalAlignment.Center });
        if (_link.Bool("layout", "showClock", true))
        {
            var clock = Txt(DateTime.Now.ToString(ClockFormat, CultureInfo.InvariantCulture), 26, "text", true, Numbers);
            clock.Margin = new Thickness(14, 0, 0, 0);
            status.Children.Add(clock);
        }
        Grid.SetColumn(status, 2);
        row.Children.Add(status);
        return row;
    }

    string PcName => _link.Welcome?["name"]?.ToString() ?? Environment.MachineName;

    FrameworkElement Rail()
    {
        var stack = new StackPanel { Padding = new Thickness(6, 12, 6, 12), Spacing = 2 };
        if (_link.Bool("layout", "showClock", true))
        {
            var now = DateTime.Now;
            var clock = Txt(now.ToString(ClockFormat, CultureInfo.InvariantCulture), 20, "text", true, Numbers);
            clock.HorizontalAlignment = HorizontalAlignment.Center;
            var date = Txt(now.ToString("ddd d"), 12, "textMuted");
            date.HorizontalAlignment = HorizontalAlignment.Center;
            stack.Children.Add(clock);
            stack.Children.Add(date);
            stack.Children.Add(new Border { Height = 10 });
        }
        var pages = _link.List("layout", "pages");
        stack.Children.Add(RailItem("\uE80F", "Home", true));
        stack.Children.Add(RailItem("\uE7F4", "Screen", false));
        if (pages.Contains("apps")) stack.Children.Add(RailItem("\uF0E2", "Apps", false));
        if (pages.Contains("controls")) stack.Children.Add(RailItem("\uE9E9", "Controls", false));
        stack.Children.Add(RailItem("\uE916", "Focus", false));
        if (pages.Contains("clipboard")) stack.Children.Add(RailItem("\uE77F", "Clipboard", false));

        var grid = new Grid { Width = RailW, Background = Aurora ? B(Col("surface"), 0.6) : B("surface") };
        grid.RowDefinitions.Add(new RowDefinition());
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        grid.Children.Add(stack);
        var pc = RailItem("\uE712", "More", false);
        pc.Margin = new Thickness(6, 0, 6, 12);
        Grid.SetRow(pc, 1);
        grid.Children.Add(pc);
        return grid;
    }

    FrameworkElement RailItem(string glyph, string label, bool selected)
    {
        var col = new StackPanel { HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Spacing = 4 };
        col.Children.Add(Icon(glyph, 20, B(selected ? "text" : "textMuted")));
        var t = Txt(label, 12, selected ? "text" : "textMuted");
        t.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(t);
        var g = new Grid { MinHeight = 56, CornerRadius = new CornerRadius(Math.Min(Radius, 8)) };
        if (selected)
        {
            g.Background = new SolidColorBrush(Selected);
            g.Children.Add(new Rectangle
            {
                Width = 3, Height = 18, RadiusX = 1.5, RadiusY = 1.5, Fill = B("accent"),
                HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Center,
            });
        }
        g.Children.Add(col);
        return g;
    }

    // ------------------------------------------------------------------ tiles

    FrameworkElement? Tile(string id, int w, int h, double pw, double ph, JsonObject? s) => id switch
    {
        "hero" => Hero(s, w, h),
        "pc" => PcTile(),
        "clock" => ClockTile(h),
        "apps" => AppsTile(w, h, pw, ph),
        "actions" => ActionsTile(w, h, s),
        "media" => MediaTile(h),
        "assistant" => AssistantTile(h),
        "stats" => StatsTile(s),
        "sound" => SoundTile(s, h),
        "meeting" => MeetingTile(h),
        _ => Readout(id, s, w, h),
    };

    /// <summary>Stand-in for the phone's Now Playing tile (the phone fills it with what this PC is playing).</summary>
    FrameworkElement MediaTile(int h)
    {
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12, VerticalAlignment = VerticalAlignment.Center };
        row.Children.Add(new Border
        {
            Width = h >= 2 ? 72 : 40, Height = h >= 2 ? 72 : 40, CornerRadius = new CornerRadius(10),
            Background = B(Col("accent"), 0.18), Child = Icon("\uE8D6", h >= 2 ? 28 : 18, B("accent")),
        });
        var col = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Spacing = 2 };
        col.Children.Add(Txt("Now playing", h >= 2 ? 18 : 14, "text", true));
        col.Children.Add(Txt("Song · Artist, from any app", 13, "textMuted"));
        row.Children.Add(col);
        return Card(row, 16);
    }

    /// <summary>Stand-in for the phone's assistant tile: the string orb and "Ask your PC anything".</summary>
    FrameworkElement AssistantTile(int h)
    {
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 14, VerticalAlignment = VerticalAlignment.Center };
        int d = h >= 2 ? 72 : 40;
        var orb = new Grid { Width = d, Height = d };
        for (int i = 0; i < 4; i++)  // a few thin rings, tilted, for the strings
            orb.Children.Add(new Microsoft.UI.Xaml.Shapes.Ellipse
            {
                Width = d * (0.78 + 0.06 * i), Height = d * (0.92 - 0.08 * i), StrokeThickness = 1.2,
                Stroke = B(Col(i % 2 == 0 ? "accent" : "accent2"), 0.85),
                RenderTransformOrigin = new Windows.Foundation.Point(0.5, 0.5),
                RenderTransform = new RotateTransform { Angle = i * 45 },
                HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            });
        row.Children.Add(orb);
        var col = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Spacing = 2 };
        col.Children.Add(Txt(h >= 2 ? "Ask your PC anything" : "Ask your PC", h >= 2 ? 18 : 14, "text", true));
        col.Children.Add(Txt("Tap the orb and speak", 13, "textMuted"));
        row.Children.Add(col);
        return Card(row, 16);
    }

    /// <summary>The slim strip: each reading's name and number over a thin bar.</summary>
    FrameworkElement StatsTile(JsonObject? s)
    {
        string P(double v) => double.IsNaN(v) ? "—" : $"{Math.Round(v)}%";
        double used = N(s, "mem", "used"), total = N(s, "mem", "total"), du = N(s, "disk", "used"), dt = N(s, "disk", "total");
        var (gt, gu) = Temp(N(s, "gpu", "temp"));
        var (dv, dunit) = Rate(N(s, "net", "down"));
        var items = new (string Name, string Value, double Bar)[]
        {
            ("CPU", P(N(s, "cpu", "load")), N(s, "cpu", "load") / 100),
            ("GPU", gt + gu, N(s, "gpu", "load") / 100),
            ("Memory", double.IsNaN(used) ? "—" : $"{Gb(used)} GB", used / total),
            ("Disk", double.IsNaN(du) ? "—" : $"{Gb(du)} GB", du / dt),
            ("Network", $"{dv} {dunit}", double.NaN),
            ("Battery", P(N(s, "battery", "percent")), N(s, "battery", "percent") / 100),
        };
        var g = new Grid { ColumnSpacing = 20, VerticalAlignment = VerticalAlignment.Center };
        for (int i = 0; i < items.Length; i++)
        {
            g.ColumnDefinitions.Add(new ColumnDefinition());
            var col = new StackPanel { Spacing = 5, VerticalAlignment = VerticalAlignment.Center };
            var top = new Grid();
            top.Children.Add(Txt(items[i].Name, 12, "textMuted"));
            var v = Txt(items[i].Value, 15, "text", true, Numbers);
            v.HorizontalAlignment = HorizontalAlignment.Right;
            top.Children.Add(v);
            col.Children.Add(top);
            if (!double.IsNaN(items[i].Bar)) col.Children.Add(Meter(items[i].Bar, null));
            Grid.SetColumn(col, i);
            g.Children.Add(col);
        }
        return Card(g, 14);
    }

    /// <summary>The phone's sliders, drawn with this PC's volume and brightness.</summary>
    FrameworkElement SoundTile(JsonObject? s, int h)
    {
        var col = new StackPanel { Spacing = 16, VerticalAlignment = VerticalAlignment.Center };
        if (h >= 2) col.Children.Add(Txt("PC  ·  Phone", 14, "text", true));
        FrameworkElement Line(string glyph, double percent)
        {
            var g = new Grid { ColumnSpacing = 12 };
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            g.ColumnDefinitions.Add(new ColumnDefinition());
            var icon = Icon(glyph, 20, B("text"));
            icon.VerticalAlignment = VerticalAlignment.Center;
            g.Children.Add(icon);
            var bar = Meter(percent / 100, null);
            bar.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(bar, 1);
            g.Children.Add(bar);
            return g;
        }
        col.Children.Add(Line(Muted(s) ? "\uE74F" : "\uE767", N(s, "audio", "volume")));
        if (h >= 2) col.Children.Add(Line("\uE706", AgentLink.StatNum(s?["brightness"])));
        return Card(col, 14);
    }

    /// <summary>Stand-in for the phone's call tile: its buttons work while a call is on.</summary>
    FrameworkElement MeetingTile(int h)
    {
        var col = new StackPanel { Spacing = 12, VerticalAlignment = VerticalAlignment.Center };
        col.Children.Add(Txt("Meeting", 14, "text", true));
        if (h >= 2)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
            foreach (var (glyph, color) in new[] { ("\uE720", "text"), ("\uE714", "text"), ("\uE778", "hot") })
                row.Children.Add(new Border
                {
                    Width = 64, Height = 52, CornerRadius = new CornerRadius(12), Background = B("surface"),
                    BorderBrush = B("line"), BorderThickness = new Thickness(1), Child = Icon(glyph, 22, B(color)),
                });
            col.Children.Add(row);
        }
        return Card(col, 14);
    }

    static bool Muted(JsonObject? s) => s?["audio"]?["muted"] is JsonValue v && v.TryGetValue<bool>(out var m) && m;

    (string color, string word) TempState(double t)
    {
        if (double.IsNaN(t)) return ("textFaint", "");
        if (t >= _link.Num("behavior", "hotAt", 85)) return ("hot", "Hot");
        if (t >= _link.Num("behavior", "warmAt", 70)) return ("warm", "Warm");
        return ("text", "Normal");
    }

    (string v, string u) Temp(double c) => double.IsNaN(c) ? ("—", "")
        : _link.Str("behavior", "tempUnit") == "F" ? (Math.Round(c * 9 / 5 + 32).ToString(CultureInfo.InvariantCulture), "°F")
        : (Math.Round(c).ToString(CultureInfo.InvariantCulture), "°C");

    static double N(JsonObject? s, string a, string b) => AgentLink.StatNum(s?[a]?[b]);

    FrameworkElement Value(string value, string unit, double size, string color)
    {
        var big = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4 };
        big.Children.Add(Txt(value, size, color, true, Numbers));
        if (unit.Length > 0)
        {
            var u = Txt(unit, Math.Max(13, size * 0.36), "textMuted", false, Numbers);
            u.VerticalAlignment = VerticalAlignment.Bottom;
            u.Margin = new Thickness(2, 0, 0, size * 0.14);
            big.Children.Add(u);
        }
        return big;
    }

    FrameworkElement Hero(JsonObject? s, int w, int h)
    {
        var hero = _link.Str("layout", "hero", "cpu_temp");
        if (hero == "cpu_temp" && s != null && double.IsNaN(N(s, "cpu", "temp"))) hero = "cpu_load";
        var welcome = _link.Welcome;
        string cpuName = (welcome?["cpu"]?.ToString() ?? "CPU").Replace("(R)", "").Replace("(TM)", "");
        string gpuName = s?["gpu"]?["name"]?.ToString() ?? welcome?["gpu"]?.ToString() ?? "Graphics";
        if (hero == "clock") return ClockTile(h);

        string title, subtitle, value, unit, color = "text", key;
        bool fixedRange = true;
        (string label, string value)? second = null;
        switch (hero)
        {
            case "cpu_temp":
                {
                    var t = N(s, "cpu", "temp");
                    (color, _) = TempState(t);
                    (value, unit) = Temp(t);
                    title = "CPU temperature"; subtitle = cpuName; key = "cpu_temp"; fixedRange = false;
                    second = ("Load", $"{Math.Round(N(s, "cpu", "load"))}%");
                    break;
                }
            case "gpu_temp":
                {
                    var t = N(s, "gpu", "temp");
                    (color, _) = TempState(t);
                    (value, unit) = Temp(t);
                    title = "GPU temperature"; subtitle = gpuName; key = "gpu_temp"; fixedRange = false;
                    var load = N(s, "gpu", "load");
                    second = ("Load", double.IsNaN(load) ? "—" : $"{Math.Round(load)}%");
                    break;
                }
            case "gpu_load":
                {
                    var load = N(s, "gpu", "load");
                    value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture);
                    unit = "%"; title = "GPU load"; subtitle = gpuName; key = "gpu_load";
                    var (tv, tu) = Temp(N(s, "gpu", "temp"));
                    second = ("Temperature", tv + tu);
                    break;
                }
            case "memory":
                {
                    var used = N(s, "mem", "used"); var total = N(s, "mem", "total");
                    value = double.IsNaN(used) ? "—" : Gb(used); unit = "GB";
                    title = "Memory"; subtitle = double.IsNaN(total) ? "" : $"{Gb(total)} GB installed"; key = "memory";
                    if (total > 0) second = ("In use", $"{Math.Round(100 * used / total)}%");
                    break;
                }
            default:
                {
                    var load = N(s, "cpu", "load");
                    value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture);
                    unit = "%"; title = "CPU load"; subtitle = cpuName; key = "cpu_load";
                    var t = N(s, "cpu", "temp");
                    if (!double.IsNaN(t)) { var (tv, tu) = Temp(t); second = ("Temperature", tv + tu); }
                    break;
                }
        }
        var up = AgentLink.StatNum(s?["uptime"]);
        if (second == null && !double.IsNaN(up)) second = ("Up", Uptime(up));
        if (w >= 2 && !double.IsNaN(up) && second?.label != "Up" && hero is "cpu_load" or "gpu_load") second = ("Up", Uptime(up));

        var g = new Grid();
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition());
        g.Children.Add(Txt(title, 18, "text", true));
        var sub = Txt(subtitle, 13, "textMuted");
        Grid.SetRow(sub, 1);
        g.Children.Add(sub);

        double size = h >= 2 ? 64 : 40;
        var big = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, h >= 2 ? 10 : 4, 0, 0) };
        big.Children.Add(Value(value, unit, size, color));
        if (second is var (label, val) && w >= 2)
        {
            big.Children.Add(new Rectangle { Width = 1, Fill = B("line"), Margin = new Thickness(20, 8, 20, 8) });
            var col = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
            col.Children.Add(Txt(val, size * 0.55, "text", true, Numbers));
            col.Children.Add(Txt(label, 13, "textMuted"));
            big.Children.Add(col);
        }
        Grid.SetRow(big, 2);
        g.Children.Add(big);

        if (h >= 2 && _link.Bool("layout", "heroGraph", true))
        {
            var stack = new Grid { Margin = new Thickness(0, 8, 0, 0) };
            stack.RowDefinitions.Add(new RowDefinition());
            stack.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            stack.Children.Add(Graph(History.GetValueOrDefault(key) ?? new(), color is "warm" or "hot" ? color : null, fixedRange ? (0, 100) : null));
            var times = new Grid();
            times.Children.Add(Txt("90 s ago", 12, "textFaint"));
            var nowT = Txt("Now", 12, "textFaint");
            nowT.HorizontalAlignment = HorizontalAlignment.Right;
            times.Children.Add(nowT);
            Grid.SetRow(times, 1);
            stack.Children.Add(times);
            Grid.SetRow(stack, 3);
            g.Children.Add(stack);
        }
        else if (fixedRange)
        {
            var m = Meter(double.TryParse(value, NumberStyles.Float, CultureInfo.InvariantCulture, out var v) ? v / 100 : double.NaN, null);
            m.VerticalAlignment = VerticalAlignment.Bottom;
            Grid.SetRow(m, 3);
            g.Children.Add(m);
        }
        return Card(g, 20);
    }

    FrameworkElement ClockTile(int h)
    {
        var now = DateTime.Now;
        var col = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        col.Children.Add(Txt(now.ToString(ClockFormat, CultureInfo.InvariantCulture), h >= 2 ? 84 : 40, "text", true, Numbers));
        col.Children.Add(Txt(now.ToString("dddd d MMMM"), h >= 2 ? 18 : 13, "textMuted"));
        return Card(col, 18);
    }

    FrameworkElement PcTile()
    {
        var a2 = Col("accent2");
        var col = new StackPanel { Spacing = 10 };
        col.Children.Add(Txt(PcName, 16, "text", true));
        bool live = _link.State == LinkState.Live;
        col.Children.Add(new Border
        {
            Child = Txt(live ? "Connected" : "Offline", 13, live ? "accent2" : "warm"),
            Background = B(live ? a2 : Col("warm"), 0.14),
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(10, 3, 10, 4),
            HorizontalAlignment = HorizontalAlignment.Left,
        });
        var net = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        net.Children.Add(Icon("\uE701", 16, B("textMuted")));
        net.Children.Add(Txt("Wi-Fi", 13, "textMuted"));
        col.Children.Add(net);
        return Card(col, 16);
    }

    FrameworkElement AppsTile(int w, int h, double pw, double ph)
    {
        int perRow = Math.Max(1, (int)((pw + Gap) / (96 + Gap)));
        int count = perRow * h;
        var apps = AppCatalog.Apps.Where(a => a["page"] == null).Take(count - 1).ToList();
        var grid = new Grid { ColumnSpacing = Gap, RowSpacing = Gap };
        for (int c = 0; c < perRow; c++) grid.ColumnDefinitions.Add(new ColumnDefinition());
        for (int r = 0; r < h; r++) grid.RowDefinitions.Add(new RowDefinition());
        int i = 0;
        foreach (var a in apps)
        {
            FrameworkElement icon = AppCatalog.Icon(AppCatalog.KeyOf(a)) is { } bmp
                ? new Image { Source = bmp, Width = 34, Height = 34 }
                : Icon(a["steps"] != null ? "\uE945" : a["action"] != null ? "\uE765" : a["run"]?.ToString()?.Contains("://") == true ? "\uE774" : "\uE8A5", 28, B("text"));
            Place(grid, Key(icon, a["name"]?.ToString() ?? ""), i++, perRow);
        }
        Place(grid, Key(Icon("\uF0E2", 28, B("text")), "All apps"), i, perRow);
        return grid;
    }

    static void Place(Grid g, FrameworkElement e, int i, int perRow)
    {
        Grid.SetColumn(e, i % perRow);
        Grid.SetRow(e, i / perRow);
        g.Children.Add(e);
    }

    FrameworkElement Key(FrameworkElement icon, string label)
    {
        var col = new StackPanel { Spacing = 10, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center };
        icon.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(icon);
        var t = Txt(label, 14, "text");
        t.HorizontalAlignment = HorizontalAlignment.Center;
        t.MaxWidth = 130;
        col.Children.Add(t);
        return Card(col, 8);
    }

    FrameworkElement ActionsTile(int w, int h, JsonObject? s)
    {
        var quick = _link.List("layout", "quickActions");
        if (quick.Count == 0) quick = new() { "lock", "toggle_mute", "play_pause", "screen_off", "sleep" };
        int perRow = Math.Max(1, (int)Math.Ceiling(quick.Count / (double)h));
        var grid = new Grid { ColumnSpacing = Gap, RowSpacing = Gap };
        for (int c = 0; c < perRow; c++) grid.ColumnDefinitions.Add(new ColumnDefinition());
        for (int r = 0; r < h; r++) grid.RowDefinitions.Add(new RowDefinition());
        int i = 0;
        foreach (var id in quick.Take(perRow * h))
        {
            var (glyph, label) = QuickAction(id, s);
            bool toggled = id == "toggle_mute" && Muted(s);
            var key = Key(Icon(glyph, 24, B(toggled ? "onAccent" : "text")), label);
            if (toggled && key is Grid kg) kg.Background = B("accent");
            Place(grid, key, i++, perRow);
        }
        return grid;
    }

    static (string glyph, string label) QuickAction(string id, JsonObject? s) => id switch
    {
        "lock" => ("\uE72E", "Lock"),
        "toggle_mute" => Muted(s) ? ("\uE74F", "Unmute") : ("\uE767", "Mute"),
        "play_pause" => ("\uE768", "Play / pause"),
        "prev" => ("\uE892", "Previous"),
        "next" => ("\uE893", "Next"),
        "vol_down" => ("\uE993", "Volume down"),
        "vol_up" => ("\uE995", "Volume up"),
        "screen_off" => ("\uE7F4", "Screen off"),
        "sleep" => ("\uE708", "Sleep"),
        "screenshot" => ("\uE722", "Screenshot"),
        _ => ("\uE7C3", id),
    };

    // ------------------------------------------------------------------ readouts

    FrameworkElement? Readout(string id, JsonObject? s, int w, int h)
    {
        string label, value, unit = "", detail = "", color = "text";
        string? bar = null, history = null;
        (double, double)? range = (0, 100);
        double fraction = double.NaN;
        switch (id)
        {
            case "cpu":
                {
                    var load = N(s, "cpu", "load");
                    label = "CPU"; value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture); unit = "%";
                    var t = N(s, "cpu", "temp");
                    var clock = N(s, "cpu", "clock");
                    detail = !double.IsNaN(t) ? string.Concat(Temp(t).v, Temp(t).u) : double.IsNaN(clock) ? "load" : $"{clock / 1000:0.0} GHz";
                    fraction = load / 100; history = "cpu_load";
                    break;
                }
            case "gpu":
                {
                    if (s != null && s["gpu"] == null) return Card(Txt("No GPU readings", 13, "textMuted"));
                    var t = N(s, "gpu", "temp");
                    var (c, word) = TempState(t);
                    (value, unit) = Temp(t);
                    label = "GPU"; color = c == "text" ? "text" : c; bar = c is "warm" or "hot" ? c : null;
                    var load = N(s, "gpu", "load");
                    detail = string.Join(" · ", new[] { word is "Warm" or "Hot" ? word : "", double.IsNaN(load) ? "" : $"{Math.Round(load)}% load" }.Where(x => x.Length > 0));
                    fraction = load / 100; history = "gpu_temp"; range = null;
                    break;
                }
            case "memory":
                {
                    var used = N(s, "mem", "used"); var total = N(s, "mem", "total");
                    label = "Memory"; value = double.IsNaN(used) ? "—" : Gb(used); unit = "GB";
                    detail = double.IsNaN(total) ? "" : $"of {Gb(total)} GB"; fraction = used / total; history = "memory";
                    break;
                }
            case "disk":
                {
                    var used = N(s, "disk", "used"); var total = N(s, "disk", "total");
                    label = $"Disk {s?["disk"]?["name"]}"; value = double.IsNaN(used) ? "—" : Gb(used); unit = "GB";
                    detail = double.IsNaN(total) ? "" : $"of {Gb(total)} GB"; fraction = used / total;
                    if (fraction > 0.9) bar = "warm";
                    break;
                }
            case "network":
                return Network(s, w, h);
            case "battery":
                {
                    if (s != null && s["battery"] == null) return Card(Txt("No battery", 13, "textMuted"));
                    var p = N(s, "battery", "percent");
                    var plugged = s?["battery"]?["plugged"] is JsonValue pv && pv.TryGetValue<bool>(out var pb) && pb;
                    label = "Battery"; value = double.IsNaN(p) ? "—" : Math.Round(p).ToString(CultureInfo.InvariantCulture); unit = "%";
                    detail = plugged ? "Plugged in" : "On battery"; fraction = p / 100;
                    if (!plugged && p <= 20) bar = "warm";
                    break;
                }
            case "volume":
                {
                    var v = N(s, "audio", "volume");
                    bool muted = Muted(s);
                    label = "Volume"; value = muted ? "Muted" : double.IsNaN(v) ? "—" : Math.Round(v).ToString(CultureInfo.InvariantCulture);
                    unit = muted ? "" : "%"; detail = muted ? "Tap to unmute" : "Tap to mute"; fraction = v / 100;
                    if (muted) { bar = "textFaint"; color = "textMuted"; }
                    break;
                }
            case "uptime":
                label = "Up time"; value = Uptime(AgentLink.StatNum(s?["uptime"])); detail = "Since last restart";
                break;
            default:
                return null;
        }

        var g = new Grid();
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition());
        g.Children.Add(Txt(label, 14, "text", true));
        var v1 = Value(value, unit, h >= 2 ? 44 : 28, color);
        v1.Margin = new Thickness(0, 2, 0, 0);
        Grid.SetRow(v1, 1);
        g.Children.Add(v1);
        if (detail.Length > 0)
        {
            var d = Txt(detail, 12, "textMuted");
            Grid.SetRow(d, 2);
            g.Children.Add(d);
        }
        FrameworkElement? foot = null;
        if ((w >= 2 || h >= 2) && history != null && History.ContainsKey(history))
            foot = Graph(History[history], bar, range);
        else if (!double.IsNaN(fraction))
        {
            foot = Meter(fraction, bar);
            foot.VerticalAlignment = VerticalAlignment.Bottom;
        }
        if (foot != null)
        {
            foot.Margin = new Thickness(0, 6, 0, 0);
            Grid.SetRow(foot, 3);
            g.Children.Add(foot);
        }
        return Card(g, 14);
    }

    FrameworkElement Network(JsonObject? s, int w, int h)
    {
        var (dv, du) = Rate(N(s, "net", "down"));
        var (uv, uu) = Rate(N(s, "net", "up"));
        var g = new Grid();
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition());
        g.Children.Add(Txt("Network", 15, "text", true));
        var rows = new StackPanel { Spacing = 2, Margin = new Thickness(0, 6, 0, 0) };
        FrameworkElement Line(string glyph, string color, string v, string u)
        {
            var r = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
            var ic = Icon(glyph, 18, B(color));
            ic.VerticalAlignment = VerticalAlignment.Center;
            r.Children.Add(ic);
            r.Children.Add(Value(v, u, h >= 2 ? 32 : 24, "text"));
            return r;
        }
        rows.Children.Add(Line("\uE74B", "accent", dv, du));
        rows.Children.Add(Line("\uE74A", "accent2", uv, uu));
        Grid.SetRow(rows, 1);
        g.Children.Add(rows);
        if ((w >= 2 || h >= 2) && History.TryGetValue("net_down", out var hist))
        {
            var graph = Graph(hist, null, null, fromZero: true);
            graph.Margin = new Thickness(0, 8, 0, 0);
            Grid.SetRow(graph, 2);
            g.Children.Add(graph);
        }
        return Card(g, 16);
    }

    // ------------------------------------------------------------------ graphs

    LinearGradientBrush Sweep(string? tint, double alpha = 1)
    {
        Color a = tint != null ? Col(tint) : Col("accent"), b = tint != null ? Col(tint) : Col("accent2");
        return new LinearGradientBrush
        {
            StartPoint = new Point(0, 0.5), EndPoint = new Point(1, 0.5),
            GradientStops =
            {
                new GradientStop { Color = Color.FromArgb((byte)(alpha * 255), a.R, a.G, a.B), Offset = 0 },
                new GradientStop { Color = Color.FromArgb((byte)(alpha * 255), b.R, b.G, b.B), Offset = 1 },
            },
        };
    }

    /// <summary>A thick bar filling from the accent to the second accent, with a soft glow under the fill.</summary>
    FrameworkElement Meter(double fraction, string? tint)
    {
        double f = double.IsNaN(fraction) ? 0 : Math.Clamp(fraction, 0, 1);
        var track = new Grid { Height = 8, CornerRadius = new CornerRadius(4), Background = B(Col("line"), 0.8) };
        track.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Math.Max(f, 0.0001), GridUnitType.Star) });
        track.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Math.Max(1 - f, 0.0001), GridUnitType.Star) });
        track.Children.Add(new Border { Background = Sweep(tint), CornerRadius = new CornerRadius(4) });
        var host = new Grid();
        var glow = new Grid { Height = 14, Margin = new Thickness(0, -3, 0, -3) };
        glow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Math.Max(f, 0.0001), GridUnitType.Star) });
        glow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Math.Max(1 - f, 0.0001), GridUnitType.Star) });
        glow.Children.Add(new Border { Background = Sweep(tint, 0.18), CornerRadius = new CornerRadius(7) });
        host.Children.Add(glow);
        host.Children.Add(track);
        return host;
    }

    /// <summary>
    /// The last 90 seconds: dotted guides, a gradient area, a gradient line with two glow passes,
    /// and a dashed drop line to a haloed dot at "now".
    /// </summary>
    FrameworkElement Graph(List<double> values, string? tint, (double lo, double hi)? range, bool fromZero = false)
    {
        var host = new Grid { MinHeight = 40 };
        var canvas = new Canvas();
        host.Children.Add(canvas);
        var data = values.ToArray();
        Color c1 = tint != null ? Col(tint) : Col("accent"), c2 = tint != null ? Col(tint) : Col("accent2");
        var guides = new List<Line>();
        for (int i = 1; i <= 3; i++)
        {
            var l = new Line { Stroke = B(Col("line"), 0.9), StrokeThickness = 1, StrokeDashArray = new DoubleCollection { 1, 4 } };
            guides.Add(l);
            canvas.Children.Add(l);
        }
        var baseLine = new Line { Stroke = B("line"), StrokeThickness = 1 };
        canvas.Children.Add(baseLine);
        var area = new Polygon
        {
            Fill = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0), EndPoint = new Point(0, 1),
                GradientStops =
                {
                    new GradientStop { Color = Color.FromArgb(80, c1.R, c1.G, c1.B), Offset = 0 },
                    new GradientStop { Color = Color.FromArgb(0, c2.R, c2.G, c2.B), Offset = 1 },
                },
            },
        };
        var glowWide = new Polyline { Stroke = Sweep(tint, 0.16), StrokeThickness = 10, StrokeLineJoin = PenLineJoin.Round, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
        var glow = new Polyline { Stroke = Sweep(tint, 0.30), StrokeThickness = 5, StrokeLineJoin = PenLineJoin.Round, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
        var line = new Polyline { Stroke = Sweep(tint), StrokeThickness = 2.2, StrokeLineJoin = PenLineJoin.Round, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
        var drop = new Line { Stroke = B(c2, 0.5), StrokeThickness = 1, StrokeDashArray = new DoubleCollection { 2, 3 } };
        var halo = new Ellipse { Width = 18, Height = 18, Fill = B(c2, 0.25) };
        var dot = new Ellipse { Width = 8, Height = 8, Fill = B(c2), Stroke = new SolidColorBrush(Colors.White), StrokeThickness = 1.5 };
        foreach (var e in new UIElement[] { area, glowWide, glow, line, drop, halo, dot }) canvas.Children.Add(e);

        void Layout(double w, double h)
        {
            if (w <= 0 || h <= 0) return;
            for (int i = 0; i < 3; i++)
            {
                double y = Math.Round(h * (i + 1) / 4) + 0.5;
                guides[i].X1 = 0; guides[i].X2 = w; guides[i].Y1 = guides[i].Y2 = y;
            }
            baseLine.X1 = 0; baseLine.X2 = w; baseLine.Y1 = baseLine.Y2 = h - 0.5;
            if (data.Length < 2)
            {
                foreach (var e in new UIElement[] { area, glowWide, glow, line, drop, halo, dot }) e.Visibility = Visibility.Collapsed;
                return;
            }
            double lo, hi;
            if (range is var (rl, rh)) { lo = rl; hi = rh; }
            else if (fromZero) { lo = 0; hi = Math.Max(data.Max() * 1.2, 1); }
            else
            {
                var mid = (data.Min() + data.Max()) / 2;
                var span = Math.Max(data.Max() - data.Min() + 4, 10);
                lo = mid - span / 2; hi = mid + span / 2;
            }
            line.Points.Clear(); glow.Points.Clear(); glowWide.Points.Clear(); area.Points.Clear();
            double step = (w - 9) / 89, pad = 9;
            double X(int i) => w - 9 - (data.Length - 1 - i) * step;
            double Y(double v) => pad + (h - 2 * pad) * (1 - Math.Clamp((v - lo) / (hi - lo), 0, 1));
            for (int i = 0; i < data.Length; i++)
            {
                var p = new Point(X(i), Y(data[i]));
                line.Points.Add(p); glow.Points.Add(p); glowWide.Points.Add(p); area.Points.Add(p);
            }
            area.Points.Add(new Point(X(data.Length - 1), h));
            area.Points.Add(new Point(X(0), h));
            double tx = X(data.Length - 1), ty = Y(data[^1]);
            drop.X1 = drop.X2 = tx; drop.Y1 = ty; drop.Y2 = h;
            Canvas.SetLeft(halo, tx - 9); Canvas.SetTop(halo, ty - 9);
            Canvas.SetLeft(dot, tx - 4); Canvas.SetTop(dot, ty - 4);
        }
        host.SizeChanged += (_, e) => Layout(e.NewSize.Width, e.NewSize.Height);
        return host;
    }

    // ------------------------------------------------------------------ helpers

    void RecordHistory()
    {
        var s = _link.Stats;
        if (s == null) return;
        var stamp = Environment.TickCount / 500; // all previews share one history; record once per tick
        if (stamp == _historyStamp) return;
        _historyStamp = stamp;
        void Add(string k, double v)
        {
            if (double.IsNaN(v) || double.IsInfinity(v)) return;
            var list = History.TryGetValue(k, out var l) ? l : History[k] = new List<double>();
            list.Add(v);
            if (list.Count > 90) list.RemoveAt(0);
        }
        Add("cpu_temp", N(s, "cpu", "temp"));
        Add("cpu_load", N(s, "cpu", "load"));
        Add("gpu_temp", N(s, "gpu", "temp"));
        Add("gpu_load", N(s, "gpu", "load"));
        var total = N(s, "mem", "total");
        if (total > 0) Add("memory", 100 * N(s, "mem", "used") / total);
        Add("net_down", N(s, "net", "down"));
    }

    static string Gb(double bytes) => (bytes / 1073741824d).ToString(bytes >= 100 * 1073741824d ? "0" : "0.0", CultureInfo.InvariantCulture);

    static (string, string) Rate(double bps)
    {
        if (double.IsNaN(bps)) return ("—", "");
        if (bps >= 1024 * 1024) return ((bps / 1048576).ToString("0.0", CultureInfo.InvariantCulture), "MB/s");
        return (Math.Round(bps / 1024).ToString(CultureInfo.InvariantCulture), "KB/s");
    }

    static string Uptime(double seconds)
    {
        if (double.IsNaN(seconds)) return "—";
        var t = TimeSpan.FromSeconds(seconds);
        return t.TotalDays >= 1 ? $"{(int)t.TotalDays}d {t.Hours}h" : t.TotalHours >= 1 ? $"{t.Hours}h {t.Minutes}m" : $"{t.Minutes}m";
    }
}
