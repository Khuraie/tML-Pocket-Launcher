using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Reflection;
using MonoMod.Cil;
using MonoMod.RuntimeDetour;
using ReLogic.Content;
using ReLogic.Content.Sources;
using Terraria;

namespace MobileJoystick;

// AssetSourceController.StaticSource expects exactly one vanilla source, also used by ModContent.HasAsset.
internal sealed class PeTextureSource : XnaDirectContentSource
{
    private const string Extension = ".rawimg";
    private readonly PeTextureCache cache;
    internal static PeTextureSource Current { get; private set; }

    internal PeTextureSource(IEnumerable<string> roots, PeTextureCache cache) : base(roots)
    {
        this.cache = cache;
        // Keep the desktop loader's root ordering and let loose release overrides win collisions.
        var packed = cache.Names.Where(name => GetExtension(name) == null).Select(name => name + Extension);
        SetAssetNames(EnumerateAssets().Concat(packed));
        Current = this;
    }

    internal static void Install(string directory, List<IDisposable> hooks)
    {
        var cache = new PeTextureCache(directory);
        hooks.Add(cache);
        var load = typeof(Main).GetMethod("LoadContent", BindingFlags.Instance | BindingFlags.NonPublic)
            ?? throw new MissingMethodException(typeof(Main).FullName, "LoadContent");
        hooks.Add(new ILHook(load, il =>
        {
            var cursor = new ILCursor(il);
            if (!cursor.TryGotoNext(i => i.MatchNewobj<XnaDirectContentSource>()))
                throw new InvalidOperationException("Cannot locate the vanilla texture source in Main.LoadContent.");
            cursor.Remove();
            cursor.EmitDelegate<Func<IEnumerable<string>, XnaDirectContentSource>>(roots => new PeTextureSource(roots, cache));
        }));
    }

    internal int GetRawLength(string logicalPath) =>
        GetExtension(logicalPath) == Extension ? cache.GetRawLength(AssetPathHelper.CleanPath(logicalPath)) : 0;

    public override Stream OpenStream(string assetName)
    {
        if (assetName.EndsWith(Extension, StringComparison.Ordinal))
        {
            string name = AssetPathHelper.CleanPath(assetName[..^Extension.Length]);
            if (cache.GetRawLength(name) > 0)
            {
                var stream = cache.Open(name);
                PeTextureWarmup.Record(name);
                return stream;
            }
        }
        return base.OpenStream(assetName);
    }
}
