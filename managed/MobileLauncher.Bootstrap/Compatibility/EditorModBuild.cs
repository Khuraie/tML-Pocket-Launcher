using System.Reflection;
using MobileLauncher.Bootstrap.Runtime;

namespace MobileLauncher.Bootstrap.Compatibility;

public static class EditorModBuild
{
    public static int Run(string gameDir, string saveDir, string source, string references, string logFile)
    {
        using var log = new StreamWriter(logFile) { AutoFlush = true };
        var stdout = Console.Out;
        var stderr = Console.Error;
        try
        {
            Console.SetOut(log);
            Console.SetError(log);
            Directory.SetCurrentDirectory(gameDir);
            var compat = GameAssemblyResolver.BundledCompatibilityDirectory;
            Environment.SetEnvironmentVariable("MONOMOD_PATH", compat);
            var game = Assembly.LoadFrom(Path.Combine(gameDir, "tModLoader.dll"));
            const BindingFlags flags = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance | BindingFlags.Static;
            var program = game.GetType("Terraria.Program", true)!;
            program.GetField("SavePath", flags)!.SetValue(null, saveDir);
            program.GetProperty("SavePathShared", flags)!.SetValue(null, saveDir);
            program.GetField("LaunchParameters", flags)!.SetValue(null, new Dictionary<string, string>());
            Directory.CreateDirectory(Path.Combine(saveDir, "Mods"));
            var compiler = game.GetType("Terraria.ModLoader.Core.ModCompile", true)!;
            using var hook = MobileModCompiler.UseReferencePack(compiler.GetMethod("RoslynCompile", flags)!, references);
            var status = Activator.CreateInstance(compiler.GetNestedType("ConsoleBuildStatus", flags)!, true);
            var instance = Activator.CreateInstance(compiler, flags, null, [status], null);
            compiler.GetMethod("Build", flags, [typeof(string)])!.Invoke(instance, [source]);
            return 0;
        }
        catch (Exception error)
        {
            log.WriteLine(error is TargetInvocationException { InnerException: not null } ? error.InnerException : error);
            return 1;
        }
        finally
        {
            Console.SetOut(stdout);
            Console.SetError(stderr);
        }
    }
}
