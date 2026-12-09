using System;
using Microsoft.Xna.Framework;
using ReLogic.Utilities;
using Terraria.Audio;
using Terraria.ID;

namespace MobileJoystick;

internal static class MobileSettingsTouchAudio
{
    [ThreadStatic] private static int depth;

    internal static void Load() => On_SoundEngine.PlaySound_refSoundStyle_Nullable1_SoundUpdateCallback += PlaySound;

    internal static void Unload() => On_SoundEngine.PlaySound_refSoundStyle_Nullable1_SoundUpdateCallback -= PlaySound;

    // UI callbacks can synchronously enter another UI update on the game thread.
    internal static Scope Enter() => new(true);

    internal readonly struct Scope : IDisposable
    {
        private readonly bool active;

        internal Scope(bool active)
        {
            this.active = active;
            if (active) depth++;
        }

        public void Dispose()
        {
            if (active) depth--;
        }
    }

    private static SlotId PlaySound(On_SoundEngine.orig_PlaySound_refSoundStyle_Nullable1_SoundUpdateCallback orig,
        ref SoundStyle style, Vector2? position, SoundUpdateCallback updateCallback)
    {
        if (depth > 0 && position == null && style.SoundPath == SoundID.MenuTick.SoundPath)
            return SlotId.Invalid;
        return orig(ref style, position, updateCallback);
    }
}
