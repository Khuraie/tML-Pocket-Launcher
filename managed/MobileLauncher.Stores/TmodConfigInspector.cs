using System.Buffers.Binary;
using System.IO.Compression;
using System.Reflection;
using System.Reflection.Metadata;
using System.Reflection.Metadata.Ecma335;
using System.Reflection.PortableExecutable;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace MobileLauncher.Stores;

/// <summary>
/// Safely inspects a .tmod archive's compiled assembly metadata + HJSON localization
/// without loading or executing any mod code, producing the full in-game ModConfig schema
/// (DisplayName, Scope, Headers, Labels, Tooltips, DefaultValues, Range/Slider, Enums)
/// merged with any saved ModConfigs/*.json overrides on disk.
/// </summary>
internal static class TmodConfigInspector
{
    private const int MaxEntryBytes = 48 * 1024 * 1024;
    private static readonly Regex TerrariaColorTag = new(@"\[c/[0-9a-fA-F]{6}:([^\]]*)\]", RegexOptions.Compiled);
    private static readonly Regex HjsonKeyValue = new(@"^\s*""?([A-Za-z0-9_.$@-]+)""?\s*:\s*(.*)$", RegexOptions.Compiled);

    internal static JsonObject InspectMod(string tmodPath, string modConfigsDir, string? languageTag)
    {
        if (string.IsNullOrWhiteSpace(tmodPath) || !File.Exists(tmodPath))
            throw new FileNotFoundException("找不到模组 .tmod 文件");

        var (modName, dllBytes, hjsonEntries) = ReadTmodPayload(tmodPath, languageTag);
        var localization = ParseHjsonFiles(hjsonEntries, modName);

        var configs = new JsonArray();
        var matchedFiles = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        if (dllBytes is { Length: > 64 })
        {
            var inspected = InspectAssemblyConfigs(dllBytes, modName, localization, modConfigsDir);
            foreach (var cfg in inspected)
            {
                var fn = cfg["fileName"]?.GetValue<string>();
                if (!string.IsNullOrEmpty(fn)) matchedFiles.Add(fn);
                configs.Add(cfg);
            }
        }

        // Also include any saved ModConfigs/<ModName>_*.json files on disk not covered by assembly scan.
        if (Directory.Exists(modConfigsDir))
        {
            foreach (var file in Directory.GetFiles(modConfigsDir, "*.json").OrderBy(f => f, StringComparer.OrdinalIgnoreCase))
            {
                var name = Path.GetFileName(file);
                var baseName = Path.GetFileNameWithoutExtension(name);
                var prefix = baseName.Split('_')[0];
                if (!prefix.Equals(modName, StringComparison.OrdinalIgnoreCase) &&
                    !baseName.Equals(modName, StringComparison.OrdinalIgnoreCase))
                    continue;
                if (!matchedFiles.Add(name)) continue;

                var saved = TryReadJsonObject(file);
                var fields = new JsonArray();
                if (saved != null)
                {
                    foreach (var kv in saved)
                    {
                        fields.Add(FieldFromJsonValue(kv.Key, kv.Value));
                    }
                }
                configs.Add(new JsonObject
                {
                    ["className"] = baseName.Contains('_') ? baseName[(baseName.IndexOf('_') + 1)..] : baseName,
                    ["fileName"] = name,
                    ["displayName"] = Humanize(baseName.Contains('_') ? baseName[(baseName.IndexOf('_') + 1)..] : baseName),
                    ["scope"] = "ClientSide",
                    ["existsOnDisk"] = true,
                    ["fromAssembly"] = false,
                    ["fields"] = fields,
                    ["rawJson"] = saved?.ToJsonString(new JsonSerializerOptions { WriteIndented = true }) ?? "{}"
                });
            }
        }

        return new JsonObject
        {
            ["modName"] = modName,
            ["configs"] = configs,
        };
    }

    private static (string ModName, byte[]? DllBytes, List<(string Path, string Text)> Hjson) ReadTmodPayload(string tmodPath, string? langTag)
    {
        using var fs = File.OpenRead(tmodPath);
        using var br = new BinaryReader(fs, Encoding.UTF8, leaveOpen: false);

        var magic = br.ReadBytes(4);
        if (Encoding.ASCII.GetString(magic) != "TMOD")
            throw new InvalidDataException("无效的 .tmod 文件头");
        _ = br.ReadString(); // loader version
        fs.Seek(20 + 256, SeekOrigin.Current); // sha1 + sig
        var dataLength = br.ReadInt32();
        if (dataLength < 0) throw new InvalidDataException("无效的 .tmod 长度");
        var modName = br.ReadString();
        _ = br.ReadString(); // mod version
        var count = br.ReadInt32();
        if (count is < 1 or > 150_000) throw new InvalidDataException("无效的 .tmod 文件表");

        var entries = new List<(string Name, int Unpacked, int Packed, long Offset)>(count);
        long offset = 0;
        for (int i = 0; i < count; i++)
        {
            var name = br.ReadString();
            var unpacked = br.ReadInt32();
            var packed = br.ReadInt32();
            entries.Add((name, unpacked, packed, offset));
            offset += packed;
        }
        var dataStart = fs.Position;

        // Pick primary mod DLL
        byte[]? dllBytes = null;
        var dllTarget = modName + ".dll";
        var dllEntry = entries.FirstOrDefault(e => e.Name.Equals(dllTarget, StringComparison.OrdinalIgnoreCase))
            is { Unpacked: > 0 } exact
            ? exact
            : entries.FirstOrDefault(e => e.Name.EndsWith(".dll", StringComparison.OrdinalIgnoreCase) && !e.Name.Contains('/'));
        if (dllEntry.Unpacked > 0 && dllEntry.Unpacked <= MaxEntryBytes && dllEntry.Packed <= MaxEntryBytes)
        {
            dllBytes = ExtractEntry(fs, dataStart, dllEntry.Offset, dllEntry.Unpacked, dllEntry.Packed);
        }

        // Pick English + user-language .hjson files (load English first, then user locale overrides!)
        var wantedCulture = MapLocaleToTmlCulture(langTag);
        var hjsonList = new List<(string Path, string Text)>();

        void CollectCulture(string prefix)
        {
            foreach (var e in entries)
            {
                if (!e.Name.EndsWith(".hjson", StringComparison.OrdinalIgnoreCase)) continue;
                var normalized = e.Name.Replace('\\', '/');
                var file = Path.GetFileName(normalized);
                var inCultureFolder = normalized.Contains($"/{prefix}/", StringComparison.OrdinalIgnoreCase)
                    || normalized.StartsWith($"{prefix}/", StringComparison.OrdinalIgnoreCase);
                var startsWithCulture = file.StartsWith(prefix, StringComparison.OrdinalIgnoreCase);
                if (!inCultureFolder && !startsWithCulture) continue;
                if (e.Unpacked is <= 0 or > 4 * 1024 * 1024) continue;
                try
                {
                    var raw = ExtractEntry(fs, dataStart, e.Offset, e.Unpacked, e.Packed);
                    hjsonList.Add((normalized, Encoding.UTF8.GetString(raw)));
                }
                catch { /* skip malformed localization file */ }
            }
        }

        CollectCulture("en-US");
        if (!string.IsNullOrEmpty(wantedCulture) && !wantedCulture.Equals("en-US", StringComparison.OrdinalIgnoreCase))
        {
            CollectCulture(wantedCulture);
        }

        return (modName, dllBytes, hjsonList);
    }

    private static byte[] ExtractEntry(FileStream fs, long dataStart, long offset, int unpacked, int packed)
    {
        fs.Seek(dataStart + offset, SeekOrigin.Begin);
        var raw = new byte[packed];
        fs.ReadExactly(raw, 0, packed);
        if (unpacked == packed) return raw;
        using var ms = new MemoryStream(raw);
        using var deflate = new DeflateStream(ms, CompressionMode.Decompress);
        var output = new byte[unpacked];
        var total = 0;
        while (total < unpacked)
        {
            var n = deflate.Read(output, total, unpacked - total);
            if (n <= 0) break;
            total += n;
        }
        return output;
    }

    private static string MapLocaleToTmlCulture(string? lang)
    {
        var l = (lang ?? "").Trim().ToLowerInvariant();
        if (l.StartsWith("zh")) return "zh-Hans";
        if (l.StartsWith("ru")) return "ru-RU";
        if (l.StartsWith("es")) return "es-ES";
        if (l.StartsWith("pt")) return "pt-BR";
        if (l.StartsWith("fr")) return "fr-FR";
        if (l.StartsWith("de")) return "de-DE";
        if (l.StartsWith("it")) return "it-IT";
        if (l.StartsWith("pl")) return "pl-PL";
        return "en-US";
    }

    private static List<JsonObject> InspectAssemblyConfigs(
        byte[] dllBytes,
        string modName,
        Dictionary<string, string> loc,
        string modConfigsDir)
    {
        var result = new List<JsonObject>();
        using var ms = new MemoryStream(dllBytes, writable: false);
        using var pe = new PEReader(ms);
        if (!pe.HasMetadata) return result;
        var mr = pe.GetMetadataReader();

        // Index all TypeDefinitions by full name & handle
        var typeByHandle = new Dictionary<TypeDefinitionHandle, TypeDefinition>();
        var enumMembers = new Dictionary<string, List<(string Name, long Value)>>(StringComparer.Ordinal);
        foreach (var th in mr.TypeDefinitions)
        {
            var td = mr.GetTypeDefinition(th);
            typeByHandle[th] = td;
            var baseName = GetTypeName(mr, td.BaseType);
            if (baseName == "System.Enum")
            {
                var full = GetFullTypeName(mr, td);
                var members = new List<(string Name, long Value)>();
                foreach (var fh in td.GetFields())
                {
                    var fd = mr.GetFieldDefinition(fh);
                    if ((fd.Attributes & FieldAttributes.Static) == 0 || (fd.Attributes & FieldAttributes.Literal) == 0) continue;
                    var mName = mr.GetString(fd.Name);
                    long val = ReadConstantLong(mr, fd.GetDefaultValue());
                    members.Add((mName, val));
                }
                enumMembers[full] = members;
            }
        }

        // Helper: check if type inherits from Terraria.ModLoader.Config.ModConfig
        bool IsModConfig(TypeDefinitionHandle th, int depth = 0)
        {
            if (depth > 8 || !typeByHandle.TryGetValue(th, out var td)) return false;
            var baseHandle = td.BaseType;
            if (baseHandle.IsNil) return false;
            var baseFull = GetTypeName(mr, baseHandle);
            if (baseFull == "Terraria.ModLoader.Config.ModConfig" || baseFull.EndsWith(".ModConfig", StringComparison.Ordinal))
                return true;
            if (baseHandle.Kind == HandleKind.TypeDefinition)
                return IsModConfig((TypeDefinitionHandle)baseHandle, depth + 1);
            return false;
        }

        var decoder = new SimpleTypeProvider();

        foreach (var th in mr.TypeDefinitions)
        {
            var td = typeByHandle[th];
            if ((td.Attributes & TypeAttributes.Abstract) != 0) continue;
            if (!IsModConfig(th)) continue;

            var className = mr.GetString(td.Name);
            if (className.StartsWith('<')) continue;

            var scope = DetectConfigScope(pe, mr, td);
            var fileName = $"{modName}_{className}.json";
            var filePath = Path.Combine(modConfigsDir, fileName);
            var existsOnDisk = File.Exists(filePath);
            var savedJson = existsOnDisk ? TryReadJsonObject(filePath) : null;

            var displayName = ResolveLoc(loc, modName, $"Configs.{className}.DisplayName")
                ?? Humanize(className);

            // Walk inheritance chain (base first, then derived) to collect fields & properties in declaration order
            var chain = new List<TypeDefinition>();
            var cur = th;
            for (int d = 0; d < 8 && typeByHandle.TryGetValue(cur, out var curTd); d++)
            {
                chain.Add(curTd);
                if (curTd.BaseType.Kind == HandleKind.TypeDefinition)
                    cur = (TypeDefinitionHandle)curTd.BaseType;
                else break;
            }
            chain.Reverse();

            var fieldsOut = new JsonArray();
            var mergedObj = new JsonObject();
            var seenNames = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

            foreach (var ctd in chain)
            {
                // Public instance fields
                foreach (var fh in ctd.GetFields())
                {
                    var fd = mr.GetFieldDefinition(fh);
                    if ((fd.Attributes & FieldAttributes.Public) == 0 || (fd.Attributes & FieldAttributes.Static) != 0) continue;
                    var rawName = mr.GetString(fd.Name);
                    if (rawName.StartsWith('<')) continue;

                    var attrs = ReadMemberAttributes(mr, fd.GetCustomAttributes());
                    if (attrs.JsonIgnore) continue;
                    var jsonName = attrs.JsonPropertyName ?? rawName;
                    if (!seenNames.Add(jsonName)) continue;

                    var typeSig = fd.DecodeSignature(decoder, null);
                    AddConfigField(fieldsOut, mergedObj, modName, className, rawName, jsonName, typeSig, attrs, enumMembers, loc, savedJson);
                }

                // Public instance read-write properties
                foreach (var ph in ctd.GetProperties())
                {
                    var pd = mr.GetPropertyDefinition(ph);
                    var propName = mr.GetString(pd.Name);
                    if (propName is "Mode" or "Mod" or "Name" or "FullName") continue;
                    var acc = pd.GetAccessors();
                    if (acc.Getter.IsNil || acc.Setter.IsNil) continue;
                    var getter = mr.GetMethodDefinition(acc.Getter);
                    var setter = mr.GetMethodDefinition(acc.Setter);
                    if ((getter.Attributes & MethodAttributes.Public) == 0 || (getter.Attributes & MethodAttributes.Static) != 0) continue;
                    if ((setter.Attributes & MethodAttributes.Public) == 0) continue;

                    var attrs = ReadMemberAttributes(mr, pd.GetCustomAttributes());
                    if (attrs.JsonIgnore) continue;
                    var jsonName = attrs.JsonPropertyName ?? propName;
                    if (!seenNames.Add(jsonName)) continue;

                    var propSig = pd.DecodeSignature(decoder, null);
                    AddConfigField(fieldsOut, mergedObj, modName, className, propName, jsonName, propSig.ReturnType, attrs, enumMembers, loc, savedJson);
                }
            }

            // Preserve any extra keys already present in the saved JSON file
            if (savedJson != null)
            {
                foreach (var kv in savedJson)
                {
                    if (!seenNames.Contains(kv.Key))
                    {
                        mergedObj[kv.Key] = kv.Value?.DeepClone();
                    }
                }
            }

            result.Add(new JsonObject
            {
                ["className"] = className,
                ["fileName"] = fileName,
                ["displayName"] = CleanDisplay(displayName),
                ["scope"] = scope,
                ["existsOnDisk"] = existsOnDisk,
                ["fromAssembly"] = true,
                ["fields"] = fieldsOut,
                ["rawJson"] = mergedObj.ToJsonString(new JsonSerializerOptions { WriteIndented = true }),
            });
        }

        return result;
    }

    private static void AddConfigField(
        JsonArray fieldsOut,
        JsonObject mergedObj,
        string modName,
        string className,
        string memberName,
        string jsonName,
        string typeName,
        MemberAttrs attrs,
        Dictionary<string, List<(string Name, long Value)>> enumMembers,
        Dictionary<string, string> loc,
        JsonObject? savedJson)
    {
        var label = ResolveAttributeText(loc, modName, attrs.LabelKey, attrs.LabelLiteral)
            ?? ResolveLoc(loc, modName, $"Configs.{className}.{memberName}.Label")
            ?? Humanize(memberName);
        var tooltip = ResolveAttributeText(loc, modName, attrs.TooltipKey, attrs.TooltipLiteral)
            ?? ResolveLoc(loc, modName, $"Configs.{className}.{memberName}.Tooltip")
            ?? "";
        var header = !string.IsNullOrWhiteSpace(attrs.Header)
            ? (ResolveHeaderText(loc, modName, className, attrs.Header!) ?? Humanize(attrs.Header!.Split('.').Last()))
            : "";

        string kind;
        JsonNode? defaultVal;
        JsonArray? enumOpts = null;
        bool isFloat = false;

        if (typeName == "System.Boolean")
        {
            kind = "bool";
            defaultVal = JsonValue.Create(attrs.DefaultValue is bool b && b);
        }
        else if (typeName is "System.Int32" or "System.Int64" or "System.Int16" or "System.Byte" or "System.UInt32" or "System.SByte")
        {
            kind = "int";
            long d = attrs.DefaultValue switch
            {
                int i => i, long l => l, short s => s, byte by => by, uint u => u, float f => (long)f, double db => (long)db, _ => 0L
            };
            defaultVal = JsonValue.Create(d);
        }
        else if (typeName is "System.Single" or "System.Double" or "System.Decimal")
        {
            kind = "float";
            isFloat = true;
            double d = attrs.DefaultValue switch
            {
                float f => Math.Round(f, 4), double db => Math.Round(db, 4), int i => i, long l => l, _ => 0.0
            };
            defaultVal = JsonValue.Create(d);
        }
        else if (typeName == "System.String")
        {
            kind = "string";
            defaultVal = JsonValue.Create(attrs.DefaultValue?.ToString() ?? "");
        }
        else if (enumMembers.TryGetValue(typeName, out var members) && members.Count > 0)
        {
            kind = "enum";
            enumOpts = new JsonArray();
            foreach (var (mName, _) in members) enumOpts.Add(mName);
            string defEnum = members[0].Name;
            if (attrs.DefaultValue is string s && members.Any(m => m.Name.Equals(s, StringComparison.OrdinalIgnoreCase)))
                defEnum = s;
            else if (attrs.DefaultValue is int iv && members.FirstOrDefault(m => m.Value == iv).Name is { } matched)
                defEnum = matched;
            defaultVal = JsonValue.Create(defEnum);
        }
        else if (typeName.EndsWith("[]", StringComparison.Ordinal) || typeName.StartsWith("System.Collections.Generic.List<", StringComparison.Ordinal) || typeName.StartsWith("System.Collections.Generic.HashSet<", StringComparison.Ordinal))
        {
            kind = "array";
            defaultVal = new JsonArray();
        }
        else
        {
            kind = "object";
            defaultVal = new JsonObject();
        }

        // Use saved value if present, otherwise default value
        JsonNode? effective = (savedJson != null && savedJson.TryGetPropertyValue(jsonName, out var savedNode) && savedNode != null)
            ? savedNode.DeepClone()
            : defaultVal?.DeepClone();

        // Normalize saved enum numeric index -> string name if needed
        if (kind == "enum" && effective is JsonValue jv && jv.TryGetValue<long>(out var numVal) &&
            enumMembers.TryGetValue(typeName, out var ems))
        {
            var found = ems.FirstOrDefault(m => m.Value == numVal);
            if (!string.IsNullOrEmpty(found.Name)) effective = JsonValue.Create(found.Name);
        }

        mergedObj[jsonName] = effective?.DeepClone();

        var fieldObj = new JsonObject
        {
            ["key"] = jsonName,
            ["label"] = CleanDisplay(label),
            ["tooltip"] = CleanDisplay(tooltip),
            ["header"] = CleanDisplay(header),
            ["kind"] = kind,
            ["value"] = effective?.DeepClone(),
            ["defaultValue"] = defaultVal?.DeepClone(),
            ["reloadRequired"] = attrs.ReloadRequired,
        };
        if (attrs.HasRange)
        {
            fieldObj["min"] = isFloat ? Math.Round(attrs.Min, 4) : Math.Round(attrs.Min);
            fieldObj["max"] = isFloat ? Math.Round(attrs.Max, 4) : Math.Round(attrs.Max);
            fieldObj["slider"] = true;
        }
        if (attrs.Increment > 0) fieldObj["step"] = Math.Round(attrs.Increment, 4);
        if (enumOpts != null) fieldObj["enumValues"] = enumOpts;
        fieldsOut.Add(fieldObj);
    }

    private static JsonObject FieldFromJsonValue(string key, JsonNode? value)
    {
        var kind = value switch
        {
            JsonValue jv when jv.TryGetValue<bool>(out _) => "bool",
            JsonValue jv when jv.TryGetValue<long>(out _) => "int",
            JsonValue jv when jv.TryGetValue<double>(out _) => "float",
            JsonValue jv when jv.TryGetValue<string>(out _) => "string",
            JsonArray => "array",
            JsonObject => "object",
            _ => "string",
        };
        return new JsonObject
        {
            ["key"] = key,
            ["label"] = Humanize(key),
            ["tooltip"] = "",
            ["header"] = "",
            ["kind"] = kind,
            ["value"] = value?.DeepClone(),
            ["defaultValue"] = value?.DeepClone(),
            ["reloadRequired"] = false,
        };
    }

    private sealed class MemberAttrs
    {
        public bool JsonIgnore;
        public string? JsonPropertyName;
        public object? DefaultValue;
        public bool HasRange;
        public double Min;
        public double Max;
        public double Increment;
        public string? Header;
        public string? LabelKey;
        public string? LabelLiteral;
        public string? TooltipKey;
        public string? TooltipLiteral;
        public bool ReloadRequired;
    }

    private static MemberAttrs ReadMemberAttributes(MetadataReader mr, CustomAttributeHandleCollection handles)
    {
        var attrs = new MemberAttrs();
        foreach (var ah in handles)
        {
            var ca = mr.GetCustomAttribute(ah);
            var attrType = GetAttributeTypeName(mr, ca.Constructor);
            if (string.IsNullOrEmpty(attrType)) continue;
            var shortName = attrType.Contains('.') ? attrType[(attrType.LastIndexOf('.') + 1)..] : attrType;

            if (shortName is "JsonIgnoreAttribute") { attrs.JsonIgnore = true; continue; }
            if (shortName is "ReloadRequiredAttribute") { attrs.ReloadRequired = true; continue; }

            try
            {
                var blob = mr.GetBlobReader(ca.Value);
                if (blob.Length < 2 || blob.ReadUInt16() != 1) continue; // prolog 0x0001
                var sigParamTypes = GetCtorParamTypes(mr, ca.Constructor);

                switch (shortName)
                {
                    case "DefaultValueAttribute":
                        if (sigParamTypes.Count == 1)
                            attrs.DefaultValue = ReadFixedArg(ref blob, sigParamTypes[0]);
                        break;
                    case "RangeAttribute":
                        if (sigParamTypes.Count == 2)
                        {
                            var a = ReadFixedArg(ref blob, sigParamTypes[0]);
                            var b = ReadFixedArg(ref blob, sigParamTypes[1]);
                            if (TryToDouble(a, out var min) && TryToDouble(b, out var max))
                            {
                                attrs.HasRange = true;
                                attrs.Min = min;
                                attrs.Max = max;
                            }
                        }
                        break;
                    case "IncrementAttribute":
                        if (sigParamTypes.Count == 1 && TryToDouble(ReadFixedArg(ref blob, sigParamTypes[0]), out var inc))
                            attrs.Increment = inc;
                        break;
                    case "HeaderAttribute":
                        if (sigParamTypes.Count >= 1)
                            attrs.Header = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                    case "LabelKeyAttribute":
                        if (sigParamTypes.Count == 1)
                            attrs.LabelKey = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                    case "LabelAttribute":
                        if (sigParamTypes.Count == 1)
                            attrs.LabelLiteral = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                    case "TooltipKeyAttribute":
                        if (sigParamTypes.Count == 1)
                            attrs.TooltipKey = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                    case "TooltipAttribute":
                        if (sigParamTypes.Count == 1)
                            attrs.TooltipLiteral = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                    case "JsonPropertyAttribute":
                        if (sigParamTypes.Count >= 1 && sigParamTypes[0] == "System.String")
                            attrs.JsonPropertyName = ReadFixedArg(ref blob, sigParamTypes[0])?.ToString();
                        break;
                }
            }
            catch { /* Ignore complex/custom attribute blobs cleanly */ }
        }
        return attrs;
    }

    private static List<string> GetCtorParamTypes(MetadataReader mr, EntityHandle ctor)
    {
        var provider = new SimpleTypeProvider();
        BlobHandle sigBlob;
        if (ctor.Kind == HandleKind.MemberReference)
            sigBlob = mr.GetMemberReference((MemberReferenceHandle)ctor).Signature;
        else if (ctor.Kind == HandleKind.MethodDefinition)
            sigBlob = mr.GetMethodDefinition((MethodDefinitionHandle)ctor).Signature;
        else return [];
        var blobReader = mr.GetBlobReader(sigBlob);
        var decoder = new SignatureDecoder<string, object?>(provider, mr, null);
        var sig = decoder.DecodeMethodSignature(ref blobReader);
        return [.. sig.ParameterTypes];
    }

    private static object? ReadFixedArg(ref BlobReader blob, string type) => type switch
    {
        "System.Boolean" => blob.ReadBoolean(),
        "System.Byte" => blob.ReadByte(),
        "System.SByte" => blob.ReadSByte(),
        "System.Int16" => blob.ReadInt16(),
        "System.UInt16" => blob.ReadUInt16(),
        "System.Int32" => blob.ReadInt32(),
        "System.UInt32" => blob.ReadUInt32(),
        "System.Int64" => blob.ReadInt64(),
        "System.UInt64" => blob.ReadUInt64(),
        "System.Single" => blob.ReadSingle(),
        "System.Double" => blob.ReadDouble(),
        "System.String" => blob.ReadSerializedString(),
        "System.Object" => ReadBoxedArg(ref blob),
        _ => null,
    };

    private static object? ReadBoxedArg(ref BlobReader blob)
    {
        var code = (SerializationTypeCode)blob.ReadByte();
        return code switch
        {
            SerializationTypeCode.Boolean => blob.ReadBoolean(),
            SerializationTypeCode.Byte => blob.ReadByte(),
            SerializationTypeCode.SByte => blob.ReadSByte(),
            SerializationTypeCode.Int16 => blob.ReadInt16(),
            SerializationTypeCode.UInt16 => blob.ReadUInt16(),
            SerializationTypeCode.Int32 => blob.ReadInt32(),
            SerializationTypeCode.UInt32 => blob.ReadUInt32(),
            SerializationTypeCode.Int64 => blob.ReadInt64(),
            SerializationTypeCode.UInt64 => blob.ReadUInt64(),
            SerializationTypeCode.Single => blob.ReadSingle(),
            SerializationTypeCode.Double => blob.ReadDouble(),
            SerializationTypeCode.String => blob.ReadSerializedString(),
            _ => null,
        };
    }

    private static bool TryToDouble(object? obj, out double val)
    {
        switch (obj)
        {
            case int i: val = i; return true;
            case long l: val = l; return true;
            case float f: val = f; return true;
            case double d: val = d; return true;
            case byte b: val = b; return true;
            case short s: val = s; return true;
            case uint u: val = u; return true;
            default: val = 0; return false;
        }
    }

    private static string DetectConfigScope(PEReader pe, MetadataReader mr, TypeDefinition td)
    {
        foreach (var mh in td.GetMethods())
        {
            var md = mr.GetMethodDefinition(mh);
            if (mr.GetString(md.Name) != "get_Mode" || md.RelativeVirtualAddress == 0) continue;
            try
            {
                var il = pe.GetMethodBody(md.RelativeVirtualAddress).GetILBytes();
                if (il is { Length: >= 2 })
                {
                    // ldc.i4.0 = 0x16 (ServerSide), ldc.i4.1 = 0x17 (ClientSide)
                    if (il[0] == 0x16) return "ServerSide";
                    if (il[0] == 0x17) return "ClientSide";
                }
            }
            catch { }
        }
        return mr.GetString(td.Name).Contains("Server", StringComparison.OrdinalIgnoreCase) ? "ServerSide" : "ClientSide";
    }

    private static string GetAttributeTypeName(MetadataReader mr, EntityHandle ctor)
    {
        if (ctor.Kind == HandleKind.MemberReference)
            return GetTypeName(mr, mr.GetMemberReference((MemberReferenceHandle)ctor).Parent);
        if (ctor.Kind == HandleKind.MethodDefinition)
            return GetFullTypeName(mr, mr.GetTypeDefinition(mr.GetMethodDefinition((MethodDefinitionHandle)ctor).GetDeclaringType()));
        return "";
    }

    private static string GetTypeName(MetadataReader mr, EntityHandle handle)
    {
        if (handle.IsNil) return "";
        if (handle.Kind == HandleKind.TypeReference)
        {
            var tr = mr.GetTypeReference((TypeReferenceHandle)handle);
            var ns = mr.GetString(tr.Namespace);
            var n = mr.GetString(tr.Name);
            return string.IsNullOrEmpty(ns) ? n : $"{ns}.{n}";
        }
        if (handle.Kind == HandleKind.TypeDefinition)
            return GetFullTypeName(mr, mr.GetTypeDefinition((TypeDefinitionHandle)handle));
        return "";
    }

    private static string GetFullTypeName(MetadataReader mr, TypeDefinition td)
    {
        var ns = mr.GetString(td.Namespace);
        var n = mr.GetString(td.Name);
        return string.IsNullOrEmpty(ns) ? n : $"{ns}.{n}";
    }

    private static long ReadConstantLong(MetadataReader mr, ConstantHandle ch)
    {
        if (ch.IsNil) return 0;
        var c = mr.GetConstant(ch);
        var br = mr.GetBlobReader(c.Value);
        return c.TypeCode switch
        {
            ConstantTypeCode.Byte => br.ReadByte(),
            ConstantTypeCode.SByte => br.ReadSByte(),
            ConstantTypeCode.Int16 => br.ReadInt16(),
            ConstantTypeCode.UInt16 => br.ReadUInt16(),
            ConstantTypeCode.Int32 => br.ReadInt32(),
            ConstantTypeCode.UInt32 => br.ReadUInt32(),
            ConstantTypeCode.Int64 => br.ReadInt64(),
            _ => 0,
        };
    }

    private static string ExtractHjsonFilePrefix(string path)
    {
        var file = Path.GetFileNameWithoutExtension(path.Replace('\\', '/'));
        // e.g. "en-US_Mods.MagicStorage.Configs" -> "Mods.MagicStorage.Configs"
        // e.g. "Mods.MagicStorage.Configs" (inside Localization/en-US/) -> "Mods.MagicStorage.Configs"
        // e.g. "en-US" -> ""
        var underscore = file.IndexOf('_');
        if (underscore > 0 && file[..underscore].Contains('-'))
            return file[(underscore + 1)..];
        if (file.StartsWith("Mods.", StringComparison.OrdinalIgnoreCase))
            return file;
        return "";
    }

    private static Dictionary<string, string> ParseHjsonFiles(List<(string Path, string Text)> files, string modName)
    {
        var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        foreach (var (filePath, text) in files)
        {
            var filePrefix = ExtractHjsonFilePrefix(filePath);
            var stack = new List<string>();
            if (!string.IsNullOrEmpty(filePrefix)) stack.Add(filePrefix);
            var baseDepth = stack.Count;
            bool inMultiline = false;
            string? multilineKey = null;
            var multilineBuf = new StringBuilder();

            foreach (var rawLine in text.Split('\n'))
            {
                var line = rawLine.TrimEnd('\r');
                if (inMultiline)
                {
                    var endIdx = line.IndexOf("'''", StringComparison.Ordinal);
                    if (endIdx >= 0)
                    {
                        var before = line[..endIdx].Trim();
                        if (before.Length > 0) multilineBuf.AppendLine(before);
                        inMultiline = false;
                        if (multilineKey != null) map[multilineKey] = multilineBuf.ToString().Trim();
                        multilineKey = null;
                        multilineBuf.Clear();
                    }
                    else multilineBuf.AppendLine(line.Trim());
                    continue;
                }

                var trimmed = line.Trim();
                if (trimmed.Length == 0 || trimmed.StartsWith("//", StringComparison.Ordinal) || trimmed.StartsWith('#')) continue;
                if (trimmed == "}" || trimmed == "},")
                {
                    if (stack.Count > baseDepth) stack.RemoveAt(stack.Count - 1);
                    continue;
                }

                var match = HjsonKeyValue.Match(trimmed);
                if (!match.Success) continue;
                var key = match.Groups[1].Value;
                var rest = match.Groups[2].Value.Trim();

                if (rest.StartsWith('{'))
                {
                    stack.Add(key);
                    if (rest.EndsWith('}') || rest.EndsWith("},", StringComparison.Ordinal))
                    {
                        if (stack.Count > baseDepth) stack.RemoveAt(stack.Count - 1);
                    }
                    continue;
                }
                if (rest.StartsWith("'''", StringComparison.Ordinal))
                {
                    var afterOpen = rest[3..];
                    var closeIdx = afterOpen.IndexOf("'''", StringComparison.Ordinal);
                    if (closeIdx >= 0)
                    {
                        var fullKeySingle = string.Join('.', stack.Append(key));
                        map[fullKeySingle] = afterOpen[..closeIdx].Trim();
                    }
                    else
                    {
                        inMultiline = true;
                        multilineKey = string.Join('.', stack.Append(key));
                        multilineBuf.Clear();
                        if (afterOpen.Length > 0) multilineBuf.AppendLine(afterOpen);
                    }
                    continue;
                }

                var val = UnquoteHjsonValue(rest);
                var fullKey = string.Join('.', stack.Append(key));
                map[fullKey] = val;
            }
        }
        return map;
    }

    private static string UnquoteHjsonValue(string raw)
    {
        var s = raw.Trim();
        if (s.EndsWith(',')) s = s[..^1].Trim();
        if (s.Length >= 2 && s[0] == '"' && s[^1] == '"')
        {
            return s[1..^1].Replace("\\n", "\n").Replace("\\\"", "\"").Replace("\\\\", "\\");
        }
        var commentIdx = s.IndexOf(" //", StringComparison.Ordinal);
        if (commentIdx > 0) s = s[..commentIdx].Trim();
        return s.Replace("\\n", "\n");
    }

    private static string? ResolveLoc(Dictionary<string, string> loc, string modName, string suffix)
    {
        if (loc.TryGetValue($"Mods.{modName}.{suffix}", out var v1)) return v1;
        if (loc.TryGetValue(suffix, out var v2)) return v2;
        var dotSuffix = "." + suffix;
        foreach (var kv in loc)
            if (kv.Key.EndsWith(dotSuffix, StringComparison.OrdinalIgnoreCase)) return kv.Value;
        return null;
    }

    private static string? ResolveAttributeText(Dictionary<string, string> loc, string modName, string? keyAttr, string? literalAttr)
    {
        if (!string.IsNullOrWhiteSpace(keyAttr))
        {
            var k = keyAttr.TrimStart('$');
            if (loc.TryGetValue(k, out var found)) return found;
            return ResolveLoc(loc, modName, k);
        }
        if (!string.IsNullOrWhiteSpace(literalAttr))
        {
            if (literalAttr.StartsWith('$'))
            {
                var k = literalAttr[1..];
                if (loc.TryGetValue(k, out var found)) return found;
                return ResolveLoc(loc, modName, k) ?? literalAttr;
            }
            return literalAttr;
        }
        return null;
    }

    private static string? ResolveHeaderText(Dictionary<string, string> loc, string modName, string className, string header)
    {
        if (header.StartsWith('$'))
        {
            var k = header[1..];
            if (loc.TryGetValue(k, out var f1)) return f1;
            return ResolveLoc(loc, modName, k);
        }
        return ResolveLoc(loc, modName, $"Configs.{className}.Headers.{header}")
            ?? ResolveLoc(loc, modName, $"Configs.Headers.{header}")
            ?? header;
    }

    private static string CleanDisplay(string text)
    {
        if (string.IsNullOrEmpty(text)) return "";
        var stripped = TerrariaColorTag.Replace(text, "$1");
        // Strip item/icon chat tags like [i:123] or [i:Mod/Item]
        stripped = Regex.Replace(stripped, @"\[i(?:/[^\]]+)?\:[^\]]+\]", "").Trim();
        return stripped;
    }

    private static string Humanize(string key)
    {
        var s = Regex.Replace(key, @"([a-z])([A-Z])", "$1 $2").Replace('_', ' ').Trim();
        return s.Length > 0 ? char.ToUpperInvariant(s[0]) + s[1..] : s;
    }

    private static JsonObject? TryReadJsonObject(string filePath)
    {
        try
        {
            var raw = File.ReadAllText(filePath, Encoding.UTF8);
            var node = JsonNode.Parse(raw, documentOptions: new JsonDocumentOptions
            {
                CommentHandling = JsonCommentHandling.Skip,
                AllowTrailingCommas = true,
            });
            return node as JsonObject;
        }
        catch { return null; }
    }

    private sealed class SimpleTypeProvider : ISignatureTypeProvider<string, object?>
    {
        public string GetPrimitiveType(PrimitiveTypeCode typeCode) => typeCode switch
        {
            PrimitiveTypeCode.Boolean => "System.Boolean",
            PrimitiveTypeCode.Byte => "System.Byte",
            PrimitiveTypeCode.SByte => "System.SByte",
            PrimitiveTypeCode.Int16 => "System.Int16",
            PrimitiveTypeCode.UInt16 => "System.UInt16",
            PrimitiveTypeCode.Int32 => "System.Int32",
            PrimitiveTypeCode.UInt32 => "System.UInt32",
            PrimitiveTypeCode.Int64 => "System.Int64",
            PrimitiveTypeCode.UInt64 => "System.UInt64",
            PrimitiveTypeCode.Single => "System.Single",
            PrimitiveTypeCode.Double => "System.Double",
            PrimitiveTypeCode.String => "System.String",
            PrimitiveTypeCode.Object => "System.Object",
            _ => typeCode.ToString(),
        };
        public string GetTypeFromDefinition(MetadataReader mr, TypeDefinitionHandle h, byte _) => GetFullTypeName(mr, mr.GetTypeDefinition(h));
        public string GetTypeFromReference(MetadataReader mr, TypeReferenceHandle h, byte _)
        {
            var tr = mr.GetTypeReference(h);
            var ns = mr.GetString(tr.Namespace);
            var n = mr.GetString(tr.Name);
            return string.IsNullOrEmpty(ns) ? n : $"{ns}.{n}";
        }
        public string GetSZArrayType(string elementType) => elementType + "[]";
        public string GetArrayType(string elementType, ArrayShape shape) => elementType + "[]";
        public string GetByReferenceType(string elementType) => elementType + "&";
        public string GetPointerType(string elementType) => elementType + "*";
        public string GetGenericInstantiation(string genericType, System.Collections.Immutable.ImmutableArray<string> typeArguments) =>
            $"{genericType.Split('`')[0]}<{string.Join(",", typeArguments)}>";
        public string GetGenericMethodParameter(object? ctx, int index) => $"!!{index}";
        public string GetGenericTypeParameter(object? ctx, int index) => $"!{index}";
        public string GetModifiedType(string modifier, string unmodifiedType, bool isRequired) => unmodifiedType;
        public string GetPinnedType(string elementType) => elementType;
        public string GetFunctionPointerType(MethodSignature<string> signature) => "fnptr";
        public string GetTypeFromSpecification(MetadataReader mr, object? ctx, TypeSpecificationHandle h, byte _) => "spec";
    }
}
