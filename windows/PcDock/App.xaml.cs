using Microsoft.UI.Xaml;

namespace PcDock;

public partial class App : Application
{
    public static MainWindow? Window { get; private set; }

    public App()
    {
        InitializeComponent();
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        Window = new MainWindow();
        Window.Activate();
        // "PCDock.exe --page appearance" opens straight on a page (handy for shortcuts).
        var argv = Environment.GetCommandLineArgs();
        var i = Array.IndexOf(argv, "--page");
        if (i >= 0 && i + 1 < argv.Length) Window.GoTo(argv[i + 1]);
    }
}
