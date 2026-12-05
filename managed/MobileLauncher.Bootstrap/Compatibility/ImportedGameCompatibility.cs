using System.Reflection;
using System.Runtime.InteropServices;
using MobileLauncher.Bootstrap.Platform;
using MonoMod.Cil;
using MonoMod.RuntimeDetour;

namespace MobileLauncher.Bootstrap.Compatibility;

/// <summary>Android adapters for unmodified tML/FNA release assemblies.</summary>
public sealed class ImportedGameCompatibility : IDisposable
{
    private const BindingFlags Flags = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static | BindingFlags.Instance;
    private readonly List<IDisposable> _hooks = new();
    private readonly Assembly _game;
    private readonly IAndroidBridge _bridge;
    private object? _ime;
    private string _composition = string.Empty;

    public ImportedGameCompatibility(Assembly game, IAndroidBridge bridge, bool needsPlatformAdapters)
    {
        _game = game;
        _bridge = bridge;
        try
        {
            InstallModDevelopment();
            if (!needsPlatformAdapters) return;

            var content = Environment.GetEnvironmentVariable("TML_ANDROID_CONTENT");
            if (string.IsNullOrWhiteSpace(content) || !Directory.Exists(Path.Combine(content, "Images")))
            {
                throw new InvalidOperationException("The imported Terraria Content directory is incomplete.");
            }

            // Resource-only installs have no desktop Steam client. tML's normal Content
            // manager still loads its own overrides and the imported vanilla resources.
            if (OperatingSystem.IsAndroid() && Environment.Version.Major == 11 &&
                game.GetType("Terraria.ModLoader.Engine.InstallVerifier")?.TypeInitializer is { } initializeVerifier)
            {
                _hooks.Add(new ILHook(initializeVerifier, il =>
                {
                    var cursor = new ILCursor(il);
                    while (cursor.TryGotoNext(MoveType.After,
                        instruction => instruction.MatchCall(typeof(RuntimeInformation), nameof(RuntimeInformation.IsOSPlatform))))
                    {
                        // Keep the verifier's Linux GOG hashes and executable selection for imported Linux packages.
                        cursor.Index--;
                        cursor.Remove();
                        cursor.EmitDelegate<Func<OSPlatform, bool>>(os => os == OSPlatform.Linux || RuntimeInformation.IsOSPlatform(os));
                    }
                }));
            }
            Patch("Terraria.ModLoader.Engine.InstallVerifier", "Startup", (_, _) =>
            {
                var verifier = game.GetType("Terraria.ModLoader.Engine.InstallVerifier", true)!;
                var distribution = verifier.GetField("DistributionPlatform", Flags)!;
                distribution.SetValue(null, Enum.Parse(distribution.FieldType, "GoG"));
                verifier.GetField("vanillaExePath", Flags)!.SetValue(null,
                    Path.Combine(Directory.GetParent(content)!.FullName, "Terraria.exe"));
                Console.WriteLine($"[ImportedGame] Using validated Terraria resources: {content}");
                return null;
            }, required: true);

            Patch("Terraria.Main", "InitTMLContentManager", (args, _) =>
            {
                ImportedContentManager.Configure(game, args[0]!, content);
                return null;
            }, required: true);

            ImportedMobileUi.Apply(game, content, _hooks);

            if (File.Exists(Path.Combine(content, "..", "conversion-report.json")) &&
                !File.Exists(Path.Combine(content, "Images", "logo_1.xnb")) &&
                !File.Exists(Path.Combine("Content", "Images", "logo_1.xnb")))
            {
                var splashLoader = Find(game, "Terraria.Initializers.AssetInitializer", "LoadSplashAssets")
                    ?? throw new MissingMethodException("Terraria.Initializers.AssetInitializer", "LoadSplashAssets");
                _hooks.Add(new ILHook(splashLoader, il =>
                {
                    var cursor = new ILCursor(il);
                    if (!cursor.TryGotoNext(MoveType.After, op => op.MatchLdstr(@"Images\logo_")) ||
                        !cursor.TryGotoNext(MoveType.After, op => op.MatchCall<string>(nameof(string.Concat))))
                    {
                        throw new InvalidOperationException("The tModLoader splash asset request has changed.");
                    }

                    // The legacy splash field is initialized but the game never reads it.
                    cursor.EmitDelegate<Func<string, string>>(_ => @"Images\SplashScreens\Splash_1");
                }));
            }

            // SocialMode.None still calls SteamedWraps.Initialize in desktop tML.
            // Preserve tag initialization while preventing its native SteamGameServer fallback.
            Patch("Terraria.Social.Steam.SteamedWraps", "Initialize", (_, _) =>
            {
                ImportedWorkshopCompatibility.Initialize(game.GetType("Terraria.Social.Steam.SteamedWraps", true)!);
                return null;
            });
            Patch("Terraria.Social.Steam.SteamedWraps", "TryInitViaGameServer", (_, _) => false);
            Patch("Terraria.Social.SocialAPI", "Initialize", (args, next) =>
            {
                var method = Find(game, "Terraria.Social.SocialAPI", "Initialize")!;
                var enumType = Nullable.GetUnderlyingType(method.GetParameters()[0].ParameterType)!;
                args[0] = Enum.Parse(enumType, "None");
                return next();
            }, required: true);
            Patch("Terraria.ModLoader.Core.ModOrganizer", "DetectAbnormalSteamWorkshopDownloads", (args, _) =>
            {
                args[0] = null;
                args[1] = string.Empty;
                args[2] = string.Empty;
                return string.Empty;
            });
            Patch("Terraria.Utils", "OpenToURL", (args, _) => { bridge.OpenUrl((string)args[0]!); return null; });
            Patch("Terraria.Utils", "OpenFolder", (args, _) =>
            {
                var path = args[0] as string;
                if (path?.Split(Path.DirectorySeparatorChar).Contains("ModSources") == true)
                    bridge.ShowToast($"请用手机编辑器打开实例中的 {path[path.IndexOf("ModSources", StringComparison.Ordinal)..]}", true);
                else
                    bridge.ShowToast("请使用启动器管理游戏文件");
                return null;
            });

            // The bundled touch patch is the single pointer adapter. This hook
            // only drains lifecycle/IME messages and must call the patched method.
            var mouseInput = Find(game, "Terraria.GameInput.PlayerInput", "MouseInput")
                ?? throw new NotSupportedException("This tML version is missing Android adapter target Terraria.GameInput.PlayerInput.MouseInput.");
            if (mouseInput.IsStatic && mouseInput.ReturnType == typeof(void) && mouseInput.GetParameters().Length == 0)
            {
                _hooks.Add(new Hook(mouseInput, (Action<Action>)OnMouseInput));
            }
            else
            {
                _hooks.Add(new RuntimeMethodHook(mouseInput, (_, next) =>
                {
                    PumpEvents();
                    return next();
                }));
            }

            _ = int.TryParse(Environment.GetEnvironmentVariable("TML_RENDER_RESOLUTION_PERCENT"), out int renderPercent);
            bool fixed1080p = Environment.GetEnvironmentVariable("TML_FIXED_2400_1080") == "1";
            var mainType = game.GetType("Terraria.Main", throwOnError: true)!;
            var minWidth = mainType.GetField("minScreenW", Flags);
            var minHeight = mainType.GetField("minScreenH", Flags);
            int cachedMinW = -1;
            int cachedMinH = -1;
            int lastDisplayW = -1;
            int lastDisplayH = -1;
            int cachedScaledW = 0;
            int cachedScaledH = 0;
            bool fullscreenApplied = false;

            void ResolveAndroidDisplaySize(ref int width, ref int height, ref bool fullscreen)
            {
                if (bridge.TryGetDisplaySize(out var rawW, out var rawH))
                {
                    if (rawW != lastDisplayW || rawH != lastDisplayH)
                    {
                        if (cachedMinW < 0)
                        {
                            // Read lazily after Terraria.Main..cctor() runs during tML startup.
                            cachedMinW = (int?)minWidth?.GetValue(null) ?? 800;
                            cachedMinH = (int?)minHeight?.GetValue(null) ?? 720;
                        }

                        (int normW, int normH) = AndroidDisplayResolution.NormalizeLandscape(rawW, rawH);
                        if (fixed1080p)
                        {
                            (normW, normH) = (2400, 1080);
                        }
                        else if (renderPercent is 60 or 75)
                        {
                            (normW, normH) = AndroidDisplayResolution.Scale(normW, normH, renderPercent, cachedMinW, cachedMinH);
                        }

                        lastDisplayW = rawW;
                        lastDisplayH = rawH;
                        cachedScaledW = normW;
                        cachedScaledH = normH;
                        fullscreenApplied = false;
                    }

                    width = cachedScaledW;
                    height = cachedScaledH;
                    fullscreen = true;
                }

                if (!fullscreenApplied)
                {
                    bridge.SetFullscreen(true);
                    fullscreenApplied = true;
                }
            }

            var setDisplayMode = Find(game, "Terraria.Main", "SetDisplayMode")
                ?? throw new NotSupportedException("This tML version is missing Android adapter target Terraria.Main.SetDisplayMode.");
            var setDisplayParams = setDisplayMode.GetParameters();
            if (setDisplayMode.IsStatic && setDisplayMode.ReturnType == typeof(void) &&
                setDisplayParams.Length == 3 &&
                setDisplayParams[0].ParameterType == typeof(int) &&
                setDisplayParams[1].ParameterType == typeof(int) &&
                setDisplayParams[2].ParameterType == typeof(bool))
            {
                _hooks.Add(new Hook(setDisplayMode, (Action<Action<int, int, bool>, int, int, bool>)((orig, width, height, fullscreen) =>
                {
                    ResolveAndroidDisplaySize(ref width, ref height, ref fullscreen);
                    orig(width, height, fullscreen);
                })));
            }
            else
            {
                Patch("Terraria.Main", "SetDisplayMode", (args, next) =>
                {
                    int w = (int)args[0]!;
                    int h = (int)args[1]!;
                    bool fs = (bool)args[2]!;
                    ResolveAndroidDisplaySize(ref w, ref h, ref fs);
                    args[0] = w;
                    args[1] = h;
                    args[2] = fs;
                    return next();
                }, required: true);
            }

            var relogic = Assembly.Load(new AssemblyName("ReLogic"));
            PatchAssembly(relogic, "ReLogic.Localization.IME.PlatformIme", "Enable", (args, next) =>
            {
                _ime = args[0];
                bridge.SetImeVisible(true);
                return next();
            });
            PatchAssembly(relogic, "ReLogic.Localization.IME.PlatformIme", "Disable", (_, next) =>
            {
                bridge.SetImeVisible(false);
                _composition = string.Empty;
                return next();
            });
            PatchAssembly(relogic, "ReLogic.Localization.IME.FnaIme", "get_CompositionString", (_, _) => _composition);
            // FnaIme receives committed characters from SDL's existing TextInputEXT event.
            Patch("Terraria.ModLoader.UI.UIFocusInputTextField", "Focus", (_, next) =>
            {
                var result = next();
                RequestIme();
                return result;
            });
            Patch("Terraria.ModLoader.UI.UIFocusInputTextField", "LeftClick", (_, next) =>
            {
                var result = next();
                RequestIme();
                return result;
            });
            PatchAssembly(relogic, "ReLogic.OS.Linux.Clipboard", "GetClipboard", (_, _) => bridge.GetClipboardText() ?? string.Empty);
            PatchAssembly(relogic, "ReLogic.OS.Linux.Clipboard", "SetClipboard", (args, _) =>
            {
                bridge.SetClipboardText((string)args[1]!); return null;
            });
            Console.WriteLine($"[ImportedGame] Installed {_hooks.Count} Android runtime adapters for {game.GetName().Version}.");
        }
        catch
        {
            Dispose();
            throw;
        }
    }

    private void RequestIme()
    {
        if (_ime is not null)
            _ime.GetType().GetMethod("Enable", Flags)!.Invoke(_ime, null);
        else
            _bridge.SetImeVisible(true);
    }

    private void InstallModDevelopment()
    {
        var directory = Environment.GetEnvironmentVariable("TML_MOD_DEVELOPMENT_REFS");
        if (string.IsNullOrEmpty(directory)) return;
        bool ready = false;
        // Install lazily. ModCompile initializes its paths from the selected save directory,
        // which tML only sets after entering Main.
        Patch("Terraria.GameContent.UI.States.UIWorkshopHub", "Click_OpenModSourcesMenu", (_, next) =>
        {
            if (!Directory.Exists(directory))
            {
                _bridge.ShowToast("请先在启动器「设置 → 游戏与运行」下载 模组开发环境", true);
                return null;
            }
            if (!ready)
            {
                try
                {
                    var sdkCheck = Find(_game, "Terraria.ModLoader.UI.UIModSources", "IsCompatibleDotnetSdkAvailable");
                    var compile = Find(_game, "Terraria.ModLoader.Core.ModCompile", "RoslynCompile");
                    if (sdkCheck is null || compile is null)
                        throw new NotSupportedException("Missing mod compiler or SDK check.");
                    var compilerHook = MobileModCompiler.UseReferencePack(compile, directory);
                    try { _hooks.Add(new RuntimeMethodHook(sdkCheck, (_, _) => true)); }
                    catch { compilerHook.Dispose(); throw; }
                    _hooks.Add(compilerHook);
                    ready = true;
                }
                catch (Exception error)
                {
                    Console.Error.WriteLine($"[ImportedGame] Mod development unavailable: {error}");
                    _bridge.ShowToast("此 tModLoader 版本无法使用手机模组编译器，请查看游戏日志", true);
                    return null;
                }
            }
            return next();
        });
    }

    private void OnMouseInput(Action next)
    {
        PumpEvents();
        next();
    }

    private void PumpEvents()
    {
        while (_bridge.Events.TryDequeue(out var input))
        {
            if (input.Kind == AndroidInputEventKind.ImeComposition)
            {
                _composition = input.Text ?? string.Empty;
            }

            if (input.Kind == AndroidInputEventKind.ImeCommit)
            {
                _composition = string.Empty;
            }

            if (input.Kind == AndroidInputEventKind.ImeVisibility && input.Action == 1 && !input.Focused && _ime is not null)
            {
                _ime.GetType().GetMethod("Disable", Flags)?.Invoke(_ime, null);
                _game.GetType("Terraria.GameInput.PlayerInput")?.GetField("WritingText", Flags)?.SetValue(null, false);
                var mainType = _game.GetType("Terraria.Main");
                if (mainType?.GetField("drawingPlayerChat", Flags)?.GetValue(null) is true)
                {
                    mainType.GetMethod("ClosePlayerChat", Flags, Type.EmptyTypes)?.Invoke(null, null);
                }
            }
        }
    }

    private void Patch(string type, string method, Func<object?[], Func<object?>, object?> intercept, bool required = false) =>
        PatchAssembly(_game, type, method, intercept, required);

    private void PatchAssembly(Assembly assembly, string type, string method,
        Func<object?[], Func<object?>, object?> intercept, bool required = false)
    {
        var target = Find(assembly, type, method);
        if (target is null)
        {
            if (required)
            {
                throw new NotSupportedException($"This tML version is missing Android adapter target {type}.{method}.");
            }

            Console.WriteLine($"[ImportedGame] Optional adapter unavailable: {type}.{method}");
            return;
        }
        _hooks.Add(new RuntimeMethodHook(target, intercept));
    }

    private static MethodInfo? Find(Assembly assembly, string type, string name) =>
        assembly.GetType(type)?.GetMethods(Flags).FirstOrDefault(method => method.Name == name && !method.ContainsGenericParameters);

    public void Dispose()
    {
        for (var index = _hooks.Count - 1; index >= 0; index--)
        {
            _hooks[index].Dispose();
        }

        _hooks.Clear();
    }
}
