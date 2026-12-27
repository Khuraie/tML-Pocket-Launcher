using System.Collections;
using System.Reflection;
using System.Text.RegularExpressions;
using Microsoft.Xna.Framework;
using MobileJoystick;
using Terraria.Localization;
using Terraria.UI.Chat;

internal static class Wave1GameplayHotpathChecks
{
    private sealed class SyntheticBossRow
    {
        private int NPCIndex;

        public SyntheticBossRow(int npcIndex) => NPCIndex = npcIndex;
    }

    private static class SyntheticBossStyle
    {
        public static Dictionary<int, string> PhaseInfos;
        public static Dictionary<int, int[]> OneToMany;
        public static bool CanUseCustomAIs { get; set; }
    }

    internal static void Run(Action<bool, string> check)
    {
        TestMobileTooltipTextWrapAndCache(check);
        TestMobileResourceLayoutFitHud(check);
        TestMobileControlsTextFlattenedLookup(check);
        TestMobileBossBarCompiledAccessors(check);
        TestMobileInventoryNativeFlags(check);
    }

    private static void TestMobileTooltipTextWrapAndCache(Action<bool, string> check)
    {
        static float MeasureVisibleChars(string text)
        {
            // Strip [c/RRGGBB:...] wrappers and treat [i:...] as width 2, matching Terraria tag widths.
            string stripped = Regex.Replace(text, @"\[c/[^:\]]+:([^\]]*)\]", "$1");
            stripped = Regex.Replace(stripped, @"\[i:[^\]]+\]", "II");
            return stripped.Length;
        }

        // Single-line colored string must NOT explode into per-char [c/...] tags.
        string singleLine = "[c/FFAA00:Hello world]";
        string wrappedSingle = MobileTooltipText.Wrap(singleLine, 50f, MeasureVisibleChars);
        check(wrappedSingle == "[c/FFAA00:Hello world]",
            $"Single-line colored tooltip should stay coalesced (got '{wrappedSingle}')");

        // Multi-line colored string must emit at most ONE color tag per wrapped line.
        string wrappedMulti = MobileTooltipText.Wrap(singleLine, 6f, MeasureVisibleChars);
        check(wrappedMulti == "[c/FFAA00:Hello ]\n[c/FFAA00:world]",
            $"Wrapped colored tooltip should coalesce runs per line (got '{wrappedMulti}')");

        // Explicit CRLF / LF inside color tag must split cleanly without empty color tags.
        string explicitBreak = MobileTooltipText.Wrap("[c/00FF00:Line1\r\nLine2]", 50f, MeasureVisibleChars);
        check(explicitBreak == "[c/00FF00:Line1]\n[c/00FF00:Line2]",
            $"Explicit newline inside color tag should split into two valid color runs (got '{explicitBreak}')");

        // Mixed plain + multiple color tags + indivisible [i:123] tag.
        string mixed = "Hit [c/FF0000:Fire][c/0000FF:Ice] [i:123]";
        string wrappedMixed = MobileTooltipText.Wrap(mixed, 8f, MeasureVisibleChars);
        check(wrappedMixed == "Hit [c/FF0000:Fire]\n[c/0000FF:Ice] [i:123]",
            $"Mixed tags should preserve runs and keep [i:123] intact (got '{wrappedMixed}')");

        // Non-space text wraps at text element boundaries.
        string noSpaces = MobileTooltipText.Wrap("abcdefghij", 4f, MeasureVisibleChars);
        check(noSpaces == "abcd\nefgh\nij",
            $"Continuous text without spaces should wrap cleanly (got '{noSpaces}')");

        // TextSnippet[] caching: same (text, color) hits cache; distinct color misses; ClearCache resets.
        MobileTooltipText.ClearCache();
        TextSnippet[] first = MobileTooltipText.GetSnippets("Damage: 42", Color.White);
        TextSnippet[] second = MobileTooltipText.GetSnippets("Damage: 42", Color.White);
        TextSnippet[] tinted = MobileTooltipText.GetSnippets("Damage: 42", Color.Gold);
        check(ReferenceEquals(first, second), "MobileTooltipText.GetSnippets must return cached TextSnippet[] on hit");
        check(!ReferenceEquals(first, tinted), "MobileTooltipText.GetSnippets must differentiate distinct colors");
        MobileTooltipText.ClearCache();
        TextSnippet[] afterClear = MobileTooltipText.GetSnippets("Damage: 42", Color.White);
        check(!ReferenceEquals(first, afterClear), "MobileTooltipText.ClearCache must drop cached TextSnippet[] entries");
        MobileTooltipText.ClearCache();
    }

    private static void TestMobileResourceLayoutFitHud(Action<bool, string> check)
    {
        // Unobstructed box returns clamped anchor immediately.
        Rectangle box = new(100, 50, 80, 40);
        Rectangle[] emptyObstacles = [Rectangle.Empty, new Rectangle(500, 500, 50, 50)];
        Rectangle free = MobileResourceLayoutSystem.FitHud(box, emptyObstacles, 800, 480, 4);
        check(free == box, $"Unobstructed FitHud should return anchor unchanged (got {free})");

        // Box overlapping duplicate-edge obstacles moves to the nearest free edge.
        Rectangle[] obstacles = [
            new Rectangle(90, 40, 120, 60),
            new Rectangle(90, 40, 120, 60),
            new Rectangle(0, 0, 800, 40),
        ];
        Rectangle fitted = MobileResourceLayoutSystem.FitHud(box, obstacles, 800, 480, 4);
        check(!fitted.Intersects(new Rectangle(86, 36, 128, 68)) && fitted.Y >= 44,
            $"FitHud must resolve obstacle overlap cleanly (got {fitted})");
    }

    private static void TestMobileControlsTextFlattenedLookup(Action<bool, string> check)
    {
        var activeProp = typeof(LanguageManager).GetProperty(nameof(LanguageManager.ActiveCulture))!;
        GameCulture originalCulture = Language.ActiveCulture;
        try {
            activeProp.SetValue(LanguageManager.Instance, GameCulture.FromCultureName(GameCulture.CultureName.English));
            string englishCircle = MobileControlsText.Get("ControlCircle");
            check(englishCircle == "Circle",
                $"English MobileControlsText lookup should resolve ControlCircle (got '{englishCircle}')");
            check(MobileControlsText.Get("NonExistentKey_Wave1") == "NonExistentKey_Wave1",
                "Unknown key falls back to returning the key itself");
            string formatted = MobileControlsText.Get("FieldLabel", "HP");
            check(formatted == "HP:", $"Formatted lookup should expand placeholders (got '{formatted}')");

            // Warm cache, then verify 0-byte allocation on repeated single-key lookups.
            _ = MobileControlsText.Get("ControlCircle");
            long before = GC.GetAllocatedBytesForCurrentThread();
            for (int i = 0; i < 500; i++) {
                _ = MobileControlsText.Get("ControlCircle");
            }
            long allocated = GC.GetAllocatedBytesForCurrentThread() - before;
            check(allocated == 0, $"Flattened MobileControlsText.Get(key) must allocate 0 bytes on steady calls (got {allocated})");

            // Switching culture updates cached flat dictionary and preserves English fallback.
            activeProp.SetValue(LanguageManager.Instance, GameCulture.FromCultureName(GameCulture.CultureName.Chinese));
            string zhCircle = MobileControlsText.Get("ControlCircle");
            check(!string.IsNullOrEmpty(zhCircle) && zhCircle != "Circle" && zhCircle != "ControlCircle",
                $"Chinese MobileControlsText lookup should return localized value (got '{zhCircle}')");
            check(MobileControlsText.Get("NonExistentKey_Wave1") == "NonExistentKey_Wave1",
                "Unknown key still falls back to key under non-English culture");
        }
        finally {
            activeProp.SetValue(LanguageManager.Instance, originalCulture);
        }
    }

    private static void TestMobileBossBarCompiledAccessors(Action<bool, string> check)
    {
        FieldInfo npcField = typeof(SyntheticBossRow).GetField("NPCIndex", BindingFlags.Instance | BindingFlags.NonPublic)!;
        Func<object, int> getNpcIndex = MobileBossBarSystem.CreateNpcIndexGetter(typeof(SyntheticBossRow), npcField);
        var row = new SyntheticBossRow(73);
        check(getNpcIndex(row) == 73, "Compiled NPCIndex getter reads private int field");

        long beforeNpc = GC.GetAllocatedBytesForCurrentThread();
        for (int i = 0; i < 500; i++) {
            if (getNpcIndex(row) != 73) throw new Exception("Unexpected NPCIndex");
        }
        long allocNpc = GC.GetAllocatedBytesForCurrentThread() - beforeNpc;
        check(allocNpc == 0, $"Compiled NPCIndex getter must allocate 0 bytes (got {allocNpc})");

        FieldInfo phaseField = typeof(SyntheticBossStyle).GetField(nameof(SyntheticBossStyle.PhaseInfos))!;
        Func<int, bool> hasPhase = MobileBossBarSystem.CreatePhaseInfoLookup(phaseField);
        SyntheticBossStyle.PhaseInfos = null;
        check(!hasPhase(10), "Compiled PhaseInfos lookup returns false safely when field is null");
        SyntheticBossStyle.PhaseInfos = new Dictionary<int, string> { [42] = "phase" };
        check(hasPhase(42) && !hasPhase(99), "Compiled PhaseInfos lookup matches dictionary keys");

        long beforePhase = GC.GetAllocatedBytesForCurrentThread();
        for (int i = 0; i < 500; i++) {
            _ = hasPhase(42);
            _ = hasPhase(99);
        }
        long allocPhase = GC.GetAllocatedBytesForCurrentThread() - beforePhase;
        check(allocPhase == 0, $"Compiled PhaseInfos lookup must allocate 0 bytes (got {allocPhase})");

        PropertyInfo customAiProp = typeof(SyntheticBossStyle).GetProperty(nameof(SyntheticBossStyle.CanUseCustomAIs))!;
        Func<bool> getCustomAi = MobileBossBarSystem.CreateStaticBoolGetter(customAiProp);
        SyntheticBossStyle.CanUseCustomAIs = false;
        check(!getCustomAi(), "Compiled static bool getter reads false");
        SyntheticBossStyle.CanUseCustomAIs = true;
        check(getCustomAi(), "Compiled static bool getter reads true");

        FieldInfo oneToManyField = typeof(SyntheticBossStyle).GetField(nameof(SyntheticBossStyle.OneToMany))!;
        Func<Dictionary<int, int[]>> getOneToMany = MobileBossBarSystem.CreateStaticFieldGetter<Dictionary<int, int[]>>(oneToManyField);
        SyntheticBossStyle.OneToMany = null;
        check(getOneToMany() == null, "Compiled OneToMany getter returns null when unset");
        var map = new Dictionary<int, int[]> { [1] = [2, 3] };
        SyntheticBossStyle.OneToMany = map;
        check(ReferenceEquals(getOneToMany(), map), "Compiled OneToMany getter returns live static dictionary");
        SyntheticBossStyle.PhaseInfos = null;
        SyntheticBossStyle.OneToMany = null;
    }

    private static void TestMobileInventoryNativeFlags(Action<bool, string> check)
    {
        // All private tML fields expected by UnsafeAccessor must validate cleanly against game references.
        check(MobileInventoryNative.CanDrawModSlots, "MobileInventoryNative.CanDrawModSlots must resolve tML accessory slot fields");
        check(MobileInventoryNative.CanCraft, "MobileInventoryNative.CanCraft must resolve Main.CraftItem");
    }
}
