using System;
using Terraria;
using Terraria.Audio;
using Terraria.ID;

namespace MobileJoystick;

internal static partial class MobileJoystickInput
{
	private enum AimCategory { Other, Weapon, Tool, Placeable }
	private static bool otherSmartCursor = true;
	private static bool manualAimOnly;
	private static MobileAimMode? lastAimSetting;

	private static AimCategory HeldCategory {
		get {
			if (Main.gameMenu || GetHeldItem() is not { IsAir: false } item) return AimCategory.Other;
			// Picks and axes often deal damage. Furniture and throwable weapons can also have damage.
			if (item.pick > 0 || item.axe > 0 || item.hammer > 0 || item.fishingPole > 0) return AimCategory.Tool;
			if (item.createTile >= 0 || item.createWall > 0 || item.tileWand >= 0) return AimCategory.Placeable;
			if (item.damage > 0) return AimCategory.Weapon;
			return item.useStyle > 0 && !item.consumable ? AimCategory.Tool : AimCategory.Other;
		}
	}

	internal static bool CategoryPlacement => MobileJoystickConfig.Instance?.AimMode == MobileAimMode.ByCategory && HeldCategory == AimCategory.Placeable;
	internal static bool PlaceButtonUsesLeft => CategoryPlacement;
	public static bool AimOnlyMode => CategoryPlacement || manualAimOnly;

	public static bool SmartCursorEnabled => HeldCategory switch {
		AimCategory.Weapon => MobileJoystickConfig.Instance?.WeaponSmartCursor ?? true,
		AimCategory.Tool => MobileJoystickConfig.Instance?.ToolSmartCursor ?? true,
		AimCategory.Placeable => MobileJoystickConfig.Instance?.PlaceableSmartCursor ?? false,
		_ => otherSmartCursor
	};

	private static void ToggleSmartCursor()
	{
		var config = MobileJoystickConfig.Instance;
		bool enabled = !SmartCursorEnabled;
		var category = HeldCategory;
		switch (category) {
			case AimCategory.Weapon: config.WeaponSmartCursor = enabled; break;
			case AimCategory.Tool: config.ToolSmartCursor = enabled; break;
			case AimCategory.Placeable: config.PlaceableSmartCursor = enabled; break;
			default: otherSmartCursor = enabled; break;
		}
		if (category != AimCategory.Other) {
			try { config.SaveFromMobileMenu(); }
			catch (Exception error) when (error is System.IO.IOException or UnauthorizedAccessException) {
				MobileControlsSession.Logger.Warn("Unable to save smart cursor setting", error);
				ShowStatusText(MobileSettingsCatalog.Text("UnableToSaveSettings"));
				return;
			}
		}
		ShowStatusText(MobileSettingsCatalog.Text(enabled ? "SmartCursorEnabled" : "SmartCursorDisabled"));
		SoundEngine.PlaySound(SoundID.MenuTick);
	}
}
