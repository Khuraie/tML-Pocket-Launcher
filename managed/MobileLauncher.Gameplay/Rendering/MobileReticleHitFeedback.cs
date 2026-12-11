using System;
using MonoMod.RuntimeDetour;
using Terraria;
using Terraria.ModLoader;

namespace MobileJoystick;

internal sealed class MobileReticleHitFeedback : MobileSystem
{
	private const int DurationMs = 250;
	private static long activeUntil;
	private Hook hitHook;

	internal static bool Active => Environment.TickCount64 < activeUntil;

	private delegate void Hit(Player player, NPC target, in NPC.HitInfo hit, int damageDone);
	private delegate void HitHook(Hit next, Player player, NPC target, in NPC.HitInfo hit, int damageDone);

	public override void Load()
	{
		// Item hits, owned projectile hits (including minions), and StrikeNPCDirect share this callback.
		Hit source = PlayerLoader.OnHitNPC;
		hitHook = new Hook(source.Method, (HitHook)OnHit);
	}

	private static void OnHit(Hit next, Player player, NPC target, in NPC.HitInfo hit, int damageDone)
	{
		next(player, target, in hit, damageDone);
		if (damageDone > 0 && player.whoAmI == Main.myPlayer && player == Main.LocalPlayer)
			activeUntil = Environment.TickCount64 + DurationMs;
	}

	public override void OnWorldUnload() => activeUntil = 0;

	public override void Unload()
	{
		hitHook?.Dispose();
		hitHook = null;
		activeUntil = 0;
	}
}
