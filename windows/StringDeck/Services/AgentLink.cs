using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Microsoft.UI.Dispatching;
using Microsoft.Win32;

namespace StringDeck.Services;

public enum LinkState { Searching, Starting, Live, NoAgentFolder, AgentStopped }

/// <summary>
/// The app's connection to the String Deck agent on this PC (ws://127.0.0.1, "admin" role).
/// It holds the latest PC info, dock config, stats and phone list, and sends changes back.
/// All events are raised on the UI thread.
/// </summary>
public sealed class AgentLink
{
    public static AgentLink Instance { get; } = new();

    public LinkState State { get; private set; } = LinkState.Searching;
    public string? AgentDir { get; private set; }
    public int Port { get; private set; } = 8765;
    public string PairCode { get; private set; } = "";
    public JsonObject? Welcome { get; private set; }
    public JsonObject Dock { get; private set; } = new();
    public JsonObject? Stats { get; private set; }
    public JsonArray Phones { get; private set; } = new();
    public JsonObject? Presets { get; private set; }
    public string? LastError { get; private set; }

    public event Action? StateChanged;
    public event Action? DockChanged;
    public event Action? StatsChanged;
    public event Action? PhonesChanged;
    public event Action<JsonObject>? Reply;   // results and data replies (apps_full, pair_code...)

    DispatcherQueue? _ui;
    ClientWebSocket? _ws;
    readonly SemaphoreSlim _sendLock = new(1, 1);
    int _nextId = 1;
    bool _startedAgent;
    bool _refused;   // the agent on the port said no to this app's code
    DateTime _startedAt;

    // Debounced dock edits: changes made within 60 ms go out as one patch.
    JsonObject _pending = new();

    static readonly string SettingsPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StringDeck", "app.json");

    public void Start(DispatcherQueue ui)
    {
        _ui = ui;
        MoveFromOldName();
        AgentDir = FindAgentDir();
        _ = Task.Run(RunAsync);
    }

    // ------------------------------------------------------------------ agent folder

    static string? FindAgentDir()
    {
        var env = Environment.GetEnvironmentVariable("STRINGDECK_AGENT");
        if (IsAgentDir(env)) return env;
        // Installed: the agent and its own Python sit next to the app, and win over a folder picked earlier.
        var bundled = Path.Combine(AppContext.BaseDirectory, "agent");
        if (IsAgentDir(bundled) && File.Exists(Path.Combine(bundled, "python", "pythonw.exe"))) return bundled;
        try
        {
            if (File.Exists(SettingsPath))
            {
                var saved = JsonNode.Parse(File.ReadAllText(SettingsPath))?["agentDir"]?.GetValue<string>();
                if (IsAgentDir(saved)) return saved;
            }
        }
        catch { }
        // Next to the app (release zip), or up the tree (running from the repo).
        for (var dir = new DirectoryInfo(AppContext.BaseDirectory); dir != null; dir = dir.Parent)
        {
            var candidate = Path.Combine(dir.FullName, "agent");
            if (IsAgentDir(candidate)) return candidate;
        }
        return null;
    }

    static bool IsAgentDir(string? dir) => !string.IsNullOrEmpty(dir) && File.Exists(Path.Combine(dir, "run.py"));

    public bool SetAgentDir(string dir)
    {
        if (!IsAgentDir(dir)) return false;
        AgentDir = dir;
        WriteSetting("agentDir", dir);
        _startedAgent = false;
        return true;
    }

    static readonly string RunningPath = Environment.GetEnvironmentVariable("STRINGDECK_RUNNING") ?? Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StringDeck", "agent.json");

    /// <summary>The agent that is running now, wherever it was installed: it writes its port and code to agent.json.</summary>
    bool ReadRunningAgent()
    {
        try
        {
            if (!File.Exists(RunningPath)) return false;
            var run = JsonNode.Parse(File.ReadAllText(RunningPath))!.AsObject();
            using (var p = Process.GetProcessById(run["pid"]!.GetValue<int>()))
                if (p.HasExited) return false;
            Port = run["port"]?.GetValue<int>() ?? 8765;
            PairCode = run["pair_code"]?.ToString() ?? "";
            return PairCode.Length > 0;
        }
        catch { return false; }
    }

    bool ReadAgentConfig()
    {
        if (ReadRunningAgent()) return true;
        if (AgentDir == null) return false;
        var path = Path.Combine(AgentDir, "config.json");
        if (!File.Exists(path)) return false;
        try
        {
            var cfg = JsonNode.Parse(File.ReadAllText(path))!.AsObject();
            Port = cfg["port"]?.GetValue<int>() ?? 8765;
            PairCode = cfg["pair_code"]?.ToString() ?? "";
            return PairCode.Length > 0;
        }
        catch { return false; }
    }

    // The installer brings its own Python in agent\python; a copy of the repo uses the .venv that start-agent.bat makes.
    string? PythonW => AgentDir == null ? null
        : File.Exists(Path.Combine(AgentDir, "python", "pythonw.exe")) ? Path.Combine(AgentDir, "python", "pythonw.exe")
        : Path.Combine(AgentDir, ".venv", "Scripts", "pythonw.exe");

    /// <summary>Starts the agent without a console window (or runs its setup script the first time).</summary>
    public bool StartAgent()
    {
        if (AgentDir == null) return false;
        _startedAgent = true;
        _startedAt = DateTime.UtcNow;
        try
        {
            if (File.Exists(PythonW))
            {
                // Outside this app's job, so closing the app doesn't take the agent (and the phone's connection) with it.
                if (!StartOutsideJob(PythonW!, "run.py", AgentDir))
                    Process.Start(new ProcessStartInfo(PythonW!, "run.py") { WorkingDirectory = AgentDir, UseShellExecute = false, CreateNoWindow = true });
            }
            else
            {
                // First run: start-agent.bat makes the Python environment, in a window so its progress is visible.
                Process.Start(new ProcessStartInfo(Path.Combine(AgentDir, "start-agent.bat")) { WorkingDirectory = AgentDir, UseShellExecute = true });
            }
            SetState(LinkState.Starting);
            return true;
        }
        catch (Exception e)
        {
            LastError = e.Message;
            return false;
        }
    }

    // Windows runs this app and what it starts in one job, and ends them together when the app closes.
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct StartupInfo
    {
        public int cb;
        public string? lpReserved, lpDesktop, lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2;
        public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct ProcessInformation { public IntPtr hProcess, hThread; public int dwProcessId, dwThreadId; }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool CreateProcessW(string? app, StringBuilder cmd, IntPtr pa, IntPtr ta, bool inherit, uint flags, IntPtr env,
                                      string? dir, ref StartupInfo si, out ProcessInformation pi);

    [DllImport("kernel32.dll")]
    static extern bool CloseHandle(IntPtr h);

    static bool StartOutsideJob(string exe, string args, string dir)
    {
        const uint NoWindow = 0x08000000, BreakawayFromJob = 0x01000000, NewProcessGroup = 0x200;
        var si = new StartupInfo { cb = Marshal.SizeOf<StartupInfo>() };
        if (CreateProcessW(exe, new StringBuilder($"\"{exe}\" {args}"), IntPtr.Zero, IntPtr.Zero, false,
                           NoWindow | BreakawayFromJob | NewProcessGroup, IntPtr.Zero, dir, ref si, out var pi))
        {
            CloseHandle(pi.hThread);
            CloseHandle(pi.hProcess);
            return true;
        }
        // The job doesn't let its processes break away: have Windows (WMI) start the agent, which puts it outside.
        try
        {
            string Q(string s) => s.Replace("'", "''");
            var script = $"$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{{CommandLine='\"{Q(exe)}\" {Q(args)}'; CurrentDirectory='{Q(dir)}'}}; exit $r.ReturnValue";
            var ps = Path.Combine(Environment.SystemDirectory, "WindowsPowerShell", "v1.0", "powershell.exe");
            using var p = Process.Start(new ProcessStartInfo(ps, "-NoProfile -NonInteractive -EncodedCommand " +
                Convert.ToBase64String(Encoding.Unicode.GetBytes(script))) { UseShellExecute = false, CreateNoWindow = true });
            if (p == null || !p.WaitForExit(20000)) return false;
            return p.ExitCode == 0;
        }
        catch { return false; }
    }

    // ------------------------------------------------------------------ app settings (app.json)

    static JsonObject ReadSettings()
    {
        try { return File.Exists(SettingsPath) ? JsonNode.Parse(File.ReadAllText(SettingsPath)) as JsonObject ?? new() : new(); }
        catch { return new(); }
    }

    static void WriteSetting(string key, JsonNode? value)
    {
        var all = ReadSettings();
        all[key] = value;
        Directory.CreateDirectory(Path.GetDirectoryName(SettingsPath)!);
        File.WriteAllText(SettingsPath, all.ToJsonString());
    }

    /// <summary>Closing the window leaves the agent running, so the phone stays connected. On unless you turn it off.</summary>
    public bool KeepAgentOnClose
    {
        get => ReadSettings()["keepAgent"]?.GetValue<bool>() ?? true;
        set => WriteSetting("keepAgent", value);
    }

    /// <summary>Called as the window closes: stops the agent only if you asked for that.</summary>
    public void OnAppClosing()
    {
        if (KeepAgentOnClose || State != LinkState.Live) return;
        try { Task.Run(() => Command("quit_agent")).Wait(800); } catch { }
    }

    // ------------------------------------------------------------------ start with Windows

    const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string RunValue = "String Deck agent";

    public bool StartsWithWindows
    {
        get
        {
            using var key = Registry.CurrentUser.OpenSubKey(RunKey);
            return key?.GetValue(RunValue) is string;
        }
        set
        {
            using var key = Registry.CurrentUser.CreateSubKey(RunKey);
            if (value && File.Exists(PythonW))
                key.SetValue(RunValue, $"\"{PythonW}\" \"{Path.Combine(AgentDir!, "run.py")}\"");
            else
                key.DeleteValue(RunValue, false);
        }
    }

    public bool CanStartWithWindows => File.Exists(PythonW);

    /// <summary>
    /// The app used to be called PC Dock: keep what that version saved (the agent folder it found, and the agent
    /// starting with Windows) under the new name, once.
    /// </summary>
    static void MoveFromOldName()
    {
        try
        {
            var old = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PCDock", "app.json");
            if (!File.Exists(SettingsPath) && File.Exists(old))
            {
                Directory.CreateDirectory(Path.GetDirectoryName(SettingsPath)!);
                File.Copy(old, SettingsPath);
            }
            using var key = Registry.CurrentUser.OpenSubKey(RunKey, writable: true);
            if (key?.GetValue("PC Dock agent") is string command)
            {
                if (key.GetValue(RunValue) == null) key.SetValue(RunValue, command);
                key.DeleteValue("PC Dock agent", false);
            }
        }
        catch { }
    }

    // ------------------------------------------------------------------ connection

    async Task RunAsync()
    {
        while (true)
        {
            if (AgentDir == null)
            {
                SetState(LinkState.NoAgentFolder);
                await Task.Delay(1500);
                continue;
            }
            if (!ReadAgentConfig())
            {
                // The agent writes config.json on its first start.
                if (!_startedAgent) StartAgent();
                else if (State != LinkState.Starting || DateTime.UtcNow - _startedAt > TimeSpan.FromSeconds(120)) SetState(LinkState.AgentStopped);
                await Task.Delay(1500);
                continue;
            }
            try
            {
                await ConnectAndListenAsync();
            }
            catch (Exception e)
            {
                LastError = e.Message;
            }
            _ws = null;
            if (_refused)
            {
                // Something else answers on the agent's port and doesn't take this code (an older agent from another
                // folder): starting a second agent would only fail on the same port.
                _refused = false;
                LastError = "Another String Deck agent is running on this PC (an older copy). Close it (pythonw.exe in Task Manager) and this one starts.";
                SetState(LinkState.AgentStopped);
                await Task.Delay(3000);
                continue;
            }
            if (!_startedAgent && State != LinkState.Live) StartAgent();
            else if (State != LinkState.Starting || DateTime.UtcNow - _startedAt > TimeSpan.FromSeconds(25)) SetState(LinkState.AgentStopped);
            await Task.Delay(1200);
        }
    }

    async Task ConnectAndListenAsync()
    {
        var ws = new ClientWebSocket();
        ws.Options.KeepAliveInterval = TimeSpan.FromSeconds(10);
        using (var cts = new CancellationTokenSource(2000))
            await ws.ConnectAsync(new Uri($"ws://127.0.0.1:{Port}"), cts.Token);
        _ws = ws;
        await SendRawAsync(new JsonObject { ["type"] = "hello", ["code"] = PairCode, ["app"] = "stringdeck-windows/0.4", ["role"] = "admin" });

        var buffer = new byte[64 * 1024];
        var text = new StringBuilder();
        while (ws.State == WebSocketState.Open)
        {
            var r = await ws.ReceiveAsync(buffer, CancellationToken.None);
            if (r.MessageType == WebSocketMessageType.Close) break;
            text.Append(Encoding.UTF8.GetString(buffer, 0, r.Count));
            if (!r.EndOfMessage) continue;
            var raw = text.ToString();
            text.Clear();
            JsonObject? msg;
            try { msg = JsonNode.Parse(raw) as JsonObject; } catch { continue; }
            if (msg != null) Handle(msg);
        }
    }

    void Handle(JsonObject msg)
    {
        switch (msg["type"]?.GetValue<string>())
        {
            case "welcome":
                Ui(() => { Welcome = msg; SetState(LinkState.Live); });
                if (Presets == null) _ = Command("get_presets");
                break;
            case "presets":
                Ui(() => { Presets = msg["items"]?.AsObject(); Reply?.Invoke(msg); });
                break;
            case "denied":
                _refused = true;
                LastError = "The pairing code changed. Reconnecting…";
                break;
            case "dock":
                var cfg = msg["config"]?.AsObject();
                if (cfg != null)
                {
                    cfg = (JsonObject)cfg.DeepClone();
                    Ui(() =>
                    {
                        // Keep edits that haven't gone out yet, so the screen doesn't jump back while you drag.
                        Merge(cfg, (JsonObject)_pending.DeepClone());
                        Dock = cfg;
                        DockChanged?.Invoke();
                    });
                }
                break;
            case "stats":
                Ui(() => { Stats = msg; StatsChanged?.Invoke(); });
                break;
            case "clients":
                Ui(() => { Phones = msg["items"]?.AsArray() ?? new JsonArray(); PhonesChanged?.Invoke(); });
                break;
            case "apps":
                Ui(() => { if (Welcome != null) Welcome["apps"] = msg["items"]?.DeepClone(); });
                break;
            case "pair_code":
                Ui(() => { PairCode = msg["code"]?.GetValue<string>() ?? PairCode; Reply?.Invoke(msg); StateChanged?.Invoke(); });
                break;
            case "procs":
                break;
            default:
                Ui(() => Reply?.Invoke(msg));
                break;
        }
    }

    void SetState(LinkState s)
    {
        Ui(() =>
        {
            if (State == s) return;
            State = s;
            if (s != LinkState.Live) { Phones = new JsonArray(); PhonesChanged?.Invoke(); }
            StateChanged?.Invoke();
        });
    }

    void Ui(Action a)
    {
        if (_ui == null || _ui.HasThreadAccess) a();
        else _ui.TryEnqueue(() => a());
    }

    async Task SendRawAsync(JsonObject o)
    {
        var ws = _ws;
        if (ws == null || ws.State != WebSocketState.Open) return;
        var bytes = Encoding.UTF8.GetBytes(o.ToJsonString());
        await _sendLock.WaitAsync();
        try { await ws.SendAsync(bytes, WebSocketMessageType.Text, true, CancellationToken.None); }
        catch { }
        finally { _sendLock.Release(); }
    }

    public Task Command(string action, JsonObject? args = null) =>
        SendRawAsync(new JsonObject { ["type"] = "cmd", ["id"] = _nextId++, ["action"] = action, ["args"] = args ?? new JsonObject() });

    // ------------------------------------------------------------------ dock edits

    /// <summary>Change part of the dock config, e.g. ("theme", "radius", 12). The preview updates at once; the phone within ~60 ms.</summary>
    public void Set(string section, string key, JsonNode? value)
    {
        var patch = new JsonObject { [section] = new JsonObject { [key] = value } };
        Patch(patch);
    }

    public void SetColor(string key, string hex, bool stopFollowingWindows)
    {
        var theme = new JsonObject { ["colors"] = new JsonObject { [key] = hex }, ["preset"] = "Custom" };
        if (stopFollowingWindows) theme["accentFromWindows"] = false;
        Patch(new JsonObject { ["theme"] = theme });
    }

    public void Patch(JsonObject patch)
    {
        Merge(Dock, (JsonObject)patch.DeepClone());
        Merge(_pending, patch);
        DockChanged?.Invoke();
        if (_timer == null && _ui != null)
        {
            _timer = _ui.CreateTimer();
            _timer.Interval = TimeSpan.FromMilliseconds(60);
            _timer.IsRepeating = false;
            _timer.Tick += (_, _) =>
            {
                var send = _pending;
                _pending = new JsonObject();
                if (send.Count > 0) _ = Command("set_dock", new JsonObject { ["patch"] = send });
            };
        }
        _timer?.Stop();
        _timer?.Start();
    }

    DispatcherQueueTimer? _timer;

    static void Merge(JsonObject target, JsonObject patch)
    {
        foreach (var (k, v) in patch.ToList())
        {
            patch.Remove(k);
            if (v is JsonObject po && target[k] is JsonObject to) Merge(to, po);
            else target[k] = v;
        }
    }

    // ------------------------------------------------------------------ typed reads

    public string Str(string section, string key, string fallback = "") =>
        Dock[section]?[key] is JsonValue v && v.TryGetValue<string>(out var s) ? s : fallback;

    public bool Bool(string section, string key, bool fallback = false) =>
        Dock[section]?[key] is JsonValue v && v.TryGetValue<bool>(out var b) ? b : fallback;

    public double Num(string section, string key, double fallback = 0) =>
        Dock[section]?[key] is JsonValue v && v.TryGetValue<double>(out var d) ? d : fallback;

    public List<string> List(string section, string key) =>
        Dock[section]?[key] is JsonArray a ? a.Select(x => x?.ToString() ?? "").Where(x => x.Length > 0).ToList() : new();

    public string Color(string key, string fallback = "#000000") =>
        Dock["theme"]?["colors"]?[key] is JsonValue v && v.TryGetValue<string>(out var s) ? s : fallback;

    public static double StatNum(JsonNode? n) => n is JsonValue v && v.TryGetValue<double>(out var d) ? d : double.NaN;
}
