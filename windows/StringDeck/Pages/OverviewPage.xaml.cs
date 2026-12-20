using System.Globalization;
using System.Text.Json.Nodes;
using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using StringDeck.Services;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage.Pickers;

namespace StringDeck.Pages;

public sealed partial class OverviewPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    readonly TextBlock[] _statValues = new TextBlock[4];
    readonly TextBlock[] _statDetails = new TextBlock[4];

    public OverviewPage()
    {
        InitializeComponent();
        BuildStatTiles();
        Loaded += (_, _) =>
        {
            _link.StateChanged += Refresh;
            _link.PhonesChanged += RefreshPhones;
            _link.StatsChanged += RefreshStats;
            Refresh();
            RefreshPhones();
            RefreshStats();
        };
        Unloaded += (_, _) =>
        {
            _link.StateChanged -= Refresh;
            _link.PhonesChanged -= RefreshPhones;
            _link.StatsChanged -= RefreshStats;
        };
        SizeChanged += (_, e) =>
        {
            // Stack the two cards on narrow windows.
            bool narrow = e.NewSize.Width < 1000;
            TopGrid.ColumnDefinitions[1].Width = narrow ? new GridLength(0) : new GridLength(7, GridUnitType.Star);
            TopGrid.ColumnSpacing = narrow ? 0 : 16;
            Grid.SetColumn(PreviewCard, narrow ? 0 : 1);
            Grid.SetRow(PreviewCard, narrow ? 1 : 0);
        };
    }

    void Refresh()
    {
        CodeText.Text = _link.PairCode.Length == 6 ? _link.PairCode : "––––––";
        var live = _link.State == LinkState.Live;
        CopyButton.IsEnabled = NewCodeButton.IsEnabled = live;
        var addresses = (_link.Welcome?["addresses"] as JsonArray)?.Select(a => $"{a} : {_link.Port}").ToList() ?? new();
        AddressText.Text = addresses.Count > 0 ? string.Join("\n", addresses) : "—";
        UsbText.Text = $"adb reverse tcp:{_link.Port} tcp:{_link.Port}, then connect the phone to 127.0.0.1";

        StatusAction.Visibility = Visibility.Collapsed;
        switch (_link.State)
        {
            case LinkState.Live:
                Status.Severity = InfoBarSeverity.Success;
                Status.Title = "The agent is running";
                Status.Message = "Changes you make here reach your phone straight away.";
                break;
            case LinkState.Starting:
                Status.Severity = InfoBarSeverity.Informational;
                Status.Title = "Starting the agent";
                Status.Message = "The first start sets up Python and can take a minute.";
                break;
            case LinkState.NoAgentFolder:
                Status.Severity = InfoBarSeverity.Error;
                Status.Title = "Can't find the agent";
                Status.Message = "Choose the agent folder from your String Deck download (it contains run.py).";
                StatusAction.Content = "Choose folder";
                StatusAction.Visibility = Visibility.Visible;
                break;
            case LinkState.AgentStopped:
                Status.Severity = InfoBarSeverity.Warning;
                Status.Title = "The agent isn't running";
                Status.Message = "Your phone can't reach this PC until it runs. " + (_link.LastError ?? "");
                StatusAction.Content = "Start agent";
                StatusAction.Visibility = Visibility.Visible;
                break;
            default:
                Status.Severity = InfoBarSeverity.Informational;
                Status.Title = "Looking for the agent";
                Status.Message = "";
                break;
        }
    }

    void RefreshPhones()
    {
        PhoneList.Children.Clear();
        if (_link.Phones.Count == 0)
        {
            PhoneList.Children.Add(new SettingsCard
            {
                Header = "No phone connected",
                Description = "Open String Deck on your phone. It finds this PC when both are on the same Wi-Fi.",
                HeaderIcon = new FontIcon { Glyph = "\uE8EA" },
            });
            return;
        }
        foreach (var p in _link.Phones.OfType<JsonObject>())
        {
            var app = p["app"]?.ToString() ?? "";
            var since = DateTimeOffset.FromUnixTimeSeconds((long)AgentLink.StatNum(p["since"]));
            PhoneList.Children.Add(new SettingsCard
            {
                Header = app.StartsWith("stringdeck-android") ? "Android phone" : app,
                Description = $"{p["ip"]} · connected {Ago(since)}",
                HeaderIcon = new FontIcon { Glyph = "\uE8EA" },
                Content = new TextBlock { Text = "Connected", Foreground = (Brush)Application.Current.Resources["SystemFillColorSuccessBrush"] },
            });
        }
    }

    static string Ago(DateTimeOffset t)
    {
        var d = DateTimeOffset.Now - t;
        if (d.TotalMinutes < 1) return "just now";
        if (d.TotalHours < 1) return $"{(int)d.TotalMinutes} min ago";
        if (d.TotalDays < 1) return $"{(int)d.TotalHours} h ago";
        return t.LocalDateTime.ToString("d MMM, HH:mm");
    }

    void BuildStatTiles()
    {
        string[] labels = { "Processor", "Graphics", "Memory", "Up time" };
        for (int i = 0; i < 4; i++)
        {
            StatsGrid.ColumnDefinitions.Add(new ColumnDefinition());
            var stack = new StackPanel { Spacing = 2 };
            stack.Children.Add(new TextBlock { Text = labels[i], Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"], Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"] });
            _statValues[i] = new TextBlock { Text = "—", Style = (Style)Application.Current.Resources["SubtitleTextBlockStyle"] };
            _statDetails[i] = new TextBlock { Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"], Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"], TextTrimming = TextTrimming.CharacterEllipsis };
            stack.Children.Add(_statValues[i]);
            stack.Children.Add(_statDetails[i]);
            var card = new Border { Style = (Style)Application.Current.Resources["CardStyle"], Child = stack, Padding = new Thickness(16) };
            Grid.SetColumn(card, i);
            StatsGrid.Children.Add(card);
        }
    }

    void RefreshStats()
    {
        var s = _link.Stats;
        var w = _link.Welcome;
        if (s == null) return;
        var ci = CultureInfo.InvariantCulture;
        double N(string a, string b) => AgentLink.StatNum(s[a]?[b]);

        var cpuTemp = N("cpu", "temp");
        _statValues[0].Text = double.IsNaN(cpuTemp) ? $"{Math.Round(N("cpu", "load"))}% load" : $"{Math.Round(cpuTemp)} °C · {Math.Round(N("cpu", "load"))}%";
        _statDetails[0].Text = (w?["cpu"]?.ToString() ?? "").Replace("(R)", "").Replace("(TM)", "");

        var gpuTemp = N("gpu", "temp");
        _statValues[1].Text = s["gpu"] == null ? "—" : $"{(double.IsNaN(gpuTemp) ? "—" : Math.Round(gpuTemp).ToString(ci))} °C · {Math.Round(N("gpu", "load"))}%";
        _statDetails[1].Text = s["gpu"]?["name"]?.ToString() ?? "";

        _statValues[2].Text = $"{(N("mem", "used") / 1073741824).ToString("0.0", ci)} GB";
        _statDetails[2].Text = $"of {(N("mem", "total") / 1073741824).ToString("0.0", ci)} GB";

        var up = TimeSpan.FromSeconds(AgentLink.StatNum(s["uptime"]));
        _statValues[3].Text = up.TotalDays >= 1 ? $"{(int)up.TotalDays}d {up.Hours}h" : $"{up.Hours}h {up.Minutes}m";
        _statDetails[3].Text = w?["os"]?.ToString() ?? "";
    }

    async void OnStatusAction(object sender, RoutedEventArgs e)
    {
        if (_link.State == LinkState.NoAgentFolder)
        {
            var picker = new FolderPicker();
            picker.FileTypeFilter.Add("*");
            WinRT.Interop.InitializeWithWindow.Initialize(picker, WinRT.Interop.WindowNative.GetWindowHandle(App.Window));
            var folder = await picker.PickSingleFolderAsync();
            if (folder != null && !_link.SetAgentDir(folder.Path))
            {
                Status.Message = "That folder doesn't contain run.py. Pick the \"agent\" folder.";
            }
        }
        else
        {
            _link.StartAgent();
        }
    }

    void OnCopy(object sender, RoutedEventArgs e)
    {
        var data = new DataPackage();
        data.SetText(_link.PairCode);
        Clipboard.SetContent(data);
    }

    async void OnNewCode(object sender, RoutedEventArgs e)
    {
        NewCodeFlyout.Hide();
        await _link.Command("new_pair_code");
    }

    void OnGoAppearance(object sender, RoutedEventArgs e) => App.Window?.GoTo("appearance");
    void OnGoLayout(object sender, RoutedEventArgs e) => App.Window?.GoTo("layout");
}
