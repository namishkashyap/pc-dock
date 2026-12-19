using Microsoft.UI.Xaml;

namespace PcDock;

public partial class App : Application
{
    public static MainWindow? Window { get; private set; }

    public App()
    {
        InitializeComponent();
        // Keep a note of what went wrong, so a crash can be fixed: %LOCALAPPDATA%\PCDock\crash.log
        UnhandledException += (_, e) =>
        {
            try
            {
                var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PCDock");
                Directory.CreateDirectory(dir);
                File.AppendAllText(Path.Combine(dir, "crash.log"), $"{DateTime.Now:u} {e.Exception}\n\n");
            }
            catch { }
        };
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
