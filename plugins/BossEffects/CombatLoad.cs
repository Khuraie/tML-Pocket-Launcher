using Terraria;

namespace PocketBossEffects;

// Sample on demand from the client thread. Effects can call this hundreds of times per tick.
internal sealed class CombatLoad
{
    private ulong sampledAt;
    private bool sampled;
    private bool crowded;

    internal bool IsCrowded()
    {
        if (!Program.IsMainThread || Main.gameMenu || Main.dedServ)
            return false;

        ulong tick = Main.GameUpdateCount;
        if (sampled && tick - sampledAt < 12)
            return crowded;
        sampled = true;
        sampledAt = tick;
        int bosses = 0;
        foreach (var npc in Main.ActiveNPCs)
        {
            if (npc.boss && (npc.realLife < 0 || npc.realLife == npc.whoAmI) && ++bosses >= 2)
                return crowded = true;
        }
        int threats = 0;
        foreach (var projectile in Main.ActiveProjectiles)
        {
            if (projectile.hostile && projectile.damage > 0 && ++threats >= 64)
                return crowded = true;
        }
        return crowded = false;
    }
}
