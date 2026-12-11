using System;
using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.ModLoader;
using Terraria.ModLoader.Default;

namespace MobileJoystick;

internal readonly record struct InventoryPreviewElement(string Id, Rectangle Bounds, string Material, MobileInterfaceRegion? Panel);

public partial class MobileInventorySystem
{
	// The editor has its own page, selection and gesture state. Both instances draw
	// through DrawInventoryFrame and read the same player, recipes, shops and mod slots.
	private MobileInventorySystem editorInventory;
	private bool editorRendering;
	private List<InventoryPreviewElement> editorElements;

	private MobileInventorySystem CreateEditorInventory()
	{
		var view = new MobileInventorySystem {
			editorRendering = true, used = true,
			leftPage = leftPage, rightPage = rightPage, equipmentPage = equipmentPage,
			housingPage = housingPage, infoPage = infoPage, infoPanelOpen = infoPanelOpen,
			guideSession = guideSession, guideQuery = guideQuery,
			inventoryToolsOpen = inventoryToolsOpen, craftingCategoryOpen = craftingCategoryOpen,
			craftingExpanded = craftingExpanded, craftingCategory = craftingCategory, craftingSearch = craftingSearch,
			recipeStart = recipeStart, selectedRecipe = selectedRecipe,
			selectedSlot = wasOpen && selectedSlot >= 0 ? selectedSlot : Math.Clamp(Main.LocalPlayer.selectedItem, 0, 49),
			selectedEquipment = selectedEquipment, selectedEquipmentItem = selectedEquipmentItem,
			selectedShopNpc = selectedShopNpc, selectedShopStock = selectedShopStock, selectedShopSlot = selectedShopSlot,
			splitSource = splitSource, splitItem = splitItem, splitStack = splitStack, splitAmount = splitAmount,
			splitType = splitType, splitPrefix = splitPrefix,
			itemDetailsSource = itemDetailsSource, itemDetailsItem = itemDetailsItem, recipeDetailsOpen = recipeDetailsOpen,
			recipeDetailsAnchor = recipeDetailsAnchor, recipeDetailsScroll = recipeDetailsScroll, recipeDetailsExpires = recipeDetailsExpires
		};
		if (Main.LocalPlayer.chest != lastChest && Main.LocalPlayer.chest != -1) view.rightPage = 2;
		view.RefreshEditorContext();
		return view;
	}

	private void RefreshEditorContext()
	{
		bool guide = TalkingToGuide && Main.InGuideCraftMenu && !Main.InReforgeMenu && Main.npcShop == 0 && Main.LocalPlayer.chest == -1;
		if (guide) {
			if (!guideSession) guideQuery = true;
			guideSlot[0] = Main.guideItem;
			rightPage = 0;
		}
		guideSession = guide;
		if (rightPage == 2 && !TryGetOpenContainer(out _)) rightPage = 1;
		if (splitSource is { } source && (!ReferenceEquals(source.Item, splitItem) || source.Item.stack != splitStack
			|| source.Item.type != splitType || source.Item.prefix != splitPrefix)) splitSource = null;
	}

	internal static void BeginEditorInventory()
	{
		EndEditorInventory();
		Instance.editorInventory = Instance.CreateEditorInventory();
	}

	internal static void EndEditorInventory()
	{
		if (Instance.editorInventory is not { } view) return;
		view.recipeDetailsClip.Dispose();
		Instance.editorInventory = null;
	}

	private static MobileInventorySystem Editor => Instance.editorInventory ??= Instance.CreateEditorInventory();

	internal static void EnsureEditorInventoryPanels()
	{
		var view = Editor;
		view.leftPage = 0;
		if (view.rightPage is < 0 or > 1) view.rightPage = 1;
	}

	internal static void DrawEditorInventory(MobileInventoryLayout layout, List<InventoryPreviewElement> elements = null)
	{
		var view = Editor;
		view.RefreshEditorContext();
		view.layout = layout;
		view.editorElements = elements;
		elements?.Clear();
		int x = Main.mouseX, y = Main.mouseY, rare = Main.rare;
		bool left = Main.mouseLeft, leftRelease = Main.mouseLeftRelease, right = Main.mouseRight, rightRelease = Main.mouseRightRelease;
		var hover = Main.HoverItem;
		string hoverName = Main.hoverItemName;
		float scale = Main.inventoryScale;
		Color back = Main.inventoryBack;
		try {
			// Native slot drawing and mod callbacks may inspect Terraria's mouse
			// globals directly, even though this renderer never samples a pointer.
			Main.mouseX = Main.mouseY = -10000;
			Main.mouseLeft = Main.mouseLeftRelease = Main.mouseRight = Main.mouseRightRelease = false;
			Main.inventoryBack = Color.White;
			view.used = true;
			view.DrawInventoryFrame(fresh: false);
		}
		finally {
			view.editorElements = null;
			Main.mouseX = x; Main.mouseY = y;
			Main.mouseLeft = left; Main.mouseLeftRelease = leftRelease;
			Main.mouseRight = right; Main.mouseRightRelease = rightRelease;
			Main.inventoryScale = scale; Main.inventoryBack = back;
			Main.HoverItem = hover; Main.hoverItemName = hoverName; Main.rare = rare;
		}
	}

	internal static bool EditingContainerAction => Editor.rightPage == 2;

	private bool CanOpenEditorSplit => (uint)selectedSlot < 50 && Main.LocalPlayer.inventory[selectedSlot].stack > 1;

	internal static (MobileInterfaceRegion Region, bool Categories) CurrentEditorPage {
		get {
			var view = Editor;
			if (view.inventoryToolsOpen) return (MobileInterfaceRegion.InventoryActions, false);
			if (view.splitSource.HasValue) return (MobileInterfaceRegion.StackSplit, false);
			if (MobileShop) return (MobileInterfaceRegion.Shop, false);
			if (Main.InReforgeMenu) return (MobileInterfaceRegion.Reforge, false);
			if (view.guideSession || view.rightPage == 0 && view.craftingCategoryOpen) return (MobileInterfaceRegion.Crafting, view.craftingCategoryOpen);
			if (view.infoPanelOpen && view.rightPage == 1) return (MobileInterfaceRegion.Equipment, true);
			if (view.leftPage == 1) return (MobileInterfaceRegion.Housing, false);
			if (view.leftPage == 2) return (MobileInterfaceRegion.Pvp, false);
			return (view.rightPage switch {
				0 => MobileInterfaceRegion.Crafting, 1 => MobileInterfaceRegion.Equipment,
				2 when TryGetOpenContainer(out _) => MobileInterfaceRegion.Container, _ => MobileInterfaceRegion.InventoryItems
			}, false);
		}
	}

	internal static bool EditorPageAvailable(MobileInterfaceRegion region)
	{
		var view = Editor;
		bool normal = !MobileShop && !Main.InReforgeMenu && !view.guideSession;
		return region switch {
			MobileInterfaceRegion.Container => normal && TryGetOpenContainer(out _),
			MobileInterfaceRegion.Shop => MobileShop,
			MobileInterfaceRegion.Reforge => Main.InReforgeMenu && !MobileShop,
			MobileInterfaceRegion.Crafting => normal || view.guideSession,
			MobileInterfaceRegion.Equipment => normal,
			MobileInterfaceRegion.StackSplit => view.splitSource.HasValue || view.CanOpenEditorSplit,
			MobileInterfaceRegion.InventoryItems or MobileInterfaceRegion.CoinAmmo or MobileInterfaceRegion.InventoryActions
				or MobileInterfaceRegion.Housing or MobileInterfaceRegion.Pvp => true,
			_ => false
		};
	}

	internal static void SelectEditorPage(MobileInterfaceRegion region, bool categories = false)
	{
		if (!EditorPageAvailable(region)) return;
		var view = Editor;
		view.CloseRecipeDetails();
		view.craftingCategoryOpen = region == MobileInterfaceRegion.Crafting && categories;
		view.infoPanelOpen = region == MobileInterfaceRegion.Equipment && categories;
		view.inventoryToolsOpen = region == MobileInterfaceRegion.InventoryActions;
		if (region != MobileInterfaceRegion.StackSplit) view.splitSource = null;
		switch (region) {
			case MobileInterfaceRegion.Equipment: view.rightPage = 1; break;
			case MobileInterfaceRegion.Container: view.rightPage = 2; break;
			case MobileInterfaceRegion.Crafting: view.rightPage = 0; break;
			case MobileInterfaceRegion.Housing: view.leftPage = 1; break;
			case MobileInterfaceRegion.Pvp: view.leftPage = 2; break;
			case MobileInterfaceRegion.StackSplit:
				view.leftPage = 0;
				if (!view.splitSource.HasValue && view.CanOpenEditorSplit) view.OpenSelectedSplit();
				break;
			case MobileInterfaceRegion.InventoryItems:
			case MobileInterfaceRegion.CoinAmmo:
			case MobileInterfaceRegion.InventoryActions:
				view.leftPage = 0;
				break;
		}
	}

	internal static int EditorSubpageCount(MobileInterfaceRegion region)
	{
		var view = Editor;
		return region switch {
			MobileInterfaceRegion.Equipment => 1 + (VisibleModSlots(Main.LocalPlayer.GetModPlayer<ModAccessorySlotPlayer>(),
				LoaderManager.Get<AccessorySlotLoader>()).Count + 9) / 10,
			MobileInterfaceRegion.Housing => Math.Max(1, (HousingHeads().Count + 49) / 50),
			MobileInterfaceRegion.Crafting => Math.Max(1, (view.craftingRecipes.Count + view.CraftPageSize - 1) / view.CraftPageSize),
			_ => 1
		};
	}

	internal static int EditorSubpageIndex(MobileInterfaceRegion region) => region switch {
		MobileInterfaceRegion.Equipment => Editor.equipmentPage, MobileInterfaceRegion.Housing => Editor.housingPage,
		MobileInterfaceRegion.Crafting => Editor.recipeStart / Editor.CraftPageSize, _ => 0
	};

	internal static void SelectEditorSubpage(MobileInterfaceRegion region, int index)
	{
		if (!EditorPageAvailable(region) || (uint)index >= EditorSubpageCount(region)) return;
		var view = Editor;
		switch (region) {
			case MobileInterfaceRegion.Equipment: view.equipmentPage = index; break;
			case MobileInterfaceRegion.Housing: view.housingPage = index; break;
			case MobileInterfaceRegion.Crafting: view.recipeStart = index * view.CraftPageSize; break;
		}
	}
}
