using System.Text.Json.Nodes;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using PcDock.Controls;
using PcDock.Services;

namespace PcDock.Pages;

public sealed partial class LayoutPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    readonly OrderedPicker _readouts = new(new[]
    {
        ("cpu", "CPU load"), ("gpu", "GPU temperature"), ("memory", "Memory"), ("disk", "Disk space"),
        ("network", "Network speed"), ("battery", "Battery"), ("volume", "Volume (tap to mute)"), ("uptime", "Up time"),
    }, 6);
    readonly OrderedPicker _quick = new(new[]
    {
        ("lock", "Lock"), ("toggle_mute", "Mute"), ("play_pause", "Play / pause"), ("prev", "Previous track"),
        ("next", "Next track"), ("vol_down", "Volume down"), ("vol_up", "Volume up"), ("screen_off", "Screen off"), ("sleep", "Sleep"),
    }, 6);
    bool _loading;

    public LayoutPage()
    {
        InitializeComponent();
        Ui.SplitPreview(this, PreviewColumn, PreviewPane, InlinePreview);
        ReadoutsExpander.ItemsFooter = _readouts.View;
        QuickExpander.ItemsFooter = _quick.View;
        _readouts.Changed += ids => _link.Set("layout", "readouts", new JsonArray(ids.Select(i => (JsonNode)JsonValue.Create(i)!).ToArray()));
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
            : "The large number on the left of the home screen.";
        GraphToggle.IsOn = _link.Bool("layout", "heroGraph", true);
        Select(HeroStyleBox, _link.Str("layout", "heroStyle", "number"));
        Select(HomeRowBox, _link.Str("layout", "homeRow", "apps"));
        QuickExpander.IsEnabled = _link.Str("layout", "homeRow", "apps") == "actions";
        Select(ColumnsBox, ((int)_link.Num("layout", "appColumns", 6)).ToString());
        Select(KeyStyleBox, _link.Str("layout", "keyStyle", "tiles"));
        var nav = _link.Str("layout", "navStyle", "rail");
        Select(NavBox, nav);
        RailCard.IsEnabled = nav != "tabs";
        _readouts.Set(_link.List("layout", "readouts"));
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
        _loading = false;
    }

    void Pick(ComboBox box, string key)
    {
        if (!_loading && box.SelectedItem is ComboBoxItem item) _link.Set("layout", key, (string)item.Tag);
    }

    void OnHero(object sender, SelectionChangedEventArgs e) => Pick(HeroBox, "hero");
    void OnRail(object sender, SelectionChangedEventArgs e) => Pick(RailBox, "railSide");
    void OnHeroStyle(object sender, SelectionChangedEventArgs e) => Pick(HeroStyleBox, "heroStyle");
    void OnHomeRow(object sender, SelectionChangedEventArgs e) => Pick(HomeRowBox, "homeRow");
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
