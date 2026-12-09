using System;
using System.Collections.Generic;
using System.Reflection;
using System.Runtime.CompilerServices;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.ModLoader;
using Terraria.UI;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem
{
	// Cache only type metadata. An empty cell may expose a null item, and a
	// virtualized grid can replace its entire backing store between frames.
	private sealed class SlotShape
	{
		internal readonly bool Matches;
		internal SlotShape(Type type)
		{
			const BindingFlags flags = BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.DeclaredOnly;
			for (; type != null && type != typeof(UIElement); type = type.BaseType) {
				if (type.Name.EndsWith("Slot", StringComparison.OrdinalIgnoreCase)
					|| Array.Exists(type.GetFields(flags), field => field.FieldType == typeof(Item))
					|| Array.Exists(type.GetProperties(flags), property => property.PropertyType == typeof(Item) && property.GetIndexParameters().Length == 0)) {
					Matches = true;
					break;
				}
			}
		}
	}

	private static readonly ConditionalWeakTable<Type, SlotShape> slotShapes = new();
	internal sealed record StorageRule(Type Slot, bool WholeBagStack, bool ReturnOverflow);
	private static readonly Dictionary<Type, StorageRule> storageRules = new();
	internal readonly record struct StorageHit(UIElement Root, UIState State, UIElement Element, Vector2 Point, StorageRule Rule);

	internal static bool HasBagStoragePanel => drawingRoots.Exists(IsBagStoragePanel) || visibleRoots.Exists(panel =>
		!finishedLayers.Contains(panel.LayerName) && layerOrder.ContainsKey(panel.LayerName) && IsBagStoragePanel(panel));
	private static bool IsBagStoragePanel(DrawnRoot panel) => storageRules.ContainsKey(panel.Root.GetType()) && panel.Available;

	private static void RegisterBagStorage(Type root, Type slot, bool wholeBagStack, bool returnOverflow)
	{
		if (root != null) storageRules[root] = new(slot, wholeBagStack, returnOverflow);
	}

	internal static StorageHit? StorageSlotAt(Vector2 screenPoint)
	{
		if (FrontmostPanel(screenPoint, out var hit, out var point) is not { } top) return null;
		var state = top.Interface?.CurrentState;
		if (state != null && (IsMagicStorageState(state) || ReferenceEquals(state, RecipeBrowserRoot))) return null;
		storageRules.TryGetValue(top.Root.GetType(), out var rule);
		for (var element = hit; element != null; element = element.Parent) {
			if (element.IgnoresMouseInteraction || IsViewportContainer(element, top.Root, top.Scale)) break;
			bool slot = rule == null ? slotShapes.GetValue(element.GetType(), static type => new SlotShape(type)).Matches
				: rule.Slot?.IsInstanceOfType(element) == true;
			if (slot) return new(top.Root, state, hit, point, rule);
			if (element == top.Root) break;
		}
		return null;
	}

	private sealed record ItemSearchTarget(Type Field, Type Bar, Action<UIElement, Item> SetItem);
	private static readonly Dictionary<Type, ItemSearchTarget> itemSearchTargets = new();

	private static UIElement ItemSearchFieldAt(Vector2 position, out DrawnRoot panel, out ItemSearchTarget target)
	{
		panel = default;
		target = null;
		if (itemSearchTargets.Count == 0 || FrontmostPanel(position, out var hit, out _) is not { } top
			|| !itemSearchTargets.TryGetValue(top.Root.GetType(), out target)) return null;
		panel = top;
		for (var element = hit; element != null; element = element.Parent)
			if (target.Field.IsInstanceOfType(element) && target.Bar.IsInstanceOfType(element.Parent)) return element;
		return null;
	}

	internal static Rectangle ItemSearchBounds(Vector2 position)
	{
		var field = ItemSearchFieldAt(position, out var top, out _);
		if (field == null) return Rectangle.Empty;
		var b = field.GetDimensions();
		return MobileSpriteLayerLayout.ScreenBounds(top.Root, ScreenBounds(b.X, b.Y, b.Width, b.Height, top.Scale));
	}

	internal static bool DropItemOnSearch(Vector2 position, Item item)
	{
		var field = ItemSearchFieldAt(position, out _, out var target);
		if (field == null) return false;
		target.SetItem(field.Parent, item);
		Main.LocalPlayer.mouseInterface = true;
		return true;
	}

}

public partial class MobileInventorySystem
{
	private bool DropOnStorageSlot(Vector2 position)
	{
		if (MobileExternalUiSystem.StorageSlotAt(position) is not { } target) return false;
		var source = dragSource.Value;
		if (target.Rule is { } rule && (!ReferenceEquals(source.Items, Main.LocalPlayer.inventory)
			|| rule.WholeBagStack && (source.Context != ItemSlot.Context.InventoryItem || dragAmount != 0))) return true;
		if (source.Locked || !Main.mouseItem.IsAir || Main.LocalPlayer.itemAnimation != 0 || Main.LocalPlayer.itemTime != 0
			|| !ReferenceEquals(source.Item, dragItem) || source.Item.IsAir || source.Item.stack != dragStack
			|| source.Item.type != dragType || source.Item.prefix != dragPrefix) return true;
		int x = Main.mouseX, y = Main.mouseY, cursor = Main.cursorOverride;
		bool left = Main.mouseLeft, release = Main.mouseLeftRelease;
		try {
			Main.cursorOverride = 0;
			if (dragAmount > 0 && dragAmount < dragStack) Main.mouseItem = ItemLoader.TransferWithLimit(source.Item, dragAmount);
			else NativeTouchClick(() => ItemSlot.LeftClick(source.Items, source.Context, source.Index));
			if (Main.mouseItem.IsAir) return true;
			Main.mouseX = (int)target.Point.X;
			Main.mouseY = (int)target.Point.Y;
			Main.mouseLeft = Main.mouseLeftRelease = true;
			var evt = new UIMouseEvent(target.Element, target.Point);
			target.Element.LeftMouseDown(evt);
			Main.mouseLeft = false;
			if (StillOverSlot()) {
				target.Element.LeftMouseUp(evt);
				if (StillOverSlot()) target.Element.LeftClick(evt);
			}
			bool StillOverSlot() => MobileExternalUiSystem.StorageSlotAt(position) is { } hit
				&& ReferenceEquals(hit.Root, target.Root) && ReferenceEquals(hit.Element, target.Element);
		} finally {
			Main.mouseX = x; Main.mouseY = y;
			Main.mouseLeft = left; Main.mouseLeftRelease = release;
			try {
				Main.cursorOverride = 0;
				if (!Main.mouseItem.IsAir && source.Accepts(Main.mouseItem) && (source.Item.IsAir
					|| source.Item.type == Main.mouseItem.type && source.Item.prefix == Main.mouseItem.prefix && ItemLoader.CanStack(source.Item, Main.mouseItem)))
					NativeTouchClick(() => ItemSlot.LeftClick(source.Items, source.Context, source.Index));
				if (target.Rule?.ReturnOverflow == true && !Main.mouseItem.IsAir)
					Main.mouseItem = Main.LocalPlayer.GetItem(Main.myPlayer, Main.mouseItem, GetItemSettings.InventoryUIToInventorySettingsShowAsNew);
			} finally { Main.cursorOverride = cursor; }
		}
		Recipe.FindRecipes();
		return true;
	}

	internal static int BagSlotAt(Vector2 point)
	{
		if (!Active || !Main.hasFocus || Instance.leftPage != 0 || Instance.toolsBlockFrame || Instance.infoPanelOpen
			|| Instance.inventoryToolsOpen || Instance.recipeDetailsBounds.Contains(point.ToPoint()) && Instance.recipeDetailsOpen
			|| MobileExternalUiSystem.BlocksInventory(point)) return -1;
		foreach (var slot in Instance.gestureSlots)
			if (ReferenceEquals(slot.Items, Main.LocalPlayer.inventory) && (uint)slot.Index < 50 && slot.Bounds.Contains(point.ToPoint())) return slot.Index;
		return -1;
	}

	internal static void FinishStorageWithdrawal(int index, Vector2 position)
	{
		if (index < 0 || Main.mouseItem.IsAir || BagSlotAt(position) != index) return;
		Instance.NativeTouchClick(() => ItemSlot.LeftClick(Main.LocalPlayer.inventory, ItemSlot.Context.InventoryItem, index));
		Recipe.FindRecipes();
	}
}
