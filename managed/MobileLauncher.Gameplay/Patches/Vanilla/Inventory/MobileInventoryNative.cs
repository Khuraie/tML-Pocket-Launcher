using System;
using System.Reflection;
using System.Runtime.CompilerServices;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.ModLoader;
using Terraria.ModLoader.Default;

namespace MobileJoystick;

// These cached accessors retain tML's crafting locks, custom slot callbacks,
// shared loadout checks and packet handling rather than duplicating them.
internal static class MobileInventoryNative
{
	private const BindingFlags Private = BindingFlags.Instance | BindingFlags.NonPublic;
	private const BindingFlags StaticPrivate = BindingFlags.Static | BindingFlags.NonPublic;
	private static readonly Action<Recipe> CraftItem = typeof(Main).GetMethod("CraftItem", StaticPrivate | BindingFlags.Public, null, new[] { typeof(Recipe) }, null)?.CreateDelegate<Action<Recipe>>();
	private static readonly bool HasAccessories = typeof(ModAccessorySlotPlayer).GetField("exAccessorySlot", Private)?.FieldType == typeof(Item[]);
	private static readonly bool HasDyes = typeof(ModAccessorySlotPlayer).GetField("exDyesAccessory", Private)?.FieldType == typeof(Item[]);
	private static readonly bool HasHidden = typeof(ModAccessorySlotPlayer).GetField("exHideAccessory", Private)?.FieldType == typeof(bool[]);
	private static readonly bool HasDrawCounter = typeof(AccessorySlotLoader).GetField("slotDrawLoopCounter", Private)?.FieldType == typeof(int);
	private static readonly Action<AccessorySlotLoader, Item[], int, int, bool, int, int, bool> DrawSlot = typeof(AccessorySlotLoader).GetMethod("DrawSlot", Private)
		?.CreateDelegate<Action<AccessorySlotLoader, Item[], int, int, bool, int, int, bool>>();

	[UnsafeAccessor(UnsafeAccessorKind.Field, Name = "exAccessorySlot")]
	private static extern ref Item[] ExAccessorySlot(ModAccessorySlotPlayer player);

	[UnsafeAccessor(UnsafeAccessorKind.Field, Name = "exDyesAccessory")]
	private static extern ref Item[] ExDyesAccessory(ModAccessorySlotPlayer player);

	[UnsafeAccessor(UnsafeAccessorKind.Field, Name = "exHideAccessory")]
	private static extern ref bool[] ExHideAccessory(ModAccessorySlotPlayer player);

	[UnsafeAccessor(UnsafeAccessorKind.Field, Name = "slotDrawLoopCounter")]
	private static extern ref int SlotDrawLoopCounter(AccessorySlotLoader loader);

	internal static bool CanCraft => CraftItem != null;
	internal static bool CanDrawModSlots => HasAccessories && HasDyes && HasDrawCounter && DrawSlot != null;
	internal static bool[] ModVisibility => HasHidden ? ExHideAccessory(Main.LocalPlayer.GetModPlayer<ModAccessorySlotPlayer>()) : null;
	internal static bool CanReceiveCraftOutput(Item output)
	{
		Item held = Main.mouseItem;
		if (held.IsAir) return Main.LocalPlayer.ItemSpace(output).CanTakeItemToPersonalInventory;
		return held.netID == output.netID && held.type == output.type && output.stack <= held.maxStack - held.stack
			&& !(held.AllowReforgeForStackableItem && held.prefix > 0) && ItemLoader.CanStack(held, output);
	}
	internal static void CraftSelectedRecipe(Recipe recipe)
	{
		Player player = Main.LocalPlayer;
		if (!CanCraft || !Main.guideItem.IsAir || !player.ItemTimeIsZero || player.itemAnimation != 0 || player.HasLockedInventory()) return;
		bool intoInventory = Main.mouseItem.IsAir;
		// The mobile craft button dispatches one recipe per accepted press or repeat.
		// Recipe hover belongs to the recipe grid and never runs as part of crafting.
		CraftItem(recipe);
		if (intoInventory && !Main.mouseItem.IsAir)
			Main.mouseItem = player.GetItem(Main.myPlayer, Main.mouseItem, GetItemSettings.InventoryUIToInventorySettingsShowAsNew);
		Recipe.FindRecipes();
	}
	internal static (Item[] Accessories, Item[] Dyes) GetModSlotItems(ModAccessorySlotPlayer player)
		=> (ExAccessorySlot(player), ExDyesAccessory(player));

	internal static void DrawModSlot(AccessorySlotLoader loader, Item[] items, int context, int index, Point position, bool enabled, bool skipInput)
	{
		ref int counter = ref SlotDrawLoopCounter(loader);
		int previousCounter = counter;
		counter = 0;
		try { DrawSlot(loader, items, context, index, !enabled, position.X, position.Y, skipInput); }
		finally { counter = previousCounter; }
	}
}
