using System;

namespace MobileJoystick;

// Mods can discover both Action<object> delegates without referencing the launcher DLL.
// Pass the same textbox instance on the game thread when it receives focus or is tapped
// again, then on blur or panel close. The mod continues to edit and commit its own text.
internal static class MobileTextInputApi
{
    private const string FocusKey = "MobileLauncher.TextInput.Focus";
    private const string BlurKey = "MobileLauncher.TextInput.Blur";
    private static bool available;

    internal static void Register()
    {
        available = true;
        AppContext.SetData(FocusKey, (Action<object>)Focus);
        AppContext.SetData(BlurKey, (Action<object>)Blur);
    }

    internal static void Unregister()
    {
        available = false;
        AppContext.SetData(FocusKey, null);
        AppContext.SetData(BlurKey, null);
    }

    private static void Focus(object field)
    {
        if (available && field != null && MobileTextInputSystem.AutoInput)
            MobileTextInputSystem.Focus(field, fieldClick: true);
    }

    private static void Blur(object field)
    {
        if (available && field != null) MobileTextInputSystem.Blur(field);
    }
}
