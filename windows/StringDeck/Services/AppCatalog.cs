using System.Text.Json.Nodes;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Storage.Streams;

namespace StringDeck.Services;

/// <summary>The dock's app keys and their icons, fetched once from the agent and shared by every page.</summary>
public static class AppCatalog
{
    static readonly Dictionary<string, BitmapImage> Icons = new();
    static readonly HashSet<string> Asked = new();
    static bool _hooked, _fetched;

    public static List<JsonObject> Apps { get; private set; } = new();
    public static event Action? Changed;

    static AgentLink Link => AgentLink.Instance;

    /// <summary>Starts listening and asks for the app list as soon as the agent is connected.</summary>
    public static void Ensure()
    {
        if (!_hooked)
        {
            _hooked = true;
            Link.Reply += OnReply;
            Link.StateChanged += Fetch;
        }
        Fetch();
    }

    static void Fetch()
    {
        if (Link.State != LinkState.Live || _fetched) return;
        _fetched = true;
        _ = Link.Command("get_apps");
    }

    /// <summary>Ask again, e.g. after the list was saved.</summary>
    public static void Refresh()
    {
        _fetched = false;
        Fetch();
    }

    /// <summary>The icon key the agent knows an app by, or null for keys and links (they use a glyph).</summary>
    public static string? KeyOf(string? app, string? run) =>
        app != null ? "app:" + app
        : run is { Length: > 0 } r && !r.Contains("://") && !r.EndsWith(':') ? "run:" + r : null;

    public static string? KeyOf(JsonObject a) => KeyOf(a["app"]?.ToString(), a["run"]?.ToString());

    /// <summary>The icon if it has arrived; otherwise asks for it once and returns null (Changed fires when it lands).</summary>
    public static BitmapImage? Icon(string? key)
    {
        if (key == null) return null;
        if (Icons.TryGetValue(key, out var bmp)) return bmp;
        if (Link.State == LinkState.Live && Asked.Add(key)) _ = Link.Command("get_icon", new JsonObject { ["key"] = key });
        return null;
    }

    /// <summary>Forget that an icon was asked for, so a file added a moment ago can be asked again.</summary>
    public static void Retry(string? key)
    {
        if (key != null && !Icons.ContainsKey(key)) Asked.Remove(key);
    }

    static void OnReply(JsonObject msg)
    {
        switch (msg["type"]?.ToString())
        {
            case "apps_full":
                Apps = (msg["items"]?.AsArray().OfType<JsonObject>() ?? Enumerable.Empty<JsonObject>()).Select(a => (JsonObject)a.DeepClone()).ToList();
                Changed?.Invoke();
                break;
            case "icon":
                _ = Store(msg["key"]?.ToString(), msg["png"]?.ToString());
                break;
        }
    }

    static async Task Store(string? key, string? png)
    {
        if (key == null || png == null) return;
        try
        {
            using var stream = new InMemoryRandomAccessStream();
            using (var w = new DataWriter(stream.GetOutputStreamAt(0)))
            {
                w.WriteBytes(Convert.FromBase64String(png));
                await w.StoreAsync();
            }
            var bmp = new BitmapImage();
            await bmp.SetSourceAsync(stream);
            Icons[key] = bmp;
            Changed?.Invoke();
        }
        catch { }
    }
}
