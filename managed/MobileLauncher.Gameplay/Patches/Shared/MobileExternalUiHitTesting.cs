using System;
using System.Collections.Generic;
using System.Reflection;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.ModLoader;
using Terraria.UI;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem
{
	private readonly record struct DrawnInterface(UserInterface Interface, UIState State, float Scale, string LayerName)
	{
		internal bool Contains(Vector2 screenPoint) =>
			ReferenceEquals(Interface.CurrentState, State)
			&& State.GetElementAt(MobileSpriteLayerLayout.NativeScreenPoint(State, screenPoint) / Scale) is UIElement element && element != State
			&& !IsViewportContainer(element, State, Scale);
	}

	private static List<DrawnInterface> visibleInterfaces = new();
	private static List<DrawnInterface> drawingInterfaces = new();
	private static string drawingUiLayer;
	private static readonly HashSet<UIState> magicSearchRoots = new();

	private static void FindForeignPanelTypes()
	{
		FindLegacyViews();
		FindImproveGamePanels();
		FindSilkyPanels();
	}

	private static void LoadForeignInterfaces()
	{
		On_GameInterfaceLayer.Draw += DrawInterfaceLayer;
		On_UserInterface.Draw += RecordDrawnInterface;
		On_UIElement.Draw += RecordDrawnElement;
	}

	private static void UnloadForeignInterfaces()
	{
		if (!Main.dedServ) {
			On_UserInterface.Draw -= RecordDrawnInterface;
			On_GameInterfaceLayer.Draw -= DrawInterfaceLayer;
			On_UIElement.Draw -= RecordDrawnElement;
		}
		MobileSpriteLayerLayout.Unload();
		ClearObservedLayouts();
		UnbindHeroSearch();
		UnloadHeroHotbar();
		cheatSheetClipHook?.Dispose();
		cheatSheetClipHook = null;
		UnloadImproveGamePanels();
		UnloadSilkyPanels();
		legacyViews.Clear();
		foreignStateCache.Clear();
		ClearForeignInterfaces();
	}

	public override void ModifyInterfaceLayers(List<GameInterfaceLayer> layers)
	{
		MobileInventorySystem.UpdateStatsPreview();
		MobileSpriteLayerLayout.NextFrame();
		observedFrame++;
		ApplyLegacyLayouts();
		ExternalUiLayoutRegistry.ApplyNativeScales();
		// The inventory draws before most mod panels. It needs the previous
		// completed frame's hit areas while the current frame is being drawn.
		(visibleInterfaces, drawingInterfaces) = (drawingInterfaces, visibleInterfaces);
		drawingInterfaces.Clear();
		(visibleImprovePanels, drawingImprovePanels) = (drawingImprovePanels, visibleImprovePanels);
		drawingImprovePanels.Clear();
		(visibleSilkyPanels, drawingSilkyPanels) = (drawingSilkyPanels, visibleSilkyPanels);
		drawingSilkyPanels.Clear();
		(visibleLegacyBounds, drawingLegacyBounds) = (drawingLegacyBounds, visibleLegacyBounds);
		drawingLegacyBounds.Clear();
	}

	public override void OnWorldUnload() { ResetForeignTouchScroll(); ClearForeignInterfaces(); ClearObservedLayouts(); }

	private static void ClearForeignInterfaces()
	{
		ClearLegacyLayouts();
		foreach (UIState root in magicSearchRoots)
			root.OnLeftClick -= MagicSearchClicked;
		magicSearchRoots.Clear();
		ResetImproveTouchPointer();
		visibleInterfaces.Clear();
		drawingInterfaces.Clear();
		visibleImprovePanels.Clear();
		drawingImprovePanels.Clear();
		visibleSilkyPanels.Clear();
		drawingSilkyPanels.Clear();
		visibleLegacyBounds.Clear();
		drawingLegacyBounds.Clear();
	}

	internal static bool DrewRoot(UIElement root)
		=> drawingInterfaces.Exists(panel => ReferenceEquals(panel.State, root)) || drawingImprovePanels.Exists(panel => ReferenceEquals(panel.Root, root));

	private static bool DrawInterfaceLayer(On_GameInterfaceLayer.orig_Draw orig, GameInterfaceLayer layer)
	{
		if (MobileMenuSystem.ShouldHideModLayer(layer)) return true;
		// Mods can process clicks during Draw as well as Update. Each background
		// layer gets read-only mouse input and the inventory visibility of this view.
		bool passive = MobileMenuSystem.DrawingEditorScene && layer.Name != MobileMenuSystem.EditorLayerName;
		bool left = Main.mouseLeft, right = Main.mouseRight, leftRelease = Main.mouseLeftRelease, rightRelease = Main.mouseRightRelease;
		bool inventory = Main.playerInventory;
		if (passive) {
			Main.playerInventory = MobileMenuSystem.DrawingEditorInventory;
			Main.mouseLeft = Main.mouseRight = Main.mouseLeftRelease = Main.mouseRightRelease = false;
		}
		string previous = drawingUiLayer;
		drawingUiLayer = layer.Active && layer.ScaleType == InterfaceScaleType.UI && !Main.gameMenu
			&& MobileJoystickConfig.Instance?.EnableMobileControls == true ? layer.Name : null;
		try {
			using var spriteScope = MobileSpriteLayerLayout.Begin(layer);
			if (drawingUiLayer != null && (HasSavedLegacyLayer(drawingUiLayer) || HasSavedSilkyLayout(layer)))
				MobileSpriteLayerLayout.PreferElementAdapter();
			bool result = orig(layer);
			if (drawingUiLayer != null) RecordLegacyLayer(layer.Name);
			RecordSilkyLayer(layer);
			spriteScope.Complete();
			return result;
		}
		finally {
			drawingUiLayer = previous;
			if (passive) {
				Main.mouseLeft = left; Main.mouseRight = right;
				Main.mouseLeftRelease = leftRelease; Main.mouseRightRelease = rightRelease;
				Main.playerInventory = inventory;
			}
		}
	}

	private static void RecordDrawnInterface(On_UserInterface.orig_Draw orig, UserInterface ui, SpriteBatch batch, GameTime time)
	{
		float scale = Main.UIScale;
		orig(ui, batch, time);
		if (drawingUiLayer == null || ui.CurrentState is not UIState state || !IsForeignState(state)) return;
		RecordInterface(ui, state, scale);
	}

	private static void RecordInterface(UserInterface ui, UIState state, float scale)
	{
		if ((state.GetType().FullName is MagicStorageStateName or MagicCraftingStateName) && magicSearchRoots.Add(state))
			state.OnLeftClick += MagicSearchClicked;
		foreach (var panel in drawingInterfaces)
			if (ReferenceEquals(panel.Interface, ui) && ReferenceEquals(panel.State, state) && panel.LayerName == drawingUiLayer) return;
		drawingInterfaces.Add(new DrawnInterface(ui, state, scale, drawingUiLayer));
	}

	private static void MagicSearchClicked(UIMouseEvent evt, UIElement root)
	{
		if (Main.gameMenu || Main.mapFullscreen || MobileMenuSystem.DrawingEditorScene) return;
		for (UIElement element = evt.Target; element != null && element != root; element = element.Parent) {
			if (element.GetType().FullName != MagicStorageSearchBarName) continue;
			MobileTextInputSystem.FocusNativeField(PanelBounds(element));
			return;
		}
	}

	// Foreign-state classification only depends on the UIState type, so memoize it per type.
	private static readonly Dictionary<Type, bool> foreignStateCache = new();

	private static bool IsForeignState(UIState state)
	{
		if (state == null) return false;
		Type type = state.GetType();
		if (foreignStateCache.TryGetValue(type, out bool cached)) return cached;
		Assembly assembly = type.Assembly;
		bool foreign = !IsBossCursorOverlay(state)
			&& assembly != typeof(UIState).Assembly && assembly != typeof(MobileExternalUiSystem).Assembly;
		foreignStateCache[type] = foreign;
		return foreign;
	}

	internal static bool HasAnyForeignPanels =>
		drawingInterfaces.Count > 0 || visibleInterfaces.Count > 0
		|| drawingImprovePanels.Count > 0 || visibleImprovePanels.Count > 0
		|| drawingSilkyPanels.Count > 0 || visibleSilkyPanels.Count > 0
		|| drawingLegacyBounds.Count > 0 || visibleLegacyBounds.Count > 0;

	private static void RecordDrawnElement(On_UIElement.orig_Draw orig, UIElement element, SpriteBatch batch)
	{
		if (fisherType != null) PlaceFisherPanel(element);
		if (drawingUiLayer != null) {
			if (improvePanelType?.IsInstanceOfType(element) == true) {
				MobileInventorySystem.PlaceDrawnStats(element);
				ObserveRoot(element, drawingUiLayer);
			} else if (element is UIState foreign && IsForeignState(foreign)) ObserveRoot(element, drawingUiLayer);
		}
		if (observedElements.TryGetValue(element, out var observed)) {
			if (drawingUiLayer != null && observed.LastDraw == observedFrame) observed.Apply();
			else observed.Restore();
		}
		orig(element, batch);
		if (drawingUiLayer == null) return;
		// Optimized mod callers can inline UserInterface.Draw and skip its detour.
		// The root still draws through UIElement.Draw after UserInterface.Use.
		if (element is UIState state && ReferenceEquals(UserInterface.ActiveInstance?.CurrentState, state) && IsForeignState(state))
			RecordInterface(UserInterface.ActiveInstance, state, Main.UIScale);
		if (improvePanelType != null) RecordImprovePanel(element);
	}

	private static bool HitsForeignInterface(Vector2 point)
	{
		if (!HasAnyForeignPanels || Main.gameMenu || Main.mapFullscreen || MobileJoystickConfig.Instance?.EnableMobileControls != true) return false;
		// Check the latest draws as well so a newly opened panel can own input.
		foreach (var panel in drawingInterfaces)
			if (panel.Contains(point)) return true;
		foreach (var panel in visibleInterfaces)
			if (panel.Contains(point)) return true;
		return (drawingImprovePanels.Count > 0 && HitsImprovePanel(drawingImprovePanels, point))
			|| (visibleImprovePanels.Count > 0 && HitsImprovePanel(visibleImprovePanels, point))
			|| (drawingSilkyPanels.Count > 0 && HitsSilkyPanel(drawingSilkyPanels, point))
			|| (visibleSilkyPanels.Count > 0 && HitsSilkyPanel(visibleSilkyPanels, point))
			|| ((drawingLegacyBounds.Count > 0 || visibleLegacyBounds.Count > 0) && HitsLegacyView(point));
	}

	private static bool IsViewportContainer(UIElement element, UIElement root, float scale)
	{
		CalculatedStyle bounds = element.GetDimensions(), viewport = root.GetDimensions();
		var screen = new Rectangle(0, 0, Terraria.GameInput.PlayerInput.RealScreenWidth, Terraria.GameInput.PlayerInput.RealScreenHeight);
		return CoversViewport(ScreenBounds(bounds.X, bounds.Y, bounds.Width, bounds.Height, scale), screen)
			|| CoversViewport(ScreenBounds(viewport.X, viewport.Y, viewport.Width, viewport.Height, scale), screen)
				&& bounds.X <= viewport.X + 1 && bounds.Y <= viewport.Y + 1
				&& bounds.X + bounds.Width >= viewport.X + viewport.Width - 1
				&& bounds.Y + bounds.Height >= viewport.Y + viewport.Height - 1;
	}
}
