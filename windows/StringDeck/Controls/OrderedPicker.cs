using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace StringDeck.Controls;

/// <summary>
/// Choose items and put them in order: a checkbox per item plus Move up / Move down buttons
/// (works with mouse, touch and keyboard; no drag needed). Chosen items come first, in order.
/// </summary>
public sealed class OrderedPicker
{
    public StackPanel View { get; } = new() { Spacing = 2, Padding = new Thickness(56, 8, 16, 12) };
    public event Action<List<string>>? Changed;

    readonly List<(string id, string label)> _all;
    readonly int _max;
    List<string> _chosen = new();
    readonly TextBlock _hint = new() { Margin = new Thickness(0, 6, 0, 0) };

    public OrderedPicker(IEnumerable<(string id, string label)> all, int max)
    {
        _all = all.ToList();
        _max = max;
        _hint.Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"];
        _hint.Foreground = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["TextFillColorSecondaryBrush"];
    }

    public void Set(List<string> chosen)
    {
        if (chosen.SequenceEqual(_chosen) && View.Children.Count > 0) return;
        _chosen = chosen.Where(c => _all.Any(a => a.id == c)).ToList();
        Build();
    }

    void Build()
    {
        View.Children.Clear();
        var order = _chosen.Concat(_all.Select(a => a.id).Where(id => !_chosen.Contains(id))).ToList();
        foreach (var id in order)
        {
            var label = _all.First(a => a.id == id).label;
            bool on = _chosen.Contains(id);
            int pos = _chosen.IndexOf(id);

            var row = new Grid { MinHeight = 40 };
            row.ColumnDefinitions.Add(new ColumnDefinition());
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var box = new CheckBox { Content = on ? $"{pos + 1}.  {label}" : label, IsChecked = on, IsEnabled = on || _chosen.Count < _max };
            box.Click += (_, _) =>
            {
                if (box.IsChecked == true) _chosen.Add(id); else _chosen.Remove(id);
                Commit();
            };
            row.Children.Add(box);

            if (on)
            {
                var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4 };
                buttons.Children.Add(MoveButton("\uE70E", $"Move {label} up", pos > 0, () => Swap(pos, pos - 1)));
                buttons.Children.Add(MoveButton("\uE70D", $"Move {label} down", pos < _chosen.Count - 1, () => Swap(pos, pos + 1)));
                Grid.SetColumn(buttons, 1);
                row.Children.Add(buttons);
            }
            View.Children.Add(row);
        }
        _hint.Text = _chosen.Count >= _max ? $"That's the most that fit ({_max}). Untick one to choose another." : $"{_chosen.Count} of up to {_max} chosen.";
        View.Children.Add(_hint);
    }

    static Button MoveButton(string glyph, string name, bool enabled, Action click)
    {
        var b = new Button
        {
            Content = new FontIcon { Glyph = glyph, FontSize = 12 },
            IsEnabled = enabled,
            Width = 36, Height = 32, Padding = new Thickness(0),
        };
        AutomationProperties.SetName(b, name);
        ToolTipService.SetToolTip(b, name);
        b.Click += (_, _) => click();
        return b;
    }

    void Swap(int a, int b)
    {
        (_chosen[a], _chosen[b]) = (_chosen[b], _chosen[a]);
        Commit();
    }

    void Commit()
    {
        Build();
        Changed?.Invoke(new List<string>(_chosen));
    }
}
