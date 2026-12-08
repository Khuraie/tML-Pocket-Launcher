using System;
using System.Collections.Generic;
using System.Reflection;
using MonoMod.RuntimeDetour;
using Newtonsoft.Json.Linq;
using Terraria.GameInput;
using Terraria.Localization;
using Terraria.ModLoader;

namespace MobileJoystick;

internal sealed class MobileAssignedKeybinds : MobileSystem
{
    private delegate List<string> AssignedKeys(ModKeybind key, InputMode mode);
    private delegate List<string> AssignedKeysHook(AssignedKeys next, ModKeybind key, InputMode mode);
    private IDisposable hook;
    private IDictionary<string, ModKeybind> registered;
    private Dictionary<ModKeybind, List<string>> touchBindings = new();
    private string touchLabel;
    private readonly record struct LayoutState(MobileCustomPreset Preset, List<MobileCustomControl> Controls,
        bool BuiltinWheel, int RegisteredCount, GameCulture Culture);
    private LayoutState? layoutState;

    public override void Load()
    {
        registered = (IDictionary<string, ModKeybind>)typeof(KeybindLoader)
            .GetField("modKeybinds", BindingFlags.NonPublic | BindingFlags.Public | BindingFlags.Static)?.GetValue(null);
        if (registered == null) {
            MobileControlsSession.Logger.Warn("Cannot resolve the tModLoader keybind registry for touch bindings.");
            return;
        }
        hook = new Hook(typeof(ModKeybind).GetMethod(nameof(ModKeybind.GetAssignedKeys), new[] { typeof(InputMode) }),
            (AssignedKeysHook)GetAssignedKeys);
    }

    public override void PostSetupContent() => Refresh();
    public override void PostUpdateInput() => Refresh();
    public override void Unload() => hook?.Dispose();

    private List<string> GetAssignedKeys(AssignedKeys next, ModKeybind key, InputMode mode)
    {
        var physical = next(key, mode);
        if (mode != InputMode.Keyboard || physical.Count != 0) return physical;
        if (!touchBindings.TryGetValue(key, out var touch)) {
            // Some mods require a binding before checking JustPressed. Advertise this virtual key
            // only for the pulse, so equipping a generic Dash button still permits normal double taps.
            string dash = MobileDashInput.ModKeyThisFrame;
            return dash != null && registered.TryGetValue(dash, out var dashKey) && dashKey == key
                ? new List<string>(1) { touchLabel ?? MobileSettingsCatalog.Text("Touch") } : physical;
        }
        // Mods receive a mutable List. Keep their edits out of the profile and other bindings.
        if (touch.Count != 1 || touch[0] != touchLabel) {
            touch.Clear();
            touch.Add(touchLabel);
        }
        return touch;
    }

    private void Refresh()
    {
        var config = MobileJoystickConfig.Instance;
        if (registered == null || config == null) return;
        var preset = MobileJoystickLayout.GetCustomPreset(config);
        bool builtin = preset == null || preset.UseMobileLayoutPositions;
        var controls = config.EnableMobileControls && !builtin ? preset.Controls : null;
        var state = new LayoutState(preset, controls, config.EnableMobileControls && builtin && config.ShowModHotkeyWheel,
            PlayerInput.Triggers.Current.KeyStatus.Count, Language.ActiveCulture);
        if (layoutState == state) return;
        Rebuild(state);
        layoutState = state;
    }

    private void Rebuild(LayoutState state)
    {
        touchLabel = MobileSettingsCatalog.Text("Touch");
        var bindings = new Dictionary<ModKeybind, List<string>>();
        void Add(string name) {
            if (!string.IsNullOrEmpty(name) && registered.TryGetValue(name, out var key) && !bindings.ContainsKey(key))
                bindings.Add(key, new List<string>(1) { touchLabel });
        }
        void AddTrigger(string code) {
            if (code?.StartsWith("TRIGGER_", StringComparison.Ordinal) == true) Add(code[8..]);
        }
        if (state.BuiltinWheel) {
            foreach (string key in MobileModKeybinds.WheelSlots) Add(key);
        }
        if (state.Controls != null) {
            foreach (var control in state.Controls) {
                if (control.Launcher is { } launcher) {
                    if (!launcher.Flag("isVisible", true)) continue;
                    switch (launcher.Type) {
                        case "button":
                            AddTrigger(launcher.String("keycode"));
                            break;
                        case "joystick" when launcher.String("mode", "KEYBOARD") != "MOUSE" && launcher.Data["joystickKeys"] is JArray directions && directions.Count >= 4:
                            for (int i = 0; i < 4; i++) AddTrigger(directions[i].Value<string>());
                            break;
                        case "radialmenu" when launcher.Data["sectors"] is JArray sectors:
                            int count = Math.Min(sectors.Count, (int)launcher.Number("sectorCount", 8));
                            for (int i = 0; i < count; i++) AddTrigger(sectors[i].Value<string>("keycode"));
                            break;
                    }
                }
                else if (control.Kind == MobileCustomControlKind.Button && control.Action == MobileControlAction.ModKeybind) {
                    Add(control.ModKeybind);
                }
                else if (control.Kind == MobileCustomControlKind.RadialMenu) {
                    int count = Math.Min(control.RadialActions.Count, control.RadialModKeybinds.Count);
                    for (int i = 0; i < count; i++)
                        if (control.RadialActions[i] == MobileControlAction.ModKeybind) Add(control.RadialModKeybinds[i]);
                }
            }
        }
        touchBindings = bindings;
    }
}
