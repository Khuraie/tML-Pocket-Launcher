using System;
using System.Collections.Generic;
using System.Globalization;
using System.Text;

namespace MobileJoystick;

// Wrap at Unicode text elements so Chinese text needs no spaces. Terraria color
// and item tags remain valid on both sides of a line break.
internal static class MobileTooltipText
{
	internal static float Height(string wrapped, float measuredHeight, int lineSpacing, float uiScale)
	{
		int rows = 1;
		foreach (char c in wrapped) if (c == '\n') rows++;
		return Math.Max(measuredHeight, rows * lineSpacing) * uiScale;
	}

	internal static string Wrap(string text, float width, Func<string, float> measure)
	{
		if (string.IsNullOrEmpty(text)) return text ?? "";
		var result = new StringBuilder();
		var line = new StringBuilder();
		float limit = Math.Max(1, width);
		// Normalize before tokenizing: StringInfo treats CRLF as one text element.
		foreach (string token in Tokens(text.ReplaceLineEndings("\n"))) {
			if (token == "\n") {
				result.Append(line).Append('\n');
				line.Clear();
				continue;
			}
			int previousLength = line.Length;
			line.Append(token);
			// Measure the full candidate line to include spacing between text elements.
			if (previousLength != 0 && measure(line.ToString()) > limit) {
				line.Length = previousLength;
				result.Append(line).Append('\n');
				line.Clear().Append(token);
			}
		}
		return result.Append(line).ToString();
	}

	private static IEnumerable<string> Tokens(string text)
	{
		for (int i = 0; i < text.Length;) {
			if (text[i] == '[' && text.IndexOf(']', i) is int end && end > i) {
				string tag = text[i..(end + 1)];
				int colon = tag.IndexOf(':');
				if (tag.StartsWith("[c/", StringComparison.OrdinalIgnoreCase) && colon > 3) {
					foreach (string element in Tokens(tag[(colon + 1)..^1]))
						yield return element is "\r" or "\n" ? element : tag[..(colon + 1)] + element + "]";
				}
				else yield return tag;
				i = end + 1;
				continue;
			}
			string next = StringInfo.GetNextTextElement(text, i);
			yield return next;
			i += next.Length;
		}
	}
}
