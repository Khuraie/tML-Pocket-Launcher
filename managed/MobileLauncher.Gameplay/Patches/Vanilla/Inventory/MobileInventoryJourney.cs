using System;
using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.DataStructures;
using Terraria.GameContent;
using Terraria.GameContent.Creative;
using Terraria.ID;
using Terraria.ModLoader;
using Terraria.UI;

namespace MobileJoystick;

public partial class MobileInventorySystem
{
	private bool journeyOpen, journeyCopies, journeyFilters;
	private int researchSlot = -1, researchType, copyType, copyPage, copyCategory = 9;
	private int copyRevision = -1;
	private readonly List<int> copyItems = new();
	private const int JourneyPageSize = 40;

	internal static void OpenJourney()
	{
		Player player = Main.LocalPlayer;
		player.ToggleCreativeMenu();
		if (!Main.CreativeMenu.Enabled || !Enabled || player.dead || player.difficulty != PlayerDifficultyID.Creative
			|| Terraria.GameInput.PlayerInput.UsingGamepad || MobileJoystickInput.AutoHiddenForKeyboardMouse
			|| player.chest != -1 || Main.InReforgeMenu) return;
		Main.CreativeMenu.CloseMenu();
		var view = Instance;
		view.nativeView = false;
		view.CancelInventoryGesture();
		view.CloseJourney();
		view.journeyOpen = true;
		OpenedFromControl();
	}

	private void CloseJourney()
	{
		journeyOpen = journeyCopies = journeyFilters = false;
		researchSlot = -1;
		researchType = copyType = copyPage = 0;
		copyCategory = 9;
		copyRevision = -1;
		copyItems.Clear();
	}

	private void DrawJourney()
	{
		Player player = Main.LocalPlayer;
		Main.LocalPlayer.mouseInterface = true;
		float scale = Math.Min(layout.SafeViewport.Width / 900f, layout.SafeViewport.Height / 544f);
		Rectangle Cell(int x, int y, int w, int h) => new(
			layout.SafeViewport.Center.X + (int)((x - 432) * scale),
			layout.SafeViewport.Center.Y + (int)((y - 256) * scale),
			Math.Max(1, (int)(w * scale)), Math.Max(1, (int)(h * scale)));
		InventoryFrame(Cell(0, 0, 864, 512), "Tool", Color.White);
		if (TextButton(Cell(12, 10, 190, 46), T("JourneyResearch"), !journeyCopies)) { journeyCopies = false; journeyFilters = false; }
		if (TextButton(Cell(210, 10, 190, 46), T("JourneyDuplicate"), journeyCopies)) journeyCopies = true;
		if (TextButton(Cell(530, 10, 200, 46), T("JourneyPowers"))) {
			CloseJourney();
			player.ToggleCreativeMenu();
			return;
		}
		if (TextButton(Cell(738, 10, 114, 46), T("Close"))) { CloseJourney(); return; }
		const int columns = 10;
		if (!journeyCopies) {
			for (int i = 0; i < 50; i++) {
				Rectangle cell = Cell(14 + i % columns * 84, 68 + i / columns * 65, 61, 61);
				Item item = player.inventory[i];
				DrawPhoneSlot(item, ItemSlot.Context.ChatItem, i, cell, dragHighlight: researchSlot == i && item.type == researchType);
				if (Click(cell)) { researchSlot = i; researchType = item.type; }
			}
			Item selected = researchSlot < 0 ? null : player.inventory[researchSlot];
			if (selected == null || selected.IsAir || selected.type != researchType) return;
			bool eligible = Main.LocalPlayerCreativeTracker.ItemSacrifices.TryGetSacrificeNumbers(selected.type, out int have, out int need);
			Text(eligible ? $"{selected.Name}   {Math.Min(have, need)}/{need}" : selected.Name, Cell(14, 419, 554, 65));
			if (eligible && have < need && !selected.favorited && ItemLoader.CanResearch(selected)
				&& TextButton(Cell(592, 419, 254, 65), T("JourneyResearch")) && !player.HasLockedInventory()) {
				CreativeUI.SacrificeItem(ref player.inventory[researchSlot], out int consumed);
				if (consumed > 0) Recipe.FindRecipes();
			}
			return;
		}

		var tracker = Main.LocalPlayerCreativeTracker.ItemSacrifices;
		if (copyRevision != tracker.LastEditId) {
			copyItems.Clear();
			tracker.FillListOfItemsThatCanBeObtainedInfinitely(copyItems);
			copyItems.RemoveAll(type => !ContentSamples.ItemsByType.TryGetValue(type, out var item) || !MatchesItemCategory(item, copyCategory));
			copyItems.Sort();
			copyRevision = tracker.LastEditId;
			copyPage = Math.Min(copyPage, Math.Max(0, (copyItems.Count - 1) / JourneyPageSize));
			if (!copyItems.Contains(copyType)) copyType = 0;
		}
		if (TextButton(Cell(14, 68, 272, 45), CraftCategoryName(copyCategory), journeyFilters)) journeyFilters = !journeyFilters;
		if (journeyFilters) {
			for (int i = 0; i < craftingFilters.Length; i++) {
				if (!TextButton(Cell(14 + i % 3 * 279, 127 + i / 3 * 65, 270, 58), CraftCategoryName(i), copyCategory == i)) continue;
				copyCategory = i;
				copyPage = 0;
				copyRevision = -1;
				journeyFilters = false;
				break;
			}
			return;
		}
		for (int i = 0; i < JourneyPageSize && copyPage * JourneyPageSize + i < copyItems.Count; i++) {
			int type = copyItems[copyPage * JourneyPageSize + i];
			Rectangle cell = Cell(14 + i % columns * 84, 124 + i / columns * 65, 61, 61);
			DrawPhoneSlot(ContentSamples.ItemsByType[type], ItemSlot.Context.CreativeInfinite, i, cell, dragHighlight: copyType == type);
			if (Click(cell)) copyType = type;
		}
		int pages = Math.Max(1, (copyItems.Count + JourneyPageSize - 1) / JourneyPageSize);
		if (copyPage > 0 && TextButton(Cell(562, 68, 62, 45), "<")) copyPage--;
		Text($"{copyPage + 1}/{pages}", Cell(630, 68, 136, 45));
		if (copyPage + 1 < pages && TextButton(Cell(782, 68, 64, 45), ">")) copyPage++;
		if (copyItems.Count == 0) Text(T("JourneyNoCopies"), Cell(14, 156, 832, 60));
		if (copyType == 0) return;
		Item sample = ContentSamples.ItemsByType[copyType];
		Text(sample.Name, Cell(14, 419, 554, 65));
		if (TextButton(Cell(592, 419, 254, 65), T("JourneyDuplicate")) && Main.mouseItem.IsAir && !player.HasLockedInventory()
			&& tracker.TryGetSacrificeNumbers(copyType, out int count, out int cap) && count >= cap) {
			Item copy = new(copyType);
			copy.stack = copy.maxStack;
			copy.OnCreated(new JourneyDuplicationItemCreationContext());
			Main.mouseItem = player.GetItem(Main.myPlayer, copy, GetItemSettings.InventoryUIToInventorySettingsShowAsNew);
			if (!Main.mouseItem.IsAir) CloseJourney();
			Recipe.FindRecipes();
		}
	}
}
