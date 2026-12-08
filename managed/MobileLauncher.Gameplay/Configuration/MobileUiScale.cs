using System;
using Microsoft.Xna.Framework;
using Mono.Cecil;
using Mono.Cecil.Cil;
using MonoMod.Cil;
using Terraria;
using Terraria.GameInput;

namespace MobileJoystick;

internal static class MobileUiScale
{
	internal const float Minimum = .5f, Maximum = 1f, Default = 1f;
	internal static float Preference(float value) => float.IsFinite(value) ? Math.Clamp(value, Minimum, Maximum) : Default;
	internal static float SliderValue => Preference(Main.UIScaleWanted);
	// At 100% the phone HUD uses its existing artwork and spacing calibration.
	private const float FullHudRatio = 1.05f;
	internal static float HudRatio => FullHudRatio * SliderValue;

	internal const float MinimapMinimum = .5f, MinimapMaximum = 1f, MinimapDefault = .7f;
	internal static float MinimapPreference(float value) => float.IsFinite(value) ? Math.Clamp(value, MinimapMinimum, MinimapMaximum) : MinimapDefault;

	internal static float MinimapRatio(float mapPreference)
	{
		const float smallest = .5f * FullHudRatio;
		float mapProgress = (MinimapPreference(mapPreference) - MinimapMinimum) / (MinimapMaximum - MinimapMinimum);
		return (smallest + (2f - smallest) * mapProgress) * SliderValue;
	}

	internal static Point NativeMinimapSize(Point texture, float uiScale, float preference)
	{
		int width = Math.Max(1, (int)MathF.Round(texture.X * uiScale * MinimapPreference(preference)));
		return new(width, Math.Max(1, (int)MathF.Round(width * (texture.Y / (float)texture.X))));
	}

	internal static Point CompactMinimapSize(int screenWidth, int screenHeight, float preference)
	{
		float resolution = Math.Min(screenHeight / 1080f, screenWidth / 1920f);
		int width = Math.Max(1, (int)MathF.Round(360f * resolution * MinimapRatio(preference)));
		return new(width, Math.Max(1, (int)MathF.Round(width * (MobileMinimapSystem.FrameHeight / (float)MobileMinimapSystem.FrameWidth))));
	}

	// Mod toolbars share Terraria's coordinate system for drawing, clipping and pointer input.
	private static bool usingGameplayScale;

	internal static void SetZoomUI(On_PlayerInput.orig_SetZoom_UI orig)
	{
		if (!Main.gameMenu && MobileJoystickConfig.Instance?.EnableMobileControls == true) {
			float maximum = Math.Min(2f, Main.instance.UIScaleMax);
			float effective = maximum * SliderValue;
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

	// Preserve the engine's first-run flag and save sequence, supplying the mobile default.
	internal static void PickDefault(ILContext il)
	{
		var cursor = new ILCursor(il);
		if (!cursor.TryGotoNext(i => i.MatchStsfld<Main>("newDefaultUIScale"))) return;
		cursor.Emit(OpCodes.Pop);
		cursor.Emit(OpCodes.Ldc_R4, Default);
	}

	internal static void LoadPreference(ILContext il)
	{
		// Change only the fallback passed to Preferences.Get<float>("MapScale", ...).
		var mapCursor = new ILCursor(il);
		if (mapCursor.TryGotoNext(MoveType.After, i => i.MatchLdstr("MapScale"), i => i.MatchLdsfld<Main>("InitialMapScale"))) {
			mapCursor.Prev.OpCode = OpCodes.Ldc_R4;
			mapCursor.Prev.Operand = MinimapDefault;
		}

		var cursor = new ILCursor(il);
		if (!cursor.TryGotoNext(MoveType.After, i => i.MatchLdstr("UIScale")) ||
			!cursor.TryGotoNext(i => i.Operand is MethodReference m && m.DeclaringType.FullName == "Terraria.IO.Preferences" && m.Name == "Get")) return;
		// Replace the display-density fallback, then normalize existing saved percentages.
		cursor.Emit(OpCodes.Pop);
		cursor.Emit(OpCodes.Ldc_R4, Default);
		cursor.Index++;
		cursor.EmitDelegate<Func<float, float>>(Preference);
	}

	internal static void LimitNativeSlider(ILContext il)
	{
		var cursor = new ILCursor(il);
		if (!cursor.TryGotoNext(i => i.MatchLdsfld<Main>("temporaryGUIScaleSlider"), i => i.MatchLdcR4(.5f),
			i => i.MatchSub(), i => i.MatchLdcR4(1.5f), i => i.MatchDiv())) return;
		var readRange = cursor.Next.Next.Next.Next;
		if (!cursor.TryGotoNext(i => i.MatchLdcR4(1.5f), i => i.MatchMul(), i => i.MatchLdcR4(.5f),
			i => i.MatchAdd(), i => i.MatchStsfld<Main>("temporaryGUIScaleSlider"))) return;
		readRange.Operand = cursor.Next.Operand = Maximum - Minimum;
	}

	// Terraria mobile's Classic layout uses 738 logical units vertically.
	internal static float StatusPixels(int width, int height)
		=> Math.Min(height, width * (9f / 16f)) / 738f * HudRatio;

	internal static float EditorPixels(int width, int height)
	{
		const float fullEditorRatio = 1f + (FullHudRatio - 1f) * .15f;
		float fullSize = Math.Min(width / 1440f, height / 720f) * fullEditorRatio;
		return Math.Min(fullSize, Math.Min(width, height) / 560f) * SliderValue;
	}

	internal static float InventoryScale(int width, int height)
	{
		// A 48-unit inventory cell was 94 pixels at 1080p on the default 100% layout.
		float resolution = Math.Min(height / 1080f, width / 1920f);
		int fullCell = Math.Max(16, (int)(50f * (1.8f * resolution * FullHudRatio)));
		return fullCell / 48f * SliderValue;
	}
}
