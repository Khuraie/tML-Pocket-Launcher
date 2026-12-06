using System;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;

namespace MobileJoystick;

public partial class MobileMinimapSystem
{
	// A resource pack can replace a texture without changing the selected theme. Keep
	// weak keys so the cache follows the actual artwork and doesn't retain old packs.
	private readonly System.Runtime.CompilerServices.ConditionalWeakTable<Texture2D, MeasuredAperture> apertures = new();
	private sealed record MeasuredAperture(Rectangle Source);

	private static MeasuredAperture MeasureTexture(Texture2D texture)
	{
		int width = texture.Width, height = texture.Height;
		if (texture.Format != SurfaceFormat.Color || (long)width * height > 1_048_576)
			return new(Rectangle.Empty);
		var pixels = new Color[width * height];
		try {
			texture.GetData(pixels);
		} catch (Exception e) when (e is not OutOfMemoryException) {
			MobileControlsSession.Logger.Warn($"Could not read minimap frame pixels; using the theme opening ({e.Message}).");
			return new(Rectangle.Empty);
		}
		return new(FindAperture(pixels, width, height));
	}

	// Only the transparent region connected to the center is the window. A bounding
	// box over all transparent pixels would also include the exterior and leaf tips.
	internal static Rectangle FindAperture(Color[] pixels, int width, int height)
	{
		int cx = width / 2, cy = height / 2, seed = cy * width + cx;
		if (pixels[seed].A >= 128) return Rectangle.Empty;
		int left = cx, right = cx, top = cy, bottom = cy;
		var queue = new int[pixels.Length];
		int count = 0;
		void Visit(int i) {
			if (pixels[i].A >= 128) return;
			pixels[i] = Color.White;
			queue[count++] = i;
		}
		Visit(seed);
		for (int n = 0; n < count; ++n) {
			int i = queue[n], x = i % width, y = i / width;
			// Open artwork has no enclosed window. Use that theme's fallback.
			if (x == 0 || x == width - 1 || y == 0 || y == height - 1) return Rectangle.Empty;
			left = Math.Min(left, x); right = Math.Max(right, x);
			top = Math.Min(top, y); bottom = Math.Max(bottom, y);
			Visit(i - 1); Visit(i + 1); Visit(i - width); Visit(i + width);
		}
		return new Rectangle(left, top, right - left + 1, bottom - top + 1);
	}

	private bool DrawsSliced(Texture2D texture) => (texture.Width != FrameWidth || texture.Height != FrameHeight)
		&& importedOpening.Right < texture.Width && importedOpening.Bottom < texture.Height;

	private Rectangle ViewportOpening(Texture2D texture)
	{
		Rectangle source = apertures.GetValue(texture, MeasureTexture).Source;
		if (source.IsEmpty) return mobileOpening;
		return ProjectAperture(source, texture.Width, texture.Height, importedOpening, mobileOpening, DrawsSliced(texture));
	}

	internal static Rectangle ProjectAperture(Rectangle source, int width, int height, Rectangle imported, Rectangle mobile, bool sliced)
	{
		// Use the same piecewise transform as DrawMobileFrame. The actual hole can
		// extend across the importer's nine-slice guides on any of its four sides.
		static float Edge(int p, int size, int dst, int s1, int s2, int d1, int d2, bool sliced) {
			if (!sliced) return p * (float)dst / size;
			if (p < s1) return p * (float)d1 / s1;
			if (p <= s2) return d1 + (p - s1) * (float)(d2 - d1) / (s2 - s1);
			return d2 + (p - s2) * (float)(dst - d2) / (size - s2);
		}
		float X(int x) => Edge(x, width, FrameWidth, imported.Left, imported.Right, mobile.Left, mobile.Right, sliced);
		float Y(int y) => Edge(y, height, FrameHeight, imported.Top, imported.Bottom, mobile.Top, mobile.Bottom, sliced);
		// Round outwards and overlap the rim by one logical pixel for filtering at fractional HUD scales.
		int left = Math.Max(0, (int)MathF.Floor(X(source.Left)) - 1);
		int top = Math.Max(0, (int)MathF.Floor(Y(source.Top)) - 1);
		int right = Math.Min(FrameWidth, (int)MathF.Ceiling(X(source.Right)) + 1);
		int bottom = Math.Min(FrameHeight, (int)MathF.Ceiling(Y(source.Bottom)) + 1);
		return new Rectangle(left, top, right - left, bottom - top);
	}
}
