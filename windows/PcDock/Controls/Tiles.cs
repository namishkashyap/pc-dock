using System.Text.Json.Nodes;
using PcDock.Services;

namespace PcDock.Controls;

/// <summary>The Home tiles: which ones exist, their names, the default layout, and reading and saving them.</summary>
public static class Tiles
{
    public static readonly (string Id, string Name, string Hint)[] All =
    {
        ("hero", "Big reading", "The large number and its graph"),
        ("cpu", "CPU", "Load and temperature"),
        ("gpu", "GPU", "Temperature and load"),
        ("memory", "Memory", "Used of installed"),
        ("disk", "Disk", "Space used"),
        ("network", "Network", "Download and upload"),
        ("battery", "Battery", "Charge and power"),
        ("volume", "Volume", "Tap to mute"),
        ("uptime", "Up time", "Since the last restart"),
        ("pc", "This PC", "Name and connection"),
        ("clock", "Clock", "Time and date"),
        ("apps", "Apps", "Your first app keys"),
        ("actions", "Buttons", "Lock, media, sleep…"),
        ("media", "Now playing", "What this PC is playing, with controls"),
        ("assistant", "Assistant", "Talk to your PC: open apps, mute, ask how hot it is"),
    };

    public static readonly List<(string Id, int W, int H)> Default = new()
    {
        ("cpu", 1, 1), ("gpu", 1, 1), ("memory", 1, 1), ("disk", 1, 1), ("network", 1, 1), ("battery", 1, 1),
        ("media", 2, 2), ("assistant", 3, 2), ("actions", 1, 2), ("apps", 6, 1),
    };

    public static string Name(string id) => All.FirstOrDefault(t => t.Id == id).Name ?? id;
    public static int MinWidth(string id) => id is "apps" or "media" or "assistant" ? 2 : 1;

    public static int Cols(AgentLink l) => Math.Clamp((int)l.Num("layout", "gridCols", 6), 4, 6);
    public static int Rows(AgentLink l) => Math.Clamp((int)l.Num("layout", "gridRows", 4), 2, 4);

    public static List<(string Id, int W, int H)> Read(AgentLink l)
    {
        if (l.Dock["layout"]?["tiles"] is not JsonArray a) return Default.ToList();
        int cols = Cols(l), rows = Rows(l);
        var seen = new HashSet<string>();
        var list = new List<(string, int, int)>();
        foreach (var t in a.OfType<JsonObject>())
        {
            var id = t["id"]?.ToString() ?? "";
            if (!All.Any(x => x.Id == id) || !seen.Add(id)) continue;
            int w = t["w"] is JsonValue wv && wv.TryGetValue<int>(out var wi) ? wi : 1;
            int h = t["h"] is JsonValue hv && hv.TryGetValue<int>(out var hi) ? hi : 1;
            list.Add((id, Math.Clamp(w, MinWidth(id), cols), Math.Clamp(h, 1, rows)));
        }
        return list;
    }

    public static void Save(AgentLink l, IEnumerable<(string Id, int W, int H)> tiles) =>
        l.Set("layout", "tiles", new JsonArray(tiles.Select(t => (JsonNode)new JsonObject { ["id"] = t.Id, ["w"] = t.W, ["h"] = t.H }).ToArray()));

    /// <summary>Whether one more tile of this size has a free spot (it may shrink to fit, like on the phone).</summary>
    public static bool Fits(AgentLink l, List<(string Id, int W, int H)> tiles, int w, int h) =>
        DragBoard.Pack(tiles.Select(t => (t.W, t.H)).Append((w, h)), Cols(l), Rows(l))[^1] != null;
}
