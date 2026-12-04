using System;
using System.Runtime.InteropServices;
using Terraria;
using Terraria.ID;

namespace MobileJoystick;

/// <summary>
/// Periodically bridges live in-game state (Main Menu, active boss HP%, biome/difficulty,
/// multiplayer player count) to Android's optional Discord Rich Presence module.
/// </summary>
internal sealed class MobileDiscordPresenceSystem : MobileSystem
{
    private const long UpdateIntervalMs = 5000;
    private static bool nativeUnavailable;
    private static long lastCheckMs = -UpdateIntervalMs;
    private static string lastDetails = string.Empty;
    private static string lastState = string.Empty;

    [DllImport("main", EntryPoint = "tml_pocket_bridge_set_discord_presence")]
    private static extern int SetDiscordPresence(
        [MarshalAs(UnmanagedType.LPUTF8Str)] string details,
        [MarshalAs(UnmanagedType.LPUTF8Str)] string state,
        int resetTimestamp);

    public override void Load()
    {
        lastCheckMs = Environment.TickCount64 - UpdateIntervalMs;
        lastDetails = string.Empty;
        lastState = string.Empty;
    }

    public override void OnWorldUnload()
    {
        Push("In Main Menu", string.Empty);
    }

    public override void PostUpdateInput()
    {
        if (Main.dedServ || nativeUnavailable) return;

        long nowMs = Environment.TickCount64;
        if (nowMs - lastCheckMs < UpdateIntervalMs) return;
        lastCheckMs = nowMs;

        var (details, state) = BuildPresence();
        Push(details, state);
    }

    private static void Push(string details, string state)
    {
        if (nativeUnavailable) return;
        if (details == lastDetails && state == lastState) return;
        lastDetails = details;
        lastState = state;
        try {
            SetDiscordPresence(details, state, 0);
        }
        catch (Exception error) when (error is DllNotFoundException or EntryPointNotFoundException) {
            nativeUnavailable = true;
        }
    }

    private static (string Details, string State) BuildPresence()
    {
        if (Main.gameMenu || Main.myPlayer < 0 || Main.myPlayer >= Main.maxPlayers) {
            return ("In Main Menu", string.Empty);
        }

        Player player = Main.LocalPlayer;
        if (player == null || !player.active) {
            return ("In Main Menu", string.Empty);
        }

        string difficulty = Main.GameModeInfo.IsJourneyMode
            ? "Journey"
            : Main.masterMode
                ? "Master"
                : Main.expertMode
                    ? "Expert"
                    : "Classic";

        string biome = DetectBiome(player);
        int mpPlayers = CountMultiplayerPlayers();

        NPC boss = FindActiveBoss();
        if (boss != null) {
            int hpPercent = Math.Clamp((int)Math.Round(boss.life * 100.0 / Math.Max(1, boss.lifeMax)), 1, 100);
            string bossName = boss.GivenOrTypeName;
            if (string.IsNullOrWhiteSpace(bossName)) bossName = "Boss";
            string bossDetails = $"Fighting {bossName} ({hpPercent}%)";
            string bossState = mpPlayers > 1
                ? $"Multiplayer ({mpPlayers} players) · {difficulty}"
                : $"{difficulty} · {biome}";
            return (bossDetails, bossState);
        }

        string exploreDetails = $"Exploring {biome} ({difficulty})";
        string exploreState = mpPlayers > 1 ? $"Multiplayer ({mpPlayers} players)" : string.Empty;
        return (exploreDetails, exploreState);
    }

    private static NPC FindActiveBoss()
    {
        NPC best = null;
        int bestMaxLife = -1;
        for (int i = 0; i < Main.maxNPCs; i++) {
            NPC npc = Main.npc[i];
            if (npc == null || !npc.active || npc.life <= 0) continue;
            if (!npc.boss && npc.type != NPCID.EaterofWorldsHead) continue;
            if (npc.lifeMax > bestMaxLife) {
                bestMaxLife = npc.lifeMax;
                best = npc;
            }
        }
        return best;
    }

    private static int CountMultiplayerPlayers()
    {
        if (Main.netMode == NetmodeID.SinglePlayer) return 1;
        int count = 0;
        for (int i = 0; i < Main.maxPlayers; i++) {
            if (Main.player[i]?.active == true) count++;
        }
        return Math.Max(1, count);
    }

    private static string DetectBiome(Player player)
    {
        if (player.ZoneUnderworldHeight) return "The Underworld";
        if (player.ZoneSkyHeight) return "Space";
        if (player.ZoneDungeon) return "Dungeon";
        if (player.ZoneLihzhardTemple) return "Jungle Temple";
        if (player.ZoneShimmer) return "The Aether";
        if (player.ZoneGlowshroom) return "Glowing Mushroom";
        if (player.ZoneCrimson) return player.ZoneRockLayerHeight ? "Underground Crimson" : "Crimson";
        if (player.ZoneCorrupt) return player.ZoneRockLayerHeight ? "Underground Corruption" : "Corruption";
        if (player.ZoneHallow) return player.ZoneRockLayerHeight ? "Underground Hallow" : "The Hallow";
        if (player.ZoneJungle) return player.ZoneRockLayerHeight ? "Underground Jungle" : "Jungle";
        if (player.ZoneSnow) return player.ZoneRockLayerHeight ? "Ice Biome" : "Snow";
        if (player.ZoneUndergroundDesert) return "Underground Desert";
        if (player.ZoneDesert) return "Desert";
        if (player.ZoneBeach) return "Ocean";
        if (player.ZoneRockLayerHeight) return "Cavern";
        if (player.ZoneDirtLayerHeight) return "Underground";
        return "Forest";
    }
}
