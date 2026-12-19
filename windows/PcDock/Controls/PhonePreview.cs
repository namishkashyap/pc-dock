using System.Globalization;
using System.Text.Json.Nodes;
using Microsoft.UI;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using PcDock.Services;
using Windows.Foundation;
using Windows.UI;

namespace PcDock.Controls;

/// <summary>
/// A to-scale picture of the phone dock (Pixel-class 20:9 landscape, 914 × 411 dp), drawn from the
/// same dock config and live stats the phone receives. It redraws on every change.
/// </summary>
public sealed class PhonePreview : UserControl
{
    const double W = 914, H = 411;
    static readonly Dictionary<string, List<double>> History = new();
    static int _historyStamp = -1;

    readonly Grid _screen = new() { Width = W, Height = H, CornerRadius = new CornerRadius(22) };
    readonly AgentLink _link = AgentLink.Instance;

    public PhonePreview()
    {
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
            Render();
        };
        Unloaded += (_, _) =>
        {
            _link.DockChanged -= Render;
            _link.StatsChanged -= OnStats;
        };
    }

    void OnStats()
    {
        RecordHistory();
        Render();
    }

    // ------------------------------------------------------------------ tokens

    Color Col(string key) => Parse(_link.Color(key, "#808080"));
    Brush B(string key) => new SolidColorBrush(Col(key));
    double TextScale => Math.Clamp(_link.Num("theme", "fontScale", 1), 0.8, 1.4);
    double Radius => _link.Num("theme", "radius", 8);
    bool Compact => _link.Str("layout", "density") == "compact";
    double Pad => Compact ? 16 : 24;
    double Gap => Compact ? 8 : 12;

    FontFamily Sans => _link.Str("theme", "font") == "plex"
        ? new FontFamily("ms-appx:///Assets/Fonts/IBMPlexSans-Regular.ttf#IBM Plex Sans")
        : new FontFamily("Segoe UI Variable Text");
    FontFamily Numbers => _link.Bool("theme", "monoNumbers")
        ? new FontFamily("ms-appx:///Assets/Fonts/IBMPlexMono-Medium.ttf#IBM Plex Mono")
        : Sans;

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
    };

    Border Card(UIElement child, double padding = 16) => new()
    {
        Child = child,
        Background = B("tile"),
        BorderBrush = B("line"),
        BorderThickness = new Thickness(1),
        CornerRadius = new CornerRadius(Radius),
        Padding = new Thickness(padding),
    };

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
        _screen.Children.Clear();
        _screen.ColumnDefinitions.Clear();
        if (_link.Dock.Count == 0) return;

        var bg = Col("background");
        _screen.Background = _link.Str("theme", "backgroundStyle") == "gradient"
            ? new LinearGradientBrush
            {
                StartPoint = new Point(0, 0), EndPoint = new Point(0, 1),
                GradientStops = { new GradientStop { Color = bg, Offset = 0 }, new GradientStop { Color = Parse(_link.Str("theme", "gradientTo", "#000000")), Offset = 1 } },
            }
            : new SolidColorBrush(bg);

        bool right = _link.Str("layout", "railSide") == "right";
        _screen.ColumnDefinitions.Add(new ColumnDefinition { Width = right ? new GridLength(1, GridUnitType.Star) : new GridLength(92) });
        _screen.ColumnDefinitions.Add(new ColumnDefinition { Width = right ? new GridLength(92) : new GridLength(1, GridUnitType.Star) });

        var rail = Rail();
        Grid.SetColumn(rail, right ? 1 : 0);
        _screen.Children.Add(rail);

        var home = Home();
        Grid.SetColumn(home, right ? 0 : 1);
        _screen.Children.Add(home);
    }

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
        if (pages.Contains("controls")) stack.Children.Add(RailItem("\uE9E9", "Controls", false));
        if (pages.Contains("processes")) stack.Children.Add(RailItem("\uEA37", "Processes", false));
        if (pages.Contains("docker")) stack.Children.Add(RailItem("\uE7B8", "Docker", false));

        var grid = new Grid { Background = B("surface") };
        grid.RowDefinitions.Add(new RowDefinition());
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        grid.Children.Add(stack);
        var pc = RailItem("\uE713", "PC", false);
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

    FrameworkElement Home()
    {
        var s = _link.Stats;
        var root = new Grid { Padding = new Thickness(Pad), RowSpacing = Gap };
        root.RowDefinitions.Add(new RowDefinition());
        var quick = _link.List("layout", "quickActions");
        if (quick.Count > 0) root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var top = new Grid { ColumnSpacing = Gap };
        top.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0.46, GridUnitType.Star) });
        top.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0.54, GridUnitType.Star) });
        top.Children.Add(Hero(s));
        var readouts = Readouts(s);
        Grid.SetColumn(readouts, 1);
        top.Children.Add(readouts);
        root.Children.Add(top);

        if (quick.Count > 0)
        {
            var row = new Grid { ColumnSpacing = Gap };
            int i = 0;
            foreach (var id in quick)
            {
                var (glyph, label) = QuickAction(id, s);
                row.ColumnDefinitions.Add(new ColumnDefinition());
                var btn = QuickButton(glyph, label, quick.Count > 4, id == "toggle_mute" && Muted(s));
                Grid.SetColumn(btn, i++);
                row.Children.Add(btn);
            }
            Grid.SetRow(row, 1);
            root.Children.Add(row);
        }
        return root;
    }

    static bool Muted(JsonObject? s) => s?["audio"]?["muted"] is JsonValue v && v.TryGetValue<bool>(out var m) && m;

    FrameworkElement QuickButton(string glyph, string label, bool stacked, bool toggled)
    {
        var fg = B(toggled ? "onAccent" : "text");
        Panel content;
        if (stacked)
        {
            content = new StackPanel { Spacing = 4, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            content.Children.Add(Icon(glyph, 22, fg));
            var t = Txt(label, 12, toggled ? "onAccent" : "text");
            t.HorizontalAlignment = HorizontalAlignment.Center;
            content.Children.Add(t);
        }
        else
        {
            content = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12, VerticalAlignment = VerticalAlignment.Center, Padding = new Thickness(16, 0, 8, 0) };
            content.Children.Add(Icon(glyph, 18, fg));
            content.Children.Add(Txt(label, 14, toggled ? "onAccent" : "text"));
        }
        return new Border
        {
            Child = content,
            MinHeight = stacked ? (Compact ? 56 : 64) : 52,
            Background = B(toggled ? "accent" : "tile"),
            BorderBrush = toggled ? null : B("line"),
            BorderThickness = new Thickness(toggled ? 0 : 1),
            CornerRadius = new CornerRadius(Radius),
        };
    }

    (string glyph, string label) QuickAction(string id, JsonObject? s) => id switch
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
        _ => ("\uE7C3", id),
    };

    // ------------------------------------------------------------------ hero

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

    FrameworkElement Hero(JsonObject? s)
    {
        var hero = _link.Str("layout", "hero", "cpu_temp");
        if (hero == "cpu_temp" && s != null && double.IsNaN(N(s, "cpu", "temp"))) hero = "cpu_load";
        var welcome = _link.Welcome;
        string cpuName = (welcome?["cpu"]?.ToString() ?? "CPU").Replace("(R)", "").Replace("(TM)", "");
        string gpuName = s?["gpu"]?["name"]?.ToString() ?? welcome?["gpu"]?.ToString() ?? "Graphics";

        string title, subtitle, value, unit, word = "", color = "text", key;
        bool fixedRange = true;
        var metrics = new List<(string, string)>();
        switch (hero)
        {
            case "clock":
                return ClockHero();
            case "cpu_temp":
                {
                    var t = N(s, "cpu", "temp");
                    (color, word) = TempState(t);
                    (value, unit) = Temp(t);
                    title = "CPU temperature"; subtitle = cpuName; key = "cpu_temp"; fixedRange = false;
                    metrics.Add(("Load", $"{Math.Round(N(s, "cpu", "load"))}%"));
                    break;
                }
            case "gpu_temp":
                {
                    var t = N(s, "gpu", "temp");
                    (color, word) = TempState(t);
                    (value, unit) = Temp(t);
                    title = "GPU temperature"; subtitle = gpuName; key = "gpu_temp"; fixedRange = false;
                    var load = N(s, "gpu", "load");
                    metrics.Add(("Load", double.IsNaN(load) ? "—" : $"{Math.Round(load)}%"));
                    var used = N(s, "gpu", "mem_used"); var total = N(s, "gpu", "mem_total");
                    if (!double.IsNaN(used) && total > 0) metrics.Add(("Memory", $"{Gb(used)} / {Gb(total)} GB"));
                    break;
                }
            case "gpu_load":
                {
                    var load = N(s, "gpu", "load");
                    value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture);
                    unit = "%"; title = "GPU load"; subtitle = gpuName; key = "gpu_load";
                    var (tv, tu) = Temp(N(s, "gpu", "temp"));
                    metrics.Add(("Temperature", tv + tu));
                    break;
                }
            case "memory":
                {
                    var used = N(s, "mem", "used"); var total = N(s, "mem", "total");
                    value = double.IsNaN(used) ? "—" : Gb(used); unit = "GB";
                    title = "Memory"; subtitle = double.IsNaN(total) ? "" : $"{Gb(total)} GB installed"; key = "memory";
                    if (total > 0) metrics.Add(("In use", $"{Math.Round(100 * used / total)}%"));
                    break;
                }
            default:
                {
                    var load = N(s, "cpu", "load");
                    value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture);
                    unit = "%"; title = "CPU load"; subtitle = cpuName; key = "cpu_load";
                    var t = N(s, "cpu", "temp");
                    if (!double.IsNaN(t)) { var (tv, tu) = Temp(t); metrics.Add(("Temperature", tv + tu)); }
                    break;
                }
        }
        var up = AgentLink.StatNum(s?["uptime"]);
        if (!double.IsNaN(up) && metrics.Count < 3) metrics.Add(("Up", Uptime(up)));

        var g = new Grid();
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition());
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.Children.Add(Txt(title, 14, "text", true));
        var sub = Txt(subtitle, 12, "textMuted");
        Grid.SetRow(sub, 1);
        g.Children.Add(sub);

        var big = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, Margin = new Thickness(0, 6, 0, 0) };
        big.Children.Add(Txt(value, 60, color == "text" ? "text" : color, true, Numbers));
        var u = Txt(unit, 20, "textMuted", true, Numbers);
        u.VerticalAlignment = VerticalAlignment.Bottom; u.Margin = new Thickness(0, 0, 0, 12);
        big.Children.Add(u);
        if (word.Length > 0)
        {
            var w = Txt(word, 20, color, true);
            w.VerticalAlignment = VerticalAlignment.Bottom; w.Margin = new Thickness(12, 0, 0, 12);
            big.Children.Add(w);
        }
        Grid.SetRow(big, 2);
        g.Children.Add(big);

        if (_link.Bool("layout", "heroGraph", true))
        {
            var graph = Graph(History.GetValueOrDefault(key) ?? new(), color is "warm" or "hot" ? color : "accent", fixedRange);
            Grid.SetRow(graph, 3);
            g.Children.Add(graph);
        }

        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 24 };
        foreach (var (label, val) in metrics)
        {
            var col = new StackPanel();
            col.Children.Add(Txt(label, 12, "textMuted"));
            col.Children.Add(Txt(val, 14, "text"));
            row.Children.Add(col);
        }
        Grid.SetRow(row, 4);
        g.Children.Add(row);
        return Card(g, 20);
    }

    FrameworkElement ClockHero()
    {
        var now = DateTime.Now;
        var col = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        col.Children.Add(Txt(now.ToString(ClockFormat, CultureInfo.InvariantCulture), 90, "text", true, Numbers));
        col.Children.Add(Txt(now.ToString("dddd d MMMM"), 20, "textMuted", true));
        return Card(col, 20);
    }

    FrameworkElement Graph(List<double> values, string colorKey, bool fixedRange)
    {
        var host = new Grid { Margin = new Thickness(0, 8, 0, 8) };
        host.Children.Add(new Rectangle { Height = 1, Fill = B("line"), VerticalAlignment = VerticalAlignment.Bottom });
        if (values.Count < 2) return host;
        var data = values.ToArray();
        double lo, hi;
        if (fixedRange) { lo = 0; hi = 100; }
        else
        {
            var mid = (data.Min() + data.Max()) / 2;
            var span = Math.Max(data.Max() - data.Min() + 4, 10);
            lo = mid - span / 2; hi = mid + span / 2;
        }
        var c = Col(colorKey);
        var line = new Polyline { Stroke = B(colorKey), StrokeThickness = 2, StrokeLineJoin = PenLineJoin.Round };
        var area = new Polygon
        {
            Fill = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0), EndPoint = new Point(0, 1),
                GradientStops =
                {
                    new GradientStop { Color = Color.FromArgb(56, c.R, c.G, c.B), Offset = 0 },
                    new GradientStop { Color = Color.FromArgb(0, c.R, c.G, c.B), Offset = 1 },
                },
            },
        };
        var dot = new Ellipse { Width = 7, Height = 7, Fill = B(colorKey) };
        var canvas = new Canvas();
        canvas.Children.Add(area);
        canvas.Children.Add(line);
        canvas.Children.Add(dot);
        host.Children.Add(canvas);
        void Layout(double w, double h)
        {
            if (w <= 0 || h <= 0) return;
            line.Points.Clear(); area.Points.Clear();
            double step = w / 89, pad = 6;
            double X(int i) => w - (data.Length - 1 - i) * step;
            double Y(double v) => pad + (h - 2 * pad) * (1 - Math.Clamp((v - lo) / (hi - lo), 0, 1));
            for (int i = 0; i < data.Length; i++) line.Points.Add(new Point(X(i), Y(data[i])));
            foreach (var p in line.Points) area.Points.Add(p);
            area.Points.Add(new Point(w, h));
            area.Points.Add(new Point(X(0), h));
            Canvas.SetLeft(dot, w - 3.5);
            Canvas.SetTop(dot, Y(data[^1]) - 3.5);
        }
        host.SizeChanged += (_, e) => Layout(e.NewSize.Width, e.NewSize.Height);
        return host;
    }

    // ------------------------------------------------------------------ readouts

    FrameworkElement Readouts(JsonObject? s)
    {
        var items = _link.List("layout", "readouts").Select(id => Readout(id, s)).Where(x => x != null).Cast<FrameworkElement>().ToList();
        var grid = new Grid { RowSpacing = Gap, ColumnSpacing = Gap };
        if (items.Count == 0) return grid;
        int cols = items.Count <= 3 ? 1 : 2;
        int rows = (items.Count + cols - 1) / cols;
        for (int c = 0; c < cols; c++) grid.ColumnDefinitions.Add(new ColumnDefinition());
        for (int r = 0; r < rows; r++) grid.RowDefinitions.Add(new RowDefinition());
        for (int i = 0; i < items.Count; i++)
        {
            Grid.SetRow(items[i], i / cols);
            Grid.SetColumn(items[i], i % cols);
            grid.Children.Add(items[i]);
        }
        return grid;
    }

    FrameworkElement? Readout(string id, JsonObject? s)
    {
        string label, value, unit = "", detail = "", color = "text", bar = "accent";
        double fraction = double.NaN;
        switch (id)
        {
            case "cpu":
                {
                    var load = N(s, "cpu", "load");
                    label = "CPU"; value = double.IsNaN(load) ? "—" : Math.Round(load).ToString(CultureInfo.InvariantCulture); unit = "%";
                    var t = N(s, "cpu", "temp");
                    var clock = N(s, "cpu", "clock");
                    detail = !double.IsNaN(t) ? string.Concat(Temp(t).v, Temp(t).u) : double.IsNaN(clock) ? "" : $"{clock / 1000:0.0} GHz";
                    fraction = load / 100;
                    break;
                }
            case "gpu":
                {
                    if (s != null && s["gpu"] == null) return null;
                    var t = N(s, "gpu", "temp");
                    var (c, w) = TempState(t);
                    (value, unit) = Temp(t);
                    label = "GPU"; color = c == "text" ? "text" : c; bar = c is "warm" or "hot" ? c : "accent";
                    var load = N(s, "gpu", "load");
                    detail = string.Join(" · ", new[] { w is "Warm" or "Hot" ? w : "", double.IsNaN(load) ? "" : $"{Math.Round(load)}% load" }.Where(x => x.Length > 0));
                    fraction = load / 100;
                    break;
                }
            case "memory":
                {
                    var used = N(s, "mem", "used"); var total = N(s, "mem", "total");
                    label = "Memory"; value = double.IsNaN(used) ? "—" : Gb(used); unit = "GB";
                    detail = double.IsNaN(total) ? "" : $"of {Gb(total)} GB"; fraction = used / total;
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
                {
                    var (dv, du) = Rate(N(s, "net", "down"));
                    var (uv, uu) = Rate(N(s, "net", "up"));
                    label = "Network"; value = "↓ " + dv; unit = du; detail = $"↑ {uv} {uu}";
                    break;
                }
            case "battery":
                {
                    if (s != null && s["battery"] == null) return null;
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
                    if (muted) bar = "textFaint";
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
        g.RowDefinitions.Add(new RowDefinition());
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        g.Children.Add(Txt(label, 12, "textMuted"));
        var line = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4 };
        line.Children.Add(Txt(value, 20, color, true, Numbers));
        if (unit.Length > 0) { var u = Txt(unit, 12, "textMuted"); u.VerticalAlignment = VerticalAlignment.Bottom; u.Margin = new Thickness(0, 0, 0, 3); line.Children.Add(u); }
        if (detail.Length > 0) { var d = Txt(detail, 12, "textMuted"); d.VerticalAlignment = VerticalAlignment.Bottom; d.Margin = new Thickness(6, 0, 0, 3); line.Children.Add(d); }
        Grid.SetRow(line, 2);
        g.Children.Add(line);
        if (!double.IsNaN(fraction))
        {
            var track = new Grid { Height = 4, CornerRadius = new CornerRadius(2), Background = B("line"), Margin = new Thickness(0, 8, 0, 0) };
            track.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Math.Clamp(fraction, 0, 1), GridUnitType.Star) });
            track.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1 - Math.Clamp(fraction, 0, 1), GridUnitType.Star) });
            track.Children.Add(new Border { Background = B(bar), CornerRadius = new CornerRadius(2) });
            Grid.SetRow(track, 3);
            g.Children.Add(track);
        }
        return Card(g, Compact ? 12 : 16);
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
            if (double.IsNaN(v)) return;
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
