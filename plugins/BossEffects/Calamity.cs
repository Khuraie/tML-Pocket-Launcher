using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using CalamityMod.Enums;
using CalamityMod.Graphics.Metaballs;
using CalamityMod.Particles;
using MonoMod.RuntimeDetour;
using Pocket.Patches;
using Terraria;

namespace PocketBossEffects;

public sealed class Calamity : IPocketPatch
{
    private readonly List<Hook> hooks = new();
    private readonly CombatLoad load = new();
    private int keptPercent;
    private int credit;
    private int workers;

    public void Install(PatchContext context)
    {
        keptPercent = context.Settings.GetProperty("smokePercent").GetInt32();
        workers = Math.Min(Environment.ProcessorCount, context.Settings.GetProperty("workers").GetInt32());
        if (keptPercent < 100)
            hooks.Add(new Hook(typeof(GeneralParticleHandler).GetMethod(nameof(GeneralParticleHandler.SpawnParticle))!,
                (Action<Action<Particle, bool, GeneralDrawLayer?>, Particle, bool, GeneralDrawLayer?>)Spawn));
        if (workers < 2) return;
        hooks.Add(new Hook(typeof(CalamitasMetaball).GetMethod(nameof(CalamitasMetaball.Update))!,
            (Action<Action<CalamitasMetaball>, CalamitasMetaball>)UpdateCalamitas));
        hooks.Add(new Hook(typeof(DoGDistortionMetaball).GetMethod(nameof(DoGDistortionMetaball.Update))!,
            (Action<Action<DoGDistortionMetaball>, DoGDistortionMetaball>)UpdateDistortion));
    }

    private void Spawn(Action<Particle, bool, GeneralDrawLayer?> next, Particle particle, bool pixelate, GeneralDrawLayer? layer)
    {
        if ((particle?.GetType() == typeof(HeavySmokeParticle) || particle?.GetType() == typeof(SmallSmokeParticle))
            && !particle.Important && load.IsCrowded())
        {
            credit += keptPercent;
            if (credit < 100) return;
            credit -= 100;
        }
        next(particle, pixelate, layer);
    }

    private void UpdateCalamitas(Action<CalamitasMetaball> next, CalamitasMetaball system)
    {
        if (!TryUpdate(CalamitasMetaball.Particles, static p => p.Update(), static p => p.Size <= 2f))
            next(system);
    }

    private void UpdateDistortion(Action<DoGDistortionMetaball> next, DoGDistortionMetaball system)
    {
        if (!TryUpdate(DoGDistortionMetaball.Particles, static p => p.Update(), static p => p.Size <= 2f))
            next(system);
    }

    private bool TryUpdate<T>(List<T> particles, Action<T> update, Predicate<T> expired)
    {
        int count = particles.Count;
        if (count < 2048 || !Program.IsMainThread) return false;
        int chunks = Math.Min(workers, count / 1024);
        Parallel.For(0, chunks, chunk =>
        {
            int end = (int)((long)count * (chunk + 1) / chunks);
            for (int i = (int)((long)count * chunk / chunks); i < end; i++)
                update(particles[i]);
        });
        particles.RemoveAll(expired);
        return true;
    }

    public void Dispose()
    {
        foreach (var hook in hooks) hook.Dispose();
        hooks.Clear();
    }
}
