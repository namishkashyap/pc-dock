using System.Text.Json.Nodes;
using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using StringDeck.Controls;
using StringDeck.Services;

namespace StringDeck.Pages;

public sealed partial class AppearancePage : Page
{
    static readonly (string key, string name, string description)[] ColorTokens =
    {
        ("accent", "Accent", "Selected items, graphs and buttons that are switched on"),
        ("accent2", "Second accent", "Where graphs and bars fade to, upload speed, and the aurora's second glow"),
        ("onAccent", "Text on accent", "Labels on accent-coloured buttons"),
        ("background", "Background", "Behind everything"),
        ("surface", "Side menu", "The navigation rail"),
        ("tile", "Cards and buttons", "Readout cards and button fills"),
        ("line", "Outlines", "Card edges, dividers and empty meter tracks"),
        ("text", "Text", "Values and headings"),
        ("textMuted", "Secondary text", "Labels and details"),
        ("textFaint", "Faint text", "Hints and readings while offline"),
        ("warm", "Warm", "Temperatures past the warm limit"),
        ("hot", "Hot", "Temperatures past the hot limit"),
    };

    readonly AgentLink _link = AgentLink.Instance;
    readonly Dictionary<string, Ui.ColorButton> _colorButtons = new();
    readonly Ui.ColorButton _gradient;
    bool _loading;

    public AppearancePage()
    {
        InitializeComponent();
        Ui.SplitPreview(this, PreviewColumn, PreviewPane, InlinePreview);

        foreach (var (key, name, description) in ColorTokens)
        {
            var button = new Ui.ColorButton(name: name);
            button.Picked += hex => _link.SetColor(key, hex, stopFollowingWindows: key == "accent");
            _colorButtons[key] = button;
            ColorsExpander.Items.Add(new SettingsCard { Header = name, Description = description, Content = button.Button });
        }
        _gradient = new Ui.ColorButton(GradientButton, "Gradient bottom colour");
        _gradient.Picked += hex => _link.Set("theme", "gradientTo", hex);

        Loaded += (_, _) =>
        {
            _link.DockChanged += Load;
            _link.Reply += OnReply;
            BuildPresets();
            Load();
        };
        Unloaded += (_, _) =>
        {
            _link.DockChanged -= Load;
            _link.Reply -= OnReply;
        };
    }

    void OnReply(JsonObject msg)
    {
        if (msg["type"]?.ToString() == "presets") BuildPresets();
    }

    void BuildPresets()
    {
        var presets = _link.Presets;
        if (presets == null || PresetGrid.Items.Count > 0) { SelectPreset(); return; }
        foreach (var (name, node) in presets)
        {
            var c = node!.AsObject();
            Brush Br(string k) => new SolidColorBrush(PhonePreview.Parse(c[k]?.ToString() ?? "#808080"));

            // A tiny dock: rail, a card with a reading and an accent meter.
            var scene = new Grid { Width = 136, Height = 76, CornerRadius = new CornerRadius(6), Background = Br("background"),
                BorderBrush = Br("line"), BorderThickness = new Thickness(1) };
            scene.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(22) });
            scene.ColumnDefinitions.Add(new ColumnDefinition());
            scene.Children.Add(new Border { Background = Br("surface") });
            var card = new Border
            {
                Background = Br("tile"), BorderBrush = Br("line"), BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(4), Margin = new Thickness(8), Padding = new Thickness(8, 6, 8, 6),
            };
            var inner = new StackPanel { Spacing = 5 };
            inner.Children.Add(new TextBlock { Text = "62°", FontSize = 18, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold, Foreground = Br("text"), IsTextScaleFactorEnabled = false });
            var track = new Grid { Height = 3, Background = Br("line"), CornerRadius = new CornerRadius(1.5) };
            track.Children.Add(new Border { Background = Br("accent"), Width = 46, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(1.5) });
            inner.Children.Add(track);
            card.Child = inner;
            Grid.SetColumn(card, 1);
            scene.Children.Add(card);

            var item = new StackPanel { Spacing = 6, Padding = new Thickness(4), Tag = name };
            item.Children.Add(scene);
            item.Children.Add(new TextBlock { Text = name, Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"] });
            AutomationProperties.SetName(item, $"{name} theme");
            PresetGrid.Items.Add(item);
        }
        SelectPreset();
    }

    void SelectPreset()
    {
        _loading = true;
        var current = _link.Str("theme", "preset");
        PresetGrid.SelectedItem = PresetGrid.Items.OfType<FrameworkElement>().FirstOrDefault(i => (string)i.Tag == current);
        _loading = false;
    }

    void Load()
    {
        if (_link.Dock.Count == 0) return;
        _loading = true;
        SelectPreset();
        _loading = true;
        WindowsAccent.IsOn = _link.Bool("theme", "accentFromWindows");
        foreach (var (key, button) in _colorButtons) button.Set(_link.Color(key));
        var style = _link.Str("theme", "backgroundStyle", "solid");
        var gradient = style == "gradient";
        BackgroundStyle.SelectedIndex = style switch { "gradient" => 1, "aurora" => 2, _ => 0 };
        GradientCard.IsEnabled = gradient;
        _gradient.Set(_link.Str("theme", "gradientTo", "#000000"));
        RadiusSlider.Value = _link.Num("theme", "radius", 8);
        RadiusText.Text = $"{RadiusSlider.Value:0}";
        FontBox.SelectedIndex = _link.Str("theme", "font") == "plex" ? 1 : 0;
        MonoNumbers.IsOn = _link.Bool("theme", "monoNumbers");
        var digits = _link.Str("theme", "digits", "lcd");
        DigitsBox.SelectedIndex = digits switch { "dots" => 1, "pixel" => 2, "clean" => 3, _ => 0 };
        MonoCard.IsEnabled = digits == "clean";
        ScaleSlider.Value = Math.Round(_link.Num("theme", "fontScale", 1) * 100);
        ScaleText.Text = $"{ScaleSlider.Value:0}%";
        _loading = false;
    }

    void OnPresetChosen(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || PresetGrid.SelectedItem is not FrameworkElement item) return;
        _ = _link.Command("apply_preset", new JsonObject { ["name"] = (string)item.Tag });
    }

    void OnWindowsAccent(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("theme", "accentFromWindows", WindowsAccent.IsOn);
    }

    void OnBackgroundStyle(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || BackgroundStyle.SelectedItem is not ComboBoxItem item) return;
        _link.Set("theme", "backgroundStyle", (string)item.Tag);
    }

    void OnRadius(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (RadiusText != null) RadiusText.Text = $"{e.NewValue:0}";
        if (!_loading) _link.Set("theme", "radius", (int)e.NewValue);
    }

    void OnFont(object sender, SelectionChangedEventArgs e)
    {
        if (_loading || FontBox.SelectedItem is not ComboBoxItem item) return;
        _link.Set("theme", "font", (string)item.Tag);
    }

    void OnDigits(object sender, SelectionChangedEventArgs e)
    {
        if (DigitsBox.SelectedItem is not ComboBoxItem item) return;
        MonoCard.IsEnabled = (string)item.Tag == "clean";
        if (!_loading) _link.Set("theme", "digits", (string)item.Tag);
    }

    void OnMonoNumbers(object sender, RoutedEventArgs e)
    {
        if (!_loading) _link.Set("theme", "monoNumbers", MonoNumbers.IsOn);
    }

    void OnScale(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (ScaleText != null) ScaleText.Text = $"{e.NewValue:0}%";
        if (!_loading) _link.Set("theme", "fontScale", Math.Round(e.NewValue / 100, 2));
    }

    async void OnReset(object sender, RoutedEventArgs e)
    {
        ResetFlyout.Hide();
        await _link.Command("reset_dock");
    }
}
