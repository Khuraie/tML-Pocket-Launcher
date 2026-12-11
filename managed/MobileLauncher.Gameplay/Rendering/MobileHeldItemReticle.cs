using System;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.GameContent;
using Terraria.ID;

namespace MobileJoystick;

internal sealed class MobileHeldItemReticle : MobileSystem
{
	private const float ReferenceDiameter = 110f, ItemSide = 32f, IdleTipGap = 12.55f, Rim = 2.25f;
	private const int JewelTile = 64;
	private static readonly Vector2[] OutlineOffsets = {
		new(-1, -1), new(0, -1), new(1, -1), new(1, 0),
		new(1, 1), new(0, 1), new(-1, 1), new(-1, 0)
	};
	private static AlphaTestEffect silhouette;
	private static Texture2D jewel;

	public override void Unload()
	{
		silhouette?.Dispose(); silhouette = null;
		jewel?.Dispose(); jewel = null;
	}

	internal static void Draw(SpriteBatch batch, Vector2 center, float diameter, bool preview,
		bool red, float targetRadius, float rotation, float opacity = 1f)
	{
		if (diameter <= 0f || opacity <= 0f) return;
		opacity = Math.Clamp(opacity, 0f, 1f);
		Main.instance.LoadItem(ItemID.Zenith);
		Main.GetItemDrawFrame(ItemID.Zenith, out Texture2D texture, out Rectangle frame);
		if (texture == null || texture.IsDisposed || frame.Width <= 0 || frame.Height <= 0) return;
		float itemScale = ItemSide / Math.Max(frame.Width, frame.Height);
		Vector2 origin = frame.Size() * .5f;
		float tipAngle = -MathF.Atan2(origin.Y, origin.X);
		float reach = origin.Length() * itemScale;
		float unit = diameter / ReferenceDiameter;
		if (preview) {
			// Include the rotated corners and rim inside the menu's allocated diameter.
			float bound = reach + IdleTipGap + origin.Length() * itemScale + 2f * Rim;
			unit = Math.Min(unit, diameter / (2f * bound));
		}
		float nearestTip = preview ? IdleTipGap * unit : Math.Max(IdleTipGap * unit, targetRadius + 4f * unit);
		float radius = nearestTip + (reach + Rim) * unit;
		itemScale *= unit;
		Span<Vector2> positions = stackalloc Vector2[3];
		Span<float> turns = stackalloc float[3];
		for (int i = 0; i < 3; i++) {
			float angle = rotation - MathHelper.PiOver2 + i * (MathHelper.TwoPi / 3f);
			positions[i] = center + new Vector2(MathF.Cos(angle), MathF.Sin(angle)) * radius;
			turns[i] = angle + MathHelper.Pi - tipAngle;
		}
		DrawOutline(batch, texture, frame, origin, positions, turns, itemScale, Rim * unit, red, opacity);
		Color tint = Color.White * opacity;
		for (int i = 0; i < 3; i++)
			batch.Draw(texture, positions[i], frame, tint, turns[i], origin, itemScale, SpriteEffects.None, 0f);

		var device = batch.GraphicsDevice;
		if (jewel == null || jewel.IsDisposed || jewel.GraphicsDevice != device) {
			jewel?.Dispose(); jewel = MakeJewel(device);
		}
		var source = new Rectangle(red ? JewelTile : 0, 0, JewelTile, JewelTile);
		batch.Draw(jewel, center, source, tint, rotation, new Vector2(JewelTile * .5f), 18f / JewelTile * unit, SpriteEffects.None, 0f);
		// The fixed white aiming point is independent of the rotation of the three facets.
		float dot = Math.Max(1f, 2.5f * unit);
		batch.Draw(TextureAssets.MagicPixel.Value, center, new Rectangle(0, 0, 1, 1), tint,
			0f, new Vector2(.5f), dot, SpriteEffects.None, 0f);
	}

	private static void DrawOutline(SpriteBatch batch, Texture2D texture, Rectangle frame, Vector2 origin,
		ReadOnlySpan<Vector2> positions, ReadOnlySpan<float> turns, float scale, float rim, bool red, float opacity)
	{
		var device = batch.GraphicsDevice;
		if (silhouette == null || silhouette.IsDisposed || silhouette.GraphicsDevice != device) {
			silhouette?.Dispose();
			// Full fog in the stock FNA effect outputs FogColor * sampled alpha, including translucent pixels.
			silhouette = new AlphaTestEffect(device) { FogEnabled = true, FogStart = 0f, FogEnd = 0f,
				AlphaFunction = CompareFunction.Always };
		}
		var transform = MobileItemDrawing.Transform(batch);
		var rasterizer = MobileItemDrawing.Rasterizer(batch);
		var view = device.Viewport;
		silhouette.World = transform;
		silhouette.Projection = Matrix.CreateOrthographicOffCenter(0f, view.Width, view.Height, 0f, 0f, 1f);
		silhouette.FogColor = (red ? new Color(204, 24, 44) : new Color(255, 187, 32)).ToVector3();
		silhouette.Alpha = opacity;
		using var saved = new MobileItemDrawing(batch);
		batch.End();
		batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.PointClamp,
			DepthStencilState.None, rasterizer, silhouette, transform);
		for (int i = 0; i < positions.Length; i++) {
			foreach (Vector2 offset in OutlineOffsets)
				batch.Draw(texture, positions[i] + offset * rim, frame, Color.White, turns[i], origin, scale, SpriteEffects.None, 0f);
		}
		batch.End();
	}

	// A two-tile sprite for the gold and red jewel. It has the same three sectors as the item orbit.
	private static Texture2D MakeJewel(GraphicsDevice device)
	{
		var pixels = new Color[JewelTile * JewelTile * 2];
		for (int tile = 0; tile < 2; tile++) {
			bool red = tile == 1;
			Color border = red ? new(67, 12, 27) : new(66, 49, 66);
			Color bright = red ? new(243, 66, 80) : new(255, 225, 144);
			Color dark = red ? new(189, 12, 37) : new(255, 187, 32);
			for (int y = 0; y < JewelTile; y++) for (int x = 0; x < JewelTile; x++) {
				Vector2 p = (new Vector2(x + .5f, y + .5f) / JewelTile - new Vector2(.5f)) * 18f;
				float angle = MathF.IEEERemainder(MathF.Atan2(p.Y, p.X) + MathHelper.PiOver2, MathHelper.TwoPi / 3f);
				float a = Math.Abs(angle);
				float Radius(float tip, float waist) => tip * waist * .8660254f /
					(waist * MathF.Sin(MathHelper.Pi / 3f - a) + tip * MathF.Sin(a));
				float r = p.Length();
				Color color = r > Radius(8.3f, 2.65f) ? Color.Transparent
					: r > Radius(7f, 2.25f) ? border : angle >= 0f ? bright : dark;
				if (r < 2.1f) color = red ? new Color(134, 17, 43) : new Color(174, 112, 43);
				if (r < 1.5f) color = Color.White;
				pixels[y * 2 * JewelTile + tile * JewelTile + x] = color;
			}
		}
		var result = new Texture2D(device, JewelTile * 2, JewelTile);
		result.SetData(pixels);
		return result;
	}
}
