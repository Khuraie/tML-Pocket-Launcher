using System;
using System.Collections;
using System.Collections.Generic;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameInput;
using Terraria.UI;

namespace MobileJoystick;

internal readonly record struct ExternalUiBounds(string Name, Rectangle Bounds, string AdapterId = null, bool HideOnButtonOverlap = false);

public sealed partial class MobileExternalUiSystem
{
	internal static void CollectBounds(List<ExternalUiBounds> result)
	{
		result.Clear();
		if (Main.gameMenu || Main.mapFullscreen || Main.hideUI || MobileJoystickConfig.Instance?.EnableMobileControls != true) return;
		var screen = new Rectangle(0, 0, PlayerInput.RealScreenWidth, PlayerInput.RealScreenHeight);
		if (screen.Width <= 0 || screen.Height <= 0) return;

		foreach (var adapter in ExternalUiLayoutRegistry.Registered)
			if (adapter.Visible) AddBounds(result, adapter.Name, adapter.Bounds, screen, adapter.Id);
		foreach (var panel in drawingLegacyBounds) AddBounds(result, panel.Name, panel.Bounds, screen);

		foreach (var panel in drawingInterfaces)
			if (ReferenceEquals(panel.Interface.CurrentState, panel.State))
				CollectTerrariaChildren(result, panel.State, panel.LayerName, panel.Scale, screen);
		CollectImproveBounds(result, screen);
		CollectSilkyBounds(result, screen);
		if (MobileChatSystem.TryGetClosedHistoryBounds(screen, out var history))
			result.Add(new ExternalUiBounds("Closed chat history", history, HideOnButtonOverlap: true));
	}

	private static void CollectTerrariaChildren(List<ExternalUiBounds> result, UIElement root, string name,
		float scale, Rectangle screen)
	{
		foreach (UIElement child in root.Children) {
			if (child.IgnoresMouseInteraction) continue;
			CalculatedStyle style = child.GetDimensions();
			Rectangle bounds = ScreenBounds(style.X, style.Y, style.Width, style.Height, scale);
			if (CoversViewport(bounds, screen)) {
				CollectTerrariaChildren(result, child, name, scale, screen);
				continue;
			}
			AddBounds(result, name, bounds, screen);
		}
	}

	private static bool CoversViewport(Rectangle bounds, Rectangle screen) =>
		bounds.Left <= screen.Left + 2 && bounds.Top <= screen.Top + 2
		&& bounds.Right >= screen.Right - 2 && bounds.Bottom >= screen.Bottom - 2;

	private static Rectangle ScreenBounds(float x, float y, float width, float height, float scale)
		=> new((int)MathF.Floor(x * scale), (int)MathF.Floor(y * scale),
			(int)MathF.Ceiling((x + width) * scale) - (int)MathF.Floor(x * scale),
			(int)MathF.Ceiling((y + height) * scale) - (int)MathF.Floor(y * scale));

	private static void AddBounds(List<ExternalUiBounds> result, string name, Rectangle bounds, Rectangle screen, string adapterId = null)
	{
		bounds = Rectangle.Intersect(bounds, screen);
		if (bounds.Width <= 1 || bounds.Height <= 1) return;
		foreach (var existing in result)
			if (existing.Bounds.Contains(bounds) && (existing.AdapterId != null || existing.Name == name)) return;
		result.Add(new ExternalUiBounds(name, bounds, adapterId));
	}
}
