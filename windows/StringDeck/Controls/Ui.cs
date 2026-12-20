using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace StringDeck.Controls;

static class Ui
{
    /// <summary>Preview beside the settings on wide windows; above them on narrow ones.</summary>
    public static void SplitPreview(Page page, ColumnDefinition column, FrameworkElement pane, FrameworkElement inline, double width = 460)
    {
        page.SizeChanged += (_, e) =>
        {
            bool wide = e.NewSize.Width >= 1080;
            column.Width = new GridLength(wide ? width : 0);
            pane.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
            inline.Visibility = wide ? Visibility.Collapsed : Visibility.Visible;
        };
    }

    public static string Hex(Color c) => $"#{c.R:X2}{c.G:X2}{c.B:X2}";

    /// <summary>A button showing a colour and its hex value; it opens a colour picker.</summary>
    public sealed class ColorButton
    {
        public Button Button { get; }
        readonly Border _swatch = new() { Width = 22, Height = 22, CornerRadius = new CornerRadius(4), BorderThickness = new Thickness(1) };
        readonly TextBlock _hex = new() { VerticalAlignment = VerticalAlignment.Center, FontFamily = new FontFamily("Cascadia Mono,Consolas") };
        readonly ColorPicker _picker = new()
        {
            IsAlphaEnabled = false,
            IsMoreButtonVisible = false,
            IsColorChannelTextInputVisible = false,
            IsHexInputVisible = true,
            ColorSpectrumShape = ColorSpectrumShape.Box,
        };
        bool _setting;
        public event Action<string>? Picked;

        public ColorButton(Button? existing = null, string name = "Colour")
        {
            Button = existing ?? new Button { Style = (Style)Application.Current.Resources["ColorSwatchButtonStyle"] };
            _swatch.BorderBrush = (Brush)Application.Current.Resources["ControlStrokeColorDefaultBrush"];
            var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
            row.Children.Add(_swatch);
            row.Children.Add(_hex);
            Button.Content = row;
            AutomationProperties.SetName(Button, name);
            Button.Flyout = new Flyout { Content = _picker };
            _picker.ColorChanged += (_, e) =>
            {
                if (_setting) return;
                var hex = Hex(e.NewColor);
                Show(hex);
                Picked?.Invoke(hex);
            };
        }

        public void Set(string hex)
        {
            Show(hex);
            var c = PhonePreview.Parse(hex);
            if (_picker.Color != c)
            {
                _setting = true;
                _picker.Color = c;
                _setting = false;
            }
        }

        void Show(string hex)
        {
            _swatch.Background = new SolidColorBrush(PhonePreview.Parse(hex));
            _hex.Text = hex.ToUpperInvariant();
        }
    }
}
