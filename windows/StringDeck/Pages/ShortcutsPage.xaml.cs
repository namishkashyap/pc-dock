using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Text;
using StringDeck.Controls;
using StringDeck.Services;
using Windows.Storage.Pickers;

namespace StringDeck.Pages;

/// <summary>
/// The phone's launcher: apps installed on this PC, shortcut keys, and files, folders or links.
/// Saved to the agent with set_apps; the phone gets the new keys at once.
/// </summary>
public sealed partial class ShortcutsPage : Page
{
    sealed class Item
    {
        public readonly string Id = Guid.NewGuid().ToString("N");
        public string? App, Action;
        /// <summary>The key as the agent sent it: its page, look and steps, which this page doesn't change.</summary>
        public JsonObject? Raw;
        public bool Own => Raw?["steps"] != null;
        public TextBox Name = new() { Header = "Name", MaxLength = 40 };
        public TextBox? Run;
        public string? IconKey => AppCatalog.KeyOf(App, Run?.Text.Trim());
    }

    sealed class Suggestion(string name, string id)
    {
        public string Name { get; } = name;
        public string Id { get; } = id;
        public override string ToString() => Name;
    }

    const int Max = 200;
    static readonly Dictionary<string, string> KeyGlyphs = new()
    {
        ["screen_record"] = "\uE7C8", ["snip"] = "\uE8C6", ["screenshot"] = "\uE722", ["show_desktop"] = "\uE7F4",
        ["task_view"] = "\uE7C4", ["game_bar"] = "\uE7FC", ["clipboard_history"] = "\uE77F", ["emoji"] = "\uE76E",
        ["copy"] = "\uE8C8", ["paste"] = "\uE77F", ["undo"] = "\uE7A7", ["save"] = "\uE74E",
    };

    readonly AgentLink _link = AgentLink.Instance;
    readonly List<Item> _items = new();
    Dictionary<string, string> _keyNames = new();
    List<Suggestion> _installed = new();
    bool _loaded, _fetched, _stale, _reload;
    string? _selected;
    DispatcherQueueTimer? _save;

    public ShortcutsPage()
    {
        InitializeComponent();
        Board.Rows = 0;            // as many rows as the keys need
        Board.CellHeight = 112;
        Board.CanResize = false;
        Board.Accent = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["AccentFillColorDefaultBrush"];
        Board.ChipFill = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["SolidBackgroundFillColorBaseBrush"];
        Board.ChipLine = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["CardStrokeColorDefaultBrush"];
        Board.ChipText = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["TextFillColorPrimaryBrush"];
        Board.Radius = 8;
        Board.Committed += order =>
        {
            var byId = _items.ToDictionary(i => i.Id);
            var moved = order.Select(o => byId[o.Key]).ToList();
            _items.Clear();
            _items.AddRange(moved);
            Refresh();
            QueueSave();
        };
        Board.Removed += id =>
        {
            _items.RemoveAll(i => i.Id == id);
            if (_selected == id) _selected = null;
            Refresh();
            QueueSave();
        };
        Board.Clicked += id => { _selected = id; ShowEditor(); };
        Board.PointerReleased += (_, _) => { if (_stale) DispatcherQueue.TryEnqueue(RefreshBoard); };
        Loaded += (_, _) =>
        {
            _link.Reply += OnReply;
            _link.StateChanged += Fetch;
            AppCatalog.Changed += RefreshBoard;
            AppCatalog.Ensure();
            Fetch();
        };
        Unloaded += (_, _) =>
        {
            _link.Reply -= OnReply;
            _link.StateChanged -= Fetch;
            AppCatalog.Changed -= RefreshBoard;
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
            case "launcher" when _loaded && _save?.IsRunning != true && !Board.Busy:
                // Changed on a phone (or saved from here): take the new list, unless something here isn't saved yet.
                _reload = true;
                _ = _link.Command("get_apps");
                break;
            case "apps_full" when !_loaded || (_reload && _save?.IsRunning != true && !Board.Busy):
                _reload = false;
                if (_loaded && JsonNode.DeepEquals(Build(), msg["items"])) break;
                int at = _items.FindIndex(i => i.Id == _selected);
                _items.Clear();
                _loaded = true;
                foreach (var a in msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>())
                    Add(a["name"]?.ToString() ?? "", a["app"]?.ToString(), a["action"]?.ToString(), a["run"]?.ToString(), save: false, raw: a);
                _selected = at >= 0 && at < _items.Count ? _items[at].Id : null;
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
            case "result" when msg["action"]?.ToString() == "set_apps":
                bool ok = msg["ok"]?.GetValue<bool>() == true;
                SavedText.Text = ok ? "Saved. Your phone has the new keys." : $"Couldn't save: {msg["message"]}";
                if (ok)
                {
                    foreach (var it in _items) AppCatalog.Retry(it.IconKey);   // new files and folders can be asked for now
                    AppCatalog.Refresh();                                       // so the Home preview shows the new keys
                    RefreshBoard();
                }
                break;
        }
    }

    // ------------------------------------------------------------------ adding

    static string ShortName(string name)
    {
        var n = Regex.Replace(name, @"\s*\(.*?\)$", "");
        if (n.Split(' ', StringSplitOptions.RemoveEmptyEntries).Length > 1) n = Regex.Replace(n, @"^(Adobe|Google|Microsoft)\s+(?=\S)", "");
        n = Regex.Replace(n, @"\s+(20\d\d|\d+(\.\d+)+)$", "").Trim();
        return (n.Length > 0 ? n : name).Length > 40 ? (n.Length > 0 ? n : name)[..40] : (n.Length > 0 ? n : name);
    }

    void Add(string name, string? app, string? action, string? run, bool save = true, JsonObject? raw = null)
    {
        if (_items.Count >= Max) { SavedText.Text = $"The dock holds up to {Max} keys."; return; }
        var it = new Item { App = app, Action = action, Raw = (JsonObject?)raw?.DeepClone() };
        it.Name.Text = name;
        it.Name.TextChanged += (_, _) => { QueueSave(); RefreshBoard(); };
        if (app == null && action == null && !it.Own)
        {
            it.Run = new TextBox { Header = "Opens", Text = run ?? "", PlaceholderText = @"C:\Users\you\Downloads, notepad.exe or https://…" };
            it.Run.TextChanged += (_, _) => { QueueSave(); RefreshBoard(); };
        }
        _items.Add(it);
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
        _selected = _items[^1].Id;
        Refresh();
    }

    void OnAddOther(object sender, RoutedEventArgs e)
    {
        Add("", null, null, "", save: false);
        _selected = _items[^1].Id;
        Refresh();
        _items[^1].Name.Focus(FocusState.Programmatic);
    }

    // ------------------------------------------------------------------ the keys

    void Refresh()
    {
        RefreshBoard();
        ShowEditor();
        EmptyText.Visibility = _items.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Search.IsEnabled = KeyButton.IsEnabled = _items.Count < Max;
    }

    /// <summary>Redraws the keys (not while one is being dragged: that waits for the drop).</summary>
    void RefreshBoard()
    {
        if (Board.Busy) { _stale = true; return; }
        _stale = false;
        Board.Cols = Math.Clamp((int)_link.Num("layout", "appColumns", 6), 3, 8);
        Board.SetItems(_items.Select(it => new BoardItem(it.Id, 1, 1, KeyFace(it))).ToList());
        Board.Selected = _selected;
    }

    FrameworkElement Glyph(Item it, double size) =>
        it.Own ? new FontIcon { Glyph = "\uE945", FontSize = size * 0.8 }
        : it.Action != null ? new FontIcon { Glyph = KeyGlyphs.GetValueOrDefault(it.Action, "\uE765"), FontSize = size * 0.8 }
        : AppCatalog.Icon(it.IconKey) is { } bmp ? new Image { Source = bmp, Width = size, Height = size }
        : new FontIcon { Glyph = it.Run?.Text.Contains("://") == true ? "\uE774" : "\uE8A5", FontSize = size * 0.8 };

    FrameworkElement KeyFace(Item it)
    {
        var col = new StackPanel { Spacing = 10, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center };
        var icon = Glyph(it, 40);
        icon.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(icon);
        var name = it.Name.Text.Trim();
        col.Children.Add(new TextBlock
        {
            Text = name.Length > 0 ? name : "Untitled",
            Foreground = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources[name.Length > 0 ? "TextFillColorPrimaryBrush" : "TextFillColorTertiaryBrush"],
            TextTrimming = TextTrimming.CharacterEllipsis, TextAlignment = TextAlignment.Center, MaxWidth = 140,
            HorizontalAlignment = HorizontalAlignment.Center,
        });
        var face = new Grid
        {
            Background = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"],
            BorderBrush = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["CardStrokeColorDefaultBrush"],
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(8),
        };
        face.Children.Add(col);
        AutomationProperties.SetName(face, name);
        return face;
    }

    /// <summary>The details of the key you clicked: its name, what it opens, and buttons to move or remove it without dragging.</summary>
    void ShowEditor()
    {
        EmptyGrid(EditorGrid);
        int index = _items.FindIndex(i => i.Id == _selected);
        if (index < 0) { Editor.Visibility = Visibility.Collapsed; Board.Selected = null; return; }
        var it = _items[index];
        Editor.Visibility = Visibility.Visible;
        Board.Selected = it.Id;
        EditorGrid.ColumnDefinitions.Clear();
        EditorGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(48) });
        EditorGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(220) });
        EditorGrid.ColumnDefinitions.Add(new ColumnDefinition());
        EditorGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var icon = Glyph(it, 36);
        icon.VerticalAlignment = VerticalAlignment.Bottom;
        icon.Margin = new Thickness(0, 0, 0, 2);
        EditorGrid.Children.Add(icon);

        Detached(it.Name);
        Grid.SetColumn(it.Name, 1);
        EditorGrid.Children.Add(it.Name);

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
                Text = it.Own ? "Your own key. Change what it does on the phone: hold a key on the Apps page, then tap this one." : it.App != null ? "App on this PC" : $"Key · {_keyNames.GetValueOrDefault(it.Action!, it.Action!)}",
                Foreground = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
                VerticalAlignment = VerticalAlignment.Bottom, Margin = new Thickness(0, 0, 0, 6), TextWrapping = TextWrapping.Wrap,
            };
        }
        Grid.SetColumn(detail, 2);
        EditorGrid.Children.Add(detail);

        var tools = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Bottom };
        var label = it.Name.Text.Length > 0 ? it.Name.Text : "this key";
        tools.Children.Add(Tool("\uE76B", $"Move {label} earlier", index > 0, () => Move(index, index - 1)));
        tools.Children.Add(Tool("\uE76C", $"Move {label} later", index < _items.Count - 1, () => Move(index, index + 1)));
        tools.Children.Add(Tool("\uE74D", $"Remove {label}", true, () => { _items.Remove(it); _selected = null; Refresh(); QueueSave(); }));
        tools.Children.Add(Tool("\uE711", "Close", true, () => { _selected = null; ShowEditor(); }));
        Grid.SetColumn(tools, 3);
        EditorGrid.Children.Add(tools);
    }

    static Button Tool(string glyph, string label, bool enabled, Action click)
    {
        var b = new Button { Content = new FontIcon { Glyph = glyph, FontSize = 14 }, Height = 32, IsEnabled = enabled };
        AutomationProperties.SetName(b, label);
        ToolTipService.SetToolTip(b, label);
        b.Click += (_, _) => click();
        return b;
    }

    static void EmptyGrid(Panel p)
    {
        foreach (var c in p.Children.OfType<Panel>()) EmptyGrid(c);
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

    void Save() => _ = _link.Command("set_apps", new JsonObject { ["apps"] = Build() });

    JsonArray Build()
    {
        var apps = new JsonArray();
        foreach (var it in _items)
        {
            var name = it.Name.Text.Trim();
            var key = (JsonObject?)it.Raw?.DeepClone() ?? new JsonObject();
            if (name.Length > 0) key["name"] = name;
            if (it.Own) { apps.Add((JsonNode)key); continue; }
            if (it.App != null && name.Length > 0) key["app"] = it.App;
            else if (it.Action != null) key["action"] = it.Action;
            else if (it.Run != null && name.Length > 0 && it.Run.Text.Trim().Length > 0) key["run"] = it.Run.Text.Trim();
            else continue;
            apps.Add((JsonNode)key);
        }
        return apps;
    }
}
