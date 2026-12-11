using System;
using System.Collections.Generic;
using System.IO;
using Microsoft.Xna.Framework.Graphics;
using Newtonsoft.Json;
using ReLogic.Content;
using Terraria;

namespace MobileJoystick;

internal static class UiTextureAssets
{
    private const string Prefix = "MobileJoystick/Assets/";
    private static readonly Dictionary<string, Asset<Texture2D>> Textures = new(StringComparer.Ordinal);
    private static readonly Dictionary<string, string> Aliases =
        JsonConvert.DeserializeObject<Dictionary<string, string>>(ReadText("Assets/asset-aliases.json"));
    private static readonly string RootDirectory = Environment.GetEnvironmentVariable("TML_MOBILE_CONTROL_ART");
    internal static string Root => RootDirectory;
    private static readonly string DrawnRoot = Environment.GetEnvironmentVariable("TML_DRAWN_CONTROL_ART");
    private static readonly string LayoutRoot = Environment.GetEnvironmentVariable("TML_LAYOUT_CONTROL_ART");
    private static readonly string SourceFile = Environment.GetEnvironmentVariable("TML_CONTROL_TEXTURE_SOURCE_PATH");
    internal static readonly bool HasMobileTextures = !string.IsNullOrEmpty(LayoutRoot) && Directory.Exists(LayoutRoot);
    internal static bool UseMobileTextures { get; private set; } = HasMobileTextures &&
        Environment.GetEnvironmentVariable("TML_CONTROL_TEXTURE_SOURCE") == "pe";
    private static readonly Dictionary<string, string> Paths = new(StringComparer.Ordinal);
    private static readonly Dictionary<string, bool> AssetExists = new(StringComparer.Ordinal);
    // Prepared once before CoreCLR startup; caching avoids per-frame Directory.Exists() stat() syscalls.
    private static readonly bool IsAvailable =
        (!string.IsNullOrEmpty(DrawnRoot) && Directory.Exists(DrawnRoot)) ||
        (!string.IsNullOrEmpty(RootDirectory) && Directory.Exists(RootDirectory));
    internal static bool Available => IsAvailable;

    internal static Stream Open(string name)
    {
        var assembly = typeof(UiTextureAssets).Assembly;
        return assembly.GetManifestResourceStream(name) ?? assembly.GetManifestResourceStream(name.Replace('/', '\\'));
    }

    internal static string ReadText(string name)
    {
        using var reader = new StreamReader(Open(name) ?? throw new FileNotFoundException(name));
        return reader.ReadToEnd();
    }

    internal static void SelectTextureSource(bool mobile)
    {
        if (mobile == UseMobileTextures || (mobile && !HasMobileTextures)) return;
        string temporary = SourceFile + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try {
            File.WriteAllText(temporary, mobile ? "pe" : "drawn");
            File.Move(temporary, SourceFile, true);
        }
        finally { if (File.Exists(temporary)) File.Delete(temporary); }

        UseMobileTextures = mobile;
        Paths.Clear();
        AssetExists.Clear();
        // GPU assets are keyed by the resolved filename. Keep both sets until unload
        // so changing the source during a SpriteBatch cannot dispose queued sprites.
        DefaultControlTextures.RefreshArtwork();
    }

    private static string Resolve(string path)
    {
        var name = path.StartsWith(Prefix, StringComparison.Ordinal) ? path[Prefix.Length..] : path;
        if (Paths.TryGetValue(name, out var cached)) return cached;
        var drawn = Path.Combine(DrawnRoot ?? string.Empty, name + ".rawimg");
        bool layoutArt = name.StartsWith("MobileInventory/", StringComparison.Ordinal)
            || name.StartsWith("MobileControls/", StringComparison.Ordinal)
            || name.StartsWith("MobileHud/", StringComparison.Ordinal);
        var root = layoutArt ? (UseMobileTextures ? LayoutRoot : null) : Root;
        if (string.IsNullOrEmpty(root) && name is ("MobileControls/DashGlyph" or "MobileControls/DashGlyphLeft"))
            root = Root;
        var original = string.IsNullOrEmpty(root) ? null : Path.Combine(root, Aliases.GetValueOrDefault(name, name) + ".rawimg");
        return Paths[name] = File.Exists(original) ? original : drawn;
    }

    internal static bool HasAsset(string path)
    {
        if (!Available) return false;
        if (AssetExists.TryGetValue(path, out bool exists)) return exists;
        return AssetExists[path] = File.Exists(Resolve(path));
    }

    internal static Texture2D EmbeddedIcon(string name)
    {
        string path = "Assets/" + name + ".png";
        if (!Textures.TryGetValue(path, out var asset)) {
            using var stream = Open(path) ?? throw new FileNotFoundException(path);
            Textures[path] = asset = Main.Assets.CreateUntracked<Texture2D>(stream, ".png", AssetRequestMode.ImmediateLoad);
        }
        return asset.Value;
    }

    internal static Asset<Texture2D> Request(string path, AssetRequestMode mode = AssetRequestMode.ImmediateLoad)
    {
        var name = Resolve(path);
        if (Textures.TryGetValue(name, out var asset)) return asset;
        using var stream = File.OpenRead(name);
        return Textures[name] = Main.Assets.CreateUntracked<Texture2D>(stream, ".rawimg", mode);
    }

    internal static void Unload()
    {
        foreach (var asset in Textures.Values) asset.Dispose();
        Textures.Clear();
        Paths.Clear();
        AssetExists.Clear();
    }
}
