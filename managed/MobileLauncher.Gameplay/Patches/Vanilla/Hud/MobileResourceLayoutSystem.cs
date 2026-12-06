using System;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using MonoMod.Cil;
using Terraria;
using Terraria.GameContent.UI.ResourceSets;
using Terraria.GameInput;
using Terraria.ModLoader;

namespace MobileJoystick;

// Reserve space for the toolbar while keeping vanilla resource styles and overlays.
public class MobileResourceLayoutSystem : MobileSystem
{
	private const float MeterScale = 1.10f * 1.20f;
	private const float HeartScale = .75f * MeterScale, StarScale = .78f * MeterScale, BuffScale = .80f;
	// A 22-unit row is about 34 pixels on a 1080p phone at 100% UI scale.
	private const float InfoScale = 1.06f;
	private const int InfoRowHeight = 22, InfoIconSize = 16, InfoLabelGap = 6;
	private const float SelectedBuffScale = .90f;
	private static bool drawingHudBuffs, drawingHudInfo;
	private static bool HudLayoutEnabled => MobileJoystickInput.EnabledThisFrame || MobileMenuSystem.DrawingEditorHud;
	private static bool ReserveToolbar => !MobileJoystickInput.ControlsHidden
		&& (HudLayoutEnabled || MobileChatSystem.IsOpen && MobileJoystickConfig.Instance.ShowTopButtons);

	public override void Load()
	{
		if (Main.dedServ) {
			return;
		}
		On_FancyClassicPlayerResourcesDisplaySet.DrawLifeBar += DrawFancyLife;
		On_FancyClassicPlayerResourcesDisplaySet.DrawManaBar += DrawFancyMana;
		On_ClassicPlayerResourcesDisplaySet.DrawLife += DrawClassicLife;
		On_ClassicPlayerResourcesDisplaySet.DrawMana += DrawClassicMana;
		On_ClassicPlayerResourcesDisplaySet.TryToHover += HoverClassic;
		IL_HorizontalBarsPlayerResourcesDisplaySet.Draw += FindHorizontalBars;
		On_HorizontalBarsPlayerResourcesDisplaySet.Draw += DrawBars;
		On_Main.DrawInterface_Resources_Buffs += DrawHudBuffs;
		On_Main.DrawInterface_28_InfoAccs += DrawInfoAccs;
		On_Main.DrawBuffIcon += DrawBuffIcon;
		IL_Main.DrawBuffIcon += ScaleBuffContents;
		On_Main.GetInfoAccIconPosition += PositionInfoIcon;
		IL_Main.DrawInfoAccs += AlignInfoLabel;
	}

	public override void Unload()
	{
		if (Main.dedServ) {
			return;
		}
		On_FancyClassicPlayerResourcesDisplaySet.DrawLifeBar -= DrawFancyLife;
		On_FancyClassicPlayerResourcesDisplaySet.DrawManaBar -= DrawFancyMana;
		On_ClassicPlayerResourcesDisplaySet.DrawLife -= DrawClassicLife;
		On_ClassicPlayerResourcesDisplaySet.DrawMana -= DrawClassicMana;
		On_ClassicPlayerResourcesDisplaySet.TryToHover -= HoverClassic;
		On_HorizontalBarsPlayerResourcesDisplaySet.Draw -= DrawBars;
		IL_HorizontalBarsPlayerResourcesDisplaySet.Draw -= FindHorizontalBars;
		horizontalHookAvailable = false;
		On_Main.DrawInterface_Resources_Buffs -= DrawHudBuffs;
		On_Main.DrawInterface_28_InfoAccs -= DrawInfoAccs;
		On_Main.DrawBuffIcon -= DrawBuffIcon;
		IL_Main.DrawBuffIcon -= ScaleBuffContents;
		On_Main.GetInfoAccIconPosition -= PositionInfoIcon;
		IL_Main.DrawInfoAccs -= AlignInfoLabel;
		infoAlignmentAvailable = false;
		drawingHudBuffs = false;
	}

	private static ulong cachedToolbarTick = ulong.MaxValue;
	private static int cachedToolbarWidth, cachedToolbarHeight;
	private static Rectangle cachedToolbarBounds;

	private static Rectangle Toolbar(int width, int height)
	{
		ulong tick = Main.GameUpdateCount;
		if (tick == cachedToolbarTick && width == cachedToolbarWidth && height == cachedToolbarHeight && !MobileMenuSystem.DrawingEditorHud) {
			return cachedToolbarBounds;
		}
		var config = MobileJoystickConfig.Instance;
		Rectangle bounds = MobileJoystickLayout.GetToolbarButton(config, 0, width, height);
		foreach (var button in MobileJoystickLayout.CreateControlsLayout(config, width, height).Buttons)
			if (MobileJoystickLayout.IsToolbarButton(button) && button.Bounds.Top < height / 4) bounds = Rectangle.Union(bounds, button.Bounds);
		cachedToolbarTick = tick;
		cachedToolbarWidth = width;
		cachedToolbarHeight = height;
		cachedToolbarBounds = bounds;
		return bounds;
	}

	private static float RegionPixels(MobileInterfaceRegion region, int width, int height)
	{
		float size = region switch {
			MobileInterfaceRegion.Buffs => BuffScale,
			MobileInterfaceRegion.InfoDisplays => InfoScale,
			MobileInterfaceRegion.Mana when Main.ResourceSetsManager?.ActiveSet is not HorizontalBarsPlayerResourcesDisplaySet => StarScale,
			_ => HeartScale // The horizontal resource set stacks both meters on one grid.
		};
		return MobileUiScale.StatusPixels(width, height) * size;
	}

	private static float LifeOffset(int width, Rectangle toolbar, float ui)
		=> Math.Min(0f, 20f - (width - toolbar.Left) / ui - 12f);

	private static (Point origin, int columns) BuffGrid(int width, int height)
	{
		var hotbar = MobileJoystickLayout.CreateHotbarLayout(MobileJoystickConfig.Instance, width, height);
		float ui = RegionPixels(MobileInterfaceRegion.Buffs, width, height);
		int left = (int)((hotbar.GetSlot(9).Right + 10f * hotbar.Scale) / ui);
		int columns = Math.Clamp(((int)(width * .6f / ui) - left) / 38, 1, 10);
		return (new Point(left, (int)(6f * hotbar.Scale / ui)), columns);
	}

	internal static Rectangle DefaultBounds(MobileInterfaceRegion region, int width, int height)
	{
		float ui = RegionPixels(region, width, height);
		Rectangle Pixels(float x, float y, float w, float h) => new((int)MathF.Round(x * ui), (int)MathF.Round(y * ui),
			Math.Max(1, (int)MathF.Round(w * ui)), Math.Max(1, (int)MathF.Round(h * ui)));
		if (region == MobileInterfaceRegion.Buffs) {
			var (origin, columns) = BuffGrid(width, height);
			int slots = Math.Max(1, Array.FindLastIndex(Main.LocalPlayer.buffType, type => type > 0) + 1);
			return Pixels(origin.X, origin.Y, Math.Min(slots, columns) * 38, ((slots + columns - 1) / columns) * 50);
		}
		if (region == MobileInterfaceRegion.InfoDisplays) {
			bool hasMap = Main.mapEnabled && Main.mapStyle == 1;
			Rectangle anchor = hasMap ? MobileJoystickLayout.GetMinimapBounds(MobileJoystickConfig.Instance, width, height) : Toolbar(width, height);
			float right = hasMap ? anchor.Left / ui - 16 : anchor.Right / ui;
			float top = hasMap ? anchor.Top / ui - 4 : anchor.Bottom / ui + 6;
			// Include vanilla's wider Russian label allowance and the icon column.
			const int groupWidth = 265 + InfoLabelGap + InfoIconSize;
			float groupHeight = Math.Min(height / ui, Math.Max(1, InfoDisplayLoader.InfoDisplayCount) * InfoRowHeight);
			return Pixels(Math.Clamp(right - groupWidth, 0, Math.Max(0, width / ui - groupWidth)),
				Math.Clamp(top, 0, Math.Max(0, height / ui - groupHeight)), groupWidth, groupHeight);
		}
		Rectangle toolbar = Toolbar(width, height);
		if (Main.ResourceSetsManager?.ActiveSet is HorizontalBarsPlayerResourcesDisplaySet) {
			bool mana = region == MobileInterfaceRegion.Mana && horizontalHookAvailable;
			return Pixels(width / ui - 316 + LifeOffset(width, toolbar, ui), mana ? 39 : 0, 278, horizontalHookAvailable ? 48 : 88);
		}
		if (region == MobileInterfaceRegion.Life)
			return Pixels(width / ui - 310 + LifeOffset(width, toolbar, ui), 4, 274, 82);
		return Pixels(width / ui - 55, (toolbar.Bottom / ui + 14f) - 18, 54, 300);
	}

	private readonly record struct Placement(float Scale, Vector2 Offset)
	{
		internal Point SourcePoint(int x, int y) => ((new Vector2(x, y) - Offset) / Scale).ToPoint();
	}

	private static Placement Place(MobileInterfaceRegion region, Vector2 offset, float scale = 1f)
	{
		var profile = MobileMenuSystem.InterfaceLayoutDraft ?? MobileJoystickConfig.Instance?.InterfaceLayout;
		if (profile?.Has(region) != true) return new(scale, offset);
		int width = PlayerInput.RealScreenWidth, height = PlayerInput.RealScreenHeight;
		Rectangle source = DefaultBounds(region, width, height);
		var safe = new MobileInventoryLayout(width, height).SafeViewport;
		Rectangle placed = MobileInterfaceLayoutProfile.Transform(profile.Get(region), source, source, new(0, 0, width, height), safe);
		float factor = placed.Width / (float)source.Width;
		return new(scale * factor, offset * factor + (placed.TopLeft() - source.TopLeft() * factor) / Main.UIScale);
	}

	private static void BeginPlacement(Placement placement, int mouseX, int mouseY)
	{
		Main.spriteBatch.End();
		Main.spriteBatch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.PointClamp,
			DepthStencilState.None, RasterizerState.CullCounterClockwise, null,
			Matrix.CreateScale(placement.Scale) * Matrix.CreateTranslation(placement.Offset.X, placement.Offset.Y, 0f) * Main.UIScaleMatrix);
		Point mouse = placement.SourcePoint(mouseX, mouseY);
		Main.mouseX = mouse.X;
		Main.mouseY = mouse.Y;
	}

	private readonly ref struct PlacementScope
	{
		private readonly SpriteBatch batch;
		private readonly int mouseX, mouseY;
		private readonly bool active;

		internal PlacementScope(Placement placement, bool force = false)
		{
			if (!force && placement.Scale == 1f && placement.Offset == Vector2.Zero) {
				batch = null; mouseX = 0; mouseY = 0; active = false;
				return;
			}
			batch = Main.spriteBatch;
			mouseX = Main.mouseX; mouseY = Main.mouseY;
			active = true;
			BeginPlacement(placement, mouseX, mouseY);
		}

		public void Dispose()
		{
			if (!active) return;
			Main.mouseX = mouseX;
			Main.mouseY = mouseY;
			batch.End();
			batch.Begin(SpriteSortMode.Deferred, BlendState.AlphaBlend, SamplerState.LinearClamp,
				DepthStencilState.None, RasterizerState.CullCounterClockwise, null, Main.UIScaleMatrix);
		}
	}

	private static Placement ResourcePlacement(MobileInterfaceRegion region, float top = 0f)
	{
		if (!ReserveToolbar) return new(1f, Vector2.Zero);
		MobileMenuSystem.RecordHudRegion(region);
		int width = PlayerInput.RealScreenWidth;
		Rectangle toolbar = Toolbar(width, PlayerInput.RealScreenHeight);
		float ui = RegionPixels(region, width, PlayerInput.RealScreenHeight);
		Vector2 offset = region == MobileInterfaceRegion.Life ? new(LifeOffset(width, toolbar, ui), 0f)
			: new(0f, Math.Max(0f, (toolbar.Bottom / ui + 14f) - top));
		return PlaceRightHud(region, width, offset);
	}

	// Vanilla right-aligns these elements in its capped UI coordinate space.
	// Compensate around the right edge when converting to mobile layout units.
	private static Placement PlaceRightHud(MobileInterfaceRegion region, int width, Vector2 offset)
	{
		float factor = RegionPixels(region, width, PlayerInput.RealScreenHeight) / Main.UIScale;
		return Place(region, offset * factor + new Vector2(width / Main.UIScale * (1f - factor), 0), factor);
	}

	private static void DrawFancyLife(On_FancyClassicPlayerResourcesDisplaySet.orig_DrawLifeBar orig,
		FancyClassicPlayerResourcesDisplaySet self, SpriteBatch spriteBatch)
	{
		using var _ = new PlacementScope(ResourcePlacement(MobileInterfaceRegion.Life));
		orig(self, spriteBatch);
	}

	private static void DrawFancyMana(On_FancyClassicPlayerResourcesDisplaySet.orig_DrawManaBar orig,
		FancyClassicPlayerResourcesDisplaySet self, SpriteBatch spriteBatch)
	{
		using var _ = new PlacementScope(ResourcePlacement(MobileInterfaceRegion.Mana, 22f));
		orig(self, spriteBatch);
	}

	private static void DrawClassicLife(On_ClassicPlayerResourcesDisplaySet.orig_DrawLife orig, ClassicPlayerResourcesDisplaySet self)
	{
		using var _ = new PlacementScope(ResourcePlacement(MobileInterfaceRegion.Life));
		orig(self);
	}

	private static void DrawClassicMana(On_ClassicPlayerResourcesDisplaySet.orig_DrawMana orig, ClassicPlayerResourcesDisplaySet self)
	{
		using var _ = new PlacementScope(ResourcePlacement(MobileInterfaceRegion.Mana, 30f));
		orig(self);
	}

	private static bool horizontalHookAvailable, placingHorizontalBars;
	private static Placement horizontalLife, horizontalMana;
	private static Point horizontalMouse;

	private static void FindHorizontalBars(ILContext il)
	{
		// Vanilla emits both meters in one method and draws the optional mana
		// label before either bar. Switch placement at each of these boundaries.
		var text = new ILCursor(il);
		var bars = new ILCursor(il);
		if (!text.TryGotoNext(i => i.MatchCall(typeof(HorizontalBarsPlayerResourcesDisplaySet), "DrawManaText"))
			|| !bars.TryGotoNext(MoveType.After, i => i.MatchCall(typeof(ResourceOverlayLoader), nameof(ResourceOverlayLoader.PostDrawResourceDisplay)))) {
			MobileControlsSession.Logger.Warn("Horizontal resource bars will move as a group with Life.");
			return;
		}
		text.EmitDelegate<Action>(() => SetHorizontalPlacement(horizontalMana));
		text.Index++;
		text.EmitDelegate<Action>(() => SetHorizontalPlacement(horizontalLife));
		bars.EmitDelegate<Action>(() => SetHorizontalPlacement(horizontalMana));
		horizontalHookAvailable = true;
	}

	private static void SetHorizontalPlacement(Placement placement)
	{
		if (placingHorizontalBars) BeginPlacement(placement, horizontalMouse.X, horizontalMouse.Y);
	}

	private static void DrawBars(On_HorizontalBarsPlayerResourcesDisplaySet.orig_Draw orig, HorizontalBarsPlayerResourcesDisplaySet self)
	{
		var life = ResourcePlacement(MobileInterfaceRegion.Life);
		if (horizontalHookAvailable && ReserveToolbar) MobileMenuSystem.RecordHudRegion(MobileInterfaceRegion.Mana);
		var profile = MobileMenuSystem.InterfaceLayoutDraft ?? MobileJoystickConfig.Instance?.InterfaceLayout;
		if (!horizontalHookAvailable || !ReserveToolbar || profile == null
			|| !profile.Has(MobileInterfaceRegion.Life) && !profile.Has(MobileInterfaceRegion.Mana)) {
			using var _ = new PlacementScope(life);
			orig(self);
			return;
		}
		int width = PlayerInput.RealScreenWidth;
		int height = PlayerInput.RealScreenHeight;
		float x = LifeOffset(width, Toolbar(width, height), RegionPixels(MobileInterfaceRegion.Life, width, height));
		horizontalLife = life;
		horizontalMana = PlaceRightHud(MobileInterfaceRegion.Mana, width, new(x, 0));
		horizontalMouse = new(Main.mouseX, Main.mouseY);
		placingHorizontalBars = true;
		try {
			using var _ = new PlacementScope(life, force: true);
			orig(self);
		}
		finally { placingHorizontalBars = false; }
	}

	private static bool infoAlignmentAvailable;

	private static void PositionInfoIcon(On_Main.orig_GetInfoAccIconPosition orig, int row, int startX, out int x, out int y)
	{
		if (!drawingHudInfo) {
			orig(row, startX, out x, out y);
			return;
		}
		// DrawInfoAccs adds 126 and a resolution-dependent row offset after this call.
		// Place both the icon and its vanilla hover target in group-local coordinates.
		x = 0;
		int vanillaPitch = Main.screenHeight < 650 ? 20 : 22;
		y = -126 + row * (InfoRowHeight - vanillaPitch);
	}

	private static void AlignInfoLabel(ILContext il)
	{
		var cursor = new ILCursor(il);
		int size = -1, scale = -1;
		if (!cursor.TryGotoNext(MoveType.After, i => i.Operand is Mono.Cecil.MethodReference m && m.Name == "MeasureString",
			i => i.MatchStloc(out size)) || !cursor.TryGotoNext(i => i.MatchLdloc(out scale), i => i.MatchLdcI4(0), i => i.MatchLdcR4(0f),
			i => i.Operand is Mono.Cecil.MethodReference m && m.Name == "DrawString" && m.Parameters[^3].ParameterType.FullName == typeof(Vector2).FullName)) {
			MobileControlsSession.Logger.Warn("Mobile information label alignment unavailable.");
			return;
		}
		// The stack holds the glyph origin. Shift it by the measured width and
		// undo vanilla's 20-unit advance, preserving each outline pass and long-label scale.
		cursor.Emit(Mono.Cecil.Cil.OpCodes.Ldloc, il.Body.Variables[size]);
		cursor.Emit(Mono.Cecil.Cil.OpCodes.Ldloc, il.Body.Variables[scale]);
		cursor.EmitDelegate<Func<Vector2, Vector2, Vector2, Vector2>>((origin, measured, glyphScale) => {
			if (drawingHudInfo) origin.X += measured.X + (20 + InfoLabelGap) / glyphScale.X;
			return origin;
		});
		infoAlignmentAvailable = true;
	}

	private static void ScaleBuffContents(ILContext il)
	{
		var icon = new ILCursor(il);
		if (icon.TryGotoNext(i => i.MatchLdcR4(1f), i => i.MatchLdcI4(0), i => i.MatchLdcR4(0f),
			i => i.MatchCallvirt(typeof(SpriteBatch), nameof(SpriteBatch.Draw)))) {
			icon.Index++;
			icon.Emit(Mono.Cecil.Cil.OpCodes.Ldarg_1);
			icon.Emit(Mono.Cecil.Cil.OpCodes.Ldarg_2);
			icon.Emit(Mono.Cecil.Cil.OpCodes.Ldarg_3);
			icon.EmitDelegate<Func<float, int, int, int, float>>((scale, slot, x, y) => {
				if (!drawingHudBuffs) return scale;
				var texture = Terraria.GameContent.TextureAssets.Buff[Main.LocalPlayer.buffType[slot]];
				return new Rectangle(x, y, texture.Width(), texture.Height()).Contains(Main.mouseX, Main.mouseY)
					? SelectedBuffScale / BuffScale : scale;
			});
		}
		// Vanilla already applies .8 to countdown glyphs. The mobile grid supplies that factor.
		var cursor = new ILCursor(il);
		if (cursor.TryGotoNext(i => i.MatchLdcR4(.8f), i => i.MatchLdcI4(0), i => i.MatchLdcR4(0f),
			i => i.Operand is Mono.Cecil.MethodReference method && method.Name == "DrawString")) {
			cursor.Index++;
			cursor.EmitDelegate<Func<float, float>>(scale => drawingHudBuffs ? 1f : scale);
		}
	}

	private static void DrawInfoAccs(On_Main.orig_DrawInterface_28_InfoAccs orig, Main self)
	{
		if (!HudLayoutEnabled || Main.playerInventory || !Main.CanShowInfoAccs || !infoAlignmentAvailable) {
			orig(self);
			return;
		}
		const MobileInterfaceRegion region = MobileInterfaceRegion.InfoDisplays;
		int width = PlayerInput.RealScreenWidth, height = PlayerInput.RealScreenHeight;
		var layout = new MobileInventoryLayout(width, height, -1, MobileMenuSystem.InterfaceLayoutDraft);
		Rectangle source = layout.RegionBounds(region);
		Rectangle placed = layout.Apply(region, source);
		if (MobileMenuSystem.DrawingEditorHud && MobileInventorySystem.HasVisibleWorldInfo)
			MobileMenuSystem.RecordHudRegion(region, placed);
		float scale = RegionPixels(region, width, height) * placed.Width / source.Width;
		Vector2 icon = new(placed.Right - InfoIconSize * scale, placed.Top);
		using var _ = new PlacementScope(new Placement(scale / Main.UIScale, icon / Main.UIScale));
		drawingHudInfo = true;
		try { orig(self); }
		finally { drawingHudInfo = false; }
	}

	private static void HoverClassic(On_ClassicPlayerResourcesDisplaySet.orig_TryToHover orig, ClassicPlayerResourcesDisplaySet self)
	{
		if (!ReserveToolbar) {
			orig(self);
			return;
		}
		PlayerStatsSnapshot snapshot = new(Main.LocalPlayer);
		int heartCount = snapshot.AmountOfLifeHearts;
		Rectangle life = new(Main.screenWidth - 300, 32, 26 * Math.Min(10, heartCount),
			Terraria.GameContent.TextureAssets.Heart.Height() + (heartCount > 10 ? 26 : 0));
		Rectangle mana = new(Main.screenWidth - 38, 30, 24, 28 * snapshot.AmountOfManaStars);
		if (life.Contains(ResourcePlacement(MobileInterfaceRegion.Life).SourcePoint(Main.mouseX, Main.mouseY))
			&& ResourceOverlayLoader.DisplayHoverText(snapshot, self, true)) CommonResourceBarMethods.DrawLifeMouseOver();
		if (mana.Contains(ResourcePlacement(MobileInterfaceRegion.Mana, 30f).SourcePoint(Main.mouseX, Main.mouseY))
			&& ResourceOverlayLoader.DisplayHoverText(snapshot, self, false)) CommonResourceBarMethods.DrawManaMouseOver();
	}

	private static (Point origin, int columns) currentBuffGrid;
	private static void DrawHudBuffs(On_Main.orig_DrawInterface_Resources_Buffs orig, Main self)
	{
		if (!HudLayoutEnabled && !MobileMinimapSystem.UseMobileFullscreen) { orig(self); return; }
		drawingHudBuffs = true;
		try {
			int width = PlayerInput.RealScreenWidth, height = PlayerInput.RealScreenHeight;
			currentBuffGrid = BuffGrid(width, height);
			float scale = RegionPixels(MobileInterfaceRegion.Buffs, width, height) / Main.UIScale;
			using var _ = new PlacementScope(Place(MobileInterfaceRegion.Buffs, Vector2.Zero, scale));
			orig(self);
		}
		finally { drawingHudBuffs = false; }
	}

	private static int DrawBuffIcon(On_Main.orig_DrawBuffIcon orig, int drawBuffText, int buffSlotOnPlayer, int x, int y)
	{
		if (drawingHudBuffs) {
			MobileMenuSystem.RecordHudRegion(MobileInterfaceRegion.Buffs);
			var (origin, columns) = currentBuffGrid;
			x = origin.X + buffSlotOnPlayer % columns * 38;
			y = origin.Y + buffSlotOnPlayer / columns * 50;
		}
		return orig(drawBuffText, buffSlotOnPlayer, x, y);
	}
}
