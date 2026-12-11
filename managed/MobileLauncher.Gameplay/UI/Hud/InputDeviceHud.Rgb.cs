using System;
using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;

namespace MobileJoystick;

internal static partial class InputDeviceHud
{
	private static readonly Color RgbDeck = new Color(10, 14, 22) * .96f;
	private static readonly Color RgbFace = new(25, 31, 43), RgbHome = new(32, 43, 54);
	private static readonly Color[] Spectrum = {
		new(255,64,112), new(255,146,59), new(240,222,77), new(63,238,153),
		new(43,212,247), new(90,123,255), new(186,92,255), new(255,64,173)
	};
	private const int Columns = 24, GridRows = 12, MaskPadding = 8;
	private static readonly VertexPositionColorTexture[] rgbVertices = new VertexPositionColorTexture[(Columns + 1) * (GridRows + 1)];
	private static readonly short[] rgbIndices = GridIndices();
	private static BasicEffect rgbEffect;
	private static Texture2D keyboardLights, mouseLights;

	internal static void UnloadRgb()
	{
		keyboardLights?.Dispose(); keyboardLights = null;
		mouseLights?.Dispose(); mouseLights = null;
		rgbEffect?.Dispose(); rgbEffect = null;
		keyboardFoil.Dispose();
		mouseFoil.Dispose();
		foilEffect?.Dispose(); foilEffect = null;
	}

	private static short[] GridIndices()
	{
		var indices = new short[Columns * GridRows * 6];
		int n = 0;
		for (int y = 0; y < GridRows; y++) for (int x = 0; x < Columns; x++) {
			short a = (short)(y * (Columns + 1) + x), b = (short)(a + 1);
			short c = (short)(a + Columns + 1), d = (short)(c + 1);
			indices[n++] = a; indices[n++] = b; indices[n++] = c;
			indices[n++] = b; indices[n++] = d; indices[n++] = c;
		}
		return indices;
	}

	// One grayscale texture per device shape, shared by every scale, placement and preset.
	// The GPU interpolates the spectrum across the whole mask in one indexed draw.
	private static void DrawRgb(SpriteBatch batch, Rectangle panel, bool keyboard, float opacity)
	{
		var device = batch.GraphicsDevice;
		if (rgbEffect != null && (rgbEffect.IsDisposed || rgbEffect.GraphicsDevice != device)) UnloadRgb();
		rgbEffect ??= new BasicEffect(device) { TextureEnabled = true, VertexColorEnabled = true };
		ref Texture2D mask = ref (keyboard ? ref keyboardLights : ref mouseLights);
		if (mask == null || mask.IsDisposed) mask = CreateLightMask(device, keyboard);
		float padX = (float)MaskPadding / (mask.Width - 2 * MaskPadding);
		float padY = (float)MaskPadding / (mask.Height - 2 * MaskPadding);
		float time = (Environment.TickCount64 % 5120L) / 5120f;
		int n = 0;
		for (int row = 0; row <= GridRows; row++) {
			float v = (float)row / GridRows, y = v * (1f + 2f * padY) - padY;
			for (int col = 0; col <= Columns; col++) {
				float u = (float)col / Columns, x = u * (1f + 2f * padX) - padX;
				float wave = keyboard ? .94f * x + .20f * y : .46f * x + .58f * y;
				float hue = wave - time;
				float index = (hue - MathF.Floor(hue)) * Spectrum.Length;
				int i = (int)index;
				var color = Color.Lerp(Spectrum[i % Spectrum.Length], Spectrum[(i + 1) % Spectrum.Length], index - i);
				rgbVertices[n++] = new(new Vector3(panel.X + panel.Width * x, panel.Y + panel.Height * y, 0f), color, new Vector2(u, v));
			}
		}

		// Both HUD and editor callers have a deferred screen-space batch with identity transform.
		batch.End();
		try {
			var view = device.Viewport;
			rgbEffect.Projection = Matrix.CreateOrthographicOffCenter(0, view.Width, view.Height, 0, 0, 1);
			rgbEffect.Texture = mask;
			rgbEffect.Alpha = opacity;
			device.BlendState = BlendState.AlphaBlend;
			device.DepthStencilState = DepthStencilState.None;
			device.RasterizerState = RasterizerState.CullNone;
			device.SamplerStates[0] = SamplerState.LinearClamp;
			rgbEffect.CurrentTechnique.Passes[0].Apply();
			device.DrawUserIndexedPrimitives(PrimitiveType.TriangleList, rgbVertices, 0, rgbVertices.Length, rgbIndices, 0, rgbIndices.Length / 3);
		} finally {
			batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.LinearClamp,
				DepthStencilState.None, RasterizerState.CullCounterClockwise);
		}
	}

	private static Texture2D CreateLightMask(GraphicsDevice device, bool keyboard)
	{
		var panel = new Rectangle(MaskPadding, MaskPadding, keyboard ? 1130 : 238, keyboard ? 484 : 342);
		int width = panel.Width + 2 * MaskPadding, height = panel.Height + 2 * MaskPadding;
		var pixels = new Color[width * height];
		Paint(panel, keyboard ? 0f : .38f, 1.25f, 1f);
		for (int i = -1; i <= 1; i++) Paint(GripLine(panel, i), 0f, 0f, .95f, fill: true);
		if (keyboard) {
			var layout = new List<(Cap Cap, Rectangle Box)>(80);
			FillKeyLayout(panel, layout);
			foreach (var (_, box) in layout) Paint(box, .12f, .80f, .84f);
		} else {
			Paint(MouseButton(panel, false), .12f, .90f, .90f);
			Paint(MouseButton(panel, true), .12f, .90f, .90f);
			var wheel = Wheel(panel);
			// The wheel sits in front of the inner edges of both buttons.
			Paint(wheel, .38f, .95f, .94f, coverInterior: true);
			for (int i = 0; i < 3; i++) Paint(PadLine(panel, i), 0f, 0f, .88f, fill: true);
		}
		var texture = new Texture2D(device, width, height);
		texture.SetData(pixels);
		return texture;

		void Paint(Rectangle box, float radius, float halfStroke, float strength, bool fill = false, bool coverInterior = false)
		{
			int left = Math.Max(0, box.Left - MaskPadding), right = Math.Min(width, box.Right + MaskPadding);
			int top = Math.Max(0, box.Top - MaskPadding), bottom = Math.Min(height, box.Bottom + MaskPadding);
			float rx = box.Width * radius, ry = box.Height * radius;
			for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
				float dx = MathF.Abs(x + .5f - (box.X + box.Width * .5f)) - box.Width * .5f;
				float dy = MathF.Abs(y + .5f - (box.Y + box.Height * .5f)) - box.Height * .5f;
				float distance = Math.Max(dx, dy);
				if (radius > 0f && dx > -rx && dy > -ry) {
					// Match the stretched round mask used by NativeControlTheme.DrawKeycap.
					float u = 1f + dx / rx, v = 1f + dy / ry;
					float gradient = MathF.Sqrt(u * u / (rx * rx) + v * v / (ry * ry));
					distance = (u * u + v * v - 1f) / Math.Max(.0001f, 2f * gradient);
				}
				int at = y * width + x;
				if (coverInterior && distance < 0f) pixels[at] = Color.Transparent;
				float d = Math.Max(0f, (fill ? distance : MathF.Abs(distance)) - halfStroke);
				if (d >= MaskPadding) continue;
				float core = Math.Clamp(1f - d, 0f, 1f), glow = 1f - d / MaskPadding;
				byte alpha = (byte)(255f * strength * (.69f * core + .31f * glow * glow * glow));
				if (alpha > pixels[at].A) pixels[at] = new Color(alpha, alpha, alpha, alpha);
			}
		}
	}
}
