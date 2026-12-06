using System;
using System.Collections.Generic;
using System.Diagnostics;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.GameContent;
using Terraria.GameInput;
using Terraria.Graphics.Effects;
using Terraria.ModLoader;
using ReLogic.Content;
using Terraria.UI;

namespace MobileJoystick;

// Sample the scene before UI drawing so the lens cannot magnify itself.
internal sealed class MobilePrecisionMagnifier : MobileSystem
{
	private bool capturing, capturedScene, warned;
	private Texture2D fallback;
	private Color[] pixels;
	private Rectangle fallbackScreenSample;
	private bool fallbackReady;
	private double nextReadback;
	private const float FrameFractionOfShortEdge = 225f / 1080f;
	private const float VisiblePlayerHeights = 3.6f;
	private static readonly float ScreenHeightCm = float.TryParse(Environment.GetEnvironmentVariable("TML_SCREEN_HEIGHT_CM"),
		System.Globalization.CultureInfo.InvariantCulture, out float cm) && float.IsFinite(cm) && cm >= 1f ? cm : 7f;
	private static double Now => Stopwatch.GetTimestamp() / (double)Stopwatch.Frequency;

	public override void Load()
	{
		if (!Main.dedServ) On_Main.DrawInterface += CaptureBeforeInterface;
	}

	public override void Unload()
	{
		if (!Main.dedServ) On_Main.DrawInterface -= CaptureBeforeInterface;
		SetCapture(false);
		fallback?.Dispose();
		fallback = null;
		pixels = null;
	}

	public override void PostUpdateInput() => SetCapture(MobileWorldInteraction.ShowMagnifier);
	public override void OnWorldUnload() => SetCapture(false);

	private void SetCapture(bool enabled)
	{
		if (enabled == capturing) return;
		capturing = enabled;
		fallbackReady = false;
		nextReadback = 0;
		if (enabled) Filters.Scene.OnPostDraw += SceneCaptured;
		else { Filters.Scene.OnPostDraw -= SceneCaptured; capturedScene = false; }
	}
	private void SceneCaptured() => capturedScene = true;

	internal static Rectangle LensBounds(Vector2 finger, int width, int height)
	{
		int shortEdge = Math.Min(width, height);
		int size = Math.Max(1, (int)MathF.Round(shortEdge * FrameFractionOfShortEdge));
		float pixelsPerCm = height / ScreenHeightCm;
		int gap = Math.Max(1, (int)MathF.Round(.8f * pixelsPerCm));
		int x = (int)finger.X - size / 2;
		int y = (int)finger.Y - size - gap;
		if (y < 0) {
			// Near the top the mobile layout moves beside the touch, preferring the left.
			int sideGap = Math.Max(1, (int)MathF.Round(pixelsPerCm));
			x = finger.X >= size + sideGap ? (int)finger.X - size - sideGap : (int)finger.X + sideGap;
			y = (int)finger.Y - size / 2;
		}
		return new Rectangle(Math.Clamp(x, 0, width - size), Math.Clamp(y, 0, height - size), size, size);
	}

	internal static Rectangle SampleBounds(Vector2 point, int width, int height)
	{
		float playerScreenHeight = Main.LocalPlayer.height * Main.GameViewMatrix.Zoom.Y;
		int size = Math.Clamp((int)MathF.Ceiling(playerScreenHeight * VisiblePlayerHeights), 1, Math.Min(width, height));
		return new Rectangle(Math.Clamp((int)point.X - size / 2, 0, width - size),
			Math.Clamp((int)point.Y - size / 2, 0, height - size), size, size);
	}

	private static Rectangle LensInterior(Rectangle frame)
	{
		int border = Math.Min((frame.Width - 1) / 2, Math.Max(1, (int)MathF.Round(frame.Width * (4f / 225f))));
		frame.Inflate(-border, -border);
		return frame;
	}

	private static Rectangle ToTexture(Rectangle screen, int width, int height, int textureWidth, int textureHeight)
	{
		float sx = textureWidth / (float)width, sy = textureHeight / (float)height;
		int x = Math.Clamp((int)(screen.X * sx), 0, textureWidth - 1);
		int y = Math.Clamp((int)(screen.Y * sy), 0, textureHeight - 1);
		return new Rectangle(x, y, Math.Clamp((int)MathF.Round(screen.Right * sx) - x, 1, textureWidth - x),
			Math.Clamp((int)MathF.Round(screen.Bottom * sy) - y, 1, textureHeight - y));
	}

	private void CaptureBeforeInterface(On_Main.orig_DrawInterface orig, Main self, GameTime time)
	{
		if (MobileWorldInteraction.ShowMagnifier && !capturedScene) {
			var device = self.GraphicsDevice;
			int width = PlayerInput.RealScreenWidth, height = PlayerInput.RealScreenHeight;
			Vector2 point = MobileWorldInteraction.PrecisionPosition;
			var screenSample = SampleBounds(point, width, height);
			var source = ToTexture(screenSample, width, height, device.PresentationParameters.BackBufferWidth,
				device.PresentationParameters.BackBufferHeight);
			// Limit stationary readbacks only. New presses and changed samples need the current frame.
			if (screenSample != fallbackScreenSample || Now >= nextReadback) {
				fallbackScreenSample = screenSample;
				try {
					if (fallback == null || fallback.IsDisposed || fallback.Width != source.Width || fallback.Height != source.Height) {
						fallback?.Dispose();
						fallback = new Texture2D(device, source.Width, source.Height);
						pixels = new Color[source.Width * source.Height];
					}
					device.GetBackBufferData(source, pixels, 0, pixels.Length);
					fallback.SetData(pixels);
					fallbackReady = true;
				}
				catch (Exception error) when (error is InvalidOperationException or NotSupportedException) {
					fallbackReady = false;
					if (!warned) { MobileControlsSession.Logger.Warn("Touch magnifier capture unavailable: " + error.Message); warned = true; }
				}
				nextReadback = Now + .05;
			}
		}
		orig(self, time);
		capturedScene = false;
	}

	private LegacyGameInterfaceLayer precisionLensLayer;

	public override void ModifyInterfaceLayers(List<GameInterfaceLayer> layers)
	{
		if (!MobileWorldInteraction.ShowMagnifier) return;
		int index = layers.FindIndex(layer => layer.Name == "Vanilla: Cursor");
		precisionLensLayer ??= new LegacyGameInterfaceLayer("MobileJoystick: Precision Lens", DrawLens, InterfaceScaleType.None);
		precisionLensLayer.Active = true;
		layers.Insert(index < 0 ? layers.Count : index, precisionLensLayer);
	}

	internal static bool UsesPrecisionGrid(Item item, bool smart) => MobileWorldInteraction.IsPrecisionItem(item) && !smart;
	internal static Color AimColor => Color.White * (MobileJoystickConfig.Instance?.CursorOpacity ?? 1f);

	// Scene touches and the aim stick share one marker policy. Only the image is
	// magnified; the marker retains a readable size inside the lens.
	internal static void DrawAimMarker(SpriteBatch batch, Vector2 point, float scale,
		Rectangle? lens = null, Rectangle? sampled = null)
	{
		Vector2 ratio = lens.HasValue ? lens.Value.Size() / sampled.Value.Size() : Vector2.One;
		Vector2 offset = lens.HasValue ? lens.Value.Location.ToVector2() - sampled.Value.Location.ToVector2() * ratio : Vector2.Zero;
		Vector2 marker = point * ratio + offset;
		bool gridVisible = UsesPrecisionGrid(Main.LocalPlayer.HeldItem, MobileJoystickInput.SmartCursorEnabled);
		if (MobileJoystickInput.SmartCursorEnabled) {
			float diameter = (MobileJoystickConfig.Instance?.AimReticleSize ?? 28f) * scale;
			if (!DefaultControlTextures.TryDraw(batch, "AimReticle", marker, diameter, AimColor))
				NativeControlTheme.Reticle(batch, marker, diameter, AimColor);
			return;
		}
		Vector2 world = MobileWorldInteraction.ToWorld(point);
		Point tile = world.ToTileCoordinates();
		Vector2 first = MobileWorldInteraction.ToScreen(new Vector2((tile.X - 2) * 16, (tile.Y - 2) * 16)) * ratio + offset;
		Vector2 last = MobileWorldInteraction.ToScreen(new Vector2((tile.X + 3) * 16, (tile.Y + 3) * 16)) * ratio + offset;
		var grid = new Rectangle((int)Math.Min(first.X, last.X), (int)Math.Min(first.Y, last.Y),
			(int)Math.Abs(last.X - first.X), (int)Math.Abs(last.Y - first.Y));
		for (int i = 0; gridVisible && i <= 5; i++) {
			Stroke(new Rectangle(grid.X + grid.Width * i / 5, grid.Y, 1, grid.Height), AimColor * .55f);
			Stroke(new Rectangle(grid.X, grid.Y + grid.Height * i / 5, grid.Width, 1), AimColor * .55f);
		}
		// The precision grid is geometry; its center uses the same world cross artwork.
		DrawWorldCross(batch, marker, scale);

		void Stroke(Rectangle bounds, Color color)
		{
			if (lens.HasValue) bounds = Rectangle.Intersect(bounds, lens.Value);
			if (bounds.Width > 0 && bounds.Height > 0) batch.Draw(TextureAssets.MagicPixel.Value, bounds, color);
		}
	}

	internal static void DrawWorldCross(SpriteBatch batch, Vector2 marker, float scale)
	{
		float crosshairSize = (MobileJoystickConfig.Instance?.AimCrosshairSize ?? 36f) * scale;
		if (!DefaultControlTextures.TryDraw(batch, "WorldAimCross", marker, crosshairSize, AimColor)) {
			Texture2D cross = TextureAssets.Cursors[16].Value;
			batch.Draw(cross, marker, null, AimColor, 0, cross.Size() * .5f,
				crosshairSize / Math.Max(cross.Width, cross.Height), SpriteEffects.None, 0);
		}
	}

	private bool DrawLens()
	{
		if (!MobileWorldInteraction.ShowMagnifier) return true;
		int width = PlayerInput.RealScreenWidth, height = PlayerInput.RealScreenHeight;
		Vector2 point = MobileWorldInteraction.PrecisionPosition;
		Rectangle frame = LensBounds(point, width, height);
		Rectangle lens = LensInterior(frame);
		Texture2D texture = capturedScene ? Main.screenTarget : fallback;
		if (texture == null || texture.IsDisposed || (!capturedScene && !fallbackReady)) return true;
		Rectangle screenSample = capturedScene ? SampleBounds(point, width, height) : fallbackScreenSample;
		Rectangle sample = capturedScene ? ToTexture(screenSample, width, height, texture.Width, texture.Height)
			: new Rectangle(0, 0, texture.Width, texture.Height);
		var batch = Main.spriteBatch;
		batch.End();
		batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.PointClamp, DepthStencilState.None, RasterizerState.CullNone);
		try {
			batch.Draw(TextureAssets.MagicPixel.Value, frame, Color.Black);
			batch.Draw(texture, lens, sample, Color.White);
			DrawAimMarker(batch, point, Math.Min(width / 1280f, height / 720f) * .5f, lens, screenSample);
		}
		finally {
			batch.End();
			// GameInterfaceLayer owns the surrounding batch lifetime.
			batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.LinearClamp,
				DepthStencilState.None, RasterizerState.CullCounterClockwise);
		}
		return true;
	}
}
