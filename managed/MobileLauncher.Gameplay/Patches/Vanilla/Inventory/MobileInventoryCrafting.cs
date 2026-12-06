using System;
using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
using Terraria;
using Terraria.GameContent;
using Terraria.GameContent.Creative;
using Terraria.GameContent.UI.States;
using Terraria.UI;

namespace MobileJoystick;

public partial class MobileInventorySystem
{
	private bool craftingExpanded = true;
	private int CraftPageSize => craftingExpanded ? 40 : 5;
	private readonly List<int> craftingRecipes = new();
	private readonly IItemEntryFilter[] craftingFilters = {
		new ItemFilters.Vanity(), new ItemFilters.Furniture(), new ItemFilters.MiscAccessories(),
		new ItemFilters.Consumables(), new ItemFilters.Materials(), new ItemFilters.Tools(),
		new ItemFilters.BuildingBlock(), null, new ItemFilters.Accessories(), null,
		new ItemFilters.Weapon(), new ItemFilters.Armor()
	};
	private int craftingCategory = 9, selectedRecipe = -1;
	private string craftingSearch = "";
	private bool craftingCategoryOpen;
	private int cachedCraftNumAvailable = -1, cachedCraftCategory = -1, cachedCraftGuideHash = -1;
	private ulong cachedCraftAvailableHash;
	private string cachedCraftSearch;
	private bool cachedCraftGuideSession, cachedCraftGuideQuery, cachedCraftGuideAir;

	private static string CraftCategoryName(int index) => index switch {
		0 => T("Vanity"), 1 => T("Furniture"), 2 => T("Equipment"),
		3 => T("Consumables"), 4 => T("Materials"), 5 => T("Tools"),
		6 => T("Blocks"), 7 => T("Other"), 8 => T("Accessories"),
		9 => T("All"), 10 => T("Weapons"), _ => T("Armor")
	};

	private bool MatchesCraftCategory(Item item)
	{
		if (craftingCategory == 9) return true;
		if (craftingCategory != 7) return craftingFilters[craftingCategory].FitsFilter(item);
		// Unlike the research menu, crafting also includes items without a research cap.
		foreach (var filter in craftingFilters) if (filter != null && filter.FitsFilter(item)) return false;
		return true;
	}

	private void RefreshCraftingRecipes()
	{
		bool guideAir = guideSession && guideQuery && guideSlot[0].IsAir;
		int numAvailable = Main.numAvailableRecipes;
		ulong availableHash = 14695981039346656037UL;
		if (!guideAir) {
			for (int i = 0; i < numAvailable; i++) {
				availableHash ^= (uint)Main.availableRecipe[i];
				availableHash *= 1099511628211UL;
			}
		}
		int guideHash = guideSession && guideQuery && !guideAir ? (guideSlot[0].type * 397) ^ guideSlot[0].stack : 0;
		bool dirty = numAvailable != cachedCraftNumAvailable
			|| availableHash != cachedCraftAvailableHash
			|| craftingCategory != cachedCraftCategory
			|| !string.Equals(craftingSearch, cachedCraftSearch, StringComparison.Ordinal)
			|| guideSession != cachedCraftGuideSession
			|| guideQuery != cachedCraftGuideQuery
			|| guideAir != cachedCraftGuideAir
			|| guideHash != cachedCraftGuideHash;

		if (dirty) {
			cachedCraftNumAvailable = numAvailable;
			cachedCraftAvailableHash = availableHash;
			cachedCraftCategory = craftingCategory;
			cachedCraftSearch = craftingSearch;
			cachedCraftGuideSession = guideSession;
			cachedCraftGuideQuery = guideQuery;
			cachedCraftGuideAir = guideAir;
			cachedCraftGuideHash = guideHash;

			craftingRecipes.Clear();
			if (guideAir) { selectedRecipe = -1; return; }
			for (int i = 0; i < numAvailable; i++) {
				int id = Main.availableRecipe[i];
				Item item = Main.recipe[id].createItem;
				if (MatchesCraftCategory(item) && (craftingSearch.Length == 0
					|| item.Name.Contains(craftingSearch, StringComparison.CurrentCultureIgnoreCase))) craftingRecipes.Add(id);
			}
			if (!craftingRecipes.Contains(selectedRecipe)) {
				selectedRecipe = craftingRecipes.Count == 0 ? -1 : craftingRecipes[0];
				CloseRecipeDetails();
			}
		}
		else if (guideAir) {
			selectedRecipe = -1;
			return;
		}
		int maxStart = Math.Max(0, (craftingRecipes.Count - 1) / CraftPageSize * CraftPageSize);
		recipeStart = Math.Clamp(recipeStart, 0, maxStart);
	}

	private void DrawCrafting()
	{
		if (guideSession) {
			DrawGuideMode();
			if (!guideSession) return;
		}
		if (!MobileInventoryNative.CanCraft) {
			if (!itemDetailsSource.HasValue) ReadRecipeDetailsPointer();
			Text(T("CraftingIsProvidedByTheNativeInterface"), layout.CraftAt(54, 204, 250, 44), .7f);
			return;
		}
		if (craftingCategoryOpen && pointerPressed && !used) {
			for (int i = 0; i < 12; i++) if (Click(layout.CraftCategoryButton(i, craftingExpanded))) {
				craftingCategory = i;
				recipeStart = 0;
				craftingCategoryOpen = false;
				break;
			}
			if (!used && !layout.CraftFilterButton(craftingExpanded).Contains(pointer.ToPoint())) {
				craftingCategoryOpen = false;
				used = true;
			}
		}
		RefreshCraftingRecipes();
		if (!itemDetailsSource.HasValue) {
			YieldDetailsToCraftRecipe();
			ReadRecipeDetailsPointer();
		}
		for (int cell = 0; cell < CraftPageSize; cell++) {
			var element = layout.Recipe(cell);
			Rectangle r = element;
			int index = recipeStart + cell;
			if (index >= craftingRecipes.Count) {
				if (!DrawElement(element, Color.White * .24f, "Slot")) InventorySurface(r, "Slot", Color.White * .24f);
				InventoryGlyph("CraftEmpty", r, Color.White * .18f, .68f);
				continue;
			}
			int id = craftingRecipes[index];
			Item item = Main.recipe[id].createItem;
			string material = id == selectedRecipe ? "SlotSelected" : "SlotPurple";
			if (!DrawElement(element, Color.White * .86f, material)) InventorySurface(r, material, Color.White * .86f);
			SetSlotScale(r);
			MobileItemDrawing.DrawSlot(Main.spriteBatch, ref item, ItemSlot.Context.ChatItem, r.TopLeft());
			if (Hover(r) && !craftingCategoryOpen) {
				Main.HoverItem = item.Clone();
				Main.hoverItemName = item.Name;
				Main.LocalPlayer.mouseInterface = true;
				if (Click(r)) {
					selectedRecipe = id;
					OpenRecipeDetails(r);
					Main.focusRecipe = Array.IndexOf(Main.availableRecipe, id, 0, Main.numAvailableRecipes);
					repeatingOutput = null;
				}
			}
		}
		if (IconButton(layout.CraftFilterButton(craftingExpanded), "Category" + craftingCategory, CraftCategoryName(craftingCategory), craftingCategoryOpen)) {
			craftingCategoryOpen = !craftingCategoryOpen;
			repeatingOutput = null;
		}
		if (IconButton(layout.CraftSearchButton(craftingExpanded), "Search", T("Search"), craftingSearch.Length > 0)) OpenCraftingSearch();
		if (craftingSearch.Length > 0) {
			int offset = craftingExpanded ? 0 : 100;
			Text(craftingSearch, layout.CraftAt(126 + offset, 260, 192, 44), .7f);
			if (TextButton(layout.CraftClearSearch(craftingExpanded), "×")) { craftingSearch = ""; recipeStart = 0; }
		}
		if (craftingRecipes.Count > CraftPageSize) {
			int maxStart = (craftingRecipes.Count - 1) / CraftPageSize * CraftPageSize;
			if (TextButton(layout.CraftPrevious, "<")) recipeStart = Math.Max(0, recipeStart - CraftPageSize);
			Text($"{recipeStart / CraftPageSize + 1}/{maxStart / CraftPageSize + 1}", layout.CraftAt(280, 312, 90, 32), .65f);
			if (TextButton(layout.CraftNext, ">")) recipeStart = Math.Min(maxStart, recipeStart + CraftPageSize);
		}
		if (craftingRecipes.Count == 0 && !(guideSession && guideQuery && guideSlot[0].IsAir)) Text(T("NoMatchingRecipes"), layout.CraftAt(78, 108, 344, 44), .75f);
		if (guideSession && guideQuery) DrawGuideQuerySlot();
		else DrawCraftAction();
		if (!itemDetailsSource.HasValue) DrawRecipeDetails();
		if (!craftingCategoryOpen) return;
		InventoryFrame(layout.CraftCategoryPanel(craftingExpanded), "Tool", Color.White);
		for (int i = 0; i < 12; i++) {
			var r = layout.CraftCategoryButton(i, craftingExpanded);
			InventoryButtonSurface(r, "Tool", Color.White);
			if (!DrawElement(r, Color.White, "Category" + i)) DrawCraftCategoryGlyph(i, r, Color.White);
			Tooltip(r, CraftCategoryName(i));
		}
	}

	private void YieldDetailsToCraftRecipe()
	{
		// Only a new press on a populated recipe cell can bypass the panel.
		if (!recipeDetailsOpen || recipeDetailsDragging || !pointerPressed || used
			|| craftingCategoryOpen || !Hover(recipeDetailsBounds)) return;
		for (int cell = 0; cell < CraftPageSize && recipeStart + cell < craftingRecipes.Count; cell++) {
			if (!Hover(layout.Recipe(cell))) continue;
			CloseRecipeDetails();
			return;
		}
	}

	private void ToggleCraftingSize()
	{
		CloseRecipeDetails();
		craftingExpanded = !craftingExpanded;
		craftingCategoryOpen = false;
		repeatingOutput = null;
		recipeStart = Math.Max(0, craftingRecipes.IndexOf(selectedRecipe)) / CraftPageSize * CraftPageSize;
	}

	private void DrawCraftAction()
	{
		Rectangle r = layout.CraftAction;
		bool enabled = Main.guideItem.IsAir && selectedRecipe >= 0 && Main.mouseItem.IsAir && Main.LocalPlayer.ItemSpace(Main.recipe[selectedRecipe].createItem).CanTakeItemToPersonalInventory;
		InventoryButtonSurface(r, "SlotPurple", enabled ? Color.White * .86f : Color.White * .3f, enabled);
		DrawElement(layout.CraftAction, enabled ? Color.White : Color.White * .4f, "Craft");
		if (selectedRecipe >= 0) {
			Item output = Main.recipe[selectedRecipe].createItem;
			Rectangle icon = ActionInset(r, 10, 4, 42, 42);
			SetSlotScale(icon);
			MobileItemDrawing.DrawSlot(Main.spriteBatch, ref output, ItemSlot.Context.ChatItem, icon.TopLeft(), enabled ? Color.White : Color.Gray);
		}
		Text(T("Craft"), ActionInset(r, 0, 42, 62, 20), .8f);
		Tooltip(r, T("Craft"));
		Item result = enabled && !craftingCategoryOpen ? Main.recipe[selectedRecipe].createItem : null;
		if (!TakeTransactionPress(result, r, crafting: true)) return;
		int available = Array.IndexOf(Main.availableRecipe, selectedRecipe, 0, Main.numAvailableRecipes);
		if (available < 0) return;
		Main.focusRecipe = available;
		MobileInventoryNative.CraftIntoInventory(available, pointerPressed);
	}

	private void OpenCraftingSearch()
	{
		craftingCategoryOpen = false;
		CancelInventoryGesture();
		void Return() {
			IngameFancyUI.Close();
			Main.playerInventory = true;
			nativeView = false;
		}
		IngameFancyUI.OpenUIState(new UIVirtualKeyboard(T("Search"), craftingSearch, text => {
			craftingSearch = text.Trim();
			recipeStart = 0;
			Return();
		}, Return, allowEmpty: true));
	}
}
