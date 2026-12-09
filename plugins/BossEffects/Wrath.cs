using System;
using System.Buffers;
using System.Reflection;
using System.Threading.Tasks;
using Microsoft.Xna.Framework.Graphics;
using MonoMod.RuntimeDetour;
using NoxusBoss.Core.Graphics.FastParticleSystems;
using Pocket.Patches;
using Terraria;

namespace PocketBossEffects;

public sealed class Wrath : IPocketPatch
{
    private delegate void Fill<T>(FastParticleSystem self, T[] vertices, int slot) where T : struct;
    private Hook hook;
    private int workers;

    public void Install(PatchContext context)
    {
        workers = Math.Min(Environment.ProcessorCount, context.Settings.GetProperty("workers").GetInt32());
        if (workers < 2) return;
        const BindingFlags flags = BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.DeclaredOnly;
        var type = typeof(FastParticleSystem);
        var fill = type.GetMethod("PopulateVertexBufferIndex", flags)!;
        // Luminance lives in its own mod load context. Bind its vertex type from the loaded method.
        var vertex = fill.GetParameters()[0].ParameterType.GetElementType()!;
        var bind = typeof(Wrath).GetMethod(nameof(Bind), flags)!.MakeGenericMethod(vertex);
        bind.Invoke(this, new object[] { fill, type.GetMethod("PopulateVertexBuffer", flags)! });
    }

    private void Bind<T>(MethodInfo method, MethodInfo populate) where T : struct
    {
        var fill = method.CreateDelegate<Fill<T>>();
        hook = new Hook(populate, (Action<Action<FastParticleSystem>, FastParticleSystem>)
            ((next, system) => Populate(next, system, fill)));
    }

    private void Populate<T>(Action<FastParticleSystem> next, FastParticleSystem system, Fill<T> fill) where T : struct
    {
        // Subclasses can load textures in their overrides. Only the exact base implementation is pure math.
        int slots = system.MaxParticles;
        if (system.GetType() != typeof(FastParticleSystem) || slots < 1024 || !Program.IsMainThread)
        {
            next(system);
            return;
        }
        var vertices = ArrayPool<T>.Shared.Rent(system.MaxVertices);
        try
        {
            int chunks = Math.Min(workers, slots / 512);
            Parallel.For(0, chunks, chunk =>
            {
                int end = (int)((long)slots * (chunk + 1) / chunks);
                for (int i = (int)((long)slots * chunk / chunks); i < end; i++)
                    fill(system, vertices, i);
            });
            system.vertexData?.SetData(vertices, 0, system.MaxVertices, SetDataOptions.None);
        }
        finally
        {
            ArrayPool<T>.Shared.Return(vertices);
        }
    }

    public void Dispose() => hook?.Dispose();
}
