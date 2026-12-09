using System;
using System.Reflection;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Graphics;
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
    private static UIElement clicked, readingElement;
    private static int clickFrames;

    internal static void ClearClick()
    {
        clicked = null;
        clickFrames = 0;
    }

    internal static void BeginInputFrame()
    {
        if (clicked != null && (!MobileTextInputSystem.AutoInput || --clickFrames <= 0)) ClearClick();
    }

    internal static bool ConfirmTextReader()
    {
        if (clicked == null || clicked != readingElement) return false;
        RequestKeyboard(clicked);
        return true;
    }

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
        On_UIElement.Draw += DrawElement;
        On_UIElement.Update += UpdateElement;
    }

    private static void FocusFieldClicked(Action<UIElement, UIMouseEvent> orig, UIElement field, UIMouseEvent evt)
    {
        orig(field, evt);
        if (evt.Target == field) RequestKeyboard(field);
    }

    private void ElementClicked(On_UIElement.orig_LeftClick orig, UIElement element, UIMouseEvent evt)
    {
        bool target = evt.Target == element && MobileTextInputSystem.AutoInput && !MobileExternalUiSystem.HasDedicatedKeyboardClick(element);
        if (target) {
            clicked = element;
            clickFrames = 3;
        }
        orig(element, evt);
        // A click bubbles through ancestors. Check the original hit once, after
        // the owner has handled the event (e.g. toggled a search bar on or off).
        if (!target) return;
        if (element.GetType() == inputFieldType || element is UITextBox { Parent: UIVirtualKeyboard }) {
            RequestKeyboard(element);
            return;
        }
        var bar = element as UISearchBar ?? (element is UITextBox ? element.Parent as UISearchBar : null);
        if (bar?.IsWritingText == true) RequestKeyboard(bar);
    }

    // A custom field may read in DrawSelf or Update. Restore the current element
    // after each child so a nearby field cannot confirm an unrelated click.
    private static void DrawElement(On_UIElement.orig_Draw orig, UIElement element, SpriteBatch batch)
    {
        if (clicked == null) { orig(element, batch); return; }
        var previous = readingElement;
        readingElement = element;
        try { orig(element, batch); }
        finally { readingElement = previous; }
    }

    private static void UpdateElement(On_UIElement.orig_Update orig, UIElement element, GameTime time)
    {
        if (clicked == null) { orig(element, time); return; }
        var previous = readingElement;
        readingElement = element;
        try { orig(element, time); }
        finally { readingElement = previous; }
    }

    private static void RequestKeyboard(UIElement field) =>
        MobileTextInputSystem.FocusNativeField(MobileExternalUiSystem.PanelBounds(field));

    public override void Unload()
    {
        if (Main.dedServ) return;
        On_UIElement.LeftClick -= ElementClicked;
        On_UIElement.Draw -= DrawElement;
        On_UIElement.Update -= UpdateElement;
        ClearClick();
        readingElement = null;
        focusFieldClick?.Dispose();
        focusFieldClick = null;
    }
}
