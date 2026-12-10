using System;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.UI;

namespace MobileJoystick;

public sealed partial class MobileExternalUiSystem : MobileSystem
{
	private const BindingFlags Flags = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance | BindingFlags.Static;

	internal static bool HasDedicatedKeyboardClick(UIElement field) =>
		field.GetType().FullName == MagicStorageSearchBarName || browserTextBox?.IsInstanceOfType(field) == true;

	internal static bool BlocksInventory(Vector2 point) => MobileCalamityUiSystem.HitsSummonPanel(point) || BlocksMachineSlot(point);

	// The codebreaker's own item slots still receive taps over its panel background.
	internal static bool BlocksMachineSlot(Vector2 point) => MobileCalamityUiSystem.HitsEnchantPanel(point)
		|| MobileCalamityUiSystem.HitsDifficulty(point) || MobileInventorySystem.FargoNativeHit(point) || BrowserElement(point) != null || HitsForeignInterface(point);

	public override void Load()
	{
		if (Main.dedServ) return;
		On_UserInterface.Update += UpdateExternalInterface;
		MobileSettingsTouchAudio.Load();
		LoadForeignInterfaces();
	}

	public override void PostUpdateInput()
	{
		if (Main.dedServ) return;
		UpdateForeignTouchScroll();
		DismissBoundMasterControlHint();
	}

	public override void PostSetupContent()
	{
		if (Main.dedServ) return;
		FindForeignPanelTypes();
		LoadRecipeBrowser();
		LoadMagicStorageDragRendering();
	}

	// All optional mods have created their UI by this stage, regardless of
	// PostSetupContent ordering. Drawing and hit tests share the real UIElement.
	public override void PostAddRecipes()
	{
		RegisterBrowserLayout();
		RegisterBossLogButton();
		statSign = StatSignLayout.Register();
	}

	internal static bool IsFullScreenModPage(UserInterface ui) => ui?.CurrentState is { } state
		&& (Main.gameMenu ? Main.menuMode == 888 && ui == Main.MenuUI : Main.inFancyUI && ui == Main.InGameUI)
		&& (IsForeignState(state) || state.GetType().Namespace == "Terraria.ModLoader.Config.UI");

	private static void UpdateExternalInterface(On_UserInterface.orig_Update orig, UserInterface self, GameTime time)
	{
		if (Main.ingameOptionsWindow && IsForeignState(self.CurrentState) && MobileMenuSystem.DrawingEditorScene) return;
		if (SuspendBrowserInput(self)) return;
		var state = self.CurrentState;
		bool fullScreen = IsFullScreenModPage(self);
		bool overlay = !fullScreen && !Main.gameMenu && IsForeignState(state);
		if (overlay) inputInterfaces.AddOrUpdate(state, self);
		// Full-screen pages share a vanilla layer. Apply the same scale inside their own update and draw.
		using var modScale = new MobileUiScale.ModScope(overlay || fullScreen, fullScreenPage: fullScreen);
		var sample = fullScreen && Main.hasFocus && MobileJoystickConfig.Instance is { EnableMobileControls: true, EnableTouchInput: true }
			? MobileTouchInput.PointerForPage(state) : null;
		using var pointer = new MobileModPopupTouch.PointerScope(overlay ? MobileModPopupTouch.Current : sample, Main.UIScale, state);
		using var quiet = sample.HasValue ? MobileSettingsTouchAudio.Enter() : default;
		if (overlay || fullScreen) RefreshModLayout(self);
		if (statSign != null && state == statSign.Root) statSign.Apply();
		ApplyObservedBeforeInput(self.CurrentState);
		MobileSpriteLayerLayout.UpdateInterface(orig, self, time);
		if (overlay) MobileModPopupTouch.CompleteWithdrawal(self.CurrentState);
	}

	private sealed class LayoutSize { internal Vector2 Value; }
	private static readonly System.Runtime.CompilerServices.ConditionalWeakTable<UIState, LayoutSize> layoutSizes = new();

	private static void RefreshModLayout(UserInterface ui)
	{
		var dimensions = ui.GetDimensions();
		var size = new Vector2(dimensions.Width, dimensions.Height);
		var saved = layoutSizes.GetOrCreateValue(ui.CurrentState);
		if (saved.Value == size) return;
		ui.Use();
		ui.Recalculate();
		saved.Value = size;
	}

	internal static Rectangle PanelBounds(UIElement panel)
	{
		if (panel == null) return Rectangle.Empty;
		CalculatedStyle bounds = panel.GetOuterDimensions();
		float scale = MobileUiScale.EffectiveModScale;
		int x = (int)MathF.Floor(bounds.X * scale), y = (int)MathF.Floor(bounds.Y * scale);
		return new Rectangle(x, y, (int)MathF.Ceiling((bounds.X + bounds.Width) * scale) - x,
			(int)MathF.Ceiling((bounds.Y + bounds.Height) * scale) - y);
	}

	public override void Unload()
	{
		ResetForeignTouchScroll();
		if (!Main.dedServ) {
			On_UserInterface.Update -= UpdateExternalInterface;
			MobileSettingsTouchAudio.Unload();
		}
		UnloadRecipeBrowser();
		UnloadMagicStorage();
		statSign?.Restore();
		statSign = null;
		UnloadForeignInterfaces();
	}
}
