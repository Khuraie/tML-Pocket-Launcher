using Terraria;
using Terraria.ID;
using Terraria.ModLoader;
using Terraria.UI;

namespace MobileJoystick;

public partial class MobileInventorySystem
{
	private static bool TryGetOpenContainer(out Item[] items)
	{
		items = null;
		int chest = Main.LocalPlayer.chest;
		if (chest < -5 || chest == -1 || chest >= Main.chest.Length || chest >= 0 && Main.chest[chest] == null) return false;
		ChestUI.GetContainerUsageInfo(out _, out items);
		return items != null;
	}

	private bool CanUseContainerAction => Active && rightPage == 2 && !editorRendering && !MobileShop
		&& display.Owner == null && !Main.InReforgeMenu && Main.mouseItem.IsAir
		&& !dragSource.HasValue && !splitSource.HasValue && !magicDragging
		&& Main.LocalPlayer.itemAnimation == 0 && Main.LocalPlayer.ItemTimeIsZero && !Main.LocalPlayer.HasLockedInventory();

	private int SelectedBagContext => selectedSlot < 50 ? ItemSlot.Context.InventoryItem
		: selectedSlot < 54 ? ItemSlot.Context.InventoryCoin : ItemSlot.Context.InventoryAmmo;

	private bool CanDepositSelected => CanUseContainerAction && leftPage == 0 && (uint)selectedSlot < 58
		&& !selectedContainerSlot.HasValue && !HasSelectedMagicSlot && TryGetOpenContainer(out var items)
		&& Main.LocalPlayer.inventory[selectedSlot] is { IsAir: false, favorited: false } item
		&& CanFitSelectedStack(item, items) && ChestUI.TryPlacingInChest(item, true, SelectedBagContext);

	private static bool CanFitSelectedStack(Item source, Item[] storage)
	{
		int remaining = source.stack;
		for (int i = 0; i < System.Math.Min(Chest.maxItems, storage.Length); i++) {
			Item target = storage[i];
			if (target.stack == 0) return true;
			if (source.maxStack <= 1 || target.stack >= target.maxStack || source.netID != target.netID || source.type != target.type
				|| !ItemLoader.CanStack(target, source)) continue;
			remaining -= target.maxStack - target.stack;
			if (remaining <= 0) return true;
		}
		return false;
	}

	private bool CanLootSelected => CanUseContainerAction && ContainerSelectionValid
		&& Main.LocalPlayer.ItemSpace(selectedContainerItem).CanTakeItemToPersonalInventory;

	private void DepositSelected()
	{
		if (!CanDepositSelected) return;
		Item item = Main.LocalPlayer.inventory[selectedSlot];
		int before = item.stack;
		// Native placement runs stacking hooks and synchronizes the changed world chest slots.
		ChestUI.TryPlacingInChest(item, false, SelectedBagContext);
		if (item.IsAir || item.stack < before) FinishSelectedTransfer();
	}

	private void LootSelected()
	{
		if (!CanLootSelected) return;
		var slot = selectedContainerSlot.Value;
		int chest = selectedContainerId;
		int before = slot.Item.stack;
		Item remainder = Main.LocalPlayer.GetItem(Main.myPlayer, slot.Item, GetItemSettings.InventoryUIToInventorySettings);
		slot.Items[slot.Index] = remainder;
		if (!remainder.IsAir && remainder.stack == before) return;
		if (chest >= 0 && Main.netMode == NetmodeID.MultiplayerClient)
			NetMessage.SendData(MessageID.SyncChestItem, -1, -1, null, chest, slot.Index);
		selectedContainerItem = remainder;
		if (remainder.IsAir) {
			selectedContainerSlot = null;
			selectedContainerItem = null;
		}
		FinishSelectedTransfer();
	}

	private void FinishSelectedTransfer()
	{
		lastTappedSlot = null;
		lastTappedItem = null;
		CloseRecipeDetails();
		Recipe.FindRecipes();
	}
}
