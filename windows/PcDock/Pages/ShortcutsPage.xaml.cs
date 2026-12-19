using System.Text.Json.Nodes;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using PcDock.Services;
using Windows.Storage.Pickers;

namespace PcDock.Pages;

public sealed partial class ShortcutsPage : Page
{
    sealed class Row
    {
        public TextBox Name = new() { Header = "Name", PlaceholderText = "Downloads", MaxLength = 40 };
        public TextBox Run = new() { Header = "Opens", PlaceholderText = @"C:\Users\you\Downloads, notepad.exe or https://…" };
    }

    const int Max = 24;
    readonly AgentLink _link = AgentLink.Instance;
    readonly List<Row> _rows = new();
    DispatcherQueueTimer? _save;

    public ShortcutsPage()
    {
        InitializeComponent();
        Loaded += async (_, _) =>
        {
            _link.Reply += OnReply;
            await _link.Command("get_apps");
        };
        Unloaded += (_, _) =>
        {
            _link.Reply -= OnReply;
            if (_save?.IsRunning == true) { _save.Stop(); Save(); }
        };
    }

    void OnReply(JsonObject msg)
    {
        var type = msg["type"]?.ToString();
        if (type == "apps_full" && _rows.Count == 0)
        {
            foreach (var a in msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>())
                AddRow(a["name"]?.ToString() ?? "", a["run"]?.ToString() ?? "");
            Refresh();
        }
        else if (type == "result" && msg["action"]?.ToString() == "set_apps")
        {
            SavedText.Text = msg["ok"]?.GetValue<bool>() == true ? "Saved. Your phone has the new list." : $"Couldn't save: {msg["message"]}";
        }
    }

    void AddRow(string name, string run)
    {
        var row = new Row();
        row.Name.Text = name;
        row.Run.Text = run;
        row.Name.TextChanged += (_, _) => QueueSave();
        row.Run.TextChanged += (_, _) => QueueSave();
        _rows.Add(row);
    }

    void Refresh()
    {
        List.Children.Clear();
        for (int i = 0; i < _rows.Count; i++)
        {
            var row = _rows[i];
            var grid = new Grid { ColumnSpacing = 12 };
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(220) });
            grid.ColumnDefinitions.Add(new ColumnDefinition());
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            Detach(row.Name); Detach(row.Run);
            grid.Children.Add(row.Name);
            Grid.SetColumn(row.Run, 1);
            grid.Children.Add(row.Run);

            var browse = new Button { Content = "Browse…", VerticalAlignment = VerticalAlignment.Bottom };
            browse.Click += async (_, _) => await Browse(row);
            Grid.SetColumn(browse, 2);
            grid.Children.Add(browse);

            var remove = new Button { Content = new FontIcon { Glyph = "\uE74D", FontSize = 14 }, VerticalAlignment = VerticalAlignment.Bottom, Height = 32 };
            var label = $"Remove {(row.Name.Text.Length > 0 ? row.Name.Text : "this shortcut")}";
            AutomationProperties.SetName(remove, label);
            ToolTipService.SetToolTip(remove, label);
            remove.Click += (_, _) => { _rows.Remove(row); Refresh(); QueueSave(); };
            Grid.SetColumn(remove, 3);
            grid.Children.Add(remove);

            List.Children.Add(new Border { Style = (Style)Application.Current.Resources["CardStyle"], Padding = new Thickness(16, 12, 16, 14), Child = grid });
        }
        EmptyText.Visibility = _rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        AddButton.IsEnabled = _rows.Count < Max;
    }

    static void Detach(FrameworkElement e)
    {
        if (e.Parent is Panel p) p.Children.Remove(e);
    }

    void OnAdd(object sender, RoutedEventArgs e)
    {
        AddRow("", "");
        Refresh();
        _rows[^1].Name.Focus(FocusState.Programmatic);
    }

    async Task Browse(Row row)
    {
        var picker = new FileOpenPicker();
        picker.FileTypeFilter.Add("*");
        WinRT.Interop.InitializeWithWindow.Initialize(picker, WinRT.Interop.WindowNative.GetWindowHandle(App.Window));
        var file = await picker.PickSingleFileAsync();
        if (file == null) return;
        row.Run.Text = file.Path;
        if (row.Name.Text.Length == 0) row.Name.Text = Path.GetFileNameWithoutExtension(file.Path);
    }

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
        foreach (var r in _rows)
            if (r.Name.Text.Trim().Length > 0 && r.Run.Text.Trim().Length > 0)
                apps.Add((JsonNode)new JsonObject { ["name"] = r.Name.Text.Trim(), ["run"] = r.Run.Text.Trim() });
        _ = _link.Command("set_apps", new JsonObject { ["apps"] = apps });
    }
}
