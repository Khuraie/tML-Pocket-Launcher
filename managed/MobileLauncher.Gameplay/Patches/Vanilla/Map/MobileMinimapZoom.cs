using System;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.GameContent;

namespace MobileJoystick;

public partial class MobileMinimapSystem
{
	private const int ZoomButtonCount = 3, ZoomHitSize = 28;
	private bool ShowZoomButtons => UseMobileMap && Main.mapEnabled && !Main.hideUI && Main.hasFocus
		&& MobileJoystickInput.EnabledThisFrame && !MobileJoystickInput.ControlsHidden
		&& !MobileMenuSystem.IsPauseMenuOpen && !MobileMenuSystem.EditingInterfaceLayout && !MobileMenuSystem.EditingCustomControls
		&& !MobileChatSystem.IsOpen && (!MobileInventorySystem.Active || MobileInventorySystem.MinimapVisible)
		&& (NativeFrame is not { } native || ZoomInButtonField?.GetValue(native) == null);

	// In the same logical coordinates as the drawn frame. Leave room for each theme's corner ornament.
	private static Rectangle ZoomHitBox(int index)
	{
		var openings = FrameOpenings(Main.MinimapFrameManagerInstance.ActiveSelectionKeyName);
		Rectangle opening = NativeFrame != null ? openings.imported : openings.mobile;
		return new(opening.Right - (ZoomButtonCount - index) * ZoomHitSize,
			Math.Min(LogicalFrameSize.Y - 5, opening.Bottom + 9) - ZoomHitSize, ZoomHitSize, ZoomHitSize);
	}

	internal static int ZoomButtonAt(Vector2 point)
	{
		var system = MobileControlsSession.Get<MobileMinimapSystem>();
		if (!system.ShowZoomButtons) return -1;
		Rectangle frame = TouchBounds();
		if (!frame.Contains(point.ToPoint()) || frame.Width <= 0) return -1;
		float pixels = frame.Width / (float)LogicalFrameSize.X;
		Point local = new((int)MathF.Floor(point.X / pixels - MathF.Round(frame.X / pixels)),
			(int)MathF.Floor(point.Y / pixels - MathF.Round(frame.Y / pixels)));
		for (int i = 0; i < ZoomButtonCount; i++)
			if (ZoomHitBox(i).Contains(local)) return i;
		return -1;
	}

	internal static void ActivateZoomButton(int index)
	{
		const float step = 1.2f;
		Main.mapMinimapScale = index switch {
			0 => Math.Clamp(Main.mapMinimapScale / step, .2f, 3f),
			1 => Math.Clamp(Main.mapMinimapScale * step, .2f, 3f),
			_ => Main.mapMinimapDefaultScale
		};
	}

	private void DrawZoomButtons(SpriteBatch batch)
	{
		var pixel = TextureAssets.MagicPixel.Value;
		for (int i = 0; i < ZoomButtonCount; i++) {
			Rectangle button = ZoomHitBox(i);
			button.Offset(frameBounds.X, frameBounds.Y);
			button.Inflate(-3, -4);
			batch.Draw(pixel, button, new Color(38, 31, 36));
			button.Inflate(-1, -1);
			batch.Draw(pixel, button, new Color(182, 155, 105));
			button.Inflate(-1, -1);
			batch.Draw(pixel, button, new Color(54, 64, 91));
			Point c = button.Center;
			void Stroke(int x, int y, int w, int h) => batch.Draw(pixel, new Rectangle(c.X + x, c.Y + y, w, h), Color.White);
			if (i < 2) {
				Stroke(-5, -1, 10, 2);
				if (i == 1) Stroke(-1, -5, 2, 10);
			} else {
				// A return arrow that also renders with fonts lacking the reset glyph.
				Stroke(-4, -4, 9, 2); Stroke(3, -3, 2, 7); Stroke(-3, 3, 8, 2);
				Stroke(-5, -4, 2, 2); Stroke(-4, -6, 2, 2); Stroke(-4, -2, 2, 2);
			}
		}
	}
}
