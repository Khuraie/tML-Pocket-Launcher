using System;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using ReLogic.Content;
using Terraria;
using Terraria.GameContent;

namespace MobileJoystick;

internal static class MobileHudArtwork
{
	internal static Texture2D Texture(string name) => UiTextureAssets.Request(
		"MobileJoystick/Assets/MobileHud/" + name, AssetRequestMode.ImmediateLoad).Value;

	internal static bool DrawToolbar(MobileControlButton button, bool pressed = false)
	{
		return DrawToolbar(Main.spriteBatch, button.Action, button.TextureName, button.Bounds, Color.White, pressed);
	}

	internal static bool DrawToolbar(SpriteBatch batch, MobileControlAction action, string textureName,
		Rectangle bounds, Color tint, bool pressed)
	{
		var (glyph, selected) = action switch {
			MobileControlAction.PerformanceDisplay => ("PerformanceGlyph", MobilePerformanceHud.Visible),
			MobileControlAction.KeyboardPanel => ("KeyboardGlyph", InputDeviceHud.KeyboardOpen),
			MobileControlAction.MousePanel => ("MouseMiddleGlyph", InputDeviceHud.MouseOpen),
			MobileControlAction.Chat => MobileChatSystem.IsOpen ? ("HudChatSelected", true) : ("HudChat", false),
			MobileControlAction.MapStyle => Main.mapStyle is 1 or 2 && !Main.mapFullscreen ? ("HudMinimapSelected", true) : ("HudMinimap", false),
			MobileControlAction.Map => Main.mapFullscreen ? ("HudMapSelected", true) : ("HudMap", false),
			_ => (null, false)
		};
		bool opacityButton = action is MobileControlAction.MapAlphaDown or MobileControlAction.MapAlphaUp;
		if (glyph == null && !opacityButton) return false;
		// Saved default layouts use Chat, while new action bindings use ChatBubble.
		if (!MobileControlArtwork.UsesDefaultTexture(textureName, MobileJoystickLayout.GetDefaultTexture(action))
			&& !(action == MobileControlAction.Chat && MobileControlArtwork.UsesDefaultTexture(textureName, "Chat"))) return false;

		if (!MobileInterfaceSkin.DrawPanel(batch, bounds, tint, pressed || selected)) {
			// Fill the square even where the PE or drawn frame has transparent edge pixels.
			batch.Draw(TextureAssets.MagicPixel.Value, bounds, tint.MultiplyRGB(new Color(26, 33, 55)));
			DefaultControlTextures.TryDrawFrame(batch, "HudToolbar", bounds, 10, bounds.Width / 100f, tint);
		}
		Color ink = action == MobileControlAction.PerformanceDisplay && selected ? tint.MultiplyRGB(new Color(255, 207, 104))
			: pressed ? tint : tint * .95f;
		Vector2 center = new(bounds.X + bounds.Width * .5f, bounds.Y + bounds.Height * .5f);
		float size = Math.Min(bounds.Width, bounds.Height) * .72f;
		if (opacityButton || !DefaultControlTextures.TryDraw(batch, glyph, center, size, ink))
			MobileControlArtwork.DrawActionIcon(batch, action, center, size, selected ? tint.MultiplyRGB(new Color(244, 218, 106)) : ink);
		return true;
	}

	internal static void Icon(string name, Rectangle bounds, Color color, float fraction = .8f)
	{
		Texture2D texture = Texture(name);
		Main.spriteBatch.Draw(texture, bounds.Center.ToVector2(), null, color, 0f, texture.Size() * .5f,
			Math.Min(bounds.Width, bounds.Height) * fraction / Math.Max(texture.Width, texture.Height), SpriteEffects.None, 0f);
	}

	internal static void Nine(string name, Rectangle bounds, Color color, float scale)
	{
		if (MobileInterfaceSkin.DrawPanel(Main.spriteBatch, bounds, color, name == "EmoteHeader")) return;
		Texture2D texture = Texture(name);
		// Corners follow the UI scale, never the stretched panel dimensions.
		MobileMenuFrame.Draw(Main.spriteBatch, texture, bounds, color, scale, 10);
	}
}
