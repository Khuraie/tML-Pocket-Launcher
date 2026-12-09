using System;
using System.Collections.Generic;
using System.Reflection;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.UI;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem
{
	private readonly record struct DrawnInterface(UserInterface Interface, UIState State, float Scale, string LayerName);
	private static List<DrawnInterface> visibleInterfaces = new(), drawingInterfaces = new();

	private readonly record struct DrawnRoot(UIElement Root, UserInterface Interface, float Scale, string LayerName)
	{
		internal bool Available => Root.Parent == null && (Interface != null
			? ReferenceEquals(Interface.CurrentState, Root) : RootCanInteract(Root));

		internal UIElement Hit(Vector2 screenPoint, out Vector2 point)
		{
			point = MobileSpriteLayerLayout.NativeScreenPoint(Root, screenPoint) / Scale;
			if (!Available) return null;
			var hit = Root.GetElementAt(point);
			return hit != null && !hit.IgnoresMouseInteraction && !IsViewportContainer(hit, Root, Scale)
				&& (Interface == null || hit != Root) ? hit : null;
		}
	}

	// Some self-drawn frameworks keep disabled or fading panels attached during transitions.
	private static readonly Dictionary<Type, (Func<object, bool> Enabled, Func<object, bool> NotSelectable)> rootInteraction = new();
	private static bool RootCanInteract(UIElement root)
	{
		var type = root.GetType();
		if (!rootInteraction.TryGetValue(type, out var flags)) {
			Func<object, bool> Getter(string name) => CompilePropertyGetter<bool>(type.GetProperty(name, typeof(bool), Type.EmptyTypes));
			rootInteraction.Add(type, flags = (Getter("Enabled"), Getter("IsNotSelectable")));
		}
		return flags.Enabled?.Invoke(root) != false && flags.NotSelectable?.Invoke(root) != true;
	}

	private static List<DrawnRoot> visibleRoots = new(), drawingRoots = new();
	private static readonly HashSet<string> finishedLayers = new();
	private static readonly Dictionary<string, int> layerOrder = new();
	private static string drawingUiLayer;
	private static UserInterface drawingInterface;
	// A mod can call state.Draw directly while a separate UserInterface dispatches its input.
	private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<UIState, UserInterface> inputInterfaces = new();

	private static UserInterface InputInterfaceFor(UIState state)
	{
		if (state == null) return null;
		if (ReferenceEquals(drawingInterface?.CurrentState, state)) return drawingInterface;
		if (inputInterfaces.TryGetValue(state, out var owner) && ReferenceEquals(owner.CurrentState, state)) return owner;
		var active = UserInterface.ActiveInstance;
		return ReferenceEquals(active?.CurrentState, state) ? active : null;
	}

	private static event Action<UIState> InterfaceDrawn;
	private static event Action InterfacesCleared;

	private static void FindForeignPanelTypes()
	{
		FindLegacyViews();
		FindImproveGameLayout();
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
		MobileUiScale.ClearLayers();
		MobileSpriteLayerLayout.Unload();
		ClearObservedLayouts();
		UnbindHeroSearch();
		UnloadHeroHotbar();
		cheatSheetClipHook?.Dispose();
		cheatSheetClipHook = null;
		UnloadImproveGame();
		UnloadSilkyPanels();
		legacyViews.Clear();
		foreignStateCache.Clear();
		rootInteraction.Clear();
		storageRules.Clear();
		itemSearchTargets.Clear();
		ClearForeignInterfaces();
	}

	internal static void CaptureLayerOrder(List<GameInterfaceLayer> layers)
	{
		layerOrder.Clear();
		for (int i = 0; i < layers.Count; i++)
			if (layers[i].Active && layers[i].Name is string name) layerOrder[name] = i;
	}

	public override void ModifyInterfaceLayers(List<GameInterfaceLayer> layers)
	{
		MobileInventorySystem.UpdateStatsPreview();
		MobileSpriteLayerLayout.NextFrame();
		observedFrame++;
		ApplyLegacyLayouts();
		ExternalUiLayoutRegistry.ApplyNativeScales();
		// Inventory may draw before a mod's layer. Use the last completed draw until that layer runs.
		finishedLayers.Clear();
		(visibleInterfaces, drawingInterfaces) = (drawingInterfaces, visibleInterfaces);
		drawingInterfaces.Clear();
		(visibleRoots, drawingRoots) = (drawingRoots, visibleRoots);
		drawingRoots.Clear();
		(visibleSilkyPanels, drawingSilkyPanels) = (drawingSilkyPanels, visibleSilkyPanels);
		drawingSilkyPanels.Clear();
		(visibleLegacyBounds, drawingLegacyBounds) = (drawingLegacyBounds, visibleLegacyBounds);
		drawingLegacyBounds.Clear();
	}

	public override void OnWorldUnload() { ResetForeignTouchScroll(); ClearForeignInterfaces(); ClearObservedLayouts(); }

	private static void ClearForeignInterfaces()
	{
		ClearLegacyLayouts();
		heroClickedField = null;
		InterfacesCleared?.Invoke();
		MobileModPopupTouch.Reset();
		inputInterfaces.Clear();
		visibleInterfaces.Clear();
		drawingInterfaces.Clear();
		visibleRoots.Clear();
		drawingRoots.Clear();
		finishedLayers.Clear();
		layerOrder.Clear();
		visibleSilkyPanels.Clear();
		drawingSilkyPanels.Clear();
		visibleLegacyBounds.Clear();
		drawingLegacyBounds.Clear();
	}

	internal static bool DrewRoot(UIElement root) => drawingRoots.Exists(panel => ReferenceEquals(panel.Root, root));

	private static bool DrawInterfaceLayer(On_GameInterfaceLayer.orig_Draw orig, GameInterfaceLayer layer)
	{
		if (MobileMenuSystem.ShouldHideModLayer(layer)) return true;
		if (statSign != null && layer.Name == "Fargos: Stat Sheet Toggler" && MobileMenuSystem.DrawingModLayout) return true;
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
			bool modLayer = MobileUiScale.UsesModScale(layer);
			using var modScale = new MobileUiScale.ModScope(modLayer);
			// SpriteBatch-only panels often poll their buttons inside the layer's draw callback.
			using var pointer = new MobileModPopupTouch.PointerScope(modLayer && !passive,
				layer.ScaleType == InterfaceScaleType.UI ? Main.UIScale : 1f, customPanel: true);
			using var spriteScope = MobileSpriteLayerLayout.Begin(layer);
			if (drawingUiLayer != null && (HasSavedLegacyLayer(drawingUiLayer) || HasSavedSilkyLayout(layer)))
				MobileSpriteLayerLayout.PreferElementAdapter();
			bool result = orig(layer);
			if (drawingUiLayer != null) { RecordLegacyLayer(layer.Name); finishedLayers.Add(layer.Name); }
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
		var previous = drawingInterface;
		drawingInterface = ui;
		var state = ui.CurrentState;
		bool page = IsFullScreenModPage(ui) && MobileJoystickConfig.Instance?.EnableMobileControls == true;
		using var modScale = new MobileUiScale.ModScope(page, fullScreenPage: page);
		float scale = Main.UIScale;
		var previousMatrix = MobileItemDrawing.Transform(batch);
		bool changeMatrix = page && previousMatrix != Main.UIScaleMatrix;
		var sample = page && Main.hasFocus && MobileJoystickConfig.Instance is { EnableMobileControls: true, EnableTouchInput: true }
			? MobileTouchInput.PointerForPage(state) : null;
		using var pointer = new MobileModPopupTouch.PointerScope(page ? sample : drawingUiLayer != null && IsForeignState(state)
			? MobileModPopupTouch.Current : null, scale, state);
		try {
			if (changeMatrix) MobileItemDrawing.RestartWithTransform(batch, Main.UIScaleMatrix);
			if (page) RefreshModLayout(ui);
			orig(ui, batch, time);
		}
		finally {
			drawingInterface = previous;
			if (changeMatrix) MobileItemDrawing.RestartWithTransform(batch, previousMatrix);
		}
		if (drawingUiLayer != null && ReferenceEquals(ui.CurrentState, state) && IsForeignState(state))
			RecordInterface(ui, state, scale);
	}

	private static void RecordInterface(UserInterface ui, UIState state, float scale)
	{
		foreach (var panel in drawingInterfaces)
			if (ReferenceEquals(panel.Interface, ui) && ReferenceEquals(panel.State, state) && panel.LayerName == drawingUiLayer) return;
		drawingInterfaces.Add(new DrawnInterface(ui, state, scale, drawingUiLayer));
		drawingRoots.Add(new DrawnRoot(state, ui, scale, drawingUiLayer));
		InterfaceDrawn?.Invoke(state);
	}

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

	internal static bool HasAnyForeignPanels => drawingRoots.Count > 0 || visibleRoots.Count > 0
		|| drawingSilkyPanels.Count > 0 || visibleSilkyPanels.Count > 0
		|| drawingLegacyBounds.Count > 0 || visibleLegacyBounds.Count > 0;

	private static void RecordDrawnElement(On_UIElement.orig_Draw orig, UIElement element, SpriteBatch batch)
	{
		if (statSign != null) {
			if (element == statSign.Root) {
				statSign.Apply();
				MobileSpriteLayerLayout.PreferElementAdapter();
			}
			else if (statSign.DrawHighlight(element, batch)) return;
		}
		PlaceFisherBelowBag(element);
		bool root = drawingUiLayer != null && element.Parent == null && (element is UIState state
			? IsForeignState(state) : PanelOwner(element, drawingUiLayer) != null);
		if (root) {
			MobileInventorySystem.PlaceDrawnStats(element);
			ObserveRoot(element, drawingUiLayer);
		}
		if (observedElements.TryGetValue(element, out var observed)) {
			if (drawingUiLayer != null && observed.LastDraw == observedFrame) observed.Apply();
			else observed.Restore();
		}
		if (!root) { orig(element, batch); return; }
		float scale = Main.UIScale;
		var ui = InputInterfaceFor(element as UIState);
		bool managed = ui != null;
		// UserInterface.Draw already scoped its pointer. Scope directly drawn roots here.
		using var pointer = new MobileModPopupTouch.PointerScope(!managed || ui != drawingInterface, scale,
			managed ? (UIState)element : null, customPanel: !managed);
		orig(element, batch);
		if (scale <= 0f) return;
		if (managed) RecordInterface(ui, (UIState)element, scale);
		else drawingRoots.Add(new DrawnRoot(element, null, scale, drawingUiLayer));
	}

	private static DrawnRoot? FrontmostPanel(Vector2 screenPoint, out UIElement element, out Vector2 point)
	{
		DrawnRoot? best = null;
		UIElement hit = null;
		Vector2 local = default;
		int highest = -1;
		void Check(List<DrawnRoot> roots, bool previousFrame) {
			foreach (var panel in roots) {
				if (previousFrame && finishedLayers.Contains(panel.LayerName)
					|| !layerOrder.TryGetValue(panel.LayerName, out int order) || order < highest) continue;
				if (panel.Hit(screenPoint, out var position) is not { } candidate) continue;
				best = panel; highest = order; hit = candidate; local = position;
			}
		}
		Check(visibleRoots, true);
		Check(drawingRoots, false);
		if (best.HasValue && (HitsLegacyView(screenPoint, highest) || HitsSilkyPanel(drawingSilkyPanels, screenPoint, highest)
			|| HitsSilkyPanel(visibleSilkyPanels, screenPoint, highest))) best = null;
		element = best.HasValue ? hit : null; point = local;
		return best;
	}

	internal static string DropPanelOwner(Vector2 point)
	{
		if (FrontmostPanel(point, out _, out _) is { } panel) return PanelOwner(panel.Root, panel.LayerName);
		// These frameworks own their callbacks and cannot accept Terraria slot or query drops.
		return HitsLegacyView(point) || HitsSilkyPanel(drawingSilkyPanels, point) || HitsSilkyPanel(visibleSilkyPanels, point) ? string.Empty : null;
	}

	internal static UIElement FrontmostModRoot(Vector2 point) => FrontmostPanel(point, out _, out _)?.Root;
	internal static UIState FrontmostModState(Vector2 point) => FrontmostPanel(point, out _, out _)?.Interface?.CurrentState;
	internal static bool HitsModPopup(Vector2 point) => HitsForeignInterface(point);

	// Sprite-drawn frameworks have no UIElement click event. Only accept a
	// down/up that our dispatcher actually assigned to this visible panel layer.
	internal static bool ClickedCustomTextLayer()
	{
		if (drawingUiLayer == null || MobileModPopupTouch.Current is not { Target: null, Untargeted: false } tap
			|| tap.Phase is not (MobileModPopupTouch.Phase.Down or MobileModPopupTouch.Phase.Up)) return false;
		if (tap.SilkyUi != null) {
			foreach (var panel in visibleSilkyPanels)
				if (ReferenceEquals(panel.Ui, tap.SilkyUi) && panel.Name == drawingUiLayer) return true;
			return false;
		}
		foreach (var panel in visibleLegacyBounds)
			if (panel.Name == drawingUiLayer && panel.ModName != "HEROsMod" && panel.Bounds.Contains(tap.Point.ToPoint())) return true;
		return false;
	}

	private static bool HitsForeignInterface(Vector2 point)
	{
		if (!HasAnyForeignPanels || Main.gameMenu || Main.mapFullscreen || MobileJoystickConfig.Instance?.EnableMobileControls != true) return false;
		return FrontmostPanel(point, out _, out _).HasValue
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
