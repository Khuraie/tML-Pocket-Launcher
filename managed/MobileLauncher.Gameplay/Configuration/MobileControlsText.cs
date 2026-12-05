using System;
using Newtonsoft.Json.Linq;
using Terraria.Localization;

namespace MobileJoystick;

internal static class MobileControlsText
{
    private static readonly Lazy<JObject> English = new(() => Load("en-US"));
    private static readonly Lazy<JObject> Chinese = new(() => Load("zh-Hans"));
    private static readonly Lazy<JObject> Russian = new(() => Load("ru-RU"));
    private static readonly Lazy<JObject> Spanish = new(() => Load("es-ES"));
    private static readonly Lazy<JObject> Portuguese = new(() => Load("pt-BR"));

    private static JObject Load(string culture) => JObject.Parse(Hjson.HjsonValue.Parse(
        UiTextureAssets.ReadText($"Localization/{culture}_Mods.MobileJoystick.hjson")).ToString()).Value<JObject>("UI");

    internal static string Get(string key, params object[] arguments)
    {
        var catalog = Language.ActiveCulture.Name switch
        {
            "zh-Hans" => Chinese,
            "ru-RU" => Russian,
            "es-ES" => Spanish,
            "pt-BR" => Portuguese,
            _ => English
        };
        string value = catalog.Value.Value<string>(key) ?? English.Value.Value<string>(key) ?? key;
        return arguments.Length == 0 ? value : string.Format(value, arguments);
    }
}
