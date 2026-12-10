using System.Collections.Concurrent;
using System.Reflection;
using System.Reflection.Metadata;
using System.Reflection.PortableExecutable;
using System.Runtime.Loader;

namespace MobileLauncher.Bootstrap.Runtime;

/// <summary>Resolves game dependencies while keeping launcher detours isolated from release copies.</summary>
public sealed class GameAssemblyResolver : IDisposable
{
    public static string BundledCompatibilityDirectory => Path.Combine(AppContext.BaseDirectory,
        Environment.Version.Major == 11 && Environment.Is64BitProcess ? "MonoMod.Android11" : "MonoMod.Android");

    private readonly string _assemblyDirectory;
    private readonly string? _compatibilityDirectory;
    private readonly Lazy<IReadOnlyDictionary<string, string[]>> _assemblyIndex;
    private readonly ConcurrentDictionary<string, bool> _referenceAssemblyCache = new(StringComparer.OrdinalIgnoreCase);

    public GameAssemblyResolver(string assemblyDirectory, string? compatibilityDirectory = null)
    {
        _assemblyDirectory = Path.GetFullPath(assemblyDirectory);
        _compatibilityDirectory = compatibilityDirectory;
        _assemblyIndex = new Lazy<IReadOnlyDictionary<string, string[]>>(
            () => BuildAssemblyIndex(Path.Combine(_assemblyDirectory, "Libraries")),
            LazyThreadSafetyMode.ExecutionAndPublication);
        AssemblyLoadContext.Default.Resolving += OnResolving;
        AppDomain.CurrentDomain.AssemblyResolve += OnAssemblyResolve;
    }

    internal string? FindAssemblyPath(AssemblyName requestedAssembly)
    {
        var searchDirectories = new List<string>();
        if (!string.IsNullOrWhiteSpace(_compatibilityDirectory))
        {
            searchDirectories.Add(_compatibilityDirectory);
        }

        searchDirectories.Add(_assemblyDirectory);
        var assemblyFile = requestedAssembly.Name + ".dll";
        var candidates = new List<string>();
        foreach (var directory in searchDirectories)
        {
            var candidate = Path.Combine(directory, assemblyFile);
            if (File.Exists(candidate))
            {
                candidates.Add(candidate);
            }
        }

        if (_assemblyIndex.Value.TryGetValue(assemblyFile, out var indexedCandidates))
        {
            candidates.AddRange(indexedCandidates);
        }

        var resolvedPath = candidates.FirstOrDefault(candidate =>
            !IsReferenceAssembly(candidate) && MatchesAssembly(candidate, requestedAssembly, requireExactVersion: true));
        resolvedPath ??= candidates.FirstOrDefault(candidate =>
            !IsReferenceAssembly(candidate) && MatchesAssembly(candidate, requestedAssembly, requireExactVersion: false));
        if (resolvedPath is null)
        {
            return null;
        }

        return resolvedPath;
    }

    private Assembly? OnResolving(AssemblyLoadContext context, AssemblyName requestedAssembly)
    {
        for (int attempt = 0; attempt < 4; attempt++)
        {
            var path = FindAssemblyPath(requestedAssembly);
            if (path is null)
            {
                return null;
            }

            try
            {
                Console.WriteLine($"[MobileLauncher.Bootstrap] Resolved {requestedAssembly.FullName} from {path}");
                return context.LoadFromAssemblyPath(path);
            }
            catch (BadImageFormatException)
            {
                // Mark non-standard metadata-only/reference DLLs and retry remaining candidates.
                _referenceAssemblyCache[path] = true;
            }
        }

        return null;
    }

    private Assembly? OnAssemblyResolve(object? sender, ResolveEventArgs args) =>
        OnResolving(AssemblyLoadContext.Default, new AssemblyName(args.Name));

    public void Dispose()
    {
        AssemblyLoadContext.Default.Resolving -= OnResolving;
        AppDomain.CurrentDomain.AssemblyResolve -= OnAssemblyResolve;
    }

    private static IReadOnlyDictionary<string, string[]> BuildAssemblyIndex(string libraryDirectory)
    {
        if (!Directory.Exists(libraryDirectory))
        {
            return new Dictionary<string, string[]>(StringComparer.OrdinalIgnoreCase);
        }

        return Directory.EnumerateFiles(libraryDirectory, "*.dll", SearchOption.AllDirectories)
            .Select(path => (Name: Path.GetFileName(path)!, Path: path))
            .GroupBy(file => file.Name, StringComparer.OrdinalIgnoreCase)
            .ToDictionary(
                group => group.Key,
                group => group
                    .Select(file => file.Path)
                    .OrderBy(GetAssemblyCandidatePriority)
                    .ToArray(),
                StringComparer.OrdinalIgnoreCase);
    }

    private static int GetAssemblyCandidatePriority(string path)
    {
        if (IsAndroidRuntime() &&
            path.Contains(
                $"{Path.DirectorySeparatorChar}runtimes{Path.DirectorySeparatorChar}linux{Path.DirectorySeparatorChar}",
                StringComparison.OrdinalIgnoreCase))
        {
            return 0;
        }

        if (path.Contains(
                $"{Path.DirectorySeparatorChar}runtimes{Path.DirectorySeparatorChar}",
                StringComparison.OrdinalIgnoreCase))
        {
            return 1;
        }

        return 2;
    }

    private static bool IsAndroidRuntime()
    {
        return OperatingSystem.IsAndroid() ||
            !string.IsNullOrWhiteSpace(Environment.GetEnvironmentVariable("ANDROID_ROOT"));
    }

    private bool IsReferenceAssembly(string path) =>
        _referenceAssemblyCache.GetOrAdd(path, static p => ProbeIsReferenceAssembly(p));

    private static bool ProbeIsReferenceAssembly(string path)
    {
        try
        {
            using var stream = File.OpenRead(path);
            using var peReader = new PEReader(stream);
            if (!peReader.HasMetadata)
            {
                return false;
            }

            var reader = peReader.GetMetadataReader();
            if (!reader.IsAssembly)
            {
                return false;
            }

            foreach (var handle in reader.GetAssemblyDefinition().GetCustomAttributes())
            {
                var attribute = reader.GetCustomAttribute(handle);
                StringHandle attrTypeName = default;
                StringHandle attrNamespace = default;
                if (attribute.Constructor.Kind == HandleKind.MemberReference)
                {
                    var memberRef = reader.GetMemberReference((MemberReferenceHandle)attribute.Constructor);
                    if (memberRef.Parent.Kind == HandleKind.TypeReference)
                    {
                        var typeRef = reader.GetTypeReference((TypeReferenceHandle)memberRef.Parent);
                        attrTypeName = typeRef.Name;
                        attrNamespace = typeRef.Namespace;
                    }
                }
                else if (attribute.Constructor.Kind == HandleKind.MethodDefinition)
                {
                    var methodDef = reader.GetMethodDefinition((MethodDefinitionHandle)attribute.Constructor);
                    var typeDef = reader.GetTypeDefinition(methodDef.GetDeclaringType());
                    attrTypeName = typeDef.Name;
                    attrNamespace = typeDef.Namespace;
                }

                if (!attrTypeName.IsNil &&
                    reader.StringComparer.Equals(attrTypeName, "ReferenceAssemblyAttribute") &&
                    reader.StringComparer.Equals(attrNamespace, "System.Runtime.CompilerServices"))
                {
                    return true;
                }
            }

            return false;
        }
        catch (Exception exception) when (exception is IOException or BadImageFormatException or UnauthorizedAccessException)
        {
            return false;
        }
    }

    private static bool MatchesAssembly(
        string path,
        AssemblyName requestedAssembly,
        bool requireExactVersion)
    {
        try
        {
            var candidate = AssemblyName.GetAssemblyName(path);
            if (!string.Equals(candidate.Name, requestedAssembly.Name, StringComparison.OrdinalIgnoreCase))
            {
                return false;
            }

            if (requireExactVersion && requestedAssembly.Version is not null &&
                requestedAssembly.Version != new Version(0, 0, 0, 0) &&
                candidate.Version != requestedAssembly.Version)
            {
                return false;
            }

            var requestedToken = requestedAssembly.GetPublicKeyToken();
            var candidateToken = candidate.GetPublicKeyToken();
            return requestedToken is null || requestedToken.Length == 0 ||
                candidateToken is not null && requestedToken.SequenceEqual(candidateToken);
        }
        catch (Exception exception) when (exception is IOException or BadImageFormatException)
        {
            return false;
        }
    }
}
