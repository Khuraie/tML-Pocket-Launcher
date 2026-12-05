using System.Security.Cryptography;
using Mono.Cecil;
using Mono.Cecil.Cil;

var dotnet11 = false;
var positional = new List<string>();
foreach (var arg in args)
{
    if (string.Equals(arg, "--dotnet11", StringComparison.Ordinal))
        dotnet11 = true;
    else
        positional.Add(arg);
}

if (positional.Count < 2)
{
    Console.Error.WriteLine("Usage: MonoModJitPatcher [--dotnet11] <source-MonoMod.Core.dll> <destination>");
    return 1;
}

var source = Path.GetFullPath(positional[0]);
var destination = Path.GetFullPath(positional[1]);

var expectedSha256 = dotnet11
    ? "2BC61F9CA6FEAA2C4177BE4FF6CF232DBE17F04CCAD59B8C49054F006B91E4D8"
    : "F1972230AAB7EC30E60CA43BCBE18F99853D17ED5B3DC1281EE33CC0317654FD";
var actualSha256 = Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(source)));
if (!string.Equals(actualSha256, expectedSha256, StringComparison.OrdinalIgnoreCase))
{
    throw new InvalidOperationException(
        $"Review the native JIT callback ABI for this version of MonoMod.Core (got {actualSha256}).");
}

Directory.CreateDirectory(Path.GetDirectoryName(destination)!);

using var module = ModuleDefinition.ReadModule(source);
var android = module.GetType("MonoMod.Core.Platforms.Systems.AndroidSystem")
    ?? throw new InvalidOperationException("AndroidSystem type not found.");

if (dotnet11)
{
    var flush = android.Methods.First(m => m.Name == "CacheFlush");
    var jit = android.Methods.First(m => m.Name == "GetLauncherConfig");
    flush.PInvokeInfo.Module = jit.PInvokeInfo.Module;
    flush.PInvokeInfo.EntryPoint = "tml_monomod_flush_cache";
    module.Write(destination);
    Console.WriteLine($"Patched (.NET 11) MonoMod.Core.dll -> {destination}");
    return 0;
}

var features = android.Methods.First(m => m.Name == "get_Features");
var il = features.Body.GetILProcessor();
var ret = features.Body.Instructions[^1];
il.InsertBefore(ret, il.Create(OpCodes.Ldc_I4, 16)); // MayUseNativeJitHooks
il.InsertBefore(ret, il.Create(OpCodes.Or));

var nativeLibrary = new ModuleReference("libmain.so");
module.ModuleReferences.Add(nativeLibrary);

var import = new MethodDefinition(
    "AndroidJitConfig",
    MethodAttributes.Private | MethodAttributes.Static | MethodAttributes.PInvokeImpl,
    module.TypeSystem.IntPtr);
import.Parameters.Add(new ParameterDefinition(module.TypeSystem.Int32));
import.PInvokeInfo = new PInvokeInfo(
    PInvokeAttributes.CallConvCdecl,
    "tml_monomod_jit_config",
    nativeLibrary);
import.IsPreserveSig = true;
android.Methods.Add(import);

var getter = android.Methods.First(m => m.Name == "GetNativeJitHookConfig");
getter.Body.Instructions.Clear();
var getterIl = getter.Body.GetILProcessor();
getterIl.Emit(OpCodes.Ldarg_1);
getterIl.Emit(OpCodes.Call, import);
getterIl.Emit(OpCodes.Ret);

module.Write(destination);
Console.WriteLine($"Patched MonoMod.Core.dll -> {destination}");
return 0;
