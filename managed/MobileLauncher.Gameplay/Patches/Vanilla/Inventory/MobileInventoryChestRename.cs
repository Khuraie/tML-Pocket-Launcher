using System;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameContent;
using Terraria.GameInput;
using Terraria.UI;

namespace MobileJoystick;

public partial class MobileInventorySystem
{
	private Chest renameChest;
	private int renameChestIndex;
	private string chestNameDraft;

	private bool SameRenameTarget => (uint)renameChestIndex < Main.chest.Length
		&& Main.LocalPlayer.chest == renameChestIndex && ReferenceEquals(Main.chest[renameChestIndex], renameChest);

	private Rectangle ChestNameField {
		get {
			int width = Math.Min(layout.Width - 2 * layout.SideInset, Math.Max(1, (int)(440 * layout.Scale)));
			return new Rectangle((layout.Width - width) / 2, layout.TopInset + (int)(48 * layout.Scale), width,
				Math.Max(1, (int)(48 * layout.Scale)));
		}
	}

	private void BeginChestRename(Player player)
	{
		CancelInventoryGesture();
		renameChestIndex = player.chest;
		renameChest = Main.chest[renameChestIndex];
		Main.defaultChestName = GetDefaultChestName(renameChest);
		chestNameDraft = string.IsNullOrEmpty(renameChest.name) ? Main.defaultChestName : renameChest.name;
		Main.editChest = true; // Retain vanilla's player-control and chat locks during editing.
		Main.clrInput();
		MobileTextInputSystem.Focus(this, ChestNameField);
	}

	private void InputTextChest(On_Main.orig_InputTextChest orig)
	{
		// The mobile editor reads the queue in DrawInventory, including during autopause.
		if (renameChest == null) orig();
	}

	private void ValidateChestRename()
	{
		if (renameChest != null && (!Main.editChest || !Active || Main.LocalPlayer.dead || Main.LocalPlayer.ghost || !SameRenameTarget))
			FinishChestRename(false);
	}

	private void DrawChestRename(bool fresh)
	{
		Main.LocalPlayer.mouseInterface = true;
		if (fresh && Main.hasFocus) {
			PlayerInput.WritingText = true;
			Main.instance.HandleIME();
			string text = Main.GetInputText(chestNameDraft);
			const int limit = 63; // Terraria's chest keyboard limit, measured in UTF-16 code units.
			chestNameDraft = text.Length <= limit ? text : text[..(char.IsHighSurrogate(text[limit - 1]) ? limit - 1 : limit)];
			if (Main.inputTextEscape || Main.inputTextEnter) {
				FinishChestRename(!Main.inputTextEscape);
				return;
			}
		}

		Rectangle field = ChestNameField;
		int gap = Math.Max(2, (int)(6 * layout.Scale));
		Rectangle cancel = new(field.X, field.Bottom + gap, (field.Width - gap) / 2, field.Height);
		Rectangle save = new(cancel.Right + gap, cancel.Y, field.Right - cancel.Right - gap, field.Height);
		Main.spriteBatch.Draw(TextureAssets.MagicPixel.Value, layout.SafeViewport, Color.Black * .45f);
		Text(T("Rename"), new Rectangle(field.X, field.Y - field.Height, field.Width, field.Height), 1f);
		InventoryFrame(field, "SlotSelected", Color.White);
		Text(chestNameDraft + "|", field);
		if (Click(field)) MobileTextInputSystem.Focus(this, field, fieldClick: true);
		if (TextButton(cancel, T("Cancel"))) FinishChestRename(false);
		else if (TextButton(save, T("Save"))) FinishChestRename(true);
	}

	private void FinishChestRename(bool save)
	{
		if (renameChest == null) return;
		if (Main.editChest) {
			if (save && SameRenameTarget) {
				Main.npcChatText = chestNameDraft;
				ChestUI.RenameChestSubmit(Main.LocalPlayer);
				Main.npcChatText = string.Empty;
			}
			else ChestUI.RenameChestCancel();
		}
		renameChest = null;
		chestNameDraft = null;
		MobileTextInputSystem.Blur(this);
		PlayerInput.WritingText = false;
		suppressOpeningPointer = pointerNeedsRelease = true;
	}
}
