using System.Diagnostics;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using StringDeck.Services;

namespace StringDeck.Pages;

public sealed partial class BehaviorPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    bool _loading;

    public BehaviorPage()
    {
        InitializeComponent();
        Loaded += (_, _) => { _link.DockChanged += Load; Load(); };
        Unloaded += (_, _) => _link.DockChanged -= Load;
    }

    /// <summary>Selects the item with this tag; for numbers not in the list, the nearest one.</summary>
    static void Select(ComboBox box, string tag)
    {
        var items = box.Items.OfType<ComboBoxItem>().ToList();
        var match = items.FirstOrDefault(i => (string)i.Tag == tag);
        if (match == null && double.TryParse(tag, out var n))
            match = items.OrderBy(i => double.TryParse((string)i.Tag, out var v) ? Math.Abs(v - n) : double.MaxValue).First();
        box.SelectedItem = match ?? items[0];
    }

    void Load()
    {
        _loading = true;
        if (_link.Dock.Count > 0)
        {
            Select(RefreshBox, ((int)_link.Num("behavior", "refreshMs", 1000)).ToString());
            Select(UnitBox, _link.Str("behavior", "tempUnit", "C"));
            WarmBox.Value = _link.Num("behavior", "warmAt", 70);
            HotBox.Value = _link.Num("behavior", "hotAt", 85);
            Select(DimBox, ((int)_link.Num("behavior", "dimAfterMin", 5)).ToString());
            BurnInToggle.IsOn = _link.Bool("behavior", "burnInShift", true);
            ClipToggle.IsOn = _link.Bool("behavior", "clipToPhone", true);
            AutoCopyToggle.IsOn = _link.Bool("behavior", "clipAutoCopy", false);
            AutoCopyCard.IsEnabled = ClipToggle.IsOn;
        }
        AutostartCard.IsEnabled = _link.CanStartWithWindows;
        AutostartCard.Description = _link.CanStartWithWindows
            ? "Your phone can connect without you opening this app first."
            : "Available after the agent has run once.";
        AutostartToggle.IsOn = _link.StartsWithWindows;
        KeepToggle.IsOn = _link.KeepAgentOnClose;
        AgentFolderCard.Description = _link.AgentDir ?? "Not found";
        _loading = false;
    }

    void Pick(ComboBox box, string key, bool number)
    {
        if (_loading || box.SelectedItem is not ComboBoxItem item) return;
        var tag = (string)item.Tag;
        if (number) _link.Set("behavior", key, int.Parse(tag));
        else _link.Set("behavior", key, tag);
    }

    void OnClip(object sender, RoutedEventArgs e)
    {
        AutoCopyCard.IsEnabled = ClipToggle.IsOn;
        if (!_loading) _link.Set("behavior", "clipToPhone", ClipToggle.IsOn);
    }

    void OnAutoCopy(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("behavior", "clipAutoCopy", AutoCopyToggle.IsOn);
    }

    void OnRefresh(object sender, SelectionChangedEventArgs e) => Pick(RefreshBox, "refreshMs", true);
    void OnUnit(object sender, SelectionChangedEventArgs e) => Pick(UnitBox, "tempUnit", false);
    void OnDim(object sender, SelectionChangedEventArgs e) => Pick(DimBox, "dimAfterMin", true);

    void OnLimits(NumberBox sender, NumberBoxValueChangedEventArgs args)
    {
        if (_loading || double.IsNaN(WarmBox.Value) || double.IsNaN(HotBox.Value)) return;
        var warm = (int)WarmBox.Value;
        var hot = Math.Max((int)HotBox.Value, warm + 1);
        _link.Set("behavior", "warmAt", warm);
        _link.Set("behavior", "hotAt", hot);
    }

    void OnBurnIn(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("behavior", "burnInShift", BurnInToggle.IsOn);
    }

    void OnKeep(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.KeepAgentOnClose = KeepToggle.IsOn;
    }

    void OnAutostart(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        try { _link.StartsWithWindows = AutostartToggle.IsOn; }
        catch { }
        _loading = true;
        AutostartToggle.IsOn = _link.StartsWithWindows;
        _loading = false;
    }

    void OnOpenFolder(object sender, RoutedEventArgs e)
    {
        if (_link.AgentDir != null) Process.Start(new ProcessStartInfo("explorer.exe", $"\"{_link.AgentDir}\"") { UseShellExecute = true });
    }
}
