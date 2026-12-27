using System;
using System.Collections.Generic;
using System.Globalization;
using System.Reflection;
using System.Text;
using Microsoft.Xna.Framework;
using Terraria.Localization;
using Terraria.UI.Chat;

namespace MobileJoystick;

// Wrap at Unicode text elements so Chinese text needs no spaces. Terraria color
// and item tags remain valid on both sides of a line break without duplicating
// [c/RRGGBB:...] tags on every character.
internal static class MobileTooltipText
{
	private readonly record struct Token(int Start, int Length, string ColorPrefix);
	private readonly record struct SnippetKey(string Text, Color Color);

	private const int MaxCachedSnippets = 256;
	private static readonly Dictionary<SnippetKey, TextSnippet[]> snippetCache = new();
	private static readonly Dictionary<Type, bool> staticSnippetTypes = new();
	private static GameCulture cachedSnippetCulture;

	internal static float Height(string wrapped, float measuredHeight, int lineSpacing, float uiScale)
	{
		int rows = 1;
		foreach (char c in wrapped) if (c == '\n') rows++;
		return Math.Max(measuredHeight, rows * lineSpacing) * uiScale;
	}

	internal static void ClearCache()
	{
		snippetCache.Clear();
		staticSnippetTypes.Clear();
		cachedSnippetCulture = null;
	}

	internal static TextSnippet[] GetSnippets(string text, Color color)
	{
		text ??= string.Empty;
		GameCulture culture = Language.ActiveCulture;
		if (!ReferenceEquals(culture, cachedSnippetCulture)) {
			snippetCache.Clear();
			cachedSnippetCulture = culture;
		}
		var key = new SnippetKey(text, color);
		if (snippetCache.TryGetValue(key, out TextSnippet[] cached)) {
			return cached;
		}
		TextSnippet[] parsed = ChatManager.ParseMessage(text, color).ToArray();
		ChatManager.ConvertNormalSnippets(parsed);
		if (IsCacheableSnippets(parsed)) {
			if (snippetCache.Count >= MaxCachedSnippets) {
				snippetCache.Clear();
			}
			snippetCache[key] = parsed;
		}
		return parsed;
	}

	private static bool IsCacheableSnippets(TextSnippet[] snippets)
	{
		for (int i = 0; i < snippets.Length; i++) {
			TextSnippet snippet = snippets[i];
			if (snippet == null || !IsStaticSnippetType(snippet.GetType())) {
				return false;
			}
		}
		return true;
	}

	private static bool IsStaticSnippetType(Type type)
	{
		if (staticSnippetTypes.TryGetValue(type, out bool isStatic)) {
			return isStatic;
		}
		MethodInfo update = type.GetMethod(nameof(TextSnippet.Update), BindingFlags.Instance | BindingFlags.Public, null, Type.EmptyTypes, null);
		isStatic = update?.DeclaringType == typeof(TextSnippet);
		staticSnippetTypes[type] = isStatic;
		return isStatic;
	}

	internal static string Wrap(string text, float width, Func<string, float> measure)
	{
		if (string.IsNullOrEmpty(text)) return text ?? "";
		float limit = Math.Max(1f, width);
		// Normalize before tokenizing: StringInfo treats CRLF as one text element.
		string normalized = text.IndexOf('\r') >= 0 ? text.ReplaceLineEndings("\n") : text;
		if (normalized.IndexOf('\n') < 0 && measure(normalized) <= limit) {
			return normalized;
		}

		var tokens = new List<Token>(normalized.Length);
		var result = new StringBuilder(normalized.Length + 16);
		var scratch = new StringBuilder(Math.Min(normalized.Length + 16, 256));
		bool hasParagraph = false;

		void FlushParagraph()
		{
			if (hasParagraph) {
				result.Append('\n');
			}
			hasParagraph = true;
			if (tokens.Count == 0) {
				return;
			}
			WrapParagraph(normalized, tokens, limit, measure, result, scratch);
			tokens.Clear();
		}

		for (int i = 0; i < normalized.Length;) {
			char ch = normalized[i];
			if (ch == '\n') {
				FlushParagraph();
				i++;
				continue;
			}
			if (ch == '[' && normalized.IndexOf(']', i) is int end && end > i) {
				int tagLen = end - i + 1;
				int colon = normalized.IndexOf(':', i + 1, end - i - 1);
				if (tagLen > 5
					&& normalized.AsSpan(i, 3).Equals("[c/".AsSpan(), StringComparison.OrdinalIgnoreCase)
					&& colon > i + 3) {
					string colorPrefix = normalized[i..(colon + 1)];
					int inner = colon + 1;
					while (inner < end) {
						if (normalized[inner] == '\n') {
							FlushParagraph();
							inner++;
							continue;
						}
						int elemLen = NextTextElementLength(normalized, inner, end);
						tokens.Add(new Token(inner, elemLen, colorPrefix));
						inner += elemLen;
					}
				}
				else {
					tokens.Add(new Token(i, tagLen, null));
				}
				i = end + 1;
				continue;
			}
			int length = NextTextElementLength(normalized, i, normalized.Length);
			tokens.Add(new Token(i, length, null));
			i += length;
		}
		FlushParagraph();
		return result.ToString();
	}

	private static void WrapParagraph(string source, List<Token> tokens, float limit, Func<string, float> measure,
		StringBuilder result, StringBuilder scratch)
	{
		int pos = 0;
		int total = tokens.Count;
		while (pos < total) {
			if (pos > 0) {
				result.Append('\n');
			}
			int remaining = total - pos;
			if (remaining == 1) {
				AppendTokens(result, source, tokens, pos, 1);
				return;
			}
			scratch.Clear();
			AppendTokens(scratch, source, tokens, pos, remaining);
			if (measure(scratch.ToString()) <= limit) {
				result.Append(scratch);
				return;
			}
			// Binary search for the largest fitting prefix; measure(full candidate) includes kerning/spacing.
			int low = 1, high = remaining - 1;
			while (low < high) {
				int mid = low + ((high - low + 1) >> 1);
				scratch.Clear();
				AppendTokens(scratch, source, tokens, pos, mid);
				if (measure(scratch.ToString()) <= limit) low = mid;
				else high = mid - 1;
			}
			AppendTokens(result, source, tokens, pos, low);
			pos += low;
		}
	}

	private static void AppendTokens(StringBuilder target, string source, List<Token> tokens, int start, int count)
	{
		string activeColor = null;
		int end = start + count;
		for (int i = start; i < end; i++) {
			Token token = tokens[i];
			if (!string.Equals(token.ColorPrefix, activeColor, StringComparison.Ordinal)) {
				if (activeColor != null) target.Append(']');
				if (token.ColorPrefix != null) target.Append(token.ColorPrefix);
				activeColor = token.ColorPrefix;
			}
			target.Append(source, token.Start, token.Length);
		}
		if (activeColor != null) target.Append(']');
	}

	private static int NextTextElementLength(string text, int index, int limit)
	{
		char ch = text[index];
		if (ch < 0x80 && (index + 1 >= limit || text[index + 1] < 0x80)) {
			return 1;
		}
		int length = StringInfo.GetNextTextElement(text, index).Length;
		return Math.Min(length, limit - index);
	}
}
