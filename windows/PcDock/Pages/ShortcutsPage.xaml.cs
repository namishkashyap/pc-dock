using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;
using PcDock.Services;
using Windows.Storage.Pickers;
using Windows.Storage.Streams;

namespace PcDock.Pages;

/// <summary>
/// The phone's launcher: apps installed on this PC, shortcut keys, and files, folders or links.
/// Saved to the agent with set_apps; the phone gets the new keys at once.
/// </summary>
public sealed partial class ShortcutsPage : Page
{
    sealed class Item
    {
        public string? App, Action;
        public TextBox Name = new() { Header = "Name", MaxLength = 40 };
        public TextBox? Run;
        public Image Icon = new() { Width = 32, Height = 32 };
        public string? IconKey => App != null ? "app:" + App
            : Run != null && Run.Text.Trim() is { Length: > 0 } r && !r.Contains("://") && !r.EndsWith(':') ? "run:" + r : null;
    }

    sealed class Suggestion(string name, string id)
    {
        public string Name { get; } = name;
        public string Id { get; } = id;
        public override string ToString() => Name;
    }

    const int Max = 48;
    static readonly Dictionary<string, BitmapImage> Icons = new();
    static readonly Dictionary<string, string> KeyGlyphs = new()
    {
        ["screen_record"] = "\uE7C8", ["snip"] = "\uE8C6", ["screenshot"] = "\uE722", ["show_desktop"] = "\uE7F4",
        ["task_view"] = "\uE7C4", ["game_bar"] = "\uE7FC", ["clipboard_history"] = "\uE77F", ["emoji"] = "\uE76E",
        ["copy"] = "\uE8C8", ["paste"] = "\uE77F", ["undo"] = "\uE7A7", ["save"] = "\uE74E",
    };

    readonly AgentLink _link = AgentLink.Instance;
    readonly List<Item> _items = new();
    readonly HashSet<string> _asked = new();
    Dictionary<string, string> _keyNames = new();
    List<Suggestion> _installed = new();
    bool _loaded, _fetched;
    DispatcherQueueTimer? _save;

    public ShortcutsPage()
    {
        InitializeComponent();
        Loaded += (_, _) =>
        {
            _link.Reply += OnReply;
            _link.StateChanged += Fetch;
            Fetch();
        };
        Unloaded += (_, _) =>
        {
            _link.Reply -= OnReply;
            _link.StateChanged -= Fetch;
            if (_save?.IsRunning == true) { _save.Stop(); Save(); }
        };
    }

    /// <summary>Asks for the list once the agent is connected (the page can open before it is).</summary>
    void Fetch()
    {
        if (_link.State != LinkState.Live || _fetched) return;
        _fetched = true;
        _ = _link.Command("get_apps");
        _ = _link.Command("get_keys");
        _ = _link.Command("get_installed");
    }

    // ------------------------------------------------------------------ replies

    void OnReply(JsonObject msg)
    {
        try { Handle(msg); }
        catch (Exception ex) { SavedText.Text = $"Something went wrong: {ex.Message}"; }
    }

    void Handle(JsonObject msg)
    {
        switch (msg["type"]?.ToString())
        {
            case "apps_full" when !_loaded:
                _loaded = true;
                foreach (var a in msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>())
                    Add(a["name"]?.ToString() ?? "", a["app"]?.ToString(), a["action"]?.ToString(), a["run"]?.ToString(), save: false);
                Refresh();
                break;
            case "keys":
                _keyNames = (msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>())
                    .ToDictionary(k => k["action"]!.ToString(), k => k["name"]?.ToString() ?? "");
                KeyMenu.Items.Clear();
                foreach (var (id, name) in _keyNames)
                {
                    var mi = new MenuFlyoutItem { Text = name, Icon = new FontIcon { Glyph = KeyGlyphs.GetValueOrDefault(id, "\uE765") } };
                    mi.Click += (_, _) => { Add(name, null, id, null); Refresh(); };
                    KeyMenu.Items.Add(mi);
                }
                if (_loaded) Refresh();
                break;
            case "installed":
                _installed = (msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>())
                    .Select(a => new Suggestion(a["name"]?.ToString() ?? "", a["id"]?.ToString() ?? "")).ToList();
                break;
            case "icon":
                _ = ShowIcon(msg["key"]?.ToString(), msg["png"]?.ToString());
                break;
            case "result" when msg["action"]?.ToString() == "set_apps":
                bool ok = msg["ok"]?.GetValue<bool>() == true;
                SavedText.Text = ok ? "Saved. Your phone has the new keys." : $"Couldn't save: {msg["message"]}";
                if (ok) foreach (var it in _items) RequestIcon(it);   // new files and folders can be asked for now
                break;
        }
    }

    async Task ShowIcon(string? key, string? png)
    {
        if (key == null || png == null) return;
        try
        {
            using var stream = new InMemoryRandomAccessStream();
            using (var w = new DataWriter(stream.GetOutputStreamAt(0)))
            {
                w.WriteBytes(Convert.FromBase64String(png));
                await w.StoreAsync();
            }
            var bmp = new BitmapImage();
            await bmp.SetSourceAsync(stream);
            Icons[key] = bmp;
            foreach (var it in _items.Where(i => i.IconKey == key)) it.Icon.Source = bmp;
        }
        catch { }
    }

    void RequestIcon(Item it)
    {
        var key = it.IconKey;
        if (key == null) return;
        if (Icons.TryGetValue(key, out var bmp)) { it.Icon.Source = bmp; return; }
        if (_asked.Add(key)) _ = _link.Command("get_icon", new JsonObject { ["key"] = key });
    }

    // ------------------------------------------------------------------ adding

    static string ShortName(string name)
    {
        var n = Regex.Replace(name, @"\s*\(.*?\)$", "");
        if (n.Split(' ', StringSplitOptions.RemoveEmptyEntries).Length > 1) n = Regex.Replace(n, @"^(Adobe|Google|Microsoft)\s+(?=\S)", "");
        n = Regex.Replace(n, @"\s+(20\d\d|\d+(\.\d+)+)$", "").Trim();
        return (n.Length > 0 ? n : name).Length > 40 ? (n.Length > 0 ? n : name)[..40] : (n.Length > 0 ? n : name);
    }

    void Add(string name, string? app, string? action, string? run, bool save = true)
    {
        if (_items.Count >= Max) { SavedText.Text = $"The dock holds up to {Max} keys."; return; }
        var it = new Item { App = app, Action = action };
        it.Name.Text = name;
        it.Name.TextChanged += (_, _) => QueueSave();
        if (app == null && action == null)
        {
            it.Run = new TextBox { Header = "Opens", Text = run ?? "", PlaceholderText = @"C:\Users\you\Downloads, notepad.exe or https://…" };
            it.Run.TextChanged += (_, _) => { it.Icon.Source = null; QueueSave(); };
        }
        _items.Add(it);
        RequestIcon(it);
        if (save) QueueSave();
    }

    void OnSearch(AutoSuggestBox sender, AutoSuggestBoxTextChangedEventArgs args)
    {
        if (args.Reason != AutoSuggestionBoxTextChangeReason.UserInput) return;
        var q = sender.Text.Trim();
        sender.ItemsSource = q.Length == 0 ? null : _installed
            .Where(a => a.Name.Contains(q, StringComparison.OrdinalIgnoreCase))
            .OrderBy(a => a.Name.StartsWith(q, StringComparison.OrdinalIgnoreCase) ? 0 : 1)
            .Take(12).ToList();
    }

    void OnChosen(AutoSuggestBox sender, AutoSuggestBoxSuggestionChosenEventArgs args)
    {
        if (args.SelectedItem is Suggestion s) AddInstalled(s);
    }

    void OnSubmitted(AutoSuggestBox sender, AutoSuggestBoxQuerySubmittedEventArgs args)
    {
        var s = args.ChosenSuggestion as Suggestion
            ?? _installed.FirstOrDefault(a => a.Name.StartsWith(args.QueryText.Trim(), StringComparison.OrdinalIgnoreCase));
        if (s != null) AddInstalled(s);
    }

    void AddInstalled(Suggestion s)
    {
        Search.Text = "";
        Search.ItemsSource = null;
        if (_items.Any(i => i.App == s.Id)) { SavedText.Text = $"{s.Name} is already in the dock."; return; }
        Add(ShortName(s.Name), s.Id, null, null);
        Refresh();
    }

    void OnAddOther(object sender, RoutedEventArgs e)
    {
        Add("", null, null, "", save: false);
        Refresh();
        _items[^1].Name.Focus(FocusState.Programmatic);
    }

    // ------------------------------------------------------------------ the list

    void Refresh()
    {
        // Free the kept controls (names, paths, icons) from the old rows before they go into new ones.
        foreach (var b in List.Children.OfType<Border>()) if (b.Child is Panel p) Empty(p);
        List.Children.Clear();
        for (int i = 0; i < _items.Count; i++)
        {
            var it = _items[i];
            int index = i;
            var grid = new Grid { ColumnSpacing = 12 };
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(40) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(200) });
            grid.ColumnDefinitions.Add(new ColumnDefinition());
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            FrameworkElement icon = it.Action != null
                ? new FontIcon { Glyph = KeyGlyphs.GetValueOrDefault(it.Action, "\uE765"), FontSize = 24 }
                : it.IconKey == null && it.Run != null && it.Run.Text.Contains("://")
                    ? new FontIcon { Glyph = "\uE774", FontSize = 24 }
                    : Detached(it.Icon);
            icon.VerticalAlignment = VerticalAlignment.Bottom;
            icon.Margin = new Thickness(0, 0, 0, 2);
            grid.Children.Add(icon);

            Detached(it.Name);
            Grid.SetColumn(it.Name, 1);
            grid.Children.Add(it.Name);

            FrameworkElement detail;
            if (it.Run != null)
            {
                var row = new Grid { ColumnSpacing = 8 };
                row.ColumnDefinitions.Add(new ColumnDefinition());
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
                row.Children.Add(Detached(it.Run));
                var browse = new Button { Content = "Browse…", VerticalAlignment = VerticalAlignment.Bottom };
                browse.Click += async (_, _) => await Browse(it);
                Grid.SetColumn(browse, 1);
                row.Children.Add(browse);
                detail = row;
            }
            else
            {
                detail = new TextBlock
                {
                    Text = it.App != null ? "App on this PC" : $"Key · {_keyNames.GetValueOrDefault(it.Action!, it.Action!)}",
                    Foreground = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
                    VerticalAlignment = VerticalAlignment.Bottom, Margin = new Thickness(0, 0, 0, 6),
                };
            }
            Grid.SetColumn(detail, 2);
            grid.Children.Add(detail);

            var tools = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Bottom };
            var label = it.Name.Text.Length > 0 ? it.Name.Text : "this key";
            tools.Children.Add(Tool("\uE70E", $"Move {label} earlier", index > 0, () => Move(index, index - 1)));
            tools.Children.Add(Tool("\uE70D", $"Move {label} later", index < _items.Count - 1, () => Move(index, index + 1)));
            tools.Children.Add(Tool("\uE74D", $"Remove {label}", true, () => { _items.Remove(it); Refresh(); QueueSave(); }));
            Grid.SetColumn(tools, 3);
            grid.Children.Add(tools);

            List.Children.Add(new Border { Style = (Style)Application.Current.Resources["CardStyle"], Padding = new Thickness(16, 10, 16, 12), Child = grid });
        }
        EmptyText.Visibility = _items.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Search.IsEnabled = KeyButton.IsEnabled = _items.Count < Max;
    }

    static Button Tool(string glyph, string label, bool enabled, Action click)
    {
        var b = new Button { Content = new FontIcon { Glyph = glyph, FontSize = 14 }, Height = 32, IsEnabled = enabled };
        AutomationProperties.SetName(b, label);
        ToolTipService.SetToolTip(b, label);
        b.Click += (_, _) => click();
        return b;
    }

    static void Empty(Panel p)
    {
        foreach (var c in p.Children.OfType<Panel>()) Empty(c);
        p.Children.Clear();
    }

    static T Detached<T>(T e) where T : FrameworkElement
    {
        if (e.Parent is Panel p) p.Children.Remove(e);
        return e;
    }

    void Move(int from, int to)
    {
        var it = _items[from];
        _items.RemoveAt(from);
        _items.Insert(to, it);
        Refresh();
        QueueSave();
    }

    async Task Browse(Item it)
    {
        var picker = new FileOpenPicker();
        picker.FileTypeFilter.Add("*");
        WinRT.Interop.InitializeWithWindow.Initialize(picker, WinRT.Interop.WindowNative.GetWindowHandle(App.Window));
        var file = await picker.PickSingleFileAsync();
        if (file == null) return;
        it.Run!.Text = file.Path;
        if (it.Name.Text.Length == 0) it.Name.Text = Path.GetFileNameWithoutExtension(file.Path);
    }

    // ------------------------------------------------------------------ saving

    void QueueSave()
    {
        SavedText.Text = "";
        if (_save == null)
        {
            _save = DispatcherQueue.CreateTimer();
            _save.Interval = TimeSpan.FromMilliseconds(700);
            _save.IsRepeating = false;
            _save.Tick += (_, _) => Save();
        }
        _save.Stop();
        _save.Start();
    }

    void Save()
    {
        var apps = new JsonArray();
        foreach (var it in _items)
        {
            var name = it.Name.Text.Trim();
            if (it.App != null && name.Length > 0) apps.Add((JsonNode)new JsonObject { ["name"] = name, ["app"] = it.App });
            else if (it.Action != null) apps.Add((JsonNode)new JsonObject { ["name"] = name, ["action"] = it.Action });
            else if (it.Run != null && name.Length > 0 && it.Run.Text.Trim().Length > 0)
                apps.Add((JsonNode)new JsonObject { ["name"] = name, ["run"] = it.Run.Text.Trim() });
        }
        _ = _link.Command("set_apps", new JsonObject { ["apps"] = apps });
    }
}
