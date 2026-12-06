using System;
using System.Runtime.InteropServices;
using System.Text;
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
    private static readonly string[] DifficultyNames = { "Classic", "Expert", "Master", "Journey" };
    private static readonly string[] BiomeNames =
    {
        "Forest", "Underground", "Cavern", "Ocean", "Desert", "Underground Desert",
        "Snow", "Ice Biome", "Jungle", "Underground Jungle", "The Hallow", "Underground Hallow",
        "Corruption", "Underground Corruption", "Crimson", "Underground Crimson",
        "Glowing Mushroom", "The Aether", "Jungle Temple", "Dungeon", "Space", "The Underworld",
    };

    private static bool nativeUnavailable;
    private static long lastCheckMs = -UpdateIntervalMs;
    private static int lastInMenu = -1;
    private static int lastBossType = -1;
    private static int lastBossIndex = -1;
    private static int lastBossHp = -1;
    private static int lastBiomeId = -1;
    private static int lastDifficultyId = -1;
    private static int lastMpPlayers = -1;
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
        ResetCachedState();
    }

    public override void OnWorldUnload()
    {
        ResetCachedState();
        lastInMenu = 1;
        Push("In Main Menu", string.Empty, resetTimestamp: true);
    }

    public override void PostUpdateInput()
    {
        if (Main.dedServ || nativeUnavailable) return;

        long nowMs = Environment.TickCount64;
        if (nowMs - lastCheckMs < UpdateIntervalMs) return;
        lastCheckMs = nowMs;

        UpdateSnapshot();
    }

    private static void ResetCachedState()
    {
        lastInMenu = -1;
        lastBossType = -1;
        lastBossIndex = -1;
        lastBossHp = -1;
        lastBiomeId = -1;
        lastDifficultyId = -1;
        lastMpPlayers = -1;
        lastDetails = string.Empty;
        lastState = string.Empty;
    }

    private static void Push(string details, string state, bool resetTimestamp = false)
    {
        if (nativeUnavailable) return;
        if (!resetTimestamp && details == lastDetails && state == lastState) return;
        lastDetails = details;
        lastState = state;
        try {
            SetDiscordPresence(details, state, resetTimestamp ? 1 : 0);
        }
        catch (Exception error) when (error is DllNotFoundException or EntryPointNotFoundException) {
            nativeUnavailable = true;
        }
    }

    private static void UpdateSnapshot()
    {
        bool inMenu = Main.gameMenu || Main.myPlayer < 0 || Main.myPlayer >= Main.maxPlayers;
        Player player = inMenu ? null : Main.LocalPlayer;
        if (player == null || !player.active) inMenu = true;

        int inMenuFlag = inMenu ? 1 : 0;
        bool sessionChanged = lastInMenu != -1 && lastInMenu != inMenuFlag;
        if (inMenu) {
            if (lastInMenu == 1) return;
            lastInMenu = 1;
            lastBossType = -1;
            lastBossIndex = -1;
            lastBossHp = -1;
            lastBiomeId = -1;
            lastDifficultyId = -1;
            lastMpPlayers = -1;
            Push("In Main Menu", string.Empty, resetTimestamp: sessionChanged);
            return;
        }

        int difficultyId = Main.GameModeInfo.IsJourneyMode ? 3
            : Main.masterMode ? 2
            : Main.expertMode ? 1
            : 0;
        int biomeId = DetectBiomeId(player);
        int mpPlayers = CountMultiplayerPlayers();
        FindActiveBoss(out NPC boss, out int bossIndex, out int bossHp);
        int bossType = boss != null ? boss.type : -1;

        // Zero-allocation fast path when no gameplay state changed since the last 5s tick.
        if (lastInMenu == 0 &&
            bossType == lastBossType &&
            bossIndex == lastBossIndex &&
            bossHp == lastBossHp &&
            biomeId == lastBiomeId &&
            difficultyId == lastDifficultyId &&
            mpPlayers == lastMpPlayers) {
            return;
        }

        lastInMenu = 0;
        lastBossType = bossType;
        lastBossIndex = bossIndex;
        lastBossHp = bossHp;
        lastBiomeId = biomeId;
        lastDifficultyId = difficultyId;
        lastMpPlayers = mpPlayers;

        string difficulty = DifficultyNames[difficultyId];
        string biome = BiomeNames[biomeId];
        if (boss != null) {
            string bossName = StripChatTags(boss.GivenOrTypeName);
            if (string.IsNullOrWhiteSpace(bossName)) bossName = "Boss";
            string bossDetails = $"Fighting {bossName} ({bossHp}%)";
            string bossState = mpPlayers > 1
                ? $"Multiplayer ({mpPlayers} players) · {difficulty}"
                : $"{difficulty} · {biome}";
            Push(bossDetails, bossState, resetTimestamp: sessionChanged);
            return;
        }

        string exploreDetails = $"Exploring {biome} ({difficulty})";
        string exploreState = mpPlayers > 1 ? $"Multiplayer ({mpPlayers} players)" : string.Empty;
        Push(exploreDetails, exploreState, resetTimestamp: sessionChanged);
    }

    private static void FindActiveBoss(out NPC best, out int bestIndex, out int hpPercent)
    {
        best = null;
        bestIndex = -1;
        hpPercent = 0;

        bool bestDamageable = false;
        int bestMaxLife = -1;

        long eowLife = 0;
        long eowLifeMax = 0;
        NPC eowHead = null;
        int eowIndex = -1;

        NPC moonLordCore = null;
        int moonLordCoreIndex = -1;
        long moonLordPartsLife = 0;
        long moonLordPartsLifeMax = 0;

        for (int i = 0; i < Main.maxNPCs; i++) {
            NPC npc = Main.npc[i];
            if (npc == null || !npc.active || npc.life <= 0) continue;

            int type = npc.type;
            if (type is NPCID.EaterofWorldsHead or NPCID.EaterofWorldsBody or NPCID.EaterofWorldsTail) {
                eowLife += npc.life;
                eowLifeMax += Math.Max(1, npc.lifeMax);
                if (eowHead == null || type == NPCID.EaterofWorldsHead) {
                    eowHead = npc;
                    eowIndex = i;
                }
                continue;
            }
            if (type == NPCID.MoonLordCore) {
                moonLordCore = npc;
                moonLordCoreIndex = i;
                continue;
            }
            if (type is NPCID.MoonLordHead or NPCID.MoonLordHand) {
                if (!npc.dontTakeDamage) {
                    moonLordPartsLife += npc.life;
                    moonLordPartsLifeMax += Math.Max(1, npc.lifeMax);
                }
                continue;
            }

            if (!npc.boss || npc.immortal) continue;
            if (npc.realLife >= 0 && npc.realLife != i && npc.realLife < Main.maxNPCs) {
                NPC parent = Main.npc[npc.realLife];
                if (parent != null && parent.active && parent.boss) continue;
            }

            bool damageable = !npc.dontTakeDamage;
            if (best == null || (damageable && !bestDamageable) || (damageable == bestDamageable && npc.lifeMax > bestMaxLife)) {
                best = npc;
                bestIndex = i;
                bestDamageable = damageable;
                bestMaxLife = npc.lifeMax;
            }
        }

        if (moonLordCore != null && (best == null || !bestDamageable || moonLordCore.lifeMax >= bestMaxLife)) {
            best = moonLordCore;
            bestIndex = moonLordCoreIndex;
            if (moonLordCore.dontTakeDamage && moonLordPartsLifeMax > 0) {
                hpPercent = Math.Clamp((int)Math.Round(moonLordPartsLife * 100.0 / moonLordPartsLifeMax), 1, 100);
            } else {
                hpPercent = Math.Clamp((int)Math.Round(moonLordCore.life * 100.0 / Math.Max(1, moonLordCore.lifeMax)), 1, 100);
            }
            return;
        }

        if (eowHead != null && (best == null || eowLifeMax > bestMaxLife)) {
            best = eowHead;
            bestIndex = eowIndex;
            hpPercent = Math.Clamp((int)Math.Round(eowLife * 100.0 / Math.Max(1L, eowLifeMax)), 1, 100);
            return;
        }

        if (best != null) {
            hpPercent = Math.Clamp((int)Math.Round(best.life * 100.0 / Math.Max(1, best.lifeMax)), 1, 100);
        }
    }

    private static string StripChatTags(string text)
    {
        if (string.IsNullOrEmpty(text) || text.IndexOf('[') < 0) return text;
        var sb = new StringBuilder(text.Length);
        int i = 0;
        while (i < text.Length) {
            if (text[i] == '[') {
                int close = text.IndexOf(']', i + 1);
                int colon = close > i ? text.IndexOf(':', i + 1, close - i - 1) : -1;
                if (close > i && colon > i + 1) {
                    // Preserve inner text for color tags like [c/FF0000:Boss Name]; drop item/glyph tags.
                    if (text[i + 1] is 'c' or 'C' && (i + 2 == colon || text[i + 2] == '/')) {
                        sb.Append(text, colon + 1, close - colon - 1);
                    }
                    i = close + 1;
                    continue;
                }
            }
            sb.Append(text[i++]);
        }
        return sb.ToString().Trim();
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

    private static int DetectBiomeId(Player player)
    {
        if (player.ZoneUnderworldHeight) return 21;
        if (player.ZoneSkyHeight) return 20;
        if (player.ZoneDungeon) return 19;
        if (player.ZoneLihzhardTemple) return 18;
        if (player.ZoneShimmer) return 17;
        if (player.ZoneGlowshroom) return 16;
        if (player.ZoneCrimson) return player.ZoneRockLayerHeight ? 15 : 14;
        if (player.ZoneCorrupt) return player.ZoneRockLayerHeight ? 13 : 12;
        if (player.ZoneHallow) return player.ZoneRockLayerHeight ? 11 : 10;
        if (player.ZoneJungle) return player.ZoneRockLayerHeight ? 9 : 8;
        if (player.ZoneSnow) return player.ZoneRockLayerHeight ? 7 : 6;
        if (player.ZoneUndergroundDesert) return 5;
        if (player.ZoneDesert) return 4;
        if (player.ZoneBeach) return 3;
        if (player.ZoneRockLayerHeight) return 2;
        if (player.ZoneDirtLayerHeight) return 1;
        return 0;
    }
}
