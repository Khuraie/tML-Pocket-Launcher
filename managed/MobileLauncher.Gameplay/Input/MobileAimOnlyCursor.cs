using System;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameInput;

namespace MobileJoystick;

internal static partial class MobileJoystickInput
{
    private static Vector2? parkedCursor;
    private static Vector2? aimOnlyStickPosition;
    internal static bool AimStickHeld => attackFingerId != int.MinValue;
    internal static bool AimOnlyStickHeld => AimStickHeld || launcherCursorActive;
    internal static bool AimOnlyWorld => AimOnlyMode && CanUseWorldItem && !Main.playerInventory;
    internal static Vector2 AimOnlyCursor => ClampCursor(parkedCursor ?? MobileWorldInteraction.ToScreen(Main.LocalPlayer.MountedCenter));

    private static Vector2 ClampCursor(Vector2 point) => Vector2.Clamp(point, Vector2.Zero,
        new Vector2(Math.Max(0, PlayerInput.RealScreenWidth - 1), Math.Max(0, PlayerInput.RealScreenHeight - 1)));

    private static void MoveAimOnlyStickCursor(Vector2 delta)
    {
        // Keep distance past the edge so reversing the same drag does not leave an offset.
        Vector2 position = (aimOnlyStickPosition ?? AimOnlyCursor) + delta;
        aimOnlyStickPosition = position;
        parkedCursor = ClampCursor(position);
    }

    internal static void KeepAimOnlyCursorParked() => parkedCursor = AimOnlyCursor;

    internal static void ParkAimOnlyCursor(Vector2 screen)
    {
        parkedCursor = ClampCursor(screen);
        aimOnlyStickPosition = null;
    }
}
