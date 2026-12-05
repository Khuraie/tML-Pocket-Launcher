using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Microsoft.CodeAnalysis;
using Microsoft.CodeAnalysis.CSharp;
using Microsoft.CodeAnalysis.CSharp.Syntax;

namespace MobileLauncher.Host;

internal static class EditorLanguage
{
    internal static int Run(string game, string framework, string endpoint)
    {
        var paths = Directory.GetFiles(framework, "*.dll").Append(Path.Combine(game, "tModLoader.dll")).ToList();
        foreach (var name in new[] { "FNA.dll", "ReLogic.dll" })
        {
            var path = Directory.GetFiles(game, name, SearchOption.AllDirectories).FirstOrDefault();
            if (path != null) paths.Add(path);
        }
        var compilation = CSharpCompilation.Create("StudioBuffer", references: paths.Select(p => MetadataReference.CreateFromFile(p)),
            options: new CSharpCompilationOptions(OutputKind.DynamicallyLinkedLibrary));
        SyntaxTree? previous = null;
        using var server = new Socket(AddressFamily.Unix, SocketType.Stream, ProtocolType.Unspecified);
        File.Delete(endpoint);
        server.Bind(new UnixDomainSocketEndPoint(endpoint));
        server.Listen(4);
        File.WriteAllText(endpoint + ".ready", "");
        while (true)
        {
            using var client = server.Accept();
            try
            {
                using var stream = new NetworkStream(client);
                using var reader = new StreamReader(stream, Encoding.UTF8, leaveOpen: true);
                var line = reader.ReadLine();
                if (line == null) continue;
                using var json = JsonDocument.Parse(line);
                var request = json.RootElement;
                var text = request.GetProperty("text").GetString()!;
                var cursor = Math.Clamp(request.GetProperty("cursor").GetInt32(), 0, text.Length);
                var tree = previous?.WithChangedText(Microsoft.CodeAnalysis.Text.SourceText.From(text)) ?? CSharpSyntaxTree.ParseText(text);
                compilation = previous == null ? compilation.AddSyntaxTrees(tree) : compilation.ReplaceSyntaxTree(previous, tree);
                previous = tree;
                var issues = tree.GetDiagnostics().Where(d => d.Severity == DiagnosticSeverity.Error).Take(100).Select(d =>
                {
                    var line = d.Location.GetLineSpan().StartLinePosition;
                    return new { code = d.Id, message = d.GetMessage(), line = line.Line + 1, column = line.Character + 1,
                        length = d.Location.SourceSpan.Length };
                });
                var suggestions = Complete(compilation.GetSemanticModel(tree), text, cursor);
                JsonSerializer.Serialize(stream, new { issues, suggestions });
            }
            catch (Exception ex) { Console.Error.WriteLine(ex.Message); }
        }
    }

    private static string[] Complete(SemanticModel model, string text, int cursor)
    {
        var start = cursor;
        while (start > 0 && SyntaxFacts.IsIdentifierPartCharacter(text[start - 1])) start--;
        var prefix = text[start..cursor];
        var dot = start > 0 && text[start - 1] == '.';
        if (!dot && prefix.Length == 0) return [];
        var position = start;
        INamespaceOrTypeSymbol? container = null;
        bool staticOnly = false;
        if (dot)
        {
            var token = model.SyntaxTree.GetRoot().FindToken(start - 1);
            ExpressionSyntax? receiver = token.Parent switch
            {
                MemberAccessExpressionSyntax access => access.Expression,
                QualifiedNameSyntax qualified => qualified.Left,
                _ => null
            };
            if (receiver == null) return [];
            var symbol = model.GetSymbolInfo(receiver).Symbol;
            staticOnly = symbol is INamedTypeSymbol;
            container = symbol as INamespaceOrTypeSymbol ?? model.GetTypeInfo(receiver).Type;
            if (container == null) return [];
        }
        return model.LookupSymbols(position, container, includeReducedExtensionMethods: dot && !staticOnly)
            .Where(s => s.CanBeReferencedByName && s.Name.StartsWith(prefix, StringComparison.OrdinalIgnoreCase) &&
                (!dot || container is INamespaceSymbol || (staticOnly ? s.IsStatic || s is INamedTypeSymbol : !s.IsStatic)))
            .Select(s => s.Name).Distinct(StringComparer.Ordinal).Order(StringComparer.OrdinalIgnoreCase).Take(40).ToArray();
    }
}
