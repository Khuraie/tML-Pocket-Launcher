using System;
using System.Collections.Generic;
using System.Reflection;
using Microsoft.Xna.Framework;
using MonoMod.RuntimeDetour;
using Pocket.Patches;
using Terraria;
using Terraria.ModLoader;

namespace PocketBossEffects;

public sealed class Fargo : IPocketPatch
{
    private delegate bool Draw(ModProjectile self, ref Color lightColor);
    private delegate bool Filter(Draw next, ModProjectile self, ref Color lightColor);
    private readonly List<Hook> hooks = new();
    private readonly CombatLoad load = new();
    private int nearRadius;

    public void Install(PatchContext context)
    {
        nearRadius = context.Settings.GetProperty("nearRadius").GetInt32();
        foreach (string name in new[] { "MutantSphereRing", "MutantSphereSmall" })
        {
            Type type = context.TargetMod!.GetType("FargowiltasSouls.Content.Bosses.MutantBoss." + name, true)!;
            var preDraw = type.GetMethod("PreDraw", BindingFlags.Public | BindingFlags.Instance | BindingFlags.DeclaredOnly,
                null, new[] { typeof(Color).MakeByRefType() }, null)!;
            // PostDraw in each audited type draws the actual projectile at its current position.
            hooks.Add(new Hook(preDraw, (Filter)((Draw next, ModProjectile self, ref Color color) =>
            {
                if (self.GetType() == type && load.IsCrowded() &&
                    Vector2.DistanceSquared(self.Projectile.Center, Main.LocalPlayer.Center) > nearRadius * nearRadius)
                    return false;
                return next(self, ref color);
            })));
        }
    }

    public void Dispose()
    {
        foreach (var hook in hooks) hook.Dispose();
        hooks.Clear();
    }
}
