using System;
using System.Collections.Generic;
using Newtonsoft.Json.Linq;
using Terraria.Localization;

namespace MobileJoystick;

internal static class MobileControlsText
{
    private sealed record ActiveCatalog(GameCulture Culture, Dictionary<string, string> Entries);

    private static readonly Lazy<Dictionary<string, string>> English = new(() => Load("en-US", null));
    private static readonly Lazy<Dictionary<string, string>> Chinese = new(() => Load("zh-Hans", English.Value));
    private static readonly Lazy<Dictionary<string, string>> Russian = new(() => Load("ru-RU", English.Value));
    private static readonly Lazy<Dictionary<string, string>> Spanish = new(() => Load("es-ES", English.Value));
    private static readonly Lazy<Dictionary<string, string>> Portuguese = new(() => Load("pt-BR", English.Value));
    private static ActiveCatalog activeCatalog;

    private static Dictionary<string, string> Load(string culture, Dictionary<string, string> fallback)
    {
        var entries = fallback != null
            ? new Dictionary<string, string>(fallback, StringComparer.Ordinal)
            : new Dictionary<string, string>(StringComparer.Ordinal);
        JObject ui = JObject.Parse(Hjson.HjsonValue.Parse(
            UiTextureAssets.ReadText($"Localization/{culture}_Mods.MobileJoystick.hjson")).ToString()).Value<JObject>("UI");
        if (ui != null)
        {
            foreach (JProperty property in ui.Properties())
            {
                string value = property.Value.Value<string>();
                if (value != null)
                {
                    entries[property.Name] = value;
                }
            }
        }
        return entries;
    }

    private static Dictionary<string, string> ResolveCatalog(string cultureName) => cultureName switch
    {
        "zh-Hans" => Chinese.Value,
        "ru-RU" => Russian.Value,
        "es-ES" => Spanish.Value,
        "pt-BR" => Portuguese.Value,
        _ => English.Value
    };

    private static Dictionary<string, string> CurrentEntries()
    {
        GameCulture culture = Language.ActiveCulture;
        ActiveCatalog current = activeCatalog;
        if (current != null && ReferenceEquals(current.Culture, culture))
        {
            return current.Entries;
        }
        Dictionary<string, string> entries = ResolveCatalog(culture?.Name);
        activeCatalog = new ActiveCatalog(culture, entries);
        return entries;
    }

    internal static string Get(string key)
    {
        if (string.IsNullOrEmpty(key)) return key ?? string.Empty;
        return CurrentEntries().TryGetValue(key, out string value) ? value : key;
    }

    internal static string Get(string key, params object[] arguments)
    {
        string value = Get(key);
        return arguments == null || arguments.Length == 0 ? value : string.Format(value, arguments);
    }
}
