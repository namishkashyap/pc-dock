using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using StringDeck.Pages;
using StringDeck.Services;

namespace StringDeck;

public sealed partial class MainWindow : Window
{
    readonly AgentLink _link = AgentLink.Instance;

    public MainWindow()
    {
        InitializeComponent();
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Assets", "StringDeck.ico"));
        AppWindow.TitleBar.PreferredHeightOption = TitleBarHeightOption.Tall;

        var scale = GetDpiScale();
        var work = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary).WorkArea;
        AppWindow.Resize(new Windows.Graphics.SizeInt32(
            Math.Min((int)(1460 * scale), (int)(work.Width * 0.92)),
            Math.Min((int)(900 * scale), (int)(work.Height * 0.92))));
        if (AppWindow.Presenter is OverlappedPresenter p)
        {
            p.PreferredMinimumWidth = (int)(760 * scale);
            p.PreferredMinimumHeight = (int)(560 * scale);
        }
        CenterOnScreen();

        _link.StateChanged += UpdateStatus;
        _link.PhonesChanged += UpdateStatus;
        _link.Start(DispatcherQueue);
        // Closing ends this app only; the agent keeps the phone connected unless you turned that off.
        AppWindow.Closing += (_, _) => _link.OnAppClosing();
        UpdateStatus();

        Nav.SelectedItem = Nav.MenuItems[0];
    }

    double GetDpiScale()
    {
        var hwnd = WinRT.Interop.WindowNative.GetWindowHandle(this);
        return GetDpiForWindow(hwnd) / 96.0;
    }

    [System.Runtime.InteropServices.DllImport("user32.dll")]
    static extern uint GetDpiForWindow(IntPtr hwnd);

    void CenterOnScreen()
    {
        var area = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary).WorkArea;
        var size = AppWindow.Size;
        AppWindow.Move(new Windows.Graphics.PointInt32(area.X + (area.Width - size.Width) / 2, area.Y + (area.Height - size.Height) / 2));
    }

    void OnPaneToggleRequested(TitleBar sender, object args) => Nav.IsPaneOpen = !Nav.IsPaneOpen;

    void OnNavSelectionChanged(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        var tag = (args.SelectedItem as NavigationViewItem)?.Tag as string;
        Type page = tag switch
        {
            "appearance" => typeof(AppearancePage),
            "layout" => typeof(LayoutPage),
            "apps" or "shortcuts" => typeof(ShortcutsPage),
            "behavior" => typeof(BehaviorPage),
            "about" => typeof(AboutPage),
            _ => typeof(OverviewPage),
        };
        if (ContentFrame.CurrentSourcePageType != page)
            ContentFrame.Navigate(page, null, new EntranceNavigationTransitionInfo());
    }

    public void GoTo(string tag)
    {
        foreach (var item in Nav.MenuItems.Concat(Nav.FooterMenuItems).OfType<NavigationViewItem>())
            if ((item.Tag as string) == tag) Nav.SelectedItem = item;
    }

    void UpdateStatus()
    {
        var phones = _link.Phones.Count;
        (string text, string brush) = _link.State switch
        {
            LinkState.Live => (phones switch
            {
                0 => "Agent running · no phone connected",
                1 => "Agent running · 1 phone connected",
                _ => $"Agent running · {phones} phones connected",
            }, phones > 0 ? "SystemFillColorSuccessBrush" : "SystemFillColorAttentionBrush"),
            LinkState.Starting => ("Starting the agent…", "SystemFillColorCautionBrush"),
            LinkState.NoAgentFolder => ("Agent folder not found", "SystemFillColorCriticalBrush"),
            LinkState.AgentStopped => ("Agent isn't running", "SystemFillColorCriticalBrush"),
            _ => ("Looking for the agent…", "SystemFillColorCautionBrush"),
        };
        StatusText.Text = text;
        StatusDot.Fill = (Brush)Application.Current.Resources[brush];
    }
}
