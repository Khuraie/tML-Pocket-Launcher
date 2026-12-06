using System;
using System.Reflection;
using MonoMod.RuntimeDetour;
using Terraria;
using Terraria.GameContent.UI.Elements;
using Terraria.GameContent.UI.States;
using Terraria.UI;

namespace MobileJoystick;

internal sealed class MobileTextFieldClicks : MobileSystem
{
    private Type inputFieldType;
    private Hook focusFieldClick;

    public override void Load()
    {
        if (Main.dedServ) return;
        var game = typeof(Main).Assembly;
        inputFieldType = game.GetType("Terraria.ModLoader.UI.UIInputTextField");
        // UIFocusInputTextField overrides LeftClick without forwarding to UIElement.
        var focusFieldType = game.GetType("Terraria.ModLoader.UI.UIFocusInputTextField");
        var click = focusFieldType?.GetMethod(nameof(UIElement.LeftClick),
            BindingFlags.Instance | BindingFlags.Public | BindingFlags.DeclaredOnly, null, new[] { typeof(UIMouseEvent) }, null);
        if (click != null)
            focusFieldClick = new Hook(click, (Action<Action<UIElement, UIMouseEvent>, UIElement, UIMouseEvent>)FocusFieldClicked);
        On_UIElement.LeftClick += ElementClicked;
    }

    private static void FocusFieldClicked(Action<UIElement, UIMouseEvent> orig, UIElement field, UIMouseEvent evt)
    {
        orig(field, evt);
        if (evt.Target == field) RequestKeyboard(field);
    }

    private void ElementClicked(On_UIElement.orig_LeftClick orig, UIElement element, UIMouseEvent evt)
    {
        orig(element, evt);
        // A click bubbles through ancestors. Check the original hit once, after
        // the owner has handled the event (e.g. toggled a search bar on or off).
        if (evt.Target != element) return;
        if (element.GetType() == inputFieldType || element is UITextBox { Parent: UIVirtualKeyboard }) {
            RequestKeyboard(element);
            return;
        }
        var bar = element as UISearchBar ?? (element is UITextBox ? element.Parent as UISearchBar : null);
        if (bar?.IsWritingText == true) RequestKeyboard(bar);
    }

    private static void RequestKeyboard(UIElement field) =>
        MobileTextInputSystem.FocusNativeField(MobileExternalUiSystem.PanelBounds(field));

    public override void Unload()
    {
        if (Main.dedServ) return;
        On_UIElement.LeftClick -= ElementClicked;
        focusFieldClick?.Dispose();
        focusFieldClick = null;
    }
}
