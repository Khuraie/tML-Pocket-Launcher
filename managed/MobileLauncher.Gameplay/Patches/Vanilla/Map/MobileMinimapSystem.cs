using System;
using System.Runtime.CompilerServices;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using ReLogic.Content;
using Terraria.GameContent;
using MonoMod.Cil;
using Terraria;
using Terraria.GameContent.UI.Minimap;
using Terraria.GameInput;
using Terraria.ModLoader;

namespace MobileJoystick;

// Keep vanilla minimap artwork and map layers while adapting its mobile viewport.
public partial class MobileMinimapSystem : MobileSystem
{
	internal const int FrameWidth = 272, FrameHeight = 180;
	private bool viewportHookApplied;
	private Rectangle frameBounds;
	private Rectangle mobileOpening, importedOpening;

	// Layout stays active while menus suspend gameplay input.
	private bool UseMobileMap => viewportHookApplied && !Main.gameMenu && !Main.mapFullscreen && Main.mapStyle == 1
		&& MobileJoystickConfig.Instance is { EnableMobileControls: true, UseMobileMinimap: true };

	[UnsafeAccessor(UnsafeAccessorKind.Field, Name = "_frameTexture")]
	private static extern ref Asset<Texture2D> FrameTexture(MinimapFrame frame);

	public override void Load()
	{
		if (Main.dedServ) {
			return;
		}

		IL_Main.DrawMap += ModifyMinimapViewport;
		On_Main.DrawMap += DrawMap;
		On_Main.DrawMapFullscreenBackground += DrawFullscreenBackground;
		On_MinimapFrame.Update += UpdateFrame;
		On_MinimapFrame.DrawBackground += DrawBackground;
		On_MinimapFrame.DrawForeground += DrawForeground;
	}

	public override void Unload()
	{
		if (!Main.dedServ) {
			IL_Main.DrawMap -= ModifyMinimapViewport;
			On_Main.DrawMap -= DrawMap;
			On_Main.DrawMapFullscreenBackground -= DrawFullscreenBackground;
			On_MinimapFrame.Update -= UpdateFrame;
			On_MinimapFrame.DrawBackground -= DrawBackground;
			On_MinimapFrame.DrawForeground -= DrawForeground;
		}
		viewportHookApplied = false;
	}

	private void DrawMap(On_Main.orig_DrawMap orig, Main self, GameTime time)
	{
		// IngameOptions also calls DrawMap directly, bypassing interface layers.
		if (MobileMenuSystem.IsPauseMenuOpen || MobileChatSystem.IsOpen) return;
		if (!UseMobileFullscreen) { orig(self, time); return; }
		DrawFullscreenMapInput(orig, self, time);
		if (Main.mapFullscreen) DrawFullscreenControls();
	}

	private static void DrawFullscreenMapInput(On_Main.orig_DrawMap orig, Main self, GameTime time)
	{
		bool left = Main.mouseLeft, leftRelease = Main.mouseLeftRelease;
		bool right = Main.mouseRight, rightRelease = Main.mouseRightRelease;
		int x = Main.mouseX, y = Main.mouseY, rawX = 0, rawY = 0;
		Vector2? press = MobileJoystickInput.ConsumeMapPress(out bool rightClick);
		bool inject = press.HasValue && Main.hasFocus;
		try {
			Main.mouseLeft = Main.mouseLeftRelease = inject && !rightClick;
			if (inject) {
				PlayerInput.SetZoom_Unscaled();
				rawX = Main.mouseX; rawY = Main.mouseY;
				Main.mouseX = (int)press.Value.X; Main.mouseY = (int)press.Value.Y;
				PlayerInput.CacheMousePositionForZoom();
				if (rightClick) Main.mouseRight = Main.mouseRightRelease = true;
			}
			orig(self, time);
		}
		finally {
			if (inject) {
				Main.mouseX = rawX; Main.mouseY = rawY;
				PlayerInput.CacheMousePositionForZoom();
			}
			if (inject && rightClick) { Main.mouseRight = right; Main.mouseRightRelease = rightRelease; }
			Main.mouseLeft = left; Main.mouseLeftRelease = leftRelease;
			Main.mouseX = x; Main.mouseY = y;
		}
	}

	private void ModifyMinimapViewport(ILContext il)
	{
		RemoveDesktopMapClose(il);
		ILCursor cursor = new(il);
		// The second assignment follows vanilla's map-scale conversion. Override all
		// four viewport fields here, before any tile ranges or icon bounds are read.
		if (!cursor.TryGotoNext(MoveType.After, instruction => instruction.MatchStsfld<Main>(nameof(Main.miniMapY)))
			|| !cursor.TryGotoNext(MoveType.After, instruction => instruction.MatchStsfld<Main>(nameof(Main.miniMapY)))) {
			MobileControlsSession.Logger.Warn("Mobile minimap viewport hook unavailable; retaining the vanilla minimap.");
			return;
		}
		var scaleCursor = new ILCursor(il);
		if (!scaleCursor.TryGotoNext(MoveType.After, instruction => instruction.MatchLdsfld<Main>(nameof(Main.MapScale)))) {
			MobileControlsSession.Logger.Warn("Mobile minimap draw scale hook unavailable; retaining the vanilla minimap.");
			return;
		}
		scaleCursor.EmitDelegate<Func<float, float>>(EffectiveMapScale);
		cursor.EmitDelegate<Action>(ApplyViewport);
		viewportHookApplied = true;
	}

	private void ApplyViewport()
	{
		if (!UseMobileMap) {
			return;
		}
		Main.miniMapX = frameBounds.X + mobileOpening.X;
		Main.miniMapY = frameBounds.Y + mobileOpening.Y;
		Main.miniMapWidth = mobileOpening.Width;
		Main.miniMapHeight = mobileOpening.Height;
	}

	private float EffectiveMapScale(float vanilla)
	{
		if (!UseMobileMap) return vanilla;
		Rectangle bounds = MobileJoystickLayout.GetMinimapBounds(MobileJoystickConfig.Instance,
			PlayerInput.RealScreenWidth, PlayerInput.RealScreenHeight);
		MobileMenuSystem.RecordHudRegion(MobileInterfaceRegion.Minimap, bounds);
		float pixelsPerUnit = bounds.Width / (float)FrameWidth;
		frameBounds = new Rectangle((int)MathF.Round(bounds.X / pixelsPerUnit), (int)MathF.Round(bounds.Y / pixelsPerUnit), FrameWidth, FrameHeight);
		(mobileOpening, importedOpening) = FrameOpenings(Main.MinimapFrameManagerInstance.ActiveSelectionKeyName);
		return pixelsPerUnit / Main.UIScale;
	}

	// The importer fits the PE frame into a desktop XNB in nine slices. Map those
	// slices back onto the original frame so each theme keeps its own margins.
	private static (Rectangle mobile, Rectangle imported) FrameOpenings(string theme) => theme switch {
		"Golden"    => (new(18, 16, 236, 146), new(8, 8, 236, 236)),
		"Leaf"      => (new(26, 22, 220, 138), new(22, 22, 224, 228)),
		"Remix" or "Retro" => (new(20, 18, 232, 142), new(10, 10, 232, 232)),
		"Sticks"    => (new(22, 20, 228, 140), new(12, 12, 228, 230)),
		"StoneGold" => (new(18, 16, 236, 144), new(12, 12, 236, 236)),
		"TwigLeaf"  => (new(20, 20, 232, 132), new(32, 20, 214, 222)),
		"Valkyrie"  => (new(20, 24, 232, 136), new(10, 16, 232, 226)),
		_           => (new(20, 18, 232, 142), new(8, 14, 232, 232))
	};

	private void DrawBackground(On_MinimapFrame.orig_DrawBackground orig, MinimapFrame frame, SpriteBatch batch)
	{
		if (!UseMobileMap) { orig(frame, batch); return; }
		batch.Draw(TextureAssets.MagicPixel.Value, new Rectangle(Main.miniMapX, Main.miniMapY, Main.miniMapWidth, Main.miniMapHeight), Color.Black * Main.mapMinimapAlpha);
	}

	private void DrawForeground(On_MinimapFrame.orig_DrawForeground orig, MinimapFrame frame, SpriteBatch batch)
	{
		if (!UseMobileMap) { orig(frame, batch); return; }
		Texture2D texture = FrameTexture(frame).Value;
		if (texture.Width == FrameWidth && texture.Height == FrameHeight) {
			batch.Draw(texture, frameBounds, Color.White);
			return;
		}
		if (importedOpening.Right >= texture.Width || importedOpening.Bottom >= texture.Height) {
			batch.Draw(texture, frameBounds, Color.White);
			return;
		}
		ReadOnlySpan<int> srcX = stackalloc int[] { 0, importedOpening.Left, importedOpening.Right, texture.Width };
		ReadOnlySpan<int> srcY = stackalloc int[] { 0, importedOpening.Top, importedOpening.Bottom, texture.Height };
		ReadOnlySpan<int> dstX = stackalloc int[] { 0, mobileOpening.Left, mobileOpening.Right, FrameWidth };
		ReadOnlySpan<int> dstY = stackalloc int[] { 0, mobileOpening.Top, mobileOpening.Bottom, FrameHeight };
		for (int y = 0; y < 3; y++) {
			for (int x = 0; x < 3; x++) {
				var source = new Rectangle(srcX[x], srcY[y], srcX[x + 1] - srcX[x], srcY[y + 1] - srcY[y]);
				var target = new Rectangle(frameBounds.X + dstX[x], frameBounds.Y + dstY[y], dstX[x + 1] - dstX[x], dstY[y + 1] - dstY[y]);
				batch.Draw(texture, target, source, Color.White);
			}
		}
	}

	private void UpdateFrame(On_MinimapFrame.orig_Update orig, MinimapFrame self)
	{
		// The mobile minimap uses the HUD toolbar and touch gestures.
		if (!UseMobileMap) {
			orig(self);
		}
	}

}
