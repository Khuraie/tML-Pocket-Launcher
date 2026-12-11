using System;
using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;

namespace MobileJoystick;

internal static partial class InputDeviceHud
{
	private static readonly Color FoilWhite = new(255, 254, 248);
	private static readonly PanelPalette FoilPalette = new(Color.White, Color.White, Color.White,
		Color.White * .94f, FoilWhite, Color.White);
	private static readonly FoilPanel keyboardFoil = new(), mouseFoil = new();
	private static BasicEffect foilEffect;

	private static void DrawPanelKeycap(SpriteBatch batch, Rectangle bounds, Color tint, bool transparent, bool round = false, bool pressed = false)
	{
		if (!transparent || pressed)
			NativeControlTheme.DrawKeycap(batch, bounds, transparent ? tint * .30f : tint, round);
	}

	// Local-space geometry keeps the preview's 1/3/5-pixel insets at any aspect ratio.
	// Retain one mesh per device. Moving a panel changes only its transform.
	private sealed class FoilPanel
	{
		private VertexBuffer buffer;
		private int count, width, height;

		internal void Dispose()
		{
			buffer?.Dispose();
			buffer = null;
		}

		internal void Draw(GraphicsDevice device, Rectangle bounds, bool keyboard)
		{
			if (buffer == null || buffer.IsDisposed || buffer.GraphicsDevice != device || width != bounds.Width || height != bounds.Height) {
				var vertices = new List<VertexPositionColor>();
				var local = new Rectangle(0, 0, bounds.Width, bounds.Height);
				AppendFoil(vertices, local, keyboard ? 0f : .38f, shell: true);
				if (keyboard) {
					foreach (var (_, key) in caps) {
						var box = key;
						box.Offset(-bounds.X, -bounds.Y);
						AppendFoil(vertices, box, .12f, shell: false);
					}
				} else {
					AppendFoil(vertices, MouseButton(local, right: false), .12f, shell: false);
					AppendFoil(vertices, MouseButton(local, right: true), .12f, shell: false);
					AppendFoil(vertices, Wheel(local), .38f, shell: false);
				}
				Dispose();
				count = vertices.Count;
				buffer = new VertexBuffer(device, typeof(VertexPositionColor), count, BufferUsage.WriteOnly);
				buffer.SetData(vertices.ToArray());
				width = bounds.Width;
				height = bounds.Height;
			}
			device.SetVertexBuffer(buffer);
			device.DrawPrimitives(PrimitiveType.TriangleList, 0, count / 3);
		}
	}

	private static void DrawFoil(SpriteBatch batch, Rectangle bounds, bool keyboard, float opacity)
	{
		var device = batch.GraphicsDevice;
		batch.End();
		try {
			if (foilEffect == null || foilEffect.IsDisposed || foilEffect.GraphicsDevice != device) {
				foilEffect?.Dispose();
				foilEffect = new BasicEffect(device) { VertexColorEnabled = true };
			}
			var view = device.Viewport;
			foilEffect.Projection = Matrix.CreateOrthographicOffCenter(0, view.Width, view.Height, 0, 0, 1);
			foilEffect.World = Matrix.CreateTranslation(bounds.X, bounds.Y, 0);
			foilEffect.Alpha = opacity;
			device.BlendState = BlendState.AlphaBlend;
			device.DepthStencilState = DepthStencilState.None;
			device.RasterizerState = RasterizerState.CullNone;
			foilEffect.CurrentTechnique.Passes[0].Apply();
			(keyboard ? keyboardFoil : mouseFoil).Draw(device, bounds, keyboard);
		} finally {
			device.SetVertexBuffer(null);
			batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.LinearClamp,
				DepthStencilState.None, RasterizerState.CullCounterClockwise);
		}
	}

	private static void AppendFoil(List<VertexPositionColor> vertices, Rectangle box, float radius, bool shell)
	{
		float w = box.Width, h = box.Height;
		var center = new Vector2(w / 2, h / 2);
		var fill = new Color(251, 251, 247) * (shell ? .038f : .085f);
		var shadow = Color.Lerp(fill, new Color(30, 39, 45), .49f);
		var silver = Color.Lerp(shadow, FoilWhite, .90f);
		int steps = radius == 0f ? 0 : Math.Clamp((int)MathF.Ceiling(MathF.Sqrt(radius * Math.Max(w, h))), 4, 32);
		int points = 4 * (steps + 1);
		var outer = Contour(0f);
		var hair = Contour(1f);
		var rim = Contour(3f);
		var inner = Contour(5f);
		for (int i = 0; i < points; i++) {
			int j = (i + 1) % points;
			Band(outer, hair, i, j, silver);
			Band(hair, rim, i, j, shadow);
			Band(rim, inner, i, j, fill);
			Triangle(inner[i], inner[j], center, fill);
		}
		// Only the top and upper-left section of the innermost ring catches the light.
		// Clip the ring quads to the same two slopes as the reference's four-point mask.
		Span<Vector2> polygon = stackalloc Vector2[8];
		Span<Vector2> clipped = stackalloc Vector2[8];
		for (int i = 0; i < points; i++) {
			int j = (i + 1) % points;
			polygon[0] = rim[i]; polygon[1] = rim[j]; polygon[2] = inner[j]; polygon[3] = inner[i];
			int n = ClipFoil(polygon[..4], clipped, .46f / (.66f * w), 1f / h, .84f);
			n = ClipFoil(clipped[..n], polygon, .38f / (.34f * w), 1f / h, .38f / .34f);
			for (int k = 2; k < n; k++) Triangle(polygon[0], polygon[k - 1], polygon[k], FoilWhite * (.62f * 225f / 255f));
		}

		Vector2[] Contour(float inset)
		{
			float iw = Math.Max(0f, w - 2f * inset), ih = Math.Max(0f, h - 2f * inset);
			var result = new Vector2[points];
			for (int corner = 0; corner < 4; corner++) {
				float sx = corner is 0 or 3 ? -1f : 1f, sy = corner < 2 ? -1f : 1f;
				var arcCenter = center + new Vector2(sx * iw, sy * ih) * (.5f - radius);
				for (int s = 0; s <= steps; s++) {
					float angle = MathHelper.Pi + (corner + s / (float)Math.Max(1, steps)) * MathHelper.PiOver2;
					result[corner * (steps + 1) + s] = arcCenter + new Vector2(iw * MathF.Cos(angle), ih * MathF.Sin(angle)) * radius;
				}
			}
			return result;
		}
		void Band(Vector2[] a, Vector2[] b, int i, int j, Color color)
		{
			Triangle(a[i], a[j], b[j], color);
			Triangle(a[i], b[j], b[i], color);
		}
		void Triangle(Vector2 a, Vector2 b, Vector2 c, Color color)
		{
			vertices.Add(new(new Vector3(a.X + box.X, a.Y + box.Y, 0), color));
			vertices.Add(new(new Vector3(b.X + box.X, b.Y + box.Y, 0), color));
			vertices.Add(new(new Vector3(c.X + box.X, c.Y + box.Y, 0), color));
		}
	}

	private static int ClipFoil(ReadOnlySpan<Vector2> input, Span<Vector2> output, float nx, float ny, float limit)
	{
		if (input.IsEmpty) return 0;
		int count = 0;
		Vector2 prev = input[^1];
		float prevDistance = nx * prev.X + ny * prev.Y - limit;
		foreach (var point in input) {
			float distance = nx * point.X + ny * point.Y - limit;
			if ((prevDistance <= 0) != (distance <= 0))
				output[count++] = Vector2.Lerp(prev, point, prevDistance / (prevDistance - distance));
			if (distance <= 0) output[count++] = point;
			prev = point;
			prevDistance = distance;
		}
		return count;
	}
}
