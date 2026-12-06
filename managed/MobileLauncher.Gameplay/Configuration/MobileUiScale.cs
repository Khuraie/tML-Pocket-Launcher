using System;
using Terraria;
using Terraria.GameInput;

namespace MobileJoystick;

internal static class MobileUiScale
{
	internal static float HudRatio => Math.Clamp(Main.UIScaleWanted, .5f, 2f);

	// The native UI reads one scale for layout, drawing, clipping and pointer input.
	// Keep the slider preference for mobile controls and only change the active UI space.
	private static bool usingGameplayScale;

	// Use the same whole percentages shown by the UI scale slider for older saved values too.
	internal static float MaximumProgress(float wanted) => Math.Clamp((MathF.Round(wanted * 100f) - 100f) / 20f, 0f, 1f);

	private static float GameplayScale(float wanted, float limit)
	{
		if (wanted <= 1f) return Math.Min(wanted, limit);
		return 1f + (Math.Min(2f, limit) - 1f) * MaximumProgress(wanted);
	}

	internal static void SetZoomUI(On_PlayerInput.orig_SetZoom_UI orig)
	{
		if (!Main.gameMenu && MobileJoystickConfig.Instance?.EnableMobileControls == true) {
			float effective = GameplayScale(Main.UIScaleWanted, Main.instance.UIScaleMax);
			if (Main.UIScale != effective) {
				MobileItemDrawing.UiScaleUsed(null) = effective;
				MobileItemDrawing.UiMatrix(null) = Microsoft.Xna.Framework.Matrix.CreateScale(effective, effective, 1f);
			}
			usingGameplayScale = true;
		} else {
			Restore();
		}
		orig();
	}

	internal static void Restore()
	{
		if (usingGameplayScale) Main.FixUIScale();
		usingGameplayScale = false;
	}

	// Terraria mobile's Classic layout uses 738 logical units vertically.
	// Fit the same canvas on narrower displays and keep ultrawide HUD elements proportional.
	internal static float StatusPixels(int width, int height)
		=> Math.Min(height, width * (9f / 16f)) / 738f * HudRatio;

	// Center the mobile slider response at 100%. Higher values grow gently on a phone.
	internal static float Adjustment {
		get {
			float value = HudRatio;
			float upperRange = Math.Max(0f, value - 1.5f);
			return 1f + (value - 1f) * (value < 1f ? .30f : .15f) + .20f * upperRange;
		}
	}

	internal static float Pixels(int width, int height) => Math.Min(width / 1440f, height / 720f) * Adjustment;
}
