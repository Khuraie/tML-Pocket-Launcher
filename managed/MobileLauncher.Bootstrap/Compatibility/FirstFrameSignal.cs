using System.Diagnostics;
using System.Reflection;
using MobileLauncher.Bootstrap.Platform;

namespace MobileLauncher.Bootstrap.Compatibility;

/// <summary>
/// Dismiss the startup surface right when Terraria's splash finishes and tModLoader's mod-loading
/// screen (or main menu) has rendered its first frames, avoiding any black screen during startup.
/// </summary>
public sealed class FirstFrameSignal(Action notify)
{
    private const BindingFlags StaticFlags = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static;
    private const BindingFlags InstanceFlags = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance;
    private const int RequiredReadyFrames = 2;
    private const long ProgressReportIntervalMs = 150;

    private readonly IAndroidBridge? _bridge = notify.Target as IAndroidBridge;
    private int _signaled;
    private bool _reflectionInitialized;
    private bool _reflectionAvailable;
    private FieldInfo? _mainInstanceField;
    private FieldInfo? _showSplashField;
    private FieldInfo? _splashCounterField;
    private FieldInfo? _quickSplashField;
    private FieldInfo? _menuModeField;
    private FieldInfo? _gameMenuField;
    private int _loadModsId = 10002;

    private int _readyFrames;
    private int _fallbackFrames;
    private int _highestPercent = 76;
    private string _lastDetail = string.Empty;
    private long _lastReportTicks;

    public object? AfterPresent(Func<object?> present)
    {
        var result = present();
        if (Volatile.Read(ref _signaled) != 0)
        {
            return result;
        }

        if (!IsReadyToDismiss())
        {
            _readyFrames = 0;
            ReportSplashProgressThrottled();
            return result;
        }

        _readyFrames++;
        if (_readyFrames < RequiredReadyFrames)
        {
            return result;
        }

        if (Interlocked.CompareExchange(ref _signaled, 1, 0) == 0)
        {
            try
            {
                ReportStatus("Ready", "Loading mods...", 100);
                notify();
            }
            catch (Exception error)
            {
                Volatile.Write(ref _signaled, 0);
                Console.Error.WriteLine($"[Startup] First frame notification failed: {error.Message}");
            }
        }

        return result;
    }

    private void EnsureReflection()
    {
        if (_reflectionInitialized) return;
        _reflectionInitialized = true;
        try
        {
            var gameAssembly = AppDomain.CurrentDomain.GetAssemblies()
                .FirstOrDefault(a => string.Equals(a.GetName().Name, "tModLoader", StringComparison.OrdinalIgnoreCase));
            var mainType = gameAssembly?.GetType("Terraria.Main", throwOnError: false);
            var interfaceType = gameAssembly?.GetType("Terraria.ModLoader.UI.Interface", throwOnError: false);
            if (mainType is null)
            {
                _reflectionAvailable = false;
                return;
            }

            _mainInstanceField = mainType.GetField("instance", StaticFlags);
            _showSplashField = mainType.GetField("showSplash", StaticFlags);
            _splashCounterField = mainType.GetField("splashCounter", InstanceFlags);
            _quickSplashField = mainType.GetField("quickSplash", InstanceFlags);
            _menuModeField = mainType.GetField("menuMode", StaticFlags);
            _gameMenuField = mainType.GetField("gameMenu", StaticFlags);

            if (interfaceType?.GetField("loadModsID", StaticFlags)?.GetValue(null) is int loadId)
                _loadModsId = loadId;

            _reflectionAvailable = _showSplashField is not null && _menuModeField is not null;
        }
        catch (Exception error)
        {
            Console.WriteLine($"[Startup] Reflection probe unavailable; falling back to first-frame dismissal: {error.Message}");
            _reflectionAvailable = false;
        }
    }

    private bool IsReadyToDismiss()
    {
        EnsureReflection();
        if (!_reflectionAvailable)
        {
            return ++_fallbackFrames >= RequiredReadyFrames;
        }

        try
        {
            bool showSplash = _showSplashField?.GetValue(null) is true;
            if (showSplash) return false;

            bool gameMenu = _gameMenuField?.GetValue(null) is not false;
            if (!gameMenu) return true;

            int menuMode = _menuModeField?.GetValue(null) is int mode ? mode : 0;
            // Wait one tick past the initial transition menuMode (loadModsID = 10002)
            // so Interface.ModLoaderMenus has activated UILoadMods (menuMode == 888) and mods have started loading.
            return menuMode != _loadModsId;
        }
        catch
        {
            return ++_fallbackFrames >= RequiredReadyFrames;
        }
    }

    private void ReportSplashProgressThrottled()
    {
        if (_bridge is null || !_reflectionAvailable) return;
        long now = Stopwatch.GetTimestamp();
        if (_lastReportTicks != 0 &&
            (now - _lastReportTicks) * 1000L / Stopwatch.Frequency < ProgressReportIntervalMs)
        {
            return;
        }

        _lastReportTicks = now;
        try
        {
            int percent = 78;
            var mainInstance = _mainInstanceField?.GetValue(null);
            if (mainInstance is not null && _splashCounterField?.GetValue(mainInstance) is int counter)
            {
                bool quickSplash = _quickSplashField?.GetValue(mainInstance) is true;
                float target = quickSplash ? 200f : 680f;
                float fraction = Math.Clamp(counter / target, 0f, 1f);
                percent = 78 + (int)MathF.Round(fraction * 18f);
            }

            ReportStatus("Loading", "Initializing Terraria...", Math.Clamp(percent, 78, 96));
        }
        catch
        {
            ReportStatus("Loading", "Initializing Terraria...", 80);
        }
    }

    private void ReportStatus(string title, string detail, int percent)
    {
        if (_bridge is null) return;
        int monotonic = percent >= 100 ? 100 : Math.Max(_highestPercent, percent);
        if (monotonic == _highestPercent && detail == _lastDetail) return;
        _highestPercent = monotonic;
        _lastDetail = detail;
        try
        {
            _bridge.SetStartupStatus(title, detail, monotonic);
        }
        catch
        {
            // Startup status updates are best-effort.
        }
    }
}
