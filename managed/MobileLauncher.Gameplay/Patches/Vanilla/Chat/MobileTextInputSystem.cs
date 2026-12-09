using System;
using System.Globalization;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Input;
using MonoMod.RuntimeDetour;
using ReLogic.Localization.IME;
using ReLogic.OS;
using Terraria;
using Terraria.GameContent.UI.States;
using Terraria.GameInput;
using Terraria.ModLoader;
using Terraria.UI.Chat;

namespace MobileJoystick;

// WritingText routes characters, but FNA must also start the platform input method.
public sealed class MobileTextInputSystem : MobileSystem
{
    private static object owner;
    private static bool started;
    private static bool manualKeyboard;
    private Hook startTextHook, stopTextHook;
    private static bool fnaField;
    [ThreadStatic] private static bool managingFna;

    [DllImport("main", EntryPoint = "tml_pocket_bridge_take_keyboard_request")]
    private static extern int TakeKeyboardRequest();
    [DllImport("main", EntryPoint = "tml_pocket_bridge_set_ime_visible")]
    private static extern int SetImeVisible(int request);

    private static bool readByField, hadWritingReader;
    private static ulong inputFrame, lastReadFrame, lastWritingRead;
    private static bool RecentField => readByField && inputFrame - lastReadFrame <= 3;
    private static ulong? lastTextReader;
    internal static bool HasTextReader => Main.hasFocus && (HasNativeTextField || owner != null || PlayerInput.WritingText
        || lastTextReader is ulong frame && inputFrame - frame <= 1);
    internal static bool AutoInput => AutoImeEnabled && Main.hasFocus && MobileJoystickConfig.Instance?.EnableMobileControls == true && !MobileMenuSystem.DrawingEditorScene;
    internal static readonly bool AutoImeEnabled = ReadAutoImeEnabled();
    private static bool ReadAutoImeEnabled()
    {
        string value = System.Environment.GetEnvironmentVariable("MOBILEJOYSTICK_AUTO_IME")?.Trim();
        return value != "0" && !string.Equals(value, "false", System.StringComparison.OrdinalIgnoreCase)
            && !string.Equals(value, "off", System.StringComparison.OrdinalIgnoreCase);
    }

    public override void Load()
    {
        if (!Main.dedServ) {
            On_Main.GetInputText += ReadText;
            On_Main.HandleIME += HandleIme;
            On_PlayerInput.UpdateInput += BeforeUpdateInput;
            startTextHook = new Hook(typeof(TextInputEXT).GetMethod(nameof(TextInputEXT.StartTextInput)), (Action<Action>)StartFnaInput);
            stopTextHook = new Hook(typeof(TextInputEXT).GetMethod(nameof(TextInputEXT.StopTextInput)), (Action<Action>)StopFnaInput);
            MobileTextInputApi.Register();
        }
    }

    private static string ReadText(On_Main.orig_GetInputText orig, string oldString, bool allowMultiLine)
    {
        if (Main.hasFocus) lastTextReader = inputFrame;
        if (AutoInput) {
            MobileTextFieldClicks.ConfirmTextReader();
            if (PlayerInput.WritingText) {
                bool beganWriting = !hadWritingReader || inputFrame - lastWritingRead > 3;
                hadWritingReader = true;
                lastWritingRead = inputFrame;
                if (!started && beganWriting && MobileExternalUiSystem.ClickedCustomTextLayer()) FocusNativeField(default);
            }
            if (started) ObserveField();
        }
        KeyboardState keyboard = Keyboard.GetState();
        bool control = keyboard.IsKeyDown(Keys.LeftControl) || keyboard.IsKeyDown(Keys.RightControl);
        bool alt = keyboard.IsKeyDown(Keys.LeftAlt) || keyboard.IsKeyDown(Keys.RightAlt);
        bool shift = keyboard.IsKeyDown(Keys.LeftShift) || keyboard.IsKeyDown(Keys.RightShift);
        bool shortcut = control && !alt
            || shift && (keyboard.IsKeyDown(Keys.Insert) || keyboard.IsKeyDown(Keys.Delete));
        if (MobileJoystickConfig.Instance?.EnableMobileControls != true || !Main.hasFocus
            || keyboard.IsKeyDown(Keys.Back) || shortcut)
            return orig(oldString, allowMultiLine);

        bool backspace = false;
        for (int i = 0; i < Main.keyCount; i++)
            backspace |= Main.keyInt[i] == '\b';
        if (!backspace) return orig(oldString, allowMultiLine);

        // SDL soft keys can be pressed and released within one event poll. FNA
        // still queues their text events, but vanilla only deletes held keys.
        // Replay the text in order so typing + deleting in one frame stays correct.
        StringBuilder text = new(oldString ?? "");
        int retained = 0;
        for (int i = 0; i < Main.keyCount; i++) {
            int key = Main.keyInt[i];
            if (key == '\b') {
                if (text.Length == 0) continue;
                string current = text.ToString();
                var snippets = ChatManager.ParseMessage(current, Color.White);
                int start = snippets.Count > 0 && snippets[^1].DeleteWhole
                    ? current.Length - snippets[^1].TextOriginal.Length
                    : StringInfo.ParseCombiningCharacters(current)[^1];
                text.Length = start;
            }
            else if (key >= 32 && key != 127) text.Append(Main.keyString[i]);
            else {
                // Keep Enter/Escape and other controls for the vanilla handler.
                Main.keyInt[retained] = key;
                Main.keyString[retained++] = Main.keyString[i];
            }
        }
        Main.keyCount = retained;
        return orig(text.ToString(), allowMultiLine);
    }

    // Some mod editors (e.g. ImproveGame) consume Main.keyString directly. Sample
    // their writing flag before Terraria clears it in PlayerInput.UpdateInput.
    private static void BeforeUpdateInput(On_PlayerInput.orig_UpdateInput orig)
    {
        if (Main.hasFocus && PlayerInput.WritingText) lastTextReader = inputFrame;
        if (started && AutoInput && PlayerInput.WritingText) ObserveField();
        orig();
    }

    private static void HandleIme(On_Main.orig_HandleIME orig, Main game)
    {
        if (AutoInput && PlayerInput.WritingText) {
            MobileTextFieldClicks.ConfirmTextReader();
            if (started) ObserveField();
        }
        // Vanilla chat also calls HandleIME while no chat is open. A mod may
        // draw its active field later in the same frame; keep its composition alive.
        if (!PlayerInput.WritingText && (manualKeyboard || AutoInput && (RecentField || fnaField))) return;
        // Terraria's own Enable/Disable is driven by WritingText each frame.
        // Only an independent FNA editor owns a session until StopTextInput.
        bool outer = managingFna;
        managingFna = true;
        try { orig(game); }
        finally { managingFna = outer; }
    }

    private static void ObserveField()
    {
        lastReadFrame = inputFrame;
        readByField = true;
        if (!TextInputEXT.IsTextInputActive()) {
            // A stop can leave the Android session open. Restore text events
            // without explicitly reopening a keyboard the user may have dismissed.
            managingFna = true;
            try { TextInputEXT.StartTextInput(); }
            finally { managingFna = false; }
        }
    }

    private static void StartFnaInput(Action original)
    {
        original();
        if (managingFna || !AutoInput) return;
        if (MobileTextFieldClicks.ConfirmTextReader() || started) fnaField = true;
    }

    private static void StopFnaInput(Action original)
    {
        if (!managingFna && fnaField) {
            fnaField = false;
            if (!manualKeyboard && owner == null && !RecentField && !HasNativeTextField) { Stop(); return; }
        }
        if (!managingFna && manualKeyboard && Platform.Get<IImeService>().IsEnabled) return;
        original();
    }

    private const int ManualImeRequest = 3;
    private const int FieldClickImeRequest = 4;

    private static void OpenSession(Rectangle bounds, bool manualRequest = false)
    {
        if (bounds.Width > 0) TextInputEXT.SetInputRectangle(bounds);
        managingFna = true;
        try {
            var service = Platform.Get<IImeService>();
            if (!service.IsEnabled) service.Enable();
            if (!TextInputEXT.IsTextInputActive()) TextInputEXT.StartTextInput();
        }
        finally { managingFna = false; }
        // SDL can collect text while GameActivity still requires an explicit show request.
        started = SetImeVisible(manualRequest ? ManualImeRequest : FieldClickImeRequest) >= 0;
    }

    internal static void Focus(object field, Rectangle bounds = default, bool fieldClick = false)
    {
        if (field == null || !Main.hasFocus) return;
        bool sameOwner = ReferenceEquals(owner, field);
        owner = field;
        PlayerInput.WritingText = true;
        if (sameOwner && !fieldClick) return;
        MobileTextFieldClicks.ClearClick();
        if (!AutoInput) {
            Main.instance.HandleIME();
            Stop();
            return;
        }
        OpenSession(bounds);
    }

    internal static void FocusNativeField(Rectangle bounds)
    {
        if (!AutoInput) return;
        owner = null;
        MobileTextFieldClicks.ClearClick();
        readByField = true;
        lastReadFrame = inputFrame;
        PlayerInput.WritingText = true;
        OpenSession(bounds);
    }

    internal static void ShowKeyboard()
    {
        // Manual input belongs to the current game screen, even when no field has focus.
        manualKeyboard = true;
        OpenSession(default, manualRequest: true);
    }

    private static bool HasNativeTextField => Main.drawingPlayerChat || Main.editSign || Main.editChest
        || Main.gameMenu && Main.MenuUI?.CurrentState is UIVirtualKeyboard
        || Main.inFancyUI && Main.InGameUI?.CurrentState is UIVirtualKeyboard;

    internal static void Blur(object field)
    {
        if (field == null || !ReferenceEquals(owner, field)) return;
        owner = null;
        readByField = false;
        Stop();
    }

    private static void Stop()
    {
        if (started) {
            started = false;
            managingFna = true;
            try {
                Platform.Get<IImeService>().Disable();
                TextInputEXT.StopTextInput();
            }
            finally { managingFna = false; }
            SetImeVisible(0);
        }
        manualKeyboard = fnaField = false;
    }

    public override void PostUpdateInput()
    {
        if (Main.dedServ) return;
        inputFrame++;
        MobileTextFieldClicks.BeginInputFrame();
        // Do not consume the request while the Game Tools dialog is giving focus back.
        if (Main.hasFocus && TakeKeyboardRequest() != 0) ShowKeyboard();
        manualKeyboard = manualKeyboard && Platform.Get<IImeService>().IsEnabled;
        // Observing a field keeps an explicitly opened session alive. Only a field
        // click (or the manual keyboard button) can ask Android to show it.
        if (!Main.hasFocus || !(manualKeyboard || owner != null || HasNativeTextField || RecentField || fnaField)) {
            readByField = false;
            Stop();
        }
    }

    public override void OnWorldUnload()
    {
        MobileTextFieldClicks.ClearClick();
        owner = null;
        readByField = fnaField = hadWritingReader = false;
        lastReadFrame = lastWritingRead = 0;
        lastTextReader = null;
        Stop();
    }
    public override void Unload()
    {
        if (!Main.dedServ) {
            MobileTextInputApi.Unregister();
            On_Main.GetInputText -= ReadText;
            On_Main.HandleIME -= HandleIme;
            On_PlayerInput.UpdateInput -= BeforeUpdateInput;
            OnWorldUnload();
            stopTextHook?.Dispose();
            startTextHook?.Dispose();
            stopTextHook = startTextHook = null;
        }
    }
}
