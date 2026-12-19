using System.Diagnostics;
using System.Reflection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using PcDock.Services;

namespace PcDock.Pages;

public sealed partial class AboutPage : Page
{
    public AboutPage()
    {
        InitializeComponent();
        var app = Assembly.GetExecutingAssembly().GetName().Version;
        var agent = AgentLink.Instance.Welcome?["version"]?.ToString();
        VersionText.Text = $"App {app?.ToString(3)}" + (agent != null ? $" · Agent {agent}" : "");
    }

    void OnGitHub(object sender, RoutedEventArgs e) =>
        Process.Start(new ProcessStartInfo("https://github.com/namishkashyap/pc-dock") { UseShellExecute = true });
}
