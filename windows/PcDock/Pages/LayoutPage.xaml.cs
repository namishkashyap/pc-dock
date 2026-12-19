using System.Text.Json.Nodes;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using PcDock.Controls;
using PcDock.Services;

namespace PcDock.Pages;

public sealed partial class LayoutPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    readonly OrderedPicker _quick = new(new[]
    {
        ("lock", "Lock"), ("toggle_mute", "Mute"), ("play_pause", "Play / pause"), ("prev", "Previous track"),
        ("next", "Next track"), ("vol_down", "Volume down"), ("vol_up", "Volume up"), ("screen_off", "Screen off"), ("sleep", "Sleep"),
    }, 6);
    bool _loading;

    public LayoutPage()
    {
        InitializeComponent();
        Designer.Editable = true;
        Designer.TileSelected += id => { _tile = id; ShowTile(); };
        QuickExpander.ItemsFooter = _quick.View;
        _quick.Changed += ids => _link.Set("layout", "quickActions", new JsonArray(ids.Select(i => (JsonNode)JsonValue.Create(i)!).ToArray()));

        Loaded += (_, _) => { _link.DockChanged += Load; _link.StatsChanged += OnFirstStats; Load(); };
        Unloaded += (_, _) => { _link.DockChanged -= Load; _link.StatsChanged -= OnFirstStats; };
    }

    void OnFirstStats()
    {
        _link.StatsChanged -= OnFirstStats;
        Load();
    }

    static void Select(ComboBox box, string tag)
    {
        box.SelectedItem = box.Items.OfType<ComboBoxItem>().FirstOrDefault(i => (string)i.Tag == tag) ?? box.Items[0];
    }

    void Load()
    {
        if (_link.Dock.Count == 0) return;
        _loading = true;
        var hero = _link.Str("layout", "hero", "cpu_temp");
        Select(HeroBox, hero);
        bool noCpuTemp = _link.Stats != null && double.IsNaN(AgentLink.StatNum(_link.Stats["cpu"]?["temp"]));
        HeroCard.Description = hero == "cpu_temp" && noCpuTemp
            ? "This PC isn't reporting CPU temperature, so the phone shows CPU load. Run LibreHardwareMonitor to add it."
            : "What the big tile measures.";
        GraphToggle.IsOn = _link.Bool("layout", "heroGraph", true);
        Select(HeroStyleBox, _link.Str("layout", "heroStyle", "number"));
        Select(GridBox, $"{Tiles.Cols(_link)}x{Tiles.Rows(_link)}");
        Select(ColumnsBox, ((int)_link.Num("layout", "appColumns", 6)).ToString());
        Select(KeyStyleBox, _link.Str("layout", "keyStyle", "tiles"));
        var nav = _link.Str("layout", "navStyle", "rail");
        Select(NavBox, nav);
        RailCard.IsEnabled = nav != "tabs";
        _quick.Set(_link.List("layout", "quickActions"));
        var pages = _link.List("layout", "pages");
        PageApps.IsOn = pages.Contains("apps");
        PageControls.IsOn = pages.Contains("controls");
        PageClipboard.IsOn = pages.Contains("clipboard");
        PageProcesses.IsOn = pages.Contains("processes");
        PageDocker.IsOn = pages.Contains("docker");
        Select(RailBox, _link.Str("layout", "railSide", "left"));
        ClockToggle.IsOn = _link.Bool("layout", "showClock", true);
        Select(DensityBox, _link.Str("layout", "density", "comfortable"));
        FillAddMenu();
        ShowTile();
        _loading = false;
    }

    // ------------------------------------------------------------------ Home designer

    string? _tile;

    List<(string Id, int W, int H)> Current => Tiles.Read(_link);

    void FillAddMenu()
    {
        var tiles = Current;
        AddTileMenu.Items.Clear();
        foreach (var (id, name, hint) in Tiles.All.Where(t => tiles.All(x => x.Id != t.Id)))
        {
            int w = Tiles.MinWidth(id) > 1 ? Tiles.Cols(_link) : 1;
            bool fits = Tiles.Fits(_link, tiles, w, 1);
            var item = new MenuFlyoutItem { Text = fits ? $"{name}  ·  {hint}" : $"{name}  ·  no room, make a tile smaller first", IsEnabled = fits };
            item.Click += (_, _) =>
            {
                Tiles.Save(_link, Current.Append((id, w, 1)));
                _tile = id;
                Designer.SelectedTile = id;
            };
            AddTileMenu.Items.Add(item);
        }
        AddTileButton.IsEnabled = AddTileMenu.Items.Count > 0;

        // Say which tiles the grid has no room for, so nothing disappears without a word.
        var cells = DragBoard.Pack(tiles.Select(t => (t.W, t.H)), Tiles.Cols(_link), Tiles.Rows(_link));
        var left = tiles.Where((t, i) => cells[i] == null).Select(t => Tiles.Name(t.Id)).ToList();
        LeftOutText.Text = left.Count == 0 ? "" : $"No room for {string.Join(", ", left)}: make a tile smaller or pick a bigger grid.";
    }

    void ShowTile()
    {
        var tiles = Current;
        int i = tiles.FindIndex(t => t.Id == _tile);
        if (i < 0) { TileCard.Visibility = Visibility.Collapsed; Designer.SelectedTile = null; return; }
        bool was = _loading;
        _loading = true;
        var (id, w, h) = tiles[i];
        TileCard.Visibility = Visibility.Visible;
        TileCard.Header = $"{Tiles.Name(id)} tile";
        TileCard.Description = $"{w} wide, {h} tall. Drag it in the preview, or use these.";
        int cols = Tiles.Cols(_link), rows = Tiles.Rows(_link);
        TileWBox.ItemsSource = Enumerable.Range(Tiles.MinWidth(id), cols - Tiles.MinWidth(id) + 1).ToList();
        TileHBox.ItemsSource = Enumerable.Range(1, rows).ToList();
        TileWBox.SelectedItem = w;
        TileHBox.SelectedItem = h;
        TileEarlier.IsEnabled = i > 0;
        TileLater.IsEnabled = i < tiles.Count - 1;
        Designer.SelectedTile = id;
        _loading = was;
    }

    void EditTile(Func<List<(string Id, int W, int H)>, int, bool> change)
    {
        var tiles = Current;
        int i = tiles.FindIndex(t => t.Id == _tile);
        if (i >= 0 && change(tiles, i)) Tiles.Save(_link, tiles);
    }

    void OnTileSize(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || TileWBox.SelectedItem is not int w || TileHBox.SelectedItem is not int h) return;
        EditTile((t, i) => { t[i] = (t[i].Id, w, h); return true; });
    }

    void OnTileEarlier(object sender, RoutedEventArgs e) => EditTile((t, i) =>
    {
        if (i == 0) return false;
        (t[i - 1], t[i]) = (t[i], t[i - 1]);
        return true;
    });

    void OnTileLater(object sender, RoutedEventArgs e) => EditTile((t, i) =>
    {
        if (i >= t.Count - 1) return false;
        (t[i + 1], t[i]) = (t[i], t[i + 1]);
        return true;
    });

    void OnTileRemove(object sender, RoutedEventArgs e)
    {
        EditTile((t, i) => { t.RemoveAt(i); return true; });
        _tile = null;
    }

    void OnReset(object sender, RoutedEventArgs e)
    {
        _link.Patch(new JsonObject { ["layout"] = new JsonObject { ["gridCols"] = 5, ["gridRows"] = 3 } });
        Tiles.Save(_link, Tiles.Default);
        _tile = null;
    }

    void OnGrid(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || GridBox.SelectedItem is not ComboBoxItem item) return;
        var parts = ((string)item.Tag).Split('x');
        _link.Patch(new JsonObject { ["layout"] = new JsonObject { ["gridCols"] = int.Parse(parts[0]), ["gridRows"] = int.Parse(parts[1]) } });
    }

    void Pick(ComboBox box, string key)
    {
        if (!_loading && box.SelectedItem is ComboBoxItem item) _link.Set("layout", key, (string)item.Tag);
    }

    void OnHero(object sender, SelectionChangedEventArgs e) => Pick(HeroBox, "hero");
    void OnRail(object sender, SelectionChangedEventArgs e) => Pick(RailBox, "railSide");
    void OnHeroStyle(object sender, SelectionChangedEventArgs e) => Pick(HeroStyleBox, "heroStyle");
    void OnKeyStyle(object sender, SelectionChangedEventArgs e) => Pick(KeyStyleBox, "keyStyle");
    void OnNav(object sender, SelectionChangedEventArgs e) => Pick(NavBox, "navStyle");

    void OnColumns(object sender, SelectionChangedEventArgs e)
    {
        if (!_loading && ColumnsBox.SelectedItem is ComboBoxItem item) _link.Set("layout", "appColumns", int.Parse((string)item.Tag));
    }
    void OnDensity(object sender, SelectionChangedEventArgs e) => Pick(DensityBox, "density");

    void OnGraph(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("layout", "heroGraph", GraphToggle.IsOn);
    }

    void OnClock(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("layout", "showClock", ClockToggle.IsOn);
    }

    void OnPages(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        var pages = new JsonArray();
        if (PageApps.IsOn) pages.Add(JsonValue.Create("apps"));
        if (PageControls.IsOn) pages.Add(JsonValue.Create("controls"));
        if (PageClipboard.IsOn) pages.Add(JsonValue.Create("clipboard"));
        if (PageProcesses.IsOn) pages.Add(JsonValue.Create("processes"));
        if (PageDocker.IsOn) pages.Add(JsonValue.Create("docker"));
        _link.Set("layout", "pages", pages);
    }
}
